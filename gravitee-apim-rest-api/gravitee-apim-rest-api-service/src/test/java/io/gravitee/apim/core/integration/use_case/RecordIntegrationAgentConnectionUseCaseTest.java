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

import fixtures.core.model.IntegrationFixture;
import inmemory.IntegrationCrudServiceInMemory;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.common.utils.TimeProvider;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class RecordIntegrationAgentConnectionUseCaseTest {

    private static final String INTEGRATION_ID = IntegrationFixture.BASE.id();
    private static final Set<String> IDENTITY = Set.of(IntegrationAgentState.IDENTITY);
    private static final Instant NOW = Instant.parse("2026-12-01T10:00:00Z");

    IntegrationCrudServiceInMemory crudService = new IntegrationCrudServiceInMemory();
    RecordIntegrationAgentConnectionUseCase useCase = new RecordIntegrationAgentConnectionUseCase(crudService);

    @AfterEach
    void resetClock() {
        TimeProvider.overrideClock(Clock.systemDefaultZone());
    }

    @Test
    void should_record_the_first_organization_read() {
        crudService.initWith(List.of(IntegrationFixture.anApiIntegration()));

        useCase.execute(input("org-a"));

        assertThat(agentState()).isEqualTo(new IntegrationAgentState(IDENTITY, true, "org-a", "org-a", null));
    }

    @Test
    void should_judge_a_connection_against_the_recorded_organization() {
        crudService.initWith(List.of(IntegrationFixture.anApiIntegration()));
        TimeProvider.overrideClock(Clock.fixed(NOW, ZoneOffset.UTC));

        useCase.execute(input("org-b"));
        useCase.execute(input("org-a"));

        assertThat(agentState()).isEqualTo(
            new IntegrationAgentState(IDENTITY, true, "org-b", "org-a", null, null, null, NOW, null, null, false)
        );
        assertThat(agentState().held()).isTrue();
    }

    @Test
    void should_record_nothing_for_an_unknown_integration() {
        useCase.execute(input("org-a"));

        assertThat(crudService.storage()).isEmpty();
    }

    private static RecordIntegrationAgentConnectionUseCase.Input input(String organizationId) {
        return new RecordIntegrationAgentConnectionUseCase.Input(INTEGRATION_ID, IDENTITY, organizationId);
    }

    private IntegrationAgentState agentState() {
        return crudService.findApiIntegrationById(INTEGRATION_ID).orElseThrow().agentState();
    }
}
