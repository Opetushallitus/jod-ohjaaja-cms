/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.contenttype.client;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import fi.okm.jod.ohjaaja.cms.util.ContentType;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

public class ContentTypeClientTest {

  private static final String CLIENT_SECRET = "test-secret";
  private static final Duration TOKEN_LIFETIME = Duration.ofHours(1);

  private final List<Request> tokenRequests = Collections.synchronizedList(new ArrayList<>());
  private final List<Request> backendRequests = Collections.synchronizedList(new ArrayList<>());

  private HttpServer server;
  private volatile Instant now = Instant.parse("2026-01-01T00:00:00Z");
  private volatile int tokenStatus = 200;
  private volatile int backendStatus = 204;

  @Before
  public void setUp() throws IOException {
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.createContext(
        "/oauth2/token",
        exchange -> {
          tokenRequests.add(Request.of(exchange));
          respond(
              exchange,
              tokenStatus,
              tokenStatus == 200
                  ? "{\"access_token\":\"token-"
                      + tokenRequests.size()
                      + "\",\"expires_in\":"
                      + TOKEN_LIFETIME.toSeconds()
                      + ",\"token_type\":\"Bearer\"}"
                  : "{\"error\":\"invalid_client\"}");
        });
    server.createContext(
        "/ohjaaja/internal-api/sisallot/",
        exchange -> {
          backendRequests.add(Request.of(exchange));
          respond(exchange, backendStatus, "");
        });
    server.start();
  }

  @After
  public void tearDown() {
    server.stop(0);
  }

  @Test
  public void shouldPutTheTypeWithAClientCredentialsToken() throws Exception {
    createClient().putContentType("uutinen-1", ContentType.NEWS);

    var tokenRequest = tokenRequests.getFirst();
    assertEquals("POST", tokenRequest.method());
    assertEquals("grant_type=client_credentials", tokenRequest.body());
    assertEquals(
        "Basic "
            + Base64.getEncoder()
                .encodeToString(("client:" + CLIENT_SECRET).getBytes(StandardCharsets.UTF_8)),
        tokenRequest.authorization());

    var request = backendRequests.getFirst();
    assertEquals("PUT", request.method());
    assertEquals("/ohjaaja/internal-api/sisallot/uutinen-1", request.path());
    assertEquals("Bearer token-1", request.authorization());
    assertEquals("{\"tyyppi\":\"UUTINEN\"}", request.body());
  }

  @Test
  public void shouldEncodeTheExternalReferenceCode() throws Exception {
    createClient().putContentType("ä b?c", ContentType.ARTICLE);

    assertEquals(
        "/ohjaaja/internal-api/sisallot/%C3%A4%20b%3Fc", backendRequests.getFirst().path());
  }

  @Test
  public void shouldReuseTheTokenWhileItIsValid() throws Exception {
    var client = createClient();
    client.putContentType("a", ContentType.NEWS);
    now = now.plus(TOKEN_LIFETIME.dividedBy(2));
    client.putContentType("b", ContentType.NEWS);

    assertEquals(1, tokenRequests.size());
  }

  @Test
  public void shouldFetchANewTokenOnceTheOldOneHasExpired() throws Exception {
    var client = createClient();
    client.putContentType("a", ContentType.NEWS);
    var expiredToken = backendRequests.getLast().authorization();
    now = now.plus(TOKEN_LIFETIME);
    client.putContentType("b", ContentType.NEWS);

    assertNotEquals(expiredToken, backendRequests.getLast().authorization());
  }

  @Test
  public void shouldFetchANewTokenAfterTheBackendRejectsIt() throws Exception {
    var client = createClient();
    backendStatus = 401;
    assertThrows(IOException.class, () -> client.putContentType("a", ContentType.NEWS));
    var rejectedToken = backendRequests.getLast().authorization();

    backendStatus = 204;
    client.putContentType("a", ContentType.NEWS);

    assertNotEquals(rejectedToken, backendRequests.getLast().authorization());
  }

  @Test
  public void shouldFailWithTheStatusWhenTheBackendReturnsAnError() {
    backendStatus = 500;

    var e =
        assertThrows(IOException.class, () -> createClient().putContentType("a", ContentType.NEWS));

    assertTrue(e.getMessage(), e.getMessage().contains("500"));
  }

  @Test
  public void shouldFailWithTheReasonButNotTheSecretWhenTheTokenIsRefused() {
    tokenStatus = 400;

    var e =
        assertThrows(IOException.class, () -> createClient().putContentType("a", ContentType.NEWS));

    assertTrue(e.getMessage(), e.getMessage().contains("invalid_client"));
    assertFalse(e.getMessage(), e.getMessage().contains(CLIENT_SECRET));
  }

  @Test
  public void shouldNotRevealTheSecretWhenTheSettingsAreLogged() {
    assertFalse(settings(true).toString().contains(CLIENT_SECRET));
  }

  @Test
  public void shouldFailWhenTheBackendIsDown() {
    var client = new ContentTypeClient(() -> settings(false), () -> now);
    server.stop(0);

    assertThrows(IOException.class, () -> client.putContentType("a", ContentType.NEWS));
  }

  @Test
  public void shouldCallALocalBackendWithoutAToken() throws Exception {
    new ContentTypeClient(() -> settings(false), () -> now).putContentType("a", ContentType.NEWS);

    assertTrue(tokenRequests.isEmpty());
    assertNull(backendRequests.getFirst().authorization());
  }

  private ContentTypeClient createClient() {
    return new ContentTypeClient(() -> settings(true), () -> now);
  }

  private BackendSettings settings(boolean withToken) {
    var baseUrl = "http://localhost:" + server.getAddress().getPort();
    return new BackendSettings(
        baseUrl + "/ohjaaja/internal-api/sisallot",
        withToken ? baseUrl + "/oauth2/token" : null,
        "client",
        CLIENT_SECRET);
  }

  private static void respond(HttpExchange exchange, int status, String body) throws IOException {
    var bytes = body.getBytes(StandardCharsets.UTF_8);
    exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
    if (bytes.length > 0) {
      exchange.getResponseBody().write(bytes);
    }
    exchange.close();
  }

  private record Request(String method, String path, String authorization, String body) {

    static Request of(HttpExchange exchange) throws IOException {
      return new Request(
          exchange.getRequestMethod(),
          exchange.getRequestURI().getRawPath(),
          exchange.getRequestHeaders().getFirst("Authorization"),
          new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
    }
  }
}
