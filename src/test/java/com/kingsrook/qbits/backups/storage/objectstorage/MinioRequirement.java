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

package com.kingsrook.qbits.backups.storage.objectstorage;


import java.util.function.Function;
import org.junit.jupiter.api.Assumptions;


/*******************************************************************************
 ** Which MinIO image the adapter tests run against, and what happens when it
 ** cannot be started.
 **
 ** MinIO stopped publishing community images in 2025 (minio/minio is gone from
 ** Docker Hub), so the default is the pinned, unmodified rebuild in the org's GHCR
 ** (see cluster-gitops docs/MINIO-IMAGES.md).  A developer without the pull secret
 ** skips the MinIO tests; CI sets BACKUPS_REQUIRE_MINIO=true so that an image that
 ** cannot be pulled, or a missing Docker, fails the build instead of silently
 ** skipping the adapter contract.  BACKUPS_MINIO_IMAGE overrides the image (a
 ** mirror, for example).
 *******************************************************************************/
final class MinioRequirement
{
   /** A concrete release tag, never latest. */
   static final String DEFAULT_IMAGE = "ghcr.io/koftwentytwo/minio:RELEASE.2025-09-07T16-13-09Z";

   static final String REQUIRE_VARIABLE = "BACKUPS_REQUIRE_MINIO";
   static final String IMAGE_VARIABLE   = "BACKUPS_MINIO_IMAGE";



   /*******************************************************************************
    ** Utility class.
    *******************************************************************************/
   private MinioRequirement()
   {
   }



   /*******************************************************************************
    ** Whether the environment demands MinIO (BACKUPS_REQUIRE_MINIO=true).
    *******************************************************************************/
   static boolean isRequired(Function<String, String> environment)
   {
      return ("true".equalsIgnoreCase(environment.apply(REQUIRE_VARIABLE)));
   }



   /*******************************************************************************
    ** The image to run: BACKUPS_MINIO_IMAGE when set, else the pinned default.  An
    ** override must name a tag or digest: an untagged name would mean latest.
    *******************************************************************************/
   static String image(Function<String, String> environment)
   {
      String override = environment.apply(IMAGE_VARIABLE);
      if(override == null || override.isBlank())
      {
         return (DEFAULT_IMAGE);
      }
      String name = override.trim();
      String last = name.substring(name.lastIndexOf('/') + 1);
      if((!last.contains(":") && !name.contains("@")) || name.endsWith(":latest"))
      {
         throw (new IllegalArgumentException(IMAGE_VARIABLE + " must pin a tag or digest, not latest: " + name));
      }
      return (name);
   }



   /*******************************************************************************
    ** Not possible to run MinIO: fail when it is required, else skip the test.
    *******************************************************************************/
   static void unavailable(Function<String, String> environment, String reason)
   {
      if(isRequired(environment))
      {
         throw (new IllegalStateException(REQUIRE_VARIABLE + "=true but the MinIO tests cannot run: " + reason));
      }
      Assumptions.assumeTrue(false, reason + " (skipping the MinIO tests; set " + REQUIRE_VARIABLE + "=true to fail instead)");
   }
}
