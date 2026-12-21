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
import fi.okm.jod.ohjaaja.cms.news.model.NewsPage;
import fi.okm.jod.ohjaaja.cms.news.rest.dto.NewsDto;
import fi.okm.jod.ohjaaja.cms.news.rest.dto.NewsPageDto;
import fi.okm.jod.ohjaaja.cms.news.service.NewsService;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Application;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.osgi.service.jaxrs.whiteboard.JaxrsWhiteboardConstants;

/** The public news API of jod-ohjaaja-ui, in the language of the Accept-Language header. */
@Component(
    immediate = true,
    property = {
      JaxrsWhiteboardConstants.JAX_RS_APPLICATION_BASE + "=/jod-news",
      JaxrsWhiteboardConstants.JAX_RS_NAME + "=News.Rest"
    },
    service = Application.class)
public class NewsRestApplication extends Application {

  static final int DEFAULT_PAGE_SIZE = 20;
  static final int MAX_PAGE_SIZE = 100;
  static final int MAX_EXTERNAL_REFERENCE_CODES = 100;

  private static final String JSON = "application/json";

  @Reference private NewsService newsService;

  @Override
  public Set<Object> getSingletons() {
    return Collections.singleton(this);
  }

  /**
   * A page of the news with a URL in the language, or with erc the news with the codes in any
   * language.
   */
  @GET
  @Produces(JSON)
  public Response news(
      @QueryParam("page") @DefaultValue("1") int page,
      @QueryParam("pageSize") @DefaultValue("" + DEFAULT_PAGE_SIZE) int pageSize,
      @QueryParam("erc") List<String> erc,
      @Context HttpHeaders httpHeaders) {

    var language = getLanguage(httpHeaders);
    var externalReferenceCodes =
        erc.stream()
            .flatMap(value -> Arrays.stream(value.split(",")))
            .map(String::strip)
            .filter(value -> !value.isEmpty())
            .distinct()
            .toList();

    if (!erc.isEmpty()) {
      if (externalReferenceCodes.size() > MAX_EXTERNAL_REFERENCE_CODES) {
        return badRequest("At most " + MAX_EXTERNAL_REFERENCE_CODES + " ERCs at a time");
      }
      var items =
          newsService.getPublishedNews().getByExternalReferenceCodes(externalReferenceCodes);
      return ok(
          language,
          toDto(new NewsPage(items, 1, Math.max(1, items.size()), items.size(), 1), language));
    }

    if (page < 1) {
      return badRequest("page must be at least 1");
    }
    if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
      return badRequest("pageSize must be between 1 and " + MAX_PAGE_SIZE);
    }
    return ok(
        language,
        toDto(newsService.getPublishedNews().getPage(language, page, pageSize), language));
  }

  @GET
  @Path("/by-slug/{slug}")
  @Produces(JSON)
  public Response newsBySlug(@PathParam("slug") String slug, @Context HttpHeaders httpHeaders) {
    var language = getLanguage(httpHeaders);
    return newsService
        .getPublishedNews()
        .getBySlug(language, slug)
        .map(news -> ok(language, toDto(news, language)))
        .orElseGet(
            () ->
                Response.status(Response.Status.NOT_FOUND)
                    .type(JSON)
                    .entity(Collections.singletonMap("message", "News not found"))
                    .build());
  }

  private static Language getLanguage(HttpHeaders httpHeaders) {
    return getLanguage(httpHeaders != null ? httpHeaders.getAcceptableLanguages() : null);
  }

  /** The first supported language, Finnish if there is none. Matches by code: sv-FI is Swedish. */
  static Language getLanguage(List<Locale> acceptableLanguages) {
    if (acceptableLanguages != null) {
      for (var locale : acceptableLanguages) {
        var language = toLanguage(locale);
        if (language != null) {
          return language;
        }
      }
    }
    return Language.DEFAULT;
  }

  private static Language toLanguage(Locale locale) {
    for (var language : Language.values()) {
      if (language.locale().getLanguage().equalsIgnoreCase(locale.getLanguage())) {
        return language;
      }
    }
    return null;
  }

  private static NewsPageDto toDto(NewsPage page, Language language) {
    return new NewsPageDto(
        page.items().stream().map(news -> toDto(news, language)).toList(),
        page.page(),
        page.pageSize(),
        page.totalCount(),
        page.lastPage());
  }

  /** In the language, or in Finnish or another language if the article is not translated to it. */
  static NewsDto toDto(News news, Language language) {
    var titleLanguage = news.titles().containsKey(language) ? language : Language.DEFAULT;
    if (!news.titles().containsKey(titleLanguage)) {
      titleLanguage = news.titles().keySet().stream().findFirst().orElse(language);
    }
    var slugs = new LinkedHashMap<String, String>();
    news.slugs().forEach((slugLanguage, slug) -> slugs.put(slugLanguage.languageTag(), slug));
    return new NewsDto(
        news.id(),
        news.externalReferenceCode(),
        news.titles().getOrDefault(titleLanguage, ""),
        news.ingresses().get(titleLanguage),
        news.datePublished() != null
            // Via epoch millis, as a java.sql.Date from the database does not support toInstant()
            ? Instant.ofEpochMilli(news.datePublished().getTime())
                .truncatedTo(ChronoUnit.SECONDS)
                .toString()
            : "",
        slugs);
  }

  private static Response ok(Language language, Object entity) {
    return Response.ok(entity, JSON)
        .header(HttpHeaders.CONTENT_LANGUAGE, language.languageTag())
        .header(HttpHeaders.VARY, HttpHeaders.ACCEPT_LANGUAGE)
        .build();
  }

  private static Response badRequest(String message) {
    return Response.status(Response.Status.BAD_REQUEST)
        .type(JSON)
        .entity(Collections.singletonMap("message", message))
        .build();
  }
}
