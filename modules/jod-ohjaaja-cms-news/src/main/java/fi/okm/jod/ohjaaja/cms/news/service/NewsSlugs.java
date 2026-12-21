/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.news.service;

import com.liferay.portal.kernel.log.Log;
import com.liferay.portal.kernel.log.LogFactoryUtil;
import fi.okm.jod.ohjaaja.cms.news.model.Language;
import fi.okm.jod.ohjaaja.cms.news.model.News;
import fi.okm.jod.ohjaaja.cms.util.SlugUtil;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Gives the news slugs made from their titles. Of news with the same slug the one added first keeps
 * it and the later ones are numbered, e.g. kayttokatko-2. The slugs are not stored, so the numbers
 * may change when an earlier article with the same title is published, renamed or removed.
 */
final class NewsSlugs {

  private static final Log log = LogFactoryUtil.getLog(NewsSlugs.class);

  private NewsSlugs() {}

  static List<News> assign(Collection<News> news, Map<Language, Set<String>> reserved) {
    var taken = new EnumMap<Language, Set<String>>(Language.class);
    for (var language : Language.values()) {
      taken.put(language, new HashSet<>(reserved.getOrDefault(language, Set.of())));
    }

    return news.stream()
        .sorted(Comparator.comparingLong(News::id))
        .map(
            article -> {
              var slugs = new EnumMap<Language, String>(Language.class);
              article
                  .titles()
                  .forEach(
                      (language, title) -> {
                        var slug = getFreeSlug(SlugUtil.sluggify(title), taken.get(language));
                        if (slug != null) {
                          slugs.put(language, slug);
                        } else {
                          log.warn(
                              "News "
                                  + article.externalReferenceCode()
                                  + " has no URL in language "
                                  + language.code()
                                  + ": its title has no letters or digits");
                        }
                      });
              return article.withSlugs(slugs);
            })
        .toList();
  }

  /** The slug, or the first free numbered one, which is then taken; null for an empty slug. */
  private static String getFreeSlug(String slug, Set<String> taken) {
    if (slug.isEmpty()) {
      return null;
    }
    var candidate = slug;
    for (var number = 2; !taken.add(candidate); number++) {
      candidate = slug + "-" + number;
    }
    return candidate;
  }
}
