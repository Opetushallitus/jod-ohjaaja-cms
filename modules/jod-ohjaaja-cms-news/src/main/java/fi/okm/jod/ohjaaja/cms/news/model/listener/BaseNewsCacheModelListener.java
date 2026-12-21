/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.news.model.listener;

import com.liferay.portal.kernel.model.BaseModel;
import com.liferay.portal.kernel.model.BaseModelListener;
import fi.okm.jod.ohjaaja.cms.news.service.NewsService;
import org.osgi.service.component.annotations.Reference;

/** Clears the cached news when a model the news are read from changes. */
public abstract class BaseNewsCacheModelListener<T extends BaseModel<T>>
    extends BaseModelListener<T> {

  // Injected into the subclass components, see -dsannotations-options in bnd.bnd. Not private,
  // because the component runtime cannot set a private field of a superclass.
  @Reference protected NewsService newsService;

  @Override
  public void onAfterCreate(T model) {
    clearNewsCache(model);
  }

  @Override
  public void onAfterRemove(T model) {
    clearNewsCache(model);
  }

  @Override
  public void onAfterUpdate(T originalModel, T model) {
    clearNewsCache(model);
  }

  protected abstract boolean affectsNews(T model);

  private void clearNewsCache(T model) {
    if (model != null && affectsNews(model)) {
      newsService.clearCache();
    }
  }
}
