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
package io.gravitee.apim.infra.crud_service.integration;

import io.gravitee.apim.core.integration.crud_service.IntegrationCrudService;
import io.gravitee.apim.core.integration.model.Integration;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.apim.infra.adapter.IntegrationAdapter;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.IntegrationRepository;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import io.gravitee.rest.api.service.impl.AbstractService;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import lombok.CustomLog;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

/**
 * @author Remi Baptiste (remi.baptiste at graviteesource.com)
 * @author GraviteeSource Team
 */
@CustomLog
@Service
public class IntegrationCrudServiceImpl extends AbstractService implements IntegrationCrudService {

    static final int AGENT_STATE_WRITE_ATTEMPTS = 5;

    private final IntegrationRepository integrationRepository;

    public IntegrationCrudServiceImpl(@Lazy IntegrationRepository integrationRepository) {
        this.integrationRepository = integrationRepository;
    }

    @Override
    public <T extends Integration> T create(T integration) {
        try {
            var specificAdapter = IntegrationAdapter.INSTANCE.specific(integration);
            var createdIntegration = integrationRepository.create(specificAdapter.toRepository(integration));
            return specificAdapter.toEntity(createdIntegration);
        } catch (TechnicalException e) {
            throw new TechnicalManagementException("Error when creating Integration: " + integration.name(), e);
        }
    }

    @Override
    public Optional<Integration.ApiIntegration> findApiIntegrationById(String id) {
        return findById(id, IntegrationAdapter.SPECIFIC_API_INTEGRATION_ADAPTER::toEntity);
    }

    @Override
    public Optional<Integration.A2aIntegration> findA2aIntegrationById(String id) {
        return findById(id, IntegrationAdapter.SPECIFIC_A2A_INTEGRATION_ADAPTER::toEntity);
    }

    @Override
    public Optional<Integration> findById(String id) {
        return findById(id, IntegrationAdapter.INSTANCE::toEntity);
    }

    public <T extends Integration> Optional<T> findById(
        String id,
        Function<io.gravitee.repository.management.model.Integration, T> mapper
    ) {
        try {
            return integrationRepository.findByIntegrationId(id).map(mapper);
        } catch (TechnicalException e) {
            throw new TechnicalManagementException("An error occurs while trying to find the integration: " + id, e);
        }
    }

    @Override
    public <T extends Integration> T update(T integration) {
        try {
            var specificAdapter = IntegrationAdapter.INSTANCE.specific(integration);
            var updatedIntegration = integrationRepository.update(specificAdapter.toRepository(integration));
            return specificAdapter.toEntity(updatedIntegration);
        } catch (TechnicalException e) {
            throw new TechnicalManagementException("An error occurred when updating integration: " + integration.id(), e);
        }
    }

    @Override
    public Optional<IntegrationAgentState> updateAgentState(String integrationId, UnaryOperator<IntegrationAgentState> change) {
        try {
            for (int attempt = 0; attempt < AGENT_STATE_WRITE_ATTEMPTS; attempt++) {
                var stored = integrationRepository
                    .findByIntegrationId(integrationId)
                    .filter(integration -> !integration.isA2aIntegration());
                if (stored.isEmpty()) {
                    return Optional.empty();
                }
                var storedState = stored.get().getAgentState();
                var revision = storedState != null ? storedState.getRevision() : 0;
                var recordedOrganizationId = storedState != null ? storedState.getRecordedOrganizationId() : null;
                var current = IntegrationAdapter.SPECIFIC_API_INTEGRATION_ADAPTER.toEntity(stored.get()).agentStateOrInitial();
                var changed = change.apply(current).streaksFrom(current, TimeProvider.instantNow());
                if (changed.equals(current)) {
                    return Optional.of(changed);
                }
                if (
                    integrationRepository.updateAgentState(
                        integrationId,
                        revision,
                        recordedOrganizationId,
                        IntegrationAdapter.INSTANCE.toRepository(changed)
                    )
                ) {
                    return Optional.of(changed);
                }
            }
        } catch (TechnicalException e) {
            throw new TechnicalManagementException("An error occurred when updating the agent state of integration: " + integrationId, e);
        }
        throw new IllegalStateException(
            "The agent state of integration " +
                integrationId +
                " kept changing: not written after " +
                AGENT_STATE_WRITE_ATTEMPTS +
                " attempts"
        );
    }

    @Override
    public void delete(String id) {
        try {
            integrationRepository.delete(id);
        } catch (TechnicalException e) {
            throw new TechnicalManagementException("Error when deleting Integration: " + id, e);
        }
    }
}
