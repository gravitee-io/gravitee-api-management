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
package io.gravitee.repository.elasticsearch.v4.log.adapter.connection;

import io.gravitee.common.http.HttpMethod;
import io.gravitee.repository.analytics.engine.api.query.AdditionalMetricField;
import io.gravitee.repository.analytics.engine.api.query.Filter;
import io.gravitee.repository.elasticsearch.utils.ElasticsearchDsl.Aggs;
import io.gravitee.repository.elasticsearch.utils.ElasticsearchDsl.Keys;
import io.gravitee.repository.elasticsearch.utils.ElasticsearchDsl.Limits;
import io.gravitee.repository.elasticsearch.utils.ElasticsearchDsl.Query;
import io.gravitee.repository.elasticsearch.utils.ElasticsearchDsl.Tokens;
import io.gravitee.repository.elasticsearch.v4.analytics.engine.adapter.EndUserClause;
import io.gravitee.repository.elasticsearch.v4.analytics.engine.adapter.HTTPFieldResolver;
import io.gravitee.repository.elasticsearch.v4.analytics.engine.adapter.api.FieldResolver;
import io.gravitee.repository.elasticsearch.v4.shared.ConnectionEndFirst;
import io.gravitee.repository.elasticsearch.v4.shared.EntrypointScopeClause;
import io.gravitee.repository.elasticsearch.v4.shared.StatusCodeGroups;
import io.gravitee.repository.log.v4.model.connection.IpAddressLiterals;
import io.gravitee.repository.log.v4.model.connection.MetricsQuery;
import io.gravitee.repository.log.v4.model.connection.NativeApiMetricKeys;
import io.gravitee.repository.log.v4.model.connection.NativeFailureOriginRules;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import java.util.*;
import org.springframework.util.CollectionUtils;

public class SearchMetricsQueryAdapter {

    private static final String NATIVE_CONNECTION_STATUS_FIELD =
        RequestV2MetricsV4Fields.ADDITIONAL_METRICS + "." + NativeApiMetricKeys.CONNECTION_STATUS;
    private static final String FAILURE_SIDE_FIELD = RequestV2MetricsV4Fields.ADDITIONAL_METRICS + "." + NativeApiMetricKeys.FAILURE_SIDE;
    private static final String NATIVE_CLIENT_ID_FIELD = RequestV2MetricsV4Fields.ADDITIONAL_METRICS + "." + NativeApiMetricKeys.CLIENT_ID;
    private static final String NATIVE_CLIENT_SOFTWARE_NAME_FIELD =
        RequestV2MetricsV4Fields.ADDITIONAL_METRICS + "." + NativeApiMetricKeys.CLIENT_SOFTWARE_NAME;
    private static final String NATIVE_CLIENT_SOFTWARE_VERSION_FIELD =
        RequestV2MetricsV4Fields.ADDITIONAL_METRICS + "." + NativeApiMetricKeys.CLIENT_SOFTWARE_VERSION;
    private static final String NATIVE_PRINCIPAL_FIELD = RequestV2MetricsV4Fields.ADDITIONAL_METRICS + "." + NativeApiMetricKeys.PRINCIPAL;
    // The request documents analytics reads too: an additional metric field resolves here as it does there.
    private static final FieldResolver REQUEST_FIELDS = new HTTPFieldResolver();
    /** Fields every v4-metrics template maps as {@code ip}. Same set as {@code FilterValuesQueryAdapter}. */
    private static final Set<String> IP_FIELDS = Set.of(RequestV2MetricsV4Fields.REMOTE_ADDRESS);

    public static final String CONNECTIONS_AGGREGATION = "connections";
    private static final String REQUEST_ID_FIELD = RequestV2MetricsV4Fields.REQUEST_ID.v4Metrics();

    private SearchMetricsQueryAdapter() {}

    /**
     * The same page, one row per connection: a message API connection writes an opening and an end, and only the
     * end is shown once there is one. The total then counts connections rather than documents — approximately
     * past {@value Limits#MAX_CARDINALITY_PRECISION}, which is beyond the deepest page a search can reach.
     *
     * <p>v4 indices only: collapsing fails on an index that does not map {@code request-id}, the v2 one among them.
     */
    public static String adaptOnePerConnection(MetricsQuery query) {
        var search = new JsonObject(adapt(query));
        search.put("sort", buildOnePerConnectionSort(query));
        search.put("collapse", JsonObject.of("field", REQUEST_ID_FIELD));
        if (query.isCountTotal()) {
            search.put(
                Keys.AGGS,
                JsonObject.of(
                    CONNECTIONS_AGGREGATION,
                    JsonObject.of(
                        Aggs.CARDINALITY,
                        JsonObject.of(Tokens.FIELD, REQUEST_ID_FIELD, Aggs.PRECISION_THRESHOLD, Limits.MAX_CARDINALITY_PRECISION)
                    )
                )
            );
        }
        return search.encode();
    }

    public static String adapt(MetricsQuery query) {
        var jsonContent = new HashMap<String, Object>();
        int from = (query.getPage() - 1) * query.getSize();
        jsonContent.put(Keys.FROM, from);
        jsonContent.put(Keys.SIZE, sizeWithinMaxRows(query, from));
        if (!query.isCountTotal()) {
            jsonContent.put(Keys.TRACK_TOTAL_HITS, false);
        }

        var esQuery = buildElasticQuery(query.getFilter());
        if (esQuery != null) {
            jsonContent.put("query", esQuery);
        }
        jsonContent.put("sort", buildSort());

        return new JsonObject(jsonContent).encode();
    }

    /**
     * The offset is computed on the requested size and only the size is cut: cutting first would move the offset of a
     * last page, and a page ending past the window is refused by Elasticsearch.
     */
    private static int sizeWithinMaxRows(MetricsQuery query, int from) {
        if (query.getMaxRows() == null) {
            return query.getSize();
        }
        if (from >= query.getMaxRows()) {
            throw new IllegalArgumentException(
                "Page " +
                    query.getPage() +
                    " of " +
                    query.getSize() +
                    " rows starts at row " +
                    from +
                    ", at or past the last row served (" +
                    query.getMaxRows() +
                    ")"
            );
        }
        return Math.min(query.getSize(), query.getMaxRows() - from);
    }

    private static JsonObject buildElasticQuery(MetricsQuery.Filter filter) {
        if (filter == null) {
            return null;
        }

        var mustFilterList = new ArrayList<JsonObject>();

        addApisFilter(filter, mustFilterList);

        addTrafficScopeFilter(filter, mustFilterList);

        addApiProductIdsFilter(filter, mustFilterList);

        addFromAndToFilters(filter, mustFilterList);

        addApplicationsFilter(filter, mustFilterList);

        addPlansFilter(filter, mustFilterList);

        addHttpMethodsFilter(filter, mustFilterList);

        addMcpMethodsFilter(filter, mustFilterList);

        addStatusesFilter(filter, mustFilterList);

        addStatusRangesFilter(filter, mustFilterList);

        addStatusCodeGroupsFilter(filter, mustFilterList);

        addEntrypointFilter(filter, mustFilterList);

        addRequestIdsFilter(filter, mustFilterList);

        addTransactionIdsFilter(filter, mustFilterList);

        addUriFilter(filter, mustFilterList);

        addEndpointFilter(filter, mustFilterList);

        addDimensionFilters(filter, mustFilterList);

        addErrorKeysFilter(filter, mustFilterList);

        addResponseTimeRangesFilter(filter, mustFilterList);

        addUsersFilter(filter, mustFilterList);
        addLlmProxyModelsFilter(filter, mustFilterList);

        addLlmProxyProvidersFilter(filter, mustFilterList);

        addMcpProxyToolsFilter(filter, mustFilterList);

        addMcpProxyResourcesFilter(filter, mustFilterList);

        addMcpProxyPromptsFilter(filter, mustFilterList);

        addNativeConnectionStatusesFilter(filter, mustFilterList);
        addNativeClientIdsFilter(filter, mustFilterList);
        addNativeClientSoftwareNamesFilter(filter, mustFilterList);
        addNativeClientSoftwareVersionsFilter(filter, mustFilterList);
        addNativePrincipalsFilter(filter, mustFilterList);

        addFailureOriginsFilter(filter, mustFilterList);

        addTenantsFilter(filter, mustFilterList);

        addAdditionalMetricsFilter(filter, mustFilterList);

        if (!mustFilterList.isEmpty()) {
            return JsonObject.of("bool", JsonObject.of("must", new JsonArray(mustFilterList)));
        }

        return null;
    }

    private static void addApisFilter(MetricsQuery.Filter filter, List<JsonObject> mustFilterList) {
        if (!CollectionUtils.isEmpty(filter.getApiIds())) {
            mustFilterList.add(buildV2AndV4Terms(RequestV2MetricsV4Fields.API_ID, filter.getApiIds()));
        }
    }

    /** Same selection as the analytics traffic scope; v2 documents carry no entrypoint, so only the API arm reaches them. */
    private static void addTrafficScopeFilter(MetricsQuery.Filter filter, List<JsonObject> mustFilterList) {
        if (filter.getTrafficScope() != null) {
            mustFilterList.add(
                EntrypointScopeClause.trafficScope(filter.getTrafficScope(), apiIds ->
                    buildV2AndV4Terms(RequestV2MetricsV4Fields.API_ID, apiIds)
                )
            );
        }
    }

    private static void addApiProductIdsFilter(MetricsQuery.Filter filter, List<JsonObject> mustFilterList) {
        if (!CollectionUtils.isEmpty(filter.getApiProductIds())) {
            // API product ID exists only in the v4 metrics index — use buildV4Terms, not buildV2AndV4Terms
            mustFilterList.add(buildV4Terms(RequestV2MetricsV4Fields.API_PRODUCT_ID, filter.getApiProductIds()));
        }
    }

    private static void addRequestIdsFilter(MetricsQuery.Filter filter, List<JsonObject> mustFilterList) {
        if (!CollectionUtils.isEmpty(filter.getRequestIds())) {
            mustFilterList.add(buildV2AndV4Terms(RequestV2MetricsV4Fields.REQUEST_ID, filter.getRequestIds()));
        }
    }

    private static void addTransactionIdsFilter(MetricsQuery.Filter filter, List<JsonObject> mustFilterList) {
        if (!CollectionUtils.isEmpty(filter.getTransactionIds())) {
            mustFilterList.add(buildV2AndV4Terms(RequestV2MetricsV4Fields.TRANSACTION_ID, filter.getTransactionIds()));
        }
    }

    private static void addUriFilter(MetricsQuery.Filter filter, List<JsonObject> mustFilterList) {
        String uriKeyword = filter.getUri();
        if (uriKeyword != null && !uriKeyword.isBlank()) {
            String beginningSlash = uriKeyword.startsWith("/") ? "" : "/";
            String endingWildcard = uriKeyword.endsWith("*") ? "" : "*";

            String fullUri = beginningSlash + uriKeyword + endingWildcard;

            mustFilterList.add(JsonObject.of("wildcard", JsonObject.of(RequestV2MetricsV4Fields.URI, fullUri)));
        }
    }

    /**
     * Exact match on the field the analytics search reads for that catalog name. One value is a term, several are terms.
     * HTTP Path is {@code path-info.keyword}, so a term is the whole path, not a prefix.
     */
    private static void addDimensionFilters(MetricsQuery.Filter filter, List<JsonObject> mustFilterList) {
        if (CollectionUtils.isEmpty(filter.getDimensions())) {
            return;
        }
        for (var condition : filter.getDimensions()) {
            var values = condition
                .values()
                .stream()
                .filter(value -> value != null && !value.isBlank())
                .toList();
            if (values.isEmpty()) {
                throw new IllegalArgumentException("Dimension " + condition.name() + " needs a value");
            }
            var field = REQUEST_FIELDS.fromFilter(Filter.Name.valueOf(condition.name()));
            if (IP_FIELDS.contains(field) && values.stream().anyMatch(value -> !IpAddressLiterals.isLiteral(value))) {
                // Same fail-closed rule as the gamma adapter: a malformed ip term must not reach Elasticsearch.
                throw new IllegalArgumentException("Dimension " + condition.name() + " needs an IP address");
            }
            switch (condition.operator()) {
                case EQ -> mustFilterList.add(JsonObject.of(Query.TERM, JsonObject.of(field, values.getFirst())));
                case IN -> mustFilterList.add(JsonObject.of(Tokens.TERMS, JsonObject.of(field, new JsonArray(values))));
                default -> throw new IllegalArgumentException(
                    "Dimension " + condition.name() + " matches values exactly; " + condition.operator() + " does not apply"
                );
            }
        }
    }

    // Literal prefix of the absolute backend URI. No leading slash and no trailing wildcard.
    // A bare host is a term, because a prefix of it would also match a longer host name.
    private static void addEndpointFilter(MetricsQuery.Filter filter, List<JsonObject> mustFilterList) {
        MetricsQuery.Filter.EndpointMatch match = filter.endpointMatch();
        if (!match.applies()) {
            return;
        }
        String field = RequestV2MetricsV4Fields.ENDPOINT.v4Metrics();
        if (match.prefixes().size() == 1 && match.exact().isEmpty()) {
            mustFilterList.add(endpointPrefix(field, match.prefixes().getFirst()));
            return;
        }
        JsonArray should = new JsonArray();
        for (String prefix : match.prefixes()) {
            should.add(endpointPrefix(field, prefix));
        }
        for (String exact : match.exact()) {
            should.add(JsonObject.of(Query.TERM, JsonObject.of(field, exact)));
        }
        mustFilterList.add(JsonObject.of(Keys.BOOL, JsonObject.of(Query.SHOULD, should, Query.MINIMUM_SHOULD_MATCH, 1)));
    }

    private static JsonObject endpointPrefix(String field, String value) {
        return JsonObject.of(Query.PREFIX, JsonObject.of(field, value));
    }

    private static void addErrorKeysFilter(MetricsQuery.Filter filter, List<JsonObject> mustFilterList) {
        if (!CollectionUtils.isEmpty(filter.getErrorKeys())) {
            mustFilterList.add(JsonObject.of("terms", JsonObject.of(RequestV2MetricsV4Fields.ERROR_KEY, filter.getErrorKeys().toArray())));
        }
    }

    /**
     * The gateway reports the tenant under the same {@code tenant} keyword in both the v2 request and the v4
     * metrics index, so a single terms clause covers them — no v2/v4 should needed.
     */
    private static void addTenantsFilter(MetricsQuery.Filter filter, List<JsonObject> mustFilterList) {
        if (!CollectionUtils.isEmpty(filter.getTenants())) {
            mustFilterList.add(JsonObject.of("terms", JsonObject.of(RequestV2MetricsV4Fields.TENANT, filter.getTenants().toArray())));
        }
    }

    /**
     * One clause per condition, but the bounds of a number field, merged into one range. No native guard: native
     * documents carry the map like any other, so a condition narrows them alike.
     */
    private static void addAdditionalMetricsFilter(MetricsQuery.Filter filter, List<JsonObject> mustFilterList) {
        if (CollectionUtils.isEmpty(filter.getAdditionalMetrics())) {
            return;
        }
        var boundsByField = new LinkedHashMap<String, JsonObject>();
        for (var condition : filter.getAdditionalMetrics()) {
            var field = REQUEST_FIELDS.fromAdditionalMetric(condition.field());
            var values = condition
                .values()
                .stream()
                .map(value -> typedValue(condition.field(), value))
                .toList();
            switch (condition.operator()) {
                case EQ -> mustFilterList.add(JsonObject.of(Query.TERM, JsonObject.of(field, values.getFirst())));
                case IN -> mustFilterList.add(JsonObject.of(Tokens.TERMS, JsonObject.of(field, new JsonArray(values))));
                case GTE -> boundsByField.computeIfAbsent(field, _ -> new JsonObject()).put(Query.GTE, values.getFirst());
                case LTE -> boundsByField.computeIfAbsent(field, _ -> new JsonObject()).put(Query.LTE, values.getFirst());
            }
        }
        boundsByField.forEach((field, bounds) -> mustFilterList.add(JsonObject.of(Query.RANGE, JsonObject.of(field, bounds))));
    }

    // Each value is read with the type its field is indexed with: a number compares as one, decimals only on a double.
    // A number is read trimmed, as the validator reads it; a keyword is matched as written.
    private static Object typedValue(AdditionalMetricField field, String value) {
        return switch (field.valueType()) {
            case KEYWORD -> value;
            case LONG, INT -> Long.parseLong(value.trim());
            case DOUBLE -> Double.parseDouble(value.trim());
            case BOOL -> Boolean.parseBoolean(value);
            case STRING, JSON -> throw new IllegalArgumentException(
                "Additional metric " + field.name() + " is indexed as text: no filter applies"
            );
        };
    }

    /**
     * An {@link MetricsQuery.Filter.EntrypointScope} replaces the ids: the default scope excludes, an explicit
     * condition is exact. Without one, the legacy predicate applies unchanged for the Console runtime logs and
     * the v2 environment logs: the ids as terms, plus the documents written without an entrypoint id.
     */
    private static void addEntrypointFilter(MetricsQuery.Filter filter, List<JsonObject> mustFilterList) {
        var scope = filter.getEntrypointScope();
        if (scope != null) {
            mustFilterList.add(
                switch (scope.kind()) {
                    case EXCLUDING -> EntrypointScopeClause.excluding(scope.ids());
                    case EXACTLY -> EntrypointScopeClause.exactly(scope.ids());
                }
            );
            return;
        }
        if (!CollectionUtils.isEmpty(filter.getEntrypointIds())) {
            var termsFilter = JsonObject.of(
                "terms",
                JsonObject.of(RequestV2MetricsV4Fields.ENTRYPOINT_ID.v4Metrics(), filter.getEntrypointIds())
            );
            var fieldMissingFilter = JsonObject.of(
                "bool",
                JsonObject.of(
                    "must_not",
                    JsonObject.of("exists", JsonObject.of("field", RequestV2MetricsV4Fields.ENTRYPOINT_ID.v4Metrics()))
                )
            );
            mustFilterList.add(
                JsonObject.of("bool", JsonObject.of("should", JsonArray.of(termsFilter, fieldMissingFilter), "minimum_should_match", 1))
            );
        }
    }

    private static void addStatusesFilter(MetricsQuery.Filter filter, List<JsonObject> mustFilterList) {
        if (!CollectionUtils.isEmpty(filter.getStatuses())) {
            mustFilterList.add(JsonObject.of("terms", JsonObject.of(RequestV2MetricsV4Fields.STATUS, filter.getStatuses())));
        }
    }

    private static void addHttpMethodsFilter(MetricsQuery.Filter filter, List<JsonObject> mustFilterList) {
        if (!CollectionUtils.isEmpty(filter.getMethods())) {
            mustFilterList.add(
                buildV2AndV4Terms(RequestV2MetricsV4Fields.HTTP_METHOD, filter.getMethods().stream().map(HttpMethod::code).toList())
            );
        }
    }

    private static void addMcpMethodsFilter(MetricsQuery.Filter filter, List<JsonObject> mustFilterList) {
        if (!CollectionUtils.isEmpty(filter.getMcpMethods())) {
            mustFilterList.add(buildV4Terms(RequestV2MetricsV4Fields.MCP_METHOD, filter.getMcpMethods()));
        }
    }

    private static void addPlansFilter(MetricsQuery.Filter filter, List<JsonObject> mustFilterList) {
        if (!CollectionUtils.isEmpty(filter.getPlanIds())) {
            mustFilterList.add(buildV2AndV4Terms(RequestV2MetricsV4Fields.PLAN_ID, filter.getPlanIds()));
        }
    }

    private static void addApplicationsFilter(MetricsQuery.Filter filter, List<JsonObject> mustFilterList) {
        if (!CollectionUtils.isEmpty(filter.getApplicationIds())) {
            mustFilterList.add(buildV2AndV4Terms(RequestV2MetricsV4Fields.APPLICATION_ID, filter.getApplicationIds()));
        }
    }

    private static void addStatusRangesFilter(MetricsQuery.Filter filter, List<JsonObject> mustFilterList) {
        if (!CollectionUtils.isEmpty(filter.getStatusRanges())) {
            if (filter.getStatusRanges().size() == 1) {
                var range = filter.getStatusRanges().getFirst();
                mustFilterList.add(StatusCodeGroups.rangeForBounds(RequestV2MetricsV4Fields.STATUS, range.getGte(), range.getLte()));
            } else {
                var ranges = new JsonArray();
                for (var range : filter.getStatusRanges()) {
                    ranges.add(StatusCodeGroups.rangeForBounds(RequestV2MetricsV4Fields.STATUS, range.getGte(), range.getLte()));
                }
                mustFilterList.add(JsonObject.of("bool", JsonObject.of("should", ranges, "minimum_should_match", 1)));
            }
        }
    }

    private static void addStatusCodeGroupsFilter(MetricsQuery.Filter filter, List<JsonObject> mustFilterList) {
        if (!CollectionUtils.isEmpty(filter.getStatusCodeGroups())) {
            mustFilterList.add(StatusCodeGroups.shouldForGroups(RequestV2MetricsV4Fields.STATUS, filter.getStatusCodeGroups()));
        }
    }

    private static void addUsersFilter(MetricsQuery.Filter filter, List<JsonObject> mustFilterList) {
        if (!CollectionUtils.isEmpty(filter.getUsers())) {
            mustFilterList.add(EndUserClause.of(RequestV2MetricsV4Fields.USER.v4Metrics(), filter.getUsers()));
        }
    }

    private static void addLlmProxyModelsFilter(MetricsQuery.Filter filter, List<JsonObject> mustFilterList) {
        if (!CollectionUtils.isEmpty(filter.getLlmProxyModels())) {
            mustFilterList.add(buildV4Terms(RequestV2MetricsV4Fields.LLM_PROXY_MODEL, filter.getLlmProxyModels()));
        }
    }

    private static void addLlmProxyProvidersFilter(MetricsQuery.Filter filter, List<JsonObject> mustFilterList) {
        if (!CollectionUtils.isEmpty(filter.getLlmProxyProviders())) {
            mustFilterList.add(buildV4Terms(RequestV2MetricsV4Fields.LLM_PROXY_PROVIDER, filter.getLlmProxyProviders()));
        }
    }

    private static void addMcpProxyToolsFilter(MetricsQuery.Filter filter, List<JsonObject> mustFilterList) {
        if (!CollectionUtils.isEmpty(filter.getMcpProxyTools())) {
            mustFilterList.add(buildV4Terms(RequestV2MetricsV4Fields.MCP_PROXY_TOOL, filter.getMcpProxyTools()));
        }
    }

    private static void addMcpProxyResourcesFilter(MetricsQuery.Filter filter, List<JsonObject> mustFilterList) {
        if (!CollectionUtils.isEmpty(filter.getMcpProxyResources())) {
            mustFilterList.add(buildV4Terms(RequestV2MetricsV4Fields.MCP_PROXY_RESOURCE, filter.getMcpProxyResources()));
        }
    }

    private static void addMcpProxyPromptsFilter(MetricsQuery.Filter filter, List<JsonObject> mustFilterList) {
        if (!CollectionUtils.isEmpty(filter.getMcpProxyPrompts())) {
            mustFilterList.add(buildV4Terms(RequestV2MetricsV4Fields.MCP_PROXY_PROMPT, filter.getMcpProxyPrompts()));
        }
    }

    /**
     * Kafka {@code client.id}. Exact terms rather than a prefix: the value is a keyword in
     * {@code additional-metrics}, and the attribution an operator follows is the whole id, not a stem.
     */
    private static void addNativeClientIdsFilter(MetricsQuery.Filter filter, List<JsonObject> mustFilterList) {
        if (!CollectionUtils.isEmpty(filter.getNativeClientIds())) {
            mustFilterList.add(JsonObject.of("terms", JsonObject.of(NATIVE_CLIENT_ID_FIELD, filter.getNativeClientIds().toArray())));
        }
    }

    /**
     * KIP-511 client library name — the fleet question, "who is still on librdkafka?". Equality only, like
     * the version below: ordering a version string is meaningless on a keyword, but selecting one is not.
     */
    private static void addNativeClientSoftwareNamesFilter(MetricsQuery.Filter filter, List<JsonObject> mustFilterList) {
        if (!CollectionUtils.isEmpty(filter.getNativeClientSoftwareNames())) {
            mustFilterList.add(
                JsonObject.of("terms", JsonObject.of(NATIVE_CLIENT_SOFTWARE_NAME_FIELD, filter.getNativeClientSoftwareNames().toArray()))
            );
        }
    }

    /**
     * KIP-511 client library version. Narrows a library rather than standing on its own: several clients
     * share version numbers, so a version alone identifies nothing.
     */
    private static void addNativeClientSoftwareVersionsFilter(MetricsQuery.Filter filter, List<JsonObject> mustFilterList) {
        if (!CollectionUtils.isEmpty(filter.getNativeClientSoftwareVersions())) {
            mustFilterList.add(
                JsonObject.of(
                    "terms",
                    JsonObject.of(NATIVE_CLIENT_SOFTWARE_VERSION_FIELD, filter.getNativeClientSoftwareVersions().toArray())
                )
            );
        }
    }

    /** Authenticated Kafka principal, present only on connections the broker or an OAuth2/JWT plan validated. */
    private static void addNativePrincipalsFilter(MetricsQuery.Filter filter, List<JsonObject> mustFilterList) {
        if (!CollectionUtils.isEmpty(filter.getNativePrincipals())) {
            mustFilterList.add(JsonObject.of("terms", JsonObject.of(NATIVE_PRINCIPAL_FIELD, filter.getNativePrincipals().toArray())));
        }
    }

    private static void addNativeConnectionStatusesFilter(MetricsQuery.Filter filter, List<JsonObject> mustFilterList) {
        if (!CollectionUtils.isEmpty(filter.getNativeConnectionStatuses())) {
            // Native Kafka connection status only exists in v4-metrics documents, under additional-metrics
            mustFilterList.add(
                JsonObject.of("terms", JsonObject.of(NATIVE_CONNECTION_STATUS_FIELD, filter.getNativeConnectionStatuses().toArray()))
            );
        }
    }

    /**
     * Translates requested failure origins into boolean predicates over the error key and the
     * native connection status, mirroring the classification order of
     * {@link NativeFailureOriginRules} (client keys -> broker keys/prefixes -> internal -> phase
     * fallback). Requested origins are OR'ed together.
     */
    private static void addFailureOriginsFilter(MetricsQuery.Filter filter, List<JsonObject> mustFilterList) {
        if (CollectionUtils.isEmpty(filter.getFailureOrigins())) {
            return;
        }
        var perOrigin = new ArrayList<JsonObject>();
        for (String origin : filter.getFailureOrigins()) {
            var predicate = failureOriginPredicate(origin);
            if (predicate != null) {
                perOrigin.add(predicate);
            }
        }
        if (!perOrigin.isEmpty()) {
            // Native-document guard: failure origins are a native Kafka concept — without it,
            // NONE/UNKNOWN would match successful/errored HTTP rows in a mixed scope.
            mustFilterList.add(
                JsonObject.of(
                    "bool",
                    JsonObject.of(
                        "must",
                        JsonArray.of(hasNativeConnectionStatus()),
                        "should",
                        new JsonArray(perOrigin),
                        "minimum_should_match",
                        1
                    )
                )
            );
        }
    }

    private static JsonObject failureOriginPredicate(String origin) {
        return switch (origin) {
            case "NONE" -> JsonObject.of(
                "bool",
                JsonObject.of("must_not", JsonArray.of(hasErrorKey(), internalStatus(), knownFailureSide()))
            );
            case "CLIENT_TO_GATEWAY" -> explicitSideOrHeuristic(
                NativeFailureOriginRules.FAILURE_SIDE_DOWNSTREAM,
                JsonObject.of(
                    "bool",
                    JsonObject.of(
                        "must",
                        JsonArray.of(hasErrorKey()),
                        "should",
                        JsonArray.of(
                            clientSideKeys(),
                            // Unclassified key reported during connection establishment: client side.
                            JsonObject.of(
                                "bool",
                                JsonObject.of(
                                    "must",
                                    JsonArray.of(connectionErrorStatus()),
                                    "must_not",
                                    JsonArray.of(brokerSideKeys(), internalErrorKey(), internalStatus())
                                )
                            )
                        ),
                        "minimum_should_match",
                        1
                    )
                )
            );
            case "GATEWAY_TO_BROKER" -> explicitSideOrHeuristic(
                NativeFailureOriginRules.FAILURE_SIDE_UPSTREAM,
                JsonObject.of("bool", JsonObject.of("must", JsonArray.of(hasErrorKey(), brokerSideKeys())))
            );
            case "GATEWAY_INTERNAL" -> explicitSideOrHeuristic(
                NativeFailureOriginRules.FAILURE_SIDE_INTERNAL,
                JsonObject.of(
                    "bool",
                    JsonObject.of(
                        "should",
                        JsonArray.of(
                            JsonObject.of(
                                "bool",
                                JsonObject.of(
                                    "must",
                                    JsonArray.of(
                                        hasErrorKey(),
                                        JsonObject.of(
                                            "bool",
                                            JsonObject.of(
                                                "should",
                                                JsonArray.of(internalErrorKey(), internalStatus()),
                                                "minimum_should_match",
                                                1
                                            )
                                        )
                                    ),
                                    "must_not",
                                    JsonArray.of(clientSideKeys(), brokerSideKeys())
                                )
                            ),
                            JsonObject.of(
                                "bool",
                                JsonObject.of("must", JsonArray.of(internalStatus()), "must_not", JsonArray.of(hasErrorKey()))
                            )
                        ),
                        "minimum_should_match",
                        1
                    )
                )
            );
            // Heuristically undecidable AND no explicit side written by the gateway.
            case "UNKNOWN" -> JsonObject.of(
                "bool",
                JsonObject.of(
                    "must",
                    JsonArray.of(hasErrorKey()),
                    "must_not",
                    JsonArray.of(
                        knownFailureSide(),
                        clientSideKeys(),
                        brokerSideKeys(),
                        internalErrorKey(),
                        internalStatus(),
                        connectionErrorStatus()
                    )
                )
            );
            default -> null;
        };
    }

    /**
     * The gateway-written failure side is authoritative when present; documents without one — or
     * with a side value this version does not know — fall back to the heuristic predicate,
     * mirroring the display path's fallback for unrecognized sides.
     */
    private static JsonObject explicitSideOrHeuristic(String side, JsonObject heuristic) {
        var explicit = JsonObject.of("term", JsonObject.of(FAILURE_SIDE_FIELD, side));
        var withoutKnownSide = JsonObject.of(
            "bool",
            JsonObject.of("must", JsonArray.of(heuristic), "must_not", JsonArray.of(knownFailureSide()))
        );
        return JsonObject.of("bool", JsonObject.of("should", JsonArray.of(explicit, withoutKnownSide), "minimum_should_match", 1));
    }

    /** Matches documents whose failure side is one of the values this version can route explicitly. */
    private static JsonObject knownFailureSide() {
        return JsonObject.of(
            "terms",
            JsonObject.of(
                FAILURE_SIDE_FIELD,
                new JsonArray(
                    List.of(
                        NativeFailureOriginRules.FAILURE_SIDE_DOWNSTREAM,
                        NativeFailureOriginRules.FAILURE_SIDE_UPSTREAM,
                        NativeFailureOriginRules.FAILURE_SIDE_INTERNAL
                    )
                )
            )
        );
    }

    private static JsonObject hasNativeConnectionStatus() {
        return JsonObject.of("exists", JsonObject.of("field", NATIVE_CONNECTION_STATUS_FIELD));
    }

    private static JsonObject hasErrorKey() {
        return JsonObject.of("exists", JsonObject.of("field", RequestV2MetricsV4Fields.ERROR_KEY));
    }

    private static JsonObject clientSideKeys() {
        return JsonObject.of(
            "terms",
            JsonObject.of(RequestV2MetricsV4Fields.ERROR_KEY, NativeFailureOriginRules.CLIENT_SIDE_ERROR_KEYS.toArray())
        );
    }

    private static JsonObject brokerSideKeys() {
        var branches = new ArrayList<JsonObject>();
        branches.add(
            JsonObject.of(
                "terms",
                JsonObject.of(RequestV2MetricsV4Fields.ERROR_KEY, NativeFailureOriginRules.BROKER_SIDE_ERROR_KEYS.toArray())
            )
        );
        for (String prefix : NativeFailureOriginRules.BROKER_SIDE_ERROR_KEY_PREFIXES) {
            branches.add(JsonObject.of("prefix", JsonObject.of(RequestV2MetricsV4Fields.ERROR_KEY, prefix)));
        }
        return JsonObject.of("bool", JsonObject.of("should", new JsonArray(branches), "minimum_should_match", 1));
    }

    private static JsonObject internalErrorKey() {
        return JsonObject.of("term", JsonObject.of(RequestV2MetricsV4Fields.ERROR_KEY, NativeFailureOriginRules.UNKNOWN_SERVER_ERROR_KEY));
    }

    private static JsonObject internalStatus() {
        return JsonObject.of("term", JsonObject.of(NATIVE_CONNECTION_STATUS_FIELD, NativeFailureOriginRules.INTERNAL_ERROR_STATUS));
    }

    private static JsonObject connectionErrorStatus() {
        return JsonObject.of("term", JsonObject.of(NATIVE_CONNECTION_STATUS_FIELD, NativeFailureOriginRules.CONNECTION_ERROR_STATUS));
    }

    private static void addResponseTimeRangesFilter(MetricsQuery.Filter filter, List<JsonObject> mustFilterList) {
        if (!CollectionUtils.isEmpty(filter.getResponseTimeRanges())) {
            var responseTimeRanges = new ArrayList<JsonObject>();
            filter
                .getResponseTimeRanges()
                .forEach(responseTimeRange -> {
                    var rangeJsonObject = new JsonObject();
                    if (responseTimeRange.getFrom() != null) {
                        rangeJsonObject.put("gte", responseTimeRange.getFrom());
                    }
                    if (responseTimeRange.getTo() != null) {
                        rangeJsonObject.put("lte", new Date(responseTimeRange.getTo()));
                    }

                    responseTimeRanges.add(
                        JsonObject.of("range", JsonObject.of(RequestV2MetricsV4Fields.GATEWAY_RESPONSE_TIME.v2Request(), rangeJsonObject))
                    );
                    responseTimeRanges.add(
                        JsonObject.of("range", JsonObject.of(RequestV2MetricsV4Fields.GATEWAY_RESPONSE_TIME.v4Metrics(), rangeJsonObject))
                    );
                });

            mustFilterList.add(buildShould(responseTimeRanges));
        }
    }

    private static void addFromAndToFilters(MetricsQuery.Filter filter, List<JsonObject> mustFilterList) {
        if (filter.getFrom() != null || filter.getTo() != null) {
            var timestampJsonObject = new JsonObject();
            if (filter.getFrom() != null) {
                timestampJsonObject.put("gte", filter.getFrom());
            }
            if (filter.getTo() != null) {
                timestampJsonObject.put("lte", new Date(filter.getTo()));
            }
            mustFilterList.add(JsonObject.of("range", JsonObject.of(RequestV2MetricsV4Fields.TIMESTAMP, timestampJsonObject)));
        }
    }

    // A search sorts without a request-id tie-break (APIM-15376): a key on that high-cardinality keyword defeats
    // Elasticsearch's skipping of non-competitive hits and times out on large ranges in cold indices. Requests sharing a
    // millisecond may then repeat or be skipped across from/size page boundaries, each shard copy ordering them its own way.
    // An export page, cut at maxRows, ends on that tie-break all the same: an export promises every row, and a timeout
    // fails it visibly where a skipped row would leave the file short without anyone seeing it.
    private static JsonArray buildSort() {
        return JsonArray.of(JsonObject.of(RequestV2MetricsV4Fields.TIMESTAMP, JsonObject.of("order", "desc")));
    }

    private static JsonArray buildOnePerConnectionSort(MetricsQuery query) {
        var sort = buildSort().add(ConnectionEndFirst.sort());
        if (query.getMaxRows() != null) {
            sort.add(JsonObject.of(REQUEST_ID_FIELD, JsonObject.of("order", "desc")));
        }
        return sort;
    }

    private static JsonObject buildV4Terms(RequestV2MetricsV4Fields.Field field, Collection<?> value) {
        return JsonObject.of("terms", JsonObject.of(field.v4Metrics(), value.toArray()));
    }

    private static JsonObject buildV2AndV4Terms(RequestV2MetricsV4Fields.Field field, Collection<?> value) {
        var terms = new ArrayList<JsonObject>();
        terms.add(JsonObject.of("terms", JsonObject.of(field.v2Request(), value.toArray())));
        terms.add(JsonObject.of("terms", JsonObject.of(field.v4Metrics(), value.toArray())));
        return buildShould(terms);
    }

    private static JsonObject buildShould(List<JsonObject> terms) {
        return JsonObject.of("bool", JsonObject.of("should", JsonArray.of(terms.toArray())));
    }
}
