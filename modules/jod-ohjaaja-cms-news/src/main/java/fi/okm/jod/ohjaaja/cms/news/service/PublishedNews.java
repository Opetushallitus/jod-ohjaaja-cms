/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.news.service;

import fi.okm.jod.ohjaaja.cms.news.model.Language;
import fi.okm.jod.ohjaaja.cms.news.model.News;
import fi.okm.jod.ohjaaja.cms.news.model.NewsPage;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * The news published now that the guest may view, with their URLs. Immutable and shared by all
 * requests.
 */
public final class PublishedNews {

  static final Comparator<News> NEWEST_FIRST =
      Comparator.comparing(News::datePublished, Comparator.nullsLast(Comparator.naturalOrder()))
          .thenComparingLong(News::id)
          .reversed();

  private final List<News> news;
  private final boolean featureFlagKnown;
  private final Map<String, News> byExternalReferenceCode = new HashMap<>();
  private final Map<Language, Map<String, News>> bySlug = new EnumMap<>(Language.class);
  private final Map<Language, List<News>> byLanguage = new EnumMap<>(Language.class);

  private PublishedNews(List<News> newestFirst, boolean featureFlagKnown) {
    this.news = List.copyOf(newestFirst);
    this.featureFlagKnown = featureFlagKnown;
    for (var language : Language.values()) {
      var slugs = new HashMap<String, News>();
      for (var article : news) {
        var slug = article.slugs().get(language);
        if (slug != null) {
          slugs.put(slug, article);
        }
      }
      bySlug.put(language, slugs);
      byLanguage.put(
          language,
          news.stream().filter(article -> article.slugs().containsKey(language)).toList());
    }
    for (var article : news) {
      byExternalReferenceCode.put(article.externalReferenceCode(), article);
    }
  }

  static PublishedNews of(
      Collection<News> news, Map<Language, Set<String>> reservedSlugs, boolean featureFlagKnown) {

    var newestFirst = NewsSlugs.assign(news, reservedSlugs).stream().sorted(NEWEST_FIRST).toList();
    return new PublishedNews(newestFirst, featureFlagKnown);
  }

  static PublishedNews none(boolean featureFlagKnown) {
    return new PublishedNews(List.of(), featureFlagKnown);
  }

  /** All the news, newest first, also the ones without a URL. */
  public List<News> getNews() {
    return news;
  }

  /**
   * False if the NEWS feature flag could not be read, e.g. while the backend is down, and the news
   * are shown or hidden by the last value read: the caller should not keep them for long.
   */
  public boolean isFeatureFlagKnown() {
    return featureFlagKnown;
  }

  /** A page of the news with a URL in the language, newest first, numbered from 1. */
  public NewsPage getPage(Language language, int page, int pageSize) {
    if (page < 1 || pageSize < 1) {
      throw new IllegalArgumentException("page and pageSize must be positive");
    }
    var all = byLanguage.get(language);
    var from = Math.min((long) (page - 1) * pageSize, all.size());
    var to = Math.min(from + pageSize, all.size());
    var lastPage = Math.max(1, (all.size() + pageSize - 1) / pageSize);
    return new NewsPage(all.subList((int) from, (int) to), page, pageSize, all.size(), lastPage);
  }

  /**
   * The news with the external reference codes, newest first, in all languages. Codes of other
   * content and of news not shown are skipped.
   */
  public List<News> getByExternalReferenceCodes(Collection<String> externalReferenceCodes) {
    return externalReferenceCodes.stream()
        .distinct()
        .map(byExternalReferenceCode::get)
        .filter(Objects::nonNull)
        .sorted(NEWEST_FIRST)
        .toList();
  }

  public Optional<News> getBySlug(Language language, String slug) {
    return Optional.ofNullable(bySlug.get(language).get(slug));
  }
}
