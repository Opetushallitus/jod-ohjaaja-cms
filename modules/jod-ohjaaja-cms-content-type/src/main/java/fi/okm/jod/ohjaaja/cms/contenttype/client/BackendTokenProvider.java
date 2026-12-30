/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.contenttype.client;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.Base64;

/** Fetches access tokens with the client credentials of the CMS and caches them. */
final class BackendTokenProvider {

  // So that a token does not expire on its way to the backend
  private static final Duration EXPIRATION_MARGIN = Duration.ofMinutes(1);

  private final HttpClient httpClient;
  private final InstantSource clock;
  private final ObjectMapper objectMapper = new ObjectMapper();

  private Token token;

  BackendTokenProvider(HttpClient httpClient, InstantSource clock) {
    this.httpClient = httpClient;
    this.clock = clock;
  }

  synchronized String getToken(BackendSettings settings) throws IOException, InterruptedException {
    if (token == null || !clock.instant().isBefore(token.usableUntil())) {
      token = fetchToken(settings);
    }
    return token.value();
  }

  /** Removes the token from the cache, unless it has already been replaced. */
  synchronized void discard(String rejectedToken) {
    if (token != null && token.value().equals(rejectedToken)) {
      token = null;
    }
  }

  private Token fetchToken(BackendSettings settings) throws IOException, InterruptedException {
    var credentials = settings.clientId() + ":" + settings.clientSecret();
    var request =
        HttpRequest.newBuilder(URI.create(settings.tokenUrl()))
            .header(
                "Authorization",
                "Basic "
                    + Base64.getEncoder()
                        .encodeToString(credentials.getBytes(StandardCharsets.UTF_8)))
            .header("Content-Type", "application/x-www-form-urlencoded")
            .header("Accept", "application/json")
            // Without a scope, the token has every scope the client is allowed to use
            .POST(HttpRequest.BodyPublishers.ofString("grant_type=client_credentials"))
            .build();
    var requestedAt = clock.instant();
    var response = HttpCall.send(httpClient, request);
    if (response.statusCode() != 200) {
      throw new IOException(
          HttpCall.describe(request)
              + " returned "
              + response.statusCode()
              + ": "
              + response.body());
    }
    return parse(response.body(), requestedAt);
  }

  private Token parse(String body, Instant requestedAt) throws IOException {
    try {
      var json = objectMapper.readTree(body);
      var value = json.path("access_token").asText("");
      if (!value.isEmpty()) {
        var lifetime = Duration.ofSeconds(json.path("expires_in").asLong(0));
        return new Token(value, requestedAt.plus(lifetime).minus(EXPIRATION_MARGIN));
      }
    } catch (JsonProcessingException e) {
      // No cause below, as its message may quote the token
    }
    throw new IOException("The response of the token endpoint has no access token");
  }

  private record Token(String value, Instant usableUntil) {}
}
