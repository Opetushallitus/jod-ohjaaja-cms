/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.news.service;

import com.liferay.dynamic.data.mapping.model.DDMStructure;
import com.liferay.dynamic.data.mapping.service.DDMStructureLocalService;
import com.liferay.journal.model.JournalArticle;
import com.liferay.journal.service.JournalArticleLocalService;
import com.liferay.portal.kernel.cache.MultiVMPool;
import com.liferay.portal.kernel.cache.PortalCache;
import com.liferay.portal.kernel.cache.PortalCacheHelperUtil;
import com.liferay.portal.kernel.cache.PortalCacheListener;
import com.liferay.portal.kernel.cache.PortalCacheListenerScope;
import com.liferay.portal.kernel.dao.orm.RestrictionsFactoryUtil;
import com.liferay.portal.kernel.exception.PortalException;
import com.liferay.portal.kernel.exception.SystemException;
import com.liferay.portal.kernel.log.Log;
import com.liferay.portal.kernel.log.LogFactoryUtil;
import com.liferay.portal.kernel.security.permission.resource.ModelResourcePermission;
import com.liferay.portal.kernel.transaction.TransactionCommitCallbackUtil;
import com.liferay.portal.kernel.util.PortalUtil;
import com.liferay.portal.kernel.util.Validator;
import fi.okm.jod.ohjaaja.cms.navigation.dto.NavigationDto;
import fi.okm.jod.ohjaaja.cms.navigation.service.NavigationService;
import fi.okm.jod.ohjaaja.cms.news.model.Language;
import fi.okm.jod.ohjaaja.cms.news.model.News;
import fi.okm.jod.ohjaaja.cms.util.JodOhjaajaCmsUtil;
import fi.okm.jod.ohjaaja.cms.util.JournalArticleQueryUtil;
import fi.okm.jod.ohjaaja.cms.util.PermissionUtil;
import fi.okm.jod.ohjaaja.cms.util.RunAsUtil;
import fi.okm.jod.ohjaaja.cms.util.StructureInitializer;
import java.io.Serializable;
import java.time.Duration;
import java.util.EnumMap;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Deactivate;
import org.osgi.service.component.annotations.Reference;

/** Caches the news like the navigation, until a model listener clears the cache on every node. */
@Component(service = NewsService.class)
public class NewsServiceImpl implements NewsService {

  static final String INGRESS_FIELD_REFERENCE = "ingress";

  private static final String NEWS_CACHE_NAME = NewsServiceImpl.class.getName() + ".news";
  private static final String NEWS_CACHE_KEY = "news";
  // A safety net for changes the model listeners miss. Can also be cleared in Server Administration
  // > Resources > Clear content cached across the cluster.
  private static final int NEWS_CACHE_TIME_TO_LIVE = (int) Duration.ofHours(24).toSeconds();
  private static final Duration BUILD_LOCK_TIMEOUT = Duration.ofSeconds(10);

  private static final Log log = LogFactoryUtil.getLog(NewsServiceImpl.class);

  @Reference private JournalArticleLocalService journalArticleLocalService;
  @Reference private DDMStructureLocalService ddmStructureLocalService;
  @Reference private NavigationService navigationService;
  @Reference private JodOhjaajaCmsUtil jodOhjaajaCmsUtil;
  @Reference private MultiVMPool multiVMPool;

  @Reference(target = "(model.class.name=com.liferay.journal.model.JournalArticle)")
  private ModelResourcePermission<JournalArticle> journalArticleModelResourcePermission;

  private final PublicFeatureClient featureClient = new PublicFeatureClient();
  private final NewsFeatureFlag featureFlag =
      new NewsFeatureFlag(() -> featureClient.isEnabled(NewsFeatureFlag.FEATURE));

  private PortalCache<String, CachedNews> newsCache;
  // Incremented whenever the cache is cleared, also by another cluster node, so that news read
  // before the clear are not cached
  private final AtomicLong newsCacheGeneration = new AtomicLong();
  private final ReentrantLock buildLock = new ReentrantLock();

  /** The URLs depend on the news and the navigation: rebuilt when either is not the same. */
  private volatile Index index;

  @Activate
  @SuppressWarnings("unchecked")
  protected void activate() {
    newsCache = (PortalCache<String, CachedNews>) multiVMPool.getPortalCache(NEWS_CACHE_NAME);
    newsCache.registerPortalCacheListener(
        new NewsCacheRemoveAllListener(), PortalCacheListenerScope.ALL);
  }

  @Deactivate
  protected void deactivate() {
    multiVMPool.removePortalCache(NEWS_CACHE_NAME);
  }

  @Override
  public PublishedNews getPublishedNews() {
    var flag = featureFlag.get();
    if (!flag.enabled()) {
      return PublishedNews.none(flag.known());
    }

    var news = getCachedNews();
    var navigation = navigationService.getNavigation();
    var current = index;
    if (current != null
        && current.news() == news
        && current.navigation() == navigation
        && current.published().isFeatureFlagKnown() == flag.known()) {
      return current.published();
    }

    var published =
        PublishedNews.of(news.news(), NewsListing.getReservedSlugs(navigation), flag.known());
    index = new Index(news, navigation, published);
    return published;
  }

  @Override
  public boolean isNews(JournalArticle article) {
    // By the article's own site, so that a model listener does not need the site to exist. A change
    // in another site with a structure of the same code only clears the cache needlessly.
    var structure = fetchNewsStructure(article.getGroupId());
    return structure != null && structure.getStructureId() == article.getDDMStructureId();
  }

  // Cleared after the commit: until then the other transactions still see the old data
  @Override
  public void clearCache() {
    featureFlag.clear();
    TransactionCommitCallbackUtil.registerCallback(
        () -> {
          newsCache.removeAll();
          return null;
        });
  }

  private CachedNews getCachedNews() {
    var cached = newsCache.get(NEWS_CACHE_KEY);
    if (cached != null) {
      return cached;
    }

    // Bounded, so that a stuck build cannot tie up the request threads
    if (!tryLockBuild()) {
      return new CachedNews(readNews());
    }
    try {
      cached = newsCache.get(NEWS_CACHE_KEY);
      if (cached != null) {
        return cached;
      }

      var generation = newsCacheGeneration.get();
      cached = new CachedNews(readNews());
      if (generation == newsCacheGeneration.get()) {
        PortalCacheHelperUtil.putWithoutReplicator(
            newsCache, NEWS_CACHE_KEY, cached, NEWS_CACHE_TIME_TO_LIVE);
        // The cache may have been cleared between the check and the put
        if (generation != newsCacheGeneration.get()) {
          PortalCacheHelperUtil.removeWithoutReplicator(newsCache, NEWS_CACHE_KEY);
        }
      }
      return cached;
    } finally {
      buildLock.unlock();
    }
  }

  private boolean tryLockBuild() {
    try {
      return buildLock.tryLock(BUILD_LOCK_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return false;
    }
  }

  /** The latest approved versions of the news the guest may view, without their slugs. */
  private List<News> readNews() {
    var start = System.nanoTime();
    var group = jodOhjaajaCmsUtil.getJodOhjaajaCmsGroup();
    var structure = fetchNewsStructure(group.getGroupId());
    if (structure == null) {
      log.warn(
          "Structure "
              + StructureInitializer.NEWS_STRUCTURE_EXTERNAL_REFERENCE_CODE
              + " not found, there are no news");
      return List.of();
    }

    List<JournalArticle> articles =
        journalArticleLocalService.dynamicQuery(
            JournalArticleQueryUtil.getLatestApprovedVersionsQuery(journalArticleLocalService)
                .add(RestrictionsFactoryUtil.eq("groupId", group.getGroupId()))
                .add(RestrictionsFactoryUtil.eq("DDMStructureId", structure.getStructureId())));

    var ingressFieldName = getIngressFieldName(structure);
    try {
      var news =
          RunAsUtil.callAsGuest(
              group.getCompanyId(),
              () ->
                  articles.stream()
                      .filter(
                          article ->
                              PermissionUtil.canView(
                                  journalArticleModelResourcePermission, article))
                      .map(article -> toNews(article, ingressFieldName))
                      .toList());
      if (log.isDebugEnabled()) {
        log.debug(
            "Read "
                + news.size()
                + " news in "
                + Duration.ofNanos(System.nanoTime() - start).toMillis()
                + " ms");
      }
      return news;
    } catch (PortalException e) {
      throw new SystemException("Failed to read the news", e);
    }
  }

  private DDMStructure fetchNewsStructure(long groupId) {
    return ddmStructureLocalService.fetchStructureByExternalReferenceCode(
        StructureInitializer.NEWS_STRUCTURE_EXTERNAL_REFERENCE_CODE,
        groupId,
        PortalUtil.getClassNameId(JournalArticle.class));
  }

  /** The generated name of the ingress field, found by its reference, or null if there is none. */
  private static String getIngressFieldName(DDMStructure structure) {
    var ingressField =
        structure.getDDMForm().getDDMFormFields().stream()
            .filter(field -> INGRESS_FIELD_REFERENCE.equals(field.getFieldReference()))
            .findFirst();
    if (ingressField.isEmpty()) {
      log.warn(
          "Structure "
              + structure.getExternalReferenceCode()
              + " has no field "
              + INGRESS_FIELD_REFERENCE
              + ", the news have no ingress");
    }
    return ingressField.map(field -> field.getName()).orElse(null);
  }

  private static News toNews(JournalArticle article, String ingressFieldName) {
    var titleMap = article.getTitleMap();
    var titles = new EnumMap<Language, String>(Language.class);
    for (var language : Language.values()) {
      var title = titleMap.get(language.locale());
      if (!Validator.isBlank(title)) {
        titles.put(language, title);
      }
    }
    return new News(
        article.getResourcePrimKey(),
        article.getExternalReferenceCode(),
        titles,
        getIngresses(article, ingressFieldName),
        article.getDisplayDate(),
        article.getModifiedDate(),
        null);
  }

  /** The ingress in the languages it is translated to, without the default language's fallback. */
  private static EnumMap<Language, String> getIngresses(
      JournalArticle article, String ingressFieldName) {
    var ingresses = new EnumMap<Language, String>(Language.class);
    if (ingressFieldName == null) {
      return ingresses;
    }
    var formValues = article.getDDMFormValues();
    var fieldValues =
        formValues != null
            ? formValues.getDDMFormFieldValuesMap(false).get(ingressFieldName)
            : null;
    if (fieldValues == null || fieldValues.isEmpty() || fieldValues.getFirst().getValue() == null) {
      return ingresses;
    }
    var values = fieldValues.getFirst().getValue().getValues();
    for (var language : Language.values()) {
      var ingress = values.get(language.locale());
      if (!Validator.isBlank(ingress)) {
        ingresses.put(language, ingress);
      }
    }
    return ingresses;
  }

  /** The cached news, wrapped so that the index can tell whether they were read again. */
  private record CachedNews(List<News> news) implements Serializable {

    CachedNews {
      news = List.copyOf(news);
    }
  }

  private record Index(CachedNews news, NavigationDto navigation, PublishedNews published) {}

  private class NewsCacheRemoveAllListener implements PortalCacheListener<String, CachedNews> {

    @Override
    public void notifyRemoveAll(PortalCache<String, CachedNews> portalCache) {
      newsCacheGeneration.incrementAndGet();
    }

    @Override
    public void notifyEntryEvicted(
        PortalCache<String, CachedNews> portalCache, String key, CachedNews value, int timeToLive) {
      // Only the clears are relevant, see notifyRemoveAll
    }

    @Override
    public void notifyEntryExpired(
        PortalCache<String, CachedNews> portalCache, String key, CachedNews value, int timeToLive) {
      // Only the clears are relevant, see notifyRemoveAll
    }

    @Override
    public void notifyEntryPut(
        PortalCache<String, CachedNews> portalCache, String key, CachedNews value, int timeToLive) {
      // Only the clears are relevant, see notifyRemoveAll
    }

    @Override
    public void notifyEntryRemoved(
        PortalCache<String, CachedNews> portalCache, String key, CachedNews value, int timeToLive) {
      // Only the clears are relevant, see notifyRemoveAll
    }

    @Override
    public void notifyEntryUpdated(
        PortalCache<String, CachedNews> portalCache, String key, CachedNews value, int timeToLive) {
      // Only the clears are relevant, see notifyRemoveAll
    }

    @Override
    public void dispose() {
      // Nothing to release
    }
  }
}
