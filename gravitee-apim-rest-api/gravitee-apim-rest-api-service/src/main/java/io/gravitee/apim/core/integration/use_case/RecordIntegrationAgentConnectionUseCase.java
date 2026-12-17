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

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.integration.crud_service.IntegrationCrudService;
import java.util.Set;
import lombok.RequiredArgsConstructor;

/**
 * Keeps what the agent reported when it connected: its capabilities and the provider organization it read.
 */
@UseCase
@RequiredArgsConstructor
public class RecordIntegrationAgentConnectionUseCase {

    private final IntegrationCrudService integrationCrudService;

    /**
     * The write is conditional on the organization recorded at the read. An organization, once recorded, never changes, so when
     * another connection recorded one since the read, a second read sees it and this connection is judged against it.
     */
    public void execute(Input input) {
        if (!writeConnection(input) && !writeConnection(input)) {
            throw new IllegalStateException("The agent state of integration " + input.integrationId() + " changed while recording it");
        }
    }

    private boolean writeConnection(Input input) {
        return integrationCrudService
            .findApiIntegrationById(input.integrationId())
            .map(integration -> {
                var state = integration.agentStateOrInitial();
                var connected = state.connected(input.capabilities(), input.organizationId());
                return integrationCrudService.updateAgentState(integration.id(), state.recordedOrganizationId(), connected);
            })
            .orElse(true);
    }

    /**
     * @param organizationId the organization the agent read, null when it could not read it or did not report it
     */
    public record Input(String integrationId, Set<String> capabilities, String organizationId) {}
}
