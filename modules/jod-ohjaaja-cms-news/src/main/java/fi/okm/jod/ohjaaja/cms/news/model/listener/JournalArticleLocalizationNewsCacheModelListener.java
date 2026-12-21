/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.news.model.listener;

import com.liferay.journal.model.JournalArticleLocalization;
import com.liferay.journal.service.JournalArticleLocalService;
import com.liferay.portal.kernel.model.ModelListener;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

/**
 * The titles of an article version. Deleting a translation removes its title and field values from
 * the approved version in place, without updating the article itself.
 */
@Component(service = ModelListener.class)
public class JournalArticleLocalizationNewsCacheModelListener
    extends BaseNewsCacheModelListener<JournalArticleLocalization> {

  @Reference private JournalArticleLocalService journalArticleLocalService;

  @Override
  protected boolean affectsNews(JournalArticleLocalization localization) {
    // The version the title belongs to, by its primary key
    var article = journalArticleLocalService.fetchJournalArticle(localization.getArticlePK());
    return article != null && !article.isDraft() && newsService.isNews(article);
  }
}
