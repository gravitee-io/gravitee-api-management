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

import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus.DeletionKind;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus.DeletionOutcome;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus.DeletionState;
import java.time.Instant;
import java.util.List;

/**
 * What is stuck on the federated mTLS subscriptions of an integration's existing APIs, and what is left to follow up.
 *
 * @param federatedMtlsSubscriptions the pending, accepted and paused federated mTLS subscriptions
 * @param error accepted or paused, read in Error for more than one hour
 * @param unknown accepted or paused, Unknown for more than one hour: the last read failed, or nothing was read since the acceptance
 * @param notFound accepted or paused, read Not found in Solace for more than 24 hours
 * @param approvalOverdue accepted or paused, Approved and not live for more than one hour past the approval wait bound
 * @param heldApprovals pending, accepted or paused, their approval or recreation held because certificate-only access is not
 *     confirmed, for more than one hour
 * @param liveAccessOnClosed closed, their access read live for more than one hour
 * @param expiredStillLive accepted, their end date passed and their close first refused more than one hour ago
 * @param oldestSuccessfulRead the oldest last successful status read of the accepted and paused ones, absent while the
 *     integration is held, as nothing is read then
 * @param heldSince when the integration became held, absent while it is not
 * @param couldNotSyncSince when its agent last became downgraded, or unable to start or keep its status sync, absent while
 *     none of these lasts
 * @param plansNotFound the plans marked "Plan not found in the latest product version", by plan id
 * @param accessesLeftToRemove the accesses and registrations whose deletion in Event Portal is not done, by subscription id
 * @param accessesToRemoveByHand the accesses of subscriptions closed without the provider confirming it, by subscription id:
 *     only a person can remove them in Event Portal, and each stays until its access is released or confirmed gone
 * @param reservedCns the CNs reserved in the integration's recorded organization from this environment, by CN
 * @param reservedElsewhere how many CNs of that organization are reserved from other environments
 * @param unreadAccessRequests watched access requests whose last read failed, whatever the time since, none while the
 *     integration is held, as nothing is read then
 * @param unavailableFacts the facts that could not be read, each left null
 */
public record IntegrationHealth(
    int federatedMtlsSubscriptions,
    Stuck error,
    Stuck unknown,
    Stuck notFound,
    Stuck approvalOverdue,
    Stuck heldApprovals,
    Stuck liveAccessOnClosed,
    Stuck expiredStillLive,
    Instant oldestSuccessfulRead,
    Instant heldSince,
    Instant couldNotSyncSince,
    List<PlanNotFound> plansNotFound,
    List<AccessLeftToRemove> accessesLeftToRemove,
    List<AccessToRemoveByHand> accessesToRemoveByHand,
    List<ReservedCn> reservedCns,
    Integer reservedElsewhere,
    Stuck unreadAccessRequests,
    List<UnavailableFact> unavailableFacts
) {
    public enum UnavailableFact {
        PLANS_NOT_FOUND,
        ACCESSES_LEFT_TO_REMOVE,
        RESERVED_CNS,
        UNREAD_ACCESS_REQUESTS,
    }

    /**
     * @param count how many subscriptions are stuck
     * @param oldestSince when the oldest one entered the state, absent when none is stuck
     */
    public record Stuck(int count, Instant oldestSince) {
        public static final Stuck NONE = new Stuck(0, null);
    }

    /** @param subscriptionIds its pending, accepted and paused subscriptions */
    public record PlanNotFound(String apiId, String planId, String planName, Instant since, List<String> subscriptionIds) {}

    /** @param listedAt when the deletion was last listed to the agent, absent until it is */
    public record AccessLeftToRemove(
        String subscriptionId,
        DeletionKind kind,
        DeletionState state,
        DeletionOutcome lastOutcome,
        Instant listedAt
    ) {}

    /**
     * @param lastKnownStatus the last state read, kept when a later read fails, absent before any read
     * @param identityConfirmed whether the provider confirmed where the access lives: while it did not, the watch can be dismissed
     */
    public record AccessToRemoveByHand(
        String subscriptionId,
        String accessRequestId,
        FederatedSubscriptionStatus.Status lastKnownStatus,
        Instant lastReadAt,
        boolean identityConfirmed
    ) {}

    /** The holding application, absent for a caller who cannot read it. */
    public record ReservedCn(String commonName, String applicationId, String applicationName) {}
}
