/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.sitemap.model;

import java.util.Collections;
import java.util.Date;
import java.util.Map;

/**
 * A published news article. News are not in the navigation, so the sitemap lists them under the
 * news listing.
 *
 * @param externalReferenceCode the ERC of the article
 * @param titles the titles by language: only the languages the article is available in
 * @param displayDate when the article was published; of news with the same URL the one published
 *     first keeps it
 * @param modifiedDate the modification date of the latest approved version
 */
public record NewsArticle(
    String externalReferenceCode,
    Map<Language, String> titles,
    Date displayDate,
    Date modifiedDate) {

  public NewsArticle {
    titles = Collections.unmodifiableMap(titles);
  }
}
