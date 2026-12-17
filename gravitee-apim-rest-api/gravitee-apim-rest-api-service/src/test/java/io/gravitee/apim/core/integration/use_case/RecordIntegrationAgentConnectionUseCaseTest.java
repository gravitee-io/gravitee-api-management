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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import fixtures.core.model.IntegrationFixture;
import inmemory.IntegrationCrudServiceInMemory;
import io.gravitee.apim.core.integration.model.Integration;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class RecordIntegrationAgentConnectionUseCaseTest {

    private static final String INTEGRATION_ID = IntegrationFixture.BASE.id();
    private static final Set<String> IDENTITY = Set.of(IntegrationAgentState.IDENTITY);

    @Test
    void should_record_the_first_organization_read() {
        var crudService = new IntegrationCrudServiceInMemory();
        crudService.initWith(List.of(IntegrationFixture.anApiIntegration()));

        new RecordIntegrationAgentConnectionUseCase(crudService).execute(input("org-a"));

        assertThat(agentState(crudService)).isEqualTo(new IntegrationAgentState(IDENTITY, true, "org-a", "org-a"));
    }

    @Test
    void should_judge_a_connection_against_the_organization_recorded_since_its_read() {
        var crudService = new IntegrationCrudServiceInMemory() {
            private boolean otherConnectionDone;

            @Override
            public Optional<Integration.ApiIntegration> findApiIntegrationById(String id) {
                var read = super.findApiIntegrationById(id);
                if (!otherConnectionDone) {
                    otherConnectionDone = true;
                    super.updateAgentState(id, null, IntegrationAgentState.initial().connected(IDENTITY, "org-b"));
                }
                return read;
            }
        };
        crudService.initWith(List.of(IntegrationFixture.anApiIntegration()));

        new RecordIntegrationAgentConnectionUseCase(crudService).execute(input("org-a"));

        var state = agentState(crudService);
        assertThat(state).isEqualTo(new IntegrationAgentState(IDENTITY, true, "org-b", "org-a"));
        assertThat(state.held()).isTrue();
    }

    @Test
    void should_fail_when_the_state_cannot_be_written_after_a_second_read() {
        var crudService = new IntegrationCrudServiceInMemory() {
            @Override
            public boolean updateAgentState(String integrationId, String recordedOrganizationId, IntegrationAgentState agentState) {
                return false;
            }
        };
        crudService.initWith(List.of(IntegrationFixture.anApiIntegration()));
        var useCase = new RecordIntegrationAgentConnectionUseCase(crudService);
        var input = input("org-a");

        assertThatThrownBy(() -> useCase.execute(input)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void should_record_nothing_for_an_unknown_integration() {
        var crudService = new IntegrationCrudServiceInMemory();

        new RecordIntegrationAgentConnectionUseCase(crudService).execute(input("org-a"));

        assertThat(crudService.storage()).isEmpty();
    }

    private static RecordIntegrationAgentConnectionUseCase.Input input(String organizationId) {
        return new RecordIntegrationAgentConnectionUseCase.Input(INTEGRATION_ID, IDENTITY, organizationId);
    }

    private static IntegrationAgentState agentState(IntegrationCrudServiceInMemory crudService) {
        return crudService.findApiIntegrationById(INTEGRATION_ID).orElseThrow().agentState();
    }
}
