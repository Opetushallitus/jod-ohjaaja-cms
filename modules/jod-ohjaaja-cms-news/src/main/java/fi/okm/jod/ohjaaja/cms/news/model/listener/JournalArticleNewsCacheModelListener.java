/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.news.model.listener;

import com.liferay.journal.model.JournalArticle;
import com.liferay.portal.kernel.model.ModelListener;
import org.osgi.service.component.annotations.Component;

/**
 * Publishing, updating, expiring and deleting a news article. A scheduled article is published and
 * an expired one taken down by Liferay's check of the articles, which changes their status.
 */
@Component(service = ModelListener.class)
public class JournalArticleNewsCacheModelListener
    extends BaseNewsCacheModelListener<JournalArticle> {

  // Only the latest approved version is shown, so saving a draft does not affect the news
  @Override
  protected boolean affectsNews(JournalArticle journalArticle) {
    return !journalArticle.isDraft() && newsService.isNews(journalArticle);
  }
}
