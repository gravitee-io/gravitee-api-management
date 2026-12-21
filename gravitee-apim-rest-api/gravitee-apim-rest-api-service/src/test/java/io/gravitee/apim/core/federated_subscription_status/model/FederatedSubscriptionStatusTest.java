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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus.DeletionOutcome;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus.DeletionState;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class FederatedSubscriptionStatusTest {

    private static final Instant NOW = Instant.parse("2026-12-14T10:00:00Z");
    private static final FederatedSubscriptionStatus CLOSED_BY_PROVIDER = FederatedSubscriptionStatus.builder()
        .subscriptionId("subscription-1")
        .commonName("client.example.com")
        .closedByProvider(FederatedSubscriptionStatus.Status.REVOKED)
        .build();

    @Test
    void should_watch_an_access_closed_by_the_provider_until_released_or_gone() {
        assertThat(CLOSED_BY_PROVIDER.closedByProviderAndWatched()).isTrue();
        assertThat(CLOSED_BY_PROVIDER.toBuilder().closedByProvider(null).build().closedByProviderAndWatched()).isFalse();
        assertThat(CLOSED_BY_PROVIDER.release(Date.from(NOW)).closedByProviderAndWatched()).isFalse();
        assertThat(CLOSED_BY_PROVIDER.toBuilder().deletionState(DeletionState.DONE).build().closedByProviderAndWatched()).isFalse();
        var registrationAsked = CLOSED_BY_PROVIDER.toBuilder()
            .deletionState(DeletionState.DONE)
            .build()
            .deletionAsked(FederatedSubscriptionStatus.DeletionKind.REGISTRATION, Date.from(NOW));
        assertThat(registrationAsked.closedByProviderAndWatched()).isFalse();
    }

    @Test
    void should_read_a_deletion_stored_without_kind_as_the_deletion_of_an_access_request() {
        var stored = CLOSED_BY_PROVIDER.toBuilder().deletionState(DeletionState.LISTED).build();

        assertThat(stored.deletionKind()).isEqualTo(FederatedSubscriptionStatus.DeletionKind.ACCESS_REQUEST);
        assertThat(stored.deletionAskedNotDone(FederatedSubscriptionStatus.DeletionKind.ACCESS_REQUEST)).isTrue();
        assertThat(CLOSED_BY_PROVIDER.deletionKind()).isNull();
    }

    @Test
    void should_make_a_released_access_due_for_deletion_at_once() {
        var released = CLOSED_BY_PROVIDER.deletionListed(Date.from(NOW))
            .deletionAnswered(DeletionOutcome.FAILED, Date.from(NOW))
            .release(Date.from(NOW));

        assertThat(released.deletionState()).isEqualTo(DeletionState.PENDING);
        assertThat(released.deletionListedAt()).isNull();
        assertThat(released.deletionLastOutcome()).isNull();
        assertThat(released.releasedAt()).isEqualTo(Date.from(NOW));
        assertThat(released.deletionKind()).isEqualTo(FederatedSubscriptionStatus.DeletionKind.ACCESS_REQUEST);
        assertThat(released.deletionDue(NOW)).isTrue();
    }

    @Test
    void should_list_a_deletion_again_five_minutes_after_an_outcome() {
        var answered = listedAt(NOW).deletionAnswered(DeletionOutcome.SKIPPED, Date.from(NOW));

        assertThat(answered.deletionDue(NOW.plus(Duration.ofMinutes(5)))).isFalse();
        assertThat(answered.deletionDue(NOW.plus(Duration.ofMinutes(5)).plusMillis(1))).isTrue();
    }

    @Test
    void should_list_a_deletion_again_fifteen_minutes_after_it_was_listed_without_outcome() {
        var listed = listedAt(NOW);

        assertThat(listed.deletionDue(NOW.plus(Duration.ofMinutes(15)))).isFalse();
        assertThat(listed.deletionDue(NOW.plus(Duration.ofMinutes(15)).plusMillis(1))).isTrue();
    }

    @Test
    void should_never_list_a_deletion_done_or_never_released() {
        assertThat(CLOSED_BY_PROVIDER.deletionDue(NOW)).isFalse();
        assertThat(
            listedAt(NOW).deletionAnswered(DeletionOutcome.DELETED, Date.from(NOW)).deletionDue(NOW.plus(Duration.ofDays(1)))
        ).isFalse();
        assertThat(CLOSED_BY_PROVIDER.toBuilder().deletionState(DeletionState.LISTED).build().deletionDue(NOW)).isFalse();
    }

    @ParameterizedTest
    @EnumSource(value = DeletionOutcome.class, names = { "SKIPPED", "FAILED" })
    void should_keep_a_deletion_listed_when_it_was_not_done(DeletionOutcome outcome) {
        var answered = listedAt(NOW).deletionAnswered(outcome, Date.from(NOW));

        assertThat(answered.deletionState()).isEqualTo(DeletionState.LISTED);
        assertThat(answered.deletionLastOutcome()).isEqualTo(outcome);
    }

    @Test
    void should_end_a_deletion_done_and_clear_the_outcome_when_listed_again() {
        assertThat(listedAt(NOW).deletionAnswered(DeletionOutcome.DELETED, Date.from(NOW)).deletionState()).isEqualTo(DeletionState.DONE);
        var relisted = listedAt(NOW).deletionAnswered(DeletionOutcome.FAILED, Date.from(NOW)).deletionListed(Date.from(NOW));
        assertThat(relisted.deletionLastOutcome()).isNull();
        assertThat(relisted.deletionListedAt()).isEqualTo(Date.from(NOW));
    }

    @Test
    void should_free_the_common_name_only_once_the_access_is_deleted() {
        assertThat(listedAt(NOW).deletionAnswered(DeletionOutcome.DELETED, Date.from(NOW)).commonName()).isNull();
        assertThat(listedAt(NOW).deletionAnswered(DeletionOutcome.FAILED, Date.from(NOW)).commonName()).isEqualTo("client.example.com");
    }

    @Test
    void should_show_a_recreated_access_unknown_and_notify_its_next_issue() {
        var notified = CLOSED_BY_PROVIDER.read(FederatedSubscriptionStatus.Status.NOT_FOUND, "gone", Date.from(NOW)).notified();

        var recreated = notified.recreated(Date.from(NOW));

        assertThat(recreated.unknown()).isTrue();
        assertThat(recreated.status()).isNull();
        assertThat(recreated.message()).isNull();
        assertThat(recreated.lastReadAt()).isEqualTo(Date.from(NOW));
        assertThat(recreated.read(FederatedSubscriptionStatus.Status.NOT_FOUND, null, Date.from(NOW)).needsNotification()).isTrue();
    }

    @Test
    void should_show_unknown_until_read_and_after_a_failed_read_with_the_last_status_kept() {
        var read = CLOSED_BY_PROVIDER.toBuilder().closedByProvider(null).build();
        assertThat(read.unknown()).isTrue();

        var granted = read.read(FederatedSubscriptionStatus.Status.GRANTED, null, Date.from(NOW));
        assertThat(granted.unknown()).isFalse();

        var failed = granted.readFailed(Date.from(NOW));
        assertThat(failed.unknown()).isTrue();
        assertThat(failed.status()).isEqualTo(FederatedSubscriptionStatus.Status.GRANTED);
    }

    @Test
    void should_show_an_approval_overdue_after_the_bound_approved_only() {
        var approved = CLOSED_BY_PROVIDER.read(FederatedSubscriptionStatus.Status.APPROVED, null, Date.from(NOW));
        var bound = Duration.ofMinutes(20);

        assertThat(approved.approvalOverdue(NOW.plus(bound), bound)).isFalse();
        assertThat(approved.approvalOverdue(NOW.plus(bound).plusMillis(1), bound)).isTrue();
        assertThat(
            approved
                .read(FederatedSubscriptionStatus.Status.GRANTED, null, Date.from(NOW))
                .approvalOverdue(NOW.plus(Duration.ofDays(1)), bound)
        ).isFalse();
        var approvedWithoutSince = approved.toBuilder().statusSince(null).build();
        assertThatCode(() ->
            assertThat(approvedWithoutSince.approvalOverdue(NOW.plus(Duration.ofDays(1)), bound)).isFalse()
        ).doesNotThrowAnyException();
    }

    @Test
    void should_stop_counting_failed_reads_once_unwatched_or_released() {
        var failing = CLOSED_BY_PROVIDER.readFailed(Date.from(NOW)).readFailed(Date.from(NOW)).readFailed(Date.from(NOW));

        for (var unwatched : List.of(failing.unwatched(Date.from(NOW)), failing.release(Date.from(NOW)))) {
            assertThat(unwatched.consecutiveReadFailures()).isZero();
            assertThat(unwatched.unreadableSince()).isEqualTo(Date.from(NOW));
            assertThat(unwatched.unknown()).isTrue();
        }
    }

    @Test
    void should_drop_a_deletion_not_done_and_keep_a_deletion_done_when_the_watch_ends() {
        var listed = listedAt(NOW).deletionAnswered(DeletionOutcome.FAILED, Date.from(NOW)).watchEnded(Date.from(NOW));
        assertThat(listed.deletionState()).isNull();
        assertThat(listed.deletionKind()).isNull();
        assertThat(listed.deletionLastOutcome()).isNull();
        assertThat(listed.deletionListedAt()).isNull();

        var done = listedAt(NOW).deletionAnswered(DeletionOutcome.DELETED, Date.from(NOW)).watchEnded(Date.from(NOW));
        assertThat(done.deletionState()).isEqualTo(DeletionState.DONE);
        assertThat(done.deletionKind()).isNotNull();
    }

    @Test
    void should_tell_a_deletion_of_one_kind_asked_then_done() {
        var registration = FederatedSubscriptionStatus.DeletionKind.REGISTRATION;
        var accessRequest = FederatedSubscriptionStatus.DeletionKind.ACCESS_REQUEST;
        var asked = CLOSED_BY_PROVIDER.deletionListed(Date.from(NOW))
            .deletionAnswered(DeletionOutcome.SKIPPED, Date.from(NOW))
            .deletionAsked(registration, Date.from(NOW));

        assertThat(asked.deletionState()).isEqualTo(DeletionState.PENDING);
        assertThat(asked.deletionListedAt()).isNull();
        assertThat(asked.deletionLastOutcome()).isNull();
        assertThat(asked.deletionAskedNotDone(registration)).isTrue();
        assertThat(asked.deletionAskedNotDone(accessRequest)).isFalse();
        assertThat(asked.deletionDone(registration)).isFalse();

        var done = asked.deletionListed(Date.from(NOW)).deletionAnswered(DeletionOutcome.DELETED, Date.from(NOW));
        assertThat(done.deletionAskedNotDone(registration)).isFalse();
        assertThat(done.deletionDone(registration)).isTrue();
        assertThat(done.deletionDone(accessRequest)).isFalse();
        assertThat(CLOSED_BY_PROVIDER.deletionAskedNotDone(registration)).isFalse();
    }

    private static FederatedSubscriptionStatus listedAt(Instant at) {
        return CLOSED_BY_PROVIDER.release(Date.from(at)).deletionListed(Date.from(at));
    }
}
