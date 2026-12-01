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
package io.gravitee.apim.core.log.crud_service;

import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.log.model.DecisionLog;
import io.gravitee.apim.core.log.model.DecisionLogFilters;
import io.gravitee.apim.core.log.model.DecisionLogLookup;
import io.gravitee.rest.api.model.common.Pageable;
import io.gravitee.rest.api.model.v4.log.SearchLogsResponse;
import io.gravitee.rest.api.service.common.ExecutionContext;
import java.util.Optional;

/**
 * Reads decisions of any kind from the decisions data stream, newest first, within the organization and the environment of
 * the execution context.
 *
 * <p>The kind of decision is a value of the search, not an access boundary: whoever calls this service reads every kind on
 * the apis it names. Checking that the caller may read those apis is the caller's job.
 *
 * @author GraviteeSource Team
 */
public interface DecisionLogsCrudService {
    /**
     * The total counts at most the decisions a search can page through; a page past them is refused. Without apis, no
     * decision.
     *
     * @throws ValidationDomainException when the filters or the page cannot be searched with.
     */
    SearchLogsResponse<DecisionLog> searchDecisionLogs(ExecutionContext executionContext, DecisionLogFilters filters, Pageable pageable);

    /**
     * One decision of a kind on an api, by the id of its event: of the phase asked, or the latest reported.
     *
     * @throws ValidationDomainException when an id of the lookup is missing.
     */
    Optional<DecisionLog> findDecisionLog(ExecutionContext executionContext, DecisionLogLookup lookup);
}
