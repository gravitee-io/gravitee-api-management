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

import static org.assertj.core.api.Assertions.assertThat;

import fixtures.core.model.SubscriptionFixtures;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.Test;

class FederatedSubscriptionMetadataTest {

    @Test
    void should_not_let_a_caller_set_a_key_only_apim_writes() {
        var metadata = FederatedSubscriptionMetadata.withStoredApimOnlyKeys(
            Map.of("closeRequestedAt", "1", "closedInGraviteeOnly", "true", "subscribeCommandSentAt", "1", "own", "value"),
            Map.of()
        );

        assertThat(metadata).hasValueSatisfying(value -> assertThat(value).containsOnly(Map.entry("own", "value")));
    }

    @Test
    void should_keep_the_stored_keys_only_apim_writes_when_a_caller_omits_or_changes_them() {
        var stored = Map.of(
            "closedWithOldAgent",
            "true",
            "closedWithOldAgentClientId",
            "client-1",
            "subscribeCommandOrganizationId",
            "organization-1",
            "registrationId",
            "registration-1",
            "own",
            "old"
        );

        var metadata = FederatedSubscriptionMetadata.withStoredApimOnlyKeys(
            Map.of("closedWithOldAgentClientId", "client-2", "own", "new"),
            stored
        ).orElseThrow();

        assertThat(metadata).containsExactlyInAnyOrderEntriesOf(
            Map.of(
                "closedWithOldAgent",
                "true",
                "closedWithOldAgentClientId",
                "client-1",
                "subscribeCommandOrganizationId",
                "organization-1",
                "registrationId",
                "registration-1",
                "own",
                "new"
            )
        );
    }

    @Test
    void should_not_let_a_caller_hold_an_approval() {
        var metadata = FederatedSubscriptionMetadata.withStoredApimOnlyKeys(
            Map.of("heldReason", "r", "heldSince", "1", "heldBy", "admin", "heldNoticeSentAt", "1", "own", "value"),
            Map.of()
        );

        assertThat(metadata).hasValueSatisfying(value -> assertThat(value).containsOnly(Map.entry("own", "value")));
    }

    @Test
    void should_not_let_a_caller_say_that_the_close_of_an_expiry_was_refused() {
        var metadata = FederatedSubscriptionMetadata.withStoredApimOnlyKeys(
            Map.of("expiredCloseRefusedSince", "1", "expiredCloseRefusal", "r", "own", "value"),
            Map.of()
        );

        assertThat(metadata).hasValueSatisfying(value -> assertThat(value).containsOnly(Map.entry("own", "value")));
    }

    @Test
    void should_not_let_a_caller_dismiss_a_flag_or_a_watch() {
        var metadata = FederatedSubscriptionMetadata.withStoredApimOnlyKeys(
            Map.of("endedBeforeUpgradeDismissed", "true", "watchDismissed", "true", "own", "value"),
            Map.of()
        );

        assertThat(metadata).hasValueSatisfying(value -> assertThat(value).containsOnly(Map.entry("own", "value")));
    }

    @Test
    void should_not_let_a_caller_block_a_recreation() {
        var metadata = FederatedSubscriptionMetadata.withStoredApimOnlyKeys(Map.of("recreateRequestedAt", "1", "own", "value"), Map.of());

        assertThat(metadata).hasValueSatisfying(value -> assertThat(value).containsOnly(Map.entry("own", "value")));
    }

    @Test
    void should_keep_when_it_was_first_held_and_the_notice_sent_when_held_again() {
        var subscription = SubscriptionEntity.builder().metadata(Map.of("heldSince", "1", "heldNoticeSentAt", "2", "own", "v")).build();

        var held = FederatedSubscriptionMetadata.held(subscription, "again", null);

        assertThat(held.getMetadata()).containsExactlyInAnyOrderEntriesOf(
            Map.of("heldReason", "again", "heldSince", "1", "heldNoticeSentAt", "2", "own", "v")
        );
    }

    @Test
    void should_give_no_metadata_without_marks_when_there_is_none() {
        assertThat(FederatedSubscriptionMetadata.withoutMarks(null)).isEmpty();
    }

    @Test
    void should_keep_no_metadata_when_the_caller_gives_none_and_none_is_stored() {
        assertThat(FederatedSubscriptionMetadata.withStoredApimOnlyKeys(null, null)).isEmpty();
    }

    @Test
    void should_read_when_the_hold_started() {
        assertThat(FederatedSubscriptionMetadata.heldSince(Map.of("heldSince", "1000"))).contains(Instant.ofEpochMilli(1000));
    }

    @Test
    void should_have_no_hold_start_without_one_recorded() {
        assertThat(FederatedSubscriptionMetadata.heldSince(Map.of("heldReason", "held"))).isEmpty();
        assertThat(FederatedSubscriptionMetadata.heldSince(null)).isEmpty();
    }

    @Test
    void should_give_an_application_owner_no_metadata_when_there_is_none() {
        assertThat(FederatedSubscriptionMetadata.forApplicationOwners(null)).isNull();
    }

    @Test
    void should_count_a_refusal_recorded_at_the_very_end_date() {
        var end = Instant.ofEpochMilli(1_700_000_000_000L);
        var subscription = SubscriptionFixtures.aSubscription()
            .toBuilder()
            .endingAt(end.atZone(ZoneOffset.UTC))
            .metadata(Map.of(FederatedSubscriptionMetadata.EXPIRED_CLOSE_REFUSED_SINCE, String.valueOf(end.toEpochMilli())))
            .build();

        assertThat(FederatedSubscriptionMetadata.expiredCloseRefusedSince(subscription)).isEqualTo(end);
    }
}
