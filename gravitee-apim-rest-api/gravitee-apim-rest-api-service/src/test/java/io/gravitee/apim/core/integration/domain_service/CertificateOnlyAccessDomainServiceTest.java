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
import inmemory.MetadataCrudServiceInMemory;
import inmemory.PlanCrudServiceInMemory;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.apim.core.metadata.model.Metadata;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.definition.model.v4.plan.PlanSecurity;
import io.gravitee.rest.api.model.context.OriginContext;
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
        "REACHABLE"
    );
    private static final IntegrationAgentState.Broker ENABLED = new IntegrationAgentState.Broker(
        "ms-1",
        "cloud-1",
        "EXISTS",
        "ENABLED",
        "REACHABLE"
    );

    private final PlanCrudServiceInMemory planCrudService = new PlanCrudServiceInMemory();
    private final ApiCrudServiceInMemory apiCrudService = new ApiCrudServiceInMemory();
    private final MetadataCrudServiceInMemory metadataCrudService = new MetadataCrudServiceInMemory();
    private final IntegrationCrudServiceInMemory integrationCrudService = new IntegrationCrudServiceInMemory();

    private final CertificateOnlyAccessDomainService service = new CertificateOnlyAccessDomainService(
        planCrudService,
        apiCrudService,
        metadataCrudService,
        integrationCrudService
    );

    @BeforeEach
    void setUp() {
        planCrudService.initWith(List.of(federatedPlan(MTLS_PLAN, "mtls"), federatedPlan(OAUTH_PLAN, "oauth2")));
        apiCrudService.initWith(
            List.of(Api.builder().id(API_ID).name("Orders").originContext(new OriginContext.Integration(INTEGRATION_ID)).build())
        );
        metadataCrudService.initWith(List.of(productMetadata(PRODUCT_ID)));
    }

    @AfterEach
    void tearDown() {
        planCrudService.reset();
        apiCrudService.reset();
        metadataCrudService.reset();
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
        var second = new IntegrationAgentState.Broker("ms-2", "cloud-2", "EXISTS", "ENABLED", "REACHABLE");
        givenBrokers(Map.of(PRODUCT_ID, List.of(DISABLED, second)));

        assertThat(service.holdReason(MTLS_PLAN)).contains(
            "certificate-only access is not confirmed: Certificate-only not enforced: basic authentication enabled on Message VPN ms-2"
        );
    }

    @Test
    void should_mark_only_an_mtls_plan_whose_product_has_a_broker_gravitee_does_not_check() {
        var unresolved = new IntegrationAgentState.Broker("ms-2", null, null, null, null);
        givenBrokers(Map.of(PRODUCT_ID, List.of(ENABLED, unresolved)));

        assertThat(service.notCheckedOnAllBrokers(MTLS_PLAN)).contains("Gravitee does not check certificate-only access on all brokers");
        assertThat(service.notCheckedOnAllBrokers(OAUTH_PLAN)).isEmpty();

        givenBrokers(Map.of(PRODUCT_ID, List.of(ENABLED)));

        assertThat(service.notCheckedOnAllBrokers(MTLS_PLAN)).isEmpty();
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
    void should_hold_an_mtls_plan_whose_api_names_no_product() {
        givenBrokers(Map.of(PRODUCT_ID, List.of(DISABLED)));
        metadataCrudService.reset();

        assertThat(service.holdReason(MTLS_PLAN)).isPresent();
    }

    @Test
    void should_read_the_product_from_the_event_product_metadata_only() {
        givenBrokers(Map.of(PRODUCT_ID, List.of(DISABLED)));
        metadataCrudService.reset();
        metadataCrudService.initWith(
            List.of(productMetadata(PRODUCT_ID).toBuilder().key("solace_eventApi").name("solace_eventApi").build())
        );

        assertThat(service.holdReason(MTLS_PLAN)).isPresent();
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
            .security(PlanSecurity.builder().type(securityType).build())
            .build();
        return PlanFixtures.aFederatedPlan().toBuilder().id(id).federatedPlanDefinition(definition).build();
    }

    private static Metadata productMetadata(String productId) {
        return Metadata.builder()
            .key(CertificateOnlyAccessDomainService.EVENT_PRODUCT_METADATA_KEY)
            .name(CertificateOnlyAccessDomainService.EVENT_PRODUCT_METADATA_KEY)
            .referenceType(Metadata.ReferenceType.API)
            .referenceId(API_ID)
            .value(productId)
            .format(Metadata.MetadataFormat.STRING)
            .build();
    }
}
