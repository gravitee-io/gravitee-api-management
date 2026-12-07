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
package io.gravitee.apim.infra.crud_service.log;

import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.log.crud_service.DecisionLogsCrudService;
import io.gravitee.apim.core.log.model.DecisionLog;
import io.gravitee.apim.core.log.model.DecisionLogFilters;
import io.gravitee.apim.core.log.model.DecisionLogLookup;
import io.gravitee.apim.infra.adapter.DecisionLogAdapter;
import io.gravitee.repository.analytics.AnalyticsException;
import io.gravitee.repository.common.query.QueryContext;
import io.gravitee.repository.log.v4.api.MetricsRepository;
import io.gravitee.rest.api.model.common.Pageable;
import io.gravitee.rest.api.model.v4.log.SearchLogsResponse;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import java.util.List;
import java.util.Optional;
import lombok.CustomLog;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/**
 * @author GraviteeSource Team
 */
@Component
@CustomLog
class DecisionLogsCrudServiceImpl implements DecisionLogsCrudService {

    private final MetricsRepository metricsRepository;

    public DecisionLogsCrudServiceImpl(@Lazy MetricsRepository metricsRepository) {
        this.metricsRepository = metricsRepository;
    }

    @Override
    public SearchLogsResponse<DecisionLog> searchDecisionLogs(
        ExecutionContext executionContext,
        DecisionLogFilters filters,
        Pageable pageable
    ) {
        if (filters.decisionPointType() == null || filters.decisionPointType().isBlank()) {
            throw new ValidationDomainException("decisionPointType must be given");
        }
        if (filters.apiIds() == null || filters.apiIds().isEmpty()) {
            return new SearchLogsResponse<>(0, List.of());
        }

        var response = read("search " + filters.decisionPointType() + " decision logs [apiIds=" + filters.apiIds() + "]", () ->
            metricsRepository.searchDecisionLogs(
                queryContext(executionContext),
                DecisionLogAdapter.INSTANCE.toRepository(filters, pageable)
            )
        );
        return new SearchLogsResponse<>(
            response.total(),
            response.data().stream().map(DecisionLogAdapter.INSTANCE::toEntity).toList(),
            null,
            response.totalIsLowerBound()
        );
    }

    @Override
    public Optional<DecisionLog> findDecisionLog(ExecutionContext executionContext, DecisionLogLookup lookup) {
        var decision = read(
            "find " + lookup.decisionPointType() + " decision [apiId=" + lookup.apiId() + ", eventId=" + lookup.eventId() + "]",
            () -> metricsRepository.findDecisionLog(queryContext(executionContext), DecisionLogAdapter.INSTANCE.toRepository(lookup))
        );
        return decision.map(DecisionLogAdapter.INSTANCE::toEntity);
    }

    /**
     * Only building and running the query can be refused: an {@link IllegalArgumentException} there is the caller's error,
     * while one raised reading the answer is not.
     */
    private static <T> T read(String what, RepositoryRead<T> read) {
        try {
            return read.run();
        } catch (IllegalArgumentException e) {
            throw new ValidationDomainException(e.getMessage(), e);
        } catch (AnalyticsException e) {
            log.error("An error occurs while trying to {}", what, e);
            throw new TechnicalManagementException("Unable to " + what, e);
        }
    }

    private static QueryContext queryContext(ExecutionContext executionContext) {
        return new QueryContext(executionContext.getOrganizationId(), executionContext.getEnvironmentId());
    }

    @FunctionalInterface
    private interface RepositoryRead<T> {
        T run() throws AnalyticsException;
    }
}
