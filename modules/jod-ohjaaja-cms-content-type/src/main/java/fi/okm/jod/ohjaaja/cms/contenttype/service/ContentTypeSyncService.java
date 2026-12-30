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
import com.liferay.journal.service.JournalArticleLocalService;
import com.liferay.portal.kernel.dao.orm.ProjectionFactoryUtil;
import com.liferay.portal.kernel.dao.orm.RestrictionsFactoryUtil;
import com.liferay.portal.kernel.log.Log;
import com.liferay.portal.kernel.log.LogFactoryUtil;
import fi.okm.jod.ohjaaja.cms.contenttype.client.ContentTypeClient;
import fi.okm.jod.ohjaaja.cms.util.ContentType;
import fi.okm.jod.ohjaaja.cms.util.JodOhjaajaCmsUtil;
import fi.okm.jod.ohjaaja.cms.util.JournalArticleQueryUtil;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

/** Tells the backend the types of all published contents. */
@Component(service = ContentTypeSyncService.class)
public class ContentTypeSyncService {

  // The backend is considered to be down after this many
  private static final int MAX_CONSECUTIVE_FAILURES = 5;

  private static final Log log = LogFactoryUtil.getLog(ContentTypeSyncService.class);

  @Reference private ContentTypeClient contentTypeClient;
  @Reference private DDMStructureLocalService ddmStructureLocalService;
  @Reference private JodOhjaajaCmsUtil jodOhjaajaCmsUtil;
  @Reference private JournalArticleLocalService journalArticleLocalService;

  /** Sends each type once, without retries. Can be run again at any time. */
  public Result syncAll() throws InterruptedException {
    var contents = getPublishedContents();
    var sent = 0;
    var failed = new ArrayList<String>();
    var consecutiveFailures = 0;
    for (var content : contents) {
      try {
        contentTypeClient.putContentType(content.externalReferenceCode(), content.contentType());
        sent++;
        consecutiveFailures = 0;
      } catch (IOException | RuntimeException e) {
        log.warn("Failed to tell the backend the type of " + content.externalReferenceCode(), e);
        failed.add(content.externalReferenceCode());
        consecutiveFailures++;
        if (consecutiveFailures == MAX_CONSECUTIVE_FAILURES) {
          break;
        }
      }
    }
    var result = new Result(contents.size(), sent, List.copyOf(failed));
    log.info(result.describe());
    return result;
  }

  private List<Content> getPublishedContents() {
    // Only the columns needed, as the content of an article may be large
    List<Object[]> rows =
        journalArticleLocalService.dynamicQuery(
            JournalArticleQueryUtil.getLatestApprovedVersionsQuery(journalArticleLocalService)
                .add(
                    RestrictionsFactoryUtil.eq(
                        "groupId", jodOhjaajaCmsUtil.getJodOhjaajaCmsGroup().getGroupId()))
                .setProjection(
                    ProjectionFactoryUtil.projectionList()
                        .add(ProjectionFactoryUtil.property("externalReferenceCode"))
                        .add(ProjectionFactoryUtil.property("DDMStructureId"))));

    var contentTypes = new HashMap<Long, ContentType>();
    return rows.stream()
        .map(
            row ->
                new Content(
                    (String) row[0],
                    contentTypes.computeIfAbsent(
                        (Long) row[1],
                        structureId ->
                            StructureContentTypes.getContentType(
                                ddmStructureLocalService, structureId))))
        .toList();
  }

  /**
   * @param total the number of published contents
   * @param sent the number of contents whose type the backend stored
   * @param failed the external reference codes of the contents whose type could not be sent
   */
  public record Result(int total, int sent, List<String> failed) {

    public boolean isComplete() {
      return sent == total;
    }

    public String describe() {
      var description = "Sent the types of " + sent + " of " + total + " published contents.";
      if (!failed.isEmpty()) {
        description += " Failed: " + String.join(", ", failed) + ".";
      }
      if (sent + failed.size() < total) {
        description += " Stopped after " + MAX_CONSECUTIVE_FAILURES + " failures in a row.";
      }
      return description;
    }
  }

  private record Content(String externalReferenceCode, ContentType contentType) {}
}
