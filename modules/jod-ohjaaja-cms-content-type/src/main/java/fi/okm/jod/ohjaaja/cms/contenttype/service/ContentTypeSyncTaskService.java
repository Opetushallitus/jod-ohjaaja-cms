/*
 * Copyright (c) 2026 The Finnish Ministry of Education and Culture, The Finnish
 * The Ministry of Economic Affairs and Employment, The Finnish National Agency of
 * Education (Opetushallitus) and The Finnish Development and Administration centre
 * for ELY Centres and TE Offices (KEHA).
 *
 * Licensed under the EUPL-1.2-or-later.
 */

package fi.okm.jod.ohjaaja.cms.contenttype.service;

import com.liferay.portal.background.task.util.comparator.BackgroundTaskCreateDateComparator;
import com.liferay.portal.kernel.audit.AuditMessage;
import com.liferay.portal.kernel.audit.AuditRouter;
import com.liferay.portal.kernel.backgroundtask.BackgroundTask;
import com.liferay.portal.kernel.backgroundtask.BackgroundTaskManager;
import com.liferay.portal.kernel.backgroundtask.constants.BackgroundTaskConstants;
import com.liferay.portal.kernel.exception.PortalException;
import com.liferay.portal.kernel.log.Log;
import com.liferay.portal.kernel.log.LogFactoryUtil;
import com.liferay.portal.kernel.service.ServiceContext;
import com.liferay.portal.kernel.service.UserLocalService;
import fi.okm.jod.ohjaaja.cms.contenttype.background.task.ContentTypeSyncBackgroundTaskExecutor;
import fi.okm.jod.ohjaaja.cms.util.JodOhjaajaCmsUtil;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

/** Starts the synchronization of the content types as a background task. */
@Component(service = ContentTypeSyncTaskService.class)
public class ContentTypeSyncTaskService {

  private static final String TASK_NAME = "content-type-sync";

  // Liferay never resumes or cleans up a new task that was not picked up before a restart
  private static final Duration NEW_TASK_TIMEOUT = Duration.ofMinutes(10);

  private static final Log log = LogFactoryUtil.getLog(ContentTypeSyncTaskService.class);

  @Reference private AuditRouter auditRouter;
  @Reference private BackgroundTaskManager backgroundTaskManager;
  @Reference private JodOhjaajaCmsUtil jodOhjaajaCmsUtil;
  @Reference private UserLocalService userLocalService;

  /**
   * @return the started task, or the one that is already running
   */
  public BackgroundTask start(long userId) throws PortalException {
    var latest = fetchLatest();
    if (isRunning(latest)) {
      return latest;
    }
    var serviceContext = new ServiceContext();
    serviceContext.setScopeGroupId(getGroupId());
    serviceContext.setUserId(userId);
    var task =
        backgroundTaskManager.addBackgroundTask(
            userId,
            getGroupId(),
            TASK_NAME,
            ContentTypeSyncBackgroundTaskExecutor.class.getName(),
            new HashMap<>(),
            serviceContext);
    audit(userId);
    return task;
  }

  /**
   * @return the latest task, or null if there is none
   */
  public BackgroundTask fetchLatest() {
    var tasks =
        backgroundTaskManager.getBackgroundTasks(
            getGroupId(),
            ContentTypeSyncBackgroundTaskExecutor.class.getName(),
            0,
            1,
            BackgroundTaskCreateDateComparator.getInstance(false));
    return tasks.isEmpty() ? null : tasks.getFirst();
  }

  /** Whether the task is running or waiting to be run; false for null and abandoned tasks. */
  public boolean isRunning(BackgroundTask task) {
    if (task == null || task.isCompleted()) {
      return false;
    }
    return task.getStatus() != BackgroundTaskConstants.STATUS_NEW
        || task.getCreateDate().toInstant().isAfter(Instant.now().minus(NEW_TASK_TIMEOUT));
  }

  private long getGroupId() {
    return jodOhjaajaCmsUtil.getJodOhjaajaCmsGroup().getGroupId();
  }

  private void audit(long userId) {
    try {
      var user = userLocalService.getUser(userId);
      auditRouter.route(
          new AuditMessage(user.getCompanyId(), user.getUserId(), user.getFullName(), TASK_NAME));
    } catch (PortalException e) {
      log.error("Audit failed for action " + TASK_NAME + " by user " + userId, e);
    }
  }
}
