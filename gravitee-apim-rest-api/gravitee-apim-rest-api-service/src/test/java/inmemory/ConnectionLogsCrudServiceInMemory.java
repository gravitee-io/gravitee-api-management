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
package inmemory;

import io.gravitee.apim.core.log.crud_service.ConnectionLogsCrudService;
import io.gravitee.apim.core.log.model.SearchWindow;
import io.gravitee.apim.core.observability.model.AdditionalMetricField;
import io.gravitee.common.http.HttpMethod;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.repository.log.v4.model.connection.MetricsQuery;
import io.gravitee.rest.api.model.analytics.SearchLogsFilters;
import io.gravitee.rest.api.model.common.Pageable;
import io.gravitee.rest.api.model.v4.log.SearchLogsResponse;
import io.gravitee.rest.api.model.v4.log.connection.BaseConnectionLog;
import io.gravitee.rest.api.model.v4.log.connection.ConnectionLogDetail;
import io.gravitee.rest.api.service.common.ExecutionContext;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jspecify.annotations.NonNull;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

public class ConnectionLogsCrudServiceInMemory implements ConnectionLogsCrudService, InMemoryAlternative<Object> {

    private final InMemoryConnectionLogs connectionLogs = new InMemoryConnectionLogs();
    private final InMemoryConnectionLogDetails connectionLogDetails = new InMemoryConnectionLogDetails();
    private List<DefinitionVersion> searchedDefinitionVersions;
    private Integer bodyMatchLimit;

    /**
     * Reads at most {@code limit} body matches, the newest, as the Elasticsearch store does; a search that leaves
     * others out counts them as a lower bound. It narrows them by application and plan, as the store does. Unlike the
     * store, this double applies no traffic scope, to the body matches or to any other search: a scoped search can cut
     * matches the store would reach.
     */
    public ConnectionLogsCrudServiceInMemory withBodyMatchLimit(int limit) {
        bodyMatchLimit = limit;
        return this;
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
        searchedDefinitionVersions = definitionVersions;
        var matches = matches(apiIds, logsFilters);
        var from = (pageable.getPageNumber() - 1) * pageable.getPageSize();

        return response(matches.size(), rows(matches.logs(), from, from + pageable.getPageSize()), matches);
    }

    /** Cut like the Elasticsearch adapter: the offset follows the requested page size, the size stops at the last row. */
    @Override
    public SearchLogsResponse<BaseConnectionLog> searchApiConnectionLogs(
        ExecutionContext executionContext,
        Set<String> apiIds,
        SearchLogsFilters logsFilters,
        Pageable pageable,
        SearchWindow window,
        List<DefinitionVersion> definitionVersions
    ) {
        searchedDefinitionVersions = definitionVersions;
        var matches = matches(apiIds, logsFilters);

        var from = (pageable.getPageNumber() - 1) * pageable.getPageSize();
        var end = from + pageable.getPageSize();
        if (window.maxRows() != null) {
            if (from >= window.maxRows()) {
                throw new IllegalArgumentException(
                    "Page starts at row " + from + ", at or past the last row served (" + window.maxRows() + ")"
                );
            }
            end = Math.min(end, window.maxRows());
        }

        return response(window.countTotal() ? matches.size() : 0, rows(matches.logs(), from, end), matches);
    }

    private static SearchLogsResponse<BaseConnectionLog> response(long total, List<BaseConnectionLog> rows, Matches matches) {
        return new SearchLogsResponse<>(total, rows, null, matches.fromNewestBodyMatches());
    }

    /**
     * @param fromNewestBodyMatches whether the body limit left older body matches out, so more logs may match
     */
    private record Matches(List<BaseConnectionLog> logs, boolean fromNewestBodyMatches) {
        int size() {
            return logs.size();
        }
    }

    /** The matches from {@code from} up to {@code end} excluded: none when {@code from} is at or past the last one. */
    private static List<BaseConnectionLog> rows(List<BaseConnectionLog> matches, int from, int end) {
        return from >= matches.size() ? List.of() : matches.subList(from, Math.min(end, matches.size()));
    }

    /** The connection logs of the given APIs the filters select, newest first. */
    private Matches matches(Set<String> apiIds, SearchLogsFilters logsFilters) {
        return matches(logsFilters.toBuilder().apiIds(apiIds).build());
    }

    /** The connection logs the filters select among their body matches, newest first. */
    private Matches matches(SearchLogsFilters logsFilters) {
        var filters = logsFilters.toBuilder();
        var bodyMatchesLeftOut = false;
        if (hasBodyText(logsFilters)) {
            var bodyMatches = bodyMatches(logsFilters).toList();
            var reached = bodyMatchLimit == null ? bodyMatches : bodyMatches.subList(0, Math.min(bodyMatchLimit, bodyMatches.size()));
            if (reached.isEmpty()) {
                return new Matches(List.of(), false);
            }
            filters.requestIds(reached.stream().map(ConnectionLogDetail::getRequestId).collect(Collectors.toSet()));
            bodyMatchesLeftOut = reached.size() < bodyMatches.size();
        }
        var logs = connectionLogs
            .storage()
            .stream()
            .filter(getBaseConnectionLogPredicate(filters.build()))
            .sorted(Comparator.comparing(BaseConnectionLog::getTimestamp).reversed())
            .toList();
        return new Matches(logs, bodyMatchesLeftOut);
    }

    private static boolean hasBodyText(SearchLogsFilters logsFilters) {
        return logsFilters.bodyText() != null && !logsFilters.bodyText().isBlank();
    }

    private Stream<ConnectionLogDetail> bodyMatches(SearchLogsFilters logsFilters) {
        return connectionLogDetails
            .storage()
            .stream()
            .filter(getConnectionLogDetailsPredicate(logsFilters))
            .filter(detail -> CollectionUtils.isEmpty(logsFilters.requestIds()) || logsFilters.requestIds().contains(detail.getRequestId()))
            .filter(detail -> ofTheApplicationsAndPlansSearched(detail, logsFilters))
            .sorted(Comparator.comparing(ConnectionLogDetail::getTimestamp, Comparator.nullsLast(Comparator.reverseOrder())));
    }

    /**
     * The store reads the application and plan a 4.13+ gateway writes on the log, and keeps a log written without them.
     * This double reads them on the request's connection log: a log without one, or a body without its connection
     * log, is kept.
     */
    private boolean ofTheApplicationsAndPlansSearched(ConnectionLogDetail detail, SearchLogsFilters logsFilters) {
        if (CollectionUtils.isEmpty(logsFilters.applicationIds()) && CollectionUtils.isEmpty(logsFilters.planIds())) {
            return true;
        }
        return connectionLogs
            .storage()
            .stream()
            .filter(log -> Objects.equals(log.getRequestId(), detail.getRequestId()))
            .findFirst()
            .map(log -> keptBy(logsFilters.applicationIds(), log.getApplicationId()) && keptBy(logsFilters.planIds(), log.getPlanId()))
            .orElse(true);
    }

    private static boolean keptBy(Set<String> searched, String written) {
        return CollectionUtils.isEmpty(searched) || written == null || searched.contains(written);
    }

    /** The definition versions whose logs the last API connection logs search read. */
    public List<DefinitionVersion> searchedDefinitionVersions() {
        return searchedDefinitionVersions;
    }

    @Override
    public SearchLogsResponse<BaseConnectionLog> searchApplicationConnectionLogs(
        ExecutionContext executionContext,
        String applicationId,
        SearchLogsFilters logsFilters,
        Pageable pageable
    ) {
        var matches = matches(logsFilters.toBuilder().applicationIds(Set.of(applicationId)).build());
        var from = (pageable.getPageNumber() - 1) * pageable.getPageSize();

        return response(matches.size(), rows(matches.logs(), from, from + pageable.getPageSize()), matches);
    }

    @Override
    public Optional<ConnectionLogDetail> searchApiConnectionLog(ExecutionContext executionContext, String apiId, String requestId) {
        Predicate<ConnectionLogDetail> predicate = connectionLog -> true;
        if (null != apiId && !apiId.isEmpty()) {
            predicate = predicate.and(connectionLog -> connectionLog.getApiId().equals(apiId));
        }

        if (null != requestId && !requestId.isEmpty()) {
            predicate = predicate.and(connectionLog -> connectionLog.getRequestId().equals(requestId));
        }

        return connectionLogDetails.storage().stream().filter(predicate).findFirst();
    }

    @Override
    public List<String> searchApiConnectionLogErrorKeys(ExecutionContext executionContext, String apiId, Long from, Long to) {
        var logsFilters = SearchLogsFilters.builder().apiIds(Set.of(apiId)).from(from).to(to).build();
        var predicate = getBaseConnectionLogPredicate(logsFilters);
        return connectionLogs
            .storage()
            .stream()
            .filter(predicate)
            .map(BaseConnectionLog::getErrorKey)
            .filter(StringUtils::hasText)
            .distinct()
            .sorted()
            .toList();
    }

    @Override
    public List<String> searchEnvironmentConnectionLogErrorKeys(
        ExecutionContext executionContext,
        Collection<String> apiIds,
        Long from,
        Long to
    ) {
        return apiIds
            .stream()
            .flatMap(apiId -> searchApiConnectionLogErrorKeys(executionContext, apiId, from, to).stream())
            .distinct()
            .sorted()
            .toList();
    }

    @Override
    public void initWith(List<Object> items) {
        connectionLogs.initWith(items.stream().filter(BaseConnectionLog.class::isInstance).map(BaseConnectionLog.class::cast).toList());
        connectionLogDetails.initWith(
            items.stream().filter(ConnectionLogDetail.class::isInstance).map(ConnectionLogDetail.class::cast).toList()
        );
    }

    public void initWithConnectionLogs(List<BaseConnectionLog> items) {
        connectionLogs.initWith(items);
    }

    public void initWithConnectionLogDetails(List<ConnectionLogDetail> items) {
        connectionLogDetails.initWith(items);
    }

    @Override
    public void reset() {
        connectionLogs.reset();
        connectionLogDetails.reset();
        searchedDefinitionVersions = null;
        bodyMatchLimit = null;
    }

    @Override
    public List<Object> storage() {
        final ArrayList<Object> merge = new ArrayList<>();
        merge.addAll(connectionLogs.storage());
        merge.addAll(connectionLogDetails.storage());
        return merge;
    }

    private static Predicate<BaseConnectionLog> getBaseConnectionLogPredicate(SearchLogsFilters logsFilters) {
        Predicate<BaseConnectionLog> predicate = _ignored -> true;

        if (!CollectionUtils.isEmpty(logsFilters.apiIds())) {
            predicate = predicate.and(connectionLog -> logsFilters.apiIds().contains(connectionLog.getApiId()));
        }

        if (!CollectionUtils.isEmpty(logsFilters.requestIds())) {
            predicate = predicate.and(connectionLog -> logsFilters.requestIds().contains(connectionLog.getRequestId()));
        }

        if (null != logsFilters.from()) {
            predicate = predicate.and(connectionLog -> Instant.parse(connectionLog.getTimestamp()).toEpochMilli() >= logsFilters.from());
        }

        if (null != logsFilters.to()) {
            predicate = predicate.and(connectionLog -> Instant.parse(connectionLog.getTimestamp()).toEpochMilli() <= logsFilters.to());
        }

        if (!CollectionUtils.isEmpty(logsFilters.transactionIds())) {
            predicate = predicate.and(connectionLog -> logsFilters.transactionIds().contains(connectionLog.getTransactionId()));
        }

        if (!CollectionUtils.isEmpty(logsFilters.applicationIds())) {
            predicate = predicate.and(connectionLog -> logsFilters.applicationIds().contains(connectionLog.getApplicationId()));
        }

        if (!CollectionUtils.isEmpty(logsFilters.planIds())) {
            predicate = predicate.and(connectionLog -> logsFilters.planIds().contains(connectionLog.getPlanId()));
        }

        if (!CollectionUtils.isEmpty(logsFilters.methods())) {
            predicate = predicate.and(connectionLog -> logsFilters.methods().contains(connectionLog.getMethod()));
        }

        if (!CollectionUtils.isEmpty(logsFilters.statuses())) {
            predicate = predicate.and(connectionLog -> logsFilters.statuses().contains(connectionLog.getStatus()));
        }

        if (!CollectionUtils.isEmpty(logsFilters.entrypointIds())) {
            predicate = predicate.and(connectionLog -> logsFilters.entrypointIds().contains(connectionLog.getEntrypointId()));
        }

        if (!CollectionUtils.isEmpty(logsFilters.errorKeys())) {
            predicate = predicate.and(
                connectionLog -> connectionLog.getErrorKey() != null && logsFilters.errorKeys().contains(connectionLog.getErrorKey())
            );
        }

        if (!CollectionUtils.isEmpty(logsFilters.apiProductIds())) {
            predicate = predicate.and(connectionLog -> logsFilters.apiProductIds().contains(connectionLog.getApiProductId()));
        }

        if (!CollectionUtils.isEmpty(logsFilters.responseTimeRanges())) {
            predicate = predicate.and(connectionLog ->
                logsFilters
                    .responseTimeRanges()
                    .stream()
                    .anyMatch(
                        range ->
                            (range.to() == null || range.to() >= connectionLog.getGatewayResponseTime()) &&
                            (range.from() == null || range.from() <= connectionLog.getGatewayResponseTime())
                    )
            );
        }

        var uri = logsFilters.uri();
        if (StringUtils.hasLength(uri)) {
            var normalizedUri = getNormalizedUri(uri);
            predicate = predicate.and(connectionLog -> connectionLog.getUri().startsWith(normalizedUri));
        }

        // The request URI is a wildcard pattern with a leading slash; this value is a literal prefix,
        // plus an exact bare host when the typed value is only the default port.
        var endpointMatch = MetricsQuery.Filter.builder().endpoint(logsFilters.endpoint()).build().endpointMatch();
        if (endpointMatch.applies()) {
            predicate = predicate.and(connectionLog -> matchesEndpoint(connectionLog.getEndpoint(), endpointMatch));
        }

        if (!CollectionUtils.isEmpty(logsFilters.additionalMetrics())) {
            for (var condition : logsFilters.additionalMetrics()) {
                predicate = predicate.and(connectionLog -> matches(condition, connectionLog.getAdditionalMetrics()));
            }
        }

        if (!CollectionUtils.isEmpty(logsFilters.dimensions())) {
            for (var condition : logsFilters.dimensions()) {
                predicate = predicate.and(connectionLog -> matchesDimension(condition, connectionLog));
            }
        }

        return predicate;
    }

    private static boolean matchesEndpoint(String stored, MetricsQuery.Filter.EndpointMatch match) {
        if (stored == null) {
            return false;
        }
        return match.prefixes().stream().anyMatch(stored::startsWith) || match.exact().contains(stored);
    }

    /**
     * The stored row keeps host and gateway. Any other dimension is absent here, so it matches nothing:
     * a condition must not leave the row in the result.
     */
    private static boolean matchesDimension(SearchLogsFilters.DimensionCondition condition, BaseConnectionLog connectionLog) {
        var stored = switch (condition.name()) {
            case "HOST" -> connectionLog.getHost();
            case "GATEWAY" -> connectionLog.getGateway();
            default -> null;
        };
        return stored != null && condition.values().contains(stored);
    }

    private static boolean matches(SearchLogsFilters.AdditionalMetricCondition condition, Map<String, Object> additionalMetrics) {
        var rawKey = AdditionalMetricField.parse(condition.name()).orElseThrow().rawKey();
        var value = additionalMetrics == null ? null : additionalMetrics.get(rawKey);
        if (value == null) {
            return false;
        }
        return switch (condition.operator()) {
            case EQ, IN -> condition.values().contains(String.valueOf(value));
            case GTE -> new BigDecimal(value.toString()).compareTo(new BigDecimal(condition.values().getFirst())) >= 0;
            case LTE -> new BigDecimal(value.toString()).compareTo(new BigDecimal(condition.values().getFirst())) <= 0;
        };
    }

    private static @NonNull String getNormalizedUri(String uri) {
        var beginningSlash = uri.startsWith("/") ? "" : "/";
        return beginningSlash + (uri.endsWith("*") ? uri.substring(0, uri.length() - 1) : uri);
    }

    private static Predicate<ConnectionLogDetail> getConnectionLogDetailsPredicate(SearchLogsFilters logsFilters) {
        Predicate<ConnectionLogDetail> predicate = _ignored -> true;

        if (logsFilters.apiIds() != null && !logsFilters.apiIds().isEmpty()) {
            predicate = predicate.and(connectionLog -> logsFilters.apiIds().contains(connectionLog.getApiId()));
        }

        if (null != logsFilters.from()) {
            predicate = predicate.and(connectionLog -> Instant.parse(connectionLog.getTimestamp()).toEpochMilli() >= logsFilters.from());
        }

        if (null != logsFilters.to()) {
            predicate = predicate.and(connectionLog -> Instant.parse(connectionLog.getTimestamp()).toEpochMilli() <= logsFilters.to());
        }

        if (!CollectionUtils.isEmpty(logsFilters.methods())) {
            predicate = predicate.and(
                connectionLog ->
                    connectionLog.getEntrypointRequest() != null &&
                    logsFilters.methods().contains(HttpMethod.valueOf(connectionLog.getEntrypointRequest().getMethod()))
            );
        }

        if (!CollectionUtils.isEmpty(logsFilters.statuses())) {
            predicate = predicate.and(
                connectionLog ->
                    connectionLog.getEntrypointResponse() != null &&
                    logsFilters.statuses().contains(connectionLog.getEntrypointResponse().getStatus())
            );
        }

        if (null != logsFilters.bodyText() && !logsFilters.bodyText().isBlank()) {
            predicate = predicate.and(connectionLogDetail -> {
                if (
                    connectionLogDetail.getEntrypointRequest() != null &&
                    connectionLogDetail.getEntrypointRequest().getBody() != null &&
                    connectionLogDetail.getEntrypointRequest().getBody().contains(logsFilters.bodyText())
                ) {
                    return true;
                }
                if (
                    connectionLogDetail.getEntrypointResponse() != null &&
                    connectionLogDetail.getEntrypointResponse().getBody() != null &&
                    connectionLogDetail.getEntrypointResponse().getBody().contains(logsFilters.bodyText())
                ) {
                    return true;
                }
                if (
                    connectionLogDetail.getEndpointRequest() != null &&
                    connectionLogDetail.getEndpointRequest().getBody() != null &&
                    connectionLogDetail.getEndpointRequest().getBody().contains(logsFilters.bodyText())
                ) {
                    return true;
                }
                return (
                    connectionLogDetail.getEndpointResponse() != null &&
                    connectionLogDetail.getEndpointResponse().getBody() != null &&
                    connectionLogDetail.getEndpointResponse().getBody().contains(logsFilters.bodyText())
                );
            });
        }

        return predicate;
    }

    static class InMemoryConnectionLogs implements InMemoryAlternative<BaseConnectionLog> {

        private final List<BaseConnectionLog> storage = new ArrayList<>();

        @Override
        public void initWith(List<BaseConnectionLog> items) {
            storage.addAll(items);
        }

        @Override
        public void reset() {
            storage.clear();
        }

        @Override
        public List<BaseConnectionLog> storage() {
            return Collections.unmodifiableList(storage);
        }
    }

    static class InMemoryConnectionLogDetails implements InMemoryAlternative<ConnectionLogDetail> {

        private final List<ConnectionLogDetail> storage = new ArrayList<>();

        @Override
        public void initWith(List<ConnectionLogDetail> items) {
            storage.addAll(items);
        }

        @Override
        public void reset() {
            storage.clear();
        }

        @Override
        public List<ConnectionLogDetail> storage() {
            return Collections.unmodifiableList(storage);
        }
    }
}
