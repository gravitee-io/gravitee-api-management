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
import static io.gravitee.apim.core.federated_subscription_status.use_case.HandleStatusReportUseCaseTest.federatedApi;
import static org.assertj.core.api.Assertions.assertThat;

import fixtures.core.model.IntegrationFixture;
import inmemory.ApiQueryServiceInMemory;
import inmemory.FederatedSubscriptionStatusCrudServiceInMemory;
import inmemory.InMemoryAlternative;
import inmemory.IntegrationAgentInMemory;
import inmemory.IntegrationCrudServiceInMemory;
import inmemory.SubscriptionCrudServiceInMemory;
import inmemory.SubscriptionQueryServiceInMemory;
import io.gravitee.apim.core.federated_subscription_status.domain_service.WatchedAccessDomainService;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import io.gravitee.apim.core.federated_subscription_status.use_case.SendWatchedListUseCase.Input;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.apim.core.integration.model.WatchedEntry;
import io.gravitee.apim.core.integration.service_provider.IntegrationAgent.WatchResult;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SendWatchedListUseCaseTest {

    private static final String INTEGRATION_ID = "integration-id";
    private static final IntegrationAgentState CONNECTED = new IntegrationAgentState(
        Set.of(IntegrationAgentState.IDENTITY),
        true,
        "org-1",
        "org-1",
        null
    );
    private static final WatchedEntry ENTRY_1 = new WatchedEntry("subscription-1", "registration-1", "access-request-1", true, false);

    private final IntegrationCrudServiceInMemory integrationCrudService = new IntegrationCrudServiceInMemory();
    private final ApiQueryServiceInMemory apiQueryService = new ApiQueryServiceInMemory();
    private final SubscriptionQueryServiceInMemory subscriptionQueryService = new SubscriptionQueryServiceInMemory();
    private final IntegrationAgentInMemory integrationAgent = new IntegrationAgentInMemory();
    private final SubscriptionCrudServiceInMemory subscriptionCrudService = new SubscriptionCrudServiceInMemory();
    private final FederatedSubscriptionStatusCrudServiceInMemory statusCrudService = new FederatedSubscriptionStatusCrudServiceInMemory();
    private SendWatchedListUseCase useCase = new SendWatchedListUseCase(
        integrationCrudService,
        new WatchedAccessDomainService(apiQueryService, subscriptionQueryService, subscriptionCrudService, statusCrudService),
        integrationAgent
    );

    @BeforeEach
    void setUp() {
        givenAgentState(CONNECTED);
        apiQueryService.initWith(
            List.of(federatedApi("api-1", INTEGRATION_ID, "my-env"), federatedApi("api-2", "other-integration", "my-env"))
        );
        subscriptionQueryService.initWith(
            List.of(
                confirmed("subscription-1", "api-1", "access-request-1"),
                confirmed("subscription-2", "api-1", null).toBuilder().status(SubscriptionEntity.Status.PAUSED).build(),
                confirmed("subscription-3", "api-1", "access-request-3").toBuilder().status(SubscriptionEntity.Status.CLOSED).build(),
                confirmed("subscription-4", "api-1", "access-request-4").toBuilder().status(SubscriptionEntity.Status.PENDING).build(),
                confirmed("subscription-5", "api-1", "access-request-5")
                    .toBuilder()
                    .metadata(java.util.Map.of("registrationId", "r"))
                    .build(),
                confirmed("subscription-6", "api-2", "access-request-6")
            )
        );
    }

    @AfterEach
    void tearDown() {
        Stream.of(
            integrationCrudService,
            apiQueryService,
            subscriptionQueryService,
            integrationAgent,
            subscriptionCrudService,
            statusCrudService
        ).forEach(InMemoryAlternative::reset);
    }

    @Test
    void should_send_the_accepted_and_paused_subscriptions_with_a_confirmed_identity() {
        var output = useCase.execute(new Input(INTEGRATION_ID, null, false)).blockingGet();

        var expected = List.of(ENTRY_1, new WatchedEntry("subscription-2", "registration-1", "subscription-2", true, false));
        assertThat(integrationAgent.watchedLists(INTEGRATION_ID)).containsExactly(expected);
        assertThat(output.result()).isEqualTo(WatchResult.DELIVERED);
        assertThat(output.deliveredHash()).isEqualTo(expected.hashCode());
    }

    @Test
    void should_keep_watching_the_closed_subscriptions_whose_access_the_provider_closed_until_released() {
        subscriptionCrudService.initWith(
            List.of(
                confirmed("subscription-3", "api-1", "access-request-3").toBuilder().status(SubscriptionEntity.Status.CLOSED).build(),
                confirmed("subscription-7", "api-1", "access-request-7").toBuilder().status(SubscriptionEntity.Status.CLOSED).build(),
                confirmed("subscription-8", "api-1", "access-request-8").toBuilder().status(SubscriptionEntity.Status.CLOSED).build(),
                confirmed("subscription-9", "api-1", "access-request-9")
            )
        );
        var closedByProvider = FederatedSubscriptionStatus.builder()
            .integrationId(INTEGRATION_ID)
            .closedByProvider(FederatedSubscriptionStatus.Status.REVOKED)
            .build();
        statusCrudService.create(closedByProvider.toBuilder().subscriptionId("subscription-3").build());
        statusCrudService.create(closedByProvider.toBuilder().subscriptionId("subscription-7").build().release(new Date()));
        statusCrudService.create(
            closedByProvider
                .toBuilder()
                .subscriptionId("subscription-8")
                .deletionState(FederatedSubscriptionStatus.DeletionState.DONE)
                .build()
        );
        statusCrudService.create(closedByProvider.toBuilder().subscriptionId("subscription-9").build());
        statusCrudService.create(closedByProvider.toBuilder().subscriptionId("deleted-subscription").build());
        statusCrudService.create(closedByProvider.toBuilder().subscriptionId("subscription-6").integrationId("other-integration").build());

        useCase.execute(new Input(INTEGRATION_ID, null, false)).blockingGet();

        assertThat(integrationAgent.watchedLists(INTEGRATION_ID).getFirst())
            .extracting(WatchedEntry::subscriptionId)
            .containsExactly("subscription-1", "subscription-2", "subscription-3");
    }

    @Test
    void should_watch_a_failed_approval_by_its_subscription_id_under_the_mtls_registration_of_its_application() {
        subscriptionQueryService.initWith(
            List.of(
                LeftoverFixtures.failedApproval("failed", Instant.parse("2026-12-14T10:00:00Z")),
                LeftoverFixtures.mtlsSubscription("rejected", SubscriptionEntity.Status.REJECTED, Map.of())
            )
        );

        useCase.execute(new Input(INTEGRATION_ID, null, false)).blockingGet();

        assertThat(integrationAgent.watchedLists(INTEGRATION_ID).getFirst()).containsExactly(
            new WatchedEntry("failed", LeftoverFixtures.MTLS_REGISTRATION_ID, "failed", false, false)
        );
    }

    @Test
    void should_record_the_current_client_id_as_an_unconfirmed_identity_and_watch_it() {
        givenAcceptedBeforeUpgrade(beforeUpgrade("old"));

        useCase.execute(new Input(INTEGRATION_ID, null, false)).blockingGet();

        assertThat(subscriptionCrudService.get("old").getMetadata()).containsExactlyInAnyOrderEntriesOf(
            Map.of("a-value", "kept", "registrationId", "client-1", "accessRequestId", "old", "identityConfirmed", "false")
        );
        assertThat(integrationAgent.watchedLists(INTEGRATION_ID).getFirst()).containsExactly(
            new WatchedEntry("old", "client-1", "old", false, false)
        );
    }

    @Test
    void should_record_the_identity_of_a_paused_subscription() {
        givenAcceptedBeforeUpgrade(beforeUpgrade("paused").toBuilder().status(SubscriptionEntity.Status.PAUSED).build());

        useCase.execute(new Input(INTEGRATION_ID, null, false)).blockingGet();

        assertThat(integrationAgent.watchedLists(INTEGRATION_ID).getFirst()).containsExactly(
            new WatchedEntry("paused", "client-1", "paused", false, false)
        );
    }

    @Test
    void should_keep_the_client_id_recorded_first_when_the_client_id_changes() {
        givenAcceptedBeforeUpgrade(beforeUpgrade("old"));
        useCase.execute(new Input(INTEGRATION_ID, null, false)).blockingGet();
        subscriptionCrudService.update(subscriptionCrudService.get("old").toBuilder().clientId("client-2").build());

        useCase.execute(new Input(INTEGRATION_ID, null, false)).blockingGet();

        assertThat(integrationAgent.watchedLists(INTEGRATION_ID).getLast()).containsExactly(
            new WatchedEntry("old", "client-1", "old", false, false)
        );
    }

    @Test
    void should_record_no_identity_while_held() {
        givenAgentState(CONNECTED.organizationRead("org-2"));
        givenAcceptedBeforeUpgrade(beforeUpgrade("old"));

        useCase.execute(new Input(INTEGRATION_ID, null, false)).blockingGet();

        assertThat(subscriptionCrudService.get("old").getMetadata()).containsOnlyKeys("a-value");
    }

    @Test
    void should_record_no_identity_without_client_id_nor_on_an_mtls_or_inactive_subscription() {
        givenAcceptedBeforeUpgrade(
            beforeUpgrade("no-client-id").toBuilder().clientId(null).build(),
            beforeUpgrade("blank-client-id").toBuilder().clientId(" ").build(),
            beforeUpgrade("mtls").toBuilder().federatedMtlsCommonName("a-cn").build(),
            beforeUpgrade("closed").toBuilder().status(SubscriptionEntity.Status.CLOSED).build(),
            beforeUpgrade("pending").toBuilder().status(SubscriptionEntity.Status.PENDING).build()
        );

        useCase.execute(new Input(INTEGRATION_ID, null, false)).blockingGet();

        assertThat(subscriptionCrudService.storage()).allSatisfy(subscription ->
            assertThat(subscription.getMetadata()).containsOnlyKeys("a-value")
        );
        assertThat(integrationAgent.watchedLists(INTEGRATION_ID).getFirst()).isEmpty();
    }

    @Test
    void should_keep_an_identity_confirmed_since_the_subscriptions_were_read() {
        subscriptionQueryService.initWith(List.of(beforeUpgrade("old")));
        subscriptionCrudService.initWith(List.of(confirmed("old", "api-1", "access-request-1")));

        useCase.execute(new Input(INTEGRATION_ID, null, false)).blockingGet();

        assertThat(subscriptionCrudService.get("old").getMetadata())
            .containsEntry("registrationId", "registration-1")
            .containsEntry("identityConfirmed", "true");
    }

    @Test
    void should_send_the_list_ordered_by_subscription() {
        subscriptionQueryService.initWith(
            List.of(confirmed("subscription-b", "api-1", "access-request-b"), confirmed("subscription-a", "api-1", "access-request-a"))
        );

        useCase.execute(new Input(INTEGRATION_ID, null, false)).blockingGet();

        assertThat(integrationAgent.watchedLists(INTEGRATION_ID).getFirst())
            .extracting(WatchedEntry::subscriptionId)
            .containsExactly("subscription-a", "subscription-b");
    }

    @Test
    void should_send_nothing_when_the_list_delivered_is_unchanged() {
        var first = useCase.execute(new Input(INTEGRATION_ID, null, false)).blockingGet();

        var second = useCase.execute(new Input(INTEGRATION_ID, first.deliveredHash(), false)).blockingGet();

        assertThat(integrationAgent.watchedLists(INTEGRATION_ID)).hasSize(1);
        assertThat(second.result()).isNull();
        assertThat(second.deliveredHash()).isEqualTo(first.deliveredHash());
    }

    @Test
    void should_send_an_empty_list_while_held() {
        givenAgentState(CONNECTED.organizationRead("org-2"));

        useCase.execute(new Input(INTEGRATION_ID, 42, false)).blockingGet();

        assertThat(integrationAgent.watchedLists(INTEGRATION_ID)).containsExactly(List.of());
    }

    @Test
    void should_send_nothing_to_an_agent_that_does_not_report_its_identity() {
        givenAgentState(new IntegrationAgentState(Set.of(), false, null, null, null));

        var output = useCase.execute(new Input(INTEGRATION_ID, null, false)).blockingGet();

        assertThat(integrationAgent.watchedLists(INTEGRATION_ID)).isEmpty();
        assertThat(output.result()).isNull();
    }

    @Test
    void should_send_nothing_for_an_unknown_integration() {
        var output = useCase.execute(new Input("unknown", null, false)).blockingGet();

        assertThat(output.result()).isNull();
        assertThat(integrationAgent.watchedLists("unknown")).isEmpty();
    }

    @Test
    void should_show_that_the_agent_does_not_support_the_status_sync() {
        integrationAgent.watchResults(WatchResult.NOT_SUPPORTED);

        var output = useCase.execute(new Input(INTEGRATION_ID, null, false)).blockingGet();

        assertThat(output.deliveredHash()).isNull();
        assertThat(agentState().statusSyncFailure()).isEqualTo(IntegrationAgentState.STATUS_SYNC_NOT_SUPPORTED_MESSAGE);
    }

    @Test
    void should_show_nothing_on_a_failed_attempt_that_is_retried() {
        integrationAgent.watchResults(WatchResult.FAILED);

        var output = useCase.execute(new Input(INTEGRATION_ID, null, false)).blockingGet();

        assertThat(output.result()).isEqualTo(WatchResult.FAILED);
        assertThat(agentState().statusSyncFailure()).isNull();
    }

    @Test
    void should_show_that_the_list_was_not_delivered_after_the_last_attempt() {
        integrationAgent.watchResults(WatchResult.FAILED);

        useCase.execute(new Input(INTEGRATION_ID, null, true)).blockingGet();

        assertThat(agentState().statusSyncFailure()).isEqualTo(IntegrationAgentState.WATCH_NOT_DELIVERED_MESSAGE);
    }

    @Test
    void should_clear_a_failure_once_a_list_is_delivered() {
        givenAgentState(CONNECTED.withStatusSyncFailure(IntegrationAgentState.WATCH_NOT_DELIVERED_MESSAGE));

        useCase.execute(new Input(INTEGRATION_ID, null, false)).blockingGet();

        assertThat(agentState().statusSyncFailure()).isNull();
    }

    @Test
    void should_watch_a_close_made_with_an_old_agent_by_its_subscription_id() {
        givenAcceptedBeforeUpgrade(
            closed("old-agent", Map.of("closedWithOldAgent", "true", "closedWithOldAgentClientId", "client-0")),
            closed("no-client-id", Map.of("closedWithOldAgent", "true"))
        );

        useCase.execute(new Input(INTEGRATION_ID, null, false)).blockingGet();

        assertThat(integrationAgent.watchedLists(INTEGRATION_ID).getFirst()).containsExactly(
            new WatchedEntry("no-client-id", null, "no-client-id", false, true),
            new WatchedEntry("old-agent", "client-0", "old-agent", false, true)
        );
    }

    @Test
    void should_watch_a_close_in_gravitee_only_by_its_recorded_identity() {
        givenAcceptedBeforeUpgrade(
            closed(
                "gravitee-only",
                Map.of(
                    "closedInGraviteeOnly",
                    "true",
                    "registrationId",
                    "registration-1",
                    "accessRequestId",
                    "access-request-1",
                    "identityConfirmed",
                    "true"
                )
            )
        );

        useCase.execute(new Input(INTEGRATION_ID, null, false)).blockingGet();

        assertThat(integrationAgent.watchedLists(INTEGRATION_ID).getFirst()).containsExactly(
            new WatchedEntry("gravitee-only", "registration-1", "access-request-1", true, true)
        );
    }

    @Test
    void should_not_watch_a_close_confirmed_gone_nor_a_subscription_not_closed() {
        givenAcceptedBeforeUpgrade(
            closed("gone", Map.of("closedWithOldAgent", "true", "accessConfirmedGone", "true")),
            closed("rejected", Map.of("closedInGraviteeOnly", "true")).toBuilder().status(SubscriptionEntity.Status.REJECTED).build()
        );

        useCase.execute(new Input(INTEGRATION_ID, null, false)).blockingGet();

        assertThat(integrationAgent.watchedLists(INTEGRATION_ID).getFirst()).isEmpty();
    }

    @Test
    void should_not_watch_a_close_whose_watch_was_dismissed() {
        givenAcceptedBeforeUpgrade(
            closed("in-gravitee-only", Map.of("closedInGraviteeOnly", "true", "watchDismissed", "true")),
            closed("old-agent", Map.of("closedWithOldAgent", "true", "watchDismissed", "true"))
        );

        useCase.execute(new Input(INTEGRATION_ID, null, false)).blockingGet();

        assertThat(integrationAgent.watchedLists(INTEGRATION_ID).getFirst()).isEmpty();
    }

    private static SubscriptionEntity closed(String id, Map<String, String> metadata) {
        return beforeUpgrade(id).toBuilder().status(SubscriptionEntity.Status.CLOSED).metadata(metadata).build();
    }

    private void givenAcceptedBeforeUpgrade(SubscriptionEntity... subscriptions) {
        subscriptionCrudService.initWith(List.of(subscriptions));
        // The same store behind both services, as in production.
        useCase = new SendWatchedListUseCase(
            integrationCrudService,
            new WatchedAccessDomainService(
                apiQueryService,
                new SubscriptionQueryServiceInMemory(subscriptionCrudService),
                subscriptionCrudService,
                statusCrudService
            ),
            integrationAgent
        );
    }

    private static SubscriptionEntity beforeUpgrade(String id) {
        return confirmed(id, "api-1", null).toBuilder().clientId("client-1").metadata(Map.of("a-value", "kept")).build();
    }

    private void givenAgentState(IntegrationAgentState state) {
        integrationCrudService.initWith(List.of(IntegrationFixture.anApiIntegration().withAgentState(state)));
    }

    private IntegrationAgentState agentState() {
        return integrationCrudService.findApiIntegrationById(INTEGRATION_ID).orElseThrow().agentState();
    }
}
