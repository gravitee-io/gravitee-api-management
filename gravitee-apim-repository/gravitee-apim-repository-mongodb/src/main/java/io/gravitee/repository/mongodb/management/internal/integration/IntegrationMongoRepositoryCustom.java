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
package io.gravitee.repository.mongodb.management.internal.integration;

import io.gravitee.common.data.domain.Page;
import io.gravitee.repository.management.api.search.Pageable;
import io.gravitee.repository.mongodb.management.internal.model.IntegrationMongo;
import java.util.Collection;
import java.util.Optional;

public interface IntegrationMongoRepositoryCustom {
    /**
     * Sets every field but the agent state, so a rename never overwrites what the agent reported.
     */
    Optional<IntegrationMongo> updateAllButAgentState(IntegrationMongo integration);

    /** @return false when no integration has this id, or when its agent state no longer has this revision and organization */
    boolean updateAgentState(String integrationId, long revision, String recordedOrganizationId, IntegrationMongo.AgentState agentState);

    Page<IntegrationMongo> findAllByEnvironmentId(String environmentId, Pageable pageable);

    Page<IntegrationMongo> findAllByEnvironmentIdAndGroups(
        String environmentId,
        Pageable pageable,
        Collection<String> integrationIds,
        Collection<String> groups
    );
}
