/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.sitemap.service;

import com.liferay.dynamic.data.mapping.service.DDMStructureLocalService;
import com.liferay.journal.constants.JournalArticleConstants;
import com.liferay.journal.model.JournalArticle;
import com.liferay.journal.service.JournalArticleLocalService;
import com.liferay.portal.kernel.dao.orm.DynamicQuery;
import com.liferay.portal.kernel.dao.orm.DynamicQueryFactoryUtil;
import com.liferay.portal.kernel.dao.orm.ProjectionFactoryUtil;
import com.liferay.portal.kernel.dao.orm.PropertyFactoryUtil;
import com.liferay.portal.kernel.dao.orm.RestrictionsFactoryUtil;
import com.liferay.portal.kernel.exception.PortalException;
import com.liferay.portal.kernel.exception.SystemException;
import com.liferay.portal.kernel.log.Log;
import com.liferay.portal.kernel.log.LogFactoryUtil;
import com.liferay.portal.kernel.security.permission.resource.ModelResourcePermission;
import com.liferay.portal.kernel.util.PortalUtil;
import com.liferay.portal.kernel.util.PropsUtil;
import com.liferay.portal.kernel.util.Validator;
import com.liferay.portal.kernel.workflow.WorkflowConstants;
import fi.okm.jod.ohjaaja.cms.navigation.dto.NavigationItemDto;
import fi.okm.jod.ohjaaja.cms.navigation.service.NavigationService;
import fi.okm.jod.ohjaaja.cms.sitemap.model.Language;
import fi.okm.jod.ohjaaja.cms.sitemap.model.NewsArticle;
import fi.okm.jod.ohjaaja.cms.sitemap.xml.SitemapXmlWriter;
import fi.okm.jod.ohjaaja.cms.util.JodOhjaajaCmsUtil;
import fi.okm.jod.ohjaaja.cms.util.PermissionUtil;
import fi.okm.jod.ohjaaja.cms.util.RunAsUtil;
import fi.okm.jod.ohjaaja.cms.util.StructureInitializer;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.EnumMap;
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

  /** The feature flag of jod-ohjaaja that shows the news in the UI. */
  private static final String NEWS_FEATURE = "NEWS";

  private static final Log log = LogFactoryUtil.getLog(SitemapServiceImpl.class);

  @Reference private NavigationService navigationService;
  @Reference private JournalArticleLocalService journalArticleLocalService;
  @Reference private DDMStructureLocalService ddmStructureLocalService;
  @Reference private JodOhjaajaCmsUtil jodOhjaajaCmsUtil;

  @Reference(target = "(model.class.name=com.liferay.journal.model.JournalArticle)")
  private ModelResourcePermission<JournalArticle> journalArticleModelResourcePermission;

  private final PublicFeatureClient featureClient = new PublicFeatureClient();

  private final ReentrantLock buildLock = new ReentrantLock();
  private volatile CachedSitemap cachedSitemap;

  /**
   * The NEWS feature flag as last read from the backend, used while it cannot be read; null until
   * it has been read. Only accessed while holding the build lock.
   */
  private Boolean lastNewsEnabled;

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
    var newsEnabled = getNewsEnabled(navigationItems);
    var urls =
        new SitemapModelBuilder(
                frontendUrl,
                getArticleModifiedDates(getArticleIds(navigationItems)),
                newsEnabled.enabled() ? getNews() : List.of())
            .build(navigationItems);

    // Built with a guessed flag: rebuilt soon, so that a guess does not stick for the whole TTL
    var timeToLive = newsEnabled.known() ? TIME_TO_LIVE : RETRY_AFTER_FAILURE;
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
          getLatestApprovedVersionsQuery()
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

  /**
   * Whether the news are listed: the UI hides the news listing and the news while the NEWS feature
   * is off. The backend is not asked when there is no news listing to list the news under. When the
   * flag cannot be read, e.g. during a brief outage of the backend, the last value read is used, so
   * that the news do not drop out of the sitemap; before the first read they are left out, like the
   * UI does.
   */
  private NewsEnabled getNewsEnabled(List<NavigationItemDto> navigationItems) {
    if (!SitemapModelBuilder.hasNewsListing(navigationItems)) {
      return new NewsEnabled(false, true);
    }
    var enabled = featureClient.isEnabled(NEWS_FEATURE);
    if (enabled.isPresent()) {
      lastNewsEnabled = enabled.get();
      return new NewsEnabled(lastNewsEnabled, true);
    }
    var guess = Boolean.TRUE.equals(lastNewsEnabled);
    log.warn(
        "Could not read the feature "
            + NEWS_FEATURE
            + ", building the sitemap "
            + (guess ? "with" : "without")
            + " the news and rebuilding it in "
            + RETRY_AFTER_FAILURE);
    return new NewsEnabled(guess, false);
  }

  /**
   * The latest approved versions of the news the guest may view, like the navigation's articles. A
   * scheduled or expired version does not have the approved status.
   */
  private List<NewsArticle> getNews() {
    var group = jodOhjaajaCmsUtil.getJodOhjaajaCmsGroup();
    var structure =
        ddmStructureLocalService.fetchStructureByExternalReferenceCode(
            StructureInitializer.NEWS_STRUCTURE_EXTERNAL_REFERENCE_CODE,
            group.getGroupId(),
            PortalUtil.getClassNameId(JournalArticle.class));
    if (structure == null) {
      log.warn(
          "Structure "
              + StructureInitializer.NEWS_STRUCTURE_EXTERNAL_REFERENCE_CODE
              + " not found, leaving out the news");
      return List.of();
    }

    List<JournalArticle> articles =
        journalArticleLocalService.dynamicQuery(
            getLatestApprovedVersionsQuery()
                .add(RestrictionsFactoryUtil.eq("groupId", group.getGroupId()))
                .add(RestrictionsFactoryUtil.eq("DDMStructureId", structure.getStructureId())));

    try {
      return RunAsUtil.callAsGuest(
          group.getCompanyId(),
          () ->
              articles.stream()
                  .filter(
                      article ->
                          PermissionUtil.canView(journalArticleModelResourcePermission, article))
                  .map(SitemapServiceImpl::toNewsArticle)
                  .toList());
    } catch (PortalException e) {
      throw new SystemException("Failed to read the news", e);
    }
  }

  private static NewsArticle toNewsArticle(JournalArticle article) {
    var titleMap = article.getTitleMap();
    var titles = new EnumMap<Language, String>(Language.class);
    for (var language : Language.values()) {
      var title = titleMap.get(language.locale());
      if (!Validator.isBlank(title)) {
        titles.put(language, title);
      }
    }
    return new NewsArticle(
        article.getExternalReferenceCode(),
        titles,
        article.getDisplayDate(),
        article.getModifiedDate());
  }

  /**
   * The latest approved version of each web content article, with a subquery for the version. The
   * default values of a structure are stored as an article of the structure too, with the class
   * name of the structure: they are left out.
   */
  private DynamicQuery getLatestApprovedVersionsQuery() {
    var classLoader =
        journalArticleLocalService.createJournalArticle(0).getClass().getClassLoader();
    var latestVersion =
        DynamicQueryFactoryUtil.forClass(JournalArticle.class, "latest", classLoader)
            .setProjection(ProjectionFactoryUtil.max("latest.version"))
            .add(
                PropertyFactoryUtil.forName("latest.resourcePrimKey")
                    .eqProperty("this.resourcePrimKey"))
            .add(
                PropertyFactoryUtil.forName("latest.status").eq(WorkflowConstants.STATUS_APPROVED));
    return journalArticleLocalService
        .dynamicQuery()
        .add(
            RestrictionsFactoryUtil.eq(
                "classNameId", JournalArticleConstants.CLASS_NAME_ID_DEFAULT))
        .add(RestrictionsFactoryUtil.eq("status", WorkflowConstants.STATUS_APPROVED))
        .add(PropertyFactoryUtil.forName("version").eq(latestVersion));
  }

  private static List<List<Long>> partition(Collection<Long> values) {
    var list = List.copyOf(values);
    var batches = new ArrayList<List<Long>>();
    for (var i = 0; i < list.size(); i += QUERY_BATCH_SIZE) {
      batches.add(list.subList(i, Math.min(i + QUERY_BATCH_SIZE, list.size())));
    }
    return batches;
  }

  /**
   * @param known false if the flag could not be read and {@code enabled} is a guess
   */
  private record NewsEnabled(boolean enabled, boolean known) {}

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
