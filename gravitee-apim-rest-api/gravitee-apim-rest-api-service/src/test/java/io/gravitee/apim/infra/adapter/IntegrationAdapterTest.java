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

import fixtures.core.model.ApiFixtures;
import io.gravitee.apim.core.integration.model.IntegrationApi;
import io.gravitee.apim.core.plan.model.factory.PlanModelFactory;
import io.gravitee.integration.api.model.Api;
import io.gravitee.integration.api.model.Metadata;
import io.gravitee.integration.api.model.Plan;
import io.gravitee.integration.api.model.PlanSecurityType;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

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

    @ParameterizedTest
    @EnumSource(value = PlanSecurityType.class, names = { "MTLS", "UNKNOWN" })
    void should_map_a_plan_type_apim_does_not_ingest_to_no_type(PlanSecurityType type) {
        assertThat(IntegrationAdapter.INSTANCE.map(type)).isNull();
    }
}
