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


import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import com.kingsrook.qqq.backend.core.crypto.QKeyMaterial;
import com.kingsrook.qqq.backend.core.crypto.QKeyProviderInterface;
import com.kingsrook.qqq.backend.core.crypto.StreamingArtifactCipher;
import com.kingsrook.qqq.backend.core.exceptions.QException;


/*******************************************************************************
 ** Client-side encryption of a backup's objects (the plan's CLIENT_AES256_GCM,
 ** spec 11.2): the streaming cipher of the QQQ crypto package, keyed by a
 ** reference into a key provider.
 **
 ** Every object gets a fresh data key, wrapped by the current version of the
 ** referenced key; the object's own header names the key and the version that
 ** wrapped it, so an object written before a rotation is read with the version
 ** it was written under for as long as the provider still has it.
 **
 ** The key never leaves the provider and the cipher: it is in no table, log,
 ** manifest or message. What is recorded is the reference and a fingerprint.
 *******************************************************************************/
public final class StreamingCipherTransform implements ArtifactTransform
{
   /** The scheme a manifest records for objects this transform wrote. */
   public static final String SCHEME = "tink-streaming-aead-AES256_GCM_HKDF_1MB";

   private static final String FINGERPRINT_DOMAIN = "qbit-backups key fingerprint v1";
   private static final int    FINGERPRINT_HEX    = 16;

   private final StreamingArtifactCipher cipher;
   private final String                  keyRef;
   private final String                  fingerprint;



   /*******************************************************************************
    **
    *******************************************************************************/
   private StreamingCipherTransform(QKeyProviderInterface keyProvider, String keyRef, String fingerprint)
   {
      this.cipher = new StreamingArtifactCipher(keyProvider);
      this.keyRef = keyRef;
      this.fingerprint = fingerprint;
   }



   /*******************************************************************************
    ** The transform for a key reference, or null when the provider has no usable
    ** key of that name (so that a plan, a run, a verification and a restore each
    ** say "no key for this reference" in their own words, and nothing is written
    ** or read in the clear instead).
    *******************************************************************************/
   public static StreamingCipherTransform forKey(QKeyProviderInterface keyProvider, String keyRef)
   {
      if(keyProvider == null || keyRef == null || keyRef.isBlank())
      {
         return (null);
      }
      try
      {
         QKeyMaterial current = keyProvider.getKey(keyRef);
         return (current == null ? null : new StreamingCipherTransform(keyProvider, keyRef, fingerprint(current)));
      }
      catch(QException e)
      {
         ////////////////////////////////////////////////////////////////////////////
         // the provider's message names the setting, never the key; the callers   //
         // say which reference has no key, so nothing of it is carried further    //
         ////////////////////////////////////////////////////////////////////////////
         return (null);
      }
   }



   /*******************************************************************************
    ** What a run records to say which key (and which version of it) wrote its
    ** objects: the version, and the start of a hash over the key under a label of
    ** this qbit's own. Two keys do not share one, and the key cannot be had from it.
    *******************************************************************************/
   static String fingerprint(QKeyMaterial key)
   {
      try
      {
         MessageDigest digest = MessageDigest.getInstance("SHA-256");
         digest.update(FINGERPRINT_DOMAIN.getBytes(StandardCharsets.UTF_8));
         byte[] keyBytes = key.getKeyBytes();
         try
         {
            digest.update(keyBytes);
         }
         finally
         {
            java.util.Arrays.fill(keyBytes, (byte) 0);
         }
         return ("v" + key.getVersion() + ":" + HexFormat.of().formatHex(digest.digest()).substring(0, FINGERPRINT_HEX));
      }
      catch(NoSuchAlgorithmException e)
      {
         throw (new IllegalStateException("SHA-256 is not available", e));
      }
   }



   /*******************************************************************************
    ** {@inheritDoc}
    *******************************************************************************/
   @Override
   public OutputStream wrap(OutputStream out) throws IOException
   {
      try
      {
         return (cipher.newEncryptingStream(keyRef, out));
      }
      catch(QException e)
      {
         throw (new IOException("An object could not be encrypted with the key " + keyRef + ": the key provider did not supply it"));
      }
   }



   /*******************************************************************************
    ** {@inheritDoc}
    *******************************************************************************/
   @Override
   public InputStream unwrap(InputStream in) throws IOException
   {
      try
      {
         return (cipher.newDecryptingStream(in));
      }
      catch(QException e)
      {
         throw (new IOException("An object could not be decrypted: it is not an encrypted backup object, or the key provider has no key of the version that wrote it (key " + keyRef + ")"));
      }
   }



   /*******************************************************************************
    ** {@inheritDoc}
    *******************************************************************************/
   @Override
   public boolean encrypts()
   {
      return (true);
   }



   /*******************************************************************************
    ** {@inheritDoc}
    *******************************************************************************/
   @Override
   public String keySuffix()
   {
      return (".tink");
   }



   /*******************************************************************************
    ** {@inheritDoc}
    *******************************************************************************/
   @Override
   public String keyFingerprint()
   {
      return (fingerprint);
   }
}
