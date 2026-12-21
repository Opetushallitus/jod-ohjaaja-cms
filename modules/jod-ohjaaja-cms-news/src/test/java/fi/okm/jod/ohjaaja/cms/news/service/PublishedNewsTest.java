/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.news.service;

import fi.okm.jod.ohjaaja.cms.navigation.dto.NavigationDto;
import fi.okm.jod.ohjaaja.cms.navigation.dto.NavigationItemDto;
import fi.okm.jod.ohjaaja.cms.navigation.service.NavigationService;
import fi.okm.jod.ohjaaja.cms.news.model.Language;
import fi.okm.jod.ohjaaja.cms.news.model.News;
import fi.okm.jod.ohjaaja.cms.util.SlugUtil;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.Assert;
import org.junit.Test;

/** Unit tests for the slugs of the news and the queries of the news API. */
public class PublishedNewsTest {

  private static final String FI = "fi-FI";
  private static final String SV = "sv-SE";
  private static final String EN = "en-US";

  private final AtomicLong ids = new AtomicLong(100);
  private final List<News> news = new ArrayList<>();

  @Test
  public void testSlugIsMadeFromTheTitleInEachTranslatedLanguage() {
    news("news-1", Map.of(FI, "Uusi opas ohjaajille!", EN, "New guide"), "2026-10-01");

    var article = build().getNews().getFirst();

    Assert.assertEquals(
        Map.of(Language.FI, "uusi-opas-ohjaajille", Language.EN, "new-guide"), article.slugs());
  }

  @Test
  public void testNewsAddedFirstKeepsTheSlugAndTheLaterOnesGetNumbersWhateverTheDisplayDates() {
    news("news-1", Map.of(FI, "Käyttökatko"), "2026-10-03");
    news("news-2", Map.of(FI, "KÄYTTÖKATKO!"), "2026-10-01");
    news("news-3", Map.of(FI, "Käyttökatko"), "2026-10-02");

    var published = build();

    Assert.assertEquals("kayttokatko", slug(published, "news-1", Language.FI));
    Assert.assertEquals("kayttokatko-2", slug(published, "news-2", Language.FI));
    Assert.assertEquals("kayttokatko-3", slug(published, "news-3", Language.FI));
  }

  @Test
  public void testNumberedSlugSkipsASlugAlreadyTaken() {
    news("news-1", Map.of(FI, "Katko 2"), "2026-10-01");
    news("news-2", Map.of(FI, "Katko"), "2026-10-02");
    news("news-3", Map.of(FI, "Katko"), "2026-10-03");

    var published = build();

    Assert.assertEquals("katko-2", slug(published, "news-1", Language.FI));
    Assert.assertEquals("katko", slug(published, "news-2", Language.FI));
    Assert.assertEquals("katko-3", slug(published, "news-3", Language.FI));
  }

  @Test
  public void testAddingANewsArticleDoesNotChangeTheSlugsOfEarlierOnes() {
    news("news-1", Map.of(FI, "Katko"), "2026-10-01");
    news("news-2", Map.of(FI, "Katko"), "2026-10-02");
    var before = build();
    // A later one whose own slug is the numbered slug of an earlier one
    news("news-3", Map.of(FI, "Katko 2"), "2026-10-03");

    var after = build();

    Assert.assertEquals(slug(before, "news-1", Language.FI), slug(after, "news-1", Language.FI));
    Assert.assertEquals(slug(before, "news-2", Language.FI), slug(after, "news-2", Language.FI));
    Assert.assertEquals("katko-2-2", slug(after, "news-3", Language.FI));
  }

  @Test
  public void testSlugsAreUniqueWithinALanguageOnly() {
    news("news-1", Map.of(FI, "Nyhet"), "2026-10-01");
    news("news-2", Map.of(SV, "Nyhet"), "2026-10-02");

    var published = build();

    Assert.assertEquals("nyhet", slug(published, "news-1", Language.FI));
    Assert.assertEquals("nyhet", slug(published, "news-2", Language.SV));
  }

  @Test
  public void testTitleWithoutLettersOrDigitsGivesNoSlug() {
    news("news-1", Map.of(FI, "!!!", EN, "News"), "2026-10-01");

    Assert.assertEquals(Map.of(Language.EN, "news"), build().getNews().getFirst().slugs());
  }

  @Test
  public void testMenuItemsUnderTheNewsListingReserveTheirSlugs() {
    news("news-1", Map.of(FI, "Tapahtumat", EN, "Events"), "2026-10-01");
    var child = item("CategoryListing", "cat-1", Map.of(FI, "Tapahtumat"), List.of());
    var listing =
        item(
            NewsListing.TYPE,
            NavigationService.NEWS_LISTING_MENU_ITEM_EXTERNAL_REFERENCE_CODE,
            Map.of(FI, "Ajankohtaista"),
            List.of(child));

    var published = build(navigation(listing));

    Assert.assertEquals("tapahtumat-2", slug(published, "news-1", Language.FI));
    // The UI routes the child with its Finnish slug in every language it has no slug in
    Assert.assertEquals("events", slug(published, "news-1", Language.EN));
  }

  @Test
  public void testMenuItemsUnderTheNewsListingReserveTheirSlugsInEveryLanguage() {
    // The router does not tell the languages apart: /sv/news/events opens the English item
    news("news-1", Map.of(SV, "Events"), "2026-10-01");
    var child = item("CategoryListing", "cat-1", Map.of(SV, "Evenemang", EN, "Events"), List.of());
    var listing =
        item(
            NewsListing.TYPE,
            NavigationService.NEWS_LISTING_MENU_ITEM_EXTERNAL_REFERENCE_CODE,
            Map.of(FI, "Ajankohtaista", SV, "News", EN, "News"),
            List.of(child));

    Assert.assertEquals("events-2", slug(build(navigation(listing)), "news-1", Language.SV));
  }

  @Test
  public void testChildrenOfAnotherItemAtThePathOfTheNewsListingReserveTheirSlugs() {
    news("news-1", Map.of(FI, "Tapahtumat"), "2026-10-01");
    var child = item("CategoryListing", "cat-1", Map.of(FI, "Tapahtumat"), List.of());
    var other = item("CategoryMain", "cat-2", Map.of(FI, "Ajankohtaista"), List.of(child));
    var listing =
        item(
            NewsListing.TYPE,
            NavigationService.NEWS_LISTING_MENU_ITEM_EXTERNAL_REFERENCE_CODE,
            Map.of(FI, "Ajankohtaista"),
            List.of());

    Assert.assertEquals(
        "tapahtumat-2", slug(build(navigation(other, listing)), "news-1", Language.FI));
  }

  @Test
  public void testMenuItemsUnderAnotherMenuItemDoNotReserveSlugs() {
    news("news-1", Map.of(FI, "Tapahtumat"), "2026-10-01");
    var child = item("CategoryListing", "cat-1", Map.of(FI, "Tapahtumat"), List.of());
    var handMade = item(NewsListing.TYPE, "hand-made", Map.of(FI, "Tiedotteet"), List.of(child));

    Assert.assertEquals("tapahtumat", slug(build(navigation(handMade)), "news-1", Language.FI));
  }

  @Test
  public void testNewsAreNewestFirst() {
    news("news-1", Map.of(FI, "Eka"), "2026-10-01");
    news("news-3", Map.of(FI, "Kolmas"), "2026-10-03");
    news("news-2", Map.of(FI, "Toka"), "2026-10-02");

    Assert.assertEquals(List.of("news-3", "news-2", "news-1"), ercs(build().getNews()));
  }

  @Test
  public void testPagesAreNewestFirstWithTheTotalCount() {
    for (var day = 1; day <= 5; day++) {
      news("news-" + day, Map.of(FI, "Uutinen " + day), "2026-10-0" + day);
    }
    var published = build();

    var first = published.getPage(Language.FI, 1, 2);
    var last = published.getPage(Language.FI, 3, 2);
    var past = published.getPage(Language.FI, 4, 2);

    Assert.assertEquals(List.of("news-5", "news-4"), ercs(first.items()));
    Assert.assertEquals(5, first.totalCount());
    Assert.assertEquals(3, first.lastPage());
    Assert.assertEquals(List.of("news-1"), ercs(last.items()));
    Assert.assertTrue(past.items().isEmpty());
    Assert.assertEquals(5, past.totalCount());
  }

  @Test
  public void testPageOfALanguageHasOnlyTheNewsTranslatedToIt() {
    news("news-1", Map.of(FI, "Uutinen", SV, "Nyhet"), "2026-10-01");
    news("news-2", Map.of(FI, "Toinen"), "2026-10-02");

    var page = build().getPage(Language.SV, 1, 10);

    Assert.assertEquals(List.of("news-1"), ercs(page.items()));
    Assert.assertEquals(1, page.totalCount());
    Assert.assertEquals(1, page.lastPage());
  }

  @Test
  public void testEmptyPageHasOneLastPage() {
    var page = build().getPage(Language.FI, 1, 10);

    Assert.assertTrue(page.items().isEmpty());
    Assert.assertEquals(1, page.lastPage());
  }

  @Test
  public void testHugePageNumberDoesNotOverflow() {
    news("news-1", Map.of(FI, "Uutinen"), "2026-10-01");

    Assert.assertTrue(build().getPage(Language.FI, Integer.MAX_VALUE, 100).items().isEmpty());
  }

  @Test
  public void testNewsAreFoundByExternalReferenceCodesNewestFirst() {
    news("news-1", Map.of(FI, "Eka"), "2026-10-01");
    news("news-2", Map.of(SV, "Andra"), "2026-10-02");
    news("news-3", Map.of(FI, "Kolmas"), "2026-10-03");

    var found =
        build().getByExternalReferenceCodes(List.of("news-1", "article-1", "news-2", "news-1"));

    // Also the ones without a URL in the requested language, but not other content
    Assert.assertEquals(List.of("news-2", "news-1"), ercs(found));
  }

  @Test
  public void testEveryNewsArticleIsFoundAtEachOfItsSlugs() {
    news("news-1", Map.of(FI, "Sama", SV, "Samma", EN, "Same"), "2026-10-01");
    news("news-2", Map.of(FI, "Sama", SV, "Samma", EN, "Same"), "2026-10-02");
    news("news-3", Map.of(FI, "Sama", EN, "Same"), "2026-10-03");

    var published = build();

    for (var article : published.getNews()) {
      article
          .slugs()
          .forEach(
              (language, slug) ->
                  Assert.assertEquals(
                      article.externalReferenceCode(),
                      published.getBySlug(language, slug).orElseThrow().externalReferenceCode()));
    }
    Assert.assertTrue(published.getBySlug(Language.FI, "tuntematon").isEmpty());
    // A slug of another language
    Assert.assertTrue(published.getBySlug(Language.FI, "samma").isEmpty());
  }

  private PublishedNews build() {
    return build(null);
  }

  private PublishedNews build(NavigationDto navigation) {
    return PublishedNews.of(news, NewsListing.getReservedSlugs(navigation), true);
  }

  private static String slug(PublishedNews published, String erc, Language language) {
    return published.getNews().stream()
        .filter(article -> article.externalReferenceCode().equals(erc))
        .findFirst()
        .orElseThrow()
        .slugs()
        .get(language);
  }

  private static List<String> ercs(List<News> news) {
    return news.stream().map(News::externalReferenceCode).toList();
  }

  /** Adds a news article: the ones added later have a higher ID. */
  private void news(String erc, Map<String, String> titles, String datePublished) {
    var titlesByLanguage = new EnumMap<Language, String>(Language.class);
    for (var language : Language.values()) {
      if (titles.containsKey(language.languageTag())) {
        titlesByLanguage.put(language, titles.get(language.languageTag()));
      }
    }
    var date = Date.from(Instant.parse(datePublished + "T09:00:00Z"));
    news.add(new News(ids.incrementAndGet(), erc, titlesByLanguage, Map.of(), date, date, null));
  }

  private NavigationDto navigation(NavigationItemDto... items) {
    return new NavigationDto(1L, 1L, List.of(items), Map.of());
  }

  private NavigationItemDto item(
      String type, String erc, Map<String, String> names, List<NavigationItemDto> children) {
    return new NavigationItemDto(
        ids.incrementAndGet(),
        names.getOrDefault(FI, "fallback"),
        names,
        SlugUtil.sluggify(names.getOrDefault(FI, "fallback")),
        SlugUtil.sluggifyAll(names),
        "",
        Map.of(),
        type,
        false,
        false,
        false,
        false,
        erc,
        null,
        null,
        children,
        0L);
  }
}
