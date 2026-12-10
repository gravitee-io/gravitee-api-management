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
package io.gravitee.apim.core.integration.use_case;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import fixtures.core.model.IntegrationFixture;
import inmemory.IntegrationCrudServiceInMemory;
import io.gravitee.apim.core.integration.model.Integration;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.apim.core.integration.model.IntegrationApi;
import io.gravitee.apim.core.integration.model.ProductPlanSetting;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class RecordProductPlanSettingsUseCaseTest {

    private static final ProductPlanSetting OAUTH2_AND_MTLS = new ProductPlanSetting(
        List.of(IntegrationApi.PlanType.OAUTH2, IntegrationApi.PlanType.MTLS),
        ProductPlanSetting.Source.ATTRIBUTE
    );
    private static final ProductPlanSetting UNREADABLE = new ProductPlanSetting(List.of(), ProductPlanSetting.Source.UNREADABLE);

    IntegrationCrudServiceInMemory integrationCrudService = new IntegrationCrudServiceInMemory();
    RecordProductPlanSettingsUseCase useCase = new RecordProductPlanSettingsUseCase(integrationCrudService);

    @Test
    void should_store_the_settings_and_keep_the_agent_state() {
        var integration = IntegrationFixture.anApiIntegration().withAgentState(
            IntegrationAgentState.initial().connected(Set.of(IntegrationAgentState.MTLS, IntegrationAgentState.IDENTITY), "org-1")
        );
        integrationCrudService.initWith(List.of(integration));

        useCase.execute(new RecordProductPlanSettingsUseCase.Input(integration.id(), Map.of("product-1", OAUTH2_AND_MTLS)));
        useCase.execute(new RecordProductPlanSettingsUseCase.Input(integration.id(), Map.of("product-1", UNREADABLE)));

        var state = integrationCrudService
            .findApiIntegrationById(integration.id())
            .map(Integration.ApiIntegration::agentState)
            .orElseThrow();
        assertThat(state.productPlanSettings()).containsExactly(
            entry("product-1", new ProductPlanSetting(OAUTH2_AND_MTLS.planTypes(), ProductPlanSetting.Source.UNREADABLE))
        );
        assertThat(state.recordedOrganizationId()).isEqualTo("org-1");
        assertThat(state.mtlsSupported()).isTrue();
    }

    @Test
    void should_ignore_an_unknown_integration() {
        useCase.execute(new RecordProductPlanSettingsUseCase.Input("unknown", Map.of("product-1", OAUTH2_AND_MTLS)));

        assertThat(integrationCrudService.storage()).isEmpty();
    }
}
