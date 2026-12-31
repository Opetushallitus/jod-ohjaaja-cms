/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.contenttype.background.task;

import com.liferay.portal.kernel.backgroundtask.BackgroundTask;
import com.liferay.portal.kernel.backgroundtask.BackgroundTaskExecutor;
import com.liferay.portal.kernel.backgroundtask.BackgroundTaskResult;
import com.liferay.portal.kernel.backgroundtask.BaseBackgroundTaskExecutor;
import com.liferay.portal.kernel.backgroundtask.constants.BackgroundTaskConstants;
import com.liferay.portal.kernel.backgroundtask.display.BackgroundTaskDisplay;
import fi.okm.jod.ohjaaja.cms.contenttype.service.ContentTypeSyncService;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

@Component(
    property =
        "background.task.executor.class.name=fi.okm.jod.ohjaaja.cms.contenttype.background.task.ContentTypeSyncBackgroundTaskExecutor",
    service = BackgroundTaskExecutor.class)
public class ContentTypeSyncBackgroundTaskExecutor extends BaseBackgroundTaskExecutor {

  @Reference private ContentTypeSyncService contentTypeSyncService;

  public ContentTypeSyncBackgroundTaskExecutor() {
    setIsolationLevel(BackgroundTaskConstants.ISOLATION_LEVEL_COMPANY);
  }

  @Override
  public BackgroundTaskResult execute(BackgroundTask backgroundTask) throws Exception {
    var result = contentTypeSyncService.syncAll();
    return new BackgroundTaskResult(
        result.isComplete()
            ? BackgroundTaskConstants.STATUS_SUCCESSFUL
            : BackgroundTaskConstants.STATUS_FAILED,
        result.describe());
  }

  // Liferay clones the executor for each task; a stateless one can be shared
  @Override
  @SuppressWarnings({"java:S2975", "java:S1182"})
  public BackgroundTaskExecutor clone() {
    return this;
  }

  @Override
  public BackgroundTaskDisplay getBackgroundTaskDisplay(BackgroundTask backgroundTask) {
    return null;
  }
}
