/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.features.service;

import static fi.okm.jod.ohjaaja.cms.features.util.TokenUtil.getToken;

import fi.okm.jod.ohjaaja.cms.features.client.Feature;
import fi.okm.jod.ohjaaja.cms.features.client.FeaturesApiClient;
import fi.okm.jod.ohjaaja.cms.features.client.exception.FeaturesApiException;
import jakarta.portlet.PortletRequest;
import java.util.Map;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

@Component(service = FeatureFlagsService.class)
public class FeatureFlagsService {
  @Reference private FeaturesApiClient featuresApiClient;
  @Reference private AuditService auditService;

  public Map<Feature, Boolean> getFeatureFlags(PortletRequest portletRequest)
      throws FeaturesApiException {
    return featuresApiClient.getFeatureFlags(getToken(portletRequest));
  }

  public boolean isFeatureEnabled(PortletRequest portletRequest, Feature feature)
      throws FeaturesApiException {
    return getFeatureFlags(portletRequest).get(feature);
  }

  public void updateFeatureFlag(PortletRequest portletRequest, Feature feature, boolean enabled)
      throws FeaturesApiException {
    featuresApiClient.setFeatureFlag(feature, enabled, getToken(portletRequest));
    var eventType =
        enabled
            ? "feature-flag-" + feature.name() + "-enabled"
            : "feature-flag-" + feature.name() + "-disabled";
    auditService.audit(eventType, portletRequest);
  }
}
