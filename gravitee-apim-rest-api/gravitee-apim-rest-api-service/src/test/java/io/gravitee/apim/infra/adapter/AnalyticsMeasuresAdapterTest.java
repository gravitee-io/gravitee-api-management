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

import static io.gravitee.repository.analytics.engine.api.query.Filter.Name.ENTRYPOINT;
import static io.gravitee.repository.analytics.engine.api.query.Filter.Operator.EQ;
import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.apim.core.analytics_engine.model.AdditionalMetricName;
import io.gravitee.apim.core.analytics_engine.model.FacetMetricMeasuresRequest;
import io.gravitee.apim.core.analytics_engine.model.FacetSpec;
import io.gravitee.apim.core.analytics_engine.model.FacetsRequest;
import io.gravitee.apim.core.analytics_engine.model.Filter;
import io.gravitee.apim.core.analytics_engine.model.FilterSpec;
import io.gravitee.apim.core.analytics_engine.model.MeasuresRequest;
import io.gravitee.apim.core.analytics_engine.model.MetricMeasuresRequest;
import io.gravitee.apim.core.analytics_engine.model.MetricSpec;
import io.gravitee.apim.core.analytics_engine.model.TimeRange;
import io.gravitee.apim.core.analytics_engine.model.TrafficScope;
import io.gravitee.apim.core.observability.model.AdditionalMetricField;
import io.gravitee.apim.core.observability.model.FilterOperator;
import io.gravitee.repository.analytics.engine.api.query.FilterName;
import io.gravitee.repository.analytics.engine.api.query.ObservabilityEntrypoints;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class AnalyticsMeasuresAdapterTest {

    @Test
    void should_hand_the_engine_the_traffic_scope_in_its_own_model() {
        var request = new MeasuresRequest(
            new TimeRange(Instant.EPOCH, Instant.EPOCH.plusSeconds(60)),
            List.of(new Filter(FilterSpec.Name.TRAFFIC_SCOPE, FilterOperator.IN, new TrafficScope(Set.of("studio"), Set.of("mcp")))),
            List.of()
        );

        var query = AnalyticsMeasuresAdapter.INSTANCE.fromRequest(request);

        assertThat(query.filters()).containsExactly(
            new io.gravitee.repository.analytics.engine.api.query.Filter(
                io.gravitee.repository.analytics.engine.api.query.Filter.Name.TRAFFIC_SCOPE,
                io.gravitee.repository.analytics.engine.api.query.Filter.Operator.IN,
                new io.gravitee.repository.analytics.engine.api.query.TrafficScope(Set.of("studio"), Set.of("mcp"))
            )
        );
    }

    @Test
    void should_pass_any_other_filter_value_through() {
        var request = new MeasuresRequest(
            new TimeRange(Instant.EPOCH, Instant.EPOCH.plusSeconds(60)),
            List.of(new Filter(FilterSpec.Name.API, FilterOperator.IN, List.of("api-1"))),
            List.of()
        );

        var query = AnalyticsMeasuresAdapter.INSTANCE.fromRequest(request);

        assertThat(query.filters().getFirst().value()).isEqualTo(List.of("api-1"));
    }

    @Test
    void should_pass_all_gateway_entrypoints_filter_sentinel_through() {
        var request = new FacetsRequest(
            new TimeRange(Instant.EPOCH, Instant.EPOCH.plusSeconds(60)),
            List.of(new Filter(FilterSpec.Name.ENTRYPOINT, FilterOperator.EQ, ObservabilityEntrypoints.ALL_GATEWAY_ENTRYPOINTS_VALUE)),
            List.of(new FacetMetricMeasuresRequest(MetricSpec.Name.HTTP_REQUESTS, List.of(MetricSpec.Measure.COUNT), List.of())),
            List.of(FacetSpec.Name.APPLICATION, FacetSpec.Name.HOST),
            10_000,
            List.of()
        );

        var query = AnalyticsMeasuresAdapter.INSTANCE.fromRequest(request);

        assertThat(query.filters())
            .singleElement()
            .satisfies(filter -> {
                assertThat(filter.name()).isEqualTo(ENTRYPOINT);
                assertThat(filter.operator()).isEqualTo(EQ);
                assertThat(filter.value()).isEqualTo(ObservabilityEntrypoints.ALL_GATEWAY_ENTRYPOINTS_VALUE);
            });
    }

    private static final AdditionalMetricName TIER = new AdditionalMetricName(
        new AdditionalMetricField(AdditionalMetricField.ValueType.KEYWORD, "keyword_fraud-check_tier")
    );
    private static final io.gravitee.repository.analytics.engine.api.query.AdditionalMetricField ENGINE_TIER =
        new io.gravitee.repository.analytics.engine.api.query.AdditionalMetricField(
            io.gravitee.repository.analytics.engine.api.query.AdditionalMetricField.ValueType.KEYWORD,
            "keyword_fraud-check_tier"
        );

    @Test
    void should_hand_the_engine_an_additional_metric_condition_as_its_field() {
        var request = new MeasuresRequest(
            new TimeRange(Instant.EPOCH, Instant.EPOCH.plusSeconds(60)),
            List.of(new Filter(TIER, FilterOperator.EQ, "high")),
            List.of()
        );

        var query = AnalyticsMeasuresAdapter.INSTANCE.fromRequest(request);

        assertThat(query.filters()).containsExactly(
            new io.gravitee.repository.analytics.engine.api.query.Filter(
                ENGINE_TIER,
                io.gravitee.repository.analytics.engine.api.query.Filter.Operator.EQ,
                "high"
            )
        );
    }

    @Test
    void should_hand_the_engine_additional_metric_facets_beside_built_in_ones() {
        var request = new FacetsRequest(
            new TimeRange(Instant.EPOCH, Instant.EPOCH.plusSeconds(60)),
            List.of(),
            List.of(new FacetMetricMeasuresRequest(MetricSpec.Name.HTTP_REQUESTS, List.of(MetricSpec.Measure.COUNT), List.of())),
            List.of(FacetSpec.Name.API, TIER),
            null,
            List.of()
        );

        var query = AnalyticsMeasuresAdapter.INSTANCE.fromRequest(request);

        assertThat(query.facets()).containsExactly(io.gravitee.repository.analytics.engine.api.query.Facet.API, ENGINE_TIER);
    }

    @Test
    void should_read_a_built_in_outcome_back_under_its_catalog_name() {
        FilterName name = io.gravitee.repository.analytics.engine.api.query.Filter.Name.API;

        assertThat(AnalyticsMeasuresAdapter.INSTANCE.fromFilterName(name)).isEqualTo(FilterSpec.Name.API);
    }

    @Test
    void should_read_an_ignored_additional_metric_back_under_its_wire_name() {
        assertThat(AnalyticsMeasuresAdapter.INSTANCE.fromFilterName(ENGINE_TIER)).isEqualTo(TIER);
    }

    @ParameterizedTest
    @EnumSource(AdditionalMetricField.ValueType.class)
    void should_carry_every_value_type_to_the_engine_and_back(AdditionalMetricField.ValueType valueType) {
        var engine = AnalyticsMeasuresAdapter.INSTANCE.toValueType(valueType);

        assertThat(engine.name()).isEqualTo(valueType.name());
        assertThat(AnalyticsMeasuresAdapter.INSTANCE.fromValueType(engine)).isEqualTo(valueType);
    }

    @Test
    void should_hand_the_engine_a_measured_additional_metric_and_read_it_back_under_its_wire_name() {
        var failovers = new AdditionalMetricName(new AdditionalMetricField(AdditionalMetricField.ValueType.LONG, "long_failover_count"));
        var engineFailovers = new io.gravitee.repository.analytics.engine.api.metric.AdditionalMetric(
            new io.gravitee.repository.analytics.engine.api.query.AdditionalMetricField(
                io.gravitee.repository.analytics.engine.api.query.AdditionalMetricField.ValueType.LONG,
                "long_failover_count"
            )
        );
        var request = new MeasuresRequest(
            new TimeRange(Instant.EPOCH, Instant.EPOCH.plusSeconds(60)),
            List.of(),
            List.of(new MetricMeasuresRequest(failovers, List.of(MetricSpec.Measure.AVG)))
        );

        var query = AnalyticsMeasuresAdapter.INSTANCE.fromRequest(request);

        assertThat(query.metrics().getFirst().metric()).isEqualTo(engineFailovers);
        assertThat(AnalyticsMeasuresAdapter.INSTANCE.fromResult(engineFailovers)).isEqualTo(failovers);
    }

    @ParameterizedTest
    @EnumSource(value = MetricSpec.Name.class)
    void should_carry_every_built_in_metric_to_the_engine_and_back(MetricSpec.Name metric) {
        var engine = AnalyticsMeasuresAdapter.INSTANCE.toMetricName(metric);

        assertThat(engine.name()).isEqualTo(metric.name());
        assertThat(AnalyticsMeasuresAdapter.INSTANCE.fromResult(engine)).isEqualTo(metric);
    }
}
