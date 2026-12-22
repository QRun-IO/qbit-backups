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


import java.util.Map;
import org.junit.jupiter.api.Test;
import org.opentest4j.TestAbortedException;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;


/*******************************************************************************
 ** The MinIO tests skip for a developer and fail in CI: the policy, tested
 ** without Docker.
 *******************************************************************************/
class MinioRequirementTest
{
   /*******************************************************************************
    ** The default image is a pinned release tag, never latest.
    *******************************************************************************/
   @Test
   void defaultImageIsPinned()
   {
      assertThat(MinioRequirement.image(Map.<String, String>of()::get)).isEqualTo(MinioRequirement.DEFAULT_IMAGE);
      assertThat(MinioRequirement.DEFAULT_IMAGE).matches(".+:RELEASE\\.\\d{4}-\\d{2}-\\d{2}T\\d{2}-\\d{2}-\\d{2}Z").doesNotContain("latest");
      assertThat(MinioRequirement.image(Map.of(MinioRequirement.IMAGE_VARIABLE, " ")::get)).isEqualTo(MinioRequirement.DEFAULT_IMAGE);
   }



   /*******************************************************************************
    ** A mirror may be named, but only pinned.
    *******************************************************************************/
   @Test
   void overrideMustPin()
   {
      assertThat(MinioRequirement.image(Map.of(MinioRequirement.IMAGE_VARIABLE, "registry.example.com:5000/minio:RELEASE.2025-09-07T16-13-09Z")::get))
         .isEqualTo("registry.example.com:5000/minio:RELEASE.2025-09-07T16-13-09Z");
      assertThat(MinioRequirement.image(Map.of(MinioRequirement.IMAGE_VARIABLE, "mirror/minio@sha256:abc")::get)).isEqualTo("mirror/minio@sha256:abc");
      assertThatThrownBy(() -> MinioRequirement.image(Map.of(MinioRequirement.IMAGE_VARIABLE, "mirror/minio")::get)).isInstanceOf(IllegalArgumentException.class);
      assertThatThrownBy(() -> MinioRequirement.image(Map.of(MinioRequirement.IMAGE_VARIABLE, "registry.example.com:5000/minio")::get)).isInstanceOf(IllegalArgumentException.class);
      assertThatThrownBy(() -> MinioRequirement.image(Map.of(MinioRequirement.IMAGE_VARIABLE, "mirror/minio:latest")::get)).isInstanceOf(IllegalArgumentException.class);
   }



   /*******************************************************************************
    ** BACKUPS_REQUIRE_MINIO=true turns an unavailable MinIO into a failure.
    *******************************************************************************/
   @Test
   void requiredFailsInsteadOfSkipping()
   {
      assertThat(MinioRequirement.isRequired(Map.<String, String>of()::get)).isFalse();
      assertThat(MinioRequirement.isRequired(Map.of(MinioRequirement.REQUIRE_VARIABLE, "false")::get)).isFalse();
      assertThat(MinioRequirement.isRequired(Map.of(MinioRequirement.REQUIRE_VARIABLE, "TRUE")::get)).isTrue();

      assertThatThrownBy(() -> MinioRequirement.unavailable(Map.of(MinioRequirement.REQUIRE_VARIABLE, "true")::get, "Docker is not available"))
         .isInstanceOf(IllegalStateException.class).hasMessageContaining("BACKUPS_REQUIRE_MINIO=true").hasMessageContaining("Docker is not available");
      assertThatThrownBy(() -> MinioRequirement.unavailable(Map.<String, String>of()::get, "Docker is not available"))
         .isInstanceOf(TestAbortedException.class).hasMessageContaining("Docker is not available");
   }
}
