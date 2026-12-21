/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.sitemap.service;

import com.liferay.journal.service.JournalArticleLocalService;
import com.liferay.portal.kernel.dao.orm.ProjectionFactoryUtil;
import com.liferay.portal.kernel.dao.orm.RestrictionsFactoryUtil;
import com.liferay.portal.kernel.log.Log;
import com.liferay.portal.kernel.log.LogFactoryUtil;
import com.liferay.portal.kernel.util.PropsUtil;
import com.liferay.portal.kernel.util.Validator;
import fi.okm.jod.ohjaaja.cms.navigation.dto.NavigationItemDto;
import fi.okm.jod.ohjaaja.cms.navigation.service.NavigationService;
import fi.okm.jod.ohjaaja.cms.news.model.News;
import fi.okm.jod.ohjaaja.cms.news.service.NewsListing;
import fi.okm.jod.ohjaaja.cms.news.service.NewsService;
import fi.okm.jod.ohjaaja.cms.sitemap.xml.SitemapXmlWriter;
import fi.okm.jod.ohjaaja.cms.util.JournalArticleQueryUtil;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

@Component(service = SitemapService.class)
public class SitemapServiceImpl implements SitemapService {

  /** With CloudFront's max-age of 30 min a change shows within 40 min. */
  private static final Duration TIME_TO_LIVE = Duration.ofMinutes(10);

  /** How long to wait before building again, when building fails. */
  private static final Duration RETRY_AFTER_FAILURE = Duration.ofMinutes(1);

  /** How long a request waits for the first build; the build should take a few seconds. */
  private static final Duration FIRST_BUILD_WAIT = Duration.ofSeconds(30);

  private static final int QUERY_BATCH_SIZE = 500;

  private static final Log log = LogFactoryUtil.getLog(SitemapServiceImpl.class);

  @Reference private NavigationService navigationService;
  @Reference private NewsService newsService;
  @Reference private JournalArticleLocalService journalArticleLocalService;

  private final ReentrantLock buildLock = new ReentrantLock();
  private volatile CachedSitemap cachedSitemap;

  /** When the first build has failed, the next one is not tried before this. */
  private volatile Instant retryBuildAfter = Instant.MIN;

  @Override
  public byte[] getSitemapXml() {
    return getCachedSitemap().sitemapXml();
  }

  @Override
  public void clearCache() {
    buildLock.lock();
    try {
      cachedSitemap = null;
      retryBuildAfter = Instant.MIN;
    } finally {
      buildLock.unlock();
    }
  }

  /**
   * Builds the sitemap when it has expired. Only one request builds it: when there is a previous
   * sitemap, the other requests are served it meanwhile, and otherwise they wait for the build.
   */
  private CachedSitemap getCachedSitemap() {
    var cached = cachedSitemap;
    if (cached != null && cached.isValid()) {
      return cached;
    }
    if (cached == null) {
      // Bounded, so that a burst of requests after a restart cannot tie up the request threads
      if (!tryLock(FIRST_BUILD_WAIT)) {
        throw new IllegalStateException("The sitemap is not available yet: it is being built");
      }
    } else if (!buildLock.tryLock()) {
      return cached;
    }

    try {
      cached = cachedSitemap;
      if (cached != null && cached.isValid()) {
        return cached;
      }
      if (cached == null && Instant.now().isBefore(retryBuildAfter)) {
        throw new IllegalStateException("The sitemap is not available: building it failed");
      }
      try {
        cachedSitemap = build();
      } catch (RuntimeException e) {
        if (cached == null) {
          retryBuildAfter = Instant.now().plus(RETRY_AFTER_FAILURE);
          throw new IllegalStateException("Failed to build the sitemap", e);
        }
        log.error("Failed to rebuild the sitemap, serving the previous one", e);
        cachedSitemap = cached.withExpiry(Instant.now().plus(RETRY_AFTER_FAILURE));
      }
      return cachedSitemap;
    } finally {
      buildLock.unlock();
    }
  }

  private boolean tryLock(Duration timeout) {
    try {
      return buildLock.tryLock(timeout.toMillis(), TimeUnit.MILLISECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return false;
    }
  }

  private CachedSitemap build() {
    var start = System.nanoTime();
    var frontendUrl = getFrontendUrl();

    // The navigation is built with the guest's permissions, so it only contains public pages
    var navigation = navigationService.getNavigation();
    var navigationItems =
        navigation != null ? navigation.navigationItems() : List.<NavigationItemDto>of();
    // The news, with the same URLs as in the news API. The NEWS feature flag is not read when there
    // is no news listing to list the news under.
    var publishedNews =
        NewsListing.find(navigationItems) != null ? newsService.getPublishedNews() : null;
    var urls =
        new SitemapModelBuilder(
                frontendUrl,
                getArticleModifiedDates(getArticleIds(navigationItems)),
                publishedNews != null ? publishedNews.getNews() : List.<News>of())
            .build(navigationItems);

    // Built with a guessed flag: rebuilt soon, so that a guess does not stick for the whole TTL
    var timeToLive =
        publishedNews == null || publishedNews.isFeatureFlagKnown()
            ? TIME_TO_LIVE
            : RETRY_AFTER_FAILURE;
    var cached = new CachedSitemap(SitemapXmlWriter.write(urls), Instant.now().plus(timeToLive));

    log.info(
        "Built the sitemap in "
            + Duration.ofNanos(System.nanoTime() - start).toMillis()
            + " ms: "
            + urls.size()
            + " URLs");

    return cached;
  }

  private static String getFrontendUrl() {
    var frontendUrl = PropsUtil.get("ohjaaja.frontend.url");
    if (Validator.isBlank(frontendUrl)) {
      throw new IllegalStateException("ohjaaja.frontend.url is not set");
    }
    return frontendUrl.strip().replaceAll("/+$", "");
  }

  private static Set<Long> getArticleIds(List<NavigationItemDto> navigationItems) {
    var articleIds = new HashSet<Long>();
    var stack = new ArrayList<>(navigationItems);
    while (!stack.isEmpty()) {
      var item = stack.removeLast();
      if (SitemapModelBuilder.TYPE_ARTICLE.equals(item.type()) && item.articleId() != null) {
        articleIds.add(item.articleId());
      }
      if (item.children() != null) {
        stack.addAll(item.children());
      }
    }
    return articleIds;
  }

  /**
   * The modification date of the latest approved version of each article, queried in batches
   * instead of one by one. Only the latest versions are queried, with a subquery for the version,
   * and only the two columns needed instead of whole articles.
   */
  private Map<Long, Date> getArticleModifiedDates(Collection<Long> resourcePrimKeys) {
    var modifiedDates = new HashMap<Long, Date>();

    for (var batch : partition(resourcePrimKeys)) {
      var dynamicQuery =
          JournalArticleQueryUtil.getLatestApprovedVersionsQuery(journalArticleLocalService)
              .add(RestrictionsFactoryUtil.in("resourcePrimKey", batch))
              .setProjection(
                  ProjectionFactoryUtil.projectionList()
                      .add(ProjectionFactoryUtil.property("resourcePrimKey"))
                      .add(ProjectionFactoryUtil.property("modifiedDate")));
      List<Object[]> rows = journalArticleLocalService.dynamicQuery(dynamicQuery);
      for (var row : rows) {
        modifiedDates.put((Long) row[0], (Date) row[1]);
      }
    }
    return modifiedDates;
  }

  private static List<List<Long>> partition(Collection<Long> values) {
    var list = List.copyOf(values);
    var batches = new ArrayList<List<Long>>();
    for (var i = 0; i < list.size(); i += QUERY_BATCH_SIZE) {
      batches.add(list.subList(i, Math.min(i + QUERY_BATCH_SIZE, list.size())));
    }
    return batches;
  }

  private static final class CachedSitemap {

    private final byte[] sitemapXml;
    private final Instant expiresAt;

    CachedSitemap(byte[] sitemapXml, Instant expiresAt) {
      this.sitemapXml = sitemapXml;
      this.expiresAt = expiresAt;
    }

    byte[] sitemapXml() {
      return sitemapXml;
    }

    boolean isValid() {
      return Instant.now().isBefore(expiresAt);
    }

    CachedSitemap withExpiry(Instant newExpiresAt) {
      return new CachedSitemap(sitemapXml, newExpiresAt);
    }
  }
}
