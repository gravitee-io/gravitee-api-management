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
package io.gravitee.apim.core.integration.domain_service;

import static org.assertj.core.api.Assertions.assertThat;

import fixtures.core.model.IntegrationFixture;
import fixtures.core.model.PlanFixtures;
import fixtures.core.model.SubscriptionFixtures;
import inmemory.ApiCrudServiceInMemory;
import inmemory.IntegrationCrudServiceInMemory;
import inmemory.PlanCrudServiceInMemory;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.infra.adapter.GraviteeJacksonMapper;
import io.gravitee.definition.model.federation.FederatedPlan;
import io.gravitee.definition.model.v4.plan.PlanSecurity;
import io.gravitee.rest.api.model.context.OriginContext;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CertificateOnlyAccessDomainServiceTest {

    private static final String API_ID = "my-api";
    private static final String INTEGRATION_ID = "integration-id";
    private static final String PRODUCT_ID = "product-1";
    private static final String MTLS_PLAN = "federated-mtls";
    private static final String OAUTH_PLAN = "federated-oauth";
    private static final IntegrationAgentState.Broker DISABLED = new IntegrationAgentState.Broker(
        "ms-1",
        "cloud-1",
        "EXISTS",
        "DISABLED",
        "REACHABLE",
        null,
        null
    );
    private static final IntegrationAgentState.Broker ENABLED = new IntegrationAgentState.Broker(
        "ms-1",
        "cloud-1",
        "EXISTS",
        "ENABLED",
        "REACHABLE",
        null,
        null
    );

    private final PlanCrudServiceInMemory planCrudService = new PlanCrudServiceInMemory();
    private final ApiCrudServiceInMemory apiCrudService = new ApiCrudServiceInMemory();
    private final IntegrationCrudServiceInMemory integrationCrudService = new IntegrationCrudServiceInMemory();

    private final CertificateOnlyAccessDomainService service = new CertificateOnlyAccessDomainService(
        planCrudService,
        apiCrudService,
        integrationCrudService
    );

    @BeforeEach
    void setUp() {
        planCrudService.initWith(List.of(federatedPlan(MTLS_PLAN, "mtls"), federatedPlan(OAUTH_PLAN, "oauth2")));
        apiCrudService.initWith(
            List.of(Api.builder().id(API_ID).name("Orders").originContext(new OriginContext.Integration(INTEGRATION_ID)).build())
        );
    }

    @AfterEach
    void tearDown() {
        planCrudService.reset();
        apiCrudService.reset();
        integrationCrudService.reset();
    }

    @Test
    void should_let_an_mtls_plan_through_when_its_product_broker_has_basic_auth_disabled() {
        givenBrokers(Map.of(PRODUCT_ID, List.of(DISABLED)));

        assertThat(service.holdReason(MTLS_PLAN)).isEmpty();
        assertThat(service.holdReason(SubscriptionFixtures.aSubscription(), planCrudService.getById(MTLS_PLAN))).isEmpty();
    }

    @Test
    void should_hold_an_mtls_plan_when_its_product_broker_has_basic_auth_enabled() {
        givenBrokers(Map.of(PRODUCT_ID, List.of(ENABLED)));

        assertThat(service.holdReason(MTLS_PLAN)).contains(
            "certificate-only access is not confirmed: Certificate-only not enforced: basic authentication enabled on Message VPN ms-1"
        );
        assertThat(service.holdReason(SubscriptionFixtures.aSubscription(), planCrudService.getById(MTLS_PLAN))).isPresent();
    }

    @Test
    void should_hold_an_mtls_plan_when_one_broker_of_its_product_has_basic_auth_enabled() {
        var second = new IntegrationAgentState.Broker("ms-2", "cloud-2", "EXISTS", "ENABLED", "REACHABLE", null, null);
        givenBrokers(Map.of(PRODUCT_ID, List.of(DISABLED, second)));

        assertThat(service.holdReason(MTLS_PLAN)).contains(
            "certificate-only access is not confirmed: Certificate-only not enforced: basic authentication enabled on Message VPN ms-2"
        );
    }

    @Test
    void should_mark_only_an_mtls_plan_whose_product_has_a_broker_gravitee_does_not_check() {
        var unresolved = new IntegrationAgentState.Broker("ms-2", null, null, null, null, null, null);
        givenBrokers(Map.of(PRODUCT_ID, List.of(ENABLED, unresolved)));

        assertThat(service.notCheckedOnAllBrokers(MTLS_PLAN)).contains("Gravitee does not check certificate-only access on all brokers");
        assertThat(service.notCheckedOnAllBrokers(OAUTH_PLAN)).isEmpty();

        givenBrokers(Map.of(PRODUCT_ID, List.of(ENABLED)));

        assertThat(service.notCheckedOnAllBrokers(MTLS_PLAN)).isEmpty();
    }

    @Test
    void should_let_an_mtls_plan_through_when_its_unresolved_broker_is_declared_self_hosted() {
        var unresolved = new IntegrationAgentState.Broker("ms-onprem", null, null, null, null, null, null);
        integrationCrudService.initWith(
            List.of(
                IntegrationFixture.anApiIntegration()
                    .withId(INTEGRATION_ID)
                    .withAgentState(
                        IntegrationAgentState.initial()
                            .withBrokers(Map.of(PRODUCT_ID, List.of(DISABLED, unresolved)))
                            .withSelfHostedDeclaration(
                                new IntegrationAgentState.SelfHostedDeclaration("ms-onprem", "admin", Instant.EPOCH, "accepted", null)
                            )
                    )
            )
        );

        assertThat(service.holdReason(MTLS_PLAN)).isEmpty();
        assertThat(service.notCheckedOnAllBrokers(MTLS_PLAN)).contains("Gravitee does not check certificate-only access on all brokers");
    }

    @Test
    void should_hold_an_mtls_plan_whose_product_the_agent_never_reported() {
        givenBrokers(Map.of("another-product", List.of(DISABLED)));

        assertThat(service.holdReason(MTLS_PLAN)).contains(
            "certificate-only access is not confirmed: Broker of Orders could not be resolved"
        );
    }

    @Test
    void should_hold_an_mtls_plan_before_the_agent_reported_any_broker() {
        integrationCrudService.initWith(List.of(IntegrationFixture.anApiIntegration().withId(INTEGRATION_ID)));

        assertThat(service.holdReason(MTLS_PLAN)).isPresent();
    }

    @Test
    void should_hold_an_mtls_plan_without_stable_id() {
        givenBrokers(Map.of(PRODUCT_ID, List.of(DISABLED)));
        givenMtlsPlanStableId(null);

        assertThat(service.holdReason(MTLS_PLAN)).contains(
            "certificate-only access is not confirmed: Broker of Orders could not be resolved"
        );
    }

    @Test
    void should_hold_an_mtls_plan_with_a_blank_stable_id() {
        givenBrokers(Map.of(" ", List.of(DISABLED)));
        givenMtlsPlanStableId(" ");

        assertThat(service.holdReason(MTLS_PLAN)).isPresent();
    }

    @Test
    void should_list_no_product_for_an_mtls_plan_with_a_blank_stable_id() {
        givenMtlsPlanStableId(" ");

        assertThat(service.openFederatedMtlsProductsOf(apiCrudService.get(API_ID))).isEmpty();
    }

    @Test
    void should_list_no_product_for_a_federated_plan_stored_without_its_definition() {
        planCrudService.update(planCrudService.getById(MTLS_PLAN).toBuilder().federatedPlanDefinition(null).build());

        assertThat(service.openFederatedMtlsProductsOf(apiCrudService.get(API_ID))).isEmpty();
    }

    @Test
    void should_read_the_product_from_the_plan_stable_id_only() {
        // The agent also records the product in the API metadata: a value there that differs from the stable id is ignored.
        givenBrokers(Map.of(PRODUCT_ID, List.of(ENABLED), "product-in-api-metadata", List.of(DISABLED)));

        assertThat(service.holdReason(MTLS_PLAN)).contains(
            "certificate-only access is not confirmed: Certificate-only not enforced: basic authentication enabled on Message VPN ms-1"
        );
    }

    @Test
    void should_hold_an_mtls_plan_ingested_before_plans_carried_a_stable_id_until_ingested_again() throws Exception {
        givenBrokers(Map.of(PRODUCT_ID, List.of(DISABLED)));
        var storedDefinition = GraviteeJacksonMapper.getInstance().readValue(
            """
            {"id":"federated-mtls","providerId":"provider-id","security":{"type":"mtls"},"mode":"STANDARD","status":"PUBLISHED"}
            """,
            FederatedPlan.class
        );
        planCrudService.update(planCrudService.getById(MTLS_PLAN).toBuilder().federatedPlanDefinition(storedDefinition).build());

        assertThat(service.holdReason(MTLS_PLAN)).isPresent();
        assertThat(service.holdReason(SubscriptionFixtures.aSubscription(), planCrudService.getById(MTLS_PLAN))).isPresent();

        var reingested = storedDefinition.update(storedDefinition.toBuilder().stableId(PRODUCT_ID).build());
        planCrudService.update(planCrudService.getById(MTLS_PLAN).toBuilder().federatedPlanDefinition(reingested).build());

        assertThat(service.holdReason(MTLS_PLAN)).isEmpty();
    }

    @Test
    void should_hold_an_mtls_plan_whose_integration_is_gone() {
        assertThat(service.holdReason(MTLS_PLAN)).isPresent();
    }

    @Test
    void should_find_the_api_of_an_ingested_plan_that_records_it_as_its_reference_only() {
        givenBrokers(Map.of(PRODUCT_ID, List.of(DISABLED)));
        planCrudService.update(planCrudService.getById(MTLS_PLAN).toBuilder().apiId(null).build());

        assertThat(service.holdReason(MTLS_PLAN)).isEmpty();
    }

    @Test
    void should_not_hold_an_oauth2_plan_whatever_its_product_brokers() {
        givenBrokers(Map.of(PRODUCT_ID, List.of(ENABLED)));

        assertThat(service.holdReason(OAUTH_PLAN)).isEmpty();
        assertThat(service.of(planCrudService.getById(OAUTH_PLAN))).isEmpty();
    }

    @Test
    void should_not_hold_a_plan_that_is_not_federated() {
        assertThat(service.holdReason(PlanFixtures.HttpV4.anMtlsPlan())).isEmpty();
    }

    @Test
    void should_not_hold_an_unknown_plan() {
        assertThat(service.holdReason("unknown")).isEqualTo(Optional.empty());
    }

    @Test
    void should_name_the_brokers_of_an_mtls_plan_that_resolve_whatever_their_basic_auth() {
        var readFailed = new IntegrationAgentState.Broker("ms-2", "cloud-2", "READ_FAILED", null, null, null, "vpn-2");
        var unresolved = new IntegrationAgentState.Broker("ms-3", null, null, null, null, null, null);
        givenBrokers(Map.of(PRODUCT_ID, List.of(DISABLED, readFailed, unresolved)));

        assertThat(service.resolvedBrokers(MTLS_PLAN).orElseThrow())
            .extracting(IntegrationAgentState.Broker::messagingServiceId)
            .containsExactly("ms-1", "ms-2");
    }

    @Test
    void should_name_no_broker_for_a_plan_that_is_not_a_federated_mtls_one() {
        givenBrokers(Map.of(PRODUCT_ID, List.of(DISABLED)));

        assertThat(service.resolvedBrokers(OAUTH_PLAN)).isEmpty();
        assertThat(service.resolvedBrokers("unknown")).isEmpty();
    }

    private void givenBrokers(Map<String, List<IntegrationAgentState.Broker>> brokers) {
        integrationCrudService.reset();
        integrationCrudService.initWith(
            List.of(
                IntegrationFixture.anApiIntegration()
                    .withId(INTEGRATION_ID)
                    .withAgentState(IntegrationAgentState.initial().withBrokers(brokers))
            )
        );
    }

    private static Plan federatedPlan(String id, String securityType) {
        var definition = fixtures.definition.PlanFixtures.aFederatedPlan()
            .toBuilder()
            .id(id)
            .stableId(PRODUCT_ID)
            .security(PlanSecurity.builder().type(securityType).build())
            .build();
        return PlanFixtures.aFederatedPlan().toBuilder().id(id).federatedPlanDefinition(definition).build();
    }

    private void givenMtlsPlanStableId(String stableId) {
        var plan = planCrudService.getById(MTLS_PLAN);
        planCrudService.update(
            plan.toBuilder().federatedPlanDefinition(plan.getFederatedPlanDefinition().toBuilder().stableId(stableId).build()).build()
        );
    }
}
