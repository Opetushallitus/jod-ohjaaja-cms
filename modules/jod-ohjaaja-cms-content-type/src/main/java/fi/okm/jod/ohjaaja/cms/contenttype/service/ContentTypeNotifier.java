/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.contenttype.service;

import com.liferay.dynamic.data.mapping.service.DDMStructureLocalService;
import com.liferay.journal.constants.JournalArticleConstants;
import com.liferay.journal.model.JournalArticle;
import com.liferay.portal.kernel.transaction.TransactionCommitCallbackUtil;
import fi.okm.jod.ohjaaja.cms.contenttype.client.ContentTypeClient;
import fi.okm.jod.ohjaaja.cms.util.JodOhjaajaCmsUtil;
import java.time.Duration;
import java.util.List;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Deactivate;
import org.osgi.service.component.annotations.Reference;

/** Tells the backend the type of a content when it is published or edited. */
@Component(service = ContentTypeNotifier.class)
public class ContentTypeNotifier {

  // Together long enough for the backend to restart
  private static final List<Duration> RETRY_DELAYS =
      List.of(Duration.ofSeconds(10), Duration.ofMinutes(1), Duration.ofMinutes(5));

  @Reference private ContentTypeClient contentTypeClient;
  @Reference private DDMStructureLocalService ddmStructureLocalService;
  @Reference private JodOhjaajaCmsUtil jodOhjaajaCmsUtil;

  private ContentTypeQueue queue;

  @Activate
  protected void activate() {
    queue =
        new ContentTypeQueue(
            (externalReferenceCode, contentType) -> {
              // The setting may have been removed while a retry was waiting
              if (contentTypeClient.isEnabled()) {
                contentTypeClient.putContentType(externalReferenceCode, contentType);
              }
            },
            RETRY_DELAYS);
  }

  @Deactivate
  protected void deactivate() {
    queue.close();
  }

  /** Sends the type of an approved article of the JOD site in the background after the commit. */
  public void notifyIfPublished(JournalArticle article) {
    if (!article.isApproved()
        // The default values of structures are stored as articles too
        || article.getClassNameId() != JournalArticleConstants.CLASS_NAME_ID_DEFAULT
        || !contentTypeClient.isEnabled()
        || article.getGroupId() != jodOhjaajaCmsUtil.getJodOhjaajaCmsGroup().getGroupId()) {
      return;
    }
    var externalReferenceCode = article.getExternalReferenceCode();
    var contentType =
        StructureContentTypes.getContentType(ddmStructureLocalService, article.getDDMStructureId());
    TransactionCommitCallbackUtil.registerCallback(
        () -> {
          queue.add(externalReferenceCode, contentType);
          return null;
        });
  }
}
