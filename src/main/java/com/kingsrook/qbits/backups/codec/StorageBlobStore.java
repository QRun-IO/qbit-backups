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
import java.io.InputStream;
import java.io.OutputStream;
import java.util.function.Supplier;
import com.kingsrook.qbits.backups.storage.BackupStorage;
import com.kingsrook.qbits.backups.storage.WriteOptions;


/*******************************************************************************
 ** A {@link BlobStore} over {@link BackupStorage}: the objects of one table live
 ** under its directory (the key prefix, ending in a slash), written through the
 ** same artifact transform as the table's parts, so an encrypted backup never has
 ** a plaintext blob.  Blobs are not compressed (they are usually compressed
 ** already).  A read-only store computes references without writing anything,
 ** which is what verification needs to re-encode rows.
 *******************************************************************************/
public class StorageBlobStore implements BlobStore
{
   private final BackupStorage          storage;
   private final String                 tablePrefix;
   private final ArtifactTransform      transform;
   private final Supplier<WriteOptions> options;

   private String lastKey;
   private String lastSha256;



   /*******************************************************************************
    ** A store that reads and writes.
    **
    ** @param tablePrefix the key prefix of the table directory, ending in a slash
    ** @param options creates the write options (content type, lock, metadata) of each object
    *******************************************************************************/
   public StorageBlobStore(BackupStorage storage, String tablePrefix, ArtifactTransform transform, Supplier<WriteOptions> options)
   {
      this.storage = storage;
      this.tablePrefix = tablePrefix;
      this.transform = transform == null ? ArtifactTransform.IDENTITY : transform;
      this.options = options;
   }



   /*******************************************************************************
    ** A store that only reads: put returns the reference without writing.
    *******************************************************************************/
   public static StorageBlobStore readOnly(BackupStorage storage, String tablePrefix, ArtifactTransform transform)
   {
      return (new StorageBlobStore(storage, tablePrefix, transform, null));
   }



   /*******************************************************************************
    ** {@inheritDoc}
    *******************************************************************************/
   @Override
   public synchronized BlobReference put(String key, byte[] content) throws IOException
   {
      BlobReference reference = BlobReference.of(key, content);
      if(options == null)
      {
         return (reference);
      }

      /////////////////////////////////////////////////////////////////////////////
      // the same row is encoded for each format and for the rows hash; write the //
      // same object once                                                         //
      /////////////////////////////////////////////////////////////////////////////
      if(key.equals(lastKey) && reference.sha256().equals(lastSha256))
      {
         return (reference);
      }
      try(OutputStream out = transform.wrap(storage.openWrite(tablePrefix + key + transform.keySuffix(), options.get())))
      {
         out.write(content);
      }
      lastKey = key;
      lastSha256 = reference.sha256();
      return (reference);
   }



   /*******************************************************************************
    ** {@inheritDoc}
    *******************************************************************************/
   @Override
   public byte[] get(BlobReference reference) throws IOException
   {
      byte[] content;
      try(InputStream in = transform.unwrap(storage.openRead(tablePrefix + reference.key() + transform.keySuffix())))
      {
         content = in.readAllBytes();
      }
      catch(RuntimeException e)
      {
         throw (new IOException("Cannot read " + reference.key() + ": " + e.getMessage(), e));
      }
      BlobReference actual = BlobReference.of(reference.key(), content);
      if(actual.size() != reference.size() || !actual.sha256().equals(reference.sha256()))
      {
         throw (new IOException(reference.key() + " does not match its reference: it holds " + actual.size() + " bytes (expected " + reference.size() + ") and "
            + (actual.sha256().equals(reference.sha256()) ? "the expected" : "a different") + " checksum"));
      }
      return (content);
   }
}
