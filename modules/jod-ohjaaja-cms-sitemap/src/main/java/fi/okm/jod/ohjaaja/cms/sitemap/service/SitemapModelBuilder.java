/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.sitemap.service;

import com.liferay.portal.kernel.log.Log;
import com.liferay.portal.kernel.log.LogFactoryUtil;
import fi.okm.jod.ohjaaja.cms.navigation.dto.NavigationItemDto;
import fi.okm.jod.ohjaaja.cms.news.model.Language;
import fi.okm.jod.ohjaaja.cms.news.model.News;
import fi.okm.jod.ohjaaja.cms.news.service.NewsListing;
import fi.okm.jod.ohjaaja.cms.news.service.UiRoutes;
import fi.okm.jod.ohjaaja.cms.sitemap.model.SitemapUrl;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Builds the URLs of sitemap.xml from the navigation tree. The tree must have been read with the
 * guest's permissions: items the guest may not view have no articleId or categoryId.
 *
 * <p>An item is published in a language only if it and all of its ancestors have a name in that
 * language. The UI falls back to the name in the language the service was opened in, so such URLs
 * would not be stable. An item is also left out if the UI router would open another item at its
 * URL.
 *
 * <p>The news are not in the navigation: they are listed under the news listing that the navigation
 * manages, at the slugs the news service gives them, in the languages the listing is listed in. The
 * listing page itself is not listed.
 */
public class SitemapModelBuilder {

  static final String TYPE_ARTICLE = "Article";

  private static final Set<String> CATEGORY_TYPES =
      Set.of("CategoryMain", "CategoryListing", "StudyProgramsListing");

  // URL paths, not file paths
  private static final String PATH_SEPARATOR = "/";

  private static final Log log = LogFactoryUtil.getLog(SitemapModelBuilder.class);

  private final String frontendUrl;
  private final Map<Long, Date> articleModifiedDates;
  private final List<News> news;

  /**
   * @param frontendUrl the UI base URL without a trailing slash, e.g.
   *     https://osaamispolku.fi/ohjaaja
   * @param articleModifiedDates the modification date of the latest approved version of the
   *     navigation's articles by resourcePrimKey; articles without one are not published
   * @param news the published news the guest may view with their slugs, newest first
   */
  public SitemapModelBuilder(
      String frontendUrl, Map<Long, Date> articleModifiedDates, List<News> news) {
    this.frontendUrl = frontendUrl;
    this.articleModifiedDates = articleModifiedDates;
    this.news = news;
  }

  /** The URLs of sitemap.xml. */
  public List<SitemapUrl> build(List<NavigationItemDto> navigationItems) {
    var routeOwners = UiRoutes.getRouteOwners(navigationItems);
    var newsListingId = findNewsListingId(navigationItems);

    var placements = new EnumMap<Language, Map<Long, Placement>>(Language.class);
    var newsListingPaths = new EnumMap<Language, String>(Language.class);
    for (var language : Language.values()) {
      var languagePlacements = new LinkedHashMap<Long, Placement>();
      place(
          navigationItems,
          "",
          language,
          routeOwners,
          languagePlacements,
          newsListingId,
          newsListingPaths);
      placements.put(language, languagePlacements);
    }

    return getUrls(placements, getArticleUrls(placements), getNewsUrls(newsListingPaths));
  }

  /** The ID of the news listing, or null if there is none. */
  private static Long findNewsListingId(List<NavigationItemDto> items) {
    var listing = NewsListing.find(items);
    return listing != null ? listing.id() : null;
  }

  /**
   * Places the publishable items in depth-first order, so that the sitemap lists them the way the
   * navigation does.
   *
   * @return the newest modification date of the published articles in the subtrees, or null
   */
  private LocalDate place(
      List<NavigationItemDto> items,
      String parentPath,
      Language language,
      Map<String, Long> routeOwners,
      Map<Long, Placement> placements,
      Long newsListingId,
      Map<Language, String> newsListingPaths) {

    if (items == null) {
      return null;
    }

    LocalDate newest = null;

    for (var item : items) {
      if (item.id().equals(newsListingId)) {
        placeNewsListing(item, parentPath, language, routeOwners, newsListingPaths);
      } else {
        newest =
            newest(
                newest,
                placeItem(
                    item,
                    parentPath,
                    language,
                    routeOwners,
                    placements,
                    newsListingId,
                    newsListingPaths));
      }
    }

    return newest;
  }

  /**
   * Places the item, if it is publishable, and its subtree.
   *
   * @return the newest modification date of the published articles in the item and its subtree, or
   *     null
   */
  private LocalDate placeItem(
      NavigationItemDto item,
      String parentPath,
      Language language,
      Map<String, Long> routeOwners,
      Map<Long, Placement> placements,
      Long newsListingId,
      Map<Language, String> newsListingPaths) {

    var slug = getPublishableSlug(item, language);
    if (slug == null) {
      return null;
    }

    var path = parentPath + PATH_SEPARATOR + slug;
    var ownLastmod = isArticle(item) ? getLastmod(item.articleId()) : null;

    if (item.id().equals(routeOwners.get(path))) {
      // Reserve the position before the children, so that the item is listed before them
      placements.put(item.id(), new Placement(item, path, ownLastmod));
    } else {
      // The children have paths of their own and may still be opened
      warnLeftOut(
          "navigation item " + item.externalReferenceCode(),
          language,
          openedByAnother(routeOwners.get(path), "at the same path " + path));
    }

    var childrenLastmod =
        place(
            item.children(),
            path,
            language,
            routeOwners,
            placements,
            newsListingId,
            newsListingPaths);
    if (!isArticle(item)) {
      // A category is as new as the newest article in its subtree
      placements.computeIfPresent(
          item.id(), (id, placement) -> new Placement(item, path, childrenLastmod));
    }
    return newest(ownLastmod, childrenLastmod);
  }

  /**
   * The path of the news listing in the language, if it has a name in it and the UI opens it at its
   * path. Its menu children are not listed: the news listing shows the news.
   */
  private static void placeNewsListing(
      NavigationItemDto item,
      String parentPath,
      Language language,
      Map<String, Long> routeOwners,
      Map<Language, String> newsListingPaths) {

    var slug = getNamedSlug(item, language);
    if (slug == null) {
      return;
    }
    var path = parentPath + PATH_SEPARATOR + slug;
    if (item.id().equals(routeOwners.get(path))) {
      newsListingPaths.put(language, path);
    } else {
      warnLeftOut(
          "the news",
          language,
          openedByAnother(routeOwners.get(path), "at the path of the news listing " + path));
    }
  }

  private String getPublishableSlug(NavigationItemDto item, Language language) {
    if (isArticle(item)) {
      if (item.articleId() == null || !articleModifiedDates.containsKey(item.articleId())) {
        return null;
      }
    } else if (!CATEGORY_TYPES.contains(item.type()) || item.categoryId() == null) {
      return null;
    }
    return getNamedSlug(item, language);
  }

  /** The slug of the item in the language, or null if it has no name in that language. */
  private static String getNamedSlug(NavigationItemDto item, Language language) {
    // An article's names are its title translations, i.e. the languages it is available in
    var name = item.name_i18n() != null ? item.name_i18n().get(language.languageTag()) : null;
    if (name == null || name.isBlank()) {
      return null;
    }

    var slug = item.slug_i18n() != null ? item.slug_i18n().get(language.languageTag()) : null;
    return (slug == null || slug.isEmpty()) ? null : slug;
  }

  /**
   * An article in the navigation more than once is listed only at its canonical page, with the same
   * language versions as its content page.
   */
  private List<SitemapUrl> getUrls(
      Map<Language, Map<Long, Placement>> placements,
      Map<String, Map<Language, String>> articleUrls,
      List<SitemapUrl> newsUrls) {

    var urls = new ArrayList<>(getFrontPageUrls());
    for (var language : Language.values()) {
      for (var placement : placements.get(language).values()) {
        var url = getUrl(language, placement, placements, articleUrls);
        if (url != null) {
          urls.add(url);
        }
      }
    }
    urls.addAll(newsUrls);

    checkSize(urls.size());

    return Collections.unmodifiableList(urls);
  }

  private List<SitemapUrl> getFrontPageUrls() {
    var frontPageUrls =
        Arrays.stream(Language.values())
            .collect(
                Collectors.toMap(
                    language -> language,
                    language -> getUiUrl(language, ""),
                    (a, b) -> a,
                    () -> new EnumMap<>(Language.class)));
    var alternates = getAlternates(frontPageUrls);
    return frontPageUrls.values().stream()
        .map(url -> new SitemapUrl(url, null, alternates))
        .toList();
  }

  /** The URL of a placement, or null if it is not listed. */
  private SitemapUrl getUrl(
      Language language,
      Placement placement,
      Map<Language, Map<Long, Placement>> placements,
      Map<String, Map<Language, String>> articleUrls) {

    var item = placement.item();
    var url = getUiUrl(language, placement.path());

    if (isArticle(item)) {
      var urls = articleUrls.get(item.externalReferenceCode());
      return url.equals(urls.get(language))
          ? new SitemapUrl(url, placement.lastmod(), getAlternates(urls))
          : null;
    }

    var itemUrls = new EnumMap<Language, String>(Language.class);
    for (var alternateLanguage : Language.values()) {
      var alternate = placements.get(alternateLanguage).get(item.id());
      if (alternate != null) {
        itemUrls.put(alternateLanguage, getUiUrl(alternateLanguage, alternate.path()));
      }
    }
    return new SitemapUrl(url, placement.lastmod(), getAlternates(itemUrls));
  }

  /**
   * The canonical UI URLs of the articles by ERC: the first placement of an article in a language
   * is its canonical page, if it is in the navigation more than once.
   */
  private Map<String, Map<Language, String>> getArticleUrls(
      Map<Language, Map<Long, Placement>> placements) {

    var articleUrls = new HashMap<String, Map<Language, String>>();
    for (var language : Language.values()) {
      for (var placement : placements.get(language).values()) {
        if (isArticle(placement.item())) {
          articleUrls
              .computeIfAbsent(
                  placement.item().externalReferenceCode(), erc -> new EnumMap<>(Language.class))
              .putIfAbsent(language, getUiUrl(language, placement.path()));
        }
      }
    }
    return articleUrls;
  }

  /**
   * The URLs of the news, oldest first, in the languages both the article and the news listing have
   * a URL in.
   */
  private List<SitemapUrl> getNewsUrls(Map<Language, String> newsListingPaths) {
    if (newsListingPaths.isEmpty()) {
      return List.of();
    }

    var newsUrls = new ArrayList<SitemapUrl>();
    for (var newsArticle : news.reversed()) {
      var urls = new EnumMap<Language, String>(Language.class);
      newsListingPaths.forEach(
          (language, listingPath) -> {
            var slug = newsArticle.slugs().get(language);
            if (slug != null) {
              urls.put(language, getUiUrl(language, listingPath + PATH_SEPARATOR + slug));
            }
          });
      var alternates = getAlternates(urls);
      var lastmod = SitemapDates.toLocalDate(newsArticle.modifiedDate());
      urls.values().forEach(url -> newsUrls.add(new SitemapUrl(url, lastmod, alternates)));
    }
    return newsUrls;
  }

  private static void checkSize(int urlCount) {
    if (urlCount > SitemapService.MAX_URLS) {
      log.error(
          "sitemap.xml has "
              + urlCount
              + " URLs, more than "
              + SitemapService.MAX_URLS
              + ". A sitemap index is needed, as a sitemap may have at most 50 000 URLs.");
    }
  }

  /** hreflang to URL of the language versions, with x-default when there is a default version. */
  private static Map<String, String> getAlternates(Map<Language, String> urls) {
    var alternates = new LinkedHashMap<String, String>();
    urls.forEach((language, url) -> alternates.put(language.code(), url));
    var defaultUrl = urls.get(Language.DEFAULT);
    if (defaultUrl != null) {
      alternates.put("x-default", defaultUrl);
    }
    return Collections.unmodifiableMap(alternates);
  }

  private String getUiUrl(Language language, String path) {
    return frontendUrl + PATH_SEPARATOR + language.code() + path;
  }

  private LocalDate getLastmod(Long articleId) {
    return SitemapDates.toLocalDate(articleModifiedDates.get(articleId));
  }

  private static boolean isArticle(NavigationItemDto item) {
    return TYPE_ARTICLE.equals(item.type());
  }

  private static LocalDate newest(LocalDate a, LocalDate b) {
    if (a == null) {
      return b;
    }
    return (b == null || a.isAfter(b)) ? a : b;
  }

  private static void warnLeftOut(String what, Language language, String reason) {
    log.warn("Leaving out " + what + " in language " + language.code() + ": " + reason);
  }

  private static String openedByAnother(Long routeOwner, String where) {
    return "the UI opens navigation item " + routeOwner + " " + where;
  }

  private record Placement(NavigationItemDto item, String path, LocalDate lastmod) {}
}
