/*
 * Copyright (c) 2021-2026 Kingsrook, LLC
 * SPDX-License-Identifier: Apache-2.0
 */

/*
 * QQQ - Low-code Application Framework for Engineers.
 * Copyright (C) 2021-2026.  Kingsrook, LLC
 * 651 N Broad St Ste 205 # 6917 | Middletown DE 19709 | United States
 * contact@kingsrook.com
 * https://github.com/Kingsrook/
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.kingsrook.qbits.backups.restore;


import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.zip.GZIPInputStream;
import com.kingsrook.qbits.backups.BackupsRuntime;
import com.kingsrook.qbits.backups.BackupsTestUtils;
import com.kingsrook.qbits.backups.LifecycleTestSupport;
import com.kingsrook.qbits.backups.manifest.BackupManifest;
import com.kingsrook.qbits.backups.model.BackupsTables;
import com.kingsrook.qbits.backups.run.BackupCatalog;
import com.kingsrook.qbits.backups.run.BackupRunCoordinator;
import com.kingsrook.qbits.backups.run.BackupRunResult;
import com.kingsrook.qbits.backups.verify.BackupVerifier;
import com.kingsrook.qbits.backups.verify.VerificationOutcome;
import com.kingsrook.qqq.backend.core.actions.tables.DeleteAction;
import com.kingsrook.qqq.backend.core.actions.tables.QueryAction;
import com.kingsrook.qqq.backend.core.context.QContext;
import com.kingsrook.qqq.backend.core.model.actions.tables.delete.DeleteInput;
import com.kingsrook.qqq.backend.core.model.actions.tables.query.QFilterOrderBy;
import com.kingsrook.qqq.backend.core.model.actions.tables.query.QQueryFilter;
import com.kingsrook.qqq.backend.core.model.actions.tables.query.QueryInput;
import com.kingsrook.qqq.backend.core.model.data.QRecord;
import com.kingsrook.qqq.backend.core.model.metadata.fields.QFieldMetaData;
import com.kingsrook.qqq.backend.core.model.metadata.fields.QFieldType;
import com.kingsrook.qqq.backend.core.model.metadata.tables.QTableMetaData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;


/*******************************************************************************
 ** BLOBs and heavy fields as separate objects (spec 8.3), end to end: a backup in
 ** each format and policy, the objects it leaves, verification of them, and a
 ** restore that brings the exact bytes back.  Also the heartbeat and table list a
 ** restore leaves on its run row, which is what lets a backup refuse to start while
 ** it runs.
 *******************************************************************************/
class RestoreBlobsTest
{
   private byte[] big;
   private byte[] small;



   /*******************************************************************************
    ** A table with a BLOB and a heavy text, and three rows: a large random BLOB, a
    ** small one with an awkward heavy text, and one with neither.
    *******************************************************************************/
   @BeforeEach
   void setUp() throws Exception
   {
      BackupsTestUtils.init();
      QContext.getQInstance().addTable(new QTableMetaData().withName("attachment").withBackendName(BackupsTestUtils.BACKEND).withPrimaryKeyField("id")
         .withField(new QFieldMetaData("id", QFieldType.INTEGER))
         .withField(new QFieldMetaData("name", QFieldType.STRING))
         .withField(new QFieldMetaData("payload", QFieldType.BLOB))
         .withField(new QFieldMetaData("notes", QFieldType.TEXT).withIsHeavy(true)));

      big = new byte[300_000];
      new Random(11).nextBytes(big);
      small = new byte[] { 0, 10, 13, 44, 34, (byte) 200, 0 };
      List<Map<String, Serializable>> rows = new java.util.ArrayList<>();
      rows.add(row(1, "big", big, "first, with comma"));
      rows.add(row(2, "small", small, "multi\nline \"quoted\" é中"));
      rows.add(row(3, "none", null, null));
      BackupsTestUtils.insert("attachment", rows);
   }



   /*******************************************************************************
    ** One attachment row.
    *******************************************************************************/
   private static Map<String, Serializable> row(int id, String name, byte[] payload, String notes)
   {
      Map<String, Serializable> row = new LinkedHashMap<>();
      row.put("id", id);
      row.put("name", name);
      row.put("payload", payload);
      row.put("notes", notes);
      return (row);
   }



   /*******************************************************************************
    ** The decompressed text of the first part of a table.
    *******************************************************************************/
   private static String partText(BackupRunResult run, String table) throws Exception
   {
      BackupManifest manifest = RestoreTestSupport.manifest(run);
      byte[]         stored   = BackupsTestUtils.BACKUPS.getBytes(run.getRunPrefix() + manifest.table(table).parts().get(0).key());
      return (new String(new GZIPInputStream(new java.io.ByteArrayInputStream(stored)).readAllBytes(), StandardCharsets.UTF_8));
   }



   /*******************************************************************************
    ** CSV with the default policy: the BLOB is an object and a reference in the row,
    ** never base64; the heavy text stays inline.
    *******************************************************************************/
   @Test
   void csvAlwaysReferencesBlobs() throws Exception
   {
      BackupRunResult run = RestoreTestSupport.backup(Map.of("format", "CSV"));
      String          csv = partText(run, "attachment");

      String prefix = run.getRunPrefix() + "tables/attachment/";
      assertThat(BackupsTestUtils.BACKUPS.getBytes(prefix + "blobs/1/payload.bin")).isEqualTo(big);
      assertThat(BackupsTestUtils.BACKUPS.getBytes(prefix + "blobs/2/payload.bin")).isEqualTo(small);
      assertThat(BackupsTestUtils.BACKUPS.getBytes(prefix + "blobs/3/payload.bin")).as("a null BLOB has no object").isNull();
      assertThat(BackupsTestUtils.BACKUPS.getBytes(prefix + "blobs/1/notes.bin")).as("heavy text is inline under INLINE").isNull();

      assertThat(csv).doesNotContain(java.util.Base64.getEncoder().encodeToString(small));
      assertThat(csv).contains("\"{\"\"blob\"\":\"\"blobs/1/payload.bin\"\",\"\"sha256\"\":\"\"").contains("first, with comma");
      assertThat(csv.length()).as("the 300 KB BLOB is not in the row").isLessThan(2_000);
   }



   /*******************************************************************************
    ** SEPARATE_OBJECTS in JSONL: BLOBs and heavy fields are objects with references
    ** in the rows; verification checks the objects and passes; a damaged object fails
    ** it; and a restore returns the exact bytes and text.
    *******************************************************************************/
   @Test
   void separateObjectsJsonlVerifiesAndRestores() throws Exception
   {
      BackupRunResult run   = RestoreTestSupport.backup(Map.of("heavyFieldPolicy", "SEPARATE_OBJECTS"));
      String          jsonl = partText(run, "attachment");
      String          prefix = run.getRunPrefix() + "tables/attachment/";

      assertThat(BackupsTestUtils.BACKUPS.getBytes(prefix + "blobs/1/payload.bin")).isEqualTo(big);
      assertThat(BackupsTestUtils.BACKUPS.getBytes(prefix + "blobs/2/notes.bin")).isEqualTo("multi\nline \"quoted\" é中".getBytes(StandardCharsets.UTF_8));
      assertThat(jsonl).contains("\"notes\":{\"blob\":\"blobs/1/notes.bin\"").contains("\"payload\":{\"blob\":\"blobs/2/payload.bin\"").contains("\"payload\":null");
      assertThat(jsonl).doesNotContain("first, with comma");

      List<VerificationOutcome> outcomes = new BackupVerifier().verifyThrough(run.getRunId(), BackupVerifier.CONTENT, "MANUAL", "tester");
      assertThat(outcomes).extracting(VerificationOutcome::status).containsExactly("PASSED", "PASSED");

      ///////////////////////////////////////////////////////////////////////////
      // lose the rows, restore, and compare every byte                           //
      ///////////////////////////////////////////////////////////////////////////
      DeleteInput delete = new DeleteInput("attachment");
      delete.setPrimaryKeys(List.of(1, 2, 3));
      new DeleteAction().execute(delete);
      assertThat(RestoreTestSupport.rows("attachment")).isEmpty();

      RestoreOutcome outcome = new RestoreEngine().execute(RestoreTestSupport.request(run, RestoreRequest.MODE_UPSERT, "attachment"));
      assertThat(outcome.getTables().get("attachment").getInserted()).isEqualTo(3);
      List<QRecord> restored = new QueryAction().execute(new QueryInput("attachment").withShouldFetchHeavyFields(true).withFilter(new QQueryFilter().withOrderBy(new QFilterOrderBy("id", true)))).getRecords();
      assertThat((byte[]) restored.get(0).getValue("payload")).isEqualTo(big);
      assertThat(restored.get(0).getValueString("notes")).isEqualTo("first, with comma");
      assertThat((byte[]) restored.get(1).getValue("payload")).isEqualTo(small);
      assertThat(restored.get(1).getValueString("notes")).isEqualTo("multi\nline \"quoted\" é中");
      assertThat(restored.get(2).getValue("payload")).isNull();
      assertThat(restored.get(2).getValue("notes")).isNull();

      //////////////////////////////////////////////////////////////////////////////
      // the restore leaves its heartbeat and the tables it covers on its run row //
      //////////////////////////////////////////////////////////////////////////////
      QRecord restoreRow = new BackupCatalog().get(BackupsTables.RESTORE_RUN, outcome.getRestoreRunId()).orElseThrow();
      assertThat(restoreRow.getValueInstant("heartbeatDate")).isNotNull();
      assertThat(BackupCatalog.restoreScopeTables(restoreRow)).containsExactly("attachment");

      ///////////////////////////////////////////////////////////////////////////
      // a flipped byte in an object fails content verification, naming it        //
      ///////////////////////////////////////////////////////////////////////////
      byte[] damaged = big.clone();
      damaged[1000] ^= 0x7f;
      BackupsTestUtils.BACKUPS.corrupt(prefix + "blobs/1/payload.bin", damaged);
      outcomes = new BackupVerifier().verifyThrough(run.getRunId(), BackupVerifier.CONTENT, "MANUAL", "tester");
      assertThat(outcomes.get(1).status()).isEqualTo("FAILED");
      assertThat(outcomes.get(1).messages()).anyMatch(m -> m.contains("blobs/1/payload.bin") && m.contains("field payload"));
   }



   /*******************************************************************************
    ** Both formats at once, with SEPARATE_OBJECTS: one set of objects (the writers share
    ** a store), references in both, and a restore that reads back the same data.
    *******************************************************************************/
   @Test
   void bothFormatsShareTheObjects() throws Exception
   {
      BackupRunResult run = RestoreTestSupport.backup(Map.of("format", "JSONL_AND_CSV", "heavyFieldPolicy", "SEPARATE_OBJECTS"));
      String          prefix = run.getRunPrefix() + "tables/attachment/";
      assertThat(BackupsTestUtils.BACKUPS.list(prefix + "blobs/")).extracting(o -> o.key().substring(prefix.length()))
         .containsExactlyInAnyOrder("blobs/1/payload.bin", "blobs/1/notes.bin", "blobs/2/payload.bin", "blobs/2/notes.bin");
      assertThat(RestoreTestSupport.manifest(run).table("attachment").parts()).extracting(BackupManifest.Part::format).containsExactlyInAnyOrder("JSONL", "CSV");

      List<VerificationOutcome> outcomes = new BackupVerifier().verifyThrough(run.getRunId(), BackupVerifier.CONTENT, "MANUAL", "tester");
      assertThat(outcomes).extracting(VerificationOutcome::status).containsExactly("PASSED", "PASSED");
   }

   /*******************************************************************************
    ** With client-side encryption the objects are encrypted like the parts (never a
    ** plaintext attachment in the bucket), and a test restore - which decodes every row
    ** into a scratch table and hashes it against the backup - reproduces the rows.
    *******************************************************************************/
   @Test
   void encryptedObjectsAndTestRestore() throws Exception
   {
      java.util.Map<String, String> env = new java.util.HashMap<>();
      byte[] kek = new byte[32];
      new java.security.SecureRandom().nextBytes(kek);
      env.put("BLOB_TEST_KEK", java.util.Base64.getEncoder().encodeToString(kek));
      BackupsRuntime.getConfig().withKeyProvider(new com.kingsrook.qqq.backend.core.crypto.EnvKeyProvider(env::get));

      QRecord plan = LifecycleTestSupport.plan(Map.of("encryptionMode", "CLIENT_AES256_GCM", "encryptionKeyRef", "BLOB_TEST_KEK",
         "sensitiveFieldPolicy", "INCLUDE_ENCRYPTED_ONLY", "heavyFieldPolicy", "SEPARATE_OBJECTS"));
      BackupRunResult result = new BackupRunCoordinator().runPlan(plan, "MANUAL");
      assertThat(result.isUsable()).as(String.valueOf(result.getErrorMessage())).isTrue();

      String prefix = result.getRunPrefix() + "tables/attachment/";
      assertThat(BackupsTestUtils.BACKUPS.getBytes(prefix + "blobs/1/payload.bin")).isNull();
      byte[] object = BackupsTestUtils.BACKUPS.getBytes(prefix + "blobs/1/payload.bin.tink");
      assertThat(new String(object, 0, 4, StandardCharsets.US_ASCII)).as("the cipher header").isEqualTo("QSC1");
      assertThat(object).isNotEqualTo(big);

      List<VerificationOutcome> outcomes = new BackupVerifier().verifyThrough(result.getRunId(), BackupVerifier.TEST_RESTORE, "MANUAL", "tester");
      assertThat(outcomes).as(String.valueOf(outcomes.get(outcomes.size() - 1).messages())).extracting(VerificationOutcome::status).containsExactly("PASSED", "PASSED", "PASSED");

      DeleteInput delete = new DeleteInput("attachment");
      delete.setPrimaryKeys(List.of(1, 2, 3));
      new DeleteAction().execute(delete);
      new RestoreEngine().execute(RestoreTestSupport.request(result, RestoreRequest.MODE_UPSERT, "attachment"));
      List<QRecord> restored = new QueryAction().execute(new QueryInput("attachment").withShouldFetchHeavyFields(true)
         .withFilter(new QQueryFilter().withOrderBy(new QFilterOrderBy("id", true)))).getRecords();
      assertThat((byte[]) restored.get(0).getValue("payload")).isEqualTo(big);
      assertThat(restored.get(1).getValueString("notes")).isEqualTo("multi\nline \"quoted\" é中");
   }
}
