/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.contenttype.client;

import com.liferay.portal.kernel.util.PropsUtil;
import com.liferay.portal.kernel.util.Validator;

/**
 * How to call the internal API of the backend.
 *
 * @param contentTypesUrl the URL of the content types, or null if they are not sent to the backend
 * @param tokenUrl the token endpoint of Cognito, or null to call a local backend without a token
 */
record BackendSettings(
    String contentTypesUrl, String tokenUrl, String clientId, String clientSecret) {

  static BackendSettings read() {
    var backendUrl = PropsUtil.get("ohjaaja.backend.url");
    var path = PropsUtil.get("ohjaaja.backend.content.types.api.path");
    return new BackendSettings(
        Validator.isBlank(backendUrl) || Validator.isBlank(path) ? null : backendUrl + path,
        // Not portal properties, which Server Administration shows to the administrators
        System.getenv("JOD_BACKEND_TOKEN_URL"),
        System.getenv("JOD_BACKEND_CLIENT_ID"),
        System.getenv("JOD_BACKEND_CLIENT_SECRET"));
  }

  boolean isEnabled() {
    return contentTypesUrl != null;
  }

  boolean usesToken() {
    return !Validator.isBlank(tokenUrl);
  }

  /** Leaves out the client secret. */
  @Override
  public String toString() {
    return "BackendSettings[contentTypesUrl=" + contentTypesUrl + ", tokenUrl=" + tokenUrl + "]";
  }
}
