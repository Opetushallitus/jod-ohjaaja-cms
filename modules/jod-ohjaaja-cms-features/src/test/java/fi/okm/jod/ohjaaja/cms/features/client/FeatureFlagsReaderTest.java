/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.features.client;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import fi.okm.jod.ohjaaja.cms.features.client.exception.FeaturesApiException;
import java.util.Map;
import org.junit.Test;

public class FeatureFlagsReaderTest {

  @Test
  public void readsKnownFeaturesAndSkipsUnknownOnes() throws Exception {
    var featureFlags =
        FeatureFlagsReader.read(
            """
            [
              {"feature": "COMMENTS", "enabled": true},
              {"feature": "SOMETHING_NEW", "enabled": true},
              {"feature": "NEWS", "enabled": true}
            ]
            """);

    assertEquals(Map.of(Feature.COMMENTS, true, Feature.NEWS, true), featureFlags);
  }

  @Test
  public void featureWithoutFlagInBackendIsDisabled() throws Exception {
    var featureFlags =
        FeatureFlagsReader.read(
            """
            [{"feature": "COMMENTS", "enabled": true}]
            """);

    assertEquals(Map.of(Feature.COMMENTS, true, Feature.NEWS, false), featureFlags);
  }

  @Test
  public void nullFlagsAreAnApiError() {
    assertThrows(FeaturesApiException.class, () -> FeatureFlagsReader.read("null"));
    assertThrows(FeaturesApiException.class, () -> FeatureFlagsReader.read("[null]"));
  }
}
