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

package com.kingsrook.qbits.backups.codec;


import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import com.kingsrook.qqq.backend.core.exceptions.QException;
import com.kingsrook.qqq.backend.core.model.data.QRecord;
import com.kingsrook.qqq.backend.core.model.metadata.fields.QFieldMetaData;
import com.kingsrook.qqq.backend.core.model.metadata.fields.QFieldType;
import com.kingsrook.qqq.backend.core.model.metadata.tables.QTableMetaData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;


/*******************************************************************************
 ** BLOB and heavy field handling of the CSV and JSONL codecs (spec 8.3): CSV never
 ** writes a BLOB inline; SEPARATE_OBJECTS writes heavy fields as objects in both
 ** formats; either form is read back, and a damaged object is refused.
 *******************************************************************************/
class RowCodecBlobTest
{
   private static final byte[] PAYLOAD = { 0, 1, 2, 3, (byte) 250, (byte) 251, 10, 13, 44, 34 };

   private QTableMetaData table;
   private MapBlobStore   store;



   /*******************************************************************************
    ** A table with a BLOB, a heavy text and an ordinary text.
    *******************************************************************************/
   @BeforeEach
   void setUp()
   {
      table = new QTableMetaData().withName("attachment").withPrimaryKeyField("id")
         .withField(new QFieldMetaData("id", QFieldType.INTEGER))
         .withField(new QFieldMetaData("name", QFieldType.STRING))
         .withField(new QFieldMetaData("payload", QFieldType.BLOB))
         .withField(new QFieldMetaData("notes", QFieldType.TEXT).withIsHeavy(true));
      store = new MapBlobStore();
   }



   /*******************************************************************************
    ** The record the tests encode.
    *******************************************************************************/
   private QRecord record(Integer id, byte[] payload, String notes)
   {
      QRecord record = new QRecord().withTableName("attachment");
      record.setValue("id", id);
      record.setValue("name", "a, \"quoted\" name");
      record.setValue("payload", payload);
      record.setValue("notes", notes);
      return (record);
   }



   /*******************************************************************************
    ** In CSV a BLOB is a reference, under every policy: its bytes are an object, not
    ** base64 in the row.
    *******************************************************************************/
   @Test
   void csvWritesBlobsAsReferences() throws Exception
   {
      CsvRowCodec codec = new CsvRowCodec(table, null).withBlobs(store, null);
      String      line  = codec.encode(record(12, PAYLOAD, "some notes"));

      BlobReference expected = BlobReference.of("blobs/12/payload.bin", PAYLOAD);
      assertThat(store.objects).containsOnlyKeys("blobs/12/payload.bin");
      assertThat(store.objects.get("blobs/12/payload.bin")).isEqualTo(PAYLOAD);
      assertThat(line).doesNotContain(java.util.Base64.getEncoder().encodeToString(PAYLOAD));
      List<String> cells = CsvRowCodec.splitCells(line);
      assertThat(cells).hasSize(4);
      assertThat(cells.get(codec.getFieldNames().indexOf("payload"))).isEqualTo(expected.toJson());
      assertThat(cells.get(codec.getFieldNames().indexOf("notes"))).as("an ordinary heavy field stays inline without SEPARATE_OBJECTS").isEqualTo("some notes");
      assertThat(expected.sha256()).hasSize(64);
      assertThat(expected.size()).isEqualTo(PAYLOAD.length);

      QRecord back = new CsvRowCodec(table, null).withBlobs(store, null).decode(line);
      assertThat((byte[]) back.getValue("payload")).isEqualTo(PAYLOAD);
      assertThat(back.getValueString("name")).isEqualTo("a, \"quoted\" name");
      assertThat(back.getValueString("notes")).isEqualTo("some notes");
   }



   /*******************************************************************************
    ** Null stays null (and writes nothing); an empty BLOB is an empty object.
    *******************************************************************************/
   @Test
   void nullAndEmptyBlobs() throws Exception
   {
      CsvRowCodec codec = new CsvRowCodec(table, null).withBlobs(store, null);
      String      line  = codec.encode(record(1, null, null));
      assertThat(store.objects).isEmpty();
      assertThat(codec.decode(line).getValue("payload")).isNull();

      line = codec.encode(record(2, new byte[0], "x"));
      assertThat(store.objects.get("blobs/2/payload.bin")).isEmpty();
      assertThat((byte[]) codec.decode(line).getValue("payload")).isEmpty();
   }



   /*******************************************************************************
    ** Under SEPARATE_OBJECTS heavy fields (and BLOBs) are objects in CSV too, and in
    ** JSONL; the text goes back through its type.
    *******************************************************************************/
   @Test
   void separateObjectsInBothFormats() throws Exception
   {
      List<String> separate = List.of("payload", "notes");
      String       notes    = "heavy, multi\nline text with \"quotes\" and é中";
      QRecord      record   = record(7, PAYLOAD, notes);

      String csv = new CsvRowCodec(table, null).withBlobs(store, separate).encode(record);
      assertThat(store.objects).containsOnlyKeys("blobs/7/payload.bin", "blobs/7/notes.bin");
      assertThat(store.objects.get("blobs/7/notes.bin")).isEqualTo(notes.getBytes(StandardCharsets.UTF_8));
      assertThat(csv).doesNotContain("heavy, multi");
      QRecord fromCsv = new CsvRowCodec(table, null).withBlobs(store, null).decode(csv);
      assertThat(fromCsv.getValueString("notes")).isEqualTo(notes);
      assertThat((byte[]) fromCsv.getValue("payload")).isEqualTo(PAYLOAD);

      store.objects.clear();
      String jsonl = new JsonlRowCodec(table, null).withBlobs(store, separate).encode(record);
      assertThat(store.objects).containsOnlyKeys("blobs/7/payload.bin", "blobs/7/notes.bin");
      assertThat(jsonl).contains("\"notes\":{\"blob\":\"blobs/7/notes.bin\",\"sha256\":\"" + BlobReference.of("blobs/7/notes.bin", notes.getBytes(StandardCharsets.UTF_8)).sha256() + "\",\"size\":")
         .contains("\"payload\":{\"blob\":\"blobs/7/payload.bin\"").doesNotContain("heavy, multi");
      QRecord fromJsonl = new JsonlRowCodec(table, null).withBlobs(store, null).decode(jsonl);
      assertThat(fromJsonl.getValueString("notes")).isEqualTo(notes);
      assertThat((byte[]) fromJsonl.getValue("payload")).isEqualTo(PAYLOAD);
   }



   /*******************************************************************************
    ** Without SEPARATE_OBJECTS the JSONL row is what it always was (inline base64), so
    ** existing backups and their rows hash do not change.
    *******************************************************************************/
   @Test
   void jsonlStaysInlineByDefault() throws Exception
   {
      String line = new JsonlRowCodec(table, null).withBlobs(store, null).encode(record(3, PAYLOAD, "n"));
      assertThat(store.objects).isEmpty();
      assertThat(line).contains("\"payload\":\"" + java.util.Base64.getEncoder().encodeToString(PAYLOAD) + "\"").contains("\"notes\":\"n\"");
      assertThat((byte[]) new JsonlRowCodec(table, null).decode(line).getValue("payload")).isEqualTo(PAYLOAD);
   }



   /*******************************************************************************
    ** A backup written before references: base64 BLOB cells in CSV still restore.
    *******************************************************************************/
   @Test
   void legacyBase64CsvCellStillReads() throws Exception
   {
      CsvRowCodec codec = new CsvRowCodec(table, null);
      List<String> header = List.of("id", "name", "notes", "payload");
      QRecord record = codec.toRecord(CsvRowCodec.splitCells("5,a name,n," + java.util.Base64.getEncoder().encodeToString(PAYLOAD)), header);
      assertThat((byte[]) record.getValue("payload")).isEqualTo(PAYLOAD);
   }



   /*******************************************************************************
    ** A reader with no store (a verifier) keeps the reference and re-encodes the exact
    ** same text, in either format, without reading or writing an object.
    *******************************************************************************/
   @Test
   void referencesRoundTripWithoutAStore() throws Exception
   {
      QRecord record = record(9, PAYLOAD, "n");
      String  jsonl  = new JsonlRowCodec(table, null).withBlobs(store, List.of("payload")).encode(record);
      String  csv    = new CsvRowCodec(table, null).withBlobs(store, null).encode(record);
      store.objects.clear();

      JsonlRowCodec jsonlReader = new JsonlRowCodec(table, null);
      QRecord       fromJsonl   = jsonlReader.decode(jsonl);
      assertThat(fromJsonl.getValue("payload")).isInstanceOf(BlobReference.class);
      assertThat(jsonlReader.encode(fromJsonl)).isEqualTo(jsonl);

      CsvRowCodec csvReader = new CsvRowCodec(table, null);
      QRecord     fromCsv   = csvReader.decode(csv);
      assertThat(fromCsv.getValue("payload")).isInstanceOf(BlobReference.class);
      assertThat(csvReader.encode(fromCsv)).isEqualTo(csv);
      assertThat(store.objects).isEmpty();
   }



   /*******************************************************************************
    ** A codec that read a backup written with SEPARATE_OBJECTS also writes the rows of
    ** the restored table that way, computing the same references (a test restore
    ** hashes the restored rows against the backup's rows hash).
    *******************************************************************************/
   @Test
   void aReadingCodecWritesWhatItRead() throws Exception
   {
      QRecord original = record(4, PAYLOAD, "heavy notes");
      String  line     = new JsonlRowCodec(table, null).withBlobs(store, List.of("payload", "notes")).encode(original);

      JsonlRowCodec codec    = new JsonlRowCodec(table, null).withBlobs(MapBlobStore.readOnly(store), null);
      QRecord       restored = codec.decode(line);
      assertThat((byte[]) restored.getValue("payload")).isEqualTo(PAYLOAD);
      assertThat(restored.getValueString("notes")).isEqualTo("heavy notes");
      assertThat(codec.encode(restored)).isEqualTo(line);
   }



   /*******************************************************************************
    ** A missing or altered object is refused, not restored as wrong data.
    *******************************************************************************/
   @Test
   void damagedObjectsAreRefused() throws Exception
   {
      String line = new JsonlRowCodec(table, null).withBlobs(store, List.of("payload")).encode(record(6, PAYLOAD, "n"));

      byte[] altered = PAYLOAD.clone();
      altered[0] ^= 1;
      store.objects.put("blobs/6/payload.bin", altered);
      assertThatThrownBy(() -> new JsonlRowCodec(table, null).withBlobs(store, null).decode(line)).isInstanceOf(QException.class).hasMessageContaining("blobs/6/payload.bin");

      store.objects.remove("blobs/6/payload.bin");
      assertThatThrownBy(() -> new JsonlRowCodec(table, null).withBlobs(store, null).decode(line)).isInstanceOf(QException.class).hasMessageContaining("blobs/6/payload.bin");
   }



   /*******************************************************************************
    ** An in-memory blob store.
    *******************************************************************************/
   static class MapBlobStore implements BlobStore
   {
      final Map<String, byte[]> objects = new HashMap<>();
      private final boolean     writable;



      /*******************************************************************************
       ** A store that reads and writes.
       *******************************************************************************/
      MapBlobStore()
      {
         this.writable = true;
      }



      /*******************************************************************************
       ** A store that shares the objects of another but computes references only.
       *******************************************************************************/
      private MapBlobStore(MapBlobStore other)
      {
         this.writable = false;
         this.objects.putAll(other.objects);
      }



      /*******************************************************************************
       ** A view that never writes.
       *******************************************************************************/
      static MapBlobStore readOnly(MapBlobStore other)
      {
         return (new MapBlobStore(other));
      }



      /*******************************************************************************
       ** {@inheritDoc}
       *******************************************************************************/
      @Override
      public BlobReference put(String key, byte[] content)
      {
         if(writable)
         {
            objects.put(key, content);
         }
         return (BlobReference.of(key, content));
      }



      /*******************************************************************************
       ** {@inheritDoc}
       *******************************************************************************/
      @Override
      public byte[] get(BlobReference reference) throws IOException
      {
         byte[] content = objects.get(reference.key());
         if(content == null)
         {
            throw (new IOException("missing " + reference.key()));
         }
         BlobReference actual = BlobReference.of(reference.key(), content);
         if(!actual.equals(reference))
         {
            throw (new IOException(reference.key() + " does not match its reference"));
         }
         return (content);
      }
   }
}
