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
package io.gravitee.apim.core.integration.crud_service;

import io.gravitee.apim.core.integration.model.Integration;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * @author Remi Baptiste (remi.baptiste at graviteesource.com)
 * @author GraviteeSource Team
 */
public interface IntegrationCrudService {
    <T extends Integration> T create(T integration);

    Optional<Integration.ApiIntegration> findApiIntegrationById(String id);

    Optional<Integration.A2aIntegration> findA2aIntegrationById(String id);

    Optional<Integration> findById(String id);

    default Optional<Integration> findByIdAndEnvironment(String id, String environment) {
        return findById(id).filter(integration -> integration.environmentId().equals(environment));
    }

    <T extends Integration> T update(T integration);

    /**
     * Applies {@code change} to the agent state of an API integration and writes only that state: {@link #update(Integration)} leaves
     * it untouched. The write is a compare-and-set on the state read: when another write changed it in between, the state is read
     * again and {@code change} applied again, a bounded number of times, so no writer overwrites a change it did not read.
     *
     * A change that returns a state equal to the one read writes nothing.
     *
     * @return the state after the change, empty when no API integration has this id
     */
    Optional<IntegrationAgentState> updateAgentState(String integrationId, UnaryOperator<IntegrationAgentState> change);

    void delete(String id);
}
