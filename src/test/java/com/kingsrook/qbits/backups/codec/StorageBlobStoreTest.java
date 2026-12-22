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
import java.util.Arrays;
import com.kingsrook.qbits.backups.VerifyTestSupport;
import com.kingsrook.qbits.backups.storage.InMemoryBackupStorage;
import com.kingsrook.qbits.backups.storage.WriteOptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;


/*******************************************************************************
 ** The objects behind blob references, in real (in-memory) backup storage: written
 ** under the table directory through the artifact transform, read back and checked.
 *******************************************************************************/
class StorageBlobStoreTest
{
   private static final String PREFIX = "run-1/tables/attachment/";

   private final InMemoryBackupStorage storage = new InMemoryBackupStorage();



   /*******************************************************************************
    ** An empty bucket.
    *******************************************************************************/
   @BeforeEach
   void setUp()
   {
      storage.clear();
   }



   /*******************************************************************************
    ** A write lands under the table directory; the reference reads it back.
    *******************************************************************************/
   @Test
   void writesUnderTheTableDirectoryAndReadsBack() throws Exception
   {
      StorageBlobStore store   = new StorageBlobStore(storage, PREFIX, null, WriteOptions::create);
      byte[]           content = { 5, 4, 3, 2, 1 };

      BlobReference reference = store.put("blobs/9/payload.bin", content);
      assertThat(storage.getBytes(PREFIX + "blobs/9/payload.bin")).isEqualTo(content);
      assertThat(reference).isEqualTo(BlobReference.of("blobs/9/payload.bin", content));
      assertThat(store.get(reference)).isEqualTo(content);
   }



   /*******************************************************************************
    ** Through a transform (encryption) the stored bytes are not the content, and the
    ** reference still describes the plain content.
    *******************************************************************************/
   @Test
   void transformedObjectsAreNotPlain() throws Exception
   {
      ArtifactTransform transform = new VerifyTestSupport.XorTransform(0x5a);
      StorageBlobStore  store     = new StorageBlobStore(storage, PREFIX, transform, WriteOptions::create);
      byte[]            content   = "secret attachment bytes".getBytes();

      BlobReference reference = store.put("blobs/1/payload.bin", content);
      assertThat(storage.getBytes(PREFIX + "blobs/1/payload.bin" + transform.keySuffix())).isNotEqualTo(content).hasSize(content.length);
      assertThat(reference).isEqualTo(BlobReference.of("blobs/1/payload.bin", content));
      assertThat(store.get(reference)).isEqualTo(content);
      assertThatThrownBy(() -> new StorageBlobStore(storage, PREFIX, new VerifyTestSupport.XorTransform(0x11), WriteOptions::create).get(reference)).isInstanceOf(IOException.class);
   }



   /*******************************************************************************
    ** The same object, encoded for another format or for the rows hash, is written once.
    *******************************************************************************/
   @Test
   void repeatedWriteOfTheSameObjectIsSkipped() throws Exception
   {
      int[]            writes = { 0 };
      StorageBlobStore store  = new StorageBlobStore(storage, PREFIX, null, () ->
      {
         writes[0]++;
         return (WriteOptions.create());
      });
      byte[] content = { 1, 2, 3 };
      store.put("blobs/1/p.bin", content);
      store.put("blobs/1/p.bin", content);
      store.put("blobs/1/p.bin", content.clone());
      assertThat(writes[0]).isEqualTo(1);

      store.put("blobs/1/p.bin", new byte[] { 9 });
      assertThat(writes[0]).as("other content under the same key is written").isEqualTo(2);
      assertThat(storage.getBytes(PREFIX + "blobs/1/p.bin")).isEqualTo(new byte[] { 9 });
   }



   /*******************************************************************************
    ** A read-only store computes the reference and writes nothing.
    *******************************************************************************/
   @Test
   void readOnlyNeverWrites() throws Exception
   {
      StorageBlobStore store = StorageBlobStore.readOnly(storage, PREFIX, null);
      assertThat(store.put("blobs/1/p.bin", new byte[] { 1 })).isEqualTo(BlobReference.of("blobs/1/p.bin", new byte[] { 1 }));
      assertThat(storage.list("")).isEmpty();
   }



   /*******************************************************************************
    ** A missing object, a different size and different content are all refused.
    *******************************************************************************/
   @Test
   void damageIsRefused() throws Exception
   {
      StorageBlobStore store   = new StorageBlobStore(storage, PREFIX, null, WriteOptions::create);
      byte[]           content = { 1, 2, 3, 4 };
      BlobReference    ref     = store.put("blobs/1/p.bin", content);

      storage.corrupt(PREFIX + "blobs/1/p.bin", new byte[] { 1, 2, 3, 5 });
      assertThatThrownBy(() -> store.get(ref)).isInstanceOf(IOException.class).hasMessageContaining("blobs/1/p.bin").hasMessageContaining("different checksum");

      storage.corrupt(PREFIX + "blobs/1/p.bin", Arrays.copyOf(content, 3));
      assertThatThrownBy(() -> store.get(ref)).isInstanceOf(IOException.class).hasMessageContaining("3 bytes (expected 4)");

      assertThatThrownBy(() -> store.get(BlobReference.of("blobs/2/p.bin", content))).isInstanceOf(IOException.class).hasMessageContaining("blobs/2/p.bin");
   }
}
