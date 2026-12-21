/*
 * Copyright © 2015 The Gravitee team (http://gravitee.io)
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
package io.gravitee.apim.core.integration.model;

import java.time.Instant;

/**
 * What is stuck on the federated mTLS subscriptions of an integration's existing APIs.
 *
 * @param federatedMtlsSubscriptions the pending, accepted and paused federated mTLS subscriptions
 * @param error accepted or paused, read in Error for more than one hour
 * @param unknown accepted or paused, Unknown for more than one hour: the last read failed, or nothing was read since the acceptance
 * @param notFound accepted or paused, read Not found in Solace for more than 24 hours
 * @param approvalOverdue accepted or paused, Approved and not live for more than one hour past the approval wait bound
 * @param heldApprovals pending, or accepted with a held recreation, their approval held because certificate-only access is not
 *     confirmed, for more than one hour
 * @param liveAccessOnClosed closed, their access read live for more than one hour
 */
public record IntegrationHealth(
    int federatedMtlsSubscriptions,
    Stuck error,
    Stuck unknown,
    Stuck notFound,
    Stuck approvalOverdue,
    Stuck heldApprovals,
    Stuck liveAccessOnClosed
) {
    /**
     * @param count how many subscriptions are stuck
     * @param oldestSince when the oldest one entered the state, absent when none is stuck
     */
    public record Stuck(int count, Instant oldestSince) {
        public static final Stuck NONE = new Stuck(0, null);
    }
}
