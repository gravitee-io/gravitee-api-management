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
package io.gravitee.apim.core.federated_subscription_status.use_case;

import static io.gravitee.apim.core.federated_subscription_status.use_case.HandleStatusReportUseCaseTest.confirmed;
import static org.assertj.core.api.Assertions.assertThat;

import inmemory.FederatedSubscriptionStatusCrudServiceInMemory;
import inmemory.SubscriptionCrudServiceInMemory;
import io.gravitee.apim.core.federated_subscription_status.domain_service.ClosedByProviderAccessDomainService.Deletion;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.common.utils.TimeProvider;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ListAccessDeletionsUseCaseTest {

    private static final Instant NOW = Instant.parse("2026-12-14T10:00:00Z");
    private static final String INTEGRATION_ID = "integration-id";

    private final FederatedSubscriptionStatusCrudServiceInMemory statusCrudService = new FederatedSubscriptionStatusCrudServiceInMemory();
    private final SubscriptionCrudServiceInMemory subscriptionCrudService = new SubscriptionCrudServiceInMemory();
    private final ListAccessDeletionsUseCase useCase = new ListAccessDeletionsUseCase(statusCrudService, subscriptionCrudService);

    @BeforeEach
    void setUp() {
        TimeProvider.overrideClock(Clock.fixed(NOW, ZoneId.of("UTC")));
    }

    @AfterEach
    void tearDown() {
        TimeProvider.overrideClock(Clock.systemDefaultZone());
        statusCrudService.reset();
        subscriptionCrudService.reset();
    }

    @Test
    void should_list_a_released_access_with_the_ids_recorded_and_record_it_as_listed() {
        givenSubscription("subscription-1", SubscriptionEntity.Status.CLOSED);
        givenStatus(released("subscription-1"));

        var deletions = list();

        assertThat(deletions).containsExactly(new Deletion("registration-1", "access-request-1", "org-1", "subscription-1"));
        var status = statusCrudService.findBySubscriptionId("subscription-1").orElseThrow();
        assertThat(status.deletionState()).isEqualTo(FederatedSubscriptionStatus.DeletionState.LISTED);
        assertThat(status.deletionListedAt()).isEqualTo(Date.from(NOW));
        assertThat(list()).isEmpty();
    }

    @Test
    void should_never_list_the_access_of_a_subscription_not_closed() {
        givenSubscription("accepted", SubscriptionEntity.Status.ACCEPTED);
        givenSubscription("paused", SubscriptionEntity.Status.PAUSED);
        givenStatus(released("accepted"));
        givenStatus(released("paused"));
        givenStatus(released("deleted"));

        assertThat(list()).isEmpty();
        assertThat(statusCrudService.findBySubscriptionId("accepted").orElseThrow().deletionState()).isEqualTo(
            FederatedSubscriptionStatus.DeletionState.PENDING
        );
    }

    @Test
    void should_not_list_an_access_not_released_or_of_another_integration() {
        givenSubscription("watched", SubscriptionEntity.Status.CLOSED);
        givenSubscription("other", SubscriptionEntity.Status.CLOSED);
        givenStatus(released("watched").toBuilder().releasedAt(null).build());
        givenStatus(released("other").toBuilder().integrationId("other-integration").build());

        assertThat(list()).isEmpty();
    }

    @Test
    void should_list_again_a_deletion_skipped_after_five_minutes_and_one_unanswered_after_fifteen() {
        givenSubscription("skipped", SubscriptionEntity.Status.CLOSED);
        givenSubscription("unanswered", SubscriptionEntity.Status.CLOSED);
        givenStatus(
            released("skipped")
                .deletionListed(Date.from(NOW.minus(Duration.ofMinutes(6))))
                .deletionAnswered(FederatedSubscriptionStatus.DeletionOutcome.SKIPPED, Date.from(NOW))
        );
        givenStatus(released("unanswered").deletionListed(Date.from(NOW.minus(Duration.ofMinutes(14)))));

        assertThat(list()).extracting(Deletion::subscriptionId).containsExactly("skipped");

        TimeProvider.overrideClock(Clock.fixed(NOW.plus(Duration.ofMinutes(2)), ZoneId.of("UTC")));
        assertThat(list()).extracting(Deletion::subscriptionId).containsExactly("unanswered");
    }

    @Test
    void should_list_at_most_one_thousand_deletions() {
        IntStream.range(0, ListAccessDeletionsUseCase.MAX_DELETIONS + 1).forEach(i -> {
            givenSubscription("subscription-" + i, SubscriptionEntity.Status.CLOSED);
            givenStatus(released("subscription-" + i));
        });

        assertThat(list()).hasSize(ListAccessDeletionsUseCase.MAX_DELETIONS);
        assertThat(list()).hasSize(1);
    }

    private List<Deletion> list() {
        return useCase.execute(new ListAccessDeletionsUseCase.Input(INTEGRATION_ID)).deletions();
    }

    private void givenSubscription(String id, SubscriptionEntity.Status status) {
        var subscriptions = new ArrayList<>(subscriptionCrudService.storage());
        subscriptions.add(confirmed(id, "api-1", "access-request-1").toBuilder().status(status).build());
        subscriptionCrudService.initWith(subscriptions);
    }

    private void givenStatus(FederatedSubscriptionStatus status) {
        statusCrudService.create(status);
    }

    private static FederatedSubscriptionStatus released(String subscriptionId) {
        return FederatedSubscriptionStatus.builder()
            .subscriptionId(subscriptionId)
            .integrationId(INTEGRATION_ID)
            .organizationId("org-1")
            .status(FederatedSubscriptionStatus.Status.REVOKED)
            .closedByProvider(FederatedSubscriptionStatus.Status.REVOKED)
            .build()
            .release(Date.from(NOW.minusSeconds(60)));
    }
}
