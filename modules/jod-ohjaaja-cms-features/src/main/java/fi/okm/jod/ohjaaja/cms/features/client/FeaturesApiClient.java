/*
 * Copyright (c) 2025 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.features.client;

import com.liferay.portal.kernel.log.Log;
import com.liferay.portal.kernel.log.LogFactoryUtil;
import com.liferay.portal.kernel.util.PropsUtil;
import fi.okm.jod.ohjaaja.cms.features.client.exception.FeaturesApiException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import org.osgi.service.component.annotations.Component;

@Component(service = FeaturesApiClient.class)
public class FeaturesApiClient {
  private static final Log log = LogFactoryUtil.getLog(FeaturesApiClient.class);

  private static final Duration CONNECTION_TIMEOUT = Duration.ofSeconds(30);
  private static final Duration READ_TIMEOUT = Duration.ofSeconds(30);

  private static final String API_BASE_PATH = "/internal-api/features";
  private static final String API_URL = PropsUtil.get("ohjaaja.backend.url") + API_BASE_PATH;

  private final HttpClient httpClient =
      HttpClient.newBuilder().connectTimeout(CONNECTION_TIMEOUT).build();

  public void setFeatureFlag(Feature feature, boolean enabled, String token)
      throws FeaturesApiException {
    var url = API_URL + "/" + feature + "?enabled=" + enabled;
    log.info("Setting feature toggle: " + feature + " to " + enabled);
    send(createRequestBuilder(url, token).PUT(HttpRequest.BodyPublishers.noBody()).build());
  }

  /** The state of every {@link Feature}: a feature the backend has no flag for is disabled. */
  public Map<Feature, Boolean> getFeatureFlags(String token) throws FeaturesApiException {
    var body = send(createRequestBuilder(API_URL, token).GET().build());
    try {
      return FeatureFlagsReader.read(body);
    } catch (FeaturesApiException e) {
      log.error("Failed to read feature flags", e);
      throw e;
    }
  }

  private static HttpRequest.Builder createRequestBuilder(String url, String token) {
    return HttpRequest.newBuilder()
        .timeout(READ_TIMEOUT)
        .uri(URI.create(url))
        .header("Accept", "application/json")
        .header("Authorization", "Bearer " + token);
  }

  private String send(HttpRequest request) throws FeaturesApiException {
    var target = request.method() + " " + request.uri();
    try {
      var response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() / 100 != 2) {
        throw new FeaturesApiException(
            "Got incorrect status code when sending "
                + target
                + " - Status code: "
                + response.statusCode()
                + ", Response: "
                + response.body());
      }
      return response.body();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      log.error("Interrupted while sending " + target, e);
      throw new FeaturesApiException(e);
    } catch (FeaturesApiException e) {
      log.error(e.getMessage());
      throw e;
    } catch (Exception e) {
      log.error("Error while sending " + target, e);
      throw new FeaturesApiException(e);
    }
  }
}
