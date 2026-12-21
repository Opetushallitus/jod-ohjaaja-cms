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
import java.util.List;

/** A page of news, newest first, in the shape of the pages of headless delivery. */
public record NewsPageDto(
    @NotNull List<NewsDto> items, int page, int pageSize, int totalCount, int lastPage) {

  public NewsPageDto {
    items = List.copyOf(items);
  }
}
