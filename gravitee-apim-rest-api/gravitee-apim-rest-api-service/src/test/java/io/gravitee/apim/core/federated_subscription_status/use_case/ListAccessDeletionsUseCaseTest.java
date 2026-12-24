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

import fixtures.core.model.IntegrationFixture;
import inmemory.ApiCrudServiceInMemory;
import inmemory.FederatedSubscriptionStatusCrudServiceInMemory;
import inmemory.InMemoryAlternative;
import inmemory.IntegrationCrudServiceInMemory;
import inmemory.PlanCrudServiceInMemory;
import inmemory.SubscriptionCrudServiceInMemory;
import io.gravitee.apim.core.federated_subscription_status.domain_service.ClosedByProviderAccessDomainService.Deletion;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus.DeletionKind;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.infra.domain_service.federated_subscription_status.FederatedAccessPropertiesImpl;
import io.gravitee.common.utils.TimeProvider;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

class ListAccessDeletionsUseCaseTest {

    private static final Instant NOW = Instant.parse("2026-12-14T10:00:00Z");
    private static final String INTEGRATION_ID = "integration-id";
    private static final IntegrationAgentState CONNECTED = new IntegrationAgentState(
        Set.of(IntegrationAgentState.IDENTITY, IntegrationAgentState.MTLS),
        true,
        "org-1",
        "org-1",
        null
    );

    private final FederatedSubscriptionStatusCrudServiceInMemory statusCrudService = new FederatedSubscriptionStatusCrudServiceInMemory();
    private final SubscriptionCrudServiceInMemory subscriptionCrudService = new SubscriptionCrudServiceInMemory();
    private final ApiCrudServiceInMemory apiCrudService = new ApiCrudServiceInMemory();
    private final PlanCrudServiceInMemory planCrudService = new PlanCrudServiceInMemory();
    private final IntegrationCrudServiceInMemory integrationCrudService = new IntegrationCrudServiceInMemory();
    private final ListAccessDeletionsUseCase useCase = new ListAccessDeletionsUseCase(
        statusCrudService,
        subscriptionCrudService,
        integrationCrudService,
        LeftoverFixtures.leftoverAccessDomainService(
            apiCrudService,
            subscriptionCrudService,
            planCrudService,
            statusCrudService,
            new FederatedAccessPropertiesImpl(15, 5, 24, 10)
        )
    );

    @BeforeEach
    void setUp() {
        TimeProvider.overrideClock(Clock.fixed(NOW, ZoneId.of("UTC")));
    }

    @AfterEach
    void tearDown() {
        TimeProvider.overrideClock(Clock.systemDefaultZone());
        Stream.of(statusCrudService, subscriptionCrudService, apiCrudService, planCrudService, integrationCrudService).forEach(
            InMemoryAlternative::reset
        );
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

    @Nested
    class Leftovers {

        @BeforeEach
        void setUp() {
            integrationCrudService.initWith(List.of(IntegrationFixture.anApiIntegration().withAgentState(CONNECTED)));
            apiCrudService.initWith(List.of(HandleStatusReportUseCaseTest.federatedApi(LeftoverFixtures.API_ID, INTEGRATION_ID, "my-env")));
            planCrudService.initWith(List.of(LeftoverFixtures.mtlsPlan()));
        }

        @Test
        void should_list_the_access_request_a_failed_approval_left_and_record_it_as_listed() {
            givenSubscriptions(LeftoverFixtures.failedApproval("failed", NOW.minusSeconds(60)));
            givenStatus(asked("failed", DeletionKind.ACCESS_REQUEST));

            assertThat(list()).containsExactly(new Deletion(LeftoverFixtures.MTLS_REGISTRATION_ID, "failed", "org-sent", "failed"));
            var status = statusCrudService.findBySubscriptionId("failed").orElseThrow();
            assertThat(status.deletionState()).isEqualTo(FederatedSubscriptionStatus.DeletionState.LISTED);
            assertThat(list()).isEmpty();
        }

        @Test
        void should_list_at_most_one_thousand_leftover_deletions() {
            givenSubscriptions(
                IntStream.range(0, ListAccessDeletionsUseCase.MAX_DELETIONS + 1)
                    .mapToObj(i -> LeftoverFixtures.failedApproval("failed-" + i, NOW.minusSeconds(60)))
                    .toArray(SubscriptionEntity[]::new)
            );
            IntStream.range(0, ListAccessDeletionsUseCase.MAX_DELETIONS + 1).forEach(i ->
                givenStatus(asked("failed-" + i, DeletionKind.ACCESS_REQUEST))
            );

            assertThat(list()).hasSize(ListAccessDeletionsUseCase.MAX_DELETIONS);
            assertThat(list()).hasSize(1);
        }

        @Test
        void should_list_the_registration_a_failed_approval_left_while_no_mtls_subscription_of_the_application_is_active() {
            givenSubscriptions(LeftoverFixtures.failedApproval("failed", NOW.minusSeconds(60)));
            givenStatus(asked("failed", DeletionKind.REGISTRATION));

            assertThat(list()).containsExactly(
                new Deletion(DeletionKind.REGISTRATION, LeftoverFixtures.MTLS_REGISTRATION_ID, null, "org-sent", "failed")
            );
        }

        @Test
        void should_list_the_registration_a_failed_approval_left_next_to_closed_subscriptions_that_hold_nothing_there() {
            givenSubscriptions(
                LeftoverFixtures.failedApproval("failed", NOW.minusSeconds(60)),
                LeftoverFixtures.closedMtls("closed", NOW.minusSeconds(120)),
                withMetadata(LeftoverFixtures.closedMtls("elsewhere", NOW.minusSeconds(120)), "gravitee-mtls-app-2", "closedInGraviteeOnly")
            );
            givenStatus(asked("failed", DeletionKind.REGISTRATION));

            assertThat(list()).containsExactly(
                new Deletion(DeletionKind.REGISTRATION, LeftoverFixtures.MTLS_REGISTRATION_ID, null, "org-sent", "failed")
            );
        }

        @Test
        void should_not_list_the_registration_a_failed_approval_left_while_the_access_the_provider_closed_is_watched() {
            givenSubscriptions(
                LeftoverFixtures.failedApproval("failed", NOW.minusSeconds(60)),
                LeftoverFixtures.closedMtls("closed", NOW.minusSeconds(120))
            );
            givenStatus(asked("failed", DeletionKind.REGISTRATION));
            givenStatus(released("closed").toBuilder().releasedAt(null).deletionState(null).deletionKind(null).build());

            assertThat(list()).isEmpty();
        }

        @Test
        void should_not_list_the_registration_while_a_closed_subscription_whose_watch_was_dismissed_may_hold_an_access() {
            var closed = withMetadata(
                LeftoverFixtures.closedMtls("closed", NOW.minusSeconds(120)),
                LeftoverFixtures.MTLS_REGISTRATION_ID,
                "closedInGraviteeOnly"
            );
            closed.getMetadata().put("watchDismissed", "true");
            givenSubscriptions(LeftoverFixtures.failedApproval("failed", NOW.minusSeconds(60)), closed);
            givenStatus(asked("failed", DeletionKind.REGISTRATION));

            assertThat(list()).isEmpty();
        }

        @ParameterizedTest
        @ValueSource(strings = { "closedInGraviteeOnly", "closedWithOldAgent", "closeRequestedAt" })
        void should_not_list_the_registration_a_failed_approval_left_while_a_closed_subscription_may_hold_an_access_there(String mark) {
            givenSubscriptions(
                LeftoverFixtures.failedApproval("failed", NOW.minusSeconds(60)),
                withMetadata(LeftoverFixtures.closedMtls("closed", NOW.minusSeconds(120)), LeftoverFixtures.MTLS_REGISTRATION_ID, mark)
            );
            givenStatus(asked("failed", DeletionKind.REGISTRATION));

            assertThat(list()).isEmpty();
        }

        @ParameterizedTest
        @ValueSource(strings = { "closedInGraviteeOnly", "closedWithOldAgent" })
        void should_list_the_registration_once_the_access_of_the_closed_subscription_is_confirmed_gone(String mark) {
            var closed = withMetadata(
                LeftoverFixtures.closedMtls("closed", NOW.minusSeconds(120)),
                LeftoverFixtures.MTLS_REGISTRATION_ID,
                mark
            );
            closed.getMetadata().put("accessConfirmedGone", "true");
            givenSubscriptions(LeftoverFixtures.failedApproval("failed", NOW.minusSeconds(60)), closed);
            givenStatus(asked("failed", DeletionKind.REGISTRATION));

            assertThat(list()).extracting(Deletion::kind).containsExactly(DeletionKind.REGISTRATION);
        }

        @Test
        void should_not_list_the_registration_while_a_deletion_stored_without_kind_is_not_done() {
            givenSubscriptions(LeftoverFixtures.closedMtls("closed", NOW.minusSeconds(60)));
            givenStatus(released("closed").toBuilder().deletionKind(null).build());

            assertThat(list()).extracting(Deletion::kind).containsExactly(DeletionKind.ACCESS_REQUEST);
            assertThat(statusCrudService.findBySubscriptionId("closed").orElseThrow().deletionKind()).isEqualTo(
                DeletionKind.ACCESS_REQUEST
            );
        }

        @ParameterizedTest
        @EnumSource(value = SubscriptionEntity.Status.class, names = { "PENDING", "ACCEPTED", "PAUSED" })
        void should_never_list_the_registration_of_an_application_with_an_active_mtls_subscription(SubscriptionEntity.Status active) {
            givenSubscriptions(
                LeftoverFixtures.failedApproval("failed", NOW.minusSeconds(60)),
                LeftoverFixtures.closedMtls("closed", NOW.minusSeconds(120)),
                LeftoverFixtures.mtlsSubscription("active", active, Map.of())
            );
            givenStatus(asked("failed", DeletionKind.REGISTRATION));

            assertThat(list()).isEmpty();
        }

        @ParameterizedTest
        @EnumSource(value = SubscriptionEntity.Status.class, names = { "PENDING", "ACCEPTED", "PAUSED" })
        void should_never_list_the_orphan_registration_of_an_application_with_an_active_mtls_subscription(
            SubscriptionEntity.Status active
        ) {
            givenSubscriptions(
                LeftoverFixtures.closedMtls("closed", NOW.minusSeconds(120)),
                LeftoverFixtures.mtlsSubscription("active", active, Map.of())
            );

            assertThat(list()).isEmpty();
        }

        @Test
        void should_never_list_a_failed_approval_whose_watch_ended() {
            givenSubscriptions(
                LeftoverFixtures.mtlsSubscription("ended", SubscriptionEntity.Status.REJECTED, Map.of()),
                LeftoverFixtures.mtlsSubscription("accepted", SubscriptionEntity.Status.ACCEPTED, Map.of())
            );
            givenStatus(asked("ended", DeletionKind.ACCESS_REQUEST));
            givenStatus(asked("accepted", DeletionKind.ACCESS_REQUEST));

            assertThat(list()).isEmpty();
            assertThat(statusCrudService.storage())
                .extracting(FederatedSubscriptionStatus::deletionState)
                .containsOnly(FederatedSubscriptionStatus.DeletionState.PENDING);
        }

        @Test
        void should_not_list_a_registration_another_of_its_subscriptions_may_still_hold_an_access_on() {
            var closedByProvider = released("closed-by-provider")
                .toBuilder()
                .releasedAt(null)
                .deletionState(null)
                .deletionKind(null)
                .build();
            for (var sibling : List.of(
                LeftoverFixtures.failedApproval("sibling", NOW.minusSeconds(60)),
                withMetadata(
                    LeftoverFixtures.closedMtls("sibling", NOW.minusSeconds(120)),
                    LeftoverFixtures.MTLS_REGISTRATION_ID,
                    "closedInGraviteeOnly"
                ),
                withMetadata(
                    LeftoverFixtures.closedMtls("sibling", NOW.minusSeconds(120)),
                    LeftoverFixtures.MTLS_REGISTRATION_ID,
                    "closeRequestedAt"
                ),
                LeftoverFixtures.closedMtls("closed-by-provider", NOW.minusSeconds(120))
            )) {
                statusCrudService.reset();
                givenSubscriptions(LeftoverFixtures.closedMtls("closed-last", NOW.minusSeconds(60)), sibling);
                givenStatus(closedByProvider);

                assertThat(list()).as(sibling.getId()).isEmpty();
            }
        }

        @Test
        void should_list_once_the_registration_of_the_last_closed_mtls_subscription_of_an_application() {
            givenSubscriptions(
                LeftoverFixtures.closedMtls("closed-first", NOW.minusSeconds(120)),
                LeftoverFixtures.closedMtls("closed-last", NOW.minusSeconds(60))
            );

            assertThat(list()).containsExactly(
                new Deletion(DeletionKind.REGISTRATION, LeftoverFixtures.MTLS_REGISTRATION_ID, null, "org-1", "closed-last")
            );
            var status = statusCrudService.findBySubscriptionId("closed-last").orElseThrow();
            assertThat(status.deletionKind()).isEqualTo(DeletionKind.REGISTRATION);
            assertThat(status.deletionState()).isEqualTo(FederatedSubscriptionStatus.DeletionState.LISTED);
            assertThat(list()).isEmpty();

            statusCrudService.update(status.deletionAnswered(FederatedSubscriptionStatus.DeletionOutcome.DELETED, Date.from(NOW)));
            TimeProvider.overrideClock(Clock.fixed(NOW.plus(Duration.ofHours(1)), ZoneId.of("UTC")));
            assertThat(list()).isEmpty();
        }

        @Test
        void should_list_the_registration_once_the_access_the_provider_closed_is_deleted() {
            givenSubscriptions(LeftoverFixtures.closedMtls("closed", NOW.minusSeconds(60)));
            givenStatus(released("closed"));

            assertThat(list()).extracting(Deletion::kind).containsExactly(DeletionKind.ACCESS_REQUEST);

            var status = statusCrudService.findBySubscriptionId("closed").orElseThrow();
            statusCrudService.update(status.deletionAnswered(FederatedSubscriptionStatus.DeletionOutcome.DELETED, Date.from(NOW)));
            var registrationDeletion = new Deletion(
                DeletionKind.REGISTRATION,
                LeftoverFixtures.MTLS_REGISTRATION_ID,
                null,
                "org-1",
                "closed"
            );
            assertThat(list()).containsExactly(registrationDeletion);

            TimeProvider.overrideClock(Clock.fixed(NOW.plus(Duration.ofHours(1)), ZoneId.of("UTC")));
            assertThat(list()).containsExactly(registrationDeletion);
        }

        @Test
        void should_not_list_a_registration_whose_access_may_still_be_held() {
            givenSubscriptions(
                LeftoverFixtures.closedMtls("watched", NOW.minusSeconds(60)),
                withMetadata(
                    LeftoverFixtures.closedMtls("gravitee-only", NOW.minusSeconds(60)),
                    "gravitee-mtls-app-2",
                    "closedInGraviteeOnly"
                ),
                withMetadata(LeftoverFixtures.closedMtls("old-agent", NOW.minusSeconds(60)), "gravitee-mtls-app-3", "closedWithOldAgent"),
                withMetadata(LeftoverFixtures.closedMtls("oauth", NOW.minusSeconds(60)), "registration-oauth", null)
            );
            givenStatus(released("watched").toBuilder().releasedAt(null).deletionState(null).deletionKind(null).build());

            assertThat(list()).isEmpty();
        }

        @Test
        void should_list_the_registration_in_the_organization_the_released_access_was_read_in() {
            givenSubscriptions(LeftoverFixtures.closedMtls("closed", NOW.minusSeconds(60)));
            givenStatus(
                released("closed")
                    .toBuilder()
                    .organizationId("org-read")
                    .build()
                    .deletionAnswered(FederatedSubscriptionStatus.DeletionOutcome.DELETED, Date.from(NOW))
            );

            assertThat(list()).containsExactly(
                new Deletion(DeletionKind.REGISTRATION, LeftoverFixtures.MTLS_REGISTRATION_ID, null, "org-read", "closed")
            );
        }

        @Test
        void should_never_list_a_confirmed_client_that_only_carries_the_registration_prefix() {
            var closed = LeftoverFixtures.closedMtls("legacy", NOW.minusSeconds(60));
            var metadata = new HashMap<>(closed.getMetadata());
            metadata.put("registrationId", "gravitee-mtls-legacy-client");
            givenSubscriptions(closed.toBuilder().metadata(metadata).build());

            assertThat(list()).isEmpty();
        }

        private SubscriptionEntity withMetadata(SubscriptionEntity subscription, String registrationId, String mark) {
            var metadata = new HashMap<>(subscription.getMetadata());
            metadata.put("registrationId", registrationId);
            if (mark != null) {
                metadata.put(mark, "true");
            }
            var applicationId = registrationId.startsWith("gravitee-mtls-")
                ? registrationId.substring("gravitee-mtls-".length())
                : registrationId;
            return subscription.toBuilder().applicationId(applicationId).metadata(metadata).build();
        }

        private void givenSubscriptions(SubscriptionEntity... subscriptions) {
            subscriptionCrudService.initWith(List.of(subscriptions));
        }

        private FederatedSubscriptionStatus asked(String subscriptionId, DeletionKind kind) {
            return FederatedSubscriptionStatus.builder()
                .subscriptionId(subscriptionId)
                .integrationId(INTEGRATION_ID)
                .organizationId("org-sent")
                .build()
                .deletionAsked(kind, Date.from(NOW));
        }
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
