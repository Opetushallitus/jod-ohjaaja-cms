/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.contenttype.service;

import com.liferay.portal.kernel.log.Log;
import com.liferay.portal.kernel.log.LogFactoryUtil;
import fi.okm.jod.ohjaaja.cms.util.ContentType;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Sends the types of the contents one at a time in the background and retries the ones that fail.
 * What is still waiting when the node stops is lost.
 */
final class ContentTypeQueue {

  @FunctionalInterface
  interface Sender {
    void send(String externalReferenceCode, ContentType contentType)
        throws IOException, InterruptedException;
  }

  private static final Log log = LogFactoryUtil.getLog(ContentTypeQueue.class);

  private final Sender sender;
  private final List<Duration> retryDelays;
  // Holds only the latest type of each content, so a retry never overwrites a newer type
  private final Map<String, Pending> pending = new ConcurrentHashMap<>();
  private final AtomicLong nextId = new AtomicLong();
  private final ScheduledThreadPoolExecutor executor;

  /**
   * @param retryDelays the time to wait before each retry; after the last one the type is given up
   */
  ContentTypeQueue(Sender sender, List<Duration> retryDelays) {
    this.sender = sender;
    this.retryDelays = List.copyOf(retryDelays);
    executor =
        new ScheduledThreadPoolExecutor(
            1, Thread.ofPlatform().name("jod-content-type-queue").daemon().factory());
    executor.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
  }

  /** Never blocks or throws. */
  void add(String externalReferenceCode, ContentType contentType) {
    var added = createPending(contentType, 0);
    pending.put(externalReferenceCode, added);
    schedule(externalReferenceCode, added, Duration.ZERO);
  }

  void close() {
    executor.shutdownNow();
    if (!pending.isEmpty()) {
      log.warn("Stopped before the backend was told the types of " + pending.keySet());
    }
  }

  private Pending createPending(ContentType contentType, int retries) {
    return new Pending(nextId.getAndIncrement(), contentType, retries);
  }

  private void schedule(String externalReferenceCode, Pending next, Duration delay) {
    try {
      executor.schedule(
          () -> send(externalReferenceCode, next), delay.toMillis(), TimeUnit.MILLISECONDS);
    } catch (RejectedExecutionException e) {
      log.warn("Stopped before the backend was told the type of " + externalReferenceCode);
    }
  }

  private void send(String externalReferenceCode, Pending next) {
    if (!pending.remove(externalReferenceCode, next)) {
      // Added again meanwhile, which has a task of its own
      return;
    }
    try {
      sender.send(externalReferenceCode, next.contentType());
      if (log.isDebugEnabled()) {
        log.debug("Told the backend that " + externalReferenceCode + " is " + next.contentType());
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      log.warn("Stopped before the backend was told the type of " + externalReferenceCode);
    } catch (IOException | RuntimeException e) {
      retry(externalReferenceCode, next, e);
    }
  }

  private void retry(String externalReferenceCode, Pending failed, Exception e) {
    var message =
        "Failed to tell the backend that " + externalReferenceCode + " is " + failed.contentType();
    if (failed.retries() == retryDelays.size()) {
      log.error(message + ", giving up after " + (failed.retries() + 1) + " attempts", e);
      return;
    }
    var delay = retryDelays.get(failed.retries());
    log.warn(message + ", trying again in " + delay, e);
    // A newer type added meanwhile has already been scheduled
    var retry = createPending(failed.contentType(), failed.retries() + 1);
    if (pending.putIfAbsent(externalReferenceCode, retry) == null) {
      schedule(externalReferenceCode, retry, delay);
    }
  }

  /**
   * @param id unique, so that a task only sends what it was scheduled for
   */
  private record Pending(long id, ContentType contentType, int retries) {}
}
