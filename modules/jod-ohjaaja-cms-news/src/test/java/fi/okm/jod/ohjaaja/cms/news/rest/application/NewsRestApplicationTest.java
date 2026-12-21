/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.news.rest.application;

import fi.okm.jod.ohjaaja.cms.news.model.Language;
import fi.okm.jod.ohjaaja.cms.news.model.News;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.Assert;
import org.junit.Test;

/** Unit tests for the language and the JSON of the news API. */
public class NewsRestApplicationTest {

  @Test
  public void testLanguageIsTheFirstSupportedOneOfTheAcceptLanguageHeader() {
    Assert.assertEquals(
        Language.SV,
        NewsRestApplication.getLanguage(
            List.of(Locale.forLanguageTag("de-DE"), Locale.forLanguageTag("sv-FI"), Locale.US)));
    Assert.assertEquals(
        Language.EN, NewsRestApplication.getLanguage(List.of(Locale.forLanguageTag("en"))));
  }

  @Test
  public void testLanguageIsFinnishByDefault() {
    Assert.assertEquals(Language.FI, NewsRestApplication.getLanguage(null));
    Assert.assertEquals(Language.FI, NewsRestApplication.getLanguage(List.of()));
    Assert.assertEquals(
        Language.FI, NewsRestApplication.getLanguage(List.of(Locale.forLanguageTag("de"))));
  }

  @Test
  public void testNewsArticleIsInTheRequestedLanguageWithTheSlugsOfAllLanguages() {
    var dto = NewsRestApplication.toDto(news(), Language.SV);

    Assert.assertEquals(42L, dto.id());
    Assert.assertEquals("news-1", dto.externalReferenceCode());
    Assert.assertEquals("Nyhet", dto.title());
    Assert.assertEquals("Ingress sv", dto.ingress());
    Assert.assertEquals("2026-12-15T06:57:14Z", dto.datePublished());
    Assert.assertEquals(Map.of("fi-FI", "uutinen", "sv-SE", "nyhet"), dto.slug_i18n());
  }

  @Test
  public void testUntranslatedNewsArticleIsInFinnish() {
    var dto = NewsRestApplication.toDto(news(), Language.EN);

    Assert.assertEquals("Uutinen", dto.title());
    Assert.assertEquals("Ingressi", dto.ingress());
  }

  /** With a date as the database gives it, which does not support every Date method. */
  private static News news() {
    var datePublished = Timestamp.from(Instant.parse("2026-12-15T06:57:14.123Z"));
    return new News(
        42L,
        "news-1",
        Map.of(Language.FI, "Uutinen", Language.SV, "Nyhet"),
        Map.of(Language.FI, "Ingressi", Language.SV, "Ingress sv"),
        datePublished,
        datePublished,
        Map.of(Language.FI, "uutinen", Language.SV, "nyhet"));
  }
}
