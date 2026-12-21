/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.news.model;

import java.io.Serializable;
import java.util.Collections;
import java.util.Date;
import java.util.EnumMap;
import java.util.Map;

/**
 * A published news article the guest may view.
 *
 * @param id the resourcePrimKey, also the ID of the structured content in headless delivery
 * @param datePublished the display date
 * @param slugs the slug by language, only in the languages the article has a URL in
 */
public record News(
    long id,
    String externalReferenceCode,
    Map<Language, String> titles,
    Map<Language, String> ingresses,
    Date datePublished,
    Date modifiedDate,
    Map<Language, String> slugs)
    implements Serializable {

  // Cached and shared by all requests, so it must not be modifiable
  public News {
    titles = unmodifiable(titles);
    ingresses = unmodifiable(ingresses);
    slugs = unmodifiable(slugs);
  }

  public News withSlugs(Map<Language, String> newSlugs) {
    return new News(
        id, externalReferenceCode, titles, ingresses, datePublished, modifiedDate, newSlugs);
  }

  private static Map<Language, String> unmodifiable(Map<Language, String> map) {
    var copy = new EnumMap<Language, String>(Language.class);
    if (map != null) {
      copy.putAll(map);
    }
    return Collections.unmodifiableMap(copy);
  }
}
