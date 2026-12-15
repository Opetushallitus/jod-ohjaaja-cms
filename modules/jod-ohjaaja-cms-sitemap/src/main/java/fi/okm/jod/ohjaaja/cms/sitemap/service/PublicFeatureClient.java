/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.sitemap.service;

import com.liferay.portal.kernel.json.JSONException;
import com.liferay.portal.kernel.json.JSONFactoryUtil;
import com.liferay.portal.kernel.log.Log;
import com.liferay.portal.kernel.log.LogFactoryUtil;
import com.liferay.portal.kernel.util.PropsUtil;
import com.liferay.portal.kernel.util.Validator;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Reads the feature flags of jod-ohjaaja from the public API the UI uses, GET
 * /api/feature/{feature}, which needs no authentication. The sitemap follows the same flags as the
 * UI, so that it does not list pages the UI hides. Not the client of the comments moderation, which
 * uses the internal API with the token of the logged-in user: the sitemap is built without one.
 */
final class PublicFeatureClient {

  static final String BACKEND_URL_KEY = "ohjaaja.backend.url";

  private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
  private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(3);
  private static final Duration CALL_TIMEOUT = Duration.ofSeconds(5);

  private static final Log log = LogFactoryUtil.getLog(PublicFeatureClient.class);

  private final HttpClient httpClient =
      HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build();

  /**
   * Whether the feature is enabled, or empty if the flag could not be read, e.g. when the backend
   * is down. A failure is not the same as a disabled feature: the caller decides what to do.
   */
  Optional<Boolean> isEnabled(String feature) {
    return createRequest(feature).flatMap(this::fetch);
  }

  /** The request, or empty if the backend URL is not set or is malformed. */
  private Optional<HttpRequest> createRequest(String feature) {
    // Read on every call, as the property may change at runtime
    var backendUrl = PropsUtil.get(BACKEND_URL_KEY);
    if (Validator.isBlank(backendUrl)) {
      log.warn(BACKEND_URL_KEY + " is not set, cannot read the feature " + feature);
      return Optional.empty();
    }
    try {
      var uri = URI.create(backendUrl.strip().replaceAll("/+$", "") + "/api/feature/" + feature);
      return Optional.of(
          HttpRequest.newBuilder(uri)
              .timeout(REQUEST_TIMEOUT)
              .header("Accept", "application/json")
              .GET()
              .build());
    } catch (IllegalArgumentException e) {
      log.warn(BACKEND_URL_KEY + " is not a valid URL: " + backendUrl, e);
      return Optional.empty();
    }
  }

  /**
   * Sends the request and reads the flag from the response. Never throws: every failure, including
   * a call that does not complete in {@link #CALL_TIMEOUT}, is logged and gives an empty value.
   */
  private Optional<Boolean> fetch(HttpRequest request) {
    var exchange = httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString());
    try {
      // REQUEST_TIMEOUT only covers the headers, CALL_TIMEOUT also a stalled body. The timeout is
      // set on a copy, as only cancel aborts the exchange.
      return exchange
          .copy()
          .orTimeout(CALL_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)
          .thenApply(response -> parse(request.uri(), response))
          .exceptionally(
              e -> {
                log.warn("GET " + request.uri() + " failed", e);
                return Optional.empty();
              })
          .join();
    } finally {
      // Aborts the exchange if it is still running, so a stalled connection is not left open
      exchange.cancel(true);
    }
  }

  private static Optional<Boolean> parse(URI uri, HttpResponse<String> response) {
    if (response.statusCode() != 200) {
      log.warn("GET " + uri + " returned " + response.statusCode());
      return Optional.empty();
    }
    try {
      var json = JSONFactoryUtil.createJSONObject(response.body());
      if (!json.has("enabled")) {
        log.warn("GET " + uri + " returned no enabled field: " + response.body());
        return Optional.empty();
      }
      return Optional.of(json.getBoolean("enabled"));
    } catch (JSONException e) {
      log.warn("GET " + uri + " returned invalid JSON: " + response.body(), e);
      return Optional.empty();
    }
  }
}
