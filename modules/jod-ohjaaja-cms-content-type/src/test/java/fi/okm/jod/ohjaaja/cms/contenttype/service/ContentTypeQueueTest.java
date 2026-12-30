/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.contenttype.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import fi.okm.jod.ohjaaja.cms.util.ContentType;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Test;

public class ContentTypeQueueTest {

  private static final Duration SHORT = Duration.ofMillis(20);

  private final BlockingQueue<String> attempts = new LinkedBlockingQueue<>();
  private ContentTypeQueue queue;

  @After
  public void tearDown() {
    queue.close();
  }

  @Test
  public void shouldRetryUntilTheTypeIsSent() throws Exception {
    var failures = new CountDownLatch(2);
    queue =
        createQueue(
            (erc, type) -> {
              attempts.add(erc + ":" + type);
              if (failures.getCount() > 0) {
                failures.countDown();
                throw new IOException("test");
              }
            },
            SHORT,
            SHORT,
            SHORT);

    queue.add("a", ContentType.NEWS);

    for (var i = 0; i < 3; i++) {
      assertEquals("a:NEWS", nextAttempt());
    }
    assertNoMoreAttempts();
  }

  @Test
  public void shouldGiveUpAfterTheLastRetryAndGoOnWithTheOthers() throws Exception {
    queue =
        createQueue(
            (erc, type) -> {
              attempts.add(erc);
              if ("a".equals(erc)) {
                throw new IllegalStateException("test");
              }
            },
            SHORT,
            SHORT);

    queue.add("a", ContentType.NEWS);

    for (var i = 0; i < 3; i++) {
      assertEquals("a", nextAttempt());
    }
    assertNoMoreAttempts();
    queue.add("b", ContentType.NEWS);
    assertEquals("b", nextAttempt());
  }

  @Test
  public void shouldWaitBetweenRetriesWhenTheSameContentIsAddedRepeatedly() throws Exception {
    var markers = new LinkedBlockingQueue<String>();
    queue =
        createQueue(
            (erc, type) -> {
              if ("marker".equals(erc)) {
                markers.add(erc);
                return;
              }
              attempts.add(erc);
              throw new IOException("test");
            },
            Duration.ofSeconds(1),
            Duration.ofMinutes(1));

    for (var i = 0; i < 3; i++) {
      queue.add("a", ContentType.NEWS);
      assertEquals("a", nextAttempt());
      // Sent only after the failure has been handled, as the queue has one thread
      queue.add("marker", ContentType.NEWS);
      assertEquals("marker", markers.poll(5, TimeUnit.SECONDS));
    }

    assertEquals("a", nextAttempt());
    assertNoMoreAttempts();
  }

  @Test
  public void shouldNotOverwriteANewerTypeWithARetry() throws Exception {
    var firstAttemptStarted = new CountDownLatch(1);
    var newerTypeAdded = new CountDownLatch(1);
    var sent = new LinkedBlockingQueue<ContentType>();
    queue =
        createQueue(
            (erc, type) -> {
              // Only the first attempt fails, so a retry of the old type would be sent
              if (firstAttemptStarted.getCount() > 0) {
                firstAttemptStarted.countDown();
                newerTypeAdded.await();
                throw new IOException("test");
              }
              sent.add(type);
            },
            SHORT);

    queue.add("a", ContentType.ARTICLE);
    assertTrue(firstAttemptStarted.await(5, TimeUnit.SECONDS));
    queue.add("a", ContentType.NEWS);
    newerTypeAdded.countDown();

    assertEquals(ContentType.NEWS, sent.poll(5, TimeUnit.SECONDS));
    // Long enough for a retry of the old type to have been sent
    var last = sent.poll(200, TimeUnit.MILLISECONDS);
    assertTrue("Sent after the newer type: " + last, last == null || last == ContentType.NEWS);
  }

  @Test
  public void shouldIgnoreTypesAddedOnceClosed() {
    queue = createQueue((erc, type) -> attempts.add(erc));
    queue.close();

    queue.add("a", ContentType.NEWS);

    assertTrue(attempts.isEmpty());
  }

  private static ContentTypeQueue createQueue(
      ContentTypeQueue.Sender sender, Duration... retryDelays) {
    return new ContentTypeQueue(sender, List.of(retryDelays));
  }

  private String nextAttempt() throws InterruptedException {
    return attempts.poll(5, TimeUnit.SECONDS);
  }

  private void assertNoMoreAttempts() throws InterruptedException {
    assertNull(attempts.poll(200, TimeUnit.MILLISECONDS));
  }
}
