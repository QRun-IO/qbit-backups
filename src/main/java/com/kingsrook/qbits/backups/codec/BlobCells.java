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
import java.io.Serializable;
import java.io.UncheckedIOException;
import com.kingsrook.qqq.backend.core.exceptions.QException;
import com.kingsrook.qqq.backend.core.model.data.QRecord;
import com.kingsrook.qqq.backend.core.model.metadata.fields.QFieldType;
import com.kingsrook.qqq.backend.core.model.metadata.tables.QTableMetaData;


/*******************************************************************************
 ** What the row codecs share about values written as objects (spec 8.3): turning
 ** a value into a {@link BlobReference} (storing its bytes when there is a store)
 ** and turning a reference back into the value (when there is a store to read it).
 *******************************************************************************/
final class BlobCells
{

   /*******************************************************************************
    ** Utility class.
    *******************************************************************************/
   private BlobCells()
   {
   }



   /*******************************************************************************
    ** The reference of a record's field value, storing its bytes in the store.  With
    ** no store the reference is only computed (nothing is written).
    *******************************************************************************/
   static BlobReference externalize(BlobStore store, QTableMetaData table, QRecord record, String field, Serializable value)
   {
      QFieldType type  = table.getField(field).getType();
      String     key   = BlobReference.keyFor(String.valueOf(record.getValue(table.getPrimaryKeyField())), field);
      byte[]     bytes = BlobReference.bytesOf(type, value);
      try
      {
         return (store == null ? BlobReference.of(key, bytes) : store.put(key, bytes));
      }
      catch(IOException e)
      {
         throw (new UncheckedIOException("Could not store " + key + " of table " + table.getName() + ": " + e.getMessage(), e));
      }
   }



   /*******************************************************************************
    ** The value a reference stands for, read from the store and checked against the
    ** reference.  With no store the reference itself is returned (a verifier can
    ** re-encode it exactly without reading the object).
    *******************************************************************************/
   static Serializable resolve(BlobStore store, QFieldType type, BlobReference reference) throws QException
   {
      if(store == null)
      {
         return (reference);
      }
      try
      {
         return (BlobReference.valueOf(type, store.get(reference)));
      }
      catch(IOException e)
      {
         throw (new QException("Could not read the object of a backed up value: " + e.getMessage(), e));
      }
   }
}
