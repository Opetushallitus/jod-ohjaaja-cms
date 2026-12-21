/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.news.service;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Assert;
import org.junit.Test;

/** Unit tests for reading and keeping the NEWS feature flag. */
public class NewsFeatureFlagTest {

  private final AtomicInteger reads = new AtomicInteger();

  /** What the backend answers: true, false, or empty when the flag cannot be read. */
  private Optional<Boolean> answer = Optional.of(true);

  private final NewsFeatureFlag flag =
      new NewsFeatureFlag(
          () -> {
            reads.incrementAndGet();
            return answer;
          });

  @Test
  public void testFlagIsReadOnceWithinTheTimeToLive() {
    Assert.assertEquals(new NewsFeatureFlag.Value(true, true), flag.get());
    answer = Optional.of(false);

    Assert.assertEquals(new NewsFeatureFlag.Value(true, true), flag.get());
    Assert.assertEquals(1, reads.get());
  }

  @Test
  public void testClearMakesTheNextCallReadTheFlag() {
    flag.get();
    answer = Optional.of(false);

    flag.clear();

    Assert.assertEquals(new NewsFeatureFlag.Value(false, true), flag.get());
  }

  @Test
  public void testNewsAreHiddenUntilTheFlagHasBeenRead() {
    answer = Optional.empty();

    Assert.assertEquals(new NewsFeatureFlag.Value(false, false), flag.get());
  }

  @Test
  public void testLastValueReadIsUsedWhileTheFlagCannotBeRead() {
    flag.get();
    answer = Optional.empty();
    flag.clear();

    Assert.assertEquals(new NewsFeatureFlag.Value(true, false), flag.get());

    // Still the value last read, not the guess, after another failure
    flag.clear();
    Assert.assertEquals(new NewsFeatureFlag.Value(true, false), flag.get());

    answer = Optional.of(false);
    flag.clear();
    flag.get();
    answer = Optional.empty();
    flag.clear();

    Assert.assertEquals(new NewsFeatureFlag.Value(false, false), flag.get());
  }
}
