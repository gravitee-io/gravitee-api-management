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
package io.gravitee.rest.api.management.v2.rest.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.apim.core.application_certificate.model.FederatedMtlsCertificate;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import io.gravitee.apim.core.federated_subscription_status.use_case.GetFederatedSubscriptionAccessUseCase;
import io.gravitee.rest.api.management.v2.rest.model.FederatedAccessStatus;
import io.gravitee.rest.api.management.v2.rest.model.Subscription;
import io.gravitee.rest.api.management.v2.rest.model.SubscriptionFederatedAccess;
import io.gravitee.rest.api.management.v2.rest.model.SubscriptionFederatedCertificate;
import io.gravitee.rest.api.management.v2.rest.model.SubscriptionStatus;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class FederatedSubscriptionAccessMapperTest {

    private static final Instant NOW = Instant.parse("2026-12-14T10:00:00Z");
    private static final Duration BOUND = Duration.ofMinutes(15);
    private static final Date READ_AT = Date.from(NOW.minus(Duration.ofMinutes(1)));

    @Test
    void should_show_every_field_of_an_access_closed_by_solace() {
        var status = FederatedSubscriptionStatus.builder()
            .subscriptionId("subscription-1")
            .status(FederatedSubscriptionStatus.Status.GRANTED)
            .message("live")
            .statusSince(at(1))
            .lastReadAt(at(2))
            .closedByProvider(FederatedSubscriptionStatus.Status.REVOKED)
            .liveAccessOnClosedSince(at(3))
            .releasedAt(at(4))
            .deletionState(FederatedSubscriptionStatus.DeletionState.LISTED)
            .deletionLastOutcome(FederatedSubscriptionStatus.DeletionOutcome.SKIPPED)
            .build();

        var shown = FederatedSubscriptionAccessMapper.access(status, NOW, BOUND);

        assertThat(shown).isEqualTo(
            new SubscriptionFederatedAccess()
                .status(FederatedAccessStatus.GRANTED)
                .lastKnownStatus(FederatedAccessStatus.GRANTED)
                .message("live")
                .statusSince(at(1).toInstant().atOffset(ZoneOffset.UTC))
                .lastReadAt(at(2).toInstant().atOffset(ZoneOffset.UTC))
                .approvalOverdue(false)
                .closedBySolace(SubscriptionFederatedAccess.ClosedBySolaceEnum.REVOKED)
                .liveAccessOnClosedSince(at(3).toInstant().atOffset(ZoneOffset.UTC))
                .releasedAt(at(4).toInstant().atOffset(ZoneOffset.UTC))
                .deletionState(SubscriptionFederatedAccess.DeletionStateEnum.LISTED)
                .deletionLastOutcome(SubscriptionFederatedAccess.DeletionLastOutcomeEnum.SKIPPED)
        );
    }

    private static Date at(int minutesAgo) {
        return Date.from(NOW.minus(Duration.ofMinutes(minutesAgo)));
    }

    @Test
    void should_show_unknown_with_the_last_known_status_after_a_failed_read() {
        var status = FederatedSubscriptionStatus.builder()
            .status(FederatedSubscriptionStatus.Status.ERROR)
            .unreadableSince(READ_AT)
            .consecutiveReadFailures(1)
            .build();

        var shown = FederatedSubscriptionAccessMapper.access(status, NOW, BOUND);

        assertThat(shown.getStatus()).isEqualTo(FederatedAccessStatus.UNKNOWN);
        assertThat(shown.getLastKnownStatus()).isEqualTo(FederatedAccessStatus.ERROR);
        assertThat(shown.getUnreadableSince()).isEqualTo(READ_AT.toInstant().atOffset(ZoneOffset.UTC));
        assertThat(shown.getClosedBySolace()).isNull();
        assertThat(shown.getDeletionState()).isNull();
        assertThat(shown.getDeletionLastOutcome()).isNull();
    }

    @Test
    void should_show_unknown_without_a_last_known_status_before_the_first_read() {
        var shown = FederatedSubscriptionAccessMapper.access(FederatedSubscriptionStatus.builder().build(), NOW, BOUND);

        assertThat(shown.getStatus()).isEqualTo(FederatedAccessStatus.UNKNOWN);
        assertThat(shown.getLastKnownStatus()).isNull();
    }

    @ParameterizedTest
    @EnumSource(FederatedSubscriptionStatus.Status.class)
    void should_show_each_status_read(FederatedSubscriptionStatus.Status read) {
        var shown = FederatedSubscriptionAccessMapper.access(FederatedSubscriptionStatus.builder().status(read).build(), NOW, BOUND);

        assertThat(shown.getStatus()).isEqualTo(FederatedAccessStatus.fromValue(read.name()));
    }

    @Test
    void should_show_an_approval_waiting_too_long() {
        var status = FederatedSubscriptionStatus.builder()
            .status(FederatedSubscriptionStatus.Status.APPROVED)
            .statusSince(Date.from(NOW.minus(Duration.ofMinutes(16))))
            .build();

        assertThat(FederatedSubscriptionAccessMapper.access(status, NOW, BOUND).getApprovalOverdue()).isTrue();
        assertThat(FederatedSubscriptionAccessMapper.access(status, NOW, Duration.ofMinutes(20)).getApprovalOverdue()).isFalse();
    }

    @Test
    void should_fill_only_the_subscriptions_read() {
        var certificate = new FederatedMtlsCertificate("CN=consumer_alpha", "CN=Example CA", null, READ_AT);
        var output = new GetFederatedSubscriptionAccessUseCase.Output(
            Map.of("mtls", FederatedSubscriptionStatus.builder().status(FederatedSubscriptionStatus.Status.GRANTED).build()),
            Map.of("mtls", List.of(certificate)),
            NOW,
            BOUND
        );
        var mtls = new Subscription().id("mtls");
        var other = new Subscription().id("other");

        FederatedSubscriptionAccessMapper.fill(mtls, output);
        FederatedSubscriptionAccessMapper.fill(other, output);

        assertThat(mtls.getProviderAccess()).extracting(SubscriptionFederatedAccess::getStatus).isEqualTo(FederatedAccessStatus.GRANTED);
        assertThat(mtls.getFederatedCertificates()).containsExactly(
            new SubscriptionFederatedCertificate()
                .subject("CN=consumer_alpha")
                .issuer("CN=Example CA")
                .notAfter(READ_AT.toInstant().atOffset(ZoneOffset.UTC))
        );
        assertThat(other.getProviderAccess()).isNull();
        assertThat(other.getFederatedCertificates()).isEmpty();
    }

    @Test
    void should_show_unknown_for_an_accepted_mtls_subscription_not_read_yet() {
        var output = new GetFederatedSubscriptionAccessUseCase.Output(Map.of(), Map.of(), NOW, BOUND);
        var accepted = new Subscription().id("mtls").status(SubscriptionStatus.ACCEPTED).federatedMtlsCommonName("consumer_alpha");

        FederatedSubscriptionAccessMapper.fill(accepted, output);

        assertThat(accepted.getProviderAccess()).isEqualTo(new SubscriptionFederatedAccess().status(FederatedAccessStatus.UNKNOWN));
    }

    @ParameterizedTest
    @EnumSource(value = SubscriptionStatus.class, names = "ACCEPTED", mode = EnumSource.Mode.EXCLUDE)
    void should_show_no_access_for_an_mtls_subscription_not_accepted_and_not_read(SubscriptionStatus subscriptionStatus) {
        var output = new GetFederatedSubscriptionAccessUseCase.Output(Map.of(), Map.of(), NOW, BOUND);
        var subscription = new Subscription().id("mtls").status(subscriptionStatus).federatedMtlsCommonName("consumer_alpha");

        FederatedSubscriptionAccessMapper.fill(subscription, output);

        assertThat(subscription.getProviderAccess()).isNull();
    }

    @Test
    void should_show_no_access_for_a_closed_subscription_never_read_whose_registration_deletion_is_asked() {
        var asked = FederatedSubscriptionStatus.builder()
            .build()
            .deletionAsked(FederatedSubscriptionStatus.DeletionKind.REGISTRATION, READ_AT);
        var output = new GetFederatedSubscriptionAccessUseCase.Output(Map.of("closed", asked), Map.of(), NOW, BOUND);
        var closed = new Subscription().id("closed").status(SubscriptionStatus.CLOSED).federatedMtlsCommonName("consumer_alpha");

        FederatedSubscriptionAccessMapper.fill(closed, output);

        assertThat(closed.getProviderAccess()).isNull();
    }

    @Test
    void should_show_the_access_read_without_the_deletion_of_the_registration() {
        var status = FederatedSubscriptionStatus.builder()
            .status(FederatedSubscriptionStatus.Status.NOT_FOUND)
            .build()
            .deletionAsked(FederatedSubscriptionStatus.DeletionKind.REGISTRATION, READ_AT)
            .deletionListed(READ_AT)
            .deletionAnswered(FederatedSubscriptionStatus.DeletionOutcome.SKIPPED, READ_AT);
        var output = new GetFederatedSubscriptionAccessUseCase.Output(Map.of("rejected", status), Map.of(), NOW, BOUND);
        var rejected = new Subscription().id("rejected").status(SubscriptionStatus.REJECTED);

        FederatedSubscriptionAccessMapper.fill(rejected, output);

        assertThat(rejected.getProviderAccess().getStatus()).isEqualTo(FederatedAccessStatus.NOT_FOUND);
        assertThat(rejected.getProviderAccess().getDeletionState()).isNull();
        assertThat(rejected.getProviderAccess().getDeletionLastOutcome()).isNull();
    }

    @Test
    void should_show_the_released_access_deleted_once_its_subscription_carries_the_deletion_of_the_registration() {
        var status = FederatedSubscriptionStatus.builder()
            .status(FederatedSubscriptionStatus.Status.REVOKED)
            .closedByProvider(FederatedSubscriptionStatus.Status.REVOKED)
            .build()
            .release(READ_AT)
            .deletionAnswered(FederatedSubscriptionStatus.DeletionOutcome.DELETED, READ_AT)
            .deletionAsked(FederatedSubscriptionStatus.DeletionKind.REGISTRATION, READ_AT);
        var output = new GetFederatedSubscriptionAccessUseCase.Output(Map.of("closed", status), Map.of(), NOW, BOUND);
        var closed = new Subscription().id("closed").status(SubscriptionStatus.CLOSED);

        FederatedSubscriptionAccessMapper.fill(closed, output);

        assertThat(closed.getProviderAccess().getReleasedAt()).isNotNull();
        assertThat(closed.getProviderAccess().getDeletionState()).isEqualTo(SubscriptionFederatedAccess.DeletionStateEnum.DONE);
        assertThat(closed.getProviderAccess().getDeletionLastOutcome()).isNull();
    }

    @Test
    void should_show_the_access_closed_by_the_provider_and_read_gone_deleted_once_it_carries_the_deletion_of_the_registration() {
        var status = FederatedSubscriptionStatus.builder()
            .status(FederatedSubscriptionStatus.Status.NOT_FOUND)
            .closedByProvider(FederatedSubscriptionStatus.Status.REVOKED)
            .deletionState(FederatedSubscriptionStatus.DeletionState.DONE)
            .build()
            .deletionAsked(FederatedSubscriptionStatus.DeletionKind.REGISTRATION, READ_AT);
        var output = new GetFederatedSubscriptionAccessUseCase.Output(Map.of("closed", status), Map.of(), NOW, BOUND);
        var closed = new Subscription().id("closed").status(SubscriptionStatus.CLOSED);

        FederatedSubscriptionAccessMapper.fill(closed, output);

        assertThat(closed.getProviderAccess().getReleasedAt()).isNull();
        assertThat(closed.getProviderAccess().getDeletionState()).isEqualTo(SubscriptionFederatedAccess.DeletionStateEnum.DONE);
    }

    @Test
    void should_show_the_released_access_of_a_subscription_never_read() {
        var status = FederatedSubscriptionStatus.builder().build().release(READ_AT);
        var output = new GetFederatedSubscriptionAccessUseCase.Output(Map.of("closed", status), Map.of(), NOW, BOUND);
        var closed = new Subscription().id("closed").status(SubscriptionStatus.CLOSED);

        FederatedSubscriptionAccessMapper.fill(closed, output);

        assertThat(closed.getProviderAccess().getReleasedAt()).isNotNull();
        assertThat(closed.getProviderAccess().getDeletionState()).isEqualTo(SubscriptionFederatedAccess.DeletionStateEnum.PENDING);
    }

    @Test
    void should_show_no_access_for_an_accepted_subscription_without_cn_and_not_read() {
        var output = new GetFederatedSubscriptionAccessUseCase.Output(Map.of(), Map.of(), NOW, BOUND);
        var oauth = new Subscription().id("oauth").status(SubscriptionStatus.ACCEPTED);

        FederatedSubscriptionAccessMapper.fill(oauth, output);

        assertThat(oauth.getProviderAccess()).isNull();
    }
}
