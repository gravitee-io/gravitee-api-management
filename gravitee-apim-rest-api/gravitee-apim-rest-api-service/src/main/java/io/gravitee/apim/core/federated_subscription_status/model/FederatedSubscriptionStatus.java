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
package io.gravitee.apim.core.federated_subscription_status.model;

import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import lombok.Builder;

/**
 * What the provider last reported about the access of one federated subscription.
 *
 * @param organizationId the provider organization the integration recorded
 * @param commonName the common name of a federated mTLS subscription, lower case; null for other subscriptions and once
 *     the access was deleted in the provider, so that the common name can be used again
 * @param status the status last read successfully, null until a read succeeded and again once the access was recreated
 * @param message the provider's message for that status, null when it gave none
 * @param statusSince when the stored status was first read
 * @param lastReadAt when a read last succeeded
 * @param unreadableSince when the reads started failing, null after a successful read
 * @param consecutiveReadFailures failed reads in a row
 * @param notifiedStatus the status the API owners were last notified of, null when none
 * @param closedByProvider {@link Status#REJECTED} or {@link Status#REVOKED} once that status closed the subscription
 * @param liveAccessOnClosedSince when the access was first read live or approved again after the provider closed the
 *     subscription, or found after a close the provider did not confirm, null otherwise
 * @param releasedAt when an API owner released the access of a subscription the provider closed
 * @param deletionState where the deletion asked stands, null when none is asked
 * @param deletionKind what the deletion asked removes, null when none is asked
 * @param deletionListedAt when the deletion was last listed to the agent
 * @param deletionLastOutcome the agent's last outcome for the deletion, null since it was last listed
 */
@Builder(toBuilder = true)
public record FederatedSubscriptionStatus(
    String subscriptionId,
    String integrationId,
    String environmentId,
    String apiId,
    String organizationId,
    String commonName,
    Status status,
    String message,
    Date statusSince,
    Date lastReadAt,
    Date unreadableSince,
    int consecutiveReadFailures,
    Status notifiedStatus,
    Status closedByProvider,
    Date liveAccessOnClosedSince,
    Date releasedAt,
    DeletionState deletionState,
    DeletionKind deletionKind,
    Date deletionListedAt,
    DeletionOutcome deletionLastOutcome,
    Date updatedAt
) {
    public FederatedSubscriptionStatus {
        // A deletion stored before deletions had a kind removes an access request.
        if (deletionState != null && deletionKind == null) {
            deletionKind = DeletionKind.ACCESS_REQUEST;
        }
    }

    /** Failed reads in a row after which an access puts its integration in status sync error. */
    public static final int READ_FAILURES_FOR_SYNC_ERROR = 3;
    /** A deletion the agent skipped or failed is listed again once the sync that answered has ended. */
    static final Duration RELIST_AFTER_OUTCOME = Duration.ofMinutes(5);
    /** A deletion with no outcome by then is listed again: the agent lost it, for example on a restart. */
    static final Duration RELIST_WITHOUT_OUTCOME = Duration.ofMinutes(15);

    public enum DeletionState {
        PENDING,
        LISTED,
        DONE,
    }

    public enum DeletionKind {
        ACCESS_REQUEST,
        REGISTRATION,
    }

    public enum DeletionOutcome {
        DELETED,
        SKIPPED,
        FAILED,
    }

    public enum Status {
        PENDING_APPROVAL,
        APPROVED,
        GRANTED,
        ERROR,
        NOT_FOUND,
        REJECTED,
        REVOKED,
    }

    /** A successful read: a new status starts its {@link #statusSince}, and the read failures end. */
    public FederatedSubscriptionStatus read(Status newStatus, String newMessage, Date now) {
        return toBuilder()
            .status(newStatus)
            .message(newMessage)
            .statusSince(newStatus == status && statusSince != null ? statusSince : now)
            .lastReadAt(now)
            .unreadableSince(null)
            .consecutiveReadFailures(0)
            .updatedAt(now)
            .build();
    }

    /** Whether the API owners are told of this status: on entry only, and only for a status that needs their action. */
    public boolean needsNotification() {
        return (status == Status.ERROR || status == Status.NOT_FOUND) && notifiedStatus != status;
    }

    /** The status as notified; a status that needs no action ends the last notification, so a new entry notifies again. */
    public FederatedSubscriptionStatus notified() {
        return toBuilder().notifiedStatus(status == Status.ERROR || status == Status.NOT_FOUND ? status : null).build();
    }

    /** Whether the last read failed, or nothing was read yet: the access is shown Unknown, with the last status known. */
    public boolean unknown() {
        return unreadableSince != null || status == null;
    }

    /** Whether the access has been approved in the provider for longer than the bound without going live. */
    public boolean approvalOverdue(Instant now, Duration bound) {
        return status == Status.APPROVED && statusSince != null && statusSince.toInstant().plus(bound).isBefore(now);
    }

    /** No longer watched: its failed reads no longer count toward a status sync error of its integration. What was last read stays shown. */
    public FederatedSubscriptionStatus unwatched(Date now) {
        return toBuilder().consecutiveReadFailures(0).updatedAt(now).build();
    }

    /**
     * The watch of a failed approval ended: unwatched, and a deletion not done is dropped, since what it removes is gone, held by
     * an accepted or paused subscription, or kept for a closed one.
     */
    public FederatedSubscriptionStatus watchEnded(Date now) {
        if (deletionState == null || deletionState == DeletionState.DONE) {
            return unwatched(now);
        }
        return unwatched(now).toBuilder().deletionState(null).deletionKind(null).deletionListedAt(null).deletionLastOutcome(null).build();
    }

    /**
     * Whether the provider closed the subscription and its access is still watched: neither released nor gone. A registration
     * deletion is asked only once the access is gone.
     */
    public boolean closedByProviderAndWatched() {
        return (
            closedByProvider != null &&
            releasedAt == null &&
            deletionState != DeletionState.DONE &&
            deletionKind != DeletionKind.REGISTRATION
        );
    }

    /**
     * Whether the access may still be live in the provider: read live after the provider closed the subscription, or released
     * and not yet deleted.
     */
    public boolean accessLeftInProvider() {
        return liveAccessOnClosedSince != null || (deletionState != null && deletionState != DeletionState.DONE);
    }

    /** Released: no longer watched, and its deletion is listed to the agent. */
    public FederatedSubscriptionStatus release(Date now) {
        return unwatched(now).toBuilder().releasedAt(now).build().deletionAsked(DeletionKind.ACCESS_REQUEST, now);
    }

    /** A deletion of this kind is to be listed to the agent. */
    public FederatedSubscriptionStatus deletionAsked(DeletionKind kind, Date now) {
        return toBuilder()
            .deletionKind(kind)
            .deletionState(DeletionState.PENDING)
            .deletionListedAt(null)
            .deletionLastOutcome(null)
            .updatedAt(now)
            .build();
    }

    /** Whether a deletion of this kind is asked and not done yet. */
    public boolean deletionAskedNotDone(DeletionKind kind) {
        return deletionKind == kind && deletionState != null && deletionState != DeletionState.DONE;
    }

    /** Whether the agent deleted what a deletion of this kind removes. */
    public boolean deletionDone(DeletionKind kind) {
        return deletionKind == kind && deletionState == DeletionState.DONE;
    }

    /** Whether a deletion of this kind was listed to the agent and its outcome is not known yet. */
    public boolean deletionAwaitsOutcome(DeletionKind kind) {
        return deletionKind == kind && deletionState == DeletionState.LISTED && deletionLastOutcome == null;
    }

    /** Whether the agent skipped the last listed deletion of this kind: it keeps what the deletion removes. */
    public boolean deletionSkipped(DeletionKind kind) {
        return deletionKind == kind && deletionLastOutcome == DeletionOutcome.SKIPPED;
    }

    /** Whether the deletion is to be listed in the next reply to the agent. */
    public boolean deletionDue(Instant now) {
        if (deletionState == DeletionState.PENDING) {
            return true;
        }
        if (deletionState != DeletionState.LISTED || deletionListedAt == null) {
            return false;
        }
        var bound = deletionLastOutcome != null ? RELIST_AFTER_OUTCOME : RELIST_WITHOUT_OUTCOME;
        return deletionListedAt.toInstant().plus(bound).isBefore(now);
    }

    public FederatedSubscriptionStatus deletionListed(Date now) {
        return toBuilder().deletionState(DeletionState.LISTED).deletionListedAt(now).deletionLastOutcome(null).updatedAt(now).build();
    }

    /** A deleted access is done with and frees its common name; a skipped or failed deletion stays listed until it is due again. */
    public FederatedSubscriptionStatus deletionAnswered(DeletionOutcome outcome, Date now) {
        var deleted = outcome == DeletionOutcome.DELETED;
        return toBuilder()
            .commonName(deleted ? null : commonName)
            .deletionState(deleted ? DeletionState.DONE : deletionState)
            .deletionLastOutcome(outcome)
            .updatedAt(now)
            .build();
    }

    /** Recreated in the provider: nothing is known of the new access until it is read, and a new issue notifies again. */
    public FederatedSubscriptionStatus recreated(Date now) {
        return toBuilder()
            .status(null)
            .message(null)
            .statusSince(null)
            .unreadableSince(null)
            .consecutiveReadFailures(0)
            .notifiedStatus(null)
            .updatedAt(now)
            .build();
    }

    /** A failed read keeps the last status and when it was read. */
    public FederatedSubscriptionStatus readFailed(Date now) {
        return toBuilder()
            .unreadableSince(unreadableSince != null ? unreadableSince : now)
            .consecutiveReadFailures(consecutiveReadFailures + 1)
            .updatedAt(now)
            .build();
    }
}
