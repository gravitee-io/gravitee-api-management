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

import static io.gravitee.repository.elasticsearch.v4.analytics.engine.adapter.FilterAdapter.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.repository.analytics.engine.api.metric.Measure;
import io.gravitee.repository.analytics.engine.api.metric.Metric;
import io.gravitee.repository.analytics.engine.api.query.AdditionalMetricField;
import io.gravitee.repository.analytics.engine.api.query.EndUser;
import io.gravitee.repository.analytics.engine.api.query.Facet;
import io.gravitee.repository.analytics.engine.api.query.FacetsQuery;
import io.gravitee.repository.analytics.engine.api.query.Filter;
import io.gravitee.repository.analytics.engine.api.query.MeasuresQuery;
import io.gravitee.repository.analytics.engine.api.query.MetricMeasuresQuery;
import io.gravitee.repository.analytics.engine.api.query.ObservabilityEntrypoints;
import io.gravitee.repository.analytics.engine.api.query.Query;
import io.gravitee.repository.analytics.engine.api.query.TimeRange;
import io.gravitee.repository.analytics.engine.api.query.TrafficScope;
import io.gravitee.repository.elasticsearch.v4.analytics.engine.adapter.api.FieldResolver;
import io.gravitee.repository.elasticsearch.v4.shared.EntrypointScopeClause;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * @author GraviteeSource Team
 */
class FilterAdapterTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private static final Long FROM = 1756104349879L;
    private static final Long TO = 1756190749879L;
    private static final String API_ID = "273f4728-1e30-4c78-bf47-281e304c78a5";

    private final HTTPMeasuresQueryAdapter measuresAdapter = new HTTPMeasuresQueryAdapter();

    private TimeRange buildTimeRange() {
        return new TimeRange(Instant.ofEpochMilli(FROM), Instant.ofEpochMilli(TO));
    }

    @Nested
    class AuthzTrafficFilters {

        private final FilterAdapter adapter = new FilterAdapter(new AuthzTrafficFieldResolver());

        private MeasuresQuery queryWith(Filter filter) {
            return new MeasuresQuery(
                buildTimeRange(),
                List.of(filter),
                List.of(new MetricMeasuresQuery(Metric.AUTHZ_OPERATIONS, Set.of(Measure.COUNT)))
            );
        }

        @Test
        void should_match_nothing_when_a_filter_only_decisions_carry_is_set() {
            var filters = adapter.adaptForAuthzTraffic(queryWith(new Filter(Filter.Name.AUTHZ_DECISION, Filter.Operator.EQ, "PERMIT")));

            assertThat(filters.getJsonObject(filters.size() - 1)).isEqualTo(JsonObject.of("match_none", JsonObject.of()));
        }

        @ParameterizedTest
        @EnumSource(Filter.Name.class)
        void should_adapt_exactly_the_filters_the_traffic_resolver_resolves(Filter.Name name) {
            var filter = new Filter(name, Filter.Operator.EQ, "value");
            boolean resolvable;
            try {
                new AuthzTrafficFieldResolver().fromFilter(filter);
                resolvable = true;
            } catch (UnsupportedOperationException e) {
                resolvable = false;
            }

            assertThat(adapter.shouldAdaptForAuthzTraffic(filter)).isEqualTo(resolvable);
        }

        @Test
        void should_keep_a_filter_the_traffic_carries() {
            var filters = adapter.adaptForAuthzTraffic(queryWith(new Filter(Filter.Name.AUTHZ_ACTION, Filter.Operator.EQ, "read")));

            assertThat(filters.encode()).doesNotContain("match_none").contains("keyword_authz_action");
        }
    }

    /**
     * Decides whether a message query still needs its connection phase. Getting this wrong in one
     * direction returns wrong numbers, in the other it keeps a ceiling the query could have avoided.
     */
    @Nested
    class MessageJoinSkipping {

        private final FilterAdapter messageFilterAdapter = new FilterAdapter(new MessageFieldResolver());

        private MeasuresQuery queryWith(Filter... filters) {
            return new MeasuresQuery(
                buildTimeRange(),
                List.of(filters),
                List.of(new MetricMeasuresQuery(Metric.MESSAGES, Set.of(Measure.COUNT)))
            );
        }

        @Test
        void should_skip_the_join_when_every_filter_reads_a_message_field() {
            var query = queryWith(
                new Filter(Filter.Name.API, Filter.Operator.IN, List.of(API_ID)),
                new Filter(Filter.Name.MESSAGE_OPERATION_TYPE, Filter.Operator.EQ, "publish")
            );

            assertThat(messageFilterAdapter.isFullyAppliedOnMessages(query)).isTrue();
        }

        @Test
        void should_skip_the_join_when_nothing_is_filtered() {
            assertThat(messageFilterAdapter.isFullyAppliedOnMessages(queryWith())).isTrue();
        }

        /**
         * Plan, application and entrypoint are carried on the message documents now, so a
         * query naming one can be answered without the join — which is the whole point of stamping
         * them.
         *
         * <p>This predicate answers for the enriched shape alone. Whether the data in a given window
         * actually has it is a separate question, and the repository's watermark is what asks it; the
         * join stays for anything older. That split is why the two filter sets exist.
         */
        @Test
        void should_skip_the_join_for_a_dimension_the_message_documents_now_carry() {
            for (var name : List.of(Filter.Name.PLAN, Filter.Name.APPLICATION, Filter.Name.ENTRYPOINT)) {
                var query = queryWith(
                    new Filter(Filter.Name.API, Filter.Operator.IN, List.of(API_ID)),
                    new Filter(name, Filter.Operator.EQ, "whatever")
                );

                assertThat(messageFilterAdapter.isFullyAppliedOnMessages(query))
                    .as("filter %s is stamped on the message document", name)
                    .isTrue();
            }
        }

        /**
         * The join's message phase must not filter on them, though: the documents it exists for are
         * the ones written before the gateway stamped them, and Elasticsearch answers a term query on
         * a missing field with no hits rather than an error — the count would silently fall to zero.
         */
        @Test
        void should_leave_a_connection_dimension_out_of_the_joined_message_phase() {
            for (var name : List.of(Filter.Name.PLAN, Filter.Name.APPLICATION, Filter.Name.ENTRYPOINT)) {
                var filter = new Filter(name, Filter.Operator.EQ, "whatever");

                assertThat(messageFilterAdapter.shouldAdaptForMessage(filter))
                    .as("%s must not be applied on the joined message phase", name)
                    .isFalse();
                assertThat(messageFilterAdapter.shouldAdaptForEnrichedMessage(filter))
                    .as("%s is applied on the direct path", name)
                    .isTrue();
            }
        }
    }

    @Nested
    class StandardFilters {

        @Test
        void should_generate_term_query_for_eq_filter() throws JsonProcessingException {
            var filters = List.of(new Filter(Filter.Name.API, Filter.Operator.EQ, API_ID));
            var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)));
            var query = new MeasuresQuery(buildTimeRange(), filters, metrics);

            var queryString = measuresAdapter.adapt(query);
            var jsonQuery = JSON.readTree(queryString);

            var filter = jsonQuery.at("/query/bool/filter");
            assertThat(filter.isMissingNode()).isFalse();

            // Find the term filter (index 1, after the time range filter at index 0)
            var termFilter = filter.at("/1/term/api-id");
            assertThat(termFilter.isMissingNode()).isFalse();
            assertThat(termFilter.asText()).isEqualTo(API_ID);
        }

        @Test
        void should_generate_terms_query_for_in_filter() throws JsonProcessingException {
            var apiIds = List.of("api-1", "api-2", "api-3");
            var filters = List.of(new Filter(Filter.Name.API, Filter.Operator.IN, apiIds));
            var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)));
            var query = new MeasuresQuery(buildTimeRange(), filters, metrics);

            var queryString = measuresAdapter.adapt(query);
            var jsonQuery = JSON.readTree(queryString);

            var termsFilter = jsonQuery.at("/query/bool/filter/1/terms/api-id");
            assertThat(termsFilter.isMissingNode()).isFalse();
            assertThat(termsFilter.isArray()).isTrue();
            assertThat(termsFilter.size()).isEqualTo(3);
            assertThat(termsFilter.get(0).asText()).isEqualTo("api-1");
            assertThat(termsFilter.get(1).asText()).isEqualTo("api-2");
            assertThat(termsFilter.get(2).asText()).isEqualTo("api-3");
        }

        /** A caller restricted to no application must read no call, so the empty condition has to stay in the query. */
        @Test
        void should_keep_an_empty_in_filter_as_a_terms_query_matching_no_document() throws JsonProcessingException {
            var filters = List.of(new Filter(Filter.Name.APPLICATION, Filter.Operator.IN, Set.of()));
            var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)));
            var query = new MeasuresQuery(buildTimeRange(), filters, metrics);

            var jsonQuery = JSON.readTree(measuresAdapter.adapt(query));

            var termsFilter = jsonQuery.at("/query/bool/filter/1/terms/application-id");
            assertThat(termsFilter.isArray()).isTrue();
            assertThat(termsFilter.isEmpty()).isTrue();
        }

        @Test
        void should_generate_term_query_when_http_status_uses_eq_with_numeric_value() throws JsonProcessingException {
            var filters = List.of(new Filter(Filter.Name.HTTP_STATUS, Filter.Operator.EQ, 404));
            var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)));
            var query = new MeasuresQuery(buildTimeRange(), filters, metrics);

            var queryString = measuresAdapter.adapt(query);
            var jsonQuery = JSON.readTree(queryString);

            // HTTP_STATUS should go through the generic term path, NOT the range path
            var termFilter = jsonQuery.at("/query/bool/filter/1/term/status");
            assertThat(termFilter.isMissingNode()).isFalse();
            assertThat(termFilter.asInt()).isEqualTo(404);

            // Verify no range query was generated
            var rangeFilter = jsonQuery.at("/query/bool/filter/1/range/status");
            assertThat(rangeFilter.isMissingNode()).isTrue();
        }

        // Gamma appends a widget's own conditions to the dashboard's: two conditions on one field must both
        // narrow the documents, so a 5xx tile under a "status = 200" dashboard counts nothing.
        @Test
        void should_and_two_conditions_on_the_same_field_as_two_clauses() throws JsonProcessingException {
            var filters = List.of(
                new Filter(Filter.Name.HTTP_STATUS, Filter.Operator.EQ, 200),
                new Filter(Filter.Name.HTTP_STATUS, Filter.Operator.EQ, 500)
            );
            var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)));

            var jsonQuery = JSON.readTree(measuresAdapter.adapt(new MeasuresQuery(buildTimeRange(), filters, metrics)));

            var statusClauses = new ArrayList<Integer>();
            jsonQuery
                .at("/query/bool/filter")
                .forEach(clause -> {
                    if (clause.has("term") && clause.get("term").has("status")) {
                        statusClauses.add(clause.at("/term/status").asInt());
                    }
                });
            assertThat(statusClauses).containsExactly(200, 500);
        }

        @Test
        void should_and_two_status_code_groups_as_two_clauses() throws JsonProcessingException {
            var filters = List.of(
                new Filter(Filter.Name.HTTP_STATUS_CODE_GROUP, Filter.Operator.EQ, "2XX"),
                new Filter(Filter.Name.HTTP_STATUS_CODE_GROUP, Filter.Operator.EQ, "5XX")
            );
            var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)));

            var jsonQuery = JSON.readTree(measuresAdapter.adapt(new MeasuresQuery(buildTimeRange(), filters, metrics)));

            var lowerBounds = new ArrayList<Integer>();
            jsonQuery
                .at("/query/bool/filter")
                .forEach(clause -> {
                    if (clause.has("range") && clause.get("range").has("status")) {
                        lowerBounds.add(clause.at("/range/status/gte").asInt());
                    }
                });
            assertThat(lowerBounds).containsExactly(200, 500);
        }
    }

    @Nested
    class StatusCodeGroupFilters {

        @Test
        void should_generate_range_query_for_eq_status_code_group_filter() throws JsonProcessingException {
            var filters = List.of(new Filter(Filter.Name.HTTP_STATUS_CODE_GROUP, Filter.Operator.EQ, "2XX"));
            var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)));
            var query = new MeasuresQuery(buildTimeRange(), filters, metrics);

            var queryString = measuresAdapter.adapt(query);
            var jsonQuery = JSON.readTree(queryString);

            var rangeFilter = jsonQuery.at("/query/bool/filter/1/range/status");
            assertThat(rangeFilter.isMissingNode()).isFalse();
            assertThat(rangeFilter.get("gte").asInt()).isEqualTo(200);
            assertThat(rangeFilter.get("lte").asInt()).isEqualTo(299);
        }

        @Test
        void should_generate_bool_should_range_query_for_in_status_code_group_filter() throws JsonProcessingException {
            var filters = List.of(new Filter(Filter.Name.HTTP_STATUS_CODE_GROUP, Filter.Operator.IN, List.of("2XX", "5XX")));
            var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)));
            var query = new MeasuresQuery(buildTimeRange(), filters, metrics);

            var queryString = measuresAdapter.adapt(query);
            var jsonQuery = JSON.readTree(queryString);

            var boolShould = jsonQuery.at("/query/bool/filter/1/bool/should");
            assertThat(boolShould.isMissingNode()).isFalse();
            assertThat(boolShould.isArray()).isTrue();
            assertThat(boolShould.size()).isEqualTo(2);

            // First range: 2XX → 200-299
            var range2xx = boolShould.get(0).at("/range/status");
            assertThat(range2xx.get("gte").asInt()).isEqualTo(200);
            assertThat(range2xx.get("lte").asInt()).isEqualTo(299);

            // Second range: 5XX → 500-599
            var range5xx = boolShould.get(1).at("/range/status");
            assertThat(range5xx.get("gte").asInt()).isEqualTo(500);
            assertThat(range5xx.get("lte").asInt()).isEqualTo(599);

            var minimumShouldMatch = jsonQuery.at("/query/bool/filter/1/bool/minimum_should_match");
            assertThat(minimumShouldMatch.asInt()).isEqualTo(1);
        }

        @Test
        void should_generate_range_query_for_single_value_in_list() throws JsonProcessingException {
            var filters = List.of(new Filter(Filter.Name.HTTP_STATUS_CODE_GROUP, Filter.Operator.IN, List.of("4XX")));
            var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)));
            var query = new MeasuresQuery(buildTimeRange(), filters, metrics);

            var queryString = measuresAdapter.adapt(query);
            var jsonQuery = JSON.readTree(queryString);

            // Single-element IN should produce a direct range query without bool/should wrapper
            var rangeFilter = jsonQuery.at("/query/bool/filter/1/range/status");
            assertThat(rangeFilter.isMissingNode()).isFalse();
            assertThat(rangeFilter.get("gte").asInt()).isEqualTo(400);
            assertThat(rangeFilter.get("lte").asInt()).isEqualTo(499);
        }

        @Test
        void should_generate_range_query_when_status_code_group_is_lowercase() throws JsonProcessingException {
            var filters = List.of(new Filter(Filter.Name.HTTP_STATUS_CODE_GROUP, Filter.Operator.EQ, "2xx"));
            var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)));
            var query = new MeasuresQuery(buildTimeRange(), filters, metrics);

            var queryString = measuresAdapter.adapt(query);
            var jsonQuery = JSON.readTree(queryString);

            var rangeFilter = jsonQuery.at("/query/bool/filter/1/range/status");
            assertThat(rangeFilter.isMissingNode()).isFalse();
            assertThat(rangeFilter.get("gte").asInt()).isEqualTo(200);
            assertThat(rangeFilter.get("lte").asInt()).isEqualTo(299);
        }

        @Test
        void should_throw_for_unknown_status_code_group() {
            var filterAdapter = new FilterAdapter(new HTTPFieldResolver());
            var filter = new Filter(Filter.Name.HTTP_STATUS_CODE_GROUP, Filter.Operator.EQ, "9XX");

            assertThatThrownBy(() -> filterAdapter.adaptMetricFilters(List.of(filter)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unknown status code group: 9XX");
        }

        @Test
        void should_throw_for_null_status_code_group() {
            var filterAdapter = new FilterAdapter(new HTTPFieldResolver());
            var filter = new Filter(Filter.Name.HTTP_STATUS_CODE_GROUP, Filter.Operator.EQ, null);

            assertThatThrownBy(() -> filterAdapter.adaptMetricFilters(List.of(filter)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Status code group must not be null");
        }

        @Test
        void should_generate_match_none_for_empty_collection() throws JsonProcessingException {
            var filters = List.of(new Filter(Filter.Name.HTTP_STATUS_CODE_GROUP, Filter.Operator.IN, List.of()));
            var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)));
            var query = new MeasuresQuery(buildTimeRange(), filters, metrics);

            var queryString = measuresAdapter.adapt(query);
            var jsonQuery = JSON.readTree(queryString);

            var matchNone = jsonQuery.at("/query/bool/filter/1/match_none");
            assertThat(matchNone.isMissingNode()).isFalse();
        }

        @Test
        void should_generate_match_none_for_null_collection() throws JsonProcessingException {
            var filters = List.of(new Filter(Filter.Name.HTTP_STATUS_CODE_GROUP, Filter.Operator.IN, null));
            var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)));
            var query = new MeasuresQuery(buildTimeRange(), filters, metrics);

            var queryString = measuresAdapter.adapt(query);
            var jsonQuery = JSON.readTree(queryString);

            var matchNone = jsonQuery.at("/query/bool/filter/1/match_none");
            assertThat(matchNone.isMissingNode()).isFalse();
        }

        @Test
        void should_generate_all_five_ranges_for_in_with_all_groups() throws JsonProcessingException {
            var allGroups = List.of("1XX", "2XX", "3XX", "4XX", "5XX");
            var filters = List.of(new Filter(Filter.Name.HTTP_STATUS_CODE_GROUP, Filter.Operator.IN, allGroups));
            var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)));
            var query = new MeasuresQuery(buildTimeRange(), filters, metrics);

            var queryString = measuresAdapter.adapt(query);
            var jsonQuery = JSON.readTree(queryString);

            var boolShould = jsonQuery.at("/query/bool/filter/1/bool/should");
            assertThat(boolShould.size()).isEqualTo(5);

            assertThat(boolShould.get(0).at("/range/status/gte").asInt()).isEqualTo(100);
            assertThat(boolShould.get(0).at("/range/status/lte").asInt()).isEqualTo(199);

            assertThat(boolShould.get(1).at("/range/status/gte").asInt()).isEqualTo(200);
            assertThat(boolShould.get(1).at("/range/status/lte").asInt()).isEqualTo(299);

            assertThat(boolShould.get(2).at("/range/status/gte").asInt()).isEqualTo(300);
            assertThat(boolShould.get(2).at("/range/status/lte").asInt()).isEqualTo(399);

            assertThat(boolShould.get(3).at("/range/status/gte").asInt()).isEqualTo(400);
            assertThat(boolShould.get(3).at("/range/status/lte").asInt()).isEqualTo(499);

            assertThat(boolShould.get(4).at("/range/status/gte").asInt()).isEqualTo(500);
            assertThat(boolShould.get(4).at("/range/status/lte").asInt()).isEqualTo(599);
        }
    }

    @Nested
    class MetricLevelStatusCodeGroupFilters {

        @Test
        void should_generate_range_query_for_metric_level_status_code_group_filter() throws JsonProcessingException {
            var topLevelFilters = List.of(new Filter(Filter.Name.API, Filter.Operator.IN, List.of(API_ID)));
            var metricFilters = List.of(new Filter(Filter.Name.HTTP_STATUS_CODE_GROUP, Filter.Operator.IN, List.of("2XX", "4XX")));
            var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT), metricFilters, List.of()));

            var query = new MeasuresQuery(buildTimeRange(), topLevelFilters, metrics);

            var queryString = measuresAdapter.adapt(query);
            var jsonQuery = JSON.readTree(queryString);

            var filterAgg = jsonQuery.at("/aggs/HTTP_REQUESTS#__COUNTED__");
            assertThat(filterAgg.isMissingNode()).isFalse();

            var filterClause = filterAgg.at("/filter/bool/filter/0/bool/must/0/bool/should");
            assertThat(filterClause.isMissingNode()).isFalse();
            assertThat(filterClause.isArray()).isTrue();
            assertThat(filterClause.size()).isEqualTo(2);

            // First range: 2XX → 200-299
            var range2xx = filterClause.get(0).at("/range/status");
            assertThat(range2xx.get("gte").asInt()).isEqualTo(200);
            assertThat(range2xx.get("lte").asInt()).isEqualTo(299);

            // Second range: 4XX → 400-499
            var range4xx = filterClause.get(1).at("/range/status");
            assertThat(range4xx.get("gte").asInt()).isEqualTo(400);
            assertThat(range4xx.get("lte").asInt()).isEqualTo(499);
        }
    }

    @Nested
    class ApiProductFilters {

        @Test
        void should_generate_term_query_for_eq_api_product_filter() throws JsonProcessingException {
            var productId = "cf52e8b7-3a14-4d2e-9c87-3d5f4a6e0b12";
            var filters = List.of(new Filter(Filter.Name.API_PRODUCT, Filter.Operator.EQ, productId));
            var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)));
            var query = new MeasuresQuery(buildTimeRange(), filters, metrics);

            var queryString = measuresAdapter.adapt(query);
            var jsonQuery = JSON.readTree(queryString);

            // API_PRODUCT filter must resolve to the "api-product-id" ES field
            var termFilter = jsonQuery.at("/query/bool/filter/1/term/api-product-id");
            assertThat(termFilter.isMissingNode()).isFalse();
            assertThat(termFilter.asText()).isEqualTo(productId);
        }

        @Test
        void should_generate_terms_query_for_in_api_product_filter() throws JsonProcessingException {
            var productIds = List.of("cf52e8b7-0000-0000-0000-000000000001", "cf52e8b7-0000-0000-0000-000000000002");
            var filters = List.of(new Filter(Filter.Name.API_PRODUCT, Filter.Operator.IN, productIds));
            var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)));
            var query = new MeasuresQuery(buildTimeRange(), filters, metrics);

            var queryString = measuresAdapter.adapt(query);
            var jsonQuery = JSON.readTree(queryString);

            var termsFilter = jsonQuery.at("/query/bool/filter/1/terms/api-product-id");
            assertThat(termsFilter.isMissingNode()).isFalse();
            assertThat(termsFilter.isArray()).isTrue();
            assertThat(termsFilter.size()).isEqualTo(2);
            assertThat(termsFilter.get(0).asText()).isEqualTo("cf52e8b7-0000-0000-0000-000000000001");
            assertThat(termsFilter.get(1).asText()).isEqualTo("cf52e8b7-0000-0000-0000-000000000002");
        }
    }

    @Nested
    class HttpMethodFilters {

        @Test
        void should_filter_on_the_reported_method_code_for_eq() throws JsonProcessingException {
            var filters = List.of(new Filter(Filter.Name.HTTP_METHOD, Filter.Operator.EQ, "GET"));
            var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)));
            var query = new MeasuresQuery(buildTimeRange(), filters, metrics);

            var jsonQuery = JSON.readTree(measuresAdapter.adapt(query));

            var term = jsonQuery.at("/query/bool/filter/1/term/http-method");
            assertThat(term.isIntegralNumber()).isTrue();
            assertThat(term.asInt()).isEqualTo(3);
        }

        @Test
        void should_filter_on_the_reported_method_codes_for_in() throws JsonProcessingException {
            var filters = List.of(new Filter(Filter.Name.HTTP_METHOD, Filter.Operator.IN, List.of("POST", "put")));
            var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)));
            var query = new MeasuresQuery(buildTimeRange(), filters, metrics);

            var jsonQuery = JSON.readTree(measuresAdapter.adapt(query));

            var terms = jsonQuery.at("/query/bool/filter/1/terms/http-method");
            assertThat(terms.isArray()).isTrue();
            assertThat(terms.get(0).asInt()).isEqualTo(7);
            assertThat(terms.get(1).asInt()).isEqualTo(8);
        }

        @Test
        void should_accept_a_method_code_sent_as_a_numeric_string() throws JsonProcessingException {
            var filters = List.of(new Filter(Filter.Name.HTTP_METHOD, Filter.Operator.IN, List.of("3", "POST")));
            var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)));
            var query = new MeasuresQuery(buildTimeRange(), filters, metrics);

            var jsonQuery = JSON.readTree(measuresAdapter.adapt(query));

            var terms = jsonQuery.at("/query/bool/filter/1/terms/http-method");
            assertThat(terms.get(0).isIntegralNumber()).isTrue();
            assertThat(terms.get(0).asInt()).isEqualTo(3);
            assertThat(terms.get(1).asInt()).isEqualTo(7);
        }

        @Test
        void should_throw_for_an_unknown_http_method() {
            var filters = List.of(new Filter(Filter.Name.HTTP_METHOD, Filter.Operator.EQ, "FETCH"));
            var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)));
            var query = new MeasuresQuery(buildTimeRange(), filters, metrics);

            assertThatThrownBy(() -> measuresAdapter.adapt(query))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("FETCH");
        }
    }

    @Nested
    class NumericRangeFilters {

        @Test
        void should_generate_range_query_with_gte_for_gateway_response_time() throws JsonProcessingException {
            var filters = List.of(new Filter(Filter.Name.HTTP_GATEWAY_RESPONSE_TIME, Filter.Operator.GTE, 1000));
            var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)));
            var query = new MeasuresQuery(buildTimeRange(), filters, metrics);

            var queryString = measuresAdapter.adapt(query);
            var jsonQuery = JSON.readTree(queryString);

            var rangeFilter = jsonQuery.at("/query/bool/filter/1/range/gateway-response-time-ms");
            assertThat(rangeFilter.isMissingNode()).isFalse();
            assertThat(rangeFilter.get("gte").asInt()).isEqualTo(1000);
            assertThat(rangeFilter.has("lte")).isFalse();
        }

        @Test
        void should_generate_range_query_with_lte_for_gateway_response_time() throws JsonProcessingException {
            var filters = List.of(new Filter(Filter.Name.HTTP_GATEWAY_RESPONSE_TIME, Filter.Operator.LTE, 500));
            var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)));
            var query = new MeasuresQuery(buildTimeRange(), filters, metrics);

            var queryString = measuresAdapter.adapt(query);
            var jsonQuery = JSON.readTree(queryString);

            var rangeFilter = jsonQuery.at("/query/bool/filter/1/range/gateway-response-time-ms");
            assertThat(rangeFilter.isMissingNode()).isFalse();
            assertThat(rangeFilter.get("lte").asInt()).isEqualTo(500);
            assertThat(rangeFilter.has("gte")).isFalse();
        }

        @Test
        void should_generate_range_query_with_gte_for_endpoint_response_time() throws JsonProcessingException {
            var filters = List.of(new Filter(Filter.Name.HTTP_ENDPOINT_RESPONSE_TIME, Filter.Operator.GTE, 200));
            var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)));
            var query = new MeasuresQuery(buildTimeRange(), filters, metrics);

            var queryString = measuresAdapter.adapt(query);
            var jsonQuery = JSON.readTree(queryString);

            var rangeFilter = jsonQuery.at("/query/bool/filter/1/range/endpoint-response-time-ms");
            assertThat(rangeFilter.isMissingNode()).isFalse();
            assertThat(rangeFilter.get("gte").asInt()).isEqualTo(200);
        }

        @Test
        void should_generate_range_query_with_gte_for_gateway_latency() throws JsonProcessingException {
            var filters = List.of(new Filter(Filter.Name.HTTP_GATEWAY_LATENCY, Filter.Operator.GTE, 50));
            var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)));
            var query = new MeasuresQuery(buildTimeRange(), filters, metrics);

            var queryString = measuresAdapter.adapt(query);
            var jsonQuery = JSON.readTree(queryString);

            var rangeFilter = jsonQuery.at("/query/bool/filter/1/range/gateway-latency-ms");
            assertThat(rangeFilter.isMissingNode()).isFalse();
            assertThat(rangeFilter.get("gte").asInt()).isEqualTo(50);
        }

        @Test
        void should_generate_range_query_with_gte_for_http_status() throws JsonProcessingException {
            var filters = List.of(new Filter(Filter.Name.HTTP_STATUS, Filter.Operator.GTE, 400));
            var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)));
            var query = new MeasuresQuery(buildTimeRange(), filters, metrics);

            var queryString = measuresAdapter.adapt(query);
            var jsonQuery = JSON.readTree(queryString);

            var rangeFilter = jsonQuery.at("/query/bool/filter/1/range/status");
            assertThat(rangeFilter.isMissingNode()).isFalse();
            assertThat(rangeFilter.get("gte").asInt()).isEqualTo(400);
        }

        @Test
        void should_generate_range_query_at_metric_level_for_gte() throws JsonProcessingException {
            var topLevelFilters = List.of(new Filter(Filter.Name.API, Filter.Operator.IN, List.of(API_ID)));
            var metricFilters = List.of(new Filter(Filter.Name.HTTP_GATEWAY_RESPONSE_TIME, Filter.Operator.GTE, 1000));
            var metrics = List.of(
                new MetricMeasuresQuery(Metric.HTTP_GATEWAY_RESPONSE_TIME, Set.of(Measure.AVG), metricFilters, List.of())
            );

            var query = new MeasuresQuery(buildTimeRange(), topLevelFilters, metrics);

            var queryString = measuresAdapter.adapt(query);
            var jsonQuery = JSON.readTree(queryString);

            var filterAgg = jsonQuery.at("/aggs/HTTP_GATEWAY_RESPONSE_TIME#__MEASURED__");
            assertThat(filterAgg.isMissingNode()).isFalse();

            var rangeClause = filterAgg.at("/filter/bool/filter/0/bool/must/0/range/gateway-response-time-ms");
            assertThat(rangeClause.isMissingNode()).isFalse();
            assertThat(rangeClause.get("gte").asInt()).isEqualTo(1000);
        }
    }

    /**
     * A module scoped by API kind: all calls of the APIs its kinds name by type, plus the calls an entrypoint
     * adds to one of its kinds on any API. Only the documents carrying an entrypoint can read the second arm.
     */
    @Nested
    class TrafficScopeFilter {

        private static final TrafficScope AIM = new TrafficScope(Set.of("studio"), Set.of("mcp"));

        private MeasuresQuery queryWith(TrafficScope scope) {
            return new MeasuresQuery(
                buildTimeRange(),
                List.of(new Filter(Filter.Name.TRAFFIC_SCOPE, Filter.Operator.IN, scope)),
                List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)))
            );
        }

        private static JsonObject apiTerms(FieldResolver resolver, String... apiIds) {
            var field = resolver.fromFilter(new Filter(Filter.Name.API, Filter.Operator.IN, List.of(apiIds)));
            return JsonObject.of("terms", JsonObject.of(field, new JsonArray(List.of(apiIds))));
        }

        @Test
        void should_select_the_calls_of_the_apis_in_scope_by_type_or_made_through_an_entrypoint_adding_a_kind() {
            var resolver = new HTTPFieldResolver();

            var filters = new FilterAdapter(resolver).adaptForHTTP(queryWith(AIM));

            assertThat(filters).contains(EntrypointScopeClause.apisOrEntrypoints(apiTerms(resolver, "studio"), List.of("mcp")));
        }

        @Test
        void should_keep_the_default_entrypoint_scope_next_to_the_traffic_scope() {
            var adapter = new FilterAdapter(new HTTPFieldResolver());

            assertThat(adapter.adaptForHTTP(queryWith(AIM))).contains(adapter.defaultHttpEntrypointScope());
        }

        /**
         * The entrypoints that add a kind serve request-shaped calls, which write no message: the connection phase
         * would only collect request ids without messages, and the message documents need no join to read the API.
         */
        @Test
        void should_apply_only_the_type_arm_to_message_queries_and_keep_their_direct_read() {
            var connections = new FilterAdapter(new HTTPFieldResolver()).adaptForMessageConnexion(queryWith(AIM));
            var messages = new FilterAdapter(new MessageFieldResolver());

            assertThat(connections).contains(apiTerms(new HTTPFieldResolver(), "studio"));
            assertThat(connections.encode()).doesNotContain("\"mcp\"");
            assertThat(messages.adaptForMessage(queryWith(AIM))).contains(apiTerms(new MessageFieldResolver(), "studio"));
            assertThat(messages.isFullyAppliedOnMessages(queryWith(AIM))).isTrue();
        }

        @Test
        void should_apply_only_the_type_arm_where_the_documents_carry_no_entrypoint() {
            var families = List.<Map.Entry<FieldResolver, Function<FilterAdapter, Function<Query, JsonArray>>>>of(
                Map.entry(new NativeApiFieldResolver(), adapter -> adapter::adaptForNative),
                Map.entry(new EventMetricsFieldResolver(), adapter -> adapter::adaptForEventMetrics),
                Map.entry(new HTTPFieldResolver(), adapter -> adapter::adaptForEdge),
                Map.entry(new AuthzFieldResolver(), adapter -> adapter::adaptForAuthz),
                Map.entry(new AuthzTrafficFieldResolver(), adapter -> adapter::adaptForAuthzTraffic)
            );

            for (var family : families) {
                var filters = family.getValue().apply(new FilterAdapter(family.getKey())).apply(queryWith(AIM));

                assertThat(filters).as(family.getKey().getClass().getSimpleName()).contains(apiTerms(family.getKey(), "studio"));
                assertThat(filters.encode()).as(family.getKey().getClass().getSimpleName()).doesNotContain("\"mcp\"");
            }
        }

        @Test
        void should_match_nothing_where_the_documents_carry_no_entrypoint_and_no_api_is_in_scope_by_type() {
            var filters = new FilterAdapter(new NativeApiFieldResolver()).adaptForNative(
                queryWith(new TrafficScope(Set.of(), Set.of("mcp")))
            );

            assertThat(filters).contains(JsonObject.of("match_none", JsonObject.of()));
        }
    }

    @Nested
    class HttpEntrypointFilter {

        private final FilterAdapter filterAdapter = new FilterAdapter(new HTTPFieldResolver());

        @Test
        void should_leave_out_every_entrypoint_outside_the_http_scope_by_default() {
            var scope = filterAdapter.defaultHttpEntrypointScope();

            var mustNot = scope.getJsonObject("bool").getJsonArray("must_not");
            assertThat(mustNot).hasSize(2);
            assertThat(mustNot.getJsonObject(0).getJsonObject("terms").getJsonArray(ENTRYPOINT_FIELD).getList()).containsExactly(
                "native-kafka",
                "edge",
                "authzen",
                "sse",
                "webhook",
                "websocket",
                "tcp-proxy",
                "webhook-tls"
            );
            assertThat(
                mustNot.getJsonObject(1).getJsonObject("terms").getJsonArray(ENTRYPOINT_FIELD + ".keyword").getList()
            ).containsExactly("native-kafka", "edge", "authzen", "sse", "webhook", "websocket", "tcp-proxy", "webhook-tls");
        }

        @Test
        void should_not_carry_a_field_missing_fallback_since_an_exclusion_keeps_documents_without_an_entrypoint() {
            var scope = filterAdapter.defaultHttpEntrypointScope();

            assertThat(scope.encode()).doesNotContain("exists");
        }

        @Test
        void should_honour_an_explicit_entrypoint_filter_exactly_and_skip_the_default_scope() throws JsonProcessingException {
            var filters = List.of(new Filter(Filter.Name.ENTRYPOINT, Filter.Operator.IN, List.of("mcp-proxy", "sse")));
            var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)));
            var query = new MeasuresQuery(buildTimeRange(), filters, metrics);

            var jsonQuery = JSON.readTree(new HTTPMeasuresQueryAdapter().adapt(query));

            var filterArray = jsonQuery.at("/query/bool/filter");
            var terms = jsonQuery.at("/query/bool/filter/1/bool/should/0/terms/entrypoint-id");
            assertThat(terms.isArray()).isTrue();
            assertThat(terms.get(0).asText()).isEqualTo("mcp-proxy");
            assertThat(terms.get(1).asText()).isEqualTo("sse");
            for (var node : filterArray) {
                assertThat(node.has("bool") && node.get("bool").has("must_not"))
                    .as("the default scope must not be added next to an explicit ENTRYPOINT filter")
                    .isFalse();
            }
        }

        @Test
        void should_reach_documents_without_an_entrypoint_through_the_synthetic_value() throws JsonProcessingException {
            var filters = List.of(new Filter(Filter.Name.ENTRYPOINT, Filter.Operator.EQ, "(none)"));
            var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)));
            var query = new MeasuresQuery(buildTimeRange(), filters, metrics);

            var jsonQuery = JSON.readTree(new HTTPMeasuresQueryAdapter().adapt(query));

            assertThat(jsonQuery.at("/query/bool/filter/1/bool/must_not/exists/field").asText()).isEqualTo("entrypoint-id");
        }

        @Test
        void should_read_a_single_entrypoint_sent_under_the_in_operator() throws JsonProcessingException {
            // The v2 analytics schema lets a scalar carry IN; the generic path used to wrap it, so refusing it
            // here would turn a request that worked into a 500.
            var filters = List.of(new Filter(Filter.Name.ENTRYPOINT, Filter.Operator.IN, "mcp"));
            var query = new MeasuresQuery(
                buildTimeRange(),
                filters,
                List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)))
            );

            var jsonQuery = JSON.readTree(new HTTPMeasuresQueryAdapter().adapt(query));

            assertThat(jsonQuery.at("/query/bool/filter/1/bool/should/0/terms/entrypoint-id/0").asText()).isEqualTo("mcp");
        }

        @Test
        void should_select_nothing_when_the_entrypoint_filter_names_no_value() throws JsonProcessingException {
            var filters = List.of(new Filter(Filter.Name.ENTRYPOINT, Filter.Operator.IN, List.of()));
            var query = new MeasuresQuery(
                buildTimeRange(),
                filters,
                List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)))
            );

            var jsonQuery = JSON.readTree(new HTTPMeasuresQueryAdapter().adapt(query));

            assertThat(jsonQuery.at("/query/bool/filter/1/match_none").isMissingNode()).isFalse();
        }

        @Test
        void should_add_the_default_scope_when_no_entrypoint_filter_is_given() throws JsonProcessingException {
            var filters = List.of(new Filter(Filter.Name.API, Filter.Operator.EQ, API_ID));
            var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)));
            var query = new MeasuresQuery(buildTimeRange(), filters, metrics);

            var jsonQuery = JSON.readTree(new HTTPMeasuresQueryAdapter().adapt(query));

            var defaultScope = jsonQuery.at("/query/bool/filter/2/bool/must_not");
            assertThat(defaultScope.isArray()).as("the default scope is the last filter of an unfiltered HTTP query").isTrue();
            assertThat(defaultScope.get(0).at("/terms/entrypoint-id").get(0).asText()).isEqualTo("native-kafka");
        }

        @Test
        void should_widen_entrypoint_scope_for_tls_facet_queries_to_include_message_tcp_and_native_kafka() {
            var tlsFacet = new AdditionalMetricField(AdditionalMetricField.ValueType.KEYWORD, "keyword_tls_protocol");
            var query = new FacetsQuery(
                buildTimeRange(),
                List.of(new Filter(Filter.Name.API, Filter.Operator.EQ, API_ID)),
                List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT))),
                List.of(Facet.APPLICATION, Facet.API, tlsFacet)
            );

            var adapted = filterAdapter.adaptForHTTP(query);

            var scopeClause = adapted.getJsonObject(adapted.size() - 1);
            assertThat(scopeClause).isEqualTo(EntrypointScopeClause.tlsDefault());
            assertThat(scopeClause.encode())
                .contains("\"edge\"", "\"authzen\"")
                .doesNotContain("\"sse\"", "\"websocket\"", "\"webhook\"", "\"tcp-proxy\"", "\"native-kafka\"");
        }

        @Test
        void should_widen_entrypoint_scope_when_explicit_all_gateway_entrypoints_sentinel_is_used() {
            var query = new FacetsQuery(
                buildTimeRange(),
                List.of(new Filter(Filter.Name.ENTRYPOINT, Filter.Operator.EQ, ObservabilityEntrypoints.ALL_GATEWAY_ENTRYPOINTS_VALUE)),
                List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT))),
                List.of(Facet.APPLICATION, Facet.HOST)
            );

            var adapted = filterAdapter.adaptForHTTP(query);

            assertThat(adapted.getJsonObject(1)).isEqualTo(EntrypointScopeClause.tlsDefault());
            assertThat(adapted.getJsonObject(1).encode()).doesNotContain(ObservabilityEntrypoints.WEBHOOK_TLS.id());
            assertThat(adapted).hasSize(2);
        }

        @Test
        void should_exclude_synthetic_webhook_tls_from_default_http_scope_but_keep_it_in_tls_scope() {
            var defaultQuery = new MeasuresQuery(
                buildTimeRange(),
                List.of(new Filter(Filter.Name.API, Filter.Operator.EQ, API_ID)),
                List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)))
            );
            var defaultAdapted = filterAdapter.adaptForHTTP(defaultQuery);
            assertThat(defaultAdapted.getJsonObject(defaultAdapted.size() - 1).encode()).contains(
                ObservabilityEntrypoints.WEBHOOK_TLS.id()
            );

            var tlsFacet = new AdditionalMetricField(AdditionalMetricField.ValueType.KEYWORD, "keyword_tls_protocol");
            var tlsQuery = new FacetsQuery(
                buildTimeRange(),
                List.of(new Filter(Filter.Name.API, Filter.Operator.EQ, API_ID)),
                List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT))),
                List.of(tlsFacet)
            );
            var tlsAdapted = filterAdapter.adaptForHTTP(tlsQuery);
            assertThat(tlsAdapted.getJsonObject(tlsAdapted.size() - 1).encode()).doesNotContain(ObservabilityEntrypoints.WEBHOOK_TLS.id());
        }

        @Test
        void should_preserve_dedicated_family_combined_with_all_gateway_entrypoints_sentinel() throws JsonProcessingException {
            var metricFilter = new Filter(
                Filter.Name.ENTRYPOINT,
                Filter.Operator.IN,
                List.of(ObservabilityEntrypoints.ALL_GATEWAY_ENTRYPOINTS_VALUE, ObservabilityEntrypoints.EDGE.id())
            );
            var combinedMetric = new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT), List.of(metricFilter), List.of());
            var ordinaryMetric = new MetricMeasuresQuery(Metric.HTTP_ERRORS, Set.of(Measure.COUNT));
            var query = new MeasuresQuery(buildTimeRange(), List.of(), List.of(combinedMetric, ordinaryMetric));

            var jsonQuery = JSON.readTree(new HTTPMeasuresQueryAdapter().adapt(query));

            // Outer scope is unconstrained because a metric explicitly names a TLS-excluded family ("edge").
            assertThat(jsonQuery.at("/query/bool/filter")).hasSize(1);
            var combinedScope = jsonQuery.at("/aggs/HTTP_REQUESTS#__COUNTED__/filter/bool/filter/0/bool/must/0");
            assertThat(combinedScope.toString()).isEqualTo(
                EntrypointScopeClause.excluding(List.of(ObservabilityEntrypoints.AUTHZ.id())).encode()
            );
            assertThat(jsonQuery.at("/aggs/HTTP_ERRORS#__COUNTED__/filter").toString()).contains(
                EntrypointScopeClause.analyticsDefault().encode()
            );
        }

        @Test
        void should_widen_entrypoint_scope_when_explicit_all_gateway_entrypoints_sentinel_is_used_in_metric_filters()
            throws JsonProcessingException {
            var metricFilter = new Filter(
                Filter.Name.ENTRYPOINT,
                Filter.Operator.EQ,
                ObservabilityEntrypoints.ALL_GATEWAY_ENTRYPOINTS_VALUE
            );
            var query = new MeasuresQuery(
                buildTimeRange(),
                List.of(),
                List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT), List.of(metricFilter), List.of()))
            );

            var jsonQuery = JSON.readTree(new HTTPMeasuresQueryAdapter().adapt(query));

            var outerScope = jsonQuery.at("/query/bool/filter/1");
            assertThat(outerScope.toString()).isEqualTo(EntrypointScopeClause.tlsDefault().encode());
            assertThat(outerScope.toString()).doesNotContain(
                "\"sse\"",
                "\"websocket\"",
                "\"webhook\"",
                "\"tcp-proxy\"",
                "\"native-kafka\""
            );
            var metricScope = jsonQuery.at("/aggs/HTTP_REQUESTS#__COUNTED__/filter/bool/filter/0/bool/must/0");
            assertThat(metricScope.toString()).isEqualTo(EntrypointScopeClause.tlsDefault().encode());
        }

        @Test
        void should_keep_ordinary_http_metrics_on_default_http_scope_in_mixed_tls_and_http_measures_query() throws JsonProcessingException {
            var tlsFilter = new Filter(
                new AdditionalMetricField(AdditionalMetricField.ValueType.KEYWORD, "keyword_tls_protocol"),
                Filter.Operator.EQ,
                "TLSv1.3"
            );
            var tlsMetric = new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT), List.of(tlsFilter), List.of());
            var ordinaryErrorMetric = new MetricMeasuresQuery(Metric.HTTP_ERRORS, Set.of(Measure.COUNT));
            var ordinaryLatencyMetric = new MetricMeasuresQuery(Metric.HTTP_GATEWAY_RESPONSE_TIME, Set.of(Measure.AVG));
            var query = new MeasuresQuery(buildTimeRange(), List.of(), List.of(tlsMetric, ordinaryErrorMetric, ordinaryLatencyMetric));

            var jsonQuery = JSON.readTree(new HTTPMeasuresQueryAdapter().adapt(query));

            assertThat(jsonQuery.at("/query/bool/filter/1").toString()).isEqualTo(EntrypointScopeClause.tlsDefault().encode());
            assertThat(jsonQuery.at("/aggs/HTTP_REQUESTS#__COUNTED__/filter").toString())
                .contains("\"additional-metrics.keyword_tls_protocol\":\"TLSv1.3\"")
                .doesNotContain("\"tcp-proxy\"", "\"native-kafka\"");
            assertThat(jsonQuery.at("/aggs/HTTP_ERRORS#__COUNTED__/filter").toString()).contains(
                EntrypointScopeClause.analyticsDefault().encode()
            );
            assertThat(jsonQuery.at("/aggs/HTTP_GATEWAY_RESPONSE_TIME#__MEASURED__/filter").toString()).contains(
                EntrypointScopeClause.analyticsDefault().encode()
            );
        }

        @Test
        void should_keep_ordinary_http_metric_on_default_http_scope_in_mixed_wildcard_and_http_facets_query()
            throws JsonProcessingException {
            var wildcardMetric = new MetricMeasuresQuery(
                Metric.HTTP_REQUESTS,
                Set.of(Measure.COUNT),
                List.of(new Filter(Filter.Name.ENTRYPOINT, Filter.Operator.EQ, ObservabilityEntrypoints.ALL_GATEWAY_ENTRYPOINTS_VALUE)),
                List.of()
            );
            var ordinaryMetric = new MetricMeasuresQuery(Metric.HTTP_ERRORS, Set.of(Measure.COUNT));
            var query = new FacetsQuery(buildTimeRange(), List.of(), List.of(wildcardMetric, ordinaryMetric), List.of(Facet.API));

            var jsonQuery = JSON.readTree(new HTTPFacetsQueryAdapter().adapt(query));
            var errorScopeAgg = jsonQuery.path("aggs").path(AuthzMeasuresQueryAdapter.scopeAggName(Metric.HTTP_ERRORS));

            assertThat(jsonQuery.at("/query/bool/filter/1").toString()).isEqualTo(EntrypointScopeClause.tlsDefault().encode());
            assertThat(jsonQuery.at("/aggs/HTTP_REQUESTS#API").isMissingNode()).isFalse();
            assertThat(errorScopeAgg.path("filter").toString()).contains(EntrypointScopeClause.analyticsDefault().encode());
            assertThat(errorScopeAgg.path("aggs").path("HTTP_ERRORS#API").isMissingNode()).isFalse();
        }

        /**
         * The connections a message query aggregates over are selected by API, never by entrypoint. Adding the
         * HTTP default here would hide the Message APIs served over sse, webhook or websocket from message
         * analytics — the GMA-513 regression, which returned when the default was widened elsewhere.
         */
        @Test
        void should_not_scope_the_message_connections_by_entrypoint() {
            var filters = List.of(new Filter(Filter.Name.API, Filter.Operator.EQ, API_ID));
            var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)));

            var connexionFilters = filterAdapter.adaptForMessageConnexion(new MeasuresQuery(buildTimeRange(), filters, metrics));

            assertThat(connexionFilters.encode()).doesNotContain(FilterAdapter.ENTRYPOINT_FIELD);
        }

        /** An entrypoint the caller asked for is still theirs to apply: only the default stays out. */
        @Test
        void should_pass_an_explicit_entrypoint_filter_through_to_the_message_connections() {
            var filters = List.of(
                new Filter(Filter.Name.API, Filter.Operator.EQ, API_ID),
                new Filter(Filter.Name.ENTRYPOINT, Filter.Operator.IN, List.of("sse"))
            );
            var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)));

            var connexionFilters = filterAdapter.adaptForMessageConnexion(new MeasuresQuery(buildTimeRange(), filters, metrics));

            assertThat(connexionFilters.encode()).contains("sse");
        }
    }

    @Nested
    class AuthzScope {

        private final FilterAdapter authzFilterAdapter = new FilterAdapter(new AuthzFieldResolver());

        @Test
        void should_close_every_authz_query_on_the_resolved_decisions_of_the_authz_decision_point() {
            var filters = List.of(new Filter(Filter.Name.API, Filter.Operator.EQ, API_ID));
            var metrics = List.of(new MetricMeasuresQuery(Metric.AUTHZ_DECISIONS, Set.of(Measure.COUNT)));

            var jsonFilters = authzFilterAdapter.adaptForAuthz(new MeasuresQuery(buildTimeRange(), filters, metrics));

            assertThat(jsonFilters.getJsonObject(jsonFilters.size() - 2)).isEqualTo(
                JsonObject.of("term", JsonObject.of("decision-point-type", "authz"))
            );
            assertThat(jsonFilters.getJsonObject(jsonFilters.size() - 1)).isEqualTo(
                JsonObject.of("term", JsonObject.of("phase", "RESOLVED"))
            );
        }

        @Test
        void should_apply_the_pdp_filter_to_an_authz_query() {
            var filters = List.of(new Filter(Filter.Name.AUTHZ_PDP, Filter.Operator.IN, List.of("pdp-b")));
            var metrics = List.of(new MetricMeasuresQuery(Metric.AUTHZ_DECISIONS, Set.of(Measure.COUNT)));

            var jsonFilters = authzFilterAdapter.adaptForAuthz(new MeasuresQuery(buildTimeRange(), filters, metrics));

            assertThat(jsonFilters.encode()).contains("\"decision-point-id\"").contains("pdp-b");
        }

        @ParameterizedTest
        @EnumSource(value = Filter.Name.class, names = { "AUTHZ_OPERATION", "AUTHZ_SEARCH_TYPE" })
        void should_match_no_decision_when_filtered_on_a_field_only_traffic_carries(Filter.Name name) {
            var filters = List.of(new Filter(name, Filter.Operator.EQ, "search"));
            var metrics = List.of(new MetricMeasuresQuery(Metric.AUTHZ_DECISIONS, Set.of(Measure.COUNT)));

            var jsonFilters = authzFilterAdapter.adaptForAuthz(new MeasuresQuery(buildTimeRange(), filters, metrics));

            assertThat(jsonFilters.getJsonObject(jsonFilters.size() - 1)).isEqualTo(JsonObject.of("match_none", JsonObject.of()));
        }
    }

    @Nested
    class AuthzEntityRefFilters {

        private final AuthzMeasuresQueryAdapter authzMeasuresAdapter = new AuthzMeasuresQueryAdapter();

        @Test
        void should_keep_a_range_query_for_a_subject_compared_with_gte() throws JsonProcessingException {
            var filters = List.of(new Filter(Filter.Name.AUTHZ_SUBJECT_ID, Filter.Operator.GTE, "m"));
            var metrics = List.of(new MetricMeasuresQuery(Metric.AUTHZ_DECISIONS, Set.of(Measure.COUNT)));

            var jsonQuery = JSON.readTree(authzMeasuresAdapter.adapt(new MeasuresQuery(buildTimeRange(), filters, metrics)));

            assertThat(jsonQuery.at("/query/bool/filter/1/range/subject-id/gte").asText()).isEqualTo("m");
        }

        @Test
        void should_share_one_entity_reference_budget_across_every_subject_and_resource_condition() {
            var filters = new ArrayList<Filter>();
            IntStream.range(0, 50).forEach(i ->
                filters.add(new Filter(Filter.Name.AUTHZ_SUBJECT_ID, Filter.Operator.EQ, "T" + i + "::a::b::c"))
            );
            filters.add(new Filter(Filter.Name.AUTHZ_RESOURCE_ID, Filter.Operator.EQ, "Doc::\"d1\""));
            var metrics = List.of(new MetricMeasuresQuery(Metric.AUTHZ_DECISIONS, Set.of(Measure.COUNT)));

            var query = authzMeasuresAdapter.adapt(new MeasuresQuery(buildTimeRange(), filters, metrics));

            assertThat(occurrences(query, "\"subject-type\"")).isEqualTo(128);
            assertThat(occurrences(query, "\"resource-type\"")).isZero();
        }

        @Test
        void should_read_no_entity_type_outside_an_authz_query() {
            var adapter = new FilterAdapter(new AuthzFieldResolver());

            var clause = adapter.adaptMetricFilters(
                List.of(new Filter(Filter.Name.AUTHZ_SUBJECT_ID, Filter.Operator.EQ, "User::\"alice\""))
            );

            assertThat(occurrences(clause.encode(), "\"subject-type\"")).isZero();
            assertThat(occurrences(clause.encode(), "\"subject-id\"")).isEqualTo(1);
        }

        private static int occurrences(String text, String needle) {
            int count = 0;
            for (int at = text.indexOf(needle); at >= 0; at = text.indexOf(needle, at + needle.length())) {
                count++;
            }
            return count;
        }
    }

    @Nested
    class EndUserFilters {

        @Test
        void should_match_the_calls_without_an_end_user_when_a_condition_names_no_end_user() throws JsonProcessingException {
            var filters = List.of(new Filter(Filter.Name.USER, Filter.Operator.EQ, EndUser.NONE));
            var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)));

            var jsonQuery = JSON.readTree(measuresAdapter.adapt(new MeasuresQuery(buildTimeRange(), filters, metrics)));

            var clause = jsonQuery.at("/query/bool/filter/1/bool");
            assertThat(clause.at("/minimum_should_match").asInt()).isEqualTo(1);
            assertThat(clause.at("/should/0/bool/must_not/exists/field").asText()).isEqualTo("user");
            assertThat(clause.at("/should/1/terms/user/0").asText()).isEqualTo(EndUser.NONE);
        }

        @Test
        void should_match_the_calls_without_an_end_user_beside_the_named_users() throws JsonProcessingException {
            var filters = List.of(new Filter(Filter.Name.USER, Filter.Operator.IN, List.of("alice", EndUser.NONE)));
            var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)));

            var jsonQuery = JSON.readTree(measuresAdapter.adapt(new MeasuresQuery(buildTimeRange(), filters, metrics)));

            var clause = jsonQuery.at("/query/bool/filter/1/bool");
            assertThat(clause.at("/should/0/bool/must_not/exists/field").asText()).isEqualTo("user");
            assertThat(clause.at("/should/1/terms/user/0").asText()).isEqualTo("alice");
            assertThat(clause.at("/should/1/terms/user/1").asText()).isEqualTo(EndUser.NONE);
        }
    }
}
