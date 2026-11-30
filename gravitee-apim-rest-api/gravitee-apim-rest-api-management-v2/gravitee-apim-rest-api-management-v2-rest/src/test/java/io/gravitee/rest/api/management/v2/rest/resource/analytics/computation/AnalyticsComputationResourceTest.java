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
package io.gravitee.rest.api.management.v2.rest.resource.analytics.computation;

import static assertions.MAPIAssertions.assertThat;
import static fixtures.AnalyticsEngineFixtures.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.apim.core.analytics_engine.domain_service.AnalyticsQueryContextLoaderResolver;
import io.gravitee.apim.core.analytics_engine.domain_service.BucketNamesPostProcessor;
import io.gravitee.apim.core.analytics_engine.domain_service.QueryFilterTransformer;
import io.gravitee.apim.core.analytics_engine.model.AnalyticsQueryContext;
import io.gravitee.apim.core.analytics_engine.model.FilterSpec;
import io.gravitee.apim.core.observability.model.FilterOperator;
import io.gravitee.repository.analytics.engine.api.metric.Metric;
import io.gravitee.repository.analytics.engine.api.query.Facet;
import io.gravitee.repository.analytics.engine.api.query.Filter;
import io.gravitee.repository.analytics.engine.api.query.MeasuresQuery;
import io.gravitee.repository.analytics.engine.api.result.FacetBucketResult;
import io.gravitee.repository.analytics.engine.api.result.FacetsResult;
import io.gravitee.repository.analytics.engine.api.result.MeasuresResult;
import io.gravitee.repository.analytics.engine.api.result.MetricFacetsResult;
import io.gravitee.repository.analytics.engine.api.result.MetricMeasuresResult;
import io.gravitee.repository.analytics.engine.api.result.MetricTimeSeriesResult;
import io.gravitee.repository.analytics.engine.api.result.TimeSeriesBucketResult;
import io.gravitee.repository.analytics.engine.api.result.TimeSeriesResult;
import io.gravitee.repository.common.query.QueryContext;
import io.gravitee.repository.log.v4.api.AnalyticsRepository;
import io.gravitee.repository.management.model.Parameter;
import io.gravitee.repository.management.model.ParameterReferenceType;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.Bucket;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.BucketLeaf;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.CustomInterval;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.FacetName;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.FacetsResponse;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.FacetsResponseMetricsInner;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.Measure;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.MeasureName;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.MeasuresResponse;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.MeasuresResponseMetricsInner;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.MetricName;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.TimeSeriesBucket;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.TimeSeriesBucketLeaf;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.TimeSeriesResponse;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.TimeSeriesResponseMetricsInner;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.UnitName;
import io.gravitee.rest.api.management.v2.rest.resource.api.ApiResourceTest;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.service.common.ExecutionContext;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.Response;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * @author Antoine CORDIER (antoine.cordier at graviteesource.com)
 * @author GraviteeSource Team
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class AnalyticsComputationResourceTest extends ApiResourceTest {

    @Autowired
    AnalyticsRepository analyticsRepository;

    @Autowired
    QueryFilterTransformer queryFilterTransformer;

    @Autowired
    BucketNamesPostProcessor bucketNamesPostprocessor;

    @Autowired
    AnalyticsQueryContextLoaderResolver analyticsQueryContextLoader;

    @Override
    protected String contextPath() {
        return "/environments/" + ENVIRONMENT + "/analytics";
    }

    @Nested
    class Measures {

        @BeforeEach
        void setUp() {
            var queryContext = new QueryContext(ORGANIZATION, ENVIRONMENT);
            when(
                analyticsRepository.searchHTTPMeasures(
                    eq(queryContext),
                    argThat(query -> query.metrics().getFirst().metric() == Metric.HTTP_REQUESTS)
                )
            ).thenReturn(
                new MeasuresResult(
                    List.of(
                        new MetricMeasuresResult(
                            Metric.HTTP_REQUESTS,
                            Map.of(io.gravitee.repository.analytics.engine.api.metric.Measure.COUNT, 42)
                        )
                    )
                )
            );

            when(
                analyticsRepository.searchMessageMeasures(
                    eq(queryContext),
                    argThat(query -> query.metrics().getFirst().metric() == Metric.MESSAGES)
                )
            ).thenReturn(
                new MeasuresResult(
                    List.of(
                        new MetricMeasuresResult(
                            Metric.MESSAGES,
                            Map.of(io.gravitee.repository.analytics.engine.api.metric.Measure.COUNT, 42)
                        )
                    )
                )
            );

            when(analyticsQueryContextLoader.load(any(), any(), any())).thenReturn(
                new AnalyticsQueryContext(
                    null,
                    new ExecutionContext(ORGANIZATION, ENVIRONMENT),
                    Set.of(),
                    Map.of(),
                    Map.of(),
                    Map.of(),
                    Optional.empty()
                )
            );
            when(queryFilterTransformer.transform(any(AnalyticsQueryContext.class), any())).thenAnswer(inv -> inv.getArgument(1));
        }

        @Test
        void should_fail_with_invalid_time_range() {
            var invalidRequest = aCountMeasureRequest();
            var from = invalidRequest.getTimeRange().getFrom();
            var to = invalidRequest.getTimeRange().getTo();
            invalidRequest.getTimeRange().from(to).to(from);
            var response = rootTarget().path("measures").request().post(Entity.json(invalidRequest));

            assertThat(response).hasStatus(400);
        }

        @Test
        void should_fail_with_invalid_measure_for_metric() {
            var invalidRequest = aCountMeasureRequest();
            var metric = invalidRequest.getMetrics().getFirst();
            metric.setMeasures(List.of(MeasureName.AVG));
            var response = rootTarget().path("measures").request().post(Entity.json(invalidRequest));

            assertThat(response).hasStatus(400);
        }

        @Test
        void should_return_counts() {
            var response = rootTarget().path("measures").request().post(Entity.json(aCountMeasureRequest()));

            assertThat(response)
                .hasStatus(200)
                .asEntity(MeasuresResponse.class)
                .satisfies(measuresResponse -> {
                    assertThat(measuresResponse.getMetrics()).containsExactlyInAnyOrder(
                        new MeasuresResponseMetricsInner()
                            .name(MetricName.HTTP_REQUESTS)
                            .unit(UnitName.NUMBER)
                            .measures(List.of(new Measure().name(MeasureName.COUNT).value(42))),
                        new MeasuresResponseMetricsInner()
                            .name(MetricName.MESSAGES)
                            .unit(UnitName.NUMBER)
                            .measures(List.of(new Measure().name(MeasureName.COUNT).value(42)))
                    );
                });
        }

        @Test
        void should_fail_with_null_filter_value() {
            var json = """
                {
                    "timeRange": {
                        "from": "2025-01-01T00:00:00Z",
                        "to": "2025-01-02T00:00:00Z"
                    },
                    "filters": [
                        {
                            "name": "API_TYPE",
                            "operator": "EQ",
                            "value": null
                        }
                    ],
                    "metrics": [
                        {
                            "name": "HTTP_REQUESTS",
                            "measures": ["COUNT"]
                        }
                    ]
                }
                """;
            var response = rootTarget().path("measures").request().post(Entity.json(json));

            assertThat(response).hasStatus(400);
        }

        @Test
        void should_return_response_time_with_milliseconds_unit() {
            var queryContext = new QueryContext(ORGANIZATION, ENVIRONMENT);
            when(
                analyticsRepository.searchHTTPMeasures(
                    eq(queryContext),
                    argThat(query -> query.metrics().getFirst().metric() == Metric.HTTP_GATEWAY_RESPONSE_TIME)
                )
            ).thenReturn(
                new MeasuresResult(
                    List.of(
                        new MetricMeasuresResult(
                            Metric.HTTP_GATEWAY_RESPONSE_TIME,
                            Map.of(io.gravitee.repository.analytics.engine.api.metric.Measure.AVG, 150)
                        )
                    )
                )
            );

            var response = rootTarget().path("measures").request().post(Entity.json(aResponseTimeMeasureRequest()));

            assertThat(response)
                .hasStatus(200)
                .asEntity(MeasuresResponse.class)
                .satisfies(measuresResponse -> {
                    assertThat(measuresResponse.getMetrics()).containsExactly(
                        new MeasuresResponseMetricsInner()
                            .name(MetricName.HTTP_GATEWAY_RESPONSE_TIME)
                            .unit(UnitName.MILLISECONDS)
                            .measures(List.of(new Measure().name(MeasureName.AVG).value(150)))
                    );
                });
        }
    }

    @Nested
    class Facets {

        @BeforeEach
        void setUp() {
            var queryContext = new QueryContext(ORGANIZATION, ENVIRONMENT);

            when(
                analyticsRepository.searchHTTPFacets(eq(queryContext), argThat(query -> query.facets().getFirst() == Facet.HTTP_STATUS))
            ).thenReturn(
                new FacetsResult(
                    List.of(
                        new MetricFacetsResult(
                            Metric.HTTP_REQUESTS,
                            List.of(
                                FacetBucketResult.ofMeasures(
                                    "100-199",
                                    Map.of(io.gravitee.repository.analytics.engine.api.metric.Measure.COUNT, 100)
                                ),
                                FacetBucketResult.ofMeasures(
                                    "200-299",
                                    Map.of(io.gravitee.repository.analytics.engine.api.metric.Measure.COUNT, 200)
                                )
                            )
                        )
                    )
                )
            );

            when(
                bucketNamesPostprocessor.mapBucketNames(
                    any(),
                    any(),
                    any(io.gravitee.apim.core.analytics_engine.model.FacetsResponse.class)
                )
            ).thenAnswer(invocation -> invocation.getArgument(2));

            when(analyticsQueryContextLoader.load(any(), any(), any())).thenReturn(
                new AnalyticsQueryContext(
                    null,
                    new ExecutionContext(ORGANIZATION, ENVIRONMENT),
                    Set.of(),
                    Map.of(),
                    Map.of(),
                    Map.of(),
                    Optional.empty()
                )
            );
            when(queryFilterTransformer.transform(any(AnalyticsQueryContext.class), any())).thenAnswer(inv -> inv.getArgument(1));
        }

        @Test
        void should_fail_with_invalid_time_range() {
            var invalidRequest = aRequestCountFacetRequest();
            var from = invalidRequest.getTimeRange().getFrom();
            var to = invalidRequest.getTimeRange().getTo();
            invalidRequest.getTimeRange().from(to).to(from);
            var response = rootTarget().path("facets").request().post(Entity.json(invalidRequest));

            assertThat(response).hasStatus(400);
        }

        @Test
        void should_fail_with_invalid_measure_for_metric() {
            var invalidRequest = aRequestCountFacetRequest();
            var metric = invalidRequest.getMetrics().getFirst();
            metric.setMeasures(List.of(MeasureName.AVG));
            var response = rootTarget().path("facets").request().post(Entity.json(invalidRequest));

            assertThat(response).hasStatus(400);
        }

        @Test
        void should_fail_with_no_facet() {
            var invalidRequest = aRequestCountFacetRequest();
            invalidRequest.setBy(List.of());
            var response = rootTarget().path("facets").request().post(Entity.json(invalidRequest));

            assertThat(response).hasStatus(400);
        }

        @Test
        void should_fail_with_too_much_facets() {
            var invalidRequest = aRequestCountFacetRequest();
            invalidRequest.setBy(List.of(FacetName.API, FacetName.APPLICATION, FacetName.PLAN, FacetName.HTTP_STATUS));
            var response = rootTarget().path("facets").request().post(Entity.json(invalidRequest));

            assertThat(response).hasStatus(400);
        }

        @Test
        void should_fail_with_incompatible_facet() {
            var invalidRequest = aRequestCountFacetRequest();
            invalidRequest.setBy(List.of(FacetName.MESSAGE_CONNECTOR_TYPE));
            var response = rootTarget().path("facets").request().post(Entity.json(invalidRequest));

            assertThat(response).hasStatus(400);
        }

        @Test
        void should_return_request_counts() {
            var response = rootTarget().path("facets").request().post(Entity.json(aRequestCountFacetRequest()));

            assertThat(response)
                .hasStatus(200)
                .asEntity(FacetsResponse.class)
                .isEqualTo(
                    new FacetsResponse().metrics(
                        List.of(
                            new FacetsResponseMetricsInner()
                                .name(MetricName.HTTP_REQUESTS)
                                .unit(UnitName.NUMBER)
                                .buckets(List.of(expectLeafBucket("100-199", 100), expectLeafBucket("200-299", 200)))
                        )
                    )
                );
        }

        private static Bucket expectLeafBucket(String key, Number count) {
            var bucket = new Bucket();
            var leaf = new BucketLeaf().type(BucketLeaf.TypeEnum.LEAF);
            leaf.setKey(key);
            leaf.setName(key);
            leaf.setMeasures(List.of(new Measure().name(MeasureName.COUNT).value(count)));
            bucket.setActualInstance(leaf);
            return bucket;
        }
    }

    @Nested
    class TimeSeries {

        @BeforeEach
        void setUp() {
            var queryContext = new QueryContext(ORGANIZATION, ENVIRONMENT);
            var interval = Duration.ofHours(1).toMillis();

            when(analyticsRepository.searchHTTPTimeSeries(eq(queryContext), argThat(query -> query.interval() == interval))).thenReturn(
                new TimeSeriesResult(
                    List.of(
                        new MetricTimeSeriesResult(
                            Metric.HTTP_REQUESTS,
                            List.of(
                                TimeSeriesBucketResult.ofMeasures(
                                    "2025-11-07T00:00:00Z",
                                    1762473600000L,
                                    Map.of(io.gravitee.repository.analytics.engine.api.metric.Measure.COUNT, 100)
                                ),
                                TimeSeriesBucketResult.ofMeasures(
                                    "2025-11-08T00:00:00Z",
                                    1762560000000L,
                                    Map.of(io.gravitee.repository.analytics.engine.api.metric.Measure.COUNT, 200)
                                )
                            )
                        )
                    )
                )
            );

            when(
                bucketNamesPostprocessor.mapBucketNames(
                    any(),
                    any(),
                    any(io.gravitee.apim.core.analytics_engine.model.TimeSeriesResponse.class)
                )
            ).thenAnswer(invocation -> invocation.getArgument(2));

            when(analyticsQueryContextLoader.load(any(), any(), any())).thenReturn(
                new AnalyticsQueryContext(
                    null,
                    new ExecutionContext(ORGANIZATION, ENVIRONMENT),
                    Set.of(),
                    Map.of(),
                    Map.of(),
                    Map.of(),
                    Optional.empty()
                )
            );
            when(queryFilterTransformer.transform(any(AnalyticsQueryContext.class), any())).thenAnswer(inv -> inv.getArgument(1));
        }

        @Test
        void should_fail_with_invalid_time_range() {
            var invalidRequest = aRequestCountTimeSeries();
            var from = invalidRequest.getTimeRange().getFrom();
            var to = invalidRequest.getTimeRange().getTo();
            invalidRequest.getTimeRange().from(to).to(from);
            var response = rootTarget().path("time-series").request().post(Entity.json(invalidRequest));

            assertThat(response).hasStatus(400);
        }

        @Test
        void should_fail_with_invalid_measure_for_metric() {
            var invalidRequest = aRequestCountTimeSeries();
            var metric = invalidRequest.getMetrics().getFirst();
            metric.setMeasures(List.of(MeasureName.AVG));
            var response = rootTarget().path("time-series").request().post(Entity.json(invalidRequest));

            assertThat(response).hasStatus(400);
        }

        @Test
        void should_fail_with_too_much_facets() {
            var invalidRequest = aRequestCountTimeSeries().by(List.of(FacetName.API, FacetName.APPLICATION, FacetName.PLAN));
            var response = rootTarget().path("time-series").request().post(Entity.json(invalidRequest));

            assertThat(response).hasStatus(400);
        }

        @Test
        void should_fail_with_incompatible_facet() {
            var invalidRequest = aRequestCountTimeSeries().by(List.of(FacetName.MESSAGE_CONNECTOR_TYPE));
            var response = rootTarget().path("time-series").request().post(Entity.json(invalidRequest));

            assertThat(response).hasStatus(400);
        }

        @Test
        void should_fail_with_negative_interval() {
            var invalidRequest = aRequestCountTimeSeries().interval(new CustomInterval(-60000L));
            var response = rootTarget().path("time-series").request().post(Entity.json(invalidRequest));

            assertThat(response).hasStatus(400);
        }

        @Test
        void should_return_request_counts() {
            var response = rootTarget().path("time-series").request().post(Entity.json(aRequestCountTimeSeries()));

            assertThat(response)
                .hasStatus(200)
                .asEntity(TimeSeriesResponse.class)
                .isEqualTo(
                    new TimeSeriesResponse().metrics(
                        List.of(
                            new TimeSeriesResponseMetricsInner()
                                .name(MetricName.HTTP_REQUESTS)
                                .unit(UnitName.NUMBER)
                                .buckets(
                                    List.of(
                                        expectLeafBucket("2025-11-07T00:00:00Z", 1762473600000L, 100),
                                        expectLeafBucket("2025-11-08T00:00:00Z", 1762560000000L, 200)
                                    )
                                )
                        )
                    )
                );
        }

        private static TimeSeriesBucket expectLeafBucket(String key, Long timestamp, Number count) {
            var bucket = new TimeSeriesBucket();
            var leaf = new TimeSeriesBucketLeaf().type(TimeSeriesBucketLeaf.TypeEnum.LEAF);
            leaf.setKey(OffsetDateTime.parse(key));
            leaf.setTimestamp(timestamp);
            leaf.setMeasures(List.of(new Measure().name(MeasureName.COUNT).value(count)));
            bucket.setActualInstance(leaf);
            return bucket;
        }
    }

    @Nested
    class FilterTransformation {

        @BeforeEach
        void setUp() {
            Mockito.reset(analyticsRepository, queryFilterTransformer);
            when(analyticsQueryContextLoader.load(any(), any(), any())).thenReturn(
                new AnalyticsQueryContext(
                    null,
                    new ExecutionContext(ORGANIZATION, ENVIRONMENT),
                    Set.of("api-1", "api-2"),
                    Map.of(),
                    Map.of(),
                    Map.of(),
                    Optional.empty()
                )
            );
        }

        @Test
        void should_forward_transformer_api_filter_to_es_query() {
            var apiFilter = new io.gravitee.apim.core.analytics_engine.model.Filter(
                FilterSpec.Name.API,
                FilterOperator.IN,
                Set.of("api-1")
            );
            when(queryFilterTransformer.transform(any(AnalyticsQueryContext.class), any())).thenReturn(List.of(apiFilter));

            var queryContext = new QueryContext(ORGANIZATION, ENVIRONMENT);
            when(analyticsRepository.searchHTTPMeasures(eq(queryContext), any())).thenReturn(
                new MeasuresResult(
                    List.of(
                        new MetricMeasuresResult(
                            Metric.HTTP_REQUESTS,
                            Map.of(io.gravitee.repository.analytics.engine.api.metric.Measure.COUNT, 10)
                        )
                    )
                )
            );
            when(analyticsRepository.searchMessageMeasures(eq(queryContext), any())).thenReturn(
                new MeasuresResult(
                    List.of(
                        new MetricMeasuresResult(
                            Metric.MESSAGES,
                            Map.of(io.gravitee.repository.analytics.engine.api.metric.Measure.COUNT, 5)
                        )
                    )
                )
            );

            rootTarget().path("measures").request().post(Entity.json(aCountMeasureRequest()));

            var queryCaptor = ArgumentCaptor.forClass(MeasuresQuery.class);
            verify(analyticsRepository).searchHTTPMeasures(eq(queryContext), queryCaptor.capture());

            var esFilters = queryCaptor.getValue().filters();
            Assertions.assertThat(esFilters).anyMatch(f -> f.name() == Filter.Name.API);
            Assertions.assertThat(esFilters).noneMatch(f -> f.name().name().equals("API_TYPE"));
        }

        @SuppressWarnings("unchecked")
        @Test
        void should_scope_api_filter_to_authorized_ids() {
            var authorizedIds = Set.of("api-1", "api-2");
            var apiFilter = new io.gravitee.apim.core.analytics_engine.model.Filter(FilterSpec.Name.API, FilterOperator.IN, authorizedIds);
            when(queryFilterTransformer.transform(any(AnalyticsQueryContext.class), any())).thenReturn(List.of(apiFilter));

            var queryContext = new QueryContext(ORGANIZATION, ENVIRONMENT);
            when(analyticsRepository.searchHTTPMeasures(eq(queryContext), any())).thenReturn(
                new MeasuresResult(
                    List.of(
                        new MetricMeasuresResult(
                            Metric.HTTP_REQUESTS,
                            Map.of(io.gravitee.repository.analytics.engine.api.metric.Measure.COUNT, 10)
                        )
                    )
                )
            );
            when(analyticsRepository.searchMessageMeasures(eq(queryContext), any())).thenReturn(
                new MeasuresResult(
                    List.of(
                        new MetricMeasuresResult(
                            Metric.MESSAGES,
                            Map.of(io.gravitee.repository.analytics.engine.api.metric.Measure.COUNT, 5)
                        )
                    )
                )
            );

            rootTarget().path("measures").request().post(Entity.json(aCountMeasureRequest()));

            var queryCaptor = ArgumentCaptor.forClass(MeasuresQuery.class);
            verify(analyticsRepository).searchHTTPMeasures(eq(queryContext), queryCaptor.capture());

            var apiFilterInQuery = queryCaptor
                .getValue()
                .filters()
                .stream()
                .filter(f -> f.name() == Filter.Name.API)
                .findFirst()
                .orElseThrow();

            Assertions.assertThat((Collection<String>) apiFilterInQuery.value()).containsExactlyInAnyOrderElementsOf(authorizedIds);
        }
    }

    @Nested
    class EndUser {

        private static final String END_USER_NOT_DISPLAYED = "observability.filter.end_user_not_displayed";

        private static final String USER_CONDITION = """
            "filters": [{ "name": "USER", "operator": "EQ", "value": "alice" }],
            """;

        private static final String TIME_RANGE = """
            "timeRange": { "from": "2025-01-01T00:00:00Z", "to": "2025-01-02T00:00:00Z" },
            """;

        @BeforeEach
        void setUp() {
            when(analyticsQueryContextLoader.load(any(), any(), any())).thenReturn(
                new AnalyticsQueryContext(
                    null,
                    new ExecutionContext(ORGANIZATION, ENVIRONMENT),
                    Set.of(),
                    Map.of(),
                    Map.of(),
                    Map.of(),
                    Optional.empty()
                )
            );
            when(queryFilterTransformer.transform(any(AnalyticsQueryContext.class), any())).thenAnswer(inv -> inv.getArgument(1));
        }

        @Test
        void should_refuse_measures_with_a_user_condition_while_the_organization_does_not_display_the_end_user() {
            var json =
                "{" +
                TIME_RANGE +
                USER_CONDITION +
                """
                    "metrics": [{ "name": "HTTP_REQUESTS", "measures": ["COUNT"] }]
                    }
                    """;

            assertRefused(rootTarget().path("measures").request().post(Entity.json(json)));
        }

        @Test
        void should_refuse_measures_with_a_user_per_metric_condition_while_the_organization_does_not_display_the_end_user() {
            var json =
                "{" +
                TIME_RANGE +
                """
                    "metrics": [{
                        "name": "HTTP_REQUESTS",
                        "measures": ["COUNT"],
                        "filters": [{ "name": "USER", "operator": "EQ", "value": "alice" }]
                    }]
                    }
                    """;

            assertRefused(rootTarget().path("measures").request().post(Entity.json(json)));
        }

        @Test
        void should_refuse_facets_with_a_user_condition_while_the_organization_does_not_display_the_end_user() {
            var json =
                "{" +
                TIME_RANGE +
                USER_CONDITION +
                """
                    "by": ["API"],
                    "metrics": [{ "name": "HTTP_REQUESTS", "measures": ["COUNT"] }]
                    }
                    """;

            assertRefused(rootTarget().path("facets").request().post(Entity.json(json)));
        }

        @Test
        void should_refuse_facets_by_user_while_the_organization_does_not_display_the_end_user() {
            var json =
                "{" +
                TIME_RANGE +
                """
                    "by": ["USER"],
                    "metrics": [{ "name": "HTTP_REQUESTS", "measures": ["COUNT"] }]
                    }
                    """;

            assertRefused(rootTarget().path("facets").request().post(Entity.json(json)));
        }

        @Test
        void should_refuse_time_series_with_a_user_condition_while_the_organization_does_not_display_the_end_user() {
            var json =
                "{" +
                TIME_RANGE +
                USER_CONDITION +
                """
                    "interval": 3600000,
                    "metrics": [{ "name": "HTTP_REQUESTS", "measures": ["COUNT"] }]
                    }
                    """;

            assertRefused(rootTarget().path("time-series").request().post(Entity.json(json)));
        }

        @Test
        void should_refuse_time_series_by_user_while_the_organization_does_not_display_the_end_user() {
            var json =
                "{" +
                TIME_RANGE +
                """
                    "interval": 3600000,
                    "by": ["USER"],
                    "metrics": [{ "name": "HTTP_REQUESTS", "measures": ["COUNT"] }]
                    }
                    """;

            assertRefused(rootTarget().path("time-series").request().post(Entity.json(json)));
        }

        @Test
        void should_compute_measures_with_a_user_condition_while_the_organization_displays_the_end_user() {
            parametersQueryService.initWith(
                List.of(new Parameter(Key.LOGGING_USER_DISPLAYED.key(), ORGANIZATION, ParameterReferenceType.ORGANIZATION, "true"))
            );
            when(analyticsRepository.searchHTTPMeasures(any(), any())).thenReturn(
                new MeasuresResult(
                    List.of(
                        new MetricMeasuresResult(
                            Metric.HTTP_REQUESTS,
                            Map.of(io.gravitee.repository.analytics.engine.api.metric.Measure.COUNT, 42)
                        )
                    )
                )
            );
            var json =
                "{" +
                TIME_RANGE +
                USER_CONDITION +
                """
                    "metrics": [{ "name": "HTTP_REQUESTS", "measures": ["COUNT"] }]
                    }
                    """;

            var response = rootTarget().path("measures").request().post(Entity.json(json));

            assertThat(response).hasStatus(200);
        }

        private void assertRefused(Response response) {
            assertThat(response)
                .hasStatus(400)
                .asError()
                .hasMessage("Filter 'USER' needs the organization setting 'logging.user.displayed'")
                .extracting(error -> error.getTechnicalCode())
                .isEqualTo(END_USER_NOT_DISPLAYED);
        }
    }
}
