/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.contenttype.portlet;

import com.liferay.portal.kernel.exception.PortalException;
import com.liferay.portal.kernel.log.Log;
import com.liferay.portal.kernel.log.LogFactoryUtil;
import com.liferay.portal.kernel.portlet.bridges.mvc.MVCPortlet;
import com.liferay.portal.kernel.servlet.SessionErrors;
import com.liferay.portal.kernel.util.PortalUtil;
import fi.okm.jod.ohjaaja.cms.contenttype.constants.ContentTypePortletKeys;
import fi.okm.jod.ohjaaja.cms.contenttype.service.ContentTypeSyncTaskService;
import jakarta.portlet.ActionRequest;
import jakarta.portlet.ActionResponse;
import jakarta.portlet.MimeResponse;
import jakarta.portlet.Portlet;
import jakarta.portlet.PortletException;
import jakarta.portlet.RenderRequest;
import jakarta.portlet.RenderResponse;
import java.io.IOException;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

/** Starts the synchronization of the content types and shows the result of the latest one. */
@Component(
    property = {
      "com.liferay.portlet.css-class-wrapper=portlet-content-type-sync",
      "com.liferay.portlet.display-category=category.hidden",
      "com.liferay.portlet.preferences-owned-by-group=true",
      "com.liferay.portlet.private-request-attributes=false",
      "com.liferay.portlet.private-session-attributes=false",
      "com.liferay.portlet.remoteable=false",
      "com.liferay.portlet.render-weight=50",
      "com.liferay.portlet.use-default-template=true",
      "jakarta.portlet.display-name=Sisältötyypit",
      "jakarta.portlet.expiration-cache=0",
      "jakarta.portlet.init-param.always-display-default-configuration-icons=true",
      "jakarta.portlet.init-param.view-template=/view.jsp",
      "jakarta.portlet.name=" + ContentTypePortletKeys.CONTENT_TYPE_SYNC,
      "jakarta.portlet.resource-bundle=content.Language",
      "jakarta.portlet.security-role-ref=administrator",
      "jakarta.portlet.supports.mime-type=text/html",
      "jakarta.portlet.supported-locale=en_US,fi_FI"
    },
    service = Portlet.class)
public class ContentTypeSyncPortlet extends MVCPortlet {

  private static final Log log = LogFactoryUtil.getLog(ContentTypeSyncPortlet.class);

  @Reference private ContentTypeSyncTaskService contentTypeSyncTaskService;

  @Override
  public void doView(RenderRequest renderRequest, RenderResponse renderResponse)
      throws IOException, PortletException {
    var latestTask = contentTypeSyncTaskService.fetchLatest();
    renderRequest.setAttribute("latestTask", latestTask);
    renderRequest.setAttribute("running", contentTypeSyncTaskService.isRunning(latestTask));
    super.doView(renderRequest, renderResponse);
  }

  public void startSync(ActionRequest actionRequest, ActionResponse actionResponse)
      throws IOException {
    try {
      contentTypeSyncTaskService.start(PortalUtil.getUserId(actionRequest));
    } catch (PortalException e) {
      log.error("Failed to start the synchronization of the content types", e);
      SessionErrors.add(actionRequest, "contenttype.sync.error");
    }
    // Reloading the page would otherwise start the synchronization again
    actionResponse.sendRedirect(
        actionResponse.createRedirectURL(MimeResponse.Copy.NONE).toString());
  }
}
