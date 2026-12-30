/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.contenttype.client;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Sends a request with a time limit that also covers a stalled response body. */
final class HttpCall {

  private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);
  private static final Duration CALL_TIMEOUT = Duration.ofSeconds(10);

  private HttpCall() {}

  static HttpClient createClient() {
    return HttpClient.newBuilder()
        // The default asks for an upgrade to HTTP/2 in every plain text request
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(CONNECT_TIMEOUT)
        .build();
  }

  static HttpResponse<String> send(HttpClient httpClient, HttpRequest request)
      throws IOException, InterruptedException {
    var exchange = httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString());
    try {
      return exchange.get(CALL_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
    } catch (ExecutionException e) {
      throw new IOException(describe(request) + " failed", e.getCause());
    } catch (TimeoutException e) {
      throw new IOException(describe(request) + " did not complete in " + CALL_TIMEOUT, e);
    } finally {
      // The timeout alone would leave a stalled connection open
      exchange.cancel(true);
    }
  }

  static String describe(HttpRequest request) {
    return request.method() + " " + request.uri();
  }
}
