/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.news.rest.dto;

import jakarta.validation.constraints.NotNull;
import java.util.Collections;
import java.util.Map;

/**
 * A news article in the requested language, or in Finnish if it is not translated to it.
 *
 * @param id the ID of the structured content in headless delivery
 * @param slug_i18n the slug by language tag, e.g. "fi-FI", in the languages it has a URL in
 */
public record NewsDto(
    long id,
    @NotNull String externalReferenceCode,
    @NotNull String title,
    String ingress,
    @NotNull String datePublished,
    @NotNull Map<String, String> slug_i18n) {

  public NewsDto {
    slug_i18n = Collections.unmodifiableMap(slug_i18n);
  }
}
