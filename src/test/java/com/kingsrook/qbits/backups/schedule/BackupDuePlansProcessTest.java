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


import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import com.kingsrook.qbits.backups.BackupsQBitConfig;
import com.kingsrook.qbits.backups.BackupsTestUtils;
import com.kingsrook.qbits.backups.VerifyTestSupport;
import com.kingsrook.qbits.backups.model.BackupsTables;
import com.kingsrook.qbits.backups.run.BackupCatalog;
import com.kingsrook.qqq.backend.core.context.QContext;
import com.kingsrook.qqq.backend.core.model.actions.processes.RunBackendStepInput;
import com.kingsrook.qqq.backend.core.model.actions.processes.RunBackendStepOutput;
import com.kingsrook.qqq.backend.core.model.data.QRecord;
import com.kingsrook.qqq.backend.core.model.scheduledjobs.ScheduledJobsMetaDataProvider;
import com.kingsrook.qqq.backend.core.model.session.QSession;
import com.kingsrook.qqq.backend.core.model.session.QSystemUserSession;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;


/*******************************************************************************
 ** Plans run on their own schedule in an application that has no scheduled-jobs
 ** table: the qbit starts what is due, once, and nothing that is not.
 *******************************************************************************/
class BackupDuePlansProcessTest
{
   private static final Map<String, java.io.Serializable> NIGHTLY = Map.of("cronExpression", "0 0 2 * * ?", "cronTimeZoneId", "UTC", "ownerUserId", "jmaes");



   /*******************************************************************************
    ** An application with the qbit and no scheduled-jobs table, a clock that can be
    ** moved, and the scheduler's session.
    *******************************************************************************/
   @BeforeEach
   void setUp() throws Exception
   {
      VerifyTestSupport.setUp(5);
      QContext.setQSession(new QSystemUserSession());
   }



   /*******************************************************************************
    **
    *******************************************************************************/
   private static RunBackendStepOutput tick() throws Exception
   {
      RunBackendStepOutput output = new RunBackendStepOutput();
      new BackupDuePlansProcess().run(new RunBackendStepInput(), output);
      return (output);
   }



   /*******************************************************************************
    **
    *******************************************************************************/
   private static List<QRecord> runsOf(QRecord plan) throws Exception
   {
      return (new BackupCatalog().where(BackupsTables.RUN, "backupPlanId", plan.getValueInteger("id")));
   }



   /*******************************************************************************
    ** A cron is due when it has a time after the last start that is not after now,
    ** in the plan's zone. A cron or a zone that is not one fails; it is not guessed.
    *******************************************************************************/
   @Test
   void testDueTimesRespectZonesAndMissedTimesCollapse() throws Exception
   {
      Instant since = Instant.parse("2026-11-04T00:00:00Z");
      assertThat(BackupDuePlansProcess.isDue("0 0 8 * * ?", "America/Chicago", since, Instant.parse("2026-11-04T13:59:59Z"))).isFalse();
      assertThat(BackupDuePlansProcess.isDue("0 0 8 * * ?", "America/Chicago", since, Instant.parse("2026-11-04T14:00:00Z"))).isTrue();
      assertThat(BackupDuePlansProcess.isDue("0 0 8 * * ?", "UTC", since, since.plusSeconds(172800))).as("two missed nights are one due time").isTrue();
      assertThat(BackupDuePlansProcess.isDue("0 0 8 * * ?", null, since, Instant.parse("2026-11-04T08:00:00Z"))).as("no zone is UTC").isTrue();
      assertThat(BackupDuePlansProcess.isDue(null, "UTC", since, since.plusSeconds(172800))).as("a plan with no cron is run by hand only").isFalse();
      assertThat(BackupDuePlansProcess.isDue("0 * * * * ?", "UTC", since, since)).isFalse();
      assertThat(BackupDuePlansProcess.isDue("0 * * * * ?", "UTC", null, since)).isFalse();
      assertThatThrownBy(() -> BackupDuePlansProcess.isDue("invalid", "UTC", since, since)).isInstanceOf(java.text.ParseException.class);
      assertThatThrownBy(() -> BackupDuePlansProcess.isDue("0 * * * * ?", "Fake/Zone", since, since)).isInstanceOf(java.time.DateTimeException.class);
   }



   /*******************************************************************************
    ** Only the scheduler starts plans: a person's request is refused.
    *******************************************************************************/
   @Test
   void testAPersonCannotRunIt() throws Exception
   {
      QContext.setQSession(new QSession().withPermissions("backups.admin"));
      assertThatThrownBy(BackupDuePlansProcessTest::tick).hasMessageContaining("started by the scheduler");
   }



   /*******************************************************************************
    ** A plan that is on and has a cron is started when its time has come, once: not
    ** before, not again in the next minute, and once for several missed nights. A
    ** plan that is off, and a plan with no cron, are never started.
    *******************************************************************************/
   @Test
   void testADuePlanIsStartedOnceAndOthersAreNot() throws Exception
   {
      QRecord nightly = VerifyTestSupport.plan(NIGHTLY);
      QRecord off     = VerifyTestSupport.plan(Map.of("name", "Off", "planKey", "off", "prefix", "off", "isActive", false, "cronExpression", "0 0 2 * * ?", "cronTimeZoneId", "UTC", "ownerUserId", "jmaes"));
      QRecord byHand  = VerifyTestSupport.plan(Map.of("name", "By hand", "planKey", "by-hand", "prefix", "by-hand", "ownerUserId", "jmaes"));

      assertThat(tick().getValueInteger("backupsStarted")).as("created just now: its first time has not come").isZero();
      assertThat(runsOf(nightly)).isEmpty();

      VerifyTestSupport.clock.advance(Duration.ofDays(1));
      RunBackendStepOutput first = tick();
      assertThat(first.getValueString("startedBy")).isEqualTo("plans");
      assertThat(first.getValueInteger("backupsStarted")).isEqualTo(1);
      assertThat(runsOf(nightly)).singleElement().satisfies(run ->
      {
         assertThat(run.getValueString("trigger")).isEqualTo("SCHEDULED");
         assertThat(run.getValueString("requestedByUserId")).isEqualTo("system:scheduler");
         assertThat(run.getValueString("status")).startsWith("SUCCEEDED");
      });

      VerifyTestSupport.clock.advance(Duration.ofMinutes(1));
      assertThat(tick().getValueInteger("backupsStarted")).as("a minute later it is not due again").isZero();

      VerifyTestSupport.clock.advance(Duration.ofDays(3));
      assertThat(tick().getValueInteger("backupsStarted")).as("three missed nights are one run").isEqualTo(1);
      assertThat(runsOf(nightly)).hasSize(2);
      assertThat(runsOf(off)).as("a plan that is switched off").isEmpty();
      assertThat(runsOf(byHand)).as("a plan with no cron").isEmpty();
   }



   /*******************************************************************************
    ** The verification cron is started the same way, after the plan has a backup.
    *******************************************************************************/
   @Test
   void testADueVerificationIsStarted() throws Exception
   {
      QRecord plan = VerifyTestSupport.plan(Map.of("cronExpression", "0 0 2 * * ?", "verifyCronExpression", "0 0 4 * * ?", "cronTimeZoneId", "UTC", "ownerUserId", "jmaes"));

      VerifyTestSupport.clock.advance(Duration.ofDays(1));
      RunBackendStepOutput output = tick();
      assertThat(output.getValueInteger("backupsStarted")).isEqualTo(1);
      assertThat(output.getValueInteger("verificationsStarted")).isEqualTo(1);
      assertThat(new BackupCatalog().where(BackupsTables.VERIFICATION, "backupRunId", runsOf(plan).get(0).getValueInteger("id"))).as("the run was verified").isNotEmpty();
      assertThat(VerifyTestSupport.reload(plan).getValueInstant("lastVerifiedDate")).isNotNull();

      VerifyTestSupport.clock.advance(Duration.ofMinutes(1));
      assertThat(tick().getValueInteger("verificationsStarted")).as("a minute later it is not due again").isZero();
   }



   /*******************************************************************************
    ** Where the application has the scheduled-jobs table, its scheduled jobs start
    ** the plans, and this process starts nothing: no backup runs twice.
    *******************************************************************************/
   @Test
   void testItStandsAsideWhereScheduledJobsStartThePlans() throws Exception
   {
      QRecord plan = VerifyTestSupport.plan(NIGHTLY);
      new ScheduledJobsMetaDataProvider().defineAll(QContext.getQInstance(), BackupsTestUtils.BACKEND, null);

      VerifyTestSupport.clock.advance(Duration.ofDays(1));
      RunBackendStepOutput output = tick();
      assertThat(output.getValueString("startedBy")).isEqualTo("scheduledJobs");
      assertThat(runsOf(plan)).isEmpty();
   }



   /*******************************************************************************
    ** With a scheduler on the config it is on that scheduler, once a minute; with
    ** none it is not scheduled. It is not in the navigation.
    *******************************************************************************/
   @Test
   void testItIsOnTheQbitsScheduler()
   {
      var scheduled = BackupDuePlansProcess.processMetaData(new BackupsQBitConfig().withSchedulerName("testScheduler"));
      assertThat(scheduled.getSchedule().getSchedulerName()).isEqualTo("testScheduler");
      assertThat(scheduled.getSchedule().getRepeatSeconds()).isEqualTo(60);
      assertThat(scheduled.getIsHidden()).isTrue();
      assertThat(BackupDuePlansProcess.processMetaData(new BackupsQBitConfig()).getSchedule()).isNull();
      assertThat(QContext.getQInstance().getProcess(BackupDuePlansProcess.NAME)).as("produced with the qbit").isNotNull();
   }
}
