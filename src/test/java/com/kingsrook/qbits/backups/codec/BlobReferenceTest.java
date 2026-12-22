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


import java.nio.charset.StandardCharsets;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kingsrook.qqq.backend.core.model.metadata.fields.QFieldType;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;


/*******************************************************************************
 ** The reference to a value stored as its own object (spec 8.3): key, hash, size,
 ** and its JSON text.
 *******************************************************************************/
class BlobReferenceTest
{
   private static final String SHA_OF_ABC = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";



   /*******************************************************************************
    ** The key is blobs/pk/field.bin, with anything unsafe percent-encoded.
    *******************************************************************************/
   @Test
   void keys()
   {
      assertThat(BlobReference.keyFor("12", "body")).isEqualTo("blobs/12/body.bin");
      assertThat(BlobReference.keyFor("a/b c", "f.1")).isEqualTo("blobs/a%2Fb%20c/f.1.bin");
      assertThat(BlobReference.keyFor("../x", "y")).isEqualTo("blobs/..%2Fx/y.bin").doesNotContain("../");
      assertThat(BlobReference.keyFor("é", "y")).isEqualTo("blobs/%C3%A9/y.bin");
      assertThat(BlobReference.keyFor("", "y")).isEqualTo("blobs/%00/y.bin");
   }



   /*******************************************************************************
    ** A reference carries the SHA-256 and size of the raw bytes.
    *******************************************************************************/
   @Test
   void referenceOfContent()
   {
      BlobReference reference = BlobReference.of("blobs/1/payload.bin", "abc".getBytes(StandardCharsets.UTF_8));
      assertThat(reference.key()).isEqualTo("blobs/1/payload.bin");
      assertThat(reference.sha256()).isEqualTo(SHA_OF_ABC);
      assertThat(reference.size()).isEqualTo(3);
      assertThat(reference.toJson()).isEqualTo("{\"blob\":\"blobs/1/payload.bin\",\"sha256\":\"" + SHA_OF_ABC + "\",\"size\":3}");
      assertThat(BlobReference.of("blobs/1/e.bin", new byte[0]).size()).isZero();
   }



   /*******************************************************************************
    ** The JSON text parses back to the same reference.
    *******************************************************************************/
   @Test
   void roundTrip() throws Exception
   {
      BlobReference reference = BlobReference.of(BlobReference.keyFor("a/b", "payload"), new byte[] { 1, 2, 3, (byte) 255 });
      assertThat(BlobReference.fromText(reference.toJson())).isEqualTo(reference);
      assertThat(BlobReference.fromNode(new ObjectMapper().readTree(reference.toJson()))).isEqualTo(reference);
   }



   /*******************************************************************************
    ** Only exactly the shape a writer produces is a reference; ordinary text that
    ** happens to look a little like one is not.
    *******************************************************************************/
   @Test
   void onlyTheExactShapeIsAReference()
   {
      assertThat(BlobReference.fromText(null)).isNull();
      assertThat(BlobReference.fromText("")).isNull();
      assertThat(BlobReference.fromText("aGVsbG8=")).as("base64").isNull();
      assertThat(BlobReference.fromText("{\"blob\":\"blobs/1/p.bin\"}")).isNull();
      assertThat(BlobReference.fromText("{\"blob\":\"blobs/1/p.bin\",\"sha256\":\"" + SHA_OF_ABC + "\",\"size\":3,\"x\":1}")).isNull();
      assertThat(BlobReference.fromText("{\"blob\":\"elsewhere/p.bin\",\"sha256\":\"" + SHA_OF_ABC + "\",\"size\":3}")).isNull();
      assertThat(BlobReference.fromText("{\"blob\":\"blobs/../../p.bin\",\"sha256\":\"" + SHA_OF_ABC + "\",\"size\":3}")).isNull();
      assertThat(BlobReference.fromText("{\"blob\":\"blobs/1/p.bin\",\"sha256\":\"ABC\",\"size\":3}")).isNull();
      assertThat(BlobReference.fromText("{\"blob\":\"blobs/1/p.bin\",\"sha256\":\"" + SHA_OF_ABC + "\",\"size\":-1}")).isNull();
      assertThat(BlobReference.fromText("{\"blob\":\"blobs/1/p.bin\",\"sha256\":\"" + SHA_OF_ABC + "\",\"size\":\"3\"}")).isNull();
      assertThat(BlobReference.fromText("{\"blob\": broken")).isNull();
   }



   /*******************************************************************************
    ** BLOBs are their bytes; other types are the UTF-8 of their canonical text.
    *******************************************************************************/
   @Test
   void bytesAndValues()
   {
      byte[] bytes = { 0, 1, 2, (byte) 200 };
      assertThat(BlobReference.bytesOf(QFieldType.BLOB, bytes)).isEqualTo(bytes);
      assertThat(BlobReference.valueOf(QFieldType.BLOB, bytes)).isEqualTo(bytes);
      assertThat(BlobReference.bytesOf(QFieldType.TEXT, "héllo, wörld")).isEqualTo("héllo, wörld".getBytes(StandardCharsets.UTF_8));
      assertThat(BlobReference.valueOf(QFieldType.TEXT, "héllo, wörld".getBytes(StandardCharsets.UTF_8))).isEqualTo("héllo, wörld");
      assertThat(BlobReference.valueOf(QFieldType.INTEGER, "42".getBytes(StandardCharsets.UTF_8))).isEqualTo(42);
   }
}
