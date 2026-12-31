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
package io.gravitee.apim.infra.adapter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;
import static org.assertj.core.api.Assertions.tuple;

import fixtures.core.model.ApiFixtures;
import io.gravitee.apim.core.integration.model.Integration;
import io.gravitee.apim.core.integration.model.IntegrationApi;
import io.gravitee.apim.core.integration.model.ProductPlanSetting;
import io.gravitee.apim.core.plan.model.factory.PlanModelFactory;
import io.gravitee.integration.api.model.Api;
import io.gravitee.integration.api.model.Metadata;
import io.gravitee.integration.api.model.Plan;
import io.gravitee.integration.api.model.PlanSecurityType;
import io.gravitee.repository.management.model.integration.IntegrationAgentState;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class IntegrationAdapterTest {

    @Test
    void mapMetadata() {
        // Given
        var source = Api.builder()
            .metadata(List.of(Metadata.builder().name("name1").format(Metadata.Format.STRING).value("value1").build()))
            .build();
        String integrationId = "My ID";

        // When
        IntegrationApi integrationApi = IntegrationAdapter.INSTANCE.map(source, integrationId);

        // Then
        assertThat(integrationApi.metadata()).containsExactly(
            new IntegrationApi.Metadata("name1", "value1", io.gravitee.apim.core.metadata.model.Metadata.MetadataFormat.STRING)
        );
    }

    @Test
    void should_map_every_plan_type_of_the_contract() {
        assertThat(IntegrationAdapter.INSTANCE.map(PlanSecurityType.MTLS)).isEqualTo(IntegrationApi.PlanType.MTLS);
        assertThat(IntegrationAdapter.INSTANCE.map(PlanSecurityType.OAUTH2)).isEqualTo(IntegrationApi.PlanType.OAUTH2);
        assertThat(IntegrationAdapter.INSTANCE.map(PlanSecurityType.API_KEY)).isEqualTo(IntegrationApi.PlanType.API_KEY);
        assertThat(IntegrationAdapter.INSTANCE.map(PlanSecurityType.JWT)).isEqualTo(IntegrationApi.PlanType.JWT);
    }

    @Test
    void should_map_a_plan_type_this_version_does_not_know_to_no_type() {
        assertThat(IntegrationAdapter.INSTANCE.map(PlanSecurityType.UNKNOWN)).isNull();
    }

    @Test
    void should_read_a_stored_plan_setting_leniently() {
        var stored = io.gravitee.repository.management.model.Integration.builder()
            .id("integration-id")
            .provider("solace")
            .groups(Set.of())
            .agentState(
                IntegrationAgentState.builder()
                    .productPlanSettings(
                        Map.of("evtapiprod-7qx2l", new IntegrationAgentState.ProductPlanSetting(List.of("OAUTH2", "FOO"), "FOO"))
                    )
                    .build()
            )
            .build();

        var integration = (Integration.ApiIntegration) IntegrationAdapter.INSTANCE.toEntity(stored);

        assertThat(integration.agentState().productPlanSettings()).containsExactly(
            entry("evtapiprod-7qx2l", new ProductPlanSetting(List.of(IntegrationApi.PlanType.OAUTH2), ProductPlanSetting.Source.UNKNOWN))
        );
    }

    @Test
    void should_store_and_read_back_where_and_when_the_basic_authentication_of_a_broker_was_read() {
        var readAt = Instant.parse("2026-12-23T10:00:00Z");
        var state = io.gravitee.apim.core.integration.model.IntegrationAgentState.initial().withBrokers(
            Map.of(
                "product-1",
                List.of(
                    new io.gravitee.apim.core.integration.model.IntegrationAgentState.Broker(
                        "ms-1",
                        "cs-1",
                        "EXISTS",
                        "DISABLED",
                        null,
                        null,
                        "vpn-a",
                        "BROKER",
                        readAt
                    ),
                    new io.gravitee.apim.core.integration.model.IntegrationAgentState.Broker(
                        "ms-2",
                        "cs-2",
                        "EXISTS",
                        "DISABLED",
                        null,
                        null,
                        null
                    )
                )
            )
        );

        var stored = io.gravitee.repository.management.model.Integration.builder()
            .id("integration-id")
            .provider("solace")
            .groups(Set.of())
            .agentState(IntegrationAdapter.INSTANCE.toRepository(state))
            .build();

        assertThat(stored.getAgentState().getBrokers().get("product-1"))
            .extracting(IntegrationAgentState.Broker::getBasicAuthSource, IntegrationAgentState.Broker::getBasicAuthReadAt)
            .containsExactly(tuple("BROKER", Date.from(readAt)), tuple(null, null));
        var readBack = (Integration.ApiIntegration) IntegrationAdapter.INSTANCE.toEntity(stored);
        assertThat(readBack.agentState().brokersOf("product-1"))
            .extracting(
                io.gravitee.apim.core.integration.model.IntegrationAgentState.Broker::basicAuthSource,
                io.gravitee.apim.core.integration.model.IntegrationAgentState.Broker::basicAuthReadAt
            )
            .containsExactly(tuple("BROKER", readAt), tuple(null, null));
    }

    @Test
    void should_carry_the_stable_id_of_a_provider_plan_to_the_federated_plan() {
        var source = Api.builder()
            .plans(List.of(new Plan("plan-v2", "Product 1", null, PlanSecurityType.OAUTH2, List.of(), "product-1")))
            .build();

        var plan = IntegrationAdapter.INSTANCE.map(source, "integration-id").plans().get(0);

        assertThat(plan.stableId()).isEqualTo("product-1");
        assertThat(
            PlanModelFactory.fromIntegration(plan, ApiFixtures.aFederatedApi()).getFederatedPlanDefinition().getStableId()
        ).isEqualTo("product-1");
    }

    @Test
    void should_have_no_stable_id_when_the_agent_sends_none() {
        var source = Api.builder().plans(List.of(new Plan("plan-v1", "Product 1", null, PlanSecurityType.OAUTH2, List.of()))).build();

        var plan = IntegrationAdapter.INSTANCE.map(source, "integration-id").plans().get(0);

        assertThat(plan.stableId()).isNull();
        assertThat(PlanModelFactory.fromIntegration(plan, ApiFixtures.aFederatedApi()).getFederatedPlanDefinition().getStableId()).isNull();
    }
}
