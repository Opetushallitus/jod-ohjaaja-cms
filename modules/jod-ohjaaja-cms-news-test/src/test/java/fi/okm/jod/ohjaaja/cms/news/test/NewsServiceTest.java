/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.news.test;

import com.liferay.arquillian.extension.junit.bridge.junit.Arquillian;
import com.liferay.dynamic.data.mapping.model.DDMStructure;
import com.liferay.dynamic.data.mapping.model.LocalizedValue;
import com.liferay.dynamic.data.mapping.service.DDMStructureLocalService;
import com.liferay.dynamic.data.mapping.storage.DDMFormFieldValue;
import com.liferay.dynamic.data.mapping.storage.DDMFormValues;
import com.liferay.dynamic.data.mapping.util.DDM;
import com.liferay.journal.constants.JournalArticleConstants;
import com.liferay.journal.model.JournalArticle;
import com.liferay.journal.service.JournalArticleLocalService;
import com.liferay.journal.service.JournalFolderLocalService;
import com.liferay.journal.util.JournalConverter;
import com.liferay.portal.kernel.json.JSONFactoryUtil;
import com.liferay.portal.kernel.security.permission.PermissionChecker;
import com.liferay.portal.kernel.security.permission.PermissionCheckerFactory;
import com.liferay.portal.kernel.security.permission.PermissionThreadLocal;
import com.liferay.portal.kernel.service.ServiceContext;
import com.liferay.portal.kernel.test.util.ServiceContextTestUtil;
import com.liferay.portal.kernel.test.util.TestPropsValues;
import com.liferay.portal.kernel.util.PortalUtil;
import com.liferay.portal.kernel.util.PropsUtil;
import com.liferay.portal.kernel.util.StringUtil;
import com.liferay.portal.kernel.workflow.WorkflowConstants;
import com.liferay.portal.security.service.access.policy.service.SAPEntryLocalService;
import com.liferay.portal.test.rule.Inject;
import com.liferay.portal.test.rule.LiferayIntegrationTestRule;
import fi.okm.jod.ohjaaja.cms.news.model.Language;
import fi.okm.jod.ohjaaja.cms.news.model.News;
import fi.okm.jod.ohjaaja.cms.news.service.NewsService;
import fi.okm.jod.ohjaaja.cms.util.JodOhjaajaCmsUtil;
import fi.okm.jod.ohjaaja.cms.util.StructureInitializer;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.After;
import org.junit.AfterClass;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Integration tests for NewsService and the news API, run as an admin: the news must still be only
 * the ones the guest sees. The cache is mostly left for the model listeners to clear.
 */
@RunWith(Arquillian.class)
public class NewsServiceTest {

  @ClassRule @Rule
  public static final LiferayIntegrationTestRule liferayIntegrationTestRule =
      new LiferayIntegrationTestRule();

  private static final Locale FI = Locale.of("fi", "FI");
  private static final Locale SV = Locale.of("sv", "SE");
  private static final Locale EN = Locale.US;
  private static final String BACKEND_URL_KEY = "ohjaaja.backend.url";

  @Inject private static NewsService newsService;
  @Inject private static JournalArticleLocalService journalArticleLocalService;
  @Inject private static JournalFolderLocalService journalFolderLocalService;
  @Inject private static DDMStructureLocalService ddmStructureLocalService;
  @Inject private static JodOhjaajaCmsUtil jodOhjaajaCmsUtil;
  @Inject private static PermissionCheckerFactory permissionCheckerFactory;
  @Inject private static SAPEntryLocalService sapEntryLocalService;
  @Inject private static JournalConverter journalConverter;
  @Inject private static DDM ddm;

  private static PermissionChecker originalPermissionChecker;
  private static long groupId;
  private static DDMStructure newsStructure;
  private static long newsFolderId;
  private static String originalBackendUrl;
  private static ServerSocket fakeBackend;

  /** The NEWS feature flag the fake backend answers. */
  private static volatile boolean newsFlag = true;

  private final List<JournalArticle> articles = new ArrayList<>();

  @BeforeClass
  public static void setUpClass() throws Exception {
    groupId = jodOhjaajaCmsUtil.getJodOhjaajaCmsGroup().getGroupId();

    // The NEWS feature flag is read from the backend, which the test image does not have
    originalBackendUrl = PropsUtil.get(BACKEND_URL_KEY);
    fakeBackend = startFakeBackend();
    PropsUtil.set(BACKEND_URL_KEY, "http://localhost:" + fakeBackend.getLocalPort() + "/ohjaaja");

    originalPermissionChecker = PermissionThreadLocal.getPermissionChecker();
    PermissionThreadLocal.setPermissionChecker(
        permissionCheckerFactory.create(TestPropsValues.getUser()));

    newsStructure =
        ddmStructureLocalService.fetchStructureByExternalReferenceCode(
            StructureInitializer.NEWS_STRUCTURE_EXTERNAL_REFERENCE_CODE,
            groupId,
            PortalUtil.getClassNameId(JournalArticle.class));
    Assert.assertNotNull("News structure not found", newsStructure);
    var folder =
        journalFolderLocalService.fetchJournalFolderByExternalReferenceCode(
            StructureInitializer.NEWS_FOLDER_EXTERNAL_REFERENCE_CODE, groupId);
    Assert.assertNotNull("News folder not found", folder);
    newsFolderId = folder.getFolderId();

    newsService.clearCache();
  }

  @AfterClass
  public static void tearDownClass() throws Exception {
    PermissionThreadLocal.setPermissionChecker(originalPermissionChecker);
    PropsUtil.set(BACKEND_URL_KEY, originalBackendUrl != null ? originalBackendUrl : "");
    fakeBackend.close();
    newsService.clearCache();
  }

  @After
  public void tearDown() throws Exception {
    if (!newsFlag) {
      newsFlag = true;
      newsService.clearCache();
    }
    for (var article : articles) {
      // Deletes all versions
      journalArticleLocalService.deleteArticle(
          groupId, article.getArticleId(), getServiceContext(true));
    }
  }

  @Test
  public void shouldCreatePublicServiceAccessPolicyForNewsApi() throws Exception {
    var sapEntry =
        sapEntryLocalService.fetchSAPEntry(TestPropsValues.getCompanyId(), "JOD_OHJAAJA_NEWS");

    Assert.assertNotNull("SAP JOD_OHJAAJA_NEWS should exist", sapEntry);
    Assert.assertTrue("SAP should be enabled", sapEntry.isEnabled());
    Assert.assertTrue("SAP should apply to guests", sapEntry.isDefaultSAPEntry());
    Assert.assertEquals(
        "fi.okm.jod.ohjaaja.cms.news.rest.application.NewsRestApplication#*",
        sapEntry.getAllowedServiceSignatures());
  }

  @Test
  public void shouldShowPublishedNewsWithTheirTitlesIngressesAndSlugs() throws Exception {
    var suffix = suffix();
    var article =
        addNews(
            "news-test-" + suffix,
            Map.of(FI, "Uutistesti " + suffix, EN, "News test " + suffix),
            getServiceContext(true));

    var news = find(article).orElseThrow();

    Assert.assertEquals(article.getResourcePrimKey(), news.id());
    Assert.assertEquals(
        Map.of(Language.FI, "Uutistesti " + suffix, Language.EN, "News test " + suffix),
        news.titles());
    Assert.assertEquals(
        Map.of(
            Language.FI, "Ingressi Uutistesti " + suffix,
            Language.EN, "Ingressi News test " + suffix),
        news.ingresses());
    Assert.assertEquals(
        Map.of(Language.FI, "uutistesti-" + suffix, Language.EN, "news-test-" + suffix),
        news.slugs());
    Assert.assertEquals(article.getDisplayDate().getTime(), news.datePublished().getTime());
  }

  @Test
  public void shouldShowTheLatestApprovedVersionAfterAnUpdate() throws Exception {
    var suffix = suffix();
    var article =
        addNews(
            "news-test-update-" + suffix,
            Map.of(FI, "Vanha otsikko " + suffix),
            getServiceContext(true));
    Assert.assertTrue(find(article).isPresent());

    update(article, Map.of(FI, "Uusi otsikko " + suffix));

    Assert.assertEquals(
        Map.of(Language.FI, "uusi-otsikko-" + suffix), find(article).orElseThrow().slugs());
  }

  @Test
  public void shouldNotShowNewsHiddenFromGuestOrUnpublished() throws Exception {
    var suffix = suffix();
    var hidden =
        addNews(
            "news-test-hidden-" + suffix,
            Map.of(FI, "Piilotettu " + suffix),
            getServiceContext(false));
    var draftServiceContext = getServiceContext(true);
    draftServiceContext.setWorkflowAction(WorkflowConstants.ACTION_SAVE_DRAFT);
    var draft =
        addNews("news-test-draft-" + suffix, Map.of(FI, "Luonnos " + suffix), draftServiceContext);

    Assert.assertTrue(find(hidden).isEmpty());
    Assert.assertTrue(find(draft).isEmpty());
  }

  @Test
  public void shouldShowScheduledNewsOnlyOnceTheyArePublished() throws Exception {
    var suffix = suffix();
    var displayDate = LocalDateTime.now().plusYears(1);
    var scheduled =
        addScheduledNews(
            "news-test-scheduled-" + suffix, Map.of(FI, "Ajastettu " + suffix), displayDate);
    Assert.assertEquals(WorkflowConstants.STATUS_SCHEDULED, scheduled.getStatus());

    Assert.assertTrue(find(scheduled).isEmpty());

    // Liferay's check of the articles publishes it once its display date has passed
    scheduled.setDisplayDate(new Date(System.currentTimeMillis() - 60_000));
    journalArticleLocalService.updateJournalArticle(scheduled);
    journalArticleLocalService.checkArticles(TestPropsValues.getCompanyId());

    Assert.assertEquals(
        WorkflowConstants.STATUS_APPROVED,
        journalArticleLocalService
            .getArticle(groupId, scheduled.getArticleId(), scheduled.getVersion())
            .getStatus());
    Assert.assertTrue(find(scheduled).isPresent());
  }

  @Test
  public void shouldNotShowExpiredNews() throws Exception {
    var suffix = suffix();
    var article =
        addNews(
            "news-test-expired-" + suffix,
            Map.of(FI, "Vanhentunut " + suffix),
            getServiceContext(true));
    Assert.assertTrue(find(article).isPresent());

    journalArticleLocalService.expireArticle(
        TestPropsValues.getUserId(),
        groupId,
        article.getArticleId(),
        article.getVersion(),
        null,
        getServiceContext(true));

    Assert.assertTrue(find(article).isEmpty());
  }

  @Test
  public void shouldNotShowATranslationOnceItIsDeleted() throws Exception {
    var suffix = suffix();
    var article =
        addNews(
            "news-test-translation-" + suffix,
            Map.of(FI, "Käännös " + suffix, SV, "Översättning " + suffix),
            getServiceContext(true));
    Assert.assertEquals(
        Set.of(Language.FI, Language.SV), find(article).orElseThrow().slugs().keySet());

    // Changes the approved version in place, not the article itself
    journalArticleLocalService.removeArticleLocale(
        groupId, article.getArticleId(), article.getVersion(), "sv_SE");

    Assert.assertEquals(Set.of(Language.FI), find(article).orElseThrow().slugs().keySet());
  }

  @Test
  public void shouldNotShowDeletedNews() throws Exception {
    var suffix = suffix();
    var article =
        addNews(
            "news-test-deleted-" + suffix,
            Map.of(FI, "Poistettu " + suffix),
            getServiceContext(true));
    Assert.assertTrue(find(article).isPresent());

    journalArticleLocalService.deleteArticle(
        groupId, article.getArticleId(), getServiceContext(true));
    articles.remove(article);

    Assert.assertTrue(find(article).isEmpty());
  }

  @Test
  public void shouldNotShowNewsWhenTheNewsFeatureIsOff() throws Exception {
    var suffix = suffix();
    var article =
        addNews(
            "news-test-flag-" + suffix,
            Map.of(FI, "Lippu pois " + suffix),
            getServiceContext(true));
    Assert.assertTrue(find(article).isPresent());

    newsFlag = false;
    newsService.clearCache();

    Assert.assertTrue(newsService.getPublishedNews().getNews().isEmpty());
  }

  @Test
  public void shouldServeAPageOfNewsInTheRequestedLanguageToAGuestOverHttp() throws Exception {
    var suffix = suffix();
    addNews(
        "news-test-http-1-" + suffix,
        Map.of(FI, "Http vanha " + suffix, SV, "Http gammal " + suffix),
        getServiceContext(true));
    addNews(
        "news-test-http-2-" + suffix,
        Map.of(FI, "Http uusi " + suffix, SV, "Http ny " + suffix),
        getServiceContext(true));
    addNews(
        "news-test-http-3-" + suffix,
        Map.of(FI, "Http suomeksi " + suffix),
        getServiceContext(true));

    var response = get("?page=1&pageSize=100", "sv-SE,sv;q=0.9,fi;q=0.5");

    Assert.assertEquals(response.body(), 200, response.statusCode());
    Assert.assertEquals("sv-SE", response.headers().firstValue("Content-Language").orElse(null));
    var items = JSONFactoryUtil.createJSONObject(response.body()).getJSONArray("items");
    var titles = new ArrayList<String>();
    for (var i = 0; i < items.length(); i++) {
      titles.add(items.getJSONObject(i).getString("title"));
    }
    // Newest first, among the news of other tests
    Assert.assertEquals(
        List.of("Http ny " + suffix, "Http gammal " + suffix),
        titles.stream().filter(title -> title.endsWith(suffix)).toList());
  }

  @Test
  public void shouldFindNewsBySlugInTheRequestedLanguageOverHttp() throws Exception {
    var suffix = suffix();
    var article =
        addNews(
            "news-test-slug-" + suffix,
            Map.of(FI, "Http slug " + suffix, EN, "Http slug en " + suffix),
            getServiceContext(true));

    var found = get("/by-slug/http-slug-en-" + suffix, "en-US");
    var unknown = get("/by-slug/tuntematon-" + suffix, "en-US");

    Assert.assertEquals(found.body(), 200, found.statusCode());
    var item = JSONFactoryUtil.createJSONObject(found.body());
    Assert.assertEquals(article.getResourcePrimKey(), item.getLong("id"));
    Assert.assertEquals("Http slug en " + suffix, item.getString("title"));
    Assert.assertEquals(404, unknown.statusCode());
  }

  @Test
  public void shouldFindOnlyNewsByExternalReferenceCodesOverHttp() throws Exception {
    var suffix = suffix();
    var news =
        addNews(
            "news-test-erc-" + suffix, Map.of(FI, "Http erc " + suffix), getServiceContext(true));
    var otherNews =
        addNews(
            "news-test-erc-2-" + suffix,
            Map.of(FI, "Http erc 2 " + suffix),
            getServiceContext(true));
    // The news structure is only allowed in the news folder
    var article = addArticle("news-test-erc-article-" + suffix, Map.of(FI, "Artikkeli " + suffix));

    var response =
        get(
            "?erc="
                + URLEncoder.encode(
                    news.getExternalReferenceCode()
                        + ","
                        + article.getExternalReferenceCode()
                        + ",unknown-"
                        + suffix,
                    StandardCharsets.UTF_8)
                + "&erc="
                + otherNews.getExternalReferenceCode(),
            "en-US");

    Assert.assertEquals(response.body(), 200, response.statusCode());
    var items = JSONFactoryUtil.createJSONObject(response.body()).getJSONArray("items");
    Assert.assertEquals(response.body(), 2, items.length());
    Assert.assertEquals(
        otherNews.getExternalReferenceCode(),
        items.getJSONObject(0).getString("externalReferenceCode"));
    Assert.assertEquals(
        news.getExternalReferenceCode(), items.getJSONObject(1).getString("externalReferenceCode"));
  }

  @Test
  public void shouldRejectAnInvalidPageSize() throws Exception {
    Assert.assertEquals(400, get("?pageSize=0", "fi-FI").statusCode());
    Assert.assertEquals(400, get("?pageSize=101", "fi-FI").statusCode());
    Assert.assertEquals(400, get("?page=0", "fi-FI").statusCode());
  }

  @Test
  public void shouldRestorePermissionCheckerAfterReadingTheNews() {
    var permissionChecker = PermissionThreadLocal.getPermissionChecker();
    newsService.clearCache();

    newsService.getPublishedNews();

    Assert.assertSame(permissionChecker, PermissionThreadLocal.getPermissionChecker());
  }

  /** Publishes the latest version of the article with the titles. */
  private static void update(JournalArticle article, Map<Locale, String> titleMap)
      throws Exception {
    var latest =
        journalArticleLocalService.getArticle(
            groupId,
            article.getArticleId(),
            journalArticleLocalService.getLatestVersion(groupId, article.getArticleId()));
    journalArticleLocalService.updateArticle(
        TestPropsValues.getUserId(),
        groupId,
        latest.getFolderId(),
        latest.getArticleId(),
        latest.getVersion(),
        titleMap,
        latest.getDescriptionMap(),
        getContent(titleMap),
        latest.getLayoutUuid(),
        getServiceContext(true));
  }

  /** The news article as the news service shows it now, if it is shown. */
  private static Optional<News> find(JournalArticle article) {
    return newsService
        .getPublishedNews()
        .getByExternalReferenceCodes(List.of(article.getExternalReferenceCode()))
        .stream()
        .findFirst();
  }

  /** GET /o/jod-news{path} through the JAX-RS route and the access policy, without credentials. */
  private static HttpResponse<String> get(String path, String acceptLanguage) throws Exception {
    return HttpClient.newHttpClient()
        .send(
            HttpRequest.newBuilder(
                    URI.create(
                        "http://localhost:8080"
                            + PortalUtil.getPathContext()
                            + "/o/jod-news"
                            + path))
                .header("Accept-Language", acceptLanguage)
                .build(),
            HttpResponse.BodyHandlers.ofString());
  }

  private JournalArticle addNews(
      String externalReferenceCode, Map<Locale, String> titleMap, ServiceContext serviceContext)
      throws Exception {

    var article =
        journalArticleLocalService.addArticle(
            externalReferenceCode,
            TestPropsValues.getUserId(),
            groupId,
            newsFolderId,
            titleMap,
            null,
            getContent(titleMap),
            newsStructure.getStructureId(),
            null,
            serviceContext);
    articles.add(article);
    return article;
  }

  /** A news article approved to be published at the display date, in the user's time zone. */
  private JournalArticle addScheduledNews(
      String externalReferenceCode, Map<Locale, String> titleMap, LocalDateTime displayDate)
      throws Exception {

    var article =
        journalArticleLocalService.addArticle(
            externalReferenceCode,
            TestPropsValues.getUserId(),
            groupId,
            newsFolderId,
            JournalArticleConstants.CLASS_NAME_ID_DEFAULT,
            0,
            null,
            true,
            1.0,
            titleMap,
            null,
            Map.of(FI, externalReferenceCode),
            getContent(titleMap),
            newsStructure.getStructureId(),
            null,
            null,
            displayDate.getMonthValue() - 1,
            displayDate.getDayOfMonth(),
            displayDate.getYear(),
            displayDate.getHour(),
            displayDate.getMinute(),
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
    articles.add(article);
    return article;
  }

  /** An article of another structure than the news structure, outside the news folder. */
  private JournalArticle addArticle(String externalReferenceCode, Map<Locale, String> titleMap)
      throws Exception {

    var structure =
        ddmStructureLocalService.fetchStructureByExternalReferenceCode(
            StructureInitializer.ARTICLE_STRUCTURE_EXTERNAL_REFERENCE_CODE,
            groupId,
            PortalUtil.getClassNameId(JournalArticle.class));
    Assert.assertNotNull("Article structure not found", structure);
    var article =
        journalArticleLocalService.addArticle(
            externalReferenceCode,
            TestPropsValues.getUserId(),
            groupId,
            0,
            titleMap,
            null,
            getContent(structure, titleMap),
            structure.getStructureId(),
            null,
            getServiceContext(true));
    articles.add(article);
    return article;
  }

  private static String getContent(Map<Locale, String> titleMap) throws Exception {
    return getContent(newsStructure, titleMap);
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
          body.addString(locale, "<p>Sisältö</p>");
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

  /** Answers GET /ohjaaja/api/feature/NEWS like jod-ohjaaja, and any other request with 404. */
  private static ServerSocket startFakeBackend() throws IOException {
    var serverSocket = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
    var thread =
        new Thread(
            () -> {
              while (!serverSocket.isClosed()) {
                try (var socket = serverSocket.accept()) {
                  answer(socket);
                } catch (IOException e) {
                  // Closed after the tests, or the client went away
                }
              }
            },
            "news-test-fake-backend");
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

    var found = requestLine != null && requestLine.startsWith("GET /ohjaaja/api/feature/NEWS ");
    var status = found ? "HTTP/1.1 200 OK" : "HTTP/1.1 404 Not Found";
    var body =
        found ? "{\"feature\":\"NEWS\",\"enabled\":" + newsFlag + "}" : "{\"error\":\"not found\"}";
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
}
