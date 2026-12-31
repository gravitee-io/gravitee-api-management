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
package io.gravitee.apim.infra.domain_service.analytics_engine.definition;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.gravitee.apim.core.analytics_engine.model.AnalyticsDefinitionSpec;
import io.gravitee.apim.core.analytics_engine.model.ApiSpec;
import io.gravitee.apim.core.analytics_engine.model.FacetSpec;
import io.gravitee.apim.core.analytics_engine.model.FilterSpec;
import io.gravitee.apim.core.analytics_engine.model.MetricSpec;
import io.gravitee.apim.core.observability.model.FilterOperator;
import io.gravitee.apim.core.observability.model.FilterType;
import io.gravitee.apim.core.observability.model.Signal;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * @author GraviteeSource Team
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class AnalyticsDefinitionYAMLQueryServiceTest {

    @Nested
    class NameIndex {

        @Test
        void should_resolve_a_filter_by_name() {
            var service = new AnalyticsDefinitionYAMLQueryService();

            assertThat(service.findFilter(FilterSpec.Name.HTTP_METHOD)).hasValueSatisfying(spec ->
                assertThat(spec.name()).isEqualTo(FilterSpec.Name.HTTP_METHOD)
            );
        }

        @Test
        void should_index_every_filter_the_catalog_declares() {
            var service = new AnalyticsDefinitionYAMLQueryService();

            assertThat(service.getAllFilters()).allSatisfy(spec -> assertThat(service.findFilter(spec.name())).contains(spec));
        }

        @Test
        void should_reject_a_catalog_declaring_the_same_filter_twice() {
            // A copy-pasted block would otherwise resolve to whichever entry loaded first, and the second one
            // would never be read — a silent catalog bug is exactly what the signal axis exists to prevent.
            var duplicated = List.of(filterNamed(FilterSpec.Name.HTTP_METHOD), filterNamed(FilterSpec.Name.HTTP_METHOD));

            assertThatThrownBy(() -> AnalyticsDefinitionYAMLQueryService.indexByName(duplicated))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("HTTP_METHOD")
                .hasMessageContaining("declared more than once");
        }

        private FilterSpec filterNamed(FilterSpec.Name name) {
            return new FilterSpec(
                name,
                name.name(),
                FilterType.STRING,
                List.of(),
                null,
                List.of(FilterOperator.EQ),
                List.of(),
                Set.of(Signal.ANALYTICS)
            );
        }
    }

    @Nested
    class Operators {

        // A filter with no operator is unusable: the filter bar renders it with nothing to pick, and the
        // catalog is the only place that says what an engine accepts — nothing downstream validates it.
        @Test
        void should_advertise_at_least_one_operator_for_every_filter() {
            var service = new AnalyticsDefinitionYAMLQueryService();

            var withoutOperator = service
                .getAllFilters()
                .stream()
                .filter(spec -> spec.operators() == null || spec.operators().isEmpty())
                .map(FilterSpec::name)
                .toList();

            assertThat(withoutOperator).isEmpty();
        }
    }

    /** The lib renders a unit suffix from the served unit: the LLM token and cost metrics must say which they carry. */
    @Nested
    class Units {

        private final AnalyticsDefinitionYAMLQueryService service = new AnalyticsDefinitionYAMLQueryService();

        @ParameterizedTest
        @EnumSource(
            value = MetricSpec.Name.class,
            names = { "LLM_PROMPT_TOKEN_SENT", "LLM_PROMPT_TOKEN_RECEIVED", "LLM_PROMPT_TOTAL_TOKEN", "EDGE_TOKENS_IN", "EDGE_TOKENS_OUT" }
        )
        void should_count_the_token_metrics_in_tokens(MetricSpec.Name metric) {
            assertThat(service.findMetric(metric)).map(MetricSpec::unit).contains(MetricSpec.Unit.TOKENS);
        }

        @ParameterizedTest
        @EnumSource(
            value = MetricSpec.Name.class,
            names = { "LLM_PROMPT_TOKEN_SENT_COST", "LLM_PROMPT_TOKEN_RECEIVED_COST", "LLM_PROMPT_TOKEN_TOTAL_COST" }
        )
        void should_count_the_llm_cost_metrics_in_a_currency(MetricSpec.Name metric) {
            assertThat(service.findMetric(metric)).map(MetricSpec::unit).contains(MetricSpec.Unit.CURRENCY);
        }

        @Test
        void should_count_every_token_metric_that_is_not_a_cost_in_tokens() {
            assertThat(everyMetric())
                .filteredOn(metric -> metric.name().name().contains("TOKEN") && !metric.name().name().endsWith("_COST"))
                .isNotEmpty()
                .allSatisfy(metric -> assertThat(metric.unit()).as(metric.name().name()).isEqualTo(MetricSpec.Unit.TOKENS));
        }

        @Test
        void should_count_every_cost_metric_in_a_currency() {
            assertThat(everyMetric())
                .filteredOn(metric -> metric.name().name().endsWith("_COST"))
                .isNotEmpty()
                .allSatisfy(metric -> assertThat(metric.unit()).as(metric.name().name()).isEqualTo(MetricSpec.Unit.CURRENCY));
        }

        private List<MetricSpec> everyMetric() {
            return Arrays.stream(ApiSpec.Name.values())
                .flatMap(kind -> service.getMetrics(kind).stream())
                .toList();
        }

        @Test
        void should_give_every_metric_a_unit() {
            for (var kind : ApiSpec.Name.values()) {
                assertThat(service.getMetrics(kind)).allSatisfy(metric -> assertThat(metric.unit()).as(metric.name().name()).isNotNull());
            }
        }
    }

    @Nested
    class Measures {

        private final AnalyticsDefinitionYAMLQueryService service = new AnalyticsDefinitionYAMLQueryService();

        /** COUNT counts the documents carrying the value, as on every metric; SUM is the total the LLM dashboards show. */
        @ParameterizedTest
        @EnumSource(
            value = MetricSpec.Name.class,
            names = {
                "LLM_PROMPT_TOKEN_SENT",
                "LLM_PROMPT_TOKEN_RECEIVED",
                "LLM_PROMPT_TOKEN_SENT_COST",
                "LLM_PROMPT_TOKEN_RECEIVED_COST",
                "LLM_PROMPT_TOTAL_TOKEN",
                "LLM_PROMPT_TOKEN_TOTAL_COST",
            }
        )
        void should_count_sum_and_average_the_llm_metrics(MetricSpec.Name metric) {
            assertThat(service.findMetric(metric))
                .map(MetricSpec::measures)
                .hasValueSatisfying(measures ->
                    assertThat(measures).containsExactlyInAnyOrder(MetricSpec.Measure.COUNT, MetricSpec.Measure.SUM, MetricSpec.Measure.AVG)
                );
        }

        /** One Edge shadow AI report document carries the number of detections of a provider and process over its period. */
        @Test
        void should_total_the_edge_detections_and_count_their_reports() {
            assertThat(service.findMetric(MetricSpec.Name.EDGE_DETECTION_COUNT))
                .map(MetricSpec::measures)
                .hasValueSatisfying(measures ->
                    assertThat(measures).containsExactlyInAnyOrder(MetricSpec.Measure.COUNT, MetricSpec.Measure.SUM)
                );
        }

        /**
         * Clients start a new widget on a metric's first measure, so it is the measure of the metric's kind: SUM on an
         * additive value (tokens, a cost, a carried count), COUNT on a counter of requests or events, AVG on a
         * distribution, MAX on a gauge and PERCENTAGE on a rate. The kind is stated here, not read from the measures
         * served: an additive value and a counter both serve COUNT, and a unit does not tell them apart (NUMBER is
         * a counter, a carried count or a gauge; BYTES a distribution or a total).
         */
        @ParameterizedTest
        @EnumSource(MetricSpec.Name.class)
        void should_list_first_the_measure_of_its_kind_on_every_built_in_metric(MetricSpec.Name name) {
            var kind = kindOf(name);
            assertThat(kind).as(name + " has a kind").isPresent();
            assertThat(service.findMetric(name))
                .map(metric -> metric.measures().getFirst())
                .contains(kind.get().firstMeasure);
        }

        @Test
        void should_state_one_kind_for_every_built_in_metric() {
            assertThat(NAMES_BY_KIND.values().stream().flatMap(List::stream)).containsExactlyInAnyOrder(MetricSpec.Name.values());
        }

        /** The units that name a kind, as the library defaults a new widget by unit. */
        @Test
        void should_give_tokens_and_costs_an_additive_kind_and_durations_a_distribution() {
            var builtIns = Arrays.stream(MetricSpec.Name.values()).map(service::findMetric).flatMap(Optional::stream).toList();

            assertThat(builtIns)
                .filteredOn(metric -> metric.unit() == MetricSpec.Unit.TOKENS || metric.unit() == MetricSpec.Unit.CURRENCY)
                .isNotEmpty()
                .allSatisfy(metric -> assertThat(kindOf(metric.name())).as(metric.name().name()).contains(Kind.ADDITIVE));
            assertThat(builtIns)
                .filteredOn(metric -> metric.unit() == MetricSpec.Unit.MILLISECONDS)
                .isNotEmpty()
                .allSatisfy(metric -> assertThat(kindOf(metric.name())).as(metric.name().name()).contains(Kind.DISTRIBUTION));
        }

        private enum Kind {
            ADDITIVE(MetricSpec.Measure.SUM),
            COUNTER(MetricSpec.Measure.COUNT),
            DISTRIBUTION(MetricSpec.Measure.AVG),
            GAUGE(MetricSpec.Measure.MAX),
            RATE(MetricSpec.Measure.PERCENTAGE);

            private final MetricSpec.Measure firstMeasure;

            Kind(MetricSpec.Measure firstMeasure) {
                this.firstMeasure = firstMeasure;
            }
        }

        private static final Map<Kind, List<MetricSpec.Name>> NAMES_BY_KIND = Map.of(
            Kind.ADDITIVE,
            List.of(
                MetricSpec.Name.LLM_PROMPT_TOKEN_SENT,
                MetricSpec.Name.LLM_PROMPT_TOKEN_RECEIVED,
                MetricSpec.Name.LLM_PROMPT_TOKEN_SENT_COST,
                MetricSpec.Name.LLM_PROMPT_TOKEN_RECEIVED_COST,
                MetricSpec.Name.LLM_PROMPT_TOTAL_TOKEN,
                MetricSpec.Name.LLM_PROMPT_TOKEN_TOTAL_COST,
                MetricSpec.Name.EDGE_DETECTION_COUNT,
                MetricSpec.Name.EDGE_TOKENS_IN,
                MetricSpec.Name.EDGE_TOKENS_OUT,
                MetricSpec.Name.NATIVE_MESSAGES_PRODUCED_DOWNSTREAM,
                MetricSpec.Name.NATIVE_MESSAGES_PRODUCED_UPSTREAM,
                MetricSpec.Name.NATIVE_MESSAGES_CONSUMED_DOWNSTREAM,
                MetricSpec.Name.NATIVE_MESSAGES_CONSUMED_UPSTREAM,
                MetricSpec.Name.NATIVE_BYTES_PRODUCED_DOWNSTREAM,
                MetricSpec.Name.NATIVE_BYTES_PRODUCED_UPSTREAM,
                MetricSpec.Name.NATIVE_BYTES_CONSUMED_DOWNSTREAM,
                MetricSpec.Name.NATIVE_BYTES_CONSUMED_UPSTREAM,
                MetricSpec.Name.NATIVE_AUTHENTICATIONS_SUCCESS_DOWNSTREAM,
                MetricSpec.Name.NATIVE_AUTHENTICATIONS_SUCCESS_UPSTREAM,
                MetricSpec.Name.NATIVE_AUTHENTICATIONS_FAILURE_DOWNSTREAM,
                MetricSpec.Name.NATIVE_AUTHENTICATIONS_FAILURE_UPSTREAM,
                MetricSpec.Name.NATIVE_OPERATIONS_RECEIVED,
                MetricSpec.Name.NATIVE_OPERATIONS_FORWARDED,
                MetricSpec.Name.NATIVE_OPERATIONS_ANSWERED,
                MetricSpec.Name.NATIVE_OPERATIONS_COMPLETED
            ),
            Kind.COUNTER,
            List.of(
                MetricSpec.Name.HTTP_REQUESTS,
                MetricSpec.Name.HTTP_ERRORS,
                MetricSpec.Name.MESSAGES,
                MetricSpec.Name.MESSAGE_ERRORS,
                MetricSpec.Name.EDGE_HEARTBEAT_COUNT,
                MetricSpec.Name.NATIVE_CONNECTIONS_SUMMARY,
                MetricSpec.Name.AUTHZ_OPERATIONS,
                MetricSpec.Name.AUTHZ_DECISIONS,
                MetricSpec.Name.AUTHZ_PERMITS,
                MetricSpec.Name.AUTHZ_FORBIDS,
                MetricSpec.Name.AUTHZ_NOT_APPLICABLE,
                MetricSpec.Name.AUTHZ_SEARCHES,
                MetricSpec.Name.AUTHZ_FAILURES
            ),
            Kind.DISTRIBUTION,
            List.of(
                MetricSpec.Name.HTTP_REQUEST_CONTENT_LENGTH,
                MetricSpec.Name.HTTP_RESPONSE_CONTENT_LENGTH,
                MetricSpec.Name.HTTP_ENDPOINT_RESPONSE_TIME,
                MetricSpec.Name.HTTP_GATEWAY_RESPONSE_TIME,
                MetricSpec.Name.HTTP_GATEWAY_LATENCY,
                MetricSpec.Name.MESSAGE_PAYLOAD_SIZE,
                MetricSpec.Name.MESSAGE_GATEWAY_LATENCY,
                MetricSpec.Name.NATIVE_OPERATION_GATEWAY_REQUEST_DURATION,
                MetricSpec.Name.NATIVE_OPERATION_BROKER_DURATION,
                MetricSpec.Name.NATIVE_OPERATION_GATEWAY_RESPONSE_DURATION,
                MetricSpec.Name.AUTHZ_EVAL_DURATION
            ),
            Kind.GAUGE,
            List.of(MetricSpec.Name.NATIVE_ACTIVE_CONNECTIONS_DOWNSTREAM, MetricSpec.Name.NATIVE_ACTIVE_CONNECTIONS_UPSTREAM),
            Kind.RATE,
            List.of(MetricSpec.Name.HTTP_ERROR_RATE)
        );

        private static Optional<Kind> kindOf(MetricSpec.Name name) {
            return NAMES_BY_KIND.entrySet()
                .stream()
                .filter(entry -> entry.getValue().contains(name))
                .map(Map.Entry::getKey)
                .findFirst();
        }
    }

    @Nested
    class Apis {

        // getApis() is what GET /analytics/definition/apis returns, and a metric declaring an api kind
        // the list withholds leaves that kind's whole catalog unreachable.
        @Test
        void should_advertise_every_api_kind_a_metric_declares() {
            var service = new AnalyticsDefinitionYAMLQueryService();
            var advertised = service.getApis().stream().map(ApiSpec::name).toList();

            var declaredButUnadvertised = Arrays.stream(ApiSpec.Name.values())
                .filter(name -> !service.getMetrics(name).isEmpty())
                .filter(name -> !advertised.contains(name))
                .toList();

            assertThat(declaredButUnadvertised).isEmpty();
        }
    }

    @Nested
    class MetricDimensionParity {

        /**
         * A metric lists only names the catalog declares: the loader refuses a file that does not
         * ({@code requireListedNamesDeclared}). The Edge model, tool and version and the Message connector id
         * were listed and never declared until OBS-193; every engine resolver maps them.
         */
        @Test
        void should_refuse_a_definition_whose_metric_lists_a_name_it_does_not_declare() {
            var metric = new MetricSpec(
                MetricSpec.Name.HTTP_REQUESTS,
                "HTTP Requests",
                List.of(ApiSpec.Name.HTTP_PROXY),
                null,
                List.of(),
                List.of(FilterSpec.Name.API, FilterSpec.Name.HTTP_METHOD),
                List.of(FacetSpec.Name.API, FacetSpec.Name.HOST)
            );
            var spec = new AnalyticsDefinitionSpec(
                List.of(),
                List.of(metric),
                List.of(filter(FilterSpec.Name.API)),
                List.of(new FacetSpec(FacetSpec.Name.API, "API", "KEYWORD", null, null))
            );

            assertThatThrownBy(() -> AnalyticsDefinitionYAMLQueryService.requireListedNamesDeclared(spec))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("HTTP_REQUESTS -> facet HOST")
                .hasMessageContaining("HTTP_REQUESTS -> filter HTTP_METHOD")
                .hasMessageNotContaining("-> facet API");
        }

        @Test
        void should_fail_to_load_a_definition_whose_metric_lists_a_name_it_does_not_declare() {
            assertThatThrownBy(() -> new AnalyticsDefinitionYAMLQueryService("analytics/definition/metric-lists-undeclared-names.yaml"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("HTTP_REQUESTS -> facet HOST");
        }

        private static FilterSpec filter(FilterSpec.Name name) {
            return new FilterSpec(name, name.name(), FilterType.KEYWORD, List.of(), null, List.of(FilterOperator.EQ), List.of(), Set.of());
        }

        /**
         * getFacets intersects the metric's own list with the top-level {@code facets:} catalog, so a name
         * listed on a metric but absent from the catalog is dropped there — the breakdown picker never offers
         * it, and nothing complains. Comparing the two through the public accessor measures that loss
         * directly rather than the state behind it.
         *
         * <p>The gap survives manual testing because it fails silently in both directions:
         * AnalyticsQueryValidator checks the metric's list rather than the catalog, so a hand-crafted request
         * still works while the UI never offers the dimension.
         */
        @Test
        void should_surface_every_facet_a_metric_lists() {
            assertThat(
                droppedDimensions(MetricSpec::facets, (service, name) -> service.getFacets(name).stream().map(FacetSpec::name).toList())
            )
                .as("facets listed on a metric but missing from the facets catalog are silently dropped by getFacets")
                .isEmpty();
        }

        /** Same contract on the filter side, which getFilters intersects the same way. */
        @Test
        void should_surface_every_filter_a_metric_lists() {
            assertThat(
                droppedDimensions(MetricSpec::filters, (service, name) -> service.getFilters(name).stream().map(FilterSpec::name).toList())
            ).isEmpty();
        }

        @ParameterizedTest
        @EnumSource(
            value = MetricSpec.Name.class,
            names = {
                "HTTP_REQUESTS",
                "HTTP_ERRORS",
                "HTTP_ERROR_RATE",
                "HTTP_REQUEST_CONTENT_LENGTH",
                "HTTP_RESPONSE_CONTENT_LENGTH",
                "HTTP_ENDPOINT_RESPONSE_TIME",
                "HTTP_GATEWAY_RESPONSE_TIME",
                "HTTP_GATEWAY_LATENCY",
                "LLM_PROMPT_TOKEN_SENT",
                "LLM_PROMPT_TOKEN_RECEIVED",
                "LLM_PROMPT_TOKEN_SENT_COST",
                "LLM_PROMPT_TOKEN_RECEIVED_COST",
                "LLM_PROMPT_TOTAL_TOKEN",
                "LLM_PROMPT_TOKEN_TOTAL_COST",
            }
        )
        void should_offer_endpoint_on_http_and_llm_metrics(MetricSpec.Name metric) {
            var filterNames = new AnalyticsDefinitionYAMLQueryService().getFilters(metric).stream().map(FilterSpec::name).toList();

            assertThat(filterNames).contains(FilterSpec.Name.ENDPOINT);
        }

        /**
         * The same loss one level up: a name the engines evaluate but the catalog does not describe is advertised
         * to no signal and cannot list values, which is how the observability Entrypoint picker broke while the
         * engine was filtering on it all along.
         */
        @Test
        void should_describe_every_engine_name() {
            var service = new AnalyticsDefinitionYAMLQueryService();

            var undescribed = Arrays.stream(FilterSpec.Name.values())
                .filter(name -> !name.isInternal())
                .filter(name -> service.findFilter(name).isEmpty())
                .map(FilterSpec.Name::name)
                .toList();

            assertThat(undescribed).isEmpty();
        }

        /** The back end builds the internal names itself: in the catalog, they would be offered to callers. */
        @Test
        void should_never_describe_an_internal_name() {
            var service = new AnalyticsDefinitionYAMLQueryService();

            assertThat(Arrays.stream(FilterSpec.Name.values()).filter(FilterSpec.Name::isInternal)).allSatisfy(name ->
                assertThat(service.findFilter(name)).isEmpty()
            );
        }

        private static <T> List<String> droppedDimensions(
            Function<MetricSpec, List<T>> declared,
            BiFunction<AnalyticsDefinitionYAMLQueryService, MetricSpec.Name, List<T>> surfaced
        ) {
            var service = new AnalyticsDefinitionYAMLQueryService();
            return Arrays.stream(ApiSpec.Name.values())
                .flatMap(api -> service.getMetrics(api).stream())
                .distinct()
                .flatMap(metric -> {
                    var visible = surfaced.apply(service, metric.name());
                    return declared
                        .apply(metric)
                        .stream()
                        .filter(dimension -> !visible.contains(dimension))
                        .map(dimension -> metric.name() + " -> " + dimension);
                })
                .distinct()
                .sorted()
                .toList();
        }
    }

    @Nested
    class AuthzFilters {

        /**
         * KEYWORD promises a value picker served from Elasticsearch, and no authz field has a mapping in
         * FilterValuesQueryServiceImpl, so a KEYWORD authz filter is a 500 the moment someone opens it.
         * Closed sets belong in ENUM, open ones in STRING.
         */
        @Test
        void should_not_type_any_authz_filter_as_keyword() {
            var service = new AnalyticsDefinitionYAMLQueryService();

            var keywordAuthzFilters = service
                .getAllFilters()
                .stream()
                .filter(spec -> spec.name().name().startsWith("AUTHZ_"))
                .filter(spec -> spec.type() == FilterType.KEYWORD)
                .map(FilterSpec::name)
                .toList();

            assertThat(keywordAuthzFilters).isEmpty();
        }
    }

    @Nested
    class AuthzFacets {

        // A search document carries no decision, so faceting searches on it yields one empty bucket.
        @Test
        void should_not_offer_decision_as_a_facet_of_searches() {
            var service = new AnalyticsDefinitionYAMLQueryService();

            var facetNames = service.getFacets(MetricSpec.Name.AUTHZ_SEARCHES).stream().map(FacetSpec::name).toList();

            assertThat(facetNames).doesNotContain(FacetSpec.Name.AUTHZ_DECISION);
        }

        // Same absent field: offered as a filter it would silently match nothing.
        @Test
        void should_not_offer_decision_as_a_filter_of_searches() {
            var service = new AnalyticsDefinitionYAMLQueryService();

            var filterNames = service.getFilters(MetricSpec.Name.AUTHZ_SEARCHES).stream().map(FilterSpec::name).toList();

            assertThat(filterNames).doesNotContain(FilterSpec.Name.AUTHZ_DECISION);
        }

        @Test
        void should_not_offer_decision_as_a_facet_of_failures() {
            var service = new AnalyticsDefinitionYAMLQueryService();

            var facetNames = service.getFacets(MetricSpec.Name.AUTHZ_FAILURES).stream().map(FacetSpec::name).toList();

            assertThat(facetNames).doesNotContain(FacetSpec.Name.AUTHZ_DECISION);
        }

        @Test
        void should_not_offer_decision_as_a_filter_of_failures() {
            var service = new AnalyticsDefinitionYAMLQueryService();

            var filterNames = service.getFilters(MetricSpec.Name.AUTHZ_FAILURES).stream().map(FilterSpec::name).toList();

            assertThat(filterNames).doesNotContain(FilterSpec.Name.AUTHZ_DECISION);
        }

        @Test
        void should_not_offer_operation_as_a_facet_of_failures() {
            var service = new AnalyticsDefinitionYAMLQueryService();

            var facetNames = service.getFacets(MetricSpec.Name.AUTHZ_FAILURES).stream().map(FacetSpec::name).toList();

            assertThat(facetNames).doesNotContain(FacetSpec.Name.AUTHZ_OPERATION);
        }

        @Test
        void should_not_offer_operation_as_a_filter_of_failures() {
            var service = new AnalyticsDefinitionYAMLQueryService();

            var filterNames = service.getFilters(MetricSpec.Name.AUTHZ_FAILURES).stream().map(FilterSpec::name).toList();

            assertThat(filterNames).doesNotContain(FilterSpec.Name.AUTHZ_OPERATION);
        }

        @Test
        void should_not_offer_reason_as_a_facet_of_failures() {
            var service = new AnalyticsDefinitionYAMLQueryService();

            var facetNames = service.getFacets(MetricSpec.Name.AUTHZ_FAILURES).stream().map(FacetSpec::name).toList();

            assertThat(facetNames).doesNotContain(FacetSpec.Name.AUTHZ_REASON);
        }

        @Test
        void should_not_offer_reason_as_a_filter_of_failures() {
            var service = new AnalyticsDefinitionYAMLQueryService();

            var filterNames = service.getFilters(MetricSpec.Name.AUTHZ_FAILURES).stream().map(FilterSpec::name).toList();

            assertThat(filterNames).doesNotContain(FilterSpec.Name.AUTHZ_REASON);
        }

        @Test
        void should_facet_operations_by_the_dimensions_every_request_or_search_carries() {
            var service = new AnalyticsDefinitionYAMLQueryService();

            var facetNames = service.getFacets(MetricSpec.Name.AUTHZ_OPERATIONS).stream().map(FacetSpec::name).toList();

            assertThat(facetNames).containsExactlyInAnyOrder(
                FacetSpec.Name.API,
                FacetSpec.Name.GATEWAY,
                FacetSpec.Name.AUTHZ_OPERATION,
                FacetSpec.Name.AUTHZ_SEARCH_TYPE
            );
        }

        @Test
        void should_facet_searches_by_the_search_type_and_traffic_dimensions() {
            var service = new AnalyticsDefinitionYAMLQueryService();

            var facetNames = service.getFacets(MetricSpec.Name.AUTHZ_SEARCHES).stream().map(FacetSpec::name).toList();

            assertThat(facetNames).containsExactlyInAnyOrder(
                FacetSpec.Name.API,
                FacetSpec.Name.GATEWAY,
                FacetSpec.Name.AUTHZ_SEARCH_TYPE,
                FacetSpec.Name.AUTHZ_ACTION,
                FacetSpec.Name.AUTHZ_SUBJECT_ID,
                FacetSpec.Name.AUTHZ_RESOURCE_ID
            );
        }
    }

    @Nested
    class AuthzFailures {

        @Test
        void should_label_failures_as_failed_decisions() {
            var service = new AnalyticsDefinitionYAMLQueryService();

            assertThat(service.getMetrics(ApiSpec.Name.AUTHZ))
                .filteredOn(metric -> metric.name() == MetricSpec.Name.AUTHZ_FAILURES)
                .singleElement()
                .extracting(MetricSpec::label)
                .isEqualTo("Failed Decisions");
        }

        @Test
        void should_not_offer_facets_a_failed_decision_never_carries() {
            var service = new AnalyticsDefinitionYAMLQueryService();

            var facetNames = service.getFacets(MetricSpec.Name.AUTHZ_FAILURES).stream().map(FacetSpec::name).toList();
            var filterNames = service.getFilters(MetricSpec.Name.AUTHZ_FAILURES).stream().map(FilterSpec::name).toList();

            assertThat(facetNames).doesNotContain(
                FacetSpec.Name.AUTHZ_DECISION,
                FacetSpec.Name.AUTHZ_REASON,
                FacetSpec.Name.AUTHZ_OPERATION
            );
            assertThat(filterNames).doesNotContain(
                FilterSpec.Name.AUTHZ_DECISION,
                FilterSpec.Name.AUTHZ_REASON,
                FilterSpec.Name.AUTHZ_OPERATION
            );
        }

        @Test
        void should_offer_the_operations_the_gamma_filter_offers() {
            var service = new AnalyticsDefinitionYAMLQueryService();

            assertThat(service.findFilter(FilterSpec.Name.AUTHZ_OPERATION)).hasValueSatisfying(spec ->
                assertThat(spec.enumValues()).containsExactly("evaluation", "evaluations", "search")
            );
        }

        @Test
        void should_offer_only_the_statuses_a_decision_report_writes() {
            var service = new AnalyticsDefinitionYAMLQueryService();

            assertThat(service.findFilter(FilterSpec.Name.AUTHZ_STATUS)).hasValueSatisfying(spec ->
                assertThat(spec.enumValues()).containsExactly("success", "error")
            );
        }
    }
}
