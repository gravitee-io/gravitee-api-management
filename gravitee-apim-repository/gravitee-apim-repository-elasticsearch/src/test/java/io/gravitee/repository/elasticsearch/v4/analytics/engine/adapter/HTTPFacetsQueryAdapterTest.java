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
package io.gravitee.repository.elasticsearch.v4.analytics.engine.adapter;

import static io.gravitee.repository.elasticsearch.v4.analytics.engine.adapter.FilterAdapter.ENTRYPOINT_FIELD;
import static io.gravitee.repository.elasticsearch.v4.analytics.engine.adapter.MessageFacetExtractor.REQUEST_ID_AGG_NAME;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.core.JsonProcessingException;
import io.gravitee.repository.analytics.engine.api.metric.AdditionalMetric;
import io.gravitee.repository.analytics.engine.api.metric.Measure;
import io.gravitee.repository.analytics.engine.api.metric.Metric;
import io.gravitee.repository.analytics.engine.api.query.AdditionalMetricField;
import io.gravitee.repository.analytics.engine.api.query.EndUser;
import io.gravitee.repository.analytics.engine.api.query.Facet;
import io.gravitee.repository.analytics.engine.api.query.FacetName;
import io.gravitee.repository.analytics.engine.api.query.FacetsQuery;
import io.gravitee.repository.analytics.engine.api.query.Filter;
import io.gravitee.repository.analytics.engine.api.query.MeasuresQuery;
import io.gravitee.repository.analytics.engine.api.query.MetricMeasuresQuery;
import io.gravitee.repository.analytics.engine.api.query.MetricMeasuresQuery.Sort;
import io.gravitee.repository.analytics.engine.api.query.NumberRange;
import io.vertx.core.json.JsonObject;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * @author Antoine CORDIER (antoine.cordier at graviteesource.com)
 * @author GraviteeSource Team
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class HTTPFacetsQueryAdapterTest extends AbstractQueryAdapterTest {

    final HTTPFacetsQueryAdapter adapter = new HTTPFacetsQueryAdapter();

    private static final List<FacetName> FACETS = List.of(Facet.APPLICATION, Facet.API);
    private static final MetricMeasuresQuery REQUESTS = new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT));

    @Test
    void should_page_only_multi_facet_request_counts_above_the_default_limit_or_with_no_limit() {
        var time = buildTimeRange();
        var filters = buildFilters();
        var requests = List.of(REQUESTS);
        var desc = new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT), List.of(new Sort(Measure.COUNT, Sort.Order.DESC)));
        var unsorted = new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT), null);
        assertThat(adapter.supportsCompositeFacets(new FacetsQuery(time, filters, requests, FACETS))).isTrue();
        assertThat(adapter.supportsCompositeFacets(new FacetsQuery(time, filters, List.of(desc), FACETS, 11))).isTrue();
        assertThat(adapter.supportsCompositeFacets(new FacetsQuery(time, filters, List.of(unsorted), FACETS, 500, null))).isTrue();

        var countAndMax = new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT, Measure.MAX));
        var countAndMaxDesc = new MetricMeasuresQuery(
            Metric.HTTP_REQUESTS,
            Set.of(Measure.COUNT, Measure.MAX),
            List.of(new Sort(Measure.COUNT, Sort.Order.DESC))
        );
        var maxOnly = new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.MAX));
        assertThat(adapter.supportsCompositeFacets(new FacetsQuery(time, filters, List.of(countAndMax), FACETS, 500))).isTrue();
        assertThat(adapter.supportsCompositeFacets(new FacetsQuery(time, filters, List.of(countAndMaxDesc), FACETS, 500))).isTrue();
        assertThat(adapter.supportsCompositeFacets(new FacetsQuery(time, filters, List.of(maxOnly), FACETS, 500))).isTrue();

        assertThat(adapter.supportsCompositeFacets(new FacetsQuery(time, filters, requests, FACETS, 10))).isFalse();
        assertThat(adapter.supportsCompositeFacets(new FacetsQuery(time, filters, requests, null))).isFalse();
        assertThat(adapter.supportsCompositeFacets(new FacetsQuery(time, filters, requests, List.of(Facet.API)))).isFalse();
        assertThat(
            adapter.supportsCompositeFacets(new FacetsQuery(time, filters, requests, List.of(Facet.HTTP_STATUS_CODE_GROUP, Facet.API)))
        ).isFalse();
        assertThat(
            adapter.supportsCompositeFacets(
                new FacetsQuery(time, filters, requests, List.of(Facet.API, Facet.HTTP_STATUS), List.of(new NumberRange(200, 299)))
            )
        ).isFalse();
    }

    @Test
    void should_keep_terms_for_other_metrics_measures_and_sorts() {
        var extra = new AdditionalMetric(new AdditionalMetricField(AdditionalMetricField.ValueType.LONG, "long_calls"));
        var count = Set.of(Measure.COUNT);
        var errors = new MetricMeasuresQuery(Metric.HTTP_ERRORS, count);
        for (var metrics : List.of(
            List.of(REQUESTS, errors),
            List.of(errors),
            List.of(new MetricMeasuresQuery(extra, count)),
            buildSortedMetric(),
            List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, count, List.of(new Sort(Measure.COUNT, Sort.Order.ASC)))),
            List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, count, List.of(new Sort(Measure.AVG, Sort.Order.DESC)))),
            List.of(
                new MetricMeasuresQuery(
                    Metric.HTTP_REQUESTS,
                    Set.of(Measure.COUNT, Measure.MAX),
                    List.of(new Sort(Measure.MAX, Sort.Order.DESC))
                )
            ),
            List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.MAX), List.of(new Sort(Measure.COUNT, Sort.Order.DESC))))
        )) {
            assertThat(adapter.supportsCompositeFacets(new FacetsQuery(buildTimeRange(), buildFilters(), metrics, FACETS, 500)))
                .as("%s", metrics)
                .isFalse();
        }
    }

    @Test
    void should_page_resolved_terms_with_the_http_request_filters_and_typed_cursor() throws JsonProcessingException {
        var metricFilters = List.of(new Filter(Filter.Name.APPLICATION, Filter.Operator.IN, List.of("app")));
        var metric = new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT), metricFilters, List.of());
        var query = new FacetsQuery(
            buildTimeRange(),
            buildFilters(),
            List.of(metric),
            List.of(
                Facet.APPLICATION,
                Facet.API,
                Facet.HOST,
                Facet.CONSUMER_IP,
                new AdditionalMetricField(AdditionalMetricField.ValueType.KEYWORD, "keyword_tls_endpoint_host"),
                new AdditionalMetricField(AdditionalMetricField.ValueType.BOOL, "bool_tls_offered-pqc")
            ),
            10_000
        );

        var request = JSON.readTree(adapter.adaptComposite(query, null, 123));

        assertThat(request.required("size").asInt()).isZero();
        var filters = request.at("/query/bool/filter");
        assertThat(filters.at("/0/range/@timestamp/gte").asLong()).isEqualTo(FROM);
        assertThat(filters.at("/1/terms/api-id/0").asText()).isEqualTo(API_ID);
        assertThat(filters.toString())
            .contains(ENTRYPOINT_FIELD, "\"connection-phase\":\"end\"", "\"application-id\":[\"app\"]")
            .doesNotContain("\"sse\"", "\"websocket\"", "\"webhook\"", "\"tcp-proxy\"", "\"native-kafka\"");
        assertThat(request.at("/aggs").size()).isOne();
        var composite = request.at("/aggs/facets/composite");
        assertThat(composite.required("size").asInt()).isEqualTo(123);
        assertThat(composite.has("after")).isFalse();
        assertThat(composite.get("sources")).isEqualTo(
            JSON.readTree(
                """
                [
                  {"f_0":{"terms":{"field":"application-id"}}},
                  {"f_1":{"terms":{"field":"api-id"}}},
                  {"f_2":{"terms":{"field":"host"}}},
                  {"f_3":{"terms":{"field":"remote-address"}}},
                  {"f_4":{"terms":{"field":"additional-metrics.keyword_tls_endpoint_host"}}},
                  {"f_5":{"terms":{"field":"additional-metrics.bool_tls_offered-pqc"}}}
                ]
                """
            )
        );
        assertThat(JSON.readTree(adapter.adaptComposite(query, new JsonObject(), 123))).isEqualTo(request);
        var cursor = JsonObject.of("f_0", "app", "f_1", API_ID, "f_2", "host", "f_3", "192.0.2.1", "f_4", "endpoint", "f_5", false);
        assertThat(JSON.readTree(adapter.adaptComposite(query, cursor, 123)).at("/aggs/facets/composite/after")).isEqualTo(
            JSON.readTree(cursor.encode())
        );
        assertThat(JSON.readTree(adapter.adapt(query)).at("/aggs/HTTP_REQUESTS#APPLICATION/terms/field").asText()).isEqualTo(
            "application-id"
        );
    }

    @Test
    void should_build_query() throws JsonProcessingException {
        var timeRange = buildTimeRange();
        var filters = buildFilters();
        var metrics = buildMetrics();

        List<FacetName> facets = List.of(Facet.API, Facet.APPLICATION);

        var query = new FacetsQuery(timeRange, filters, metrics, facets);
        var queryString = adapter.adapt(query);
        var jsonQuery = JSON.readTree(queryString);

        var filter = jsonQuery.at("/query/bool/filter");

        var from = filter.at("/0/range/@timestamp/gte");
        assertThat(from).isNotNull();
        assertThat(from.asLong()).isEqualTo(FROM);

        var to = filter.at("/0/range/@timestamp/lte");
        assertThat(to).isNotNull();
        assertThat(to.asLong()).isEqualTo(TO);

        var term = filter.at("/1/terms/api-id");
        assertThat(term).isNotNull();

        var termsValue = term.at("/0");
        assertThat(termsValue).isNotNull();
        assertThat(termsValue.asText()).isEqualTo(API_ID);

        var aggs = jsonQuery.at("/aggs");
        assertThat(aggs).isNotEmpty();

        var latencyP90 = aggs
            .at(
                "/HTTP_GATEWAY_LATENCY#API/aggs/HTTP_GATEWAY_LATENCY#APPLICATION/aggs/HTTP_GATEWAY_LATENCY#__MEASURED__/aggs/HTTP_GATEWAY_LATENCY#P90/percentiles/percents/0"
            )
            .asDouble();
        assertThat(latencyP90).isEqualTo(90.0);

        var gatewayP90 = aggs
            .at(
                "/HTTP_GATEWAY_RESPONSE_TIME#API/aggs/HTTP_GATEWAY_RESPONSE_TIME#APPLICATION/aggs/HTTP_GATEWAY_RESPONSE_TIME#__MEASURED__/aggs/HTTP_GATEWAY_RESPONSE_TIME#P90/percentiles/percents/0"
            )
            .asDouble();
        assertThat(gatewayP90).isEqualTo(90.0);
    }

    @Test
    void should_group_the_calls_without_an_end_user_under_the_none_key() throws JsonProcessingException {
        var query = new FacetsQuery(buildTimeRange(), buildFilters(), buildMetrics(), List.of(Facet.USER));

        var aggs = JSON.readTree(adapter.adapt(query)).at("/aggs");

        var terms = aggs.at("/HTTP_GATEWAY_LATENCY#USER/terms");
        assertThat(terms.at("/field").asText()).isEqualTo("user");
        assertThat(terms.at("/missing").asText()).isEqualTo(EndUser.NONE);
    }

    @Test
    void should_not_group_missing_values_for_other_facets() throws JsonProcessingException {
        var query = new FacetsQuery(buildTimeRange(), buildFilters(), buildMetrics(), List.of(Facet.APPLICATION));

        var aggs = JSON.readTree(adapter.adapt(query)).at("/aggs");

        assertThat(aggs.at("/HTTP_GATEWAY_LATENCY#APPLICATION/terms/missing").isMissingNode()).isTrue();
    }

    @Test
    void should_build_query_with_sorts() throws JsonProcessingException {
        var timeRange = buildTimeRange();
        var filters = buildFilters();
        var metrics = buildSortedMetric();

        List<FacetName> facets = List.of(Facet.API);
        var limit = 2;

        var query = new FacetsQuery(timeRange, filters, metrics, facets, limit);

        var queryString = adapter.adapt(query);
        var jsonQuery = JSON.readTree(queryString);

        var filter = jsonQuery.at("/query/bool/filter");

        var from = filter.at("/0/range/@timestamp/gte");
        assertThat(from).isNotNull();
        assertThat(from.asLong()).isEqualTo(FROM);

        var to = filter.at("/0/range/@timestamp/lte");
        assertThat(to).isNotNull();
        assertThat(to.asLong()).isEqualTo(TO);

        var term = filter.at("/1/terms/api-id");
        assertThat(term).isNotNull();

        var termsValue = term.at("/0");
        assertThat(termsValue).isNotNull();
        assertThat(termsValue.asText()).isEqualTo(API_ID);

        var aggs = jsonQuery.at("/aggs");
        assertThat(aggs).isNotEmpty();

        var terms = aggs.at("/HTTP_REQUESTS#API/terms");
        assertThat(terms).isNotEmpty();

        var field = terms.at("/field").asText();
        assertThat(field).isEqualTo("api-id");

        var size = terms.at("/size").asInt();
        assertThat(size).isEqualTo(limit);

        var order = terms.at("/order/HTTP_REQUESTS#__COUNTED__>HTTP_REQUESTS#COUNT").asText();
        assertThat(order).isEqualTo("desc");
    }

    @Test
    void should_build_query_with_ranges() throws JsonProcessingException {
        var timeRange = buildTimeRange();
        var filters = buildFilters();
        var metrics = buildMetrics();

        List<FacetName> facets = List.of(Facet.HTTP_STATUS);
        var ranges = List.of(
            new NumberRange(100, 199),
            new NumberRange(200, 299),
            new NumberRange(300, 399),
            new NumberRange(400, 499),
            new NumberRange(500, 599)
        );

        var query = new FacetsQuery(timeRange, filters, metrics, facets, ranges);
        var queryString = adapter.adapt(query);
        var jsonQuery = JSON.readTree(queryString);

        var filter = jsonQuery.at("/query/bool/filter");

        var from = filter.at("/0/range/@timestamp/gte");
        assertThat(from).isNotNull();
        assertThat(from.asLong()).isEqualTo(FROM);

        var to = filter.at("/0/range/@timestamp/lte");
        assertThat(to).isNotNull();
        assertThat(to.asLong()).isEqualTo(TO);

        var term = filter.at("/1/terms/api-id");
        assertThat(term).isNotNull();

        var termsValue = term.at("/0");
        assertThat(termsValue).isNotNull();
        assertThat(termsValue.asText()).isEqualTo(API_ID);

        var aggs = jsonQuery.at("/aggs");
        assertThat(aggs).isNotEmpty();

        var field = aggs.at("/HTTP_GATEWAY_LATENCY#HTTP_STATUS/range/field").asText();
        assertThat(field).isEqualTo("status");

        var esRanges = aggs.at("/HTTP_GATEWAY_LATENCY#HTTP_STATUS/range/ranges");
        assertThat(esRanges).isNotEmpty();
        assertThat(esRanges.size()).isEqualTo(5);

        // ES `to` is exclusive, so the adapter must add 1 to make the upper bound inclusive
        assertThat(esRanges.get(0).get("key").asText()).isEqualTo("100-199");
        assertThat(esRanges.get(0).get("from").asInt()).isEqualTo(100);
        assertThat(esRanges.get(0).get("to").asInt()).isEqualTo(200);

        assertThat(esRanges.get(3).get("key").asText()).isEqualTo("400-499");
        assertThat(esRanges.get(3).get("from").asInt()).isEqualTo(400);
        assertThat(esRanges.get(3).get("to").asInt()).isEqualTo(500);

        assertThat(esRanges.get(4).get("key").asText()).isEqualTo("500-599");
        assertThat(esRanges.get(4).get("from").asInt()).isEqualTo(500);
        assertThat(esRanges.get(4).get("to").asInt()).isEqualTo(600);
    }

    @Test
    void should_build_query_for_status_code_group_with_ranges() throws JsonProcessingException {
        var timeRange = buildTimeRange();
        var filters = buildFilters();
        var metrics = buildMetrics();

        List<FacetName> facets = List.of(Facet.HTTP_STATUS_CODE_GROUP);

        var query = new FacetsQuery(timeRange, filters, metrics, facets);
        var queryString = adapter.adapt(query);
        var jsonQuery = JSON.readTree(queryString);

        var filter = jsonQuery.at("/query/bool/filter");

        var from = filter.at("/0/range/@timestamp/gte");
        assertThat(from).isNotNull();
        assertThat(from.asLong()).isEqualTo(FROM);

        var to = filter.at("/0/range/@timestamp/lte");
        assertThat(to).isNotNull();
        assertThat(to.asLong()).isEqualTo(TO);

        var term = filter.at("/1/terms/api-id");
        assertThat(term).isNotNull();

        var termsValue = term.at("/0");
        assertThat(termsValue).isNotNull();
        assertThat(termsValue.asText()).isEqualTo(API_ID);

        var aggs = jsonQuery.at("/aggs");
        assertThat(aggs).isNotEmpty();

        var field = aggs.at("/HTTP_GATEWAY_LATENCY#HTTP_STATUS_CODE_GROUP/range/field").asText();
        assertThat(field).isEqualTo("status");

        var esRanges = aggs.at("/HTTP_GATEWAY_LATENCY#HTTP_STATUS_CODE_GROUP/range/ranges");
        assertThat(esRanges).isNotEmpty();
        assertThat(esRanges.size()).isEqualTo(5);

        // ES `to` is exclusive - the adapter adds 1 so forStatusCodeGroup() [x, y] becomes [x, y+1)
        assertThat(esRanges.get(0).get("key").asText()).isEqualTo("100-199");
        assertThat(esRanges.get(0).get("from").asInt()).isEqualTo(100);
        assertThat(esRanges.get(0).get("to").asInt()).isEqualTo(200);

        assertThat(esRanges.get(3).get("key").asText()).isEqualTo("400-499");
        assertThat(esRanges.get(3).get("from").asInt()).isEqualTo(400);
        assertThat(esRanges.get(3).get("to").asInt()).isEqualTo(500);
    }

    @Test
    void should_build_query_with_status_code_group_then_status() throws JsonProcessingException {
        var timeRange = buildTimeRange();
        var filters = buildFilters();
        var metrics = buildSortedMetric();

        List<FacetName> facets = List.of(Facet.HTTP_STATUS_CODE_GROUP, Facet.HTTP_STATUS);
        var limit = 5;

        var query = new FacetsQuery(timeRange, filters, metrics, facets, limit);
        var queryString = adapter.adapt(query);
        var jsonQuery = JSON.readTree(queryString);

        var groupAgg = jsonQuery.at("/aggs/HTTP_REQUESTS#HTTP_STATUS_CODE_GROUP");
        assertThat(groupAgg.has("range")).isTrue();
        assertThat(groupAgg.at("/range/field").asText()).isEqualTo("status");
        assertThat(groupAgg.at("/range/ranges").size()).isEqualTo(5);
        assertThat(groupAgg.at("/range/ranges/0/key").asText()).isEqualTo("100-199");

        var nestedTerms = groupAgg.at("/aggs/HTTP_REQUESTS#HTTP_STATUS/terms/field");
        assertThat(nestedTerms.asText()).isEqualTo("status");

        var nestedSize = groupAgg.at("/aggs/HTTP_REQUESTS#HTTP_STATUS/terms/size").asInt();
        assertThat(nestedSize).isEqualTo(limit);

        var nestedMeasures = groupAgg.at("/aggs/HTTP_REQUESTS#HTTP_STATUS/aggs/HTTP_REQUESTS#__COUNTED__/aggs/HTTP_REQUESTS#COUNT");
        assertThat(nestedMeasures).isNotNull();
    }

    /**
     * GMA-513 regression guard, from the side that broke.
     *
     * <p>{@code http-get} and {@code http-post} are Message API entrypoints as much as LLM/MCP ones
     * - a plugin id says nothing about the api type. Adding them to the HTTP allow-list to fix
     * LLM/MCP dashboards silently removed them here, because this query was that list's complement.
     */
    @Test
    void should_not_exclude_connections_on_the_shared_http_entrypoints() throws JsonProcessingException {
        var query = new MeasuresQuery(buildTimeRange(), buildFilters(), buildMetrics());

        var jsonQuery = JSON.readTree(adapter.adaptRequestIDsQuery(query, null));

        var filters = jsonQuery.at("/query/bool/filter").toString();
        assertThat(filters).doesNotContain("http-get").doesNotContain("http-post");
    }

    @Test
    void should_build_request_ids_query_with_composite_aggregation() throws JsonProcessingException {
        var timeRange = buildTimeRange();
        var filters = buildFilters();
        var metrics = buildMetrics();

        var query = new MeasuresQuery(timeRange, filters, metrics);
        var queryString = adapter.adaptRequestIDsQuery(query, null);
        var jsonQuery = JSON.readTree(queryString);

        assertThat(jsonQuery.at("/size").asInt()).isEqualTo(0);

        var filterArray = jsonQuery.at("/query/bool/filter");
        assertThat(filterArray).isNotNull();
        assertThat(filterArray.isArray()).isTrue();

        // No entrypoint predicate. Which API a connection belongs to is already carried by the API
        // filter every query gets, and the second phase keeps only request ids that have message
        // documents. Guessing it from entrypoint ids is what made Message APIs on http-get /
        // http-post invisible when GMA-513 added those ids to the HTTP side - this query used to be
        // the complement of that list.
        assertThat(filterArray.toString()).doesNotContain(ENTRYPOINT_FIELD);

        var aggs = jsonQuery.at("/aggs");
        assertThat(aggs).isNotEmpty();

        var requestIdAgg = aggs.at("/" + REQUEST_ID_AGG_NAME);
        assertThat(requestIdAgg).isNotNull();

        var composite = requestIdAgg.at("/composite");
        assertThat(composite).isNotNull();

        var size = composite.at("/size").asInt();
        assertThat(size).isEqualTo(10000);

        var sources = composite.at("/sources");
        assertThat(sources).isNotNull();
        assertThat(sources.isArray()).isTrue();

        var requestIdSource = sources.at("/0/request-id/terms/field");
        assertThat(requestIdSource).isNotNull();
        assertThat(requestIdSource.asText()).isEqualTo("request-id");

        assertThat(composite.has("after")).isFalse();
    }

    @Test
    void should_build_request_ids_query_with_after_key_for_pagination() throws JsonProcessingException {
        var timeRange = buildTimeRange();
        var filters = buildFilters();
        var metrics = buildMetrics();

        var afterKey = new JsonObject().put("request-id", "some-request-id-value");
        var query = new MeasuresQuery(timeRange, filters, metrics);
        var queryString = adapter.adaptRequestIDsQuery(query, afterKey);
        var jsonQuery = JSON.readTree(queryString);

        var composite = jsonQuery.at("/aggs/" + REQUEST_ID_AGG_NAME + "/composite");
        assertThat(composite).isNotNull();

        var after = composite.at("/after");
        assertThat(after).isNotNull();
        assertThat(after.has("request-id")).isTrue();
        assertThat(after.at("/request-id").asText()).isEqualTo("some-request-id-value");
    }

    @Test
    void should_build_request_ids_query_with_null_after_key() throws JsonProcessingException {
        var timeRange = buildTimeRange();
        var filters = buildFilters();
        var metrics = buildMetrics();

        var query = new MeasuresQuery(timeRange, filters, metrics);
        var queryString = adapter.adaptRequestIDsQuery(query, null);
        var jsonQuery = JSON.readTree(queryString);

        var composite = jsonQuery.at("/aggs/" + REQUEST_ID_AGG_NAME + "/composite");
        assertThat(composite).isNotNull();
        assertThat(composite.has("after")).isFalse();
    }

    @Test
    void should_build_request_ids_query_with_empty_after_key() throws JsonProcessingException {
        var timeRange = buildTimeRange();
        var filters = buildFilters();
        var metrics = buildMetrics();

        var afterKey = new JsonObject();
        var query = new MeasuresQuery(timeRange, filters, metrics);
        var queryString = adapter.adaptRequestIDsQuery(query, afterKey);
        var jsonQuery = JSON.readTree(queryString);

        var composite = jsonQuery.at("/aggs/" + REQUEST_ID_AGG_NAME + "/composite");
        assertThat(composite).isNotNull();
        assertThat(composite.has("after")).isFalse();
    }

    @Test
    void should_build_query_grouping_by_api_product() throws JsonProcessingException {
        var timeRange = buildTimeRange();
        var filters = buildFilters();
        var metrics = buildSortedMetric();

        List<FacetName> facets = List.of(Facet.API_PRODUCT);
        var limit = 10;

        var query = new FacetsQuery(timeRange, filters, metrics, facets, limit);
        var queryString = adapter.adapt(query);
        var jsonQuery = JSON.readTree(queryString);

        // The terms aggregation must target the "api-product-id" ES field
        var field = jsonQuery.at("/aggs/HTTP_REQUESTS#API_PRODUCT/terms/field").asText();
        assertThat(field).isEqualTo("api-product-id");

        var size = jsonQuery.at("/aggs/HTTP_REQUESTS#API_PRODUCT/terms/size").asInt();
        assertThat(size).isEqualTo(limit);
    }

    @Test
    void should_attach_max_timestamp_sub_aggregation_to_composite_http_facets_when_max_requested() throws JsonProcessingException {
        var metric = new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT, Measure.MAX));
        var query = new FacetsQuery(buildTimeRange(), buildFilters(), List.of(metric), FACETS, 1_000);

        var request = JSON.readTree(adapter.adaptComposite(query, null, 2_000));

        assertThat(request.at("/aggs/facets/composite/size").asInt()).isEqualTo(2_000);
        assertThat(request.at("/aggs/facets/aggs/max_timestamp/max/field").asText()).isEqualTo("@timestamp");
    }

    @Test
    void should_not_attach_max_timestamp_sub_aggregation_when_only_count_requested() throws JsonProcessingException {
        var query = new FacetsQuery(buildTimeRange(), buildFilters(), List.of(REQUESTS), FACETS, 1_000);

        var request = JSON.readTree(adapter.adaptComposite(query, null, 2_000));

        assertThat(request.at("/aggs/facets/aggs").isMissingNode()).isTrue();
    }

    @Test
    void should_support_and_build_composite_edge_facets_with_max_timestamp() throws JsonProcessingException {
        var metric = new MetricMeasuresQuery(Metric.EDGE_DETECTION_COUNT, Set.of(Measure.COUNT, Measure.MAX));
        var query = new FacetsQuery(buildTimeRange(), List.of(), List.of(metric), List.of(Facet.EDGE_PROVIDER, Facet.EDGE_CLIENT), 1_000);

        assertThat(adapter.supportsCompositeFacets(query)).isFalse();
        assertThat(adapter.supportsCompositeEdgeFacets(query)).isTrue();

        var request = JSON.readTree(adapter.adaptCompositeEdge(query, null, 500));

        var filters = request.at("/query/bool/filter").toString();
        assertThat(filters).contains("edge", "\"connection-phase\":\"end\"", "additional-metrics.long_edge_count");
        assertThat(request.at("/aggs/facets/composite/size").asInt()).isEqualTo(500);
        assertThat(request.at("/aggs/facets/aggs/max_timestamp/max/field").asText()).isEqualTo("@timestamp");
    }

    @Test
    void should_build_non_composite_http_and_edge_facets_with_count_and_max_timestamp() throws JsonProcessingException {
        var httpQuery = new FacetsQuery(
            buildTimeRange(),
            buildFilters(),
            List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT, Measure.MAX))),
            List.of(Facet.API),
            10
        );
        var httpJson = JSON.readTree(adapter.adapt(httpQuery));
        assertThat(
            httpJson.at("/aggs/HTTP_REQUESTS#API/aggs/HTTP_REQUESTS#__COUNTED__/aggs/HTTP_REQUESTS#COUNT/value_count/field").asText()
        ).isEqualTo("@timestamp");
        assertThat(
            httpJson.at("/aggs/HTTP_REQUESTS#API/aggs/HTTP_REQUESTS#__COUNTED__/aggs/HTTP_REQUESTS#MAX/max/field").asText()
        ).isEqualTo("@timestamp");
        assertThat(
            httpJson.at("/aggs/HTTP_REQUESTS#API/aggs/HTTP_REQUESTS#__COUNTED__/filter/bool/must_not/0/term/connection-phase").asText()
        ).isEqualTo("end");

        var edgeQuery = new FacetsQuery(
            buildTimeRange(),
            List.of(),
            List.of(new MetricMeasuresQuery(Metric.EDGE_DETECTION_COUNT, Set.of(Measure.COUNT, Measure.MAX))),
            List.of(Facet.EDGE_PROVIDER),
            10
        );
        var edgeJson = JSON.readTree(adapter.adaptEdge(edgeQuery));
        assertThat(
            edgeJson
                .at(
                    "/aggs/EDGE_DETECTION_COUNT#EDGE_PROVIDER/aggs/EDGE_DETECTION_COUNT#__COUNTED__/aggs/EDGE_DETECTION_COUNT#COUNT/value_count/field"
                )
                .asText()
        ).isEqualTo("additional-metrics.long_edge_count");
        assertThat(
            edgeJson
                .at(
                    "/aggs/EDGE_DETECTION_COUNT#EDGE_PROVIDER/aggs/EDGE_DETECTION_COUNT#__COUNTED__/aggs/EDGE_DETECTION_COUNT#MAX/max/field"
                )
                .asText()
        ).isEqualTo("@timestamp");
        assertThat(
            edgeJson
                .at(
                    "/aggs/EDGE_DETECTION_COUNT#EDGE_PROVIDER/aggs/EDGE_DETECTION_COUNT#__COUNTED__/filter/bool/must_not/0/term/connection-phase"
                )
                .asText()
        ).isEqualTo("end");
    }

    @Test
    void should_set_missing_bucket_on_user_facet_in_composite_query() throws JsonProcessingException {
        var query = new FacetsQuery(
            buildTimeRange(),
            List.of(),
            List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT))),
            List.of(Facet.API, Facet.USER),
            100
        );

        var request = JSON.readTree(adapter.adaptComposite(query, null, 500));

        assertThat(request.at("/aggs/facets/composite/sources/0/f_0/terms/missing_bucket").isMissingNode()).isTrue();
        assertThat(request.at("/aggs/facets/composite/sources/1/f_1/terms/missing_bucket").asBoolean()).isTrue();
    }
}
