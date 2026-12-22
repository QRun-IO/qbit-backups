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

package com.kingsrook.qbits.backups;


import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;


/*******************************************************************************
 ** A synthetic clock for tests: it stands still until it is advanced, so SLA
 ** windows can be crossed without waiting.
 *******************************************************************************/
public class MutableClock extends Clock
{
   private Instant now;



   /*******************************************************************************
    ** Constructor.
    *******************************************************************************/
   public MutableClock(Instant start)
   {
      this.now = start;
   }



   /*******************************************************************************
    ** Move the clock forward.
    *******************************************************************************/
   public synchronized MutableClock advance(Duration duration)
   {
      now = now.plus(duration);
      return (this);
   }



   /*******************************************************************************
    ** {@inheritDoc}
    *******************************************************************************/
   @Override
   public ZoneId getZone()
   {
      return (ZoneOffset.UTC);
   }



   /*******************************************************************************
    ** {@inheritDoc}
    *******************************************************************************/
   @Override
   public Clock withZone(ZoneId zone)
   {
      return (this);
   }



   /*******************************************************************************
    ** {@inheritDoc}
    *******************************************************************************/
   @Override
   public synchronized Instant instant()
   {
      return (now);
   }
}
