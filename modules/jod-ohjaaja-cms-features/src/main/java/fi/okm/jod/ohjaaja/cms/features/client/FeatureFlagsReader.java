/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.features.client;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import fi.okm.jod.ohjaaja.cms.features.client.exception.FeaturesApiException;
import fi.okm.jod.ohjaaja.cms.features.dto.FeatureFlagDto;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;

final class FeatureFlagsReader {

  // Features the backend knows but this enum does not are read as null and skipped
  private static final ObjectMapper OBJECT_MAPPER =
      new ObjectMapper()
          .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
          .configure(DeserializationFeature.READ_UNKNOWN_ENUM_VALUES_AS_NULL, true);

  private FeatureFlagsReader() {}

  static Map<Feature, Boolean> read(String json) throws FeaturesApiException {
    var featureFlags = new EnumMap<Feature, Boolean>(Feature.class);
    for (var feature : Feature.values()) {
      featureFlags.put(feature, false);
    }
    FeatureFlagDto[] flags;
    try {
      flags = OBJECT_MAPPER.readValue(json, FeatureFlagDto[].class);
    } catch (JsonProcessingException e) {
      throw new FeaturesApiException(e);
    }
    if (flags == null || Arrays.asList(flags).contains(null)) {
      throw new FeaturesApiException("Invalid feature flags: " + json);
    }
    for (var flag : flags) {
      if (flag.feature() != null) {
        featureFlags.put(flag.feature(), flag.enabled());
      }
    }
    return featureFlags;
  }
}
