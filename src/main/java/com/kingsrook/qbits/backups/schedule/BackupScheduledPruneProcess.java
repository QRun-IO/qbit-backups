/*
 * Copyright (c) 2026 Kingsrook, LLC
 * SPDX-License-Identifier: Apache-2.0
 */

/*
 * Copyright 2026 Kingsrook, LLC
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.kingsrook.qbits.backups.schedule;


import java.util.List;
import com.kingsrook.qbits.backups.BackupsQBitConfig;
import com.kingsrook.qbits.backups.alerts.BackupAlertSink;
import com.kingsrook.qbits.backups.alerts.BackupAlerts;
import com.kingsrook.qbits.backups.model.BackupsTables;
import com.kingsrook.qbits.backups.permissions.BackupsPermissions;
import com.kingsrook.qbits.backups.processes.BackupsProcesses;
import com.kingsrook.qbits.backups.prune.BackupPruner;
import com.kingsrook.qbits.backups.run.BackupCatalog;
import com.kingsrook.qqq.backend.core.actions.processes.BackendStep;
import com.kingsrook.qqq.backend.core.context.QContext;
import com.kingsrook.qqq.backend.core.exceptions.QException;
import com.kingsrook.qqq.backend.core.logging.QLogger;
import com.kingsrook.qqq.backend.core.model.actions.processes.RunBackendStepInput;
import com.kingsrook.qqq.backend.core.model.actions.processes.RunBackendStepOutput;
import com.kingsrook.qqq.backend.core.model.data.QRecord;
import com.kingsrook.qqq.backend.core.model.metadata.code.QCodeReference;
import com.kingsrook.qqq.backend.core.model.metadata.processes.QBackendStepMetaData;
import com.kingsrook.qqq.backend.core.model.metadata.processes.QProcessMetaData;
import com.kingsrook.qqq.backend.core.model.metadata.scheduleing.QScheduleMetaData;
import com.kingsrook.qqq.backend.core.model.session.QSession;
import com.kingsrook.qqq.backend.core.utils.StringUtils;
import static com.kingsrook.qqq.backend.core.logging.LogUtils.logPair;


/*******************************************************************************
 ** The daily prune: every plan that is switched on is pruned to its retention
 ** (spec 10.3), with nobody there to pick plans or read a review screen.
 **
 ** "Prune per retention" (backupPrune) is the action a person runs on the plans
 ** they select; it shows what it will delete and waits. It used to carry the
 ** daily schedule too, and a scheduler that started it selected nothing, was
 ** told "No records were selected", logged a warning and went on: no old backup
 ** was ever deleted by the schedule. This process is what the schedule runs.
 **
 ** A plan that cannot be pruned raises backups.prune.failed (resolved by its
 ** next good prune) and does not stop the others. A plan that is switched off
 ** is left alone: its backups stay until a person prunes or deletes them.
 *******************************************************************************/
public class BackupScheduledPruneProcess implements BackendStep
{
   private static final QLogger LOG = QLogger.getLogger(BackupScheduledPruneProcess.class);

   public static final String NAME = "backupPruneScheduled";

   private static final int EVERY_SECONDS   = 24 * 3600;
   private static final int FIRST_AFTER     = 3600;
   private static final long BYTES_PER_MEBI = 1024L * 1024L;



   /*******************************************************************************
    ** The process metadata: not in the nav; on the qbit's scheduler once a day
    ** when it has one.
    *******************************************************************************/
   public static QProcessMetaData processMetaData(BackupsQBitConfig config)
   {
      QProcessMetaData process = new QProcessMetaData()
         .withName(NAME)
         .withLabel("Prune every backup plan")
         .withIsHidden(true)
         .withStep(new QBackendStepMetaData().withName("prune").withCode(new QCodeReference(BackupScheduledPruneProcess.class)));
      process.setPermissionRules(BackupsTables.permissionRules());
      if(config != null && StringUtils.hasContent(config.getSchedulerName()))
      {
         process.setSchedule(new QScheduleMetaData()
            .withSchedulerName(config.getSchedulerName())
            .withRepeatSeconds(EVERY_SECONDS)
            .withInitialDelaySeconds(FIRST_AFTER)
            .withDescription("Prune every active backup plan to its retention"));
      }
      return (BackupsProcesses.permission(process, BackupsPermissions.ADMIN));
   }



   /*******************************************************************************
    ** Prune every active plan; say what was done.
    *******************************************************************************/
   @Override
   public void run(RunBackendStepInput input, RunBackendStepOutput output) throws QException
   {
      QSession session = QContext.getQSession();
      String   user    = session == null || session.getUser() == null || session.getUser().getIdReference() == null ? "system:scheduler" : session.getUser().getIdReference();

      List<QRecord> plans       = new BackupCatalog().where(BackupsTables.PLAN, "isActive", true);
      int           pruned      = 0;
      int           failed      = 0;
      int           runsDeleted = 0;
      int           filesSwept  = 0;
      long          bytesFreed  = 0;
      for(QRecord plan : plans)
      {
         String planKey = plan.getValueString("planKey");
         try
         {
            BackupPruner.Outcome outcome = new BackupPruner().prune(plan, user);
            pruned++;
            runsDeleted += outcome.runsDeleted() + outcome.debrisPrefixesDeleted();
            filesSwept += outcome.filesSwept();
            bytesFreed += outcome.bytesFreed();
            BackupAlerts.resolve(BackupAlerts.PRUNE_FAILED, planKey);
         }
         catch(QException | RuntimeException e)
         {
            ///////////////////////////////////////////////////////////////////////////
            // one plan's trouble (a bucket that cannot be listed, a locked object)   //
            // must not leave the others unpruned. The class says what kind of        //
            // failure it was; a message could carry a key or an endpoint             //
            ///////////////////////////////////////////////////////////////////////////
            failed++;
            if(e instanceof RuntimeException)
            {
               //////////////////////////////////////////////////////////////////////////
               // a defect, not a condition of the storage: its stack trace says where, //
               // and holds no data                                                     //
               //////////////////////////////////////////////////////////////////////////
               LOG.warn("A backup plan could not be pruned", e, logPair("plan", planKey));
            }
            else
            {
               LOG.warn("A backup plan could not be pruned", logPair("plan", planKey), logPair("failure", e.getClass().getSimpleName()));
            }
            BackupAlerts.raise(BackupAlerts.PRUNE_FAILED, planKey, BackupAlertSink.Severity.WARNING, "Old backups of " + plan.getValueString("name") + " could not be deleted",
               "plan", planKey, "failure", e.getClass().getSimpleName());
         }
      }
      LOG.info("Scheduled prune finished", logPair("plansPruned", pruned), logPair("plansFailed", failed), logPair("runsDeleted", runsDeleted), logPair("filesSwept", filesSwept));
      output.addValue("plansPruned", pruned);
      output.addValue("plansFailed", failed);
      output.addValue("runsDeleted", runsDeleted);
      output.addValue("filesSwept", filesSwept);
      output.addValue("mebibytesFreed", bytesFreed / BYTES_PER_MEBI);
   }
}
