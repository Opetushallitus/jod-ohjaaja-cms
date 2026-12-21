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
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The news listing of the navigation, Ajankohtaista, that the UI shows the news under. */
public final class NewsListing {

  public static final String TYPE = "NewsListing";

  private NewsListing() {}

  /**
   * The news listing, or null if there is none. Found by its external reference code, as a submenu
   * of the same type may be added by hand.
   */
  public static NavigationItemDto find(List<NavigationItemDto> items) {
    if (items == null) {
      return null;
    }
    for (var item : items) {
      if (NavigationService.NEWS_LISTING_MENU_ITEM_EXTERNAL_REFERENCE_CODE.equals(
              item.externalReferenceCode())
          && TYPE.equals(item.type())) {
        return item;
      }
      var listing = find(item.children());
      if (listing != null) {
        return listing;
      }
    }
    return null;
  }

  /**
   * The slugs the news cannot have, by language: the paths right under the news listing that the UI
   * router opens a menu item at, in any language.
   */
  static Map<Language, Set<String>> getReservedSlugs(NavigationDto navigation) {
    var reserved = new EnumMap<Language, Set<String>>(Language.class);
    for (var language : Language.values()) {
      reserved.put(language, new HashSet<>());
    }
    var items = navigation != null ? navigation.navigationItems() : null;
    var listing = find(items);
    if (listing == null) {
      return reserved;
    }
    var routePaths = UiRoutes.getRouteOwners(items).keySet();
    for (var language : Language.values()) {
      var listingPath = UiRoutes.getPath(items, listing.id(), language);
      if (listingPath == null) {
        continue;
      }
      var prefix = listingPath + "/";
      for (var path : routePaths) {
        if (path.startsWith(prefix) && path.indexOf('/', prefix.length()) < 0) {
          reserved.get(language).add(path.substring(prefix.length()));
        }
      }
    }
    return reserved;
  }
}
