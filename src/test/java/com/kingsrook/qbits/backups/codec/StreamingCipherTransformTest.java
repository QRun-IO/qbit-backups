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

package com.kingsrook.qbits.backups.codec;


import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import com.kingsrook.qqq.backend.core.crypto.EnvKeyProvider;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;


/*******************************************************************************
 ** The transform that encrypts a backup's objects: what it writes can be read
 ** back with the key and with nothing else, a changed or cut-off object is
 ** refused, a rotated key still reads what its older version wrote, and what a
 ** run records about the key is not the key.
 **
 ** Every key here is random and made for the test.
 *******************************************************************************/
class StreamingCipherTransformTest
{
   private static final String KEY_REF = "BACKUPS_TEST_KEK";
   private static final byte[] PLAIN   = ("{\"id\":1,\"title\":\"a row of a backup\"}\n".repeat(4000)).getBytes(StandardCharsets.UTF_8);



   /*******************************************************************************
    ** A new random key, as the text an environment variable would hold.
    *******************************************************************************/
   private static String newKey()
   {
      byte[] key = new byte[32];
      new SecureRandom().nextBytes(key);
      return (Base64.getEncoder().encodeToString(key));
   }



   /*******************************************************************************
    **
    *******************************************************************************/
   private static byte[] encrypt(ArtifactTransform transform, byte[] plain) throws IOException
   {
      ByteArrayOutputStream stored = new ByteArrayOutputStream();
      try(OutputStream out = transform.wrap(stored))
      {
         out.write(plain);
      }
      return (stored.toByteArray());
   }



   /*******************************************************************************
    **
    *******************************************************************************/
   private static byte[] decrypt(ArtifactTransform transform, byte[] stored) throws IOException
   {
      try(InputStream in = transform.unwrap(new ByteArrayInputStream(stored)))
      {
         return (in.readAllBytes());
      }
   }



   /*******************************************************************************
    ** What is stored is not what was written, and the key reads it back exactly.
    *******************************************************************************/
   @Test
   void testWhatIsStoredIsCiphertextAndTheKeyReadsItBack() throws Exception
   {
      Map<String, String> env = new HashMap<>(Map.of(KEY_REF, newKey()));
      ArtifactTransform   transform = StreamingCipherTransform.forKey(new EnvKeyProvider(env::get), KEY_REF);

      assertThat(transform).isNotNull();
      assertThat(transform.encrypts()).isTrue();
      assertThat(transform.keySuffix()).isEqualTo(".tink");

      byte[] stored = encrypt(transform, PLAIN);
      assertThat(new String(stored, StandardCharsets.ISO_8859_1)).doesNotContain("a row of a backup");
      assertThat(stored.length).isGreaterThan(PLAIN.length);
      assertThat(decrypt(transform, stored)).isEqualTo(PLAIN);
      assertThat(encrypt(transform, PLAIN)).as("a fresh data key for every object").isNotEqualTo(stored);
   }



   /*******************************************************************************
    ** A flipped byte, and an object cut short, are refused: nothing altered is
    ** ever handed back as if it were the backup.
    *******************************************************************************/
   @Test
   void testAChangedOrCutOffObjectIsRefused() throws Exception
   {
      Map<String, String> env = new HashMap<>(Map.of(KEY_REF, newKey()));
      ArtifactTransform   transform = StreamingCipherTransform.forKey(new EnvKeyProvider(env::get), KEY_REF);
      byte[]              stored    = encrypt(transform, PLAIN);

      byte[] flipped = stored.clone();
      flipped[flipped.length / 2] ^= 0x01;
      assertThatThrownBy(() -> decrypt(transform, flipped)).isInstanceOf(IOException.class);

      byte[] cut = java.util.Arrays.copyOf(stored, stored.length - 100);
      assertThatThrownBy(() -> decrypt(transform, cut)).isInstanceOf(IOException.class);

      assertThatThrownBy(() -> decrypt(transform, PLAIN)).as("an object that was never encrypted").isInstanceOf(IOException.class);
   }



   /*******************************************************************************
    ** Another key does not read it, and its message says nothing of either key.
    *******************************************************************************/
   @Test
   void testAnotherKeyDoesNotReadIt() throws Exception
   {
      String rightKey = newKey();
      String wrongKey = newKey();
      byte[] stored   = encrypt(StreamingCipherTransform.forKey(new EnvKeyProvider(Map.of(KEY_REF, rightKey)::get), KEY_REF), PLAIN);

      ArtifactTransform wrong = StreamingCipherTransform.forKey(new EnvKeyProvider(Map.of(KEY_REF, wrongKey)::get), KEY_REF);
      assertThatThrownBy(() -> decrypt(wrong, stored)).isInstanceOf(IOException.class)
         .satisfies(e -> assertThat(String.valueOf(e.getMessage())).doesNotContain(rightKey).doesNotContain(wrongKey));
   }



   /*******************************************************************************
    ** A reference with no key, or a key that is not a key, gives no transform: the
    ** caller then refuses, and nothing is written in the clear instead.
    *******************************************************************************/
   @Test
   void testNoKeyGivesNoTransform()
   {
      assertThat(StreamingCipherTransform.forKey(new EnvKeyProvider(Map.<String, String>of()::get), KEY_REF)).isNull();
      assertThat(StreamingCipherTransform.forKey(new EnvKeyProvider(Map.of(KEY_REF, "not-a-key")::get), KEY_REF)).isNull();
      assertThat(StreamingCipherTransform.forKey(new EnvKeyProvider(Map.of(KEY_REF, newKey())::get), " ")).isNull();
      assertThat(StreamingCipherTransform.forKey(null, KEY_REF)).isNull();
   }



   /*******************************************************************************
    ** After a rotation the new version writes, and what the old version wrote is
    ** still read for as long as the provider keeps that version; without it, it is
    ** refused.
    *******************************************************************************/
   @Test
   void testARotatedKeyStillReadsWhatItsOlderVersionWrote() throws Exception
   {
      Map<String, String> env = new HashMap<>();
      String              first = newKey();
      env.put(KEY_REF, first);
      ArtifactTransform before    = StreamingCipherTransform.forKey(new EnvKeyProvider(env::get), KEY_REF);
      byte[]            oldObject = encrypt(before, PLAIN);

      env.put(KEY_REF + "_V1", first);
      env.put(KEY_REF, newKey());
      env.put(KEY_REF + "_VERSION", "2");
      ArtifactTransform after = StreamingCipherTransform.forKey(new EnvKeyProvider(env::get), KEY_REF);

      assertThat(after.keyFingerprint()).startsWith("v2:").isNotEqualTo(before.keyFingerprint());
      assertThat(decrypt(after, oldObject)).as("written under version 1, read after the rotation").isEqualTo(PLAIN);
      assertThat(decrypt(after, encrypt(after, PLAIN))).isEqualTo(PLAIN);

      env.remove(KEY_REF + "_V1");
      ArtifactTransform withoutTheOldVersion = StreamingCipherTransform.forKey(new EnvKeyProvider(env::get), KEY_REF);
      assertThatThrownBy(() -> decrypt(withoutTheOldVersion, oldObject)).isInstanceOf(IOException.class);
   }



   /*******************************************************************************
    ** The fingerprint a run records names the version, is the same every time for
    ** one key, differs between keys, and holds nothing of the key.
    *******************************************************************************/
   @Test
   void testTheFingerprintIsNotTheKey()
   {
      String keyText  = newKey();
      String one      = StreamingCipherTransform.forKey(new EnvKeyProvider(Map.of(KEY_REF, keyText)::get), KEY_REF).keyFingerprint();
      String again    = StreamingCipherTransform.forKey(new EnvKeyProvider(Map.of(KEY_REF, keyText)::get), KEY_REF).keyFingerprint();
      String another  = StreamingCipherTransform.forKey(new EnvKeyProvider(Map.of(KEY_REF, newKey())::get), KEY_REF).keyFingerprint();
      String keyAsHex = java.util.HexFormat.of().formatHex(Base64.getDecoder().decode(keyText));

      assertThat(one).matches("v1:[0-9a-f]{16}").isEqualTo(again).isNotEqualTo(another);
      assertThat(keyAsHex).doesNotContain(one.substring(3));
      assertThat(keyText).doesNotContain(one.substring(3));
   }
}
