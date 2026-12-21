/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.news.model;

import java.util.List;

/** A page of the news, newest first. Pages are numbered from 1, and there is always one. */
public record NewsPage(List<News> items, int page, int pageSize, int totalCount, int lastPage) {

  public NewsPage {
    items = List.copyOf(items);
  }
}
