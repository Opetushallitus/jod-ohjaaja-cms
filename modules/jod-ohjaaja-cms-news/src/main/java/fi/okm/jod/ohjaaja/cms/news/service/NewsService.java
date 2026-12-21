/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.news.service;

import com.liferay.journal.model.JournalArticle;

/**
 * The published news of jod-ohjaaja-ui and their URLs, for the news API and the sitemap. The news
 * are read with the guest's permissions, whoever the caller is, as they are cached and shared.
 */
public interface NewsService {

  /**
   * The news published now that the guest may view, with their URLs; none while the NEWS feature is
   * off. Cached until a news article or its permissions change.
   */
  PublishedNews getPublishedNews();

  /** Whether the article is a news article of the site. */
  boolean isNews(JournalArticle article);

  /**
   * Drops the cached news on every node after the current transaction commits, and reads the NEWS
   * feature flag again on the next request.
   */
  void clearCache();
}
