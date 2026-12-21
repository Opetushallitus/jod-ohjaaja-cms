/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.util;

import com.liferay.journal.constants.JournalArticleConstants;
import com.liferay.journal.model.JournalArticle;
import com.liferay.journal.service.JournalArticleLocalService;
import com.liferay.portal.kernel.dao.orm.DynamicQuery;
import com.liferay.portal.kernel.dao.orm.DynamicQueryFactoryUtil;
import com.liferay.portal.kernel.dao.orm.ProjectionFactoryUtil;
import com.liferay.portal.kernel.dao.orm.PropertyFactoryUtil;
import com.liferay.portal.kernel.dao.orm.RestrictionsFactoryUtil;
import com.liferay.portal.kernel.workflow.WorkflowConstants;

/** Queries of web content articles shared by the public APIs. */
public final class JournalArticleQueryUtil {

  private JournalArticleQueryUtil() {}

  /**
   * The latest approved version of each web content article, without scheduled and expired ones and
   * without the default values of structures, which are stored as articles too.
   */
  public static DynamicQuery getLatestApprovedVersionsQuery(
      JournalArticleLocalService journalArticleLocalService) {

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
}
