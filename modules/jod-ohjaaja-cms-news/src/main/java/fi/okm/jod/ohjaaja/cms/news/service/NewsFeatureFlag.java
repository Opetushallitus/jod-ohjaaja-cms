/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.news.service;

import com.liferay.portal.kernel.log.Log;
import com.liferay.portal.kernel.log.LogFactoryUtil;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * The NEWS feature flag of jod-ohjaaja, read at most once a {@link #TIME_TO_LIVE}. While it cannot
 * be read, the last value read is used, and before the first read the news are hidden.
 */
final class NewsFeatureFlag {

  static final String FEATURE = "NEWS";

  static final Duration TIME_TO_LIVE = Duration.ofMinutes(1);

  /** How long a request waits for the first read; a read gives up after 5 seconds. */
  private static final Duration FIRST_READ_WAIT = Duration.ofSeconds(10);

  private static final Log log = LogFactoryUtil.getLog(NewsFeatureFlag.class);

  private final Supplier<Optional<Boolean>> reader;
  private final ReentrantLock readLock = new ReentrantLock();

  private volatile State state;

  /**
   * @param reader reads the flag from the backend: empty if it could not be read
   */
  NewsFeatureFlag(Supplier<Optional<Boolean>> reader) {
    this.reader = reader;
  }

  /**
   * The flag. Only one request reads it: when it has been read before, the other requests get the
   * previous value meanwhile, and otherwise they wait for the read.
   */
  Value get() {
    var current = state;
    if (current != null && current.isValid()) {
      return current.value();
    }
    if (current == null) {
      if (!tryLock()) {
        return new Value(false, false);
      }
    } else if (!readLock.tryLock()) {
      return current.value();
    }

    try {
      current = state;
      if (current != null && current.isValid()) {
        return current.value();
      }
      state = read(current);
      return state.value();
    } finally {
      readLock.unlock();
    }
  }

  /** Makes the next call read the flag again, keeping the last value for when the read fails. */
  void clear() {
    // Without the lock, as the model listeners call this in the middle of a transaction
    var current = state;
    if (current != null) {
      state = new State(current.value(), current.lastRead(), Instant.MIN);
    }
  }

  private State read(State previous) {
    var expiresAt = Instant.now().plus(TIME_TO_LIVE);
    var enabled = reader.get();
    if (enabled.isPresent()) {
      return new State(new Value(enabled.get(), true), enabled.get(), expiresAt);
    }
    var lastRead = previous != null ? previous.lastRead() : null;
    var guess = Boolean.TRUE.equals(lastRead);
    log.warn(
        "Could not read the feature "
            + FEATURE
            + ", "
            + (guess ? "showing" : "hiding")
            + " the news and trying again in "
            + TIME_TO_LIVE);
    return new State(new Value(guess, false), lastRead, expiresAt);
  }

  private boolean tryLock() {
    try {
      return readLock.tryLock(FIRST_READ_WAIT.toMillis(), TimeUnit.MILLISECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return false;
    }
  }

  /**
   * @param known false if the flag could not be read and {@code enabled} is a guess
   */
  record Value(boolean enabled, boolean known) {}

  /**
   * @param lastRead the value last read from the backend, or null if it has never been read
   */
  private record State(Value value, Boolean lastRead, Instant expiresAt) {

    boolean isValid() {
      return Instant.now().isBefore(expiresAt);
    }
  }
}
