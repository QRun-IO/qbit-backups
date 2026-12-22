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


import java.text.ParseException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Date;
import java.util.List;
import java.util.TimeZone;
import com.kingsrook.qbits.backups.BackupsQBitConfig;
import com.kingsrook.qbits.backups.BackupsRuntime;
import com.kingsrook.qbits.backups.model.BackupsTables;
import com.kingsrook.qbits.backups.permissions.BackupsPermissions;
import com.kingsrook.qbits.backups.processes.BackupsProcesses;
import com.kingsrook.qbits.backups.run.BackupCatalog;
import com.kingsrook.qqq.backend.core.actions.processes.BackendStep;
import com.kingsrook.qqq.backend.core.context.QContext;
import com.kingsrook.qqq.backend.core.exceptions.QException;
import com.kingsrook.qqq.backend.core.exceptions.QPermissionDeniedException;
import com.kingsrook.qqq.backend.core.logging.QLogger;
import com.kingsrook.qqq.backend.core.model.actions.processes.RunBackendStepInput;
import com.kingsrook.qqq.backend.core.model.actions.processes.RunBackendStepOutput;
import com.kingsrook.qqq.backend.core.model.actions.tables.query.QCriteriaOperator;
import com.kingsrook.qqq.backend.core.model.actions.tables.query.QFilterCriteria;
import com.kingsrook.qqq.backend.core.model.actions.tables.query.QFilterOrderBy;
import com.kingsrook.qqq.backend.core.model.actions.tables.query.QQueryFilter;
import com.kingsrook.qqq.backend.core.model.data.QRecord;
import com.kingsrook.qqq.backend.core.model.metadata.code.QCodeReference;
import com.kingsrook.qqq.backend.core.model.metadata.processes.QBackendStepMetaData;
import com.kingsrook.qqq.backend.core.model.metadata.processes.QProcessMetaData;
import com.kingsrook.qqq.backend.core.model.metadata.scheduleing.QScheduleMetaData;
import com.kingsrook.qqq.backend.core.model.scheduledjobs.ScheduledJob;
import com.kingsrook.qqq.backend.core.model.session.QSystemUserSession;
import com.kingsrook.qqq.backend.core.utils.StringUtils;
import org.quartz.CronExpression;
import static com.kingsrook.qqq.backend.core.logging.LogUtils.logPair;


/*******************************************************************************
 ** Runs the backups and the verifications that are due, in an application that
 ** has no scheduled-jobs table.
 **
 ** A plan's schedule is its own cron fields. Where the application has QQQ's
 ** scheduled-jobs table, each plan is kept in sync with a scheduled job of its
 ** own (BackupPlanSyncToScheduledJobProcess), which is what starts it. Where it
 ** has none, that sync quietly did nothing and no plan ever ran on its schedule
 ** unless the host built a scheduler of its own. This process is that scheduler,
 ** on the qbit's own: once a minute it starts every active plan whose cron has
 ** come due since the plan last started (or was created), and every
 ** verification that has come due since the plan was last verified.
 **
 ** Times that were missed (the application was down) collapse into one run. A
 ** run that fails counts as a start, so an outage is not followed by a retry
 ** every minute. The run itself is BackupScheduledRunProcess: the owner check,
 ** the one-run-per-plan lease, the alerts and the SLA are its, unchanged.
 **
 ** Only the scheduler may run it: it starts work with a full view of the
 ** application, which no request from a browser may ask for.
 *******************************************************************************/
public class BackupDuePlansProcess implements BackendStep
{
   private static final QLogger LOG = QLogger.getLogger(BackupDuePlansProcess.class);

   public static final String NAME = "backupRunDuePlans";

   private static final int EVERY_SECONDS = 60;



   /*******************************************************************************
    ** The process metadata: not in the nav; on the qbit's scheduler once a minute
    ** when it has one.
    *******************************************************************************/
   public static QProcessMetaData processMetaData(BackupsQBitConfig config)
   {
      QProcessMetaData process = new QProcessMetaData()
         .withName(NAME)
         .withLabel("Run due backup plans")
         .withIsHidden(true)
         .withStep(new QBackendStepMetaData().withName("tick").withCode(new QCodeReference(BackupDuePlansProcess.class)));
      process.setPermissionRules(BackupsTables.permissionRules());
      if(config != null && StringUtils.hasContent(config.getSchedulerName()))
      {
         process.setSchedule(new QScheduleMetaData()
            .withSchedulerName(config.getSchedulerName())
            .withRepeatSeconds(EVERY_SECONDS)
            .withInitialDelaySeconds(EVERY_SECONDS)
            .withDescription("Start the backups and verifications whose plan schedule has come due"));
      }
      return (BackupsProcesses.permission(process, BackupsPermissions.ADMIN));
   }



   /*******************************************************************************
    ** Start what is due.
    *******************************************************************************/
   @Override
   public void run(RunBackendStepInput input, RunBackendStepOutput output) throws QException
   {
      if(!(QContext.getQSession() instanceof QSystemUserSession))
      {
         throw (new QPermissionDeniedException("Backup plans are started by the scheduler."));
      }
      if(QContext.getQInstance().getTable(ScheduledJob.TABLE_NAME) != null)
      {
         ///////////////////////////////////////////////////////////////////////////
         // the application's scheduled jobs start the plans: starting them here   //
         // too would run every backup twice                                       //
         ///////////////////////////////////////////////////////////////////////////
         output.addValue("startedBy", "scheduledJobs");
         return;
      }

      BackupCatalog catalog  = new BackupCatalog();
      Instant       now      = BackupsRuntime.getClock().instant();
      int           backups  = 0;
      int           verifies = 0;
      for(QRecord plan : catalog.where(BackupsTables.PLAN, "isActive", true))
      {
         try
         {
            if(isDue(plan.getValueString("cronExpression"), plan.getValueString("cronTimeZoneId"), lastStart(catalog, plan), now))
            {
               new BackupScheduledRunProcess().run(new RunBackendStepInput().withRecords(List.of(plan)), new RunBackendStepOutput());
               backups++;
            }
            Instant verified = plan.getValueInstant("lastVerifiedDate");
            if(isDue(plan.getValueString("verifyCronExpression"), plan.getValueString("cronTimeZoneId"), verified == null ? plan.getValueInstant("createDate") : verified, now)
               && BackupScheduledRunProcess.ownerProblem(plan) == null)
            {
               new BackupScheduledVerifyProcess().run(new RunBackendStepInput().withRecords(List.of(plan)), new RunBackendStepOutput());
               verifies++;
            }
         }
         catch(QException | ParseException | RuntimeException e)
         {
            ///////////////////////////////////////////////////////////////////////////
            // the run and the verification record their own failure, with detail,    //
            // and alert. One plan's trouble must not keep the others from starting   //
            ///////////////////////////////////////////////////////////////////////////
            LOG.warn("A scheduled backup plan could not complete", logPair("plan", plan.getValueString("planKey")), logPair("failure", e.getClass().getSimpleName()));
         }
      }
      output.addValue("startedBy", "plans");
      output.addValue("backupsStarted", backups);
      output.addValue("verificationsStarted", verifies);
   }



   /*******************************************************************************
    ** When the plan last started a run, successful or not; for a plan that has
    ** never run, when it was created.
    *******************************************************************************/
   private static Instant lastStart(BackupCatalog catalog, QRecord plan) throws QException
   {
      List<QRecord> runs = catalog.query(BackupsTables.RUN, new QQueryFilter()
         .withCriteria(new QFilterCriteria("backupPlanId", QCriteriaOperator.EQUALS, plan.getValueInteger("id")))
         .withOrderBy(new QFilterOrderBy("id", false)).withLimit(1));
      Instant start = runs.isEmpty() ? null : runs.get(0).getValueInstant("startDate");
      return (start == null ? plan.getValueInstant("createDate") : start);
   }



   /*******************************************************************************
    ** Whether the cron has a time after "since" that is not after "now". A zone
    ** that is not a zone fails; it does not quietly become GMT.
    *******************************************************************************/
   static boolean isDue(String cron, String zone, Instant since, Instant now) throws ParseException
   {
      if(!StringUtils.hasContent(cron) || since == null)
      {
         return (false);
      }
      CronExpression expression = new CronExpression(cron);
      expression.setTimeZone(TimeZone.getTimeZone(ZoneId.of(StringUtils.hasContent(zone) ? zone : "UTC")));
      Date next = expression.getNextValidTimeAfter(Date.from(since));
      return (next != null && !next.toInstant().isAfter(now));
   }
}
