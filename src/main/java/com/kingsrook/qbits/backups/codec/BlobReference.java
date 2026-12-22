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


import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.regex.Pattern;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kingsrook.qqq.backend.core.model.metadata.fields.QFieldType;


/*******************************************************************************
 ** A field value stored as its own object instead of inline in a row part
 ** (spec 8.3): BLOBs in CSV are always references, and under the SEPARATE_OBJECTS
 ** heavy field policy so are heavy fields in both formats.
 **
 ** The object is written next to the table's parts as blobs/&lt;pk&gt;/&lt;field&gt;.bin;
 ** the reference carries that key (relative to the table directory), the SHA-256
 ** of the raw content and its size in bytes.  In a row it is written as the JSON
 ** object {"blob":"blobs/12/body.bin","sha256":"...","size":1234}, as the value in
 ** JSONL and as the (quoted) cell text in CSV.
 **
 ** @param key the object key relative to the table directory
 ** @param sha256 lower-case hex SHA-256 of the raw (untransformed) content
 ** @param size the content size in bytes
 *******************************************************************************/
public record BlobReference(String key, String sha256, long size) implements Serializable
{
   private static final ObjectMapper MAPPER = new ObjectMapper();

   /** Exactly the shape a writer produces; anything else is ordinary text. */
   private static final Pattern KEY_SHAPE = Pattern.compile("blobs/[A-Za-z0-9._%~-]+/[A-Za-z0-9._%~-]+\\.bin");
   private static final Pattern HEX_SHAPE = Pattern.compile("[0-9a-f]{64}");



   /*******************************************************************************
    ** The object key for a record's field: blobs/&lt;pk&gt;/&lt;field&gt;.bin, with any
    ** character outside letters, digits and . _ ~ - percent-encoded.
    *******************************************************************************/
   public static String keyFor(String primaryKey, String field)
   {
      return ("blobs/" + encodeSegment(primaryKey) + "/" + encodeSegment(field) + ".bin");
   }



   /*******************************************************************************
    ** The reference for content stored under a key.
    *******************************************************************************/
   public static BlobReference of(String key, byte[] content)
   {
      MessageDigest digest = HashingOutputStream.newSha256();
      digest.update(content);
      return (new BlobReference(key, HashingOutputStream.hex(digest.digest()), content.length));
   }



   /*******************************************************************************
    ** The raw bytes of a non-null value of a field type that is written as an object:
    ** BLOB bytes as they are, anything else as the UTF-8 of its canonical text.
    *******************************************************************************/
   public static byte[] bytesOf(QFieldType type, Serializable value)
   {
      if(type == QFieldType.BLOB)
      {
         return (value instanceof byte[] bytes ? bytes : String.valueOf(value).getBytes(StandardCharsets.UTF_8));
      }
      return (FieldValueCodec.toCanonicalText(type, value).getBytes(StandardCharsets.UTF_8));
   }



   /*******************************************************************************
    ** The value of a field of the given type from the raw bytes of its object.
    *******************************************************************************/
   public static Serializable valueOf(QFieldType type, byte[] content)
   {
      if(type == QFieldType.BLOB)
      {
         return (content);
      }
      return (FieldValueCodec.fromCanonicalText(type, new String(content, StandardCharsets.UTF_8)));
   }



   /*******************************************************************************
    ** The JSON object text of this reference (canonical: fixed key order, no spaces).
    *******************************************************************************/
   public String toJson()
   {
      StringBuilder sb = new StringBuilder("{\"blob\":");
      JsonlRowCodec.appendString(sb, key);
      sb.append(",\"sha256\":\"").append(sha256).append("\",\"size\":").append(size).append('}');
      return (sb.toString());
   }



   /*******************************************************************************
    ** The reference a JSON node denotes, or null when it is not a reference (a JSON
    ** object of exactly blob, sha256 and size, of the shape a writer produces).
    *******************************************************************************/
   public static BlobReference fromNode(JsonNode node)
   {
      if(node == null || !node.isObject() || node.size() != 3 || !node.path("blob").isTextual() || !node.path("sha256").isTextual() || !node.path("size").isIntegralNumber())
      {
         return (null);
      }
      String key    = node.get("blob").textValue();
      String sha256 = node.get("sha256").textValue();
      long   size   = node.get("size").asLong();
      if(!KEY_SHAPE.matcher(key).matches() || !HEX_SHAPE.matcher(sha256).matches() || size < 0)
      {
         return (null);
      }
      return (new BlobReference(key, sha256, size));
   }



   /*******************************************************************************
    ** The reference a cell of text denotes, or null when it is ordinary text.
    *******************************************************************************/
   public static BlobReference fromText(String text)
   {
      if(text == null || !text.startsWith("{\"blob\""))
      {
         return (null);
      }
      try
      {
         return (fromNode(MAPPER.readTree(text)));
      }
      catch(Exception e)
      {
         return (null);
      }
   }



   /*******************************************************************************
    ** Percent-encode a path segment so that it is safe in an object key and in a
    ** single path component.
    *******************************************************************************/
   private static String encodeSegment(String value)
   {
      StringBuilder sb = new StringBuilder();
      for(byte b : String.valueOf(value).getBytes(StandardCharsets.UTF_8))
      {
         char c = (char) (b & 0xff);
         if((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '.' || c == '_' || c == '~' || c == '-')
         {
            sb.append(c);
         }
         else
         {
            sb.append('%').append(String.format("%02X", b & 0xff));
         }
      }
      return (sb.length() == 0 ? "%00" : sb.toString());
   }
}
