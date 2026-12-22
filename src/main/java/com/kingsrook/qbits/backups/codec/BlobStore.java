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


/*******************************************************************************
 ** Where the objects behind {@link BlobReference}s live: written as rows are
 ** encoded, read back (and checked) as rows are decoded.
 *******************************************************************************/
public interface BlobStore
{

   /***************************************************************************
    ** Store the content under a key relative to the table directory, and return
    ** its reference (key, SHA-256, size).  Idempotent for the same key and bytes.
    ***************************************************************************/
   BlobReference put(String key, byte[] content) throws IOException;


   /***************************************************************************
    ** Read the content a reference points to.  Throws IOException when the object
    ** is missing, or its size or SHA-256 differ from the reference.
    ***************************************************************************/
   byte[] get(BlobReference reference) throws IOException;
}
