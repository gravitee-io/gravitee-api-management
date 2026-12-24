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
package io.gravitee.apim.core.subscription.model;

import io.gravitee.apim.core.integration.model.IntegrationSubscription;
import io.gravitee.common.utils.TimeProvider;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Subscription metadata keys that record what APIM did with the provider of a federated subscription. Only APIM writes
 * them: a caller's metadata can neither set, change nor remove them.
 */
public final class FederatedSubscriptionMetadata {

    /** When a close was sent to the agent and its answer is not known yet. */
    public static final String CLOSE_REQUESTED_AT = "closeRequestedAt";
    /** When the subscribe command of a federated mTLS approval was sent; kept when the subscription is rejected. */
    public static final String SUBSCRIBE_COMMAND_SENT_AT = "subscribeCommandSentAt";
    /** The provider organization the subscribe command was sent to. */
    public static final String SUBSCRIBE_COMMAND_ORGANIZATION_ID = "subscribeCommandOrganizationId";
    /** When a recreation of the access was sent to the agent and its answer is not known yet. */
    public static final String RECREATE_REQUESTED_AT = "recreateRequestedAt";
    /** The close was made in Gravitee only: what the subscription created in the provider may remain. */
    public static final String CLOSED_IN_GRAVITEE_ONLY = "closedInGraviteeOnly";
    /** The close went to an agent that predates recorded identities. */
    public static final String CLOSED_WITH_OLD_AGENT = "closedWithOldAgent";
    public static final String CLOSED_WITH_OLD_AGENT_CLIENT_ID = "closedWithOldAgentClientId";
    /** Why an mTLS approval, or recreation of the access, waits in Gravitee: it is made again at each status sync. */
    public static final String HELD_REASON = "heldReason";
    /** When it was first held. */
    public static final String HELD_SINCE = "heldSince";
    /** The user whose approval or recreation is held, on whose behalf it is made again. */
    public static final String HELD_BY = "heldBy";
    /** When the owners were told the approval is held for long. */
    public static final String HELD_NOTICE_SENT_AT = "heldNoticeSentAt";

    /** The provider had already ended the access when it was first read after the upgrade: APIM never closes the subscription itself. */
    public static final String ENDED_BEFORE_UPGRADE = "endedBeforeUpgrade";

    /** The API owner dismissed the flag; the subscription is still never closed by APIM itself. */
    public static final String ENDED_BEFORE_UPGRADE_DISMISSED = "endedBeforeUpgradeDismissed";

    /** An environment administrator ended the watch on the access of a closed subscription; what it left in the provider remains. */
    public static final String WATCH_DISMISSED = "watchDismissed";

    /** The provider confirmed that nothing remains of an access closed in Gravitee only or with an old agent. */
    public static final String ACCESS_CONFIRMED_GONE = "accessConfirmedGone";

    /** When the provider side first refused the close of a subscription past its end date. */
    public static final String EXPIRED_CLOSE_REFUSED_SINCE = "expiredCloseRefusedSince";

    /** Why the last such close was refused. */
    public static final String EXPIRED_CLOSE_REFUSAL = "expiredCloseRefusal";

    public static final Set<String> HOLD_KEYS = Set.of(HELD_REASON, HELD_SINCE, HELD_BY, HELD_NOTICE_SENT_AT);

    /** The keys that record what APIM did: never sent to an agent, never taken from one. */
    public static final Set<String> MARK_KEYS = Set.of(
        CLOSE_REQUESTED_AT,
        SUBSCRIBE_COMMAND_SENT_AT,
        SUBSCRIBE_COMMAND_ORGANIZATION_ID,
        RECREATE_REQUESTED_AT,
        CLOSED_IN_GRAVITEE_ONLY,
        CLOSED_WITH_OLD_AGENT,
        CLOSED_WITH_OLD_AGENT_CLIENT_ID,
        HELD_REASON,
        HELD_SINCE,
        HELD_BY,
        HELD_NOTICE_SENT_AT,
        ENDED_BEFORE_UPGRADE,
        ENDED_BEFORE_UPGRADE_DISMISSED,
        WATCH_DISMISSED,
        ACCESS_CONFIRMED_GONE,
        EXPIRED_CLOSE_REFUSED_SINCE,
        EXPIRED_CLOSE_REFUSAL
    );

    public static final Set<String> APIM_ONLY_KEYS;

    static {
        var keys = new HashSet<>(IntegrationSubscription.IDENTITY_METADATA_KEYS);
        keys.addAll(MARK_KEYS);
        APIM_ONLY_KEYS = Set.copyOf(keys);
    }

    private FederatedSubscriptionMetadata() {}

    public static boolean has(SubscriptionEntity subscription, String key) {
        return subscription.getMetadata() != null && subscription.getMetadata().get(key) != null;
    }

    /** Whether the subscription was closed without the provider confirming it, and its access was not confirmed gone since. */
    public static boolean closedWithAccessLeft(SubscriptionEntity subscription) {
        return (
            subscription.getStatus() == SubscriptionEntity.Status.CLOSED &&
            (has(subscription, CLOSED_IN_GRAVITEE_ONLY) || has(subscription, CLOSED_WITH_OLD_AGENT)) &&
            !has(subscription, ACCESS_CONFIRMED_GONE)
        );
    }

    /** Whether that access is still watched: nobody dismissed it. */
    public static boolean closedAndWatched(SubscriptionEntity subscription) {
        return closedWithAccessLeft(subscription) && !has(subscription, WATCH_DISMISSED);
    }

    /** When the mark says something happened, null without the mark; an unreadable value counts as long ago. */
    public static Instant instantOf(SubscriptionEntity subscription, String key) {
        if (!has(subscription, key)) {
            return null;
        }
        try {
            return Instant.ofEpochMilli(Long.parseLong(subscription.getMetadata().get(key)));
        } catch (NumberFormatException e) {
            return Instant.EPOCH;
        }
    }

    /**
     * The stored subscription without the mark it had when read; empty when the mark is gone or changed meanwhile, so a newer
     * mark is kept.
     */
    public static Optional<SubscriptionEntity> withoutUnchanged(SubscriptionEntity read, SubscriptionEntity stored, String key) {
        var mark = read.getMetadata() != null ? read.getMetadata().get(key) : null;
        if (mark == null || !has(stored, key) || !mark.equals(stored.getMetadata().get(key))) {
            return Optional.empty();
        }
        return Optional.of(without(stored, key));
    }

    /** The metadata without the marks, empty when there is no metadata. */
    public static Optional<Map<String, String>> withoutMarks(Map<String, String> metadata) {
        if (metadata == null) {
            return Optional.empty();
        }
        var result = new HashMap<>(metadata);
        result.keySet().removeAll(MARK_KEYS);
        return Optional.of(result);
    }

    public static SubscriptionEntity with(SubscriptionEntity subscription, Map<String, String> entries) {
        var metadata = subscription.getMetadata() != null ? new HashMap<>(subscription.getMetadata()) : new HashMap<String, String>();
        metadata.putAll(entries);
        return subscription.toBuilder().metadata(metadata).build();
    }

    /**
     * The subscription held with this reason: the first hold's time and the notice already sent are kept, the user is the
     * one held last.
     */
    public static SubscriptionEntity held(SubscriptionEntity subscription, String reason, String userId) {
        var entries = new HashMap<String, String>();
        entries.put(HELD_REASON, reason);
        if (!has(subscription, HELD_SINCE)) {
            entries.put(HELD_SINCE, String.valueOf(TimeProvider.instantNow().toEpochMilli()));
        }
        if (userId != null) {
            entries.put(HELD_BY, userId);
        }
        return with(subscription, entries);
    }

    /** When the hold started, if the metadata has one. */
    public static Optional<Instant> heldSince(Map<String, String> metadata) {
        return Optional.ofNullable(metadata)
            .map(entries -> entries.get(HELD_SINCE))
            .map(since -> Instant.ofEpochMilli(Long.parseLong(since)));
    }

    /** What an application owner may read: why an approval is held or a close refused stays with the API owners. */
    public static Map<String, String> forApplicationOwners(Map<String, String> metadata) {
        var result = withoutHold(metadata);
        if (result != null) {
            result.remove(EXPIRED_CLOSE_REFUSAL);
        }
        return result;
    }

    /**
     * When the close of a subscription past its end date was first refused, null when it was not. A refusal older than the end
     * date is about an earlier end date, moved since.
     */
    public static Instant expiredCloseRefusedSince(SubscriptionEntity subscription) {
        var since = instantOf(subscription, EXPIRED_CLOSE_REFUSED_SINCE);
        return since != null && subscription.getEndingAt() != null && !since.isBefore(subscription.getEndingAt().toInstant())
            ? since
            : null;
    }

    /** The metadata without the hold, or null when there is none. */
    public static Map<String, String> withoutHold(Map<String, String> metadata) {
        if (metadata == null) {
            return null;
        }
        var result = new HashMap<>(metadata);
        result.keySet().removeAll(HOLD_KEYS);
        return result;
    }

    /** A closed subscription no longer waits for the close of its expiry. */
    public static SubscriptionEntity withoutExpiredCloseRefusal(SubscriptionEntity subscription) {
        return without(without(subscription, EXPIRED_CLOSE_REFUSED_SINCE), EXPIRED_CLOSE_REFUSAL);
    }

    public static SubscriptionEntity without(SubscriptionEntity subscription, String key) {
        if (!has(subscription, key)) {
            return subscription;
        }
        var metadata = new HashMap<>(subscription.getMetadata());
        metadata.remove(key);
        return subscription.toBuilder().metadata(metadata).build();
    }

    /**
     * The metadata to store from a caller's: its own keys, without the APIM-only ones, plus the APIM-only keys already
     * stored. Empty when the caller gives no metadata and none is stored, so none is stored either.
     */
    public static Optional<Map<String, String>> withStoredApimOnlyKeys(
        Map<String, String> callerMetadata,
        Map<String, String> storedMetadata
    ) {
        if (callerMetadata == null && (storedMetadata == null || storedMetadata.isEmpty())) {
            return Optional.empty();
        }
        var metadata = new HashMap<String, String>();
        if (callerMetadata != null) {
            callerMetadata.forEach((key, value) -> {
                if (!APIM_ONLY_KEYS.contains(key)) {
                    metadata.put(key, value);
                }
            });
        }
        if (storedMetadata != null) {
            APIM_ONLY_KEYS.forEach(key -> {
                if (storedMetadata.containsKey(key)) {
                    metadata.put(key, storedMetadata.get(key));
                }
            });
        }
        return Optional.of(metadata);
    }
}
