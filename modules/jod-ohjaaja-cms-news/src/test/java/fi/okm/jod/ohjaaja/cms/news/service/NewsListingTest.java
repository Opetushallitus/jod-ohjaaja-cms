/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.news.service;

import fi.okm.jod.ohjaaja.cms.navigation.dto.NavigationItemDto;
import fi.okm.jod.ohjaaja.cms.navigation.service.NavigationService;
import fi.okm.jod.ohjaaja.cms.util.SlugUtil;
import java.util.List;
import java.util.Map;
import org.junit.Assert;
import org.junit.Test;

public class NewsListingTest {

  private static final String FI = "fi-FI";

  @Test
  public void testNewsListingIsFoundUnderACategory() {
    var listing =
        item(
            NewsListing.TYPE,
            NavigationService.NEWS_LISTING_MENU_ITEM_EXTERNAL_REFERENCE_CODE,
            Map.of(FI, "Ajankohtaista"),
            List.of());
    var category = item("CategoryMain", "cat-1", Map.of(FI, "Kategoria"), List.of(listing));

    Assert.assertSame(listing, NewsListing.find(List.of(category)));
  }

  @Test
  public void testNewsListingWhoseTypeWasChangedIsNotOne() {
    var listing =
        item(
            "node",
            NavigationService.NEWS_LISTING_MENU_ITEM_EXTERNAL_REFERENCE_CODE,
            Map.of(FI, "Ajankohtaista"),
            List.of());

    Assert.assertNull(NewsListing.find(List.of(listing)));
  }

  private NavigationItemDto item(
      String type, String erc, Map<String, String> names, List<NavigationItemDto> children) {
    return new NavigationItemDto(
        1L,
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
