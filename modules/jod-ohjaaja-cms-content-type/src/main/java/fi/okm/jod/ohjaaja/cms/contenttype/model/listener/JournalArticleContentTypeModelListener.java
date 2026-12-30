/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.contenttype.model.listener;

import com.liferay.journal.model.JournalArticle;
import com.liferay.portal.kernel.log.Log;
import com.liferay.portal.kernel.log.LogFactoryUtil;
import com.liferay.portal.kernel.model.BaseModelListener;
import com.liferay.portal.kernel.model.ModelListener;
import fi.okm.jod.ohjaaja.cms.contenttype.service.ContentTypeNotifier;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

/** Notifies the backend when a content is published, also on schedule, or edited. */
@Component(service = ModelListener.class)
public class JournalArticleContentTypeModelListener extends BaseModelListener<JournalArticle> {

  private static final Log log =
      LogFactoryUtil.getLog(JournalArticleContentTypeModelListener.class);

  @Reference private ContentTypeNotifier contentTypeNotifier;

  @Override
  public void onAfterCreate(JournalArticle article) {
    notifyBackend(article);
  }

  @Override
  public void onAfterUpdate(JournalArticle originalArticle, JournalArticle article) {
    notifyBackend(article);
  }

  // An exception thrown by a model listener would prevent the publication
  private void notifyBackend(JournalArticle article) {
    try {
      contentTypeNotifier.notifyIfPublished(article);
    } catch (RuntimeException e) {
      log.error("Failed to tell the backend the type of " + article.getExternalReferenceCode(), e);
    }
  }
}
