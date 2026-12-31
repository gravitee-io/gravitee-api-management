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
package io.gravitee.apim.infra.query_service.analytics_engine;

import io.gravitee.apim.core.analytics_engine.model.AdditionalMetricName;
import io.gravitee.apim.core.analytics_engine.model.FilterName;
import io.gravitee.apim.core.analytics_engine.model.FilterSpec;
import io.gravitee.apim.core.analytics_engine.model.FilterValue;
import io.gravitee.apim.core.analytics_engine.model.FilterValuesPage;
import io.gravitee.apim.core.analytics_engine.model.TrafficScope;
import io.gravitee.apim.core.analytics_engine.query_service.FilterValuesQueryService;
import io.gravitee.repository.common.query.QueryContext;
import io.gravitee.repository.log.v4.api.AnalyticsRepository;
import io.gravitee.repository.log.v4.model.analytics.FilterValuesQuery;
import io.gravitee.repository.log.v4.model.analytics.FilterValuesResult;
import io.gravitee.repository.log.v4.model.connection.NativeApiMetricKeys;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

@Service
public class FilterValuesQueryServiceImpl implements FilterValuesQueryService {

    /** Keeps each query's terms clause and composite size far below Elasticsearch's max_terms_count and max_buckets. */
    private static final int MAX_VALUES_PER_QUERY = 1_000;

    private final AnalyticsRepository analyticsRepository;

    public FilterValuesQueryServiceImpl(@Lazy AnalyticsRepository analyticsRepository) {
        this.analyticsRepository = analyticsRepository;
    }

    @Override
    public FilterValuesPage searchFilterValues(
        String organizationId,
        String environmentId,
        FilterName filterName,
        Instant from,
        Instant to,
        int page,
        int size,
        Map<String, Object> afterKey,
        String searchPattern,
        Set<String> authorizedApiIds,
        TrafficScope trafficScope,
        String apiProductId
    ) {
        var esFieldName = resolveEsFieldName(filterName);
        var queryContext = new QueryContext(organizationId, environmentId);

        Map<String, Object> currentAfterKey = null;
        FilterValuesResult result = null;

        for (int i = 1; i <= page; i++) {
            var query = FilterValuesQuery.builder()
                .esFieldName(esFieldName)
                .from(from != null ? from.toEpochMilli() : null)
                .to(to != null ? to.toEpochMilli() : null)
                .size(size)
                .afterKey(currentAfterKey)
                .searchPattern(searchPattern)
                .apiIds(authorizedApiIds)
                .trafficScope(
                    trafficScope == null
                        ? null
                        : new io.gravitee.repository.analytics.engine.api.query.TrafficScope(
                            trafficScope.apiIds(),
                            trafficScope.entrypointIds()
                        )
                )
                .apiProductId(apiProductId)
                .build();

            result = analyticsRepository.searchFilterValues(queryContext, query);

            if (i < page && (result.afterKey() == null || result.afterKey().isEmpty())) {
                return new FilterValuesPage(Collections.emptyList(), null, result.totalCount());
            }
            currentAfterKey = result.afterKey();
        }

        var values = result.values().stream().map(FilterValue::new).toList();
        return new FilterValuesPage(values, result.afterKey(), result.totalCount());
    }

    @Override
    public Set<String> findValuesInCalls(
        String organizationId,
        String environmentId,
        FilterSpec.Name filterName,
        Instant from,
        Instant to,
        Set<String> values,
        Set<String> authorizedApiIds,
        String apiProductId
    ) {
        if (values.isEmpty() || authorizedApiIds.isEmpty()) {
            return Set.of();
        }
        var queryContext = new QueryContext(organizationId, environmentId);
        var inCalls = new HashSet<String>();
        for (var chunk : chunks(values)) {
            var query = FilterValuesQuery.builder()
                .esFieldName(resolveEsFieldName(filterName))
                .from(from != null ? from.toEpochMilli() : null)
                .to(to != null ? to.toEpochMilli() : null)
                .size(chunk.size())
                .apiIds(authorizedApiIds)
                .values(chunk)
                .apiProductId(apiProductId)
                .build();
            inCalls.addAll(analyticsRepository.searchFilterValues(queryContext, query).values());
        }
        return Set.copyOf(inCalls);
    }

    private static List<Set<String>> chunks(Set<String> values) {
        var ordered = List.copyOf(values);
        var chunks = new ArrayList<Set<String>>();
        for (int start = 0; start < ordered.size(); start += MAX_VALUES_PER_QUERY) {
            var end = Math.min(start + MAX_VALUES_PER_QUERY, ordered.size());
            chunks.add(Set.copyOf(ordered.subList(start, end)));
        }
        return chunks;
    }

    private static final String ADDITIONAL_METRICS_PREFIX = "additional-metrics.";

    /** Each additional metric key this service lists values from, type prefix included, with the filters reading it. */
    static Map<String, Set<String>> additionalMetricKeys() {
        var namesByKey = new HashMap<String, Set<String>>();
        for (FilterSpec.Name name : FilterSpec.Name.values()) {
            String field;
            try {
                field = resolveEsFieldName(name);
            } catch (UnsupportedOperationException noValuesForThisFilter) {
                continue;
            }
            if (field.startsWith(ADDITIONAL_METRICS_PREFIX)) {
                namesByKey.computeIfAbsent(field.substring(ADDITIONAL_METRICS_PREFIX.length()), key -> new HashSet<>()).add(name.name());
            }
        }
        return namesByKey;
    }

    /** An additional metric field is stored under its own name, the OBS-70 identity rule the analytics engine applies. */
    private static String resolveEsFieldName(FilterName filterName) {
        return switch (filterName) {
            case FilterSpec.Name builtIn -> resolveEsFieldName(builtIn);
            case AdditionalMetricName additionalMetric -> additionalMetric.name();
        };
    }

    /**
     * Maps domain filter names to Elasticsearch field names.
     * Mirrors the mapping in HTTPFieldResolver and, for the message connectors, MessageFieldResolver (ES module) to keep
     * the repository API simple (String field name).
     */
    private static String resolveEsFieldName(FilterSpec.Name filterName) {
        return switch (filterName) {
            case API -> "api-id";
            case APPLICATION -> "application-id";
            case PLAN -> "plan-id";
            case GATEWAY -> "gateway";
            case HOST -> "host";
            case TENANT -> "tenant";
            case ZONE -> "zone";
            case HTTP_METHOD -> "http-method";
            case HTTP_STATUS_CODE_GROUP, HTTP_STATUS -> "status";
            case HTTP_PATH -> "path-info.keyword";
            case HTTP_PATH_MAPPING -> "mapped-path";
            case GEO_IP_COUNTRY -> "geoip.country_iso_code";
            case GEO_IP_REGION -> "geoip.region_name";
            case GEO_IP_CITY -> "geoip.city_name";
            case GEO_IP_CONTINENT -> "geoip.continent_name";
            case CONSUMER_IP -> "remote-address";
            case USER -> "user";
            case HTTP_USER_AGENT_OS_NAME -> "user_agent.os_name";
            case HTTP_USER_AGENT_DEVICE -> "user_agent.device.name";
            case LLM_PROXY_MODEL -> "additional-metrics.keyword_llm-proxy_model";
            case LLM_PROXY_PROVIDER -> "additional-metrics.keyword_llm-proxy_provider";
            case MCP_PROXY_METHOD -> "additional-metrics.keyword_mcp-proxy_method";
            case MCP_PROXY_TOOL -> "additional-metrics.keyword_mcp-proxy_tools/call";
            case MCP_PROXY_RESOURCE -> "additional-metrics.keyword_mcp-proxy_resources/read";
            case MCP_PROXY_PROMPT -> "additional-metrics.keyword_mcp-proxy_prompts/get";
            case EDGE_PROVIDER -> "additional-metrics.keyword_edge_provider";
            case EDGE_PROCESS -> "additional-metrics.keyword_edge_process";
            case EDGE_CLIENT -> "client-identifier";
            case EDGE_TYPE -> "additional-metrics.keyword_edge_type";
            case EDGE_MODEL -> "additional-metrics.keyword_edge_model";
            case EDGE_TOOL -> "additional-metrics.keyword_edge_tool";
            case EDGE_VERSION -> "additional-metrics.keyword_edge_version";
            case MESSAGE_CONNECTOR_TYPE -> "connector-type";
            case MESSAGE_CONNECTOR_ID -> "connector-id";
            // Composed from the shared keys rather than spelled out: a rename there would otherwise leave this
            // switch on a stale path, and the values dropdown would quietly return an empty page.
            case NATIVE_CLIENT_ID -> ADDITIONAL_METRICS_PREFIX + NativeApiMetricKeys.CLIENT_ID;
            case NATIVE_CLIENT_SOFTWARE_NAME -> ADDITIONAL_METRICS_PREFIX + NativeApiMetricKeys.CLIENT_SOFTWARE_NAME;
            case NATIVE_CLIENT_SOFTWARE_VERSION -> ADDITIONAL_METRICS_PREFIX + NativeApiMetricKeys.CLIENT_SOFTWARE_VERSION;
            case NATIVE_PRINCIPAL -> ADDITIONAL_METRICS_PREFIX + NativeApiMetricKeys.PRINCIPAL;
            case ENTRYPOINT -> "entrypoint-id";
            case ERROR_KEY -> "error-key";
            case REQUEST_ID -> "request-id";
            case TRANSACTION_ID -> "transaction-id";
            case API_PRODUCT -> "api-product-id";
            case URI -> "uri";
            // Not a facet and GetFilterValuesUseCase refuses STRING filters, but AnalyticsFilterElasticsearchCoverageTest
            // requires every ANALYTICS catalog name to resolve to an ES field on at least one search path.
            case ENDPOINT -> "endpoint";
            default -> throw new UnsupportedOperationException("No ES field mapping for filter: " + filterName);
        };
    }
}
