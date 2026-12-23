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
package io.gravitee.apim.core.federated_subscription_status.domain_service;

import static org.assertj.core.api.Assertions.assertThat;

import fixtures.core.model.IntegrationFixture;
import fixtures.core.model.PlanFixtures;
import fixtures.core.model.SubscriptionFixtures;
import inmemory.ApiCrudServiceInMemory;
import inmemory.FederatedSubscriptionStatusCrudServiceInMemory;
import inmemory.IntegrationCrudServiceInMemory;
import inmemory.PlanCrudServiceInMemory;
import inmemory.SubscriptionCrudServiceInMemory;
import inmemory.SubscriptionQueryServiceInMemory;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.subscription.model.DeletionWarning;
import io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.definition.model.v4.plan.PlanSecurity;
import io.gravitee.rest.api.model.context.OriginContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class DeletionWarningDomainServiceTest {

    private static final String APPLICATION_ID = "application-id";
    private static final String ORGANIZATION = "solace-org";
    private static final IntegrationAgentState.Broker VPN_A = broker("ms-a", "vpn-a");
    private static final IntegrationAgentState.Broker VPN_B = broker("ms-b", "vpn-b");
    private static final IntegrationAgentState.Broker VPN_C = broker("ms-c", "vpn-c");

    private final SubscriptionCrudServiceInMemory subscriptionCrudService = new SubscriptionCrudServiceInMemory();
    private final PlanCrudServiceInMemory planCrudService = new PlanCrudServiceInMemory();
    private final ApiCrudServiceInMemory apiCrudService = new ApiCrudServiceInMemory();
    private final IntegrationCrudServiceInMemory integrationCrudService = new IntegrationCrudServiceInMemory();
    private final FederatedSubscriptionStatusCrudServiceInMemory statusCrudService = new FederatedSubscriptionStatusCrudServiceInMemory();

    private final DeletionWarningDomainService service = new DeletionWarningDomainService(
        subscriptionCrudService,
        new SubscriptionQueryServiceInMemory(subscriptionCrudService, planCrudService),
        apiCrudService,
        integrationCrudService,
        planCrudService,
        statusCrudService
    );

    @BeforeEach
    void setUp() {
        planCrudService.initWith(
            List.of(
                mtlsPlan("plan-1", "api-1", "product-1"),
                mtlsPlan("plan-2", "api-2", "product-2"),
                mtlsPlan("plan-3", "api-3", "product-3"),
                mtlsPlan("plan-4", "api-1", "product-4")
            )
        );
        givenApi("api-1", "integration-1");
        givenApi("api-2", "integration-2");
        givenApi("api-3", "integration-3");
        integrationCrudService.initWith(
            List.of(
                integration("integration-1", ORGANIZATION, Map.of("product-1", List.of(VPN_A, VPN_B), "product-4", List.of(VPN_C))),
                integration("integration-2", ORGANIZATION, Map.of("product-2", List.of(VPN_A))),
                integration("integration-3", "another-org", Map.of("product-3", List.of(VPN_A)))
            )
        );
    }

    @AfterEach
    void tearDown() {
        subscriptionCrudService.reset();
        planCrudService.reset();
        apiCrudService.reset();
        integrationCrudService.reset();
        statusCrudService.reset();
    }

    @Test
    void should_name_a_message_vpn_only_when_closing_the_last_live_access_request_of_the_application_there() {
        var first = givenSubscription("sub-1", "plan-1", "api-1");
        var second = givenSubscription("sub-2", "plan-2", "api-2");

        assertThat(service.of(first).messageVpns()).containsExactly("vpn-b");

        subscriptionCrudService.update(first.close());

        assertThat(service.of(second).messageVpns()).containsExactly("vpn-a");
    }

    @Test
    void should_name_only_the_message_vpns_of_the_product_of_the_plan_of_the_subscription() {
        var onFirstProduct = givenSubscription("sub-1", "plan-1", "api-1");
        var onSecondProduct = givenSubscription("sub-4", "plan-4", "api-1");

        assertThat(service.of(onFirstProduct).messageVpns()).containsExactly("vpn-a", "vpn-b");
        assertThat(service.of(onSecondProduct).messageVpns()).containsExactly("vpn-c");
    }

    @Test
    void should_count_only_the_access_requests_on_the_same_solace_organization() {
        var ending = givenSubscription("sub-1", "plan-2", "api-2");
        givenSubscription("sub-3", "plan-3", "api-3");

        assertThat(service.of(ending).messageVpns()).containsExactly("vpn-a");
    }

    @Test
    void should_not_count_a_remaining_access_request_solace_reports_revoked_rejected_in_error_or_not_found() {
        var ending = givenSubscription("sub-1", "plan-2", "api-2");
        givenSubscription("sub-2", "plan-1", "api-1");

        for (var status : List.of(
            FederatedSubscriptionStatus.Status.REVOKED,
            FederatedSubscriptionStatus.Status.ERROR,
            FederatedSubscriptionStatus.Status.NOT_FOUND,
            FederatedSubscriptionStatus.Status.REJECTED
        )) {
            statusCrudService.reset();
            statusCrudService.initWith(List.of(FederatedSubscriptionStatus.builder().subscriptionId("sub-2").status(status).build()));

            assertThat(service.of(ending).messageVpns()).as(status.name()).containsExactly("vpn-a");
        }
    }

    @Test
    void should_count_a_remaining_access_request_solace_reports_granted() {
        var ending = givenSubscription("sub-1", "plan-2", "api-2");
        givenSubscription("sub-2", "plan-1", "api-1");
        statusCrudService.initWith(
            List.of(
                FederatedSubscriptionStatus.builder().subscriptionId("sub-2").status(FederatedSubscriptionStatus.Status.GRANTED).build()
            )
        );

        var warning = service.of(ending);

        assertThat(warning.present()).isFalse();
        assertThat(warning.message()).isNull();
    }

    @Test
    void should_count_a_remaining_paused_access_request() {
        var ending = givenSubscription("sub-1", "plan-2", "api-2");
        var paused = givenSubscription("sub-2", "plan-1", "api-1");
        subscriptionCrudService.update(paused.toBuilder().status(SubscriptionEntity.Status.PAUSED).build());

        assertThat(service.of(ending).present()).isFalse();
    }

    @Test
    void should_not_count_a_remaining_access_request_whose_close_is_requested() {
        var ending = givenSubscription("sub-1", "plan-2", "api-2");
        var remaining = givenSubscription("sub-2", "plan-1", "api-1");
        subscriptionCrudService.update(
            FederatedSubscriptionMetadata.with(remaining, Map.of(FederatedSubscriptionMetadata.CLOSE_REQUESTED_AT, "1"))
        );

        assertThat(service.of(ending).messageVpns()).containsExactly("vpn-a");
    }

    @Test
    void should_not_count_a_subscription_closed_in_gravitee_only_or_pending() {
        var ending = givenSubscription("sub-1", "plan-2", "api-2");
        var closedInGraviteeOnly = givenSubscription("sub-2", "plan-1", "api-1");
        subscriptionCrudService.update(
            FederatedSubscriptionMetadata.with(
                closedInGraviteeOnly,
                Map.of(FederatedSubscriptionMetadata.CLOSED_IN_GRAVITEE_ONLY, "true")
            ).close()
        );
        store(closedInGraviteeOnly.toBuilder().id("sub-3").status(SubscriptionEntity.Status.PENDING).build());

        assertThat(service.of(ending).messageVpns()).containsExactly("vpn-a");
    }

    @Test
    void should_ignore_a_remaining_mtls_subscription_that_is_not_federated() {
        var ending = givenSubscription("sub-1", "plan-2", "api-2");
        apiCrudService.create(Api.builder().id("api-http").name("api-http").originContext(new OriginContext.Management()).build());
        var httpMtlsPlan = PlanFixtures.HttpV4.anMtlsPlan();
        planCrudService.create(
            httpMtlsPlan
                .toBuilder()
                .id("plan-http")
                .referenceId("api-http")
                .apiId("api-http")
                .planDefinitionHttpV4(
                    httpMtlsPlan
                        .getPlanDefinitionHttpV4()
                        .toBuilder()
                        .id("plan-http")
                        .security(PlanSecurity.builder().type("MTLS").build())
                        .build()
                )
                .build()
        );
        store(
            SubscriptionFixtures.aSubscription()
                .toBuilder()
                .id("sub-http")
                .planId("plan-http")
                .apiId("api-http")
                .referenceId("api-http")
                .applicationId(APPLICATION_ID)
                .federatedMtlsCommonName(null)
                .status(SubscriptionEntity.Status.ACCEPTED)
                .build()
        );

        var warning = service.of(ending);

        assertThat(warning.messageVpns()).containsExactly("vpn-a");
        assertThat(warning.computed()).isTrue();
    }

    @Test
    void should_not_name_a_broker_gravitee_does_not_resolve() {
        integrationCrudService.reset();
        integrationCrudService.initWith(
            List.of(
                integration(
                    "integration-2",
                    ORGANIZATION,
                    Map.of("product-2", List.of(VPN_A, new IntegrationAgentState.Broker("ms-c", null, null, null, null, null, null)))
                )
            )
        );
        var ending = givenSubscription("sub-1", "plan-2", "api-2");

        var warning = service.of(ending);

        assertThat(warning.messageVpns()).containsExactly("vpn-a");
        assertThat(warning.message()).isEqualTo(
            "Solace may delete the broker username equal to the application's certificate CN on Message VPN vpn-a, where " +
                "Gravitee knows of no other access request of the application. Brokers Gravitee does not resolve are not named."
        );
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    void should_warn_on_nothing_for_a_subscription_without_a_common_name(String commonName) {
        var ending = givenSubscription("sub-1", "plan-2", "api-2").toBuilder().federatedMtlsCommonName(commonName).build();

        assertThat(service.of(ending)).isEqualTo(DeletionWarning.NONE);
    }

    @Test
    void should_say_the_message_vpns_could_not_be_computed_when_reading_the_records_fails() {
        var ending = givenSubscription("sub-1", "plan-2", "api-2");
        apiCrudService.reset();

        var warning = service.of(ending);

        assertThat(warning.computed()).isFalse();
        assertThat(warning.message()).isEqualTo(
            "Solace may delete the broker username equal to the application's certificate CN: Gravitee could not compute on which " +
                "Message VPNs."
        );
    }

    @Test
    void should_read_the_warning_of_a_subscription_by_its_id() {
        givenSubscription("sub-1", "plan-2", "api-2");

        assertThat(service.of("sub-1").messageVpns()).containsExactly("vpn-a");
    }

    private SubscriptionEntity givenSubscription(String id, String planId, String apiId) {
        var subscription = SubscriptionFixtures.aSubscription()
            .toBuilder()
            .id(id)
            .planId(planId)
            .apiId(apiId)
            .referenceId(apiId)
            .applicationId(APPLICATION_ID)
            .federatedMtlsCommonName("client.example.com")
            .status(SubscriptionEntity.Status.ACCEPTED)
            .build();
        store(subscription);
        return subscription;
    }

    private void store(SubscriptionEntity subscription) {
        var stored = new ArrayList<>(subscriptionCrudService.storage());
        stored.add(subscription);
        subscriptionCrudService.initWith(stored);
    }

    private void givenApi(String apiId, String integrationId) {
        apiCrudService.create(Api.builder().id(apiId).name(apiId).originContext(new OriginContext.Integration(integrationId)).build());
    }

    private static io.gravitee.apim.core.integration.model.Integration.ApiIntegration integration(
        String id,
        String organization,
        Map<String, List<IntegrationAgentState.Broker>> brokers
    ) {
        return IntegrationFixture.anApiIntegration()
            .withId(id)
            .withAgentState(new IntegrationAgentState(Set.of("mtls"), true, organization, organization, null).withBrokers(brokers));
    }

    private static IntegrationAgentState.Broker broker(String messagingServiceId, String msgVpnName) {
        return new IntegrationAgentState.Broker(
            messagingServiceId,
            "cloud-" + messagingServiceId,
            "EXISTS",
            "DISABLED",
            "REACHABLE",
            null,
            msgVpnName
        );
    }

    private static Plan mtlsPlan(String id, String apiId, String productId) {
        var definition = fixtures.definition.PlanFixtures.aFederatedPlan()
            .toBuilder()
            .id(id)
            .stableId(productId)
            .security(PlanSecurity.builder().type("MTLS").build())
            .build();
        return PlanFixtures.aFederatedPlan().toBuilder().id(id).referenceId(apiId).apiId(apiId).federatedPlanDefinition(definition).build();
    }
}
