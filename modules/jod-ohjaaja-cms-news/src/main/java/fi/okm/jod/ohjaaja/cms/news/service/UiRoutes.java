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
import fi.okm.jod.ohjaaja.cms.news.model.Language;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The paths jod-ohjaaja-ui routes the navigation at (src/routes/index.tsx). The routes of all
 * languages are siblings under /:lng, so the language in the URL does not matter.
 */
public final class UiRoutes {

  // URL paths, not file paths
  private static final String PATH_SEPARATOR = "/";

  private UiRoutes() {}

  /** The ID of the item the UI opens at each path without the language, e.g. "/a/b". */
  public static Map<String, Long> getRouteOwners(List<NavigationItemDto> navigationItems) {
    var withChildren = new HashMap<String, Long>();
    var leaves = new HashMap<String, Long>();
    for (var language : Language.values()) {
      addRoutes(navigationItems, "", language, withChildren, leaves);
    }
    var owners = new HashMap<>(leaves);
    owners.putAll(withChildren);
    return owners;
  }

  /**
   * The path of the item in the language without the language, or null if it is not in the items or
   * it or an ancestor has no slug.
   */
  public static String getPath(List<NavigationItemDto> items, long itemId, Language language) {
    return findPath(items, "", itemId, language);
  }

  private static String findPath(
      List<NavigationItemDto> items, String parentPath, long itemId, Language language) {
    if (items == null) {
      return null;
    }
    for (var item : items) {
      var slug = getRouteSlug(item, language);
      if (slug.isEmpty()) {
        continue;
      }
      var path = parentPath + PATH_SEPARATOR + slug;
      if (item.id() == itemId) {
        return path;
      }
      var childPath = findPath(item.children(), path, itemId, language);
      if (childPath != null) {
        return childPath;
      }
    }
    return null;
  }

  private static void addRoutes(
      List<NavigationItemDto> items,
      String parentPath,
      Language language,
      Map<String, Long> withChildren,
      Map<String, Long> leaves) {

    if (items == null) {
      return;
    }
    for (var item : items) {
      var slug = getRouteSlug(item, language);
      if (slug.isEmpty()) {
        continue;
      }
      var path = parentPath + PATH_SEPARATOR + slug;
      var children = item.children() != null ? item.children() : List.<NavigationItemDto>of();
      (children.isEmpty() ? leaves : withChildren).putIfAbsent(path, item.id());
      addRoutes(children, path, language, withChildren, leaves);
    }
  }

  /** The path segment the UI routes the item with in the language (src/utils/navigation.ts). */
  static String getRouteSlug(NavigationItemDto item, Language language) {
    var slug = item.slug_i18n() != null ? item.slug_i18n().get(language.languageTag()) : null;
    if (slug == null || slug.isEmpty()) {
      slug = item.slug();
    }
    return slug != null ? slug : "";
  }
}
