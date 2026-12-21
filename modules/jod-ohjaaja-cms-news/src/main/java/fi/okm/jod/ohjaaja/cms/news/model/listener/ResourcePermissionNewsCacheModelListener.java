/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.news.model.listener;

import com.liferay.journal.model.JournalArticle;
import com.liferay.journal.model.JournalFolder;
import com.liferay.portal.kernel.model.ModelListener;
import com.liferay.portal.kernel.model.ResourcePermission;
import java.util.Set;
import org.osgi.service.component.annotations.Component;

@Component(service = ModelListener.class)
public class ResourcePermissionNewsCacheModelListener
    extends BaseNewsCacheModelListener<ResourcePermission> {

  private static final Set<String> VIEW_PERMISSION_CHECKED_MODELS =
      Set.of(JournalArticle.class.getName(), JournalFolder.class.getName());

  // Only the news the guest may view are shown, the articles also inherit the view permission of
  // their folder
  @Override
  protected boolean affectsNews(ResourcePermission resourcePermission) {
    return VIEW_PERMISSION_CHECKED_MODELS.contains(resourcePermission.getName());
  }
}
