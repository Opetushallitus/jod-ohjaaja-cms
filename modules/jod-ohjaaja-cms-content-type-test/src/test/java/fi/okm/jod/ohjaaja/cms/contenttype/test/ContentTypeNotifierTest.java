/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.contenttype.test;

import com.liferay.arquillian.extension.junit.bridge.junit.Arquillian;
import com.liferay.counter.kernel.service.CounterLocalService;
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
import com.liferay.portal.background.task.service.BackgroundTaskLocalService;
import com.liferay.portal.kernel.backgroundtask.BackgroundTask;
import com.liferay.portal.kernel.backgroundtask.constants.BackgroundTaskConstants;
import com.liferay.portal.kernel.service.ServiceContext;
import com.liferay.portal.kernel.test.util.ServiceContextTestUtil;
import com.liferay.portal.kernel.test.util.TestPropsValues;
import com.liferay.portal.kernel.util.PortalUtil;
import com.liferay.portal.kernel.util.PropsUtil;
import com.liferay.portal.kernel.util.StringUtil;
import com.liferay.portal.kernel.workflow.WorkflowConstants;
import com.liferay.portal.test.rule.Inject;
import com.liferay.portal.test.rule.LiferayIntegrationTestRule;
import fi.okm.jod.ohjaaja.cms.contenttype.service.ContentTypeSyncTaskService;
import fi.okm.jod.ohjaaja.cms.util.JodOhjaajaCmsUtil;
import fi.okm.jod.ohjaaja.cms.util.StructureInitializer;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import org.awaitility.Awaitility;
import org.junit.After;
import org.junit.AfterClass;
import org.junit.Assert;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(Arquillian.class)
public class ContentTypeNotifierTest {

  @ClassRule @Rule
  public static final LiferayIntegrationTestRule liferayIntegrationTestRule =
      new LiferayIntegrationTestRule();

  private static final Locale FI = Locale.of("fi", "FI");
  private static final String BACKEND_URL_KEY = "ohjaaja.backend.url";
  private static final String PATH_KEY = "ohjaaja.backend.content.types.api.path";
  private static final String PATH = "/internal-api/sisallot";

  @Inject private static BackgroundTaskLocalService backgroundTaskLocalService;
  @Inject private static CounterLocalService counterLocalService;
  @Inject private static ContentTypeSyncTaskService contentTypeSyncTaskService;
  @Inject private static JournalArticleLocalService journalArticleLocalService;
  @Inject private static JournalFolderLocalService journalFolderLocalService;
  @Inject private static DDMStructureLocalService ddmStructureLocalService;
  @Inject private static JodOhjaajaCmsUtil jodOhjaajaCmsUtil;
  @Inject private static JournalConverter journalConverter;
  @Inject private static DDM ddm;

  /** The calls the fake backend has received, e.g. "news-1 UUTINEN". */
  private static final List<String> calls = new CopyOnWriteArrayList<>();

  private static volatile boolean backendFails;

  private static long groupId;
  private static long newsFolderId;
  private static String originalBackendUrl;
  private static ServerSocket fakeBackend;

  private final List<JournalArticle> articles = new ArrayList<>();

  @BeforeClass
  public static void setUpClass() throws Exception {
    groupId = jodOhjaajaCmsUtil.getJodOhjaajaCmsGroup().getGroupId();
    newsFolderId =
        journalFolderLocalService
            .fetchJournalFolderByExternalReferenceCode(
                StructureInitializer.NEWS_FOLDER_EXTERNAL_REFERENCE_CODE, groupId)
            .getFolderId();

    fakeBackend = startFakeBackend();
    originalBackendUrl = PropsUtil.get(BACKEND_URL_KEY);
    PropsUtil.set(BACKEND_URL_KEY, "http://localhost:" + fakeBackend.getLocalPort() + "/ohjaaja");
    PropsUtil.set(PATH_KEY, PATH);
  }

  @AfterClass
  public static void tearDownClass() throws Exception {
    PropsUtil.set(PATH_KEY, "");
    PropsUtil.set(BACKEND_URL_KEY, originalBackendUrl != null ? originalBackendUrl : "");
    fakeBackend.close();
  }

  @Before
  public void setUp() {
    backendFails = false;
    calls.clear();
  }

  @After
  public void tearDown() throws Exception {
    for (var article : articles) {
      journalArticleLocalService.deleteArticle(
          groupId, article.getArticleId(), getServiceContext());
    }
  }

  @Test
  public void shouldSendTheTypeOfPublishedContents() throws Exception {
    var news = addNews("published", getServiceContext());
    var article = addArticle("published-article");

    awaitCall(news, "UUTINEN");
    awaitCall(article, "ARTIKKELI");
  }

  @Test
  public void shouldSendTheTypeAgainWhenAPublishedContentIsEdited() throws Exception {
    var news = addNews("edited", getServiceContext());
    awaitEarlierCalls();
    calls.clear();

    update(news, getServiceContext());

    awaitCall(news, "UUTINEN");
  }

  @Test
  public void shouldNotSendTheTypeOfANewDraft() throws Exception {
    var draft = addNews("draft", getDraftServiceContext());
    awaitEarlierCalls();

    Assert.assertFalse(calls.toString(), hasCall(draft));
  }

  @Test
  public void shouldNotSendTheTypeWhenADraftOfAPublishedContentIsSaved() throws Exception {
    var published = addNews("draft-of-published", getServiceContext());
    awaitEarlierCalls();
    calls.clear();

    update(published, getDraftServiceContext());
    awaitEarlierCalls();

    Assert.assertFalse(calls.toString(), hasCall(published));
  }

  @Test
  public void shouldSendTheTypeOfAScheduledContentOnceItIsPublished() throws Exception {
    var scheduled = addScheduledNews("scheduled", LocalDateTime.now().plusYears(1));
    Assert.assertEquals(WorkflowConstants.STATUS_SCHEDULED, scheduled.getStatus());
    awaitEarlierCalls();
    Assert.assertFalse(calls.toString(), hasCall(scheduled));

    // checkArticles publishes the articles whose display date has passed
    scheduled.setDisplayDate(new Date(System.currentTimeMillis() - 60_000));
    journalArticleLocalService.updateJournalArticle(scheduled);
    journalArticleLocalService.checkArticles(TestPropsValues.getCompanyId());

    awaitCall(scheduled, "UUTINEN");
  }

  @Test
  public void shouldPublishWhenTheBackendFailsAndSendTheTypeLater() throws Exception {
    backendFails = true;

    var news = addNews("backend-down", getServiceContext());

    Assert.assertEquals(WorkflowConstants.STATUS_APPROVED, news.getStatus());
    awaitCall(news, "UUTINEN");

    calls.clear();
    backendFails = false;
    // The first retry is after ten seconds
    awaitCall(news, "UUTINEN");
  }

  @Test
  public void shouldSendTheTypesOfAllPublishedContentsInTheSync() throws Exception {
    var news = addNews("sync", getServiceContext());
    var article = addArticle("sync-article");
    var draft = addNews("sync-draft", getDraftServiceContext());
    // Still published, although its latest version is a draft
    update(news, getDraftServiceContext());
    awaitEarlierCalls();
    calls.clear();

    var task = runSyncTask();

    Assert.assertEquals(BackgroundTaskConstants.STATUS_SUCCESSFUL, task.getStatus());
    Assert.assertTrue(calls.contains(news.getExternalReferenceCode() + " UUTINEN"));
    Assert.assertTrue(calls.contains(article.getExternalReferenceCode() + " ARTIKKELI"));
    Assert.assertFalse(calls.toString(), hasCall(draft));
  }

  @Test
  public void shouldReportTheContentsThatFailInTheSync() throws Exception {
    var news = addNews("sync-failed", getServiceContext());
    awaitEarlierCalls();
    backendFails = true;

    var task = runSyncTask();

    Assert.assertEquals(BackgroundTaskConstants.STATUS_FAILED, task.getStatus());
    Assert.assertTrue(
        task.getStatusMessage(), task.getStatusMessage().contains(news.getExternalReferenceCode()));
  }

  @Test
  public void shouldStartANewSyncWhenTheLatestOneWasNeverPickedUp() throws Exception {
    var executorClassName =
        "fi.okm.jod.ohjaaja.cms.contenttype.background.task.ContentTypeSyncBackgroundTaskExecutor";
    backgroundTaskLocalService.deleteGroupBackgroundTasks(
        groupId, "content-type-sync", executorClassName);
    // Not added with addBackgroundTask, which would also run it
    var abandoned =
        backgroundTaskLocalService.createBackgroundTask(counterLocalService.increment());
    abandoned.setCompanyId(TestPropsValues.getCompanyId());
    abandoned.setGroupId(groupId);
    abandoned.setUserId(TestPropsValues.getUserId());
    abandoned.setCreateDate(Date.from(Instant.now().minus(Duration.ofHours(1))));
    abandoned.setName("content-type-sync");
    abandoned.setTaskExecutorClassName(executorClassName);
    abandoned.setStatus(BackgroundTaskConstants.STATUS_NEW);
    abandoned = backgroundTaskLocalService.addBackgroundTask(abandoned);

    var started = contentTypeSyncTaskService.start(TestPropsValues.getUserId());

    Assert.assertNotEquals(abandoned.getBackgroundTaskId(), started.getBackgroundTaskId());
    await(
        "the sync task to complete", () -> contentTypeSyncTaskService.fetchLatest().isCompleted());
  }

  private static BackgroundTask runSyncTask() throws Exception {
    contentTypeSyncTaskService.start(TestPropsValues.getUserId());
    await(
        "the sync task to complete", () -> contentTypeSyncTaskService.fetchLatest().isCompleted());
    return contentTypeSyncTaskService.fetchLatest();
  }

  private static boolean hasCall(JournalArticle article) {
    return calls.stream()
        .anyMatch(call -> call.startsWith(article.getExternalReferenceCode() + " "));
  }

  private static void awaitCall(JournalArticle article, String type) {
    var call = article.getExternalReferenceCode() + " " + type;
    await("the call " + call, () -> calls.contains(call));
  }

  // The types are sent in order, so once a new one has arrived, the earlier ones have too
  private void awaitEarlierCalls() throws Exception {
    awaitCall(addArticle("marker"), "ARTIKKELI");
  }

  private static void await(String description, Callable<Boolean> condition) {
    Awaitility.await(description)
        .atMost(Duration.ofSeconds(30))
        .pollInSameThread()
        .until(condition);
  }

  private JournalArticle addNews(String name, ServiceContext serviceContext) throws Exception {
    return add(
        name,
        StructureInitializer.NEWS_STRUCTURE_EXTERNAL_REFERENCE_CODE,
        newsFolderId,
        serviceContext);
  }

  private JournalArticle addArticle(String name) throws Exception {
    return add(
        name,
        StructureInitializer.ARTICLE_STRUCTURE_EXTERNAL_REFERENCE_CODE,
        0,
        getServiceContext());
  }

  private JournalArticle add(
      String name, String structureExternalReferenceCode, long folderId, ServiceContext context)
      throws Exception {
    var structure = fetchStructure(structureExternalReferenceCode);
    var article =
        journalArticleLocalService.addArticle(
            "content-type-test-" + name + "-" + System.nanoTime(),
            TestPropsValues.getUserId(),
            groupId,
            folderId,
            Map.of(FI, name),
            null,
            getContent(structure),
            structure.getStructureId(),
            null,
            context);
    articles.add(article);
    return article;
  }

  private JournalArticle addScheduledNews(String name, LocalDateTime displayDate) throws Exception {
    var structure = fetchStructure(StructureInitializer.NEWS_STRUCTURE_EXTERNAL_REFERENCE_CODE);
    var externalReferenceCode = "content-type-test-" + name + "-" + System.nanoTime();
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
            Map.of(FI, name),
            null,
            Map.of(FI, externalReferenceCode),
            getContent(structure),
            structure.getStructureId(),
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
            getServiceContext());
    articles.add(article);
    return article;
  }

  private static JournalArticle update(JournalArticle article, ServiceContext serviceContext)
      throws Exception {
    var latest =
        journalArticleLocalService.getArticle(
            groupId,
            article.getArticleId(),
            journalArticleLocalService.getLatestVersion(groupId, article.getArticleId()));
    return journalArticleLocalService.updateArticle(
        TestPropsValues.getUserId(),
        groupId,
        latest.getFolderId(),
        latest.getArticleId(),
        latest.getVersion(),
        Map.of(FI, "Muokattu"),
        latest.getDescriptionMap(),
        latest.getContent(),
        latest.getLayoutUuid(),
        serviceContext);
  }

  private static DDMStructure fetchStructure(String externalReferenceCode) {
    var structure =
        ddmStructureLocalService.fetchStructureByExternalReferenceCode(
            externalReferenceCode, groupId, PortalUtil.getClassNameId(JournalArticle.class));
    Assert.assertNotNull("Structure " + externalReferenceCode + " not found", structure);
    return structure;
  }

  private static String getContent(DDMStructure structure) throws Exception {
    var formValues = new DDMFormValues(structure.getDDMForm());
    formValues.addAvailableLocale(FI);
    formValues.setDefaultLocale(FI);
    for (var fieldReference : List.of("ingress", "content")) {
      var field =
          structure.getDDMForm().getDDMFormFields().stream()
              .filter(ddmFormField -> fieldReference.equals(ddmFormField.getFieldReference()))
              .findFirst()
              .orElseThrow(() -> new AssertionError("Field " + fieldReference + " not found"));
      var value = new LocalizedValue(FI);
      value.addString(FI, "Sisältö");
      var fieldValue = new DDMFormFieldValue();
      fieldValue.setName(field.getName());
      fieldValue.setFieldReference(fieldReference);
      fieldValue.setInstanceId(StringUtil.randomString());
      fieldValue.setValue(value);
      formValues.addDDMFormFieldValue(fieldValue);
    }
    return journalConverter.getContent(
        structure, ddm.getFields(structure.getStructureId(), formValues), groupId);
  }

  private static ServiceContext getServiceContext() throws Exception {
    return ServiceContextTestUtil.getServiceContext(groupId, TestPropsValues.getUserId());
  }

  private static ServiceContext getDraftServiceContext() throws Exception {
    var serviceContext = getServiceContext();
    serviceContext.setWorkflowAction(WorkflowConstants.ACTION_SAVE_DRAFT);
    return serviceContext;
  }

  /** Records PUT /ohjaaja/internal-api/sisallot/{erc} and answers it with 204, or 500 if set. */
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
            "content-type-test-fake-backend");
    thread.setDaemon(true);
    thread.start();
    return serverSocket;
  }

  private static void answer(Socket socket) throws IOException {
    var reader =
        new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
    var requestLine = reader.readLine();
    var contentLength = 0;
    var line = reader.readLine();
    while (line != null && !line.isEmpty()) {
      if (line.toLowerCase(Locale.ROOT).startsWith("content-length:")) {
        contentLength = Integer.parseInt(line.substring("content-length:".length()).strip());
      }
      line = reader.readLine();
    }
    // The body is ASCII, so its length in characters is the same as in bytes
    var body = new StringBuilder();
    while (body.length() < contentLength) {
      body.append((char) reader.read());
    }

    var prefix = "PUT /ohjaaja" + PATH + "/";
    var status = "404 Not Found";
    if (requestLine != null && requestLine.startsWith(prefix)) {
      status = backendFails ? "500 Internal Server Error" : "204 No Content";
      var externalReferenceCode =
          requestLine.substring(prefix.length(), requestLine.lastIndexOf(' '));
      var type = body.toString().replaceFirst("^\\{\"tyyppi\":\"(\\w+)\"}$", "$1");
      calls.add(externalReferenceCode + " " + type);
    }
    var out = socket.getOutputStream();
    out.write(
        ("HTTP/1.1 "
                + status
                + "\r\nConnection: close\r\n"
                + (status.startsWith("204") ? "" : "Content-Length: 0\r\n")
                + "\r\n")
            .getBytes(StandardCharsets.US_ASCII));
    out.flush();
  }
}
