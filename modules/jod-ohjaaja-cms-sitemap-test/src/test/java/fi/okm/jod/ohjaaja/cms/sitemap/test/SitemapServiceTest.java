/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.sitemap.test;

import com.liferay.arquillian.extension.junit.bridge.junit.Arquillian;
import com.liferay.dynamic.data.mapping.form.field.type.constants.DDMFormFieldTypeConstants;
import com.liferay.dynamic.data.mapping.model.DDMForm;
import com.liferay.dynamic.data.mapping.model.DDMFormField;
import com.liferay.dynamic.data.mapping.model.DDMFormLayout;
import com.liferay.dynamic.data.mapping.model.DDMFormLayoutColumn;
import com.liferay.dynamic.data.mapping.model.DDMFormLayoutPage;
import com.liferay.dynamic.data.mapping.model.DDMFormLayoutRow;
import com.liferay.dynamic.data.mapping.model.DDMStructure;
import com.liferay.dynamic.data.mapping.model.DDMStructureConstants;
import com.liferay.dynamic.data.mapping.model.LocalizedValue;
import com.liferay.dynamic.data.mapping.service.DDMStructureLocalService;
import com.liferay.dynamic.data.mapping.storage.DDMFormFieldValue;
import com.liferay.dynamic.data.mapping.storage.DDMFormValues;
import com.liferay.dynamic.data.mapping.storage.StorageType;
import com.liferay.dynamic.data.mapping.util.DDM;
import com.liferay.journal.model.JournalArticle;
import com.liferay.journal.service.JournalArticleLocalService;
import com.liferay.journal.service.JournalFolderLocalService;
import com.liferay.journal.util.JournalConverter;
import com.liferay.portal.kernel.security.permission.PermissionChecker;
import com.liferay.portal.kernel.security.permission.PermissionCheckerFactory;
import com.liferay.portal.kernel.security.permission.PermissionThreadLocal;
import com.liferay.portal.kernel.service.ServiceContext;
import com.liferay.portal.kernel.test.util.ServiceContextTestUtil;
import com.liferay.portal.kernel.test.util.TestPropsValues;
import com.liferay.portal.kernel.util.PortalUtil;
import com.liferay.portal.kernel.util.PropsUtil;
import com.liferay.portal.kernel.util.StringUtil;
import com.liferay.portal.kernel.util.Validator;
import com.liferay.portal.kernel.workflow.WorkflowConstants;
import com.liferay.portal.security.service.access.policy.service.SAPEntryLocalService;
import com.liferay.portal.test.rule.Inject;
import com.liferay.portal.test.rule.LiferayIntegrationTestRule;
import com.liferay.site.navigation.model.SiteNavigationMenuItem;
import com.liferay.site.navigation.service.SiteNavigationMenuItemLocalService;
import com.liferay.site.navigation.service.SiteNavigationMenuLocalService;
import fi.okm.jod.ohjaaja.cms.navigation.dto.NavigationItemDto;
import fi.okm.jod.ohjaaja.cms.navigation.service.NavigationService;
import fi.okm.jod.ohjaaja.cms.news.model.Language;
import fi.okm.jod.ohjaaja.cms.news.service.NewsService;
import fi.okm.jod.ohjaaja.cms.sitemap.service.SitemapService;
import fi.okm.jod.ohjaaja.cms.util.JodOhjaajaCmsUtil;
import fi.okm.jod.ohjaaja.cms.util.StructureInitializer;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.AfterClass;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Integration tests for SitemapService. The tests run with an admin permission checker, like a
 * request with a logged-in user's cookies: the sitemap must still show only what the guest sees.
 */
@RunWith(Arquillian.class)
public class SitemapServiceTest {

  @ClassRule @Rule
  public static final LiferayIntegrationTestRule liferayIntegrationTestRule =
      new LiferayIntegrationTestRule();

  private static final Locale FI = Locale.of("fi", "FI");
  private static final Locale SV = Locale.of("sv", "SE");
  private static final Locale EN = Locale.US;
  private static final String FRONTEND_URL_KEY = "ohjaaja.frontend.url";
  private static final String BACKEND_URL_KEY = "ohjaaja.backend.url";

  @Inject private static SitemapService sitemapService;
  @Inject private static NavigationService navigationService;
  @Inject private static NewsService newsService;
  @Inject private static JournalArticleLocalService journalArticleLocalService;
  @Inject private static JournalFolderLocalService journalFolderLocalService;
  @Inject private static DDMStructureLocalService ddmStructureLocalService;
  @Inject private static SiteNavigationMenuItemLocalService siteNavigationMenuItemLocalService;
  @Inject private static SiteNavigationMenuLocalService siteNavigationMenuLocalService;
  @Inject private static JodOhjaajaCmsUtil jodOhjaajaCmsUtil;
  @Inject private static PermissionCheckerFactory permissionCheckerFactory;
  @Inject private static SAPEntryLocalService sapEntryLocalService;
  @Inject private static JournalConverter journalConverter;
  @Inject private static DDM ddm;

  private static PermissionChecker originalPermissionChecker;
  private static DDMStructure structure;
  private static long groupId;
  private static long menuId;
  private static String frontendUrl;
  private static String originalFrontendUrl;
  private static String originalBackendUrl;
  private static ServerSocket fakeBackend;

  /** The answer of the fake backend: "true", "false", or "error" for a 500. */
  private static volatile String newsFlag = "true";

  private static volatile CountDownLatch stallReleased = new CountDownLatch(1);

  private final List<SiteNavigationMenuItem> menuItems = new ArrayList<>();
  private final List<JournalArticle> articles = new ArrayList<>();

  @BeforeClass
  public static void setUpClass() throws Exception {
    groupId = jodOhjaajaCmsUtil.getJodOhjaajaCmsGroup().getGroupId();
    // The test image has no portal-ext.properties of an environment
    originalFrontendUrl = PropsUtil.get(FRONTEND_URL_KEY);
    if (Validator.isBlank(originalFrontendUrl)) {
      PropsUtil.set(FRONTEND_URL_KEY, "http://localhost:8180/ohjaaja");
    }
    frontendUrl = PropsUtil.get(FRONTEND_URL_KEY);

    // The NEWS feature flag is read from the backend, which the test image does not have
    originalBackendUrl = PropsUtil.get(BACKEND_URL_KEY);
    fakeBackend = startFakeBackend();
    PropsUtil.set(BACKEND_URL_KEY, "http://localhost:" + fakeBackend.getLocalPort() + "/ohjaaja");

    originalPermissionChecker = PermissionThreadLocal.getPermissionChecker();
    PermissionThreadLocal.setPermissionChecker(
        permissionCheckerFactory.create(TestPropsValues.getUser()));

    var serviceContext = getServiceContext(true);
    // The menu the navigation uses, created on startup
    menuId =
        siteNavigationMenuLocalService
            .getSiteNavigationMenuByExternalReferenceCode(
                NavigationService.NAVIGATION_MENU_EXTERNAL_REFERENCE_CODE, groupId)
            .getSiteNavigationMenuId();

    structure = addStructure(serviceContext);
  }

  /** A structure like the article structure of the site, with ingress and content fields. */
  private static DDMStructure addStructure(ServiceContext serviceContext) throws Exception {
    var ddmForm = new DDMForm();
    ddmForm.setAvailableLocales(Set.of(FI, SV, EN));
    ddmForm.setDefaultLocale(FI);
    var layoutRows = new ArrayList<DDMFormLayoutRow>();
    for (var fieldName : List.of("ingress", "content")) {
      var field =
          new DDMFormField(
              fieldName,
              "content".equals(fieldName)
                  ? DDMFormFieldTypeConstants.RICH_TEXT
                  : DDMFormFieldTypeConstants.TEXT);
      field.setLocalizable(true);
      field.setDataType("content".equals(fieldName) ? "html" : "string");
      field.setIndexType("text");
      field.setFieldReference(fieldName);
      var label = new LocalizedValue(FI);
      for (var locale : List.of(FI, SV, EN)) {
        label.addString(locale, fieldName);
      }
      field.setLabel(label);
      ddmForm.addDDMFormField(field);

      var layoutRow = new DDMFormLayoutRow();
      layoutRow.setDDMFormLayoutColumns(List.of(new DDMFormLayoutColumn(12, fieldName)));
      layoutRows.add(layoutRow);
    }

    var layoutPage = new DDMFormLayoutPage();
    layoutPage.setTitle(new LocalizedValue(FI));
    layoutPage.setDescription(new LocalizedValue(FI));
    layoutPage.setDDMFormLayoutRows(layoutRows);
    var layout = new DDMFormLayout();
    layout.setDefaultLocale(FI);
    layout.setDDMFormLayoutPages(List.of(layoutPage));
    layout.setPaginationMode(DDMFormLayout.SINGLE_PAGE_MODE);

    var structureKey = "SITEMAP_TEST_STRUCTURE_" + System.currentTimeMillis();
    return ddmStructureLocalService.addStructure(
        structureKey,
        TestPropsValues.getUserId(),
        groupId,
        0,
        PortalUtil.getClassNameId(JournalArticle.class.getName()),
        structureKey,
        Map.of(FI, "Sitemap test structure"),
        Map.of(),
        ddmForm,
        layout,
        StorageType.DEFAULT.toString(),
        DDMStructureConstants.TYPE_DEFAULT,
        serviceContext);
  }

  @AfterClass
  public static void tearDownClass() throws Exception {
    try {
      if (structure != null) {
        ddmStructureLocalService.deleteStructure(structure);
      }
    } finally {
      PermissionThreadLocal.setPermissionChecker(originalPermissionChecker);
      if (Validator.isBlank(originalFrontendUrl)) {
        PropsUtil.set(FRONTEND_URL_KEY, "");
      }
      PropsUtil.set(BACKEND_URL_KEY, originalBackendUrl != null ? originalBackendUrl : "");
      fakeBackend.close();
      sitemapService.clearCache();
      newsService.clearCache();
    }
  }

  /**
   * Answers GET /ohjaaja/api/feature/NEWS like jod-ohjaaja, with the value of {@link #newsFlag},
   * and any other request with 404. With "error" it answers 500, like a backend that is down, and
   * with "stall" it sends the headers and then stalls in the body until the test is over.
   */
  private static ServerSocket startFakeBackend() throws IOException {
    var serverSocket = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
    var thread =
        new Thread(
            () -> {
              while (!serverSocket.isClosed()) {
                try {
                  var socket = serverSocket.accept();
                  // Each in its own thread, so that a stalled answer does not hold up the others
                  var answerer =
                      new Thread(
                          () -> {
                            try (socket) {
                              answer(socket);
                            } catch (IOException e) {
                              // The client went away
                            }
                          },
                          "sitemap-test-fake-backend-answer");
                  answerer.setDaemon(true);
                  answerer.start();
                } catch (IOException e) {
                  // Closed after the tests
                }
              }
            },
            "sitemap-test-fake-backend");
    thread.setDaemon(true);
    thread.start();
    return serverSocket;
  }

  private static void answer(Socket socket) throws IOException {
    var reader =
        new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
    var requestLine = reader.readLine();
    // The headers, up to the empty line
    var line = reader.readLine();
    while (line != null && !line.isEmpty()) {
      line = reader.readLine();
    }

    var flag = newsFlag;
    var found = requestLine != null && requestLine.startsWith("GET /ohjaaja/api/feature/NEWS ");
    String status;
    String body;
    if (!found) {
      status = "HTTP/1.1 404 Not Found";
      body = "{\"error\":\"not found\"}";
    } else if ("stall".equals(flag)) {
      stall(socket);
      return;
    } else if ("error".equals(flag)) {
      status = "HTTP/1.1 500 Internal Server Error";
      body = "{\"error\":\"internal\"}";
    } else {
      status = "HTTP/1.1 200 OK";
      body = "{\"feature\":\"NEWS\",\"enabled\":" + flag + "}";
    }
    var bytes = body.getBytes(StandardCharsets.UTF_8);
    var out = socket.getOutputStream();
    out.write(
        (status
                + "\r\nContent-Type: application/json\r\nContent-Length: "
                + bytes.length
                + "\r\nConnection: close\r\n\r\n")
            .getBytes(StandardCharsets.US_ASCII));
    out.write(bytes);
    out.flush();
  }

  private static void stall(Socket socket) throws IOException {
    var out = socket.getOutputStream();
    out.write(
        ("""
            HTTP/1.1 200 OK\r
            Content-Type: application/json\r
            Content-Length: 100\r
            Connection: close\r
            \r
            {"feature":""")
            .getBytes(StandardCharsets.US_ASCII));
    out.flush();
    try {
      // Until the test is over, at most a minute
      if (!stallReleased.await(1, TimeUnit.MINUTES)) {
        throw new IOException("Stalled for a minute");
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  @After
  public void tearDown() throws Exception {
    newsFlag = "true";
    stallReleased.countDown();
    stallReleased = new CountDownLatch(1);
    for (var menuItem : menuItems) {
      siteNavigationMenuItemLocalService.deleteSiteNavigationMenuItem(menuItem);
    }
    for (var article : articles) {
      // Deletes all versions
      journalArticleLocalService.deleteArticle(
          groupId, article.getArticleId(), getServiceContext(true));
    }
  }

  @Test
  public void shouldCreatePublicServiceAccessPolicyForSitemapApi() throws Exception {
    var sapEntry =
        sapEntryLocalService.fetchSAPEntry(TestPropsValues.getCompanyId(), "JOD_OHJAAJA_SITEMAP");

    Assert.assertNotNull("SAP JOD_OHJAAJA_SITEMAP should exist", sapEntry);
    Assert.assertTrue("SAP should be enabled", sapEntry.isEnabled());
    Assert.assertTrue("SAP should apply to guests", sapEntry.isDefaultSAPEntry());
    Assert.assertEquals(
        "fi.okm.jod.ohjaaja.cms.sitemap.rest.application.SitemapRestApplication#*",
        sapEntry.getAllowedServiceSignatures());
  }

  @Test
  public void shouldListPublishedArticleOnlyInItsLanguages() throws Exception {
    var suffix = suffix();
    var article =
        addArticle(
            "sitemap-test-" + suffix,
            Map.of(FI, "Sitemap testi " + suffix, EN, "Sitemap test " + suffix),
            getServiceContext(true));
    addMenuItem(article);

    var sitemap = getSitemap();

    var fiUrl = frontendUrl + "/fi/sitemap-testi-" + suffix;
    var enUrl = frontendUrl + "/en/sitemap-test-" + suffix;
    var lastmod =
        LocalDate.ofInstant(
            Instant.ofEpochMilli(article.getModifiedDate().getTime()),
            ZoneId.of("Europe/Helsinki"));
    Assert.assertTrue(
        sitemap.contains("<loc>" + fiUrl + "</loc><lastmod>" + lastmod + "</lastmod>"));
    Assert.assertTrue(sitemap.contains("<loc>" + enUrl + "</loc>"));
    Assert.assertFalse(sitemap.contains("/sv/sitemap-test"));
  }

  @Test
  public void shouldListTheLatestApprovedVersionOfAnArticleWithManyVersions() throws Exception {
    var suffix = suffix();
    var article =
        addArticle(
            "sitemap-test-versions-" + suffix,
            Map.of(FI, "Sitemap versio vanha " + suffix),
            getServiceContext(true));
    var updated =
        journalArticleLocalService.updateArticle(
            TestPropsValues.getUserId(),
            groupId,
            article.getFolderId(),
            article.getArticleId(),
            article.getVersion(),
            Map.of(FI, "Sitemap versio uusi " + suffix),
            article.getDescriptionMap(),
            article.getContent(),
            article.getLayoutUuid(),
            getServiceContext(true));
    Assert.assertTrue(updated.getVersion() > article.getVersion());
    addMenuItem(article);

    var sitemap = getSitemap();
    var lastmod =
        LocalDate.ofInstant(
            Instant.ofEpochMilli(updated.getModifiedDate().getTime()),
            ZoneId.of("Europe/Helsinki"));

    Assert.assertTrue(
        sitemap,
        sitemap.contains(
            "<loc>"
                + frontendUrl
                + "/fi/sitemap-versio-uusi-"
                + suffix
                + "</loc><lastmod>"
                + lastmod
                + "</lastmod>"));
    Assert.assertFalse(sitemap.contains("sitemap-versio-vanha-" + suffix));
  }

  @Test
  public void shouldServeTheSitemapToAGuestOverHttp() throws Exception {
    var suffix = suffix();
    var article =
        addArticle(
            "sitemap-test-http-" + suffix,
            Map.of(FI, "Sitemap http " + suffix),
            getServiceContext(true));
    addMenuItem(article);
    sitemapService.clearCache();

    // Through the JAX-RS route and the service access policy, without credentials
    var response =
        HttpClient.newHttpClient()
            .send(
                HttpRequest.newBuilder(
                        URI.create(
                            "http://localhost:8080"
                                + PortalUtil.getPathContext()
                                + "/o/jod-sitemap/sitemap.xml"))
                    .build(),
                HttpResponse.BodyHandlers.ofString());

    Assert.assertEquals(response.body(), 200, response.statusCode());
    Assert.assertTrue(response.body().contains(frontendUrl + "/fi/sitemap-http-" + suffix));
  }

  @Test
  public void shouldNotListArticleHiddenFromGuestToALoggedInCaller() throws Exception {
    var suffix = suffix();
    var article =
        addArticle(
            "sitemap-test-hidden-" + suffix,
            Map.of(FI, "Sitemap piilotettu " + suffix),
            getServiceContext(false));
    addMenuItem(article);

    Assert.assertFalse(getSitemap().contains("sitemap-piilotettu-" + suffix));
  }

  @Test
  public void shouldNotListUnpublishedArticle() throws Exception {
    var suffix = suffix();
    var serviceContext = getServiceContext(true);
    serviceContext.setWorkflowAction(WorkflowConstants.ACTION_SAVE_DRAFT);
    var article =
        addArticle(
            "sitemap-test-draft-" + suffix,
            Map.of(FI, "Sitemap luonnos " + suffix),
            serviceContext);
    addMenuItem(article);

    Assert.assertFalse(getSitemap().contains("sitemap-luonnos-" + suffix));
  }

  @Test
  public void shouldListPublishedNewsUnderTheNewsListingInItsLanguages() throws Exception {
    var suffix = suffix();
    var news =
        addNews(
            "sitemap-test-news-" + suffix,
            Map.of(FI, "Sitemap uutinen " + suffix, EN, "Sitemap news " + suffix),
            getServiceContext(true));

    var sitemap = getSitemap();

    // The news listing created on startup: Ajankohtaista, Aktuellt, News
    var fiUrl = frontendUrl + "/fi/" + getNewsListingSlug("fi-FI") + "/sitemap-uutinen-" + suffix;
    var enUrl = frontendUrl + "/en/" + getNewsListingSlug("en-US") + "/sitemap-news-" + suffix;
    var lastmod =
        LocalDate.ofInstant(
            Instant.ofEpochMilli(news.getModifiedDate().getTime()), ZoneId.of("Europe/Helsinki"));
    Assert.assertTrue(
        sitemap, sitemap.contains("<loc>" + fiUrl + "</loc><lastmod>" + lastmod + "</lastmod>"));
    Assert.assertTrue(sitemap, sitemap.contains("<loc>" + enUrl + "</loc>"));
    Assert.assertTrue(sitemap, sitemap.contains("hreflang=\"en\" href=\"" + enUrl + "\""));
    Assert.assertFalse(
        sitemap.contains("/sv/" + getNewsListingSlug("sv-SE") + "/sitemap-uutinen-" + suffix));
    Assert.assertFalse(
        sitemap.contains("/sv/" + getNewsListingSlug("sv-SE") + "/sitemap-news-" + suffix));
  }

  @Test
  public void shouldListNewsWithTheSameTitleAtTheUrlsOfTheNewsApi() throws Exception {
    var suffix = suffix();
    var titles = Map.of(FI, "Sitemap sama uutinen " + suffix);
    var first = addNews("sitemap-test-news-same-1-" + suffix, titles, getServiceContext(true));
    var second = addNews("sitemap-test-news-same-2-" + suffix, titles, getServiceContext(true));

    var sitemap = getSitemap();

    var published = newsService.getPublishedNews();
    for (var news : List.of(first, second)) {
      var slug =
          published.getByExternalReferenceCodes(List.of(news.getExternalReferenceCode())).stream()
              .findFirst()
              .orElseThrow()
              .slugs()
              .get(Language.FI);
      Assert.assertTrue(
          sitemap,
          sitemap.contains(
              "<loc>"
                  + frontendUrl
                  + "/fi/"
                  + getNewsListingSlug("fi-FI")
                  + "/"
                  + slug
                  + "</loc>"));
    }
  }

  @Test
  public void shouldNotListNewsWhenTheNewsFeatureIsOff() throws Exception {
    var suffix = suffix();
    addNews(
        "sitemap-test-news-off-" + suffix,
        Map.of(FI, "Sitemap uutinen pois " + suffix),
        getServiceContext(true));
    newsFlag = "false";

    Assert.assertFalse(getSitemap().contains("sitemap-uutinen-pois-" + suffix));

    newsFlag = "true";

    Assert.assertTrue(getSitemap().contains("sitemap-uutinen-pois-" + suffix));
  }

  @Test
  public void shouldKeepTheLastReadNewsFlagWhileTheBackendIsDown() throws Exception {
    var suffix = suffix();
    addNews(
        "sitemap-test-news-down-" + suffix,
        Map.of(FI, "Sitemap uutinen katko " + suffix),
        getServiceContext(true));
    // Read once as on
    Assert.assertTrue(getSitemap().contains("sitemap-uutinen-katko-" + suffix));

    newsFlag = "error";

    Assert.assertTrue(getSitemap().contains("sitemap-uutinen-katko-" + suffix));

    // And as off: a failure is not taken as on
    newsFlag = "false";
    getSitemap();
    newsFlag = "error";

    Assert.assertFalse(getSitemap().contains("sitemap-uutinen-katko-" + suffix));
  }

  @Test
  public void shouldNotListTheDefaultValuesOfTheNewsStructure() throws Exception {
    var suffix = suffix();
    var newsStructure = getNewsStructure();
    var titleMap = Map.of(FI, "Sitemap oletusarvot " + suffix);
    // Stored like the default values of a structure: an approved article of the structure with the
    // class name of DDMStructure. Not added with addArticleDefaultValues, which would also change
    // the news structure that the other tests of the container use.
    var defaultValues =
        journalArticleLocalService.addArticle(
            null,
            TestPropsValues.getUserId(),
            groupId,
            0,
            PortalUtil.getClassNameId(DDMStructure.class),
            newsStructure.getStructureId(),
            null,
            true,
            1.0,
            titleMap,
            null,
            Map.of(FI, "sitemap-oletusarvot-" + suffix),
            getContent(newsStructure, titleMap),
            newsStructure.getStructureId(),
            null,
            null,
            0,
            1,
            2026,
            0,
            0,
            0,
            0,
            0,
            0,
            0,
            true,
            0,
            0,
            0,
            0,
            0,
            true,
            true,
            false,
            0,
            0,
            null,
            null,
            null,
            null,
            getServiceContext(true));
    articles.add(defaultValues);
    Assert.assertEquals(WorkflowConstants.STATUS_APPROVED, defaultValues.getStatus());

    Assert.assertFalse(getSitemap().contains("sitemap-oletusarvot-" + suffix));
  }

  @Test
  public void shouldNotListNewsHiddenFromGuestOrUnpublished() throws Exception {
    var suffix = suffix();
    addNews(
        "sitemap-test-news-hidden-" + suffix,
        Map.of(FI, "Sitemap piilotettu uutinen " + suffix),
        getServiceContext(false));
    var draftServiceContext = getServiceContext(true);
    draftServiceContext.setWorkflowAction(WorkflowConstants.ACTION_SAVE_DRAFT);
    addNews(
        "sitemap-test-news-draft-" + suffix,
        Map.of(FI, "Sitemap luonnosuutinen " + suffix),
        draftServiceContext);

    var sitemap = getSitemap();

    Assert.assertFalse(sitemap.contains("sitemap-piilotettu-uutinen-" + suffix));
    Assert.assertFalse(sitemap.contains("sitemap-luonnosuutinen-" + suffix));
  }

  @Test
  public void shouldRestorePermissionCheckerAfterBuildingTheSitemap() {
    var permissionChecker = PermissionThreadLocal.getPermissionChecker();

    getSitemap();

    Assert.assertSame(permissionChecker, PermissionThreadLocal.getPermissionChecker());
  }

  /** The slug of the news listing created on startup, read from the navigation. */
  private static String getNewsListingSlug(String languageTag) {
    var navigationItems = navigationService.getNavigation().navigationItems();
    return navigationItems.stream()
        .filter(
            item ->
                NavigationService.NEWS_LISTING_MENU_ITEM_EXTERNAL_REFERENCE_CODE.equals(
                    item.externalReferenceCode()))
        .findFirst()
        .map(item -> item.slug_i18n().get(languageTag))
        .orElseThrow(() -> new AssertionError(describeNewsListing(navigationItems)));
  }

  private static String describeNewsListing(List<NavigationItemDto> navigationItems) {
    return "No news listing at the top level of the navigation: "
        + navigationItems.stream()
            .map(item -> item.type() + " " + item.externalReferenceCode())
            .toList();
  }

  @Test
  public void shouldKeepTheLastReadNewsFlagWhenTheBackendStallsInTheBody() throws Exception {
    var suffix = suffix();
    addNews(
        "sitemap-test-news-stall-" + suffix,
        Map.of(FI, "Sitemap uutinen jumi " + suffix),
        getServiceContext(true));
    Assert.assertTrue(getSitemap().contains("sitemap-uutinen-jumi-" + suffix));

    newsFlag = "stall";

    var start = System.nanoTime();
    var sitemap = getSitemap();
    var elapsed = Duration.ofNanos(System.nanoTime() - start);

    // Given up on after the timeout of the whole call, not left waiting for the body
    Assert.assertTrue(elapsed.toString(), elapsed.compareTo(Duration.ofSeconds(15)) < 0);
    Assert.assertTrue(sitemap.contains("sitemap-uutinen-jumi-" + suffix));
  }

  @Test
  public void shouldKeepTheLastReadNewsFlagWhenTheBackendUrlIsMalformed() throws Exception {
    var suffix = suffix();
    addNews(
        "sitemap-test-news-url-" + suffix,
        Map.of(FI, "Sitemap uutinen osoite " + suffix),
        getServiceContext(true));
    Assert.assertTrue(getSitemap().contains("sitemap-uutinen-osoite-" + suffix));

    var backendUrl = PropsUtil.get(BACKEND_URL_KEY);
    try {
      // Not a valid URI
      PropsUtil.set(BACKEND_URL_KEY, "http://backend ohjaaja/ohjaaja");

      var sitemap = getSitemap();

      Assert.assertTrue(sitemap.contains("sitemap-uutinen-osoite-" + suffix));
    } finally {
      PropsUtil.set(BACKEND_URL_KEY, backendUrl);
    }
  }

  /** The sitemap built again, with the NEWS feature flag read again. */
  private String getSitemap() {
    newsService.clearCache();
    sitemapService.clearCache();
    return new String(sitemapService.getSitemapXml(), StandardCharsets.UTF_8);
  }

  private JournalArticle addArticle(
      String externalReferenceCode, Map<Locale, String> titleMap, ServiceContext serviceContext)
      throws Exception {

    return addArticle(structure, 0, externalReferenceCode, titleMap, serviceContext);
  }

  /** A news article in the news folder, with the news structure of the site. */
  private JournalArticle addNews(
      String externalReferenceCode, Map<Locale, String> titleMap, ServiceContext serviceContext)
      throws Exception {

    var newsStructure = getNewsStructure();
    var folder =
        journalFolderLocalService.fetchJournalFolderByExternalReferenceCode(
            StructureInitializer.NEWS_FOLDER_EXTERNAL_REFERENCE_CODE, groupId);
    Assert.assertNotNull("News folder not found", folder);
    return addArticle(
        newsStructure, folder.getFolderId(), externalReferenceCode, titleMap, serviceContext);
  }

  private static DDMStructure getNewsStructure() {
    var newsStructure =
        ddmStructureLocalService.fetchStructureByExternalReferenceCode(
            StructureInitializer.NEWS_STRUCTURE_EXTERNAL_REFERENCE_CODE,
            groupId,
            PortalUtil.getClassNameId(JournalArticle.class));
    Assert.assertNotNull("News structure not found", newsStructure);
    return newsStructure;
  }

  private JournalArticle addArticle(
      DDMStructure structure,
      long folderId,
      String externalReferenceCode,
      Map<Locale, String> titleMap,
      ServiceContext serviceContext)
      throws Exception {

    var article =
        journalArticleLocalService.addArticle(
            externalReferenceCode,
            TestPropsValues.getUserId(),
            groupId,
            folderId,
            titleMap,
            null,
            getContent(structure, titleMap),
            structure.getStructureId(),
            null,
            serviceContext);
    articles.add(article);
    return article;
  }

  private static String getContent(DDMStructure structure, Map<Locale, String> titleMap)
      throws Exception {
    var formValues = new DDMFormValues(structure.getDDMForm());
    formValues.setAvailableLocales(titleMap.keySet());
    formValues.setDefaultLocale(FI);
    var ingress = new LocalizedValue(FI);
    var body = new LocalizedValue(FI);
    titleMap.forEach(
        (locale, title) -> {
          ingress.addString(locale, "Ingressi " + title);
          body.addString(
              locale, "<p>Sisältö " + title.substring(title.lastIndexOf(' ') + 1) + "</p>");
        });
    formValues.addDDMFormFieldValue(fieldValue(structure, "ingress", ingress));
    formValues.addDDMFormFieldValue(fieldValue(structure, "content", body));
    return journalConverter.getContent(
        structure, ddm.getFields(structure.getStructureId(), formValues), groupId);
  }

  /** The value of a field by its reference, as the site's structures have generated names. */
  private static DDMFormFieldValue fieldValue(
      DDMStructure structure, String fieldReference, LocalizedValue value) {
    var field =
        structure.getDDMForm().getDDMFormFields().stream()
            .filter(ddmFormField -> fieldReference.equals(ddmFormField.getFieldReference()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("Field " + fieldReference + " not found"));
    var fieldValue = new DDMFormFieldValue();
    fieldValue.setName(field.getName());
    fieldValue.setFieldReference(fieldReference);
    fieldValue.setInstanceId(StringUtil.randomString());
    fieldValue.setValue(value);
    return fieldValue;
  }

  private void addMenuItem(JournalArticle article) throws Exception {
    var className = JournalArticle.class.getName();
    menuItems.add(
        siteNavigationMenuItemLocalService.addSiteNavigationMenuItem(
            "sitemap-test-item-" + article.getExternalReferenceCode(),
            TestPropsValues.getUserId(),
            groupId,
            menuId,
            0,
            className,
            "className="
                + className
                + "\nclassPK="
                + article.getResourcePrimKey()
                + "\ntitle="
                + article.getExternalReferenceCode()
                + "\n",
            getServiceContext(true)));
  }

  private static ServiceContext getServiceContext(boolean addGuestPermissions) throws Exception {
    var serviceContext =
        ServiceContextTestUtil.getServiceContext(groupId, TestPropsValues.getUserId());
    serviceContext.setAddGroupPermissions(true);
    serviceContext.setAddGuestPermissions(addGuestPermissions);
    return serviceContext;
  }

  private static String suffix() {
    return String.valueOf(System.nanoTime());
  }
}
