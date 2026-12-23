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

import io.gravitee.apim.core.log.crud_service.ConnectionLogsCrudService;
import io.gravitee.apim.core.log.model.SearchWindow;
import io.gravitee.apim.infra.adapter.ConnectionLogAdapter;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.repository.analytics.AnalyticsException;
import io.gravitee.repository.analytics.engine.api.query.Filter;
import io.gravitee.repository.analytics.engine.api.query.TrafficScope;
import io.gravitee.repository.common.query.QueryContext;
import io.gravitee.repository.log.v4.api.AnalyticsRepository;
import io.gravitee.repository.log.v4.api.LogRepository;
import io.gravitee.repository.log.v4.api.MetricsRepository;
import io.gravitee.repository.log.v4.model.LogResponse;
import io.gravitee.repository.log.v4.model.analytics.FilterValuesQuery;
import io.gravitee.repository.log.v4.model.connection.ConnectionLogDetailQuery;
import io.gravitee.repository.log.v4.model.connection.Metrics;
import io.gravitee.repository.log.v4.model.connection.MetricsQuery;
import io.gravitee.rest.api.model.analytics.SearchLogsFilters;
import io.gravitee.rest.api.model.common.Pageable;
import io.gravitee.rest.api.model.v4.log.SearchLogsResponse;
import io.gravitee.rest.api.model.v4.log.connection.BaseConnectionLog;
import io.gravitee.rest.api.model.v4.log.connection.ConnectionLogDetail;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.CustomLog;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

@Component
@CustomLog
class ConnectionLogsCrudServiceImpl implements ConnectionLogsCrudService {

    private static final String API_ID_FIELD = "api-id";

    private final LogRepository logRepository;
    private final MetricsRepository metricsRepository;
    private final AnalyticsRepository analyticsRepository;

    public ConnectionLogsCrudServiceImpl(
        @Lazy LogRepository logRepository,
        @Lazy MetricsRepository metricsRepository,
        @Lazy AnalyticsRepository analyticsRepository
    ) {
        this.logRepository = logRepository;
        this.metricsRepository = metricsRepository;
        this.analyticsRepository = analyticsRepository;
    }

    @Override
    public SearchLogsResponse<BaseConnectionLog> searchApiConnectionLogs(
        ExecutionContext executionContext,
        SearchLogsFilters logsFilters,
        Pageable pageable,
        List<DefinitionVersion> definitionVersions
    ) {
        return searchApiConnectionLogs(executionContext, logsFilters.apiIds(), logsFilters, pageable, definitionVersions);
    }

    @Override
    public SearchLogsResponse<BaseConnectionLog> searchApiConnectionLogs(
        ExecutionContext executionContext,
        String apiId,
        SearchLogsFilters logsFilters,
        Pageable pageable,
        List<DefinitionVersion> definitionVersions
    ) {
        return searchApiConnectionLogs(executionContext, Set.of(apiId), logsFilters, pageable, definitionVersions);
    }

    @Override
    public SearchLogsResponse<BaseConnectionLog> searchApiConnectionLogs(
        ExecutionContext executionContext,
        Set<String> apiIds,
        SearchLogsFilters logsFilters,
        Pageable pageable,
        List<DefinitionVersion> definitionVersions
    ) {
        return searchApiConnectionLogs(executionContext, apiIds, logsFilters, pageable, SearchWindow.UNBOUNDED, definitionVersions);
    }

    @Override
    public SearchLogsResponse<BaseConnectionLog> searchApiConnectionLogs(
        ExecutionContext executionContext,
        Set<String> apiIds,
        SearchLogsFilters logsFilters,
        Pageable pageable,
        SearchWindow window,
        List<DefinitionVersion> definitionVersions
    ) {
        var connectionLogsFilterBuilder = mapToConnectionLogQueryFilterBuilder(logsFilters).apiIds(apiIds);

        try {
            var bodySearchApiIds = bodySearchApiIds(executionContext, apiIds, logsFilters);
            if (hasBodyText(logsFilters) && bodySearchApiIds != null && bodySearchApiIds.isEmpty()) {
                // No API to search. An empty set would read every API's bodies; null stays "no API filter".
                return new SearchLogsResponse<>(0, List.of());
            }
            var detailFilterBuilder = mapToConnectionLogDetailQueryFilterBuilder(logsFilters).apiIds(bodySearchApiIds);
            return searchConnectionLogsWithOptionalBodyText(
                executionContext,
                logsFilters,
                pageable,
                window,
                definitionVersions,
                connectionLogsFilterBuilder,
                detailFilterBuilder
            );
        } catch (AnalyticsException e) {
            String joinedApiIds = String.join(",", apiIds);
            log.error("An error occurs while trying to search connection logs of api [apiIds={}]", joinedApiIds, e);
            throw new TechnicalManagementException("Error while searching connection logs of api " + joinedApiIds, e);
        }
    }

    @Override
    public SearchLogsResponse<BaseConnectionLog> searchApplicationConnectionLogs(
        ExecutionContext executionContext,
        String applicationId,
        SearchLogsFilters logsFilters,
        Pageable pageable
    ) {
        var connectionLogsFilterBuilder = mapToConnectionLogQueryFilterBuilder(logsFilters).applicationIds(Set.of(applicationId));
        var detailFilterBuilder = mapToConnectionLogDetailQueryFilterBuilder(logsFilters).applicationIds(Set.of(applicationId));

        try {
            return searchConnectionLogsWithOptionalBodyText(
                executionContext,
                logsFilters,
                pageable,
                SearchWindow.UNBOUNDED,
                List.of(DefinitionVersion.V2, DefinitionVersion.V4),
                connectionLogsFilterBuilder,
                detailFilterBuilder
            );
        } catch (AnalyticsException e) {
            log.error("An error occurs while trying to search application connection logs [applicationId={}]", applicationId, e);
            throw new TechnicalManagementException("Error while searching application connection logs " + applicationId, e);
        }
    }

    @Override
    public Optional<ConnectionLogDetail> searchApiConnectionLog(ExecutionContext executionContext, String apiId, String requestId) {
        try {
            var response = logRepository.searchConnectionLogDetail(
                new QueryContext(executionContext.getOrganizationId(), executionContext.getEnvironmentId()),
                ConnectionLogDetailQuery.builder()
                    .filter(ConnectionLogDetailQuery.Filter.builder().apiIds(Set.of(apiId)).requestIds(Set.of(requestId)).build())
                    .build()
            );
            return response.map(this::mapToConnectionLogDetail);
        } catch (AnalyticsException e) {
            log.error("An error occurs while trying to search connection log of api [apiId={}, requestId={}]", apiId, requestId, e);
            throw new TechnicalManagementException("Error while searching connection log of api " + apiId + " requestId " + requestId, e);
        }
    }

    /**
     * Request bodies carry no entrypoint, so a body match cannot apply a traffic scope. It searches the APIs the scope
     * keeps whole, and those with calls through one of its entrypoints in the period; the metrics search then drops
     * those APIs' other calls.
     */
    private Set<String> bodySearchApiIds(ExecutionContext executionContext, Set<String> apiIds, SearchLogsFilters logsFilters) {
        var scope = logsFilters.trafficScope();
        if (scope == null || logsFilters.bodyText() == null || logsFilters.bodyText().isBlank()) {
            return apiIds;
        }
        var searched = apiIds.stream().filter(scope.apiIds()::contains).collect(Collectors.toCollection(HashSet::new));
        var others = apiIds
            .stream()
            .filter(id -> !scope.apiIds().contains(id))
            .collect(Collectors.toSet());
        if (others.isEmpty() || scope.entrypointIds().isEmpty()) {
            return searched;
        }
        searched.addAll(
            analyticsRepository
                .searchFilterValues(
                    new QueryContext(executionContext.getOrganizationId(), executionContext.getEnvironmentId()),
                    FilterValuesQuery.builder()
                        .esFieldName(API_ID_FIELD)
                        .from(logsFilters.from())
                        .to(logsFilters.to())
                        .size(others.size())
                        .apiIds(others)
                        .trafficScope(new TrafficScope(Set.of(), scope.entrypointIds()))
                        .build()
                )
                .values()
        );
        return searched;
    }

    /**
     * Bodies live in the log index and every other field in the metrics index, so a body text search reads the
     * request ids of the newest body matches first, then searches the metrics of those requests with every other
     * filter, paged and counted as a search without body text. Past the most ids one search can take back, the older
     * matches are out of reach and the count is a lower bound.
     */
    private SearchLogsResponse<BaseConnectionLog> searchConnectionLogsWithOptionalBodyText(
        ExecutionContext executionContext,
        SearchLogsFilters logsFilters,
        Pageable pageable,
        SearchWindow window,
        List<DefinitionVersion> definitionVersions,
        MetricsQuery.Filter.FilterBuilder metricsFilterBuilder,
        ConnectionLogDetailQuery.Filter.FilterBuilder detailFilterBuilder
    ) throws AnalyticsException {
        if (!hasBodyText(logsFilters)) {
            return mapToConnectionResponse(
                getConnectionLogsResponse(executionContext, metricsFilterBuilder.build(), pageable, window, definitionVersions),
                false
            );
        }

        var bodyMatches = logRepository.searchConnectionLogRequestIds(
            new QueryContext(executionContext.getOrganizationId(), executionContext.getEnvironmentId()),
            detailFilterBuilder.build(),
            definitionVersions
        );
        if (bodyMatches.requestIds().isEmpty()) {
            return new SearchLogsResponse<>(0, new ArrayList<>());
        }

        metricsFilterBuilder.requestIds(new LinkedHashSet<>(bodyMatches.requestIds()));
        var response = getConnectionLogsResponse(executionContext, metricsFilterBuilder.build(), pageable, window, definitionVersions);
        return mapToConnectionResponse(response, !bodyMatches.complete());
    }

    private static boolean hasBodyText(SearchLogsFilters logsFilters) {
        return logsFilters.bodyText() != null && !logsFilters.bodyText().isBlank();
    }

    /**
     * @param fromNewestBodyMatches whether the search only reached the newest body matches, so more logs may match
     */
    private SearchLogsResponse<BaseConnectionLog> mapToConnectionResponse(LogResponse<Metrics> logs, boolean fromNewestBodyMatches) {
        if (logs == null) {
            return new SearchLogsResponse<>(0, new ArrayList<>());
        }
        var data = ConnectionLogAdapter.INSTANCE.toEntitiesList(logs.data());
        return new SearchLogsResponse<>(logs.total(), data, logs.maxReachableTotal(), logs.totalIsLowerBound() || fromNewestBodyMatches);
    }

    private ConnectionLogDetail mapToConnectionLogDetail(
        io.gravitee.repository.log.v4.model.connection.ConnectionLogDetail connectionLogDetail
    ) {
        return ConnectionLogAdapter.INSTANCE.toEntity(connectionLogDetail);
    }

    private static MetricsQuery.Filter.FilterBuilder mapToConnectionLogQueryFilterBuilder(SearchLogsFilters searchLogsFilters) {
        return MetricsQuery.Filter.builder()
            .from(searchLogsFilters.from())
            .to(searchLogsFilters.to())
            .applicationIds(searchLogsFilters.applicationIds())
            .apiIds(searchLogsFilters.apiIds())
            .apiProductIds(searchLogsFilters.apiProductIds())
            .planIds(searchLogsFilters.planIds())
            .methods(searchLogsFilters.methods())
            .mcpMethods(searchLogsFilters.mcpMethods())
            .statuses(searchLogsFilters.statuses())
            .statusRanges(ConnectionLogAdapter.INSTANCE.convertStatusRanges(searchLogsFilters.statusRanges()))
            .statusCodeGroups(searchLogsFilters.statusCodeGroups())
            .entrypointIds(searchLogsFilters.entrypointIds())
            .entrypointScope(ConnectionLogAdapter.INSTANCE.convertEntrypointScope(searchLogsFilters.entrypointScope()))
            .trafficScope(ConnectionLogAdapter.INSTANCE.convertTrafficScope(searchLogsFilters.trafficScope()))
            .requestIds(searchLogsFilters.requestIds())
            .transactionIds(searchLogsFilters.transactionIds())
            .uri(searchLogsFilters.uri())
            .endpoint(searchLogsFilters.endpoint())
            .responseTimeRanges(ConnectionLogAdapter.INSTANCE.convert(searchLogsFilters.responseTimeRanges()))
            .errorKeys(searchLogsFilters.errorKeys())
            .users(searchLogsFilters.users())
            .llmProxyModels(searchLogsFilters.llmProxyModels())
            .llmProxyProviders(searchLogsFilters.llmProxyProviders())
            .mcpProxyTools(searchLogsFilters.mcpProxyTools())
            .mcpProxyResources(searchLogsFilters.mcpProxyResources())
            .mcpProxyPrompts(searchLogsFilters.mcpProxyPrompts())
            .nativeConnectionStatuses(searchLogsFilters.nativeConnectionStatuses())
            .nativeClientIds(searchLogsFilters.nativeClientIds())
            .nativeClientSoftwareNames(searchLogsFilters.nativeClientSoftwareNames())
            .nativeClientSoftwareVersions(searchLogsFilters.nativeClientSoftwareVersions())
            .nativePrincipals(searchLogsFilters.nativePrincipals())
            .failureOrigins(searchLogsFilters.failureOrigins())
            .tenants(searchLogsFilters.tenants())
            .additionalMetrics(ConnectionLogAdapter.INSTANCE.convertAdditionalMetrics(searchLogsFilters.additionalMetrics()))
            .dimensions(toDimensionConditions(searchLogsFilters.dimensions()));
    }

    private static List<MetricsQuery.Filter.DimensionCondition> toDimensionConditions(
        List<SearchLogsFilters.DimensionCondition> conditions
    ) {
        if (conditions == null) {
            return null;
        }
        return conditions
            .stream()
            .map(condition ->
                new MetricsQuery.Filter.DimensionCondition(
                    condition.name(),
                    switch (condition.operator()) {
                        case EQ -> Filter.Operator.EQ;
                        case IN -> Filter.Operator.IN;
                    },
                    condition.values()
                )
            )
            .toList();
    }

    /**
     * The body search's filter: time range, APIs, request ids, applications and plans, body text. The log index also
     * holds statuses, methods and URIs, but not as the metrics do: a v4 log's status filter reads the endpoint's
     * response, its URI is analyzed text, and each is there only when logging captured that phase. So the metrics search
     * applies those, and every other filter, to the requests the body search found.
     */
    private static ConnectionLogDetailQuery.Filter.FilterBuilder mapToConnectionLogDetailQueryFilterBuilder(
        SearchLogsFilters searchLogsFilters
    ) {
        return ConnectionLogDetailQuery.Filter.builder()
            .from(searchLogsFilters.from())
            .to(searchLogsFilters.to())
            .apiIds(searchLogsFilters.apiIds())
            .requestIds(searchLogsFilters.requestIds())
            .applicationIds(searchLogsFilters.applicationIds())
            .planIds(searchLogsFilters.planIds())
            .bodyText(searchLogsFilters.bodyText());
    }

    private LogResponse<Metrics> getConnectionLogsResponse(
        ExecutionContext executionContext,
        MetricsQuery.Filter connectionLogQueryFilter,
        Pageable pageable,
        SearchWindow window,
        List<DefinitionVersion> definitionVersions
    ) throws AnalyticsException {
        return metricsRepository.searchMetrics(
            new QueryContext(executionContext.getOrganizationId(), executionContext.getEnvironmentId()),
            MetricsQuery.builder()
                .filter(connectionLogQueryFilter)
                .page(pageable.getPageNumber())
                .size(pageable.getPageSize())
                .maxRows(window.maxRows())
                .countTotal(window.countTotal())
                .build(),
            definitionVersions
        );
    }

    @Override
    public List<String> searchApiConnectionLogErrorKeys(ExecutionContext executionContext, String apiId, Long from, Long to) {
        return searchConnectionLogErrorKeys(executionContext, List.of(apiId), from, to, "api " + apiId);
    }

    @Override
    public List<String> searchEnvironmentConnectionLogErrorKeys(
        ExecutionContext executionContext,
        Collection<String> apiIds,
        Long from,
        Long to
    ) {
        return searchConnectionLogErrorKeys(executionContext, apiIds, from, to, "environment " + executionContext.getEnvironmentId());
    }

    private List<String> searchConnectionLogErrorKeys(
        ExecutionContext executionContext,
        Collection<String> apiIds,
        Long from,
        Long to,
        String context
    ) {
        try {
            return metricsRepository.searchConnectionLogErrorKeys(
                new QueryContext(executionContext.getOrganizationId(), executionContext.getEnvironmentId()),
                apiIds,
                from,
                to
            );
        } catch (AnalyticsException e) {
            log.error("An error occurs while trying to search error keys for {}", context, e);
            throw new TechnicalManagementException("Error while searching error keys for " + context, e);
        }
    }
}
