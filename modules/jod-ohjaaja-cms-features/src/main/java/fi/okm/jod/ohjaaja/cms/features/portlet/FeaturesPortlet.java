/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.features.portlet;

import com.liferay.portal.kernel.portlet.bridges.mvc.MVCPortlet;
import com.liferay.portal.kernel.servlet.SessionErrors;
import com.liferay.portal.kernel.servlet.SessionMessages;
import com.liferay.portal.kernel.util.ParamUtil;
import fi.okm.jod.ohjaaja.cms.features.client.Feature;
import fi.okm.jod.ohjaaja.cms.features.client.exception.FeaturesApiException;
import fi.okm.jod.ohjaaja.cms.features.constants.FeaturesPortletKeys;
import fi.okm.jod.ohjaaja.cms.features.service.FeatureFlagsService;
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

@Component(
    property = {
      "com.liferay.portlet.css-class-wrapper=portlet-features",
      "com.liferay.portlet.display-category=category.moderation",
      "com.liferay.portlet.preferences-owned-by-group=true",
      "com.liferay.portlet.private-request-attributes=false",
      "com.liferay.portlet.private-session-attributes=false",
      "com.liferay.portlet.remoteable=false",
      "com.liferay.portlet.render-weight=50",
      "com.liferay.portlet.use-default-template=true",
      "jakarta.portlet.display-name=Ominaisuudet",
      "jakarta.portlet.expiration-cache=0",
      "jakarta.portlet.init-param.always-display-default-configuration-icons=true",
      "jakarta.portlet.init-param.view-template=/view.jsp",
      "jakarta.portlet.name=" + FeaturesPortletKeys.FEATURES,
      "jakarta.portlet.resource-bundle=content.Language",
      "jakarta.portlet.security-role-ref=administrator,power-user",
      "jakarta.portlet.supports.mime-type=text/html",
      "jakarta.portlet.supported-locale=en_US,fi_FI"
    },
    service = Portlet.class)
public class FeaturesPortlet extends MVCPortlet {

  @Reference private FeatureFlagsService featureFlagsService;

  @Override
  public void doView(RenderRequest renderRequest, RenderResponse renderResponse)
      throws IOException, PortletException {
    try {
      renderRequest.setAttribute(
          "featureFlags", featureFlagsService.getFeatureFlags(renderRequest));
    } catch (FeaturesApiException e) {
      SessionErrors.add(renderRequest, "features.error.fetching");
    }

    super.doView(renderRequest, renderResponse);
  }

  public void setFeatureFlag(ActionRequest actionRequest, ActionResponse actionResponse)
      throws IOException {
    var enabled = ParamUtil.getBoolean(actionRequest, "enabled");
    try {
      var feature = Feature.valueOf(ParamUtil.getString(actionRequest, "feature"));
      featureFlagsService.updateFeatureFlag(actionRequest, feature, enabled);
      SessionMessages.add(
          actionRequest, enabled ? "features.success.enabled" : "features.success.disabled");
    } catch (IllegalArgumentException | FeaturesApiException e) {
      SessionErrors.add(actionRequest, "features.error.updating");
    }
    // Leaves the action URL, so that reloading the page does not toggle the flag again
    actionResponse.sendRedirect(
        actionResponse.createRedirectURL(MimeResponse.Copy.NONE).toString());
  }
}
