/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.contenttype.client;

import fi.okm.jod.ohjaaja.cms.util.ContentType;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.InstantSource;
import java.util.function.Supplier;
import org.osgi.service.component.annotations.Component;

/** Tells the types of the contents to the internal API of the backend. */
@Component(service = ContentTypeClient.class)
public class ContentTypeClient {

  private final HttpClient httpClient = HttpCall.createClient();
  private final Supplier<BackendSettings> settingsSupplier;
  private final BackendTokenProvider tokenProvider;

  public ContentTypeClient() {
    this(BackendSettings::read, InstantSource.system());
  }

  ContentTypeClient(Supplier<BackendSettings> settingsSupplier, InstantSource clock) {
    this.settingsSupplier = settingsSupplier;
    this.tokenProvider = new BackendTokenProvider(httpClient, clock);
  }

  public boolean isEnabled() {
    return settingsSupplier.get().isEnabled();
  }

  /**
   * Stores the type of the content in the backend, replacing the earlier one.
   *
   * @throws IOException if the backend did not accept the type or could not be reached
   */
  public void putContentType(String externalReferenceCode, ContentType contentType)
      throws IOException, InterruptedException {
    var settings = settingsSupplier.get();
    if (!settings.isEnabled()) {
      throw new IOException("The URL of the content types in the backend is not set");
    }
    var request =
        HttpRequest.newBuilder(
                URI.create(settings.contentTypesUrl() + "/" + encode(externalReferenceCode)))
            .header("Content-Type", "application/json")
            .PUT(
                HttpRequest.BodyPublishers.ofString(
                    "{\"tyyppi\":\"" + toTyyppi(contentType) + "\"}"));
    var token = settings.usesToken() ? tokenProvider.getToken(settings) : null;
    if (token != null) {
      request.header("Authorization", "Bearer " + token);
    }

    var response = HttpCall.send(httpClient, request.build());
    if (response.statusCode() == 401 && token != null) {
      tokenProvider.discard(token);
    }
    if (response.statusCode() != 204) {
      throw new IOException(
          HttpCall.describe(request.build())
              + " returned "
              + response.statusCode()
              + (token == null ? " (sent without a token)" : ""));
    }
  }

  private static String toTyyppi(ContentType contentType) {
    return switch (contentType) {
      case ARTICLE -> "ARTIKKELI";
      case NEWS -> "UUTINEN";
    };
  }

  private static String encode(String value) {
    return URLEncoder.encode(value, StandardCharsets.UTF_8)
        .replace("+", "%20"); // URLEncoder is for forms
  }
}
