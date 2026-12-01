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

import io.gravitee.apim.core.log.model.DecisionLog;
import io.gravitee.apim.core.log.model.DecisionLogFilters;
import io.gravitee.apim.core.log.model.DecisionLogLookup;
import io.gravitee.repository.log.v4.model.decision.DecisionLogQuery;
import io.gravitee.rest.api.model.common.Pageable;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.factory.Mappers;

/**
 * The decisions as the platform reads them, and the searches and lookups as the repository takes them.
 *
 * @author GraviteeSource Team
 */
@Mapper
public interface DecisionLogAdapter {
    DecisionLogAdapter INSTANCE = Mappers.getMapper(DecisionLogAdapter.class);

    DecisionLog toEntity(io.gravitee.repository.log.v4.model.decision.DecisionLog decision);

    /** @throws IllegalArgumentException when a subject or a resource has neither a type nor an id. */
    @Mapping(target = "page", source = "pageable.pageNumber")
    @Mapping(target = "size", source = "pageable.pageSize")
    DecisionLogQuery toRepository(DecisionLogFilters filters, Pageable pageable);

    /** @throws IllegalArgumentException when an id is missing. */
    io.gravitee.repository.log.v4.model.decision.DecisionLogLookup toRepository(DecisionLogLookup lookup);
}
