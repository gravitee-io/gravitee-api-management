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
package io.gravitee.repository.elasticsearch.v4.analytics;

import static io.gravitee.definition.model.DefinitionVersion.V2;
import static io.gravitee.definition.model.DefinitionVersion.V4;
import static io.gravitee.repository.elasticsearch.v4.analytics.adapter.SearchResponseStatusRangesAdapter.UNKNOWN_RANGE;
import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.atIndex;
import static org.assertj.core.api.Assertions.not;
import static org.assertj.core.api.Assertions.offset;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.Assertions.withPrecision;

import io.gravitee.common.http.HttpMethod;
import io.gravitee.repository.analytics.engine.api.metric.Measure;
import io.gravitee.repository.analytics.engine.api.metric.Metric;
import io.gravitee.repository.analytics.engine.api.query.Facet;
import io.gravitee.repository.analytics.engine.api.query.FacetName;
import io.gravitee.repository.analytics.engine.api.query.FacetsQuery;
import io.gravitee.repository.analytics.engine.api.query.Filter;
import io.gravitee.repository.analytics.engine.api.query.MeasuresQuery;
import io.gravitee.repository.analytics.engine.api.query.MetricMeasuresQuery;
import io.gravitee.repository.analytics.engine.api.query.MetricMeasuresQuery.Sort;
import io.gravitee.repository.analytics.engine.api.query.NumberRange;
import io.gravitee.repository.analytics.engine.api.query.TimeSeriesQuery;
import io.gravitee.repository.analytics.engine.api.query.TrafficScope;
import io.gravitee.repository.analytics.engine.api.result.FacetBucketResult;
import io.gravitee.repository.analytics.engine.api.result.MeasuresResult;
import io.gravitee.repository.common.query.QueryContext;
import io.gravitee.repository.elasticsearch.AbstractElasticsearchRepositoryTest;
import io.gravitee.repository.elasticsearch.TimeProvider;
import io.gravitee.repository.log.v4.model.analytics.Aggregation;
import io.gravitee.repository.log.v4.model.analytics.AggregationType;
import io.gravitee.repository.log.v4.model.analytics.ApiMetricsDetailQuery;
import io.gravitee.repository.log.v4.model.analytics.AverageAggregate;
import io.gravitee.repository.log.v4.model.analytics.AverageConnectionDurationQuery;
import io.gravitee.repository.log.v4.model.analytics.AverageMessagesPerRequestQuery;
import io.gravitee.repository.log.v4.model.analytics.GroupByQuery;
import io.gravitee.repository.log.v4.model.analytics.HistogramAggregate;
import io.gravitee.repository.log.v4.model.analytics.HistogramQuery;
import io.gravitee.repository.log.v4.model.analytics.RequestResponseTimeQueryCriteria;
import io.gravitee.repository.log.v4.model.analytics.RequestsCountByEventQuery;
import io.gravitee.repository.log.v4.model.analytics.RequestsCountQuery;
import io.gravitee.repository.log.v4.model.analytics.ResponseStatusOverTimeAggregate;
import io.gravitee.repository.log.v4.model.analytics.ResponseStatusOverTimeQuery;
import io.gravitee.repository.log.v4.model.analytics.ResponseStatusQueryCriteria;
import io.gravitee.repository.log.v4.model.analytics.ResponseStatusRangesAggregate;
import io.gravitee.repository.log.v4.model.analytics.ResponseTimeRangeQuery;
import io.gravitee.repository.log.v4.model.analytics.SearchTermId;
import io.gravitee.repository.log.v4.model.analytics.StatsAggregate;
import io.gravitee.repository.log.v4.model.analytics.StatsQuery;
import io.gravitee.repository.log.v4.model.analytics.Term;
import io.gravitee.repository.log.v4.model.analytics.TimeRange;
import io.gravitee.repository.log.v4.model.analytics.TopFailedAggregate;
import io.gravitee.repository.log.v4.model.analytics.TopFailedQueryCriteria;
import io.gravitee.repository.log.v4.model.analytics.TopHitsAggregate;
import io.gravitee.repository.log.v4.model.analytics.TopHitsQueryCriteria;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.DoublePredicate;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.assertj.core.api.Condition;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/**
 * @author Yann TAVERNIER (yann.tavernier at graviteesource.com)
 * @author GraviteeSource Team
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@TestPropertySource(properties = "reporters.elasticsearch.template_mapping.path=src/test/resources/freemarker-v4-analytics")
class AnalyticsElasticsearchRepositoryTest extends AbstractElasticsearchRepositoryTest {

    private static final String API_ID = "f1608475-dd77-4603-a084-75dd775603e9";
    private static final String APIV2_1 = "e2c0ecd5-893a-458d-80ec-d5893ab58d12";
    private static final String APIV2_2 = "4d8d6ca8-c2c7-4ab8-8d6c-a8c2c79ab8a1";
    private static final String API_ID_SSE = "43276d60-7058-4588-8023-52bf1154f903";
    private static final String API_ID_UNCOMMITTED_STATUS = "9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d";
    private static final String API_ID_NATIVE_KAFKA = "kafka-api-001";
    /** The native API of the event-metrics fixture. */
    private static final String NATIVE_API_ID = "273f4728-1e30-4c78-bf47-281e304c78a5";
    private static final String API_ID_AUTHZ = "authz-traffic-api-001";

    @Autowired
    private AnalyticsElasticsearchRepository cut;

    @Nested
    class RequestsCount {

        @Test
        void should_return_total_requests_count_including_requests_without_entrypoint() {
            var result = cut.searchRequestsCount(new QueryContext("org#1", "env#1"), new RequestsCountQuery(API_ID));

            assertThat(result).hasValueSatisfying(countAggregate -> {
                assertThat(countAggregate.getTotal())
                    .as("the 12 requests of the breakdown, plus one request indexed without an entrypoint id")
                    .isEqualTo(13);
                assertThat(countAggregate.getCountBy()).containsAllEntriesOf(
                    Map.of("http-post", 5L, "http-get", 1L, "websocket", 3L, "sse", 2L, "webhook", 1L)
                );
            });
        }

        @Test
        void should_count_requests_whose_response_status_was_never_committed() {
            var result = cut.searchRequestsCount(new QueryContext("org#1", "env#1"), new RequestsCountQuery(API_ID_UNCOMMITTED_STATUS));

            assertThat(result).hasValueSatisfying(countAggregate -> {
                assertThat(countAggregate.getTotal()).as("one request with a status, one indexed with status 0").isEqualTo(2L);
                assertThat(countAggregate.getCountBy()).containsExactlyInAnyOrderEntriesOf(Map.of("http-post", 2L));
            });
        }

        @Test
        void should_count_native_kafka_metrics_indexed_without_any_status() {
            var result = cut.searchRequestsCount(new QueryContext("org#1", "env#1"), new RequestsCountQuery(API_ID_NATIVE_KAFKA));

            // The 4 documents are connection lifecycle events, not 4 distinct connections. Whether
            // that is the right thing to surface as "Total Requests" is a separate product concern;
            // what matters here is that the total agrees with the entrypoint breakdown.
            assertThat(result).hasValueSatisfying(countAggregate -> {
                assertThat(countAggregate.getTotal()).as("native kafka metrics carry no status field at all").isEqualTo(4L);
                assertThat(countAggregate.getCountBy()).containsExactlyInAnyOrderEntriesOf(Map.of("native-kafka", 4L));
            });
        }

        @ParameterizedTest
        @ValueSource(strings = { API_ID, API_ID_UNCOMMITTED_STATUS, API_ID_NATIVE_KAFKA })
        void should_never_return_a_total_lower_than_a_single_entrypoint_count(String apiId) {
            var result = cut.searchRequestsCount(new QueryContext("org#1", "env#1"), new RequestsCountQuery(apiId));

            assertThat(result).hasValueSatisfying(countAggregate ->
                assertThat(countAggregate.getTotal()).isGreaterThanOrEqualTo(
                    countAggregate.getCountBy().values().stream().mapToLong(Long::longValue).max().orElse(0L)
                )
            );
        }

        @Test
        void should_return_requests_count_for_v2_api() {
            var result = cut.searchRequestsCount(new QueryContext("org#1", "env#1"), new RequestsCountQuery(APIV2_1));

            assertThat(result).hasValueSatisfying(countAggregate ->
                assertThat(countAggregate.getTotal()).as("APIV2_1 has 4 documents in the request index").isEqualTo(4L)
            );
        }
    }

    @Nested
    class AverageMessagesPerRequest {

        @Test
        void should_return_average_messages_per_request_by_entrypoint_for_a_given_api() {
            var result = cut.searchAverageMessagesPerRequest(
                new QueryContext("org#1", "env#1"),
                new AverageMessagesPerRequestQuery(API_ID)
            );

            assertThat(result).hasValueSatisfying(averageAggregate -> {
                assertThat(averageAggregate.getAverage()).isCloseTo(45.7, offset(0.1d));
                assertThat(averageAggregate.getAverageBy()).containsAllEntriesOf(Map.of("http-get", 9.8, "websocket", 27.5, "sse", 100.0));
            });
        }
    }

    @Nested
    class AverageConnectionDuration {

        @Test
        void should_return_average_connection_duration_by_entrypoint_for_a_given_api() {
            var result = cut.searchAverageConnectionDuration(
                new QueryContext("org#1", "env#1"),
                new AverageConnectionDurationQuery(API_ID)
            );

            assertThat(result).hasValueSatisfying(averageAggregate -> {
                assertThat(averageAggregate.getAverage()).isCloseTo(20280.25, offset(0.1d));
                assertThat(averageAggregate.getAverageBy()).containsAllEntriesOf(
                    Map.of("http-get", 30_000.0, "websocket", 50_000.0, "sse", 645.0, "http-post", 476.0)
                );
            });
        }

        @Test
        void should_return_average_connection_duration_by_entrypoint_for_a_time_period() {
            var now = TimeProvider.now();
            var from = now.truncatedTo(ChronoUnit.DAYS).minus(Duration.ofDays(1));
            var to = now.truncatedTo(ChronoUnit.DAYS);

            var result = cut.searchAverageConnectionDuration(
                new QueryContext("org#1", "env#1"),
                new AverageConnectionDurationQuery(Optional.of(API_ID), Optional.of(from), Optional.of(to))
            );

            assertThat(result).hasValueSatisfying(averageAggregate -> {
                assertThat(averageAggregate.getAverage()).isCloseTo(332.5, offset(0.1d));
                assertThat(averageAggregate.getAverageBy()).containsAllEntriesOf(Map.of("sse", 645.0, "http-post", 20.0));
            });
        }
    }

    @Nested
    class ResponseStatusCount {

        @Test
        void should_return_response_status_by_entrypoint_for_a_given_api() {
            var result = cut.searchResponseStatusRanges(
                new QueryContext("org#1", "env#1"),
                ResponseStatusQueryCriteria.builder().apiIds(List.of(API_ID)).build()
            );

            assertThat(result).hasValueSatisfying(responseStatusAggregate -> {
                assertRanges(responseStatusAggregate.getRanges(), 4L, 9L);
                var statusRangesCountByEntrypoint = responseStatusAggregate.getStatusRangesCountByEntrypoint();
                assertThat(statusRangesCountByEntrypoint).containsOnlyKeys("websocket", "http-post", "webhook", "sse", "http-get");
                assertRanges(statusRangesCountByEntrypoint.get("websocket"), 0L, 3L);
                assertRanges(statusRangesCountByEntrypoint.get("http-post"), 3L, 2L);
                assertRanges(statusRangesCountByEntrypoint.get("webhook"), 0L, 1L);
                assertRanges(statusRangesCountByEntrypoint.get("sse"), 1L, 1L);
                assertRanges(statusRangesCountByEntrypoint.get("http-get"), 0L, 1L);
            });
        }

        @Test
        void should_return_response_status_for_V4_and_V2_definitions() {
            var result = cut.searchResponseStatusRanges(
                new QueryContext("org#1", "env#1"),
                ResponseStatusQueryCriteria.builder()
                    .apiIds(List.of(API_ID, APIV2_1, APIV2_2))
                    .definitionVersions(EnumSet.of(V4, V2))
                    .build()
            );

            assertThat(result).hasValueSatisfying(responseStatusAggregate -> {
                assertRanges(responseStatusAggregate.getRanges(), 8L, 12L);
                var statusRangesCountByEntrypoint = responseStatusAggregate.getStatusRangesCountByEntrypoint();
                assertThat(statusRangesCountByEntrypoint).containsOnlyKeys("websocket", "http-post", "webhook", "sse", "http-get");
                assertRanges(statusRangesCountByEntrypoint.get("websocket"), 0L, 3L);
                assertRanges(statusRangesCountByEntrypoint.get("http-post"), 3L, 2L);
                assertRanges(statusRangesCountByEntrypoint.get("webhook"), 0L, 1L);
                assertRanges(statusRangesCountByEntrypoint.get("sse"), 1L, 1L);
                assertRanges(statusRangesCountByEntrypoint.get("http-get"), 0L, 1L);
            });
        }

        @Test
        void should_return_response_status_by_entrypoint_for_a_given_api_and_date_range() {
            var yesterday = TimeProvider.now().atZone(TimeProvider.zone()).toLocalDate().minusDays(1);
            var yesterdayAtStartOfTheDayEpochMilli = yesterday.atStartOfDay(TimeProvider.zone()).toInstant().toEpochMilli();
            var yesterdayAtEndOfTheDayEpochMilli = yesterday.atTime(23, 59, 59).atZone(TimeProvider.zone()).toInstant().toEpochMilli();

            var result = cut.searchResponseStatusRanges(
                new QueryContext("org#1", "env#1"),
                ResponseStatusQueryCriteria.builder()
                    .apiIds(List.of(API_ID))
                    .from(yesterdayAtStartOfTheDayEpochMilli)
                    .to(yesterdayAtEndOfTheDayEpochMilli)
                    .build()
            );

            assertThat(result).hasValueSatisfying(responseStatusAggregate -> {
                assertRanges(responseStatusAggregate.getRanges(), 2L, 0L);
                var statusRangesCountByEntrypoint = responseStatusAggregate.getStatusRangesCountByEntrypoint();
                assertThat(statusRangesCountByEntrypoint).containsOnlyKeys("http-post", "sse");
                assertRanges(statusRangesCountByEntrypoint.get("http-post"), 1L, 0L);
                assertRanges(statusRangesCountByEntrypoint.get("sse"), 1L, 0L);
            });
        }

        @Test
        void should_response_empty_ranges_for_empty_ids_list() {
            var result = cut.searchResponseStatusRanges(
                new QueryContext("org#1", "env#1"),
                ResponseStatusQueryCriteria.builder().apiIds(List.of()).build()
            );

            assertThat(result)
                .isNotNull()
                .get()
                .extracting(ResponseStatusRangesAggregate::getRanges)
                .isEqualTo(
                    Map.of("100.0-200.0", 0L, "200.0-300.0", 0L, "300.0-400.0", 0L, "400.0-500.0", 0L, "500.0-600.0", 0L, UNKNOWN_RANGE, 0L)
                );
        }

        @Test
        void should_report_requests_without_a_response_status_in_the_unknown_range() {
            var result = cut.searchResponseStatusRanges(
                new QueryContext("org#1", "env#1"),
                ResponseStatusQueryCriteria.builder().apiIds(List.of(API_ID_UNCOMMITTED_STATUS)).build()
            );

            // 2 requests: one answered 202, one whose status was never committed
            assertThat(result).hasValueSatisfying(responseStatusAggregate -> {
                assertThat(responseStatusAggregate.getRanges())
                    .as("the breakdown has to account for every request the total counts")
                    .containsEntry(UNKNOWN_RANGE, 1L);
                assertThat(responseStatusAggregate.getStatusRangesCountByEntrypoint().get("http-post")).containsEntry(UNKNOWN_RANGE, 1L);
            });
        }

        @Test
        void should_report_the_whole_traffic_as_unknown_when_no_metric_carries_a_status() {
            var result = cut.searchResponseStatusRanges(
                new QueryContext("org#1", "env#1"),
                ResponseStatusQueryCriteria.builder().apiIds(List.of(API_ID_NATIVE_KAFKA)).build()
            );

            assertThat(result).hasValueSatisfying(responseStatusAggregate ->
                assertThat(responseStatusAggregate.getRanges()).containsEntry(UNKNOWN_RANGE, 4L)
            );
        }

        private static void assertRanges(Map<String, Long> ranges, long status2xx, long status4xx) {
            assertThat(ranges).containsAllEntriesOf(
                Map.of("100.0-200.0", 0L, "200.0-300.0", status2xx, "300.0-400.0", 0L, "400.0-500.0", status4xx, "500.0-600.0", 0L)
            );
        }
    }

    @Nested
    class ResponseTimeOverTime {

        private static final Condition<Map.Entry<String, Double>> STRICT_POSITIVE = bucket(key -> true, d -> d > 0, "positive");

        @Test
        void should_return_response_status_by_entrypoint_for_a_given_api() {
            // Given
            var now = TimeProvider.now();
            var from = now.minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);
            var to = from.plus(Duration.ofDays(1));
            Duration interval = Duration.ofMinutes(10);

            // When
            AverageAggregate result = cut
                .searchResponseTimeOverTime(
                    new QueryContext("org#1", "env#1"),
                    new ResponseTimeRangeQuery(List.of("f1608475-dd77-4603-a084-75dd775603e9"), from, to, interval)
                )
                .blockingGet();

            // Then
            long nbBuckets = Duration.between(from, to).dividedBy(interval);
            assertThat(requireNonNull(result).getAverageBy().entrySet())
                .hasSize((int) nbBuckets + 1)
                .haveExactly(1, bucketOfTimeHaveValue("14:00:00.000Z", 20.))
                .haveExactly(1, STRICT_POSITIVE);
        }

        @Test
        void should_return_response_status_for_api_v2_and_v4() {
            // Given
            var now = TimeProvider.now();
            var from = now.minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);
            var to = from.plus(Duration.ofDays(1));
            Duration interval = Duration.ofMinutes(10);

            // When
            AverageAggregate result = cut
                .searchResponseTimeOverTime(
                    new QueryContext("org#1", "env#1"),
                    new ResponseTimeRangeQuery(
                        List.of("f1608475-dd77-4603-a084-75dd775603e9", APIV2_1, APIV2_2),
                        from,
                        to,
                        interval,
                        EnumSet.of(V4, V2)
                    )
                )
                .blockingGet();

            // Then
            long nbBuckets = Duration.between(from, to).dividedBy(interval);
            // Three buckets carry traffic: the V2 samples of the previous day, the metrics sample hardcoded at
            // 14:08, and the V2 samples of the current day. The last of those falls in the bucket the window
            // closes on, which spans the interval starting at `to` — a point of the series like any other.
            // 245.0 is their average, and it is only in range because TimeProvider.TRAFFIC_SAMPLE_TIME sits
            // inside that interval. Move the constant past it and this value disappears.
            assertThat(requireNonNull(result).getAverageBy().entrySet()).hasSize((int) nbBuckets + 1).haveAtMost(3, STRICT_POSITIVE);
            double[] array = result
                .getAverageBy()
                .values()
                .stream()
                .mapToDouble(l -> l)
                .filter(d -> d > 0)
                .toArray();
            assertThat(array).containsOnly(36.25, 20.0, 245.0);
        }

        private static Condition<Map.Entry<String, Double>> bucketOfTimeHaveValue(String timeSuffix, double value) {
            return bucket(key -> key.endsWith(timeSuffix), d -> d == value, "entry for '%s' with value %f".formatted(timeSuffix, value));
        }

        private static Condition<Map.Entry<String, Double>> bucket(
            Predicate<String> keyPredicate,
            DoublePredicate value,
            String description
        ) {
            return new Condition<>(entry -> value.test(entry.getValue()) && keyPredicate.test(entry.getKey()), description);
        }
    }

    @Nested
    class ResponseStatusOverTime {

        @Test
        void should_return_response_status_over_time_for_a_given_api() {
            var now = TimeProvider.now();
            var from = now.minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);
            var to = now.plus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);
            var interval = Duration.ofMinutes(30);

            var result = cut.searchResponseStatusOvertime(
                new QueryContext("org#1", "env#1"),
                ResponseStatusOverTimeQuery.builder().apiIds(List.of(API_ID, API_ID_SSE)).from(from).to(to).interval(interval).build()
            );

            var nbBuckets = Duration.between(from, to).dividedBy(interval) + 1;
            SoftAssertions.assertSoftly(softly -> {
                softly.assertThat(result.getStatusCount()).containsOnlyKeys("200", "202", "404");
                softly.assertThat(result.getStatusCount().get("200")).hasSize((int) nbBuckets).contains(1L, atIndex(28));
                softly.assertThat(result.getStatusCount().get("202")).hasSize((int) nbBuckets).contains(2L, atIndex(61));
                softly.assertThat(result.getStatusCount().get("404")).hasSize((int) nbBuckets).contains(3L, atIndex(61));
            });
        }

        @Test
        void should_return_response_status_over_time_for_api_v2_and_v4() {
            var now = TimeProvider.now();
            var from = now.minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);
            var to = now.plus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);
            var interval = Duration.ofMinutes(30);

            var result = cut.searchResponseStatusOvertime(
                new QueryContext("org#1", "env#1"),
                ResponseStatusOverTimeQuery.builder()
                    .apiIds(List.of(API_ID, APIV2_1, APIV2_2))
                    .from(from)
                    .to(to)
                    .interval(interval)
                    .versions(EnumSet.of(V4, V2))
                    .build()
            );

            var nbBuckets = Duration.between(from, to).dividedBy(interval) + 1;
            SoftAssertions.assertSoftly(softly -> {
                softly.assertThat(result.getStatusCount()).containsOnlyKeys("200", "202", "404", "401");
                softly
                    .assertThat(
                        result
                            .getStatusCount()
                            .get("200")
                            .stream()
                            .mapToLong(l -> l)
                            .sum()
                    )
                    .isEqualTo(5);
                softly.assertThat(result.getStatusCount().get("200")).hasSize((int) nbBuckets).haveAtMost(5, not(is(0)));
                softly
                    .assertThat(result.getStatusCount().get("202"))
                    .hasSize((int) nbBuckets)
                    .haveExactly(1, is(2))
                    .haveAtMost(1, not(is(0)));
                softly
                    .assertThat(
                        result
                            .getStatusCount()
                            .get("404")
                            .stream()
                            .mapToLong(l -> l)
                            .sum()
                    )
                    .isEqualTo(3);
                softly.assertThat(result.getStatusCount().get("404")).hasSize((int) nbBuckets).haveAtMost(2, not(is(0)));
            });
        }

        @Nested
        class WindowBoundaries {

            // The V2 sample documents for these two APIs all sit on the very same instant, one day before the
            // traffic sample instant. Deriving the windows from that instant keeps these cases independent of
            // the hour the build runs at, while pinning what the window is supposed to include and exclude.
            private static final Instant DOCUMENTS_AT = TimeProvider.trafficSampleInstant().minus(1, ChronoUnit.DAYS);
            private static final Duration INTERVAL = Duration.ofMinutes(10);

            private ResponseStatusOverTimeAggregate search(Instant from, Instant to) {
                return cut.searchResponseStatusOvertime(
                    new QueryContext("org#1", "env#1"),
                    ResponseStatusOverTimeQuery.builder()
                        .apiIds(List.of(APIV2_1, APIV2_2))
                        .from(from)
                        .to(to)
                        .interval(INTERVAL)
                        .versions(EnumSet.of(V2))
                        .build()
                );
            }

            @Test
            void should_count_a_document_sitting_on_the_start_of_the_window_in_the_first_bucket() {
                // Given a window starting exactly on the documents
                var from = DOCUMENTS_AT;
                var to = from.plus(1, ChronoUnit.HOURS);

                // When
                var result = search(from, to);

                // Then the series spans the window and the documents land on its first point
                SoftAssertions.assertSoftly(softly -> {
                    softly.assertThat(result.getStatusCount()).containsOnlyKeys("200", "401");
                    softly.assertThat(result.getStatusCount().get("200")).hasSize(7).contains(2L, atIndex(0));
                    softly.assertThat(result.getStatusCount().get("401")).hasSize(7).contains(2L, atIndex(0));
                });
            }

            @Test
            void should_ignore_a_document_one_millisecond_before_the_window() {
                // Given a window opening just after the documents
                var from = DOCUMENTS_AT.plusMillis(1);
                var to = from.plus(1, ChronoUnit.HOURS);

                // When
                var result = search(from, to);

                // Then nothing is reported: rounding the lower bound down to a bucket boundary would have
                // counted them into the first point
                assertThat(result.getStatusCount()).isEmpty();
            }

            @Test
            void should_ignore_a_document_past_the_last_bucket_of_a_window_that_is_not_a_whole_number_of_intervals() {
                // Given a window of 65 minutes bucketed by 10: it spans 6 whole intervals plus 5 minutes, so the
                // last emitted bucket ends one minute before the documents. Stopping one interval past the window
                // end instead would reach four minutes past them and report an eighth point.
                var to = DOCUMENTS_AT.minus(6, ChronoUnit.MINUTES);
                var from = to.minus(65, ChronoUnit.MINUTES);

                // When
                var result = search(from, to);

                // Then
                assertThat(result.getStatusCount()).isEmpty();
            }

            @Test
            void should_ignore_a_document_past_the_end_of_the_last_bucket() {
                // Given a window closing more than one interval before the documents
                var to = DOCUMENTS_AT.minus(1, ChronoUnit.HOURS);
                var from = to.minus(1, ChronoUnit.HOURS);

                // When
                var result = search(from, to);

                // Then nothing is reported: the upper bound reaches the end of the last bucket and no further
                assertThat(result.getStatusCount()).isEmpty();
            }
        }

        private Condition<Long> is(long expected) {
            return new Condition<>(l -> l == expected, Long.toString(expected));
        }
    }

    @Nested
    class TopHitsCount {

        private static final long FROM = 1728992401566L;
        private static final long TO = 1729078801566L;

        @Test
        void should_return_top_hits_count_for_a_given_api_and_date_range() {
            var yesterday = TimeProvider.now().atZone(TimeProvider.zone()).toLocalDate().minusDays(1);
            var yesterdayAtStartOfTheDayEpochMilli = yesterday.atStartOfDay(TimeProvider.zone()).toInstant().toEpochMilli();
            var yesterdayAtEndOfTheDayEpochMilli = yesterday.atTime(23, 59, 59).atZone(TimeProvider.zone()).toInstant().toEpochMilli();

            var result = cut.searchTopHitsApi(
                new QueryContext("org#1", "env#1"),
                new TopHitsQueryCriteria(List.of(API_ID, API_ID_SSE), yesterdayAtStartOfTheDayEpochMilli, yesterdayAtEndOfTheDayEpochMilli)
            );

            assertThat(result)
                .isNotNull()
                .isPresent()
                .get()
                .extracting(TopHitsAggregate::getTopHitsCounts)
                .hasFieldOrPropertyWithValue(API_ID, 2L);
        }

        @Test
        void should_return_top_hits_count_for_api_v2_and_v4() {
            var yesterday = TimeProvider.now().atZone(TimeProvider.zone()).toLocalDate().minusDays(1);
            var yesterdayAtStartOfTheDayEpochMilli = yesterday.atStartOfDay(TimeProvider.zone()).toInstant().toEpochMilli();
            var yesterdayAtEndOfTheDayEpochMilli = yesterday.atTime(23, 59, 59).atZone(TimeProvider.zone()).toInstant().toEpochMilli();

            var result = cut.searchTopHitsApi(
                new QueryContext("org#1", "env#1"),
                new TopHitsQueryCriteria(
                    List.of(API_ID, APIV2_1, APIV2_2),
                    yesterdayAtStartOfTheDayEpochMilli,
                    yesterdayAtEndOfTheDayEpochMilli
                )
            );

            assertThat(result)
                .isNotNull()
                .isPresent()
                .get()
                .extracting(TopHitsAggregate::getTopHitsCounts)
                .hasFieldOrPropertyWithValue(API_ID, 2L)
                .hasFieldOrPropertyWithValue(APIV2_1, 1L)
                .hasFieldOrPropertyWithValue(APIV2_2, 3L);
        }

        @Test
        void should_return_empty_top_hits_count_for_empty_ids_list() {
            var result = cut.searchTopHitsApi(
                new QueryContext("org#1", "env#1"),
                new TopHitsQueryCriteria(List.of(API_ID, API_ID_SSE), FROM, TO)
            );

            assertThat(result).isNotNull().get().extracting(TopHitsAggregate::getTopHitsCounts).isEqualTo(Map.of());
        }

        @Test
        void should_return_empty_top_hits_count_for_null_query_criteria() {
            var result = cut.searchTopHitsApi(new QueryContext("org#1", "env#1"), null);

            assertThat(result).isNotNull().get().extracting(TopHitsAggregate::getTopHitsCounts).isEqualTo(Map.of());
        }
    }

    @Nested
    class RequestResponseTime {

        @Test
        void should_return_top_hits_count_for_a_given_api_and_date_range() {
            var now = TimeProvider.now();
            var from = now.minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS).toEpochMilli();
            var to = now.plus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS).toEpochMilli();

            var result = cut.searchRequestResponseTimes(
                new QueryContext("org#1", "env#1"),
                new RequestResponseTimeQueryCriteria(List.of(API_ID, API_ID_SSE), from, to, EnumSet.of(V4))
            );

            SoftAssertions.assertSoftly(softly -> {
                softly.assertThat(result.getRequestsPerSecond()).isEqualTo(3.4722222222222224E-5);
                softly.assertThat(result.getRequestsTotal()).isEqualTo(6L);
                softly.assertThat(result.getResponseMinTime()).isEqualTo(20.0);
                softly.assertThat(result.getResponseMaxTime()).isEqualTo(30000.0);
                softly.assertThat(result.getResponseAvgTime()).isEqualTo(5396.67, withPrecision(0.1d));
            });
        }

        @Test
        void should_return_top_hits_count_for_a_apiv2_and_v4() {
            var now = TimeProvider.now();
            var from = now.minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS).toEpochMilli();
            var to = now.plus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS).toEpochMilli();

            var result = cut.searchRequestResponseTimes(
                new QueryContext("org#1", "env#1"),
                new RequestResponseTimeQueryCriteria(List.of(API_ID, APIV2_1, APIV2_2, API_ID_SSE), from, to, EnumSet.of(V4, V2))
            );

            SoftAssertions.assertSoftly(softly -> {
                softly.assertThat(result.getRequestsPerSecond()).isCloseTo(7.523148148148148E-5, withPrecision(.01d));
                softly.assertThat(result.getRequestsTotal()).isEqualTo(13L);
                softly.assertThat(result.getResponseMinTime()).isEqualTo(2.0);
                softly.assertThat(result.getResponseMaxTime()).isEqualTo(30000.0);
                softly.assertThat(result.getResponseAvgTime()).isCloseTo(2558.46, withPrecision(.01d));
            });
        }

        @Test
        void should_return_empty_request_response_time_aggregate_for_empty_ids_list() {
            var from = 1728992401566L;
            var to = 1729078801566L;
            var result = cut.searchRequestResponseTimes(
                new QueryContext("org#1", "env#1"),
                new RequestResponseTimeQueryCriteria(List.of(API_ID, API_ID_SSE), from, to, EnumSet.of(V4))
            );

            SoftAssertions.assertSoftly(softly -> {
                softly.assertThat(result.getRequestsPerSecond()).isEqualTo(0d);
                softly.assertThat(result.getRequestsTotal()).isEqualTo(0L);
                softly.assertThat(result.getResponseMinTime()).isEqualTo(0d);
                softly.assertThat(result.getResponseMaxTime()).isEqualTo(0d);
                softly.assertThat(result.getResponseAvgTime()).isEqualTo(0d);
            });
        }
    }

    @Nested
    class TopHitApps {

        private static final String V4_API_ID = "f1608475-dd77-4603-a084-75dd775603e9";
        private static final long FROM = 1728992401566L;
        private static final long TO = 1729078801566L;

        @Test
        void should_return_top_hits_count_for_a_given_api_and_date_range() {
            var yesterday = TimeProvider.now().atZone(TimeProvider.zone()).toLocalDate().minusDays(1);
            var yesterdayAtStartOfTheDayEpochMilli = yesterday.atStartOfDay(TimeProvider.zone()).toInstant().toEpochMilli();
            var yesterdayAtEndOfTheDayEpochMilli = yesterday.atTime(23, 59, 59).atZone(TimeProvider.zone()).toInstant().toEpochMilli();

            var result = cut.searchTopApps(
                new QueryContext("org#1", "env#1"),
                new TopHitsQueryCriteria(
                    List.of(V4_API_ID, API_ID_SSE),
                    yesterdayAtStartOfTheDayEpochMilli,
                    yesterdayAtEndOfTheDayEpochMilli
                )
            );

            assertThat(result)
                .isNotNull()
                .isPresent()
                .get()
                .extracting(TopHitsAggregate::getTopHitsCounts)
                .isEqualTo(Map.of("f37a5799-0490-43f6-ba57-990490f3f678", 1L, "613dc986-41ce-4b5b-bdc9-8641cedb5bdb", 1L));
        }

        @Test
        void should_return_top_hits_fom_V4_and_V2() {
            var yesterday = TimeProvider.now().atZone(TimeProvider.zone()).toLocalDate().minusDays(1);
            var yesterdayAtStartOfTheDayEpochMilli = yesterday.atStartOfDay(TimeProvider.zone()).toInstant().toEpochMilli();
            var yesterdayAtEndOfTheDayEpochMilli = yesterday.atTime(23, 59, 59).atZone(TimeProvider.zone()).toInstant().toEpochMilli();

            var result = cut.searchTopApps(
                new QueryContext("org#1", "env#1"),
                new TopHitsQueryCriteria(
                    List.of(V4_API_ID, APIV2_1, APIV2_2),
                    yesterdayAtStartOfTheDayEpochMilli,
                    yesterdayAtEndOfTheDayEpochMilli
                )
            );

            assertThat(result)
                .isNotNull()
                .isPresent()
                .get()
                .extracting(TopHitsAggregate::getTopHitsCounts)
                .isEqualTo(
                    Map.of(
                        "f37a5799-0490-43f6-ba57-990490f3f678",
                        1L,
                        "613dc986-41ce-4b5b-bdc9-8641cedb5bdb",
                        1L,
                        "31b0d824-4f6a-4f58-b0d8-244f6a4f58d7",
                        2L
                    )
                );
        }

        @Test
        void should_return_empty_top_hits_count_for_empty_ids_list() {
            var result = cut.searchTopApps(new QueryContext("org#1", "env#1"), new TopHitsQueryCriteria(List.of(API_ID), FROM, TO));

            assertThat(result).isNotNull().get().extracting(TopHitsAggregate::getTopHitsCounts).isEqualTo(Map.of());
        }

        @Test
        void should_return_empty_top_hits_count_for_null_query_criteria() {
            var result = cut.searchTopApps(new QueryContext("org#1", "env#1"), null);

            assertThat(result).isNotNull().get().extracting(TopHitsAggregate::getTopHitsCounts).isEqualTo(Map.of());
        }
    }

    @Nested
    class TopFailedApis {

        private static final String V4_API_ID = "4a6895d5-a1bc-4041-a895-d5a1bce041ae";
        private static final Instant NOW = TimeProvider.now();
        private static final long FROM = NOW.truncatedTo(ChronoUnit.DAYS).minus(Duration.ofDays(1)).toEpochMilli();
        private static final long TO = NOW.truncatedTo(ChronoUnit.DAYS).toEpochMilli();

        @Test
        void should_return_top_failed_apis() {
            var result = cut.searchTopFailedApis(
                new QueryContext("org#1", "env#1"),
                new TopFailedQueryCriteria(List.of(V4_API_ID, API_ID_SSE), FROM, TO)
            );

            assertThat(result)
                .isNotNull()
                .isPresent()
                .get()
                .extracting(TopFailedAggregate::failedApis)
                .isEqualTo(Map.of("4a6895d5-a1bc-4041-a895-d5a1bce041ae", new TopFailedAggregate.FailedApiInfo(1L, 0.5)));
        }

        @Test
        void should_return_top_failed_apis2() {
            var result = cut.searchTopFailedApis(
                new QueryContext("org#1", "env#1"),
                new TopFailedQueryCriteria(List.of(V4_API_ID, APIV2_1, APIV2_2), FROM, TO)
            );

            assertThat(result)
                .isNotNull()
                .isPresent()
                .get()
                .extracting(TopFailedAggregate::failedApis)
                .isEqualTo(Map.of("4a6895d5-a1bc-4041-a895-d5a1bce041ae", new TopFailedAggregate.FailedApiInfo(1L, 0.5)));
        }

        @Test
        void should_return_empty_top_failed_apis_for_empty_ids_list() {
            var result = cut.searchTopFailedApis(
                new QueryContext("org#1", "env#1"),
                new TopFailedQueryCriteria(List.of(API_ID, API_ID_SSE), FROM, TO)
            );

            assertThat(result).isNotNull().get().extracting(TopFailedAggregate::failedApis).isEqualTo(Map.of());
        }

        @Test
        void should_return_empty_top_failed_apis_for_null_query_criteria() {
            var result = cut.searchTopFailedApis(new QueryContext("org#1", "env#1"), null);

            assertThat(result).isNotNull().get().extracting(TopFailedAggregate::failedApis).isEqualTo(Map.of());
        }
    }

    @Nested
    class Histogram {

        @Test
        void should_return_histogram_aggregates_for_a_given_api() {
            var now = TimeProvider.now();
            var from = now.minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);
            var to = now.plus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);
            var interval = Duration.ofMinutes(30);

            var query = new HistogramQuery(
                new SearchTermId(SearchTermId.SearchTerm.API, API_ID),
                new TimeRange(from, to, interval),
                List.of(new Aggregation("status", AggregationType.FIELD)),
                Optional.empty(),
                null
            );

            var result = cut.searchHistogram(new QueryContext("org#1", "env#1"), query);

            assertThat(result).isNotNull();
            assertThat(result).hasSize(1);

            var first = result.getFirst();
            var histogram = (HistogramAggregate.Counts) first;
            assertThat(histogram.counts()).isNotNull();
            assertThat(histogram.counts()).hasSize(3);

            assertThat(histogram.counts().keySet()).containsExactlyInAnyOrder("200", "202", "404");

            var bucket200 = histogram.counts().get("200");
            var bucket202 = histogram.counts().get("202");
            var bucket404 = histogram.counts().get("404");

            assertThat(bucket200).hasSizeGreaterThan(28);
            assertThat(bucket200.get(28)).isEqualTo(1L);

            assertThat(bucket202).hasSizeGreaterThan(61);
            assertThat(bucket202.get(61)).isEqualTo(2L);

            assertThat(bucket404).hasSizeGreaterThan(61);
            assertThat(bucket404.get(61)).isEqualTo(3L);
        }

        @Test
        void should_return_histogram_aggregates_for_a_v2_api() {
            var now = TimeProvider.now();
            var from = now.minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);
            var to = now.plus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);
            var interval = Duration.ofMinutes(30);

            var query = new HistogramQuery(
                new SearchTermId(SearchTermId.SearchTerm.API, APIV2_1),
                new TimeRange(from, to, interval),
                List.of(new Aggregation("status", AggregationType.FIELD)),
                Optional.empty(),
                null
            );

            var result = cut.searchHistogram(new QueryContext("org#1", "env#1"), query);

            assertThat(result).isNotNull();
            assertThat(result).hasSize(1);

            var first = result.getFirst();
            var histogram = (HistogramAggregate.Counts) first;
            assertThat(histogram.counts()).isNotNull();
            assertThat(histogram.counts().keySet()).containsAnyOf("200", "401");
        }

        @Test
        void should_return_histogram_aggregates_for_avg_gateway_response_time_ms() {
            var now = TimeProvider.now();
            var from = now.minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);
            var to = now.plus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);
            var interval = Duration.ofMinutes(30);

            var query = new HistogramQuery(
                new SearchTermId(SearchTermId.SearchTerm.API, API_ID),
                new TimeRange(from, to, interval),
                List.of(new Aggregation("gateway-response-time-ms", AggregationType.AVG)),
                Optional.empty(),
                null
            );

            var result = cut.searchHistogram(new QueryContext("org#1", "env#1"), query);

            assertThat(result).isNotNull();
            assertThat(result).hasSize(1);

            var first = result.getFirst();
            var histogram = (HistogramAggregate.Metric) first;
            assertThat(histogram.values()).isNotNull();

            var avgBucket = histogram.values();
            assertThat(avgBucket).isNotEmpty();
            assertThat(
                avgBucket
                    .stream()
                    .filter(v -> v > 0)
                    .count()
            ).isEqualTo(2);
        }

        @Test
        void should_count_authzen_requests_in_status_histogram_of_an_authz_api() {
            var now = TimeProvider.now();
            var from = now.minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);
            var to = now.plus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);

            var query = new HistogramQuery(
                new SearchTermId(SearchTermId.SearchTerm.API, API_ID_AUTHZ),
                new TimeRange(from, to, Duration.ofMinutes(30)),
                List.of(new Aggregation("status", AggregationType.FIELD)),
                Optional.empty(),
                null
            );

            var result = cut.searchHistogram(new QueryContext("org#1", "env#1"), query);

            var histogram = (HistogramAggregate.Counts) result.getFirst();
            assertThat(histogram.counts().keySet()).containsExactly("200");
            assertThat(histogram.counts().get("200").stream().mapToLong(Long::longValue).sum()).isEqualTo(4L);
        }

        @Test
        void should_average_authzen_response_times_in_histogram_of_an_authz_api() {
            var now = TimeProvider.now();
            var from = now.minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);
            var to = now.plus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);

            var query = new HistogramQuery(
                new SearchTermId(SearchTermId.SearchTerm.API, API_ID_AUTHZ),
                new TimeRange(from, to, Duration.ofMinutes(30)),
                List.of(new Aggregation("gateway-response-time-ms", AggregationType.AVG)),
                Optional.empty(),
                null
            );

            var result = cut.searchHistogram(new QueryContext("org#1", "env#1"), query);

            var histogram = (HistogramAggregate.Metric) result.getFirst();
            assertThat(
                histogram
                    .values()
                    .stream()
                    .filter(v -> v > 0)
            ).containsExactly(10.5);
        }

        @Test
        void should_return_histogram_aggregates_for_a_given_api_with_query_string() {
            var now = TimeProvider.now();
            var from = now.minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);
            var to = now.plus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);
            var interval = Duration.ofMinutes(30);

            var query = new HistogramQuery(
                new SearchTermId(SearchTermId.SearchTerm.API, API_ID),
                new TimeRange(from, to, interval),
                List.of(new Aggregation("status", AggregationType.FIELD)),
                Optional.of("status:404"),
                null
            );

            var result = cut.searchHistogram(new QueryContext("org#1", "env#1"), query);

            assertThat(result).isNotNull();
            assertThat(result).hasSize(1);

            var first = result.getFirst();
            var histogram = (HistogramAggregate.Counts) first;
            assertThat(histogram.counts()).isNotNull();
            assertThat(histogram.counts()).hasSize(1);

            assertThat(histogram.counts().keySet()).containsExactly("404");

            var bucket404 = histogram.counts().get("404");
            assertThat(bucket404).hasSizeGreaterThan(61);
            assertThat(bucket404.get(61)).isEqualTo(3L);
        }
    }

    @Nested
    class GroupByAggregate {

        @Test
        void should_return_group_by_aggregate_for_terms() {
            var now = TimeProvider.now();
            var from = now.minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);
            var to = now.plus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);

            var query = new GroupByQuery(
                new SearchTermId(SearchTermId.SearchTerm.API, API_ID),
                "entrypoint-id",
                Collections.emptyList(),
                Optional.empty(),
                new TimeRange(from, to),
                Optional.empty()
            );
            var result = cut.searchGroupBy(new QueryContext("org#1", "env#1"), query);

            assertThat(result)
                .isPresent()
                .hasValueSatisfying(aggregate -> {
                    assertThat(aggregate.name()).isEqualTo("by_entrypoint-id");
                    assertThat(aggregate.field()).isEqualTo("entrypoint-id");
                    assertThat(aggregate.values()).containsKeys("http-get", "http-post");
                });
        }

        @Test
        void should_return_group_by_aggregate_for_a_v2_api() {
            var now = TimeProvider.now();
            var from = now.minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);
            var to = now.plus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);

            var query = new GroupByQuery(
                new SearchTermId(SearchTermId.SearchTerm.API, APIV2_1),
                "status",
                Collections.emptyList(),
                Optional.empty(),
                new TimeRange(from, to),
                Optional.empty()
            );
            var result = cut.searchGroupBy(new QueryContext("org#1", "env#1"), query);

            assertThat(result)
                .isPresent()
                .hasValueSatisfying(aggregate -> {
                    assertThat(aggregate.field()).isEqualTo("status");
                    assertThat(aggregate.values()).containsAnyOf(Map.entry("200", 2L), Map.entry("401", 1L));
                });
        }

        @Test
        void should_return_group_by_aggregate_for_range() {
            var now = TimeProvider.now();
            var from = now.minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);
            var to = now.plus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);

            var query = new GroupByQuery(
                new SearchTermId(SearchTermId.SearchTerm.API, API_ID),
                "response-time",
                List.of(new GroupByQuery.Group(0, 100), new GroupByQuery.Group(100, 200)),
                Optional.empty(),
                new TimeRange(from, to),
                Optional.empty()
            );
            var result = cut.searchGroupBy(new QueryContext("org#1", "env#1"), query);

            assertThat(result)
                .isPresent()
                .hasValueSatisfying(aggregate -> {
                    assertThat(aggregate.name()).isEqualTo("by_response-time_range");
                    assertThat(aggregate.field()).isEqualTo("response-time");
                    assertThat(aggregate.values()).containsKeys("0.0-100.0", "100.0-200.0");
                });
        }

        @Test
        void should_return_group_by_aggregate_for_terms_with_query_parameter() {
            var now = TimeProvider.now();
            var from = now.minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);
            var to = now.plus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);

            var queryString = "status:404 AND http-method:8";
            var query = new GroupByQuery(
                new SearchTermId(SearchTermId.SearchTerm.API, API_ID),
                "entrypoint-id",
                Collections.emptyList(),
                Optional.empty(),
                new TimeRange(from, to),
                Optional.of(queryString)
            );
            var result = cut.searchGroupBy(new QueryContext("org#1", "env#1"), query);

            assertThat(result)
                .isPresent()
                .hasValueSatisfying(aggregate -> {
                    assertThat(aggregate.name()).isEqualTo("by_entrypoint-id");
                    assertThat(aggregate.field()).isEqualTo("entrypoint-id");
                    assertThat(aggregate.values()).containsExactlyInAnyOrderEntriesOf(
                        Map.of("http-get", 1L, "sse", 1L, "webhook", 1L, "websocket", 2L)
                    );
                });
        }

        @Test
        void should_return_group_by_aggregate_for_terms_with_order_avg() {
            var now = TimeProvider.now();
            var from = now.minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);
            var to = now.plus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);

            var order = new GroupByQuery.Order("gateway-response-time-ms", false, "AVG");
            var query = new GroupByQuery(
                new SearchTermId(SearchTermId.SearchTerm.API, API_ID),
                "entrypoint-id",
                Collections.emptyList(),
                Optional.of(order),
                new TimeRange(from, to),
                Optional.empty()
            );
            var result = cut.searchGroupBy(new QueryContext("org#1", "env#1"), query);

            assertThat(result)
                .isPresent()
                .hasValueSatisfying(aggregate -> {
                    assertThat(aggregate.name()).isEqualTo("by_entrypoint-id");
                    assertThat(aggregate.field()).isEqualTo("entrypoint-id");
                    assertThat(aggregate.values()).containsKeys("http-get", "http-post", "sse", "webhook", "websocket");
                    assertThat(aggregate.order()).containsExactlyInAnyOrder("http-get", "http-post", "sse", "webhook", "websocket");
                });
        }

        @Test
        void should_return_group_by_aggregate_for_terms_with_order_value() {
            var now = TimeProvider.now();
            var from = now.minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);
            var to = now.plus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);

            var order = new GroupByQuery.Order("_key", true, "VALUE");
            var query = new GroupByQuery(
                new SearchTermId(SearchTermId.SearchTerm.API, API_ID),
                "entrypoint-id",
                Collections.emptyList(),
                Optional.of(order),
                new TimeRange(from, to),
                Optional.empty()
            );
            var result = cut.searchGroupBy(new QueryContext("org#1", "env#1"), query);

            assertThat(result)
                .isPresent()
                .hasValueSatisfying(aggregate -> {
                    assertThat(aggregate.name()).isEqualTo("by_entrypoint-id");
                    assertThat(aggregate.field()).isEqualTo("entrypoint-id");
                    assertThat(aggregate.values()).containsKeys("http-get", "http-post", "sse", "webhook", "websocket");
                    assertThat(aggregate.order()).containsExactlyInAnyOrder("http-get", "http-post", "sse", "webhook", "websocket");
                });
        }
    }

    @Nested
    class StatsAnalytics {

        @Test
        void should_return_stats_for_a_given_api_and_field() {
            var now = TimeProvider.now();
            var from = now.minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);
            var to = now.plus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);

            var query = new StatsQuery(
                "gateway-response-time-ms",
                new SearchTermId(SearchTermId.SearchTerm.API, API_ID),
                new TimeRange(from, to),
                Optional.empty()
            );

            Optional<StatsAggregate> result = cut.searchStats(new QueryContext("org#1", "env#1"), query);

            assertThat(result)
                .isPresent()
                .hasValueSatisfying(stats -> {
                    assertThat(stats.field()).isEqualTo("gateway-response-time-ms");
                    assertThat(stats.count()).isEqualTo(10.0f);
                    assertThat(stats.sum()).isEqualTo(133044.0f);
                    assertThat(stats.avg()).isEqualTo(13304.4f);
                    assertThat(stats.min()).isEqualTo(19.0f);
                    assertThat(stats.max()).isEqualTo(60000.0f);
                });
        }

        @Test
        void should_return_stats_for_a_v2_api() {
            var now = TimeProvider.now();
            var from = now.minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);
            var to = now.plus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);

            var query = new StatsQuery(
                "response-time",
                new SearchTermId(SearchTermId.SearchTerm.API, APIV2_1),
                new TimeRange(from, to),
                Optional.empty()
            );

            Optional<StatsAggregate> result = cut.searchStats(new QueryContext("org#1", "env#1"), query);

            assertThat(result)
                .isPresent()
                .hasValueSatisfying(stats -> {
                    assertThat(stats.field()).isEqualTo("response-time");
                    assertThat(stats.count()).isGreaterThan(0);
                });
        }

        @Test
        void should_return_empty_if_no_stats_found() {
            var now = TimeProvider.now();
            var from = now.minus(Duration.ofDays(10)).truncatedTo(ChronoUnit.DAYS);
            var to = from.plus(Duration.ofDays(1));

            var query = new StatsQuery(
                "non-existent-field",
                new SearchTermId(SearchTermId.SearchTerm.API, API_ID),
                new TimeRange(from, to),
                Optional.empty()
            );

            Optional<StatsAggregate> result = cut.searchStats(new QueryContext("org#1", "env#1"), query);

            assertThat(result).isEmpty();
        }

        @Test
        void should_return_stats_for_a_given_api_and_field_with_query_string() {
            var now = TimeProvider.now();
            var from = now.minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);
            var to = now.plus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);
            var queryString = "status:404 AND http-method:8";

            var query = new StatsQuery(
                "gateway-response-time-ms",
                new SearchTermId(SearchTermId.SearchTerm.API, API_ID),
                new TimeRange(from, to),
                Optional.of(queryString)
            );

            Optional<StatsAggregate> result = cut.searchStats(new QueryContext("org#1", "env#1"), query);

            assertThat(result)
                .isPresent()
                .hasValueSatisfying(stats -> {
                    assertThat(stats.field()).isEqualTo("gateway-response-time-ms");
                    assertThat(stats.count()).isEqualTo(2.0f);
                    assertThat(stats.sum()).isEqualTo(70000.0f);
                    assertThat(stats.avg()).isEqualTo(35000.0f);
                    assertThat(stats.min()).isEqualTo(30000.0f);
                    assertThat(stats.max()).isEqualTo(40000.0f);
                    assertThat(stats.rps()).isEqualTo(1.1574074E-5f);
                    assertThat(stats.rpm()).isEqualTo(6.9444446E-4f);
                    assertThat(stats.rph()).isEqualTo(0.041666668f);
                });
        }
    }

    @Nested
    class RequestCountByEvent {

        @Test
        void should_return_all_the_requests_count_by_entrypoint_for_a_given_api() {
            var now = TimeProvider.now();
            var from = now.minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);
            var to = now.plus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);
            var result = cut.searchRequestsCountByEvent(
                new QueryContext("org#1", "env#1"),
                new RequestsCountByEventQuery(
                    new SearchTermId(SearchTermId.SearchTerm.API, API_ID),
                    new TimeRange(from, to),
                    Optional.empty()
                )
            );
            assertThat(result).hasValueSatisfying(countAggregate -> {
                assertThat(countAggregate.total()).isEqualTo(13);
            });
        }

        @Test
        void should_return_count_for_a_v2_api() {
            var now = TimeProvider.now();
            var from = now.minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);
            var to = now.plus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);
            var result = cut.searchRequestsCountByEvent(
                new QueryContext("org#1", "env#1"),
                new RequestsCountByEventQuery(
                    new SearchTermId(SearchTermId.SearchTerm.API, APIV2_1),
                    new TimeRange(from, to),
                    Optional.empty()
                )
            );
            assertThat(result).hasValueSatisfying(countAggregate -> {
                assertThat(countAggregate.total()).as("APIV2_1 has documents in the request index").isGreaterThan(0);
            });
        }

        @Test
        void should_return_count_for_a_given_api_and_field_with_query_string() {
            var now = TimeProvider.now();
            var from = now.minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);
            var to = now.plus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);
            var queryString = "status:404 AND http-method:8";

            var result = cut.searchRequestsCountByEvent(
                new QueryContext("org#1", "env#1"),
                new RequestsCountByEventQuery(
                    new SearchTermId(SearchTermId.SearchTerm.API, API_ID),
                    new TimeRange(from, to),
                    Optional.of(queryString)
                )
            );
            assertThat(result).hasValueSatisfying(countAggregate -> {
                assertThat(countAggregate.total()).isGreaterThan(0);
            });
        }
    }

    @Nested
    class findApiMetricsDetail {

        private final QueryContext queryContext = new QueryContext("org#1", "env#1");

        @Test
        void should_return_empty_result_when_api_does_not_exist() {
            var result = cut.findApiMetricsDetail(
                queryContext,
                new ApiMetricsDetailQuery("notExisting", "8d6d8bd5-bc42-4aea-ad8b-d5bc421aea48")
            );
            assertThat(result).isEmpty();
        }

        @Test
        void should_return_empty_result_when_request_id_does_not_exist() {
            var result = cut.findApiMetricsDetail(
                queryContext,
                new ApiMetricsDetailQuery("f1608475-dd77-4603-a084-75dd775603e9", "notExisting")
            );
            assertThat(result).isEmpty();
        }

        @Test
        void should_return_v4_metric_result() {
            var result = cut.findApiMetricsDetail(
                queryContext,
                new ApiMetricsDetailQuery("f1608475-dd77-4603-a084-75dd775603e9", "8d6d8bd5-bc42-4aea-ad8b-d5bc421aea48")
            );

            assertThat(result).hasValueSatisfying(apiMetricsDetail ->
                assertThat(apiMetricsDetail)
                    .hasFieldOrPropertyWithValue("apiId", "f1608475-dd77-4603-a084-75dd775603e9")
                    .hasFieldOrPropertyWithValue("requestId", "8d6d8bd5-bc42-4aea-ad8b-d5bc421aea48")
                    .hasFieldOrPropertyWithValue("transactionId", "8d6d8bd5-bc42-4aea-ad8b-d5bc421aea48")
                    .hasFieldOrPropertyWithValue("host", "apim-master-gateway.team-apim.gravitee.dev")
                    .hasFieldOrPropertyWithValue("applicationId", "1e478236-e6e4-4cf5-8782-36e6e4ccf57d")
                    .hasFieldOrPropertyWithValue("planId", "733b78f1-1a16-4c16-bb78-f11a16ac1693")
                    .hasFieldOrPropertyWithValue("gateway", "2c99d50d-d318-42d3-99d5-0dd31862d3d2")
                    .hasFieldOrPropertyWithValue("uri", "/jgi-message-logs-kafka/")
                    .hasFieldOrPropertyWithValue("status", 404)
                    .hasFieldOrPropertyWithValue("requestContentLength", null)
                    .hasFieldOrPropertyWithValue("responseContentLength", 41L)
                    .hasFieldOrPropertyWithValue("remoteAddress", "127.0.0.1")
                    .hasFieldOrPropertyWithValue("method", HttpMethod.GET)
            );
        }
    }

    @Nested
    class EventAnalytics {

        private static final QueryContext QUERY_CONTEXT = new QueryContext("DEFAULT", "DEFAULT");
        private final Instant now = TimeProvider.now();

        @Test
        void should_return_latest_value_summed_per_key() {
            Aggregation agg1 = new Aggregation("downstream-active-connections", AggregationType.VALUE);
            Aggregation agg2 = new Aggregation("upstream-active-connections", AggregationType.VALUE);

            var result = cut.searchEventAnalytics(
                QUERY_CONTEXT,
                buildHistogramQuery(List.of(agg1, agg2), null, NATIVE_API_ID, now.minusSeconds(10), now.plusSeconds(360), null)
            );

            assertThat(result).hasValueSatisfying(aggregate -> {
                Map<String, List<Double>> data = aggregate.values();
                assertThat(data).containsKey("downstream-active-connections");
                assertThat(data).containsKey("upstream-active-connections");
                assertThat(data.get("downstream-active-connections").getFirst()).isEqualTo(4D);
                assertThat(data.get("upstream-active-connections").getFirst()).isEqualTo(4D);
            });
        }

        @Test
        void should_return_delta_for_given_time_range() {
            Aggregation deltaDown = new Aggregation("downstream-publish-messages-count-increment", AggregationType.DELTA);
            Aggregation deltaUp = new Aggregation("upstream-publish-messages-count-increment", AggregationType.DELTA);
            Instant from = now.minusSeconds(4 * 60 - 1); // 1s after nowMinus4
            Instant to = now.plusSeconds(4 * 60 + 1); // just after nowPlus4, still before nowPlus5

            var result = cut.searchEventAnalytics(
                QUERY_CONTEXT,
                buildHistogramQuery(
                    List.of(deltaDown, deltaUp),
                    List.of(new Term("gw-id", "1"), new Term("topic", "1")),
                    NATIVE_API_ID,
                    from,
                    to,
                    null
                )
            );

            assertThat(result).hasValueSatisfying(aggregate -> {
                Map<String, List<Double>> data = aggregate.values();
                assertThat(data.get("downstream-publish-messages-count-increment").getFirst()).isEqualTo(50D);
                assertThat(data.get("upstream-publish-messages-count-increment").getFirst()).isEqualTo(50D);
            });
        }

        @Test
        void should_build_trend_series_aligned_to_interval() {
            Aggregation agg1 = new Aggregation("downstream-publish-messages-count-increment", AggregationType.TREND);
            Aggregation agg2 = new Aggregation("upstream-publish-messages-count-increment", AggregationType.TREND);
            HistogramQuery query = buildHistogramQuery(
                List.of(agg1, agg2),
                null,
                NATIVE_API_ID,
                now.minusSeconds(360),
                now.plusSeconds(360),
                Duration.ofMinutes(1)
            );

            var result = cut.searchEventAnalytics(QUERY_CONTEXT, query);

            assertThat(result).hasValueSatisfying(aggregate -> {
                Map<String, List<Double>> data = aggregate.values();
                List<Double> expectedSequence = new ArrayList<>(Arrays.asList(20D, 20D, 0D, 0D, 0D, 0D, 0D, 0D, 0D, 50D, 50D));
                assertThat(data).containsKey("downstream-publish-messages-count-increment");
                assertThat(data).containsKey("upstream-publish-messages-count-increment");
                // Expect a sequence because it can be captured in a histogram that starts more or less early. This avoids flaky
                assertThat(data.get("downstream-publish-messages-count-increment")).containsSequence(expectedSequence);
                assertThat(data.get("upstream-publish-messages-count-increment")).containsSequence(expectedSequence);
            });
        }

        @Test
        void should_build_trend_rate_series_aligned_to_interval_in_number_per_second() {
            Aggregation agg1 = new Aggregation("downstream-publish-message-bytes-increment", AggregationType.TREND_RATE);
            Aggregation agg2 = new Aggregation("upstream-publish-message-bytes-increment", AggregationType.TREND_RATE);
            HistogramQuery query = buildHistogramQuery(
                List.of(agg1, agg2),
                null,
                NATIVE_API_ID,
                now.minusSeconds(360),
                now.plusSeconds(360),
                Duration.ofMinutes(1)
            );

            var result = cut.searchEventAnalytics(QUERY_CONTEXT, query);

            assertThat(result).hasValueSatisfying(aggregate -> {
                Map<String, List<Double>> data = aggregate.values();
                List<Double> expectedSequence = new ArrayList<>(
                    Arrays.asList(33.333D, 33.333D, 0D, 0D, 0D, 0D, 0D, 0D, 0D, 83.333D, 83.333D)
                );
                assertThat(data).containsKey("downstream-publish-message-bytes-increment");
                assertThat(data).containsKey("upstream-publish-message-bytes-increment");
                // Expect a sequence because it can be captured in a histogram that starts more or less early. This avoids flaky
                assertThat(data.get("downstream-publish-message-bytes-increment")).containsSequence(expectedSequence);
                assertThat(data.get("upstream-publish-message-bytes-increment")).containsSequence(expectedSequence);
            });
        }

        @Test
        void should_apply_optional_terms_filters_with_or_semantics() {
            Aggregation agg1 = new Aggregation("downstream-publish-messages-count-increment", AggregationType.DELTA);
            Aggregation agg2 = new Aggregation("upstream-publish-messages-count-increment", AggregationType.DELTA);

            var result = cut.searchEventAnalytics(
                QUERY_CONTEXT,
                buildHistogramQuery(
                    List.of(agg1, agg2),
                    List.of(new Term("topic", "2")),
                    NATIVE_API_ID,
                    now.minusSeconds(360),
                    now.minusSeconds(180),
                    null
                )
            );

            assertThat(result).hasValueSatisfying(aggregate -> {
                Map<String, List<Double>> data = aggregate.values();
                assertThat(data).containsKey("downstream-publish-messages-count-increment");
                assertThat(data).containsKey("upstream-publish-messages-count-increment");
                assertThat(data.get("downstream-publish-messages-count-increment").getFirst()).isEqualTo(20D);
                assertThat(data.get("upstream-publish-messages-count-increment").getFirst()).isEqualTo(20D);
            });
        }

        private static HistogramQuery buildHistogramQuery(
            List<Aggregation> aggregations,
            List<Term> terms,
            String apiId,
            Instant from,
            Instant to,
            Duration interval
        ) {
            return new HistogramQuery(
                new SearchTermId(SearchTermId.SearchTerm.API, apiId),
                new TimeRange(from, to, interval == null ? Optional.empty() : Optional.of(interval)),
                aggregations,
                null,
                terms
            );
        }
    }

    @Nested
    class Engine {

        private static final QueryContext QUERY_CONTEXT = new QueryContext("DEFAULT", "DEFAULT");

        private static final Instant NOW = TimeProvider.now().truncatedTo(ChronoUnit.DAYS);
        private static final Instant TOMORROW = NOW.plus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);
        private static final Instant YESTERDAY = NOW.minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);

        static io.gravitee.repository.analytics.engine.api.query.TimeRange buildTimeRange() {
            return new io.gravitee.repository.analytics.engine.api.query.TimeRange(YESTERDAY, TOMORROW);
        }

        /**
         * One API exposing every entrypoint family (see the fixture's "Entrypoint scope API" block): what an
         * unfiltered HTTP query counts, and what an explicit ENTRYPOINT condition selects.
         */
        @Nested
        class HttpEntrypointScope {

            private static final String SCOPE_API = "entrypoint-scope-api-001";

            private static List<MetricMeasuresQuery> requestCount() {
                return List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)));
            }

            private static Filter api() {
                return new Filter(Filter.Name.API, Filter.Operator.IN, List.of(SCOPE_API));
            }

            private static Filter entrypoints(String... values) {
                return new Filter(Filter.Name.ENTRYPOINT, Filter.Operator.IN, List.of(values));
            }

            private long count(Filter... filters) {
                var result = cut.searchHTTPMeasures(QUERY_CONTEXT, new MeasuresQuery(buildTimeRange(), List.of(filters), requestCount()));
                return result.measures().getFirst().measures().get(Measure.COUNT).longValue();
            }

            @Test
            void should_count_every_request_the_registry_does_not_leave_out_including_unknown_and_unattributed_ones() {
                // six HTTP-scope entrypoints, one request refused without an entrypoint id, one unknown entrypoint;
                // sse, native-kafka and edge stay out.
                assertThat(count(api())).isEqualTo(8L);
            }

            @Test
            void should_count_only_the_given_entrypoint_when_the_filter_is_explicit() {
                assertThat(count(api(), entrypoints("llm-proxy"))).isEqualTo(1L);
            }

            @Test
            void should_honour_an_explicit_filter_even_on_an_entrypoint_the_default_scope_leaves_out() {
                assertThat(count(api(), entrypoints("sse"))).isEqualTo(1L);
            }

            @Test
            void should_reach_requests_without_an_entrypoint_only_through_the_synthetic_value() {
                assertThat(count(api(), entrypoints("(none)"))).isEqualTo(1L);
                assertThat(count(api(), entrypoints("mcp", "(none)"))).isEqualTo(2L);
            }

            /** A hybrid API in a module scoped by kind: only its calls through an entrypoint adding that kind. */
            @Test
            void should_count_only_the_calls_an_entrypoint_adds_to_the_kind_when_the_api_is_not_in_scope_by_type() {
                var aim = new Filter(
                    Filter.Name.TRAFFIC_SCOPE,
                    Filter.Operator.IN,
                    new TrafficScope(Set.of(), Set.of("mcp", "agent-to-agent"))
                );

                assertThat(count(api(), aim)).isEqualTo(2L);
            }

            @Test
            void should_count_every_call_of_an_api_in_scope_by_type() {
                var aim = new Filter(Filter.Name.TRAFFIC_SCOPE, Filter.Operator.IN, new TrafficScope(Set.of(SCOPE_API), Set.of("mcp")));

                assertThat(count(api(), aim)).isEqualTo(count(api()));
            }
        }

        @Nested
        class AuthzDecisions {

            private static final String AUTHZ_API = "authz-api-001";
            private static final String ENTITY_REFS_API = "authz-api-entity-refs";
            private static final String COLD_START_API = "authz-api-cold-start";
            private static final String TOP_LIST_API = "authz-api-top-list";

            private static Filter api() {
                return new Filter(Filter.Name.API, Filter.Operator.IN, List.of(AUTHZ_API));
            }

            private long countEntityRefsDecisions(Filter filter) {
                var metrics = List.of(new MetricMeasuresQuery(Metric.AUTHZ_DECISIONS, Set.of(Measure.COUNT)));
                var entityRefsApi = new Filter(Filter.Name.API, Filter.Operator.IN, List.of(ENTITY_REFS_API));

                var result = cut.searchAuthzMeasures(
                    QUERY_CONTEXT,
                    new MeasuresQuery(buildTimeRange(), List.of(entityRefsApi, filter), metrics)
                );

                return result.measures().getFirst().measures().get(Measure.COUNT).longValue();
            }

            @Test
            void should_narrow_a_subject_filter_to_the_entity_its_type_qualified_reference_names() {
                assertThat(countEntityRefsDecisions(new Filter(Filter.Name.AUTHZ_SUBJECT_ID, Filter.Operator.EQ, "alice"))).isEqualTo(3L);
                assertThat(countEntityRefsDecisions(new Filter(Filter.Name.AUTHZ_SUBJECT_ID, Filter.Operator.EQ, "User::alice"))).isEqualTo(
                    1L
                );
                assertThat(
                    countEntityRefsDecisions(new Filter(Filter.Name.AUTHZ_SUBJECT_ID, Filter.Operator.EQ, "User::\"alice\""))
                ).isEqualTo(1L);
            }

            @Test
            void should_match_any_of_several_subjects_given_bare_or_type_qualified() {
                var subjects = List.of("alice", "User::\"a::b\"");

                assertThat(countEntityRefsDecisions(new Filter(Filter.Name.AUTHZ_SUBJECT_ID, Filter.Operator.IN, subjects))).isEqualTo(4L);
            }

            @Test
            void should_narrow_a_resource_filter_to_the_entities_its_type_qualified_references_name() {
                var references = List.of("Doc::d2", "docs::Doc::\"d1\"");

                assertThat(countEntityRefsDecisions(new Filter(Filter.Name.AUTHZ_RESOURCE_ID, Filter.Operator.IN, references))).isEqualTo(
                    2L
                );
            }

            private long count(Metric metric) {
                return count(AUTHZ_API, metric);
            }

            private long count(String apiId, Metric metric, Filter... filters) {
                var metrics = List.of(new MetricMeasuresQuery(metric, Set.of(Measure.COUNT)));
                var conditions = new ArrayList<Filter>();
                conditions.add(new Filter(Filter.Name.API, Filter.Operator.IN, List.of(apiId)));
                conditions.addAll(List.of(filters));

                var result = cut.searchAuthzMeasures(QUERY_CONTEXT, new MeasuresQuery(buildTimeRange(), conditions, metrics));

                return result.measures().getFirst().measures().get(Measure.COUNT).longValue();
            }

            @Test
            void should_count_decisions_from_the_decisions_data_stream() {
                assertThat(count(Metric.AUTHZ_DECISIONS)).isEqualTo(6L);
            }

            @Test
            void should_count_a_failed_and_a_not_ready_evaluation_as_decisions() {
                var failed = new Filter(Filter.Name.AUTHZ_STATUS, Filter.Operator.EQ, "error");

                assertThat(count(AUTHZ_API, Metric.AUTHZ_DECISIONS, failed)).isEqualTo(1L);
                assertThat(count(COLD_START_API, Metric.AUTHZ_DECISIONS)).isEqualTo(1L);
            }

            @Test
            void should_count_as_forbids_only_what_the_pdp_forbade() {
                assertThat(count(Metric.AUTHZ_FORBIDS)).isEqualTo(1L);
            }

            @Test
            void should_count_as_permits_only_what_the_pdp_permitted() {
                assertThat(count(Metric.AUTHZ_PERMITS)).isEqualTo(3L);
            }

            @Test
            void should_count_not_applicable_by_the_indeterminate_cause() {
                assertThat(count(Metric.AUTHZ_NOT_APPLICABLE)).isEqualTo(1L);
            }

            @Test
            void should_count_failures_by_the_error_status() {
                assertThat(count(Metric.AUTHZ_FAILURES)).isEqualTo(1L);
            }

            @Test
            void should_count_a_cold_start_as_a_failure_rather_than_as_not_applicable() {
                assertThat(count(COLD_START_API, Metric.AUTHZ_FAILURES)).isEqualTo(1L);
                assertThat(count(COLD_START_API, Metric.AUTHZ_NOT_APPLICABLE)).isZero();
            }

            @Test
            void should_measure_the_evaluation_time_of_successful_evaluations_only() {
                var metrics = List.of(new MetricMeasuresQuery(Metric.AUTHZ_EVAL_DURATION, Set.of(Measure.AVG)));

                var result = cut.searchAuthzMeasures(QUERY_CONTEXT, new MeasuresQuery(buildTimeRange(), List.of(api()), metrics));

                assertThat(result.measures().getFirst().measures().get(Measure.AVG).doubleValue()).isCloseTo(0.135, offset(1e-9));
            }

            @Test
            void should_facet_decisions_by_the_pdp_that_evaluated_them() {
                var metrics = List.of(new MetricMeasuresQuery(Metric.AUTHZ_DECISIONS, Set.of(Measure.COUNT)));

                var result = cut.searchAuthzFacets(
                    QUERY_CONTEXT,
                    new FacetsQuery(buildTimeRange(), List.of(api()), metrics, List.of(Facet.AUTHZ_PDP))
                );

                assertThat(result.metrics().getFirst().buckets()).satisfiesExactlyInAnyOrder(
                    bucket -> {
                        assertThat(bucket.key()).isEqualTo("default");
                        assertThat(bucket.measures().get(Measure.COUNT).longValue()).isEqualTo(4L);
                    },
                    bucket -> {
                        assertThat(bucket.key()).isEqualTo("pdp-b");
                        assertThat(bucket.measures().get(Measure.COUNT).longValue()).isEqualTo(2L);
                    }
                );
            }

            @Test
            void should_filter_decisions_on_the_pdp_that_evaluated_them() {
                var metrics = List.of(new MetricMeasuresQuery(Metric.AUTHZ_DECISIONS, Set.of(Measure.COUNT)));
                var pdp = new Filter(Filter.Name.AUTHZ_PDP, Filter.Operator.IN, List.of("pdp-b"));

                var result = cut.searchAuthzMeasures(QUERY_CONTEXT, new MeasuresQuery(buildTimeRange(), List.of(api(), pdp), metrics));

                assertThat(result.measures().getFirst().measures().get(Measure.COUNT).longValue()).isEqualTo(2L);
            }

            @Test
            void should_facet_decisions_on_a_keyword_field() {
                var metrics = List.of(new MetricMeasuresQuery(Metric.AUTHZ_DECISIONS, Set.of(Measure.COUNT)));

                var result = cut.searchAuthzFacets(
                    QUERY_CONTEXT,
                    new FacetsQuery(buildTimeRange(), List.of(api()), metrics, List.of(Facet.AUTHZ_ACTION))
                );

                assertThat(result.metrics()).hasSize(1);
                assertThat(result.metrics().getFirst().metric()).isEqualTo(Metric.AUTHZ_DECISIONS);
                assertThat(result.metrics().getFirst().buckets()).satisfiesExactlyInAnyOrder(
                    bucket -> {
                        assertThat(bucket.key()).isEqualTo("read");
                        assertThat(bucket.measures().get(Measure.COUNT).longValue()).isEqualTo(4L);
                    },
                    bucket -> {
                        assertThat(bucket.key()).isEqualTo("write");
                        assertThat(bucket.measures().get(Measure.COUNT).longValue()).isEqualTo(1L);
                    },
                    bucket -> {
                        assertThat(bucket.key()).isEqualTo("delete");
                        assertThat(bucket.measures().get(Measure.COUNT).longValue()).isEqualTo(1L);
                    }
                );
            }

            @Test
            void should_leave_out_a_facet_bucket_the_scoped_metric_never_counted() {
                var metrics = List.of(new MetricMeasuresQuery(Metric.AUTHZ_FORBIDS, Set.of(Measure.COUNT)));

                var result = cut.searchAuthzFacets(
                    QUERY_CONTEXT,
                    new FacetsQuery(buildTimeRange(), List.of(api()), metrics, List.of(Facet.AUTHZ_ACTION))
                );

                assertThat(result.metrics().getFirst().buckets()).satisfiesExactly(bucket -> {
                    assertThat(bucket.key()).isEqualTo("write");
                    assertThat(bucket.measures().get(Measure.COUNT).longValue()).isEqualTo(1L);
                });
            }

            private static Filter topListApi() {
                return new Filter(Filter.Name.API, Filter.Operator.IN, List.of(TOP_LIST_API));
            }

            private static MetricMeasuresQuery forbidsSorted(String order) {
                var sorts = order.isEmpty() ? List.<Sort>of() : List.of(new Sort(Measure.COUNT, Sort.Order.valueOf(order)));
                return new MetricMeasuresQuery(Metric.AUTHZ_FORBIDS, Set.of(Measure.COUNT), sorts);
            }

            @ParameterizedTest
            @ValueSource(strings = { "ASC", "DESC", "" })
            void should_limit_a_scoped_top_list_to_the_buckets_the_metric_counted(String order) {
                var result = cut.searchAuthzFacets(
                    QUERY_CONTEXT,
                    new FacetsQuery(buildTimeRange(), List.of(topListApi()), List.of(forbidsSorted(order)), List.of(Facet.AUTHZ_ACTION), 1)
                );

                assertThat(result.metrics().getFirst().buckets()).satisfiesExactly(bucket -> {
                    assertThat(bucket.key()).isEqualTo("write");
                    assertThat(bucket.measures().get(Measure.COUNT).longValue()).isEqualTo(1L);
                });
            }

            @ParameterizedTest
            @ValueSource(strings = { "ASC", "DESC", "" })
            void should_limit_a_scoped_time_series_facet_to_the_buckets_the_metric_counted(String order) {
                var result = cut.searchAuthzTimeSeries(
                    QUERY_CONTEXT,
                    new TimeSeriesQuery(
                        buildTimeRange(),
                        List.of(topListApi()),
                        Duration.ofDays(1).toMillis(),
                        List.of(forbidsSorted(order)),
                        List.of(Facet.AUTHZ_ACTION),
                        1,
                        null
                    )
                );

                var facetBuckets = result
                    .metrics()
                    .getFirst()
                    .buckets()
                    .stream()
                    .flatMap(bucket -> bucket.buckets().stream())
                    .toList();
                assertThat(facetBuckets).satisfiesExactly(bucket -> {
                    assertThat(bucket.key()).isEqualTo("write");
                    assertThat(bucket.measures().get(Measure.COUNT).longValue()).isEqualTo(1L);
                });
            }

            @Test
            void should_keep_a_facet_bucket_whose_scoped_measure_is_zero_and_drop_one_without_a_scoped_decision() {
                var metrics = List.of(new MetricMeasuresQuery(Metric.AUTHZ_EVAL_DURATION, Set.of(Measure.MIN)));

                var result = cut.searchAuthzFacets(
                    QUERY_CONTEXT,
                    new FacetsQuery(buildTimeRange(), List.of(topListApi()), metrics, List.of(Facet.AUTHZ_ACTION))
                );

                assertThat(result.metrics().getFirst().buckets()).satisfiesExactlyInAnyOrder(
                    bucket -> {
                        assertThat(bucket.key()).isEqualTo("read");
                        assertThat(bucket.measures().get(Measure.MIN).doubleValue()).isCloseTo(0.001, offset(1e-9));
                    },
                    bucket -> {
                        assertThat(bucket.key()).isEqualTo("write");
                        assertThat(bucket.measures().get(Measure.MIN).doubleValue()).isZero();
                    }
                );
            }

            @Test
            void should_leave_out_a_time_series_facet_bucket_the_scoped_metric_never_counted() {
                var metrics = List.of(new MetricMeasuresQuery(Metric.AUTHZ_FORBIDS, Set.of(Measure.COUNT)));

                var result = cut.searchAuthzTimeSeries(
                    QUERY_CONTEXT,
                    new TimeSeriesQuery(
                        buildTimeRange(),
                        List.of(api()),
                        Duration.ofHours(1).toMillis(),
                        metrics,
                        List.of(Facet.AUTHZ_ACTION),
                        null,
                        null
                    )
                );

                var facetBuckets = result
                    .metrics()
                    .getFirst()
                    .buckets()
                    .stream()
                    .flatMap(bucket -> bucket.buckets().stream())
                    .toList();
                assertThat(facetBuckets).satisfiesExactly(bucket -> {
                    assertThat(bucket.key()).isEqualTo("write");
                    assertThat(bucket.measures().get(Measure.COUNT).longValue()).isEqualTo(1L);
                });
            }

            @Test
            void should_bucket_decisions_over_time() {
                var metrics = List.of(new MetricMeasuresQuery(Metric.AUTHZ_DECISIONS, Set.of(Measure.COUNT)));

                var result = cut.searchAuthzTimeSeries(
                    QUERY_CONTEXT,
                    new TimeSeriesQuery(buildTimeRange(), List.of(api()), Duration.ofHours(1).toMillis(), metrics)
                );

                assertThat(result.metrics()).hasSize(1);
                assertThat(result.metrics().getFirst().metric()).isEqualTo(Metric.AUTHZ_DECISIONS);

                var buckets = result.metrics().getFirst().buckets();
                assertThat(buckets)
                    .isNotEmpty()
                    .allSatisfy(bucket -> assertThat(bucket.timestamp()).isNotNull());

                var counts = buckets
                    .stream()
                    .map(bucket -> bucket.measures().get(Measure.COUNT).longValue())
                    .toList();
                assertThat(counts.stream().mapToLong(Long::longValue).sum()).isEqualTo(6L);
                // The fixture spans three minutes, so it straddles at most one hourly boundary, and which side
                // each document falls on moves with the clock: TimeProvider backdates from Instant.now().
                assertThat(counts.stream().filter(count -> count > 0)).hasSizeBetween(1, 2);
            }
        }

        @Nested
        class HTTPMeasures {

            static MeasuresQuery buildQuery() {
                var timeRange = buildTimeRange();
                var metrics = List.of(
                    new MetricMeasuresQuery(Metric.HTTP_GATEWAY_RESPONSE_TIME, Set.of(Measure.AVG)),
                    new MetricMeasuresQuery(Metric.HTTP_ERROR_RATE, Set.of(Measure.PERCENTAGE))
                );

                var filter = new Filter(
                    Filter.Name.API,
                    Filter.Operator.IN,
                    List.of("4932fe31-6f36-424e-a29e-f2bfa22ad179", "ec125126-43fc-42ee-b4ff-3bb56b99c8b9")
                );

                return new MeasuresQuery(timeRange, List.of(filter), metrics);
            }

            @Test
            void should_return_http_measures() {
                var query = buildQuery();
                var result = cut.searchHTTPMeasures(QUERY_CONTEXT, query);

                assertThat(result).isNotNull();

                var measures = result.measures();
                assertThat(measures).hasSize(query.metrics().size());

                for (var measure : measures) {
                    assertThat(measure.measures().values()).hasSize(1);
                    assertThat(measure.measures().values().iterator().next()).satisfies(n -> assertThat(n.doubleValue()).isNotZero());
                }
            }
        }

        /**
         * The fixture holds 34 documents in the default HTTP scope: 3 GET, 17 DELETE, 12 POST and 2 PUT. The gateway
         * reports the method as its numeric code.
         */
        @Nested
        class HTTPMethodFilters {

            private static final MetricMeasuresQuery REQUESTS = new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT));

            @Test
            void should_count_the_requests_of_one_http_method() {
                var filter = new Filter(Filter.Name.HTTP_METHOD, Filter.Operator.EQ, "POST");

                var result = cut.searchHTTPMeasures(QUERY_CONTEXT, new MeasuresQuery(buildTimeRange(), List.of(filter), List.of(REQUESTS)));

                assertThat(result.measures().getFirst().measures().get(Measure.COUNT).longValue()).isEqualTo(12L);
            }

            @Test
            void should_count_the_requests_of_several_http_methods() {
                var filter = new Filter(Filter.Name.HTTP_METHOD, Filter.Operator.IN, List.of("GET", "PUT"));

                var result = cut.searchHTTPMeasures(QUERY_CONTEXT, new MeasuresQuery(buildTimeRange(), List.of(filter), List.of(REQUESTS)));

                assertThat(result.measures().getFirst().measures().get(Measure.COUNT).longValue()).isEqualTo(5L);
            }

            @Test
            void should_bucket_the_requests_by_http_method_name() {
                var query = new FacetsQuery(buildTimeRange(), List.of(), List.of(REQUESTS), List.of(Facet.HTTP_METHOD));

                var result = cut.searchHTTPFacets(QUERY_CONTEXT, query);

                assertThat(result.metrics().getFirst().buckets())
                    .extracting(bucket -> bucket.key(), bucket -> bucket.measures().get(Measure.COUNT).longValue())
                    .containsExactlyInAnyOrder(tuple("GET", 3L), tuple("DELETE", 17L), tuple("POST", 12L), tuple("PUT", 2L));
            }
        }

        @Nested
        class HTTPFacets {

            static FacetsQuery buildQuery() {
                var timeRange = buildTimeRange();
                var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)));

                var ranges = List.of(
                    new NumberRange(100, 199),
                    new NumberRange(200, 299),
                    new NumberRange(300, 399),
                    new NumberRange(400, 499),
                    new NumberRange(500, 599)
                );

                var filter = new Filter(
                    Filter.Name.API,
                    Filter.Operator.IN,
                    List.of("4932fe31-6f36-424e-a29e-f2bfa22ad179", "ec125126-43fc-42ee-b4ff-3bb56b99c8b9")
                );

                return new FacetsQuery(timeRange, List.of(filter), metrics, List.of(Facet.API, Facet.HTTP_STATUS), ranges);
            }

            @Test
            void should_return_http_facet_buckets_with_ranges() {
                var query = buildQuery();
                var result = cut.searchHTTPFacets(QUERY_CONTEXT, query);

                assertThat(result).isNotNull();

                assertThat(result.metrics()).hasSize(1);

                var metric = result.metrics().getFirst();

                assertThat(metric.metric()).isEqualTo(Metric.HTTP_REQUESTS);

                assertThat(metric.buckets()).hasSize(2);

                var firstBucket = metric.buckets().getFirst();

                assertThat(firstBucket.buckets()).satisfiesExactly(
                    bucket -> assertThat(bucket.key()).isEqualTo("100-199"),
                    bucket -> assertThat(bucket.key()).isEqualTo("200-299"),
                    bucket -> assertThat(bucket.key()).isEqualTo("300-399"),
                    bucket -> assertThat(bucket.key()).isEqualTo("400-499"),
                    bucket -> assertThat(bucket.key()).isEqualTo("500-599")
                );
            }
        }

        /** The fixture holds 22 documents on the HTTP entrypoints, two of them on {@code /tools/call}, reported as {@code path-info}. */
        @Nested
        class HTTPPathFilters {

            private static final MetricMeasuresQuery REQUESTS = new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT));

            @Test
            void should_count_the_requests_of_one_path() {
                var filter = new Filter(Filter.Name.HTTP_PATH, Filter.Operator.EQ, "/tools/call");

                var result = cut.searchHTTPMeasures(QUERY_CONTEXT, new MeasuresQuery(buildTimeRange(), List.of(filter), List.of(REQUESTS)));

                assertThat(result.measures().getFirst().measures().get(Measure.COUNT).longValue()).isEqualTo(2L);
            }

            @Test
            void should_bucket_the_requests_by_path() {
                var query = new FacetsQuery(buildTimeRange(), List.of(), List.of(REQUESTS), List.of(Facet.HTTP_PATH));

                var result = cut.searchHTTPFacets(QUERY_CONTEXT, query);

                assertThat(result.metrics().getFirst().buckets())
                    .extracting(bucket -> bucket.key(), bucket -> bucket.measures().get(Measure.COUNT).longValue())
                    .contains(tuple("/tools/call", 2L), tuple("/chat", 2L), tuple("/", 22L));
            }
        }

        @Nested
        class HTTPTimeSeries {

            static TimeSeriesQuery buildQuery() {
                var timeRange = buildTimeRange();
                var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)));
                var interval = Duration.ofHours(1).toMillis();
                var filter = new Filter(
                    Filter.Name.API,
                    Filter.Operator.IN,
                    List.of("f1608475-dd77-4603-a084-75dd775603e9", "4a6895d5-a1bc-4041-a895-d5a1bce041ae")
                );
                List<FacetName> facets = List.of(Facet.HTTP_STATUS_CODE_GROUP);
                return new TimeSeriesQuery(timeRange, List.of(filter), interval, metrics, facets);
            }

            @Test
            void should_return_http_time_series_buckets() {
                var query = buildQuery();
                var result = cut.searchHTTPTimeSeries(QUERY_CONTEXT, query);

                assertThat(result).isNotNull();

                assertThat(result.metrics()).hasSize(1);

                var timeSeriesBuckets = result.metrics().getFirst().buckets();
                assertThat(timeSeriesBuckets).isNotEmpty();

                var facetBuckets = timeSeriesBuckets.getFirst().buckets();
                assertThat(facetBuckets).isNotEmpty();
            }
        }

        /** The four connections of {@code kafka-api-001} in the fixture: two CONNECTED, one CONNECTION_ERROR, one DISCONNECTED. */
        @Nested
        class NativeMeasures {

            private static final String KAFKA_API = "kafka-api-001";

            @Test
            void should_count_the_connections_of_a_native_api() {
                var metrics = List.of(new MetricMeasuresQuery(Metric.NATIVE_CONNECTIONS_SUMMARY, Set.of(Measure.COUNT)));
                var filter = new Filter(Filter.Name.API, Filter.Operator.IN, List.of(KAFKA_API));

                var result = cut.searchNativeApiMeasures(QUERY_CONTEXT, new MeasuresQuery(buildTimeRange(), List.of(filter), metrics));

                assertThat(result.measures())
                    .singleElement()
                    .satisfies(metric -> {
                        assertThat(metric.metric()).isEqualTo(Metric.NATIVE_CONNECTIONS_SUMMARY);
                        assertThat(metric.measures().get(Measure.COUNT).longValue()).isEqualTo(4L);
                    });
            }

            /**
             * The fixture holds five native connection documents in the window (four of the Kafka API, one of the
             * entrypoint-scope API) next to dozens of HTTP requests: a query without a native API filter counts the
             * connections, not the requests, on measures as on the time-series the scope is shared with.
             */
            @Test
            void should_count_the_native_connections_only_without_an_api_filter() {
                var metrics = List.of(new MetricMeasuresQuery(Metric.NATIVE_CONNECTIONS_SUMMARY, Set.of(Measure.COUNT)));

                var measures = cut.searchNativeApiMeasures(QUERY_CONTEXT, new MeasuresQuery(buildTimeRange(), List.of(), metrics));
                var series = cut.searchNativeApiTimeSeries(
                    QUERY_CONTEXT,
                    new TimeSeriesQuery(buildTimeRange(), List.of(), Duration.ofDays(1).toMillis(), metrics)
                );

                assertThat(measures.measures().getFirst().measures().get(Measure.COUNT).longValue()).isEqualTo(5L);
                var total = series
                    .metrics()
                    .getFirst()
                    .buckets()
                    .stream()
                    .map(bucket -> bucket.measures().get(Measure.COUNT))
                    .filter(Objects::nonNull)
                    .mapToLong(Number::longValue)
                    .sum();
                assertThat(total).isEqualTo(5L);
            }

            @Test
            void should_count_only_the_connections_the_per_metric_filters_select() {
                var connected = new Filter(Filter.Name.NATIVE_CONNECTION_STATUS, Filter.Operator.EQ, "CONNECTED");
                var metrics = List.of(
                    new MetricMeasuresQuery(Metric.NATIVE_CONNECTIONS_SUMMARY, Set.of(Measure.COUNT), List.of(connected), List.of())
                );
                var filter = new Filter(Filter.Name.API, Filter.Operator.IN, List.of(KAFKA_API));

                var result = cut.searchNativeApiMeasures(QUERY_CONTEXT, new MeasuresQuery(buildTimeRange(), List.of(filter), metrics));

                assertThat(result.measures().getFirst().measures().get(Measure.COUNT).longValue()).isEqualTo(2L);
            }
        }

        /**
         * The operation document of the native Kafka API in the event-metrics fixture: five requests received, four of
         * them forwarded to the broker with 8 ms of gateway-request time in all, and no broker answer yet. The average
         * divides by the forwarded requests, the counter sampled with the duration.
         */
        @Nested
        class NativeOperationDurations {

            @Test
            void should_average_an_operation_duration_over_its_samples_and_read_0_without_any() {
                var metrics = List.of(
                    new MetricMeasuresQuery(Metric.NATIVE_OPERATION_GATEWAY_REQUEST_DURATION, Set.of(Measure.AVG)),
                    new MetricMeasuresQuery(Metric.NATIVE_OPERATION_BROKER_DURATION, Set.of(Measure.AVG))
                );
                var filter = new Filter(Filter.Name.API, Filter.Operator.IN, List.of(NATIVE_API_ID));

                var result = cut.searchEventMetricsMeasures(QUERY_CONTEXT, new MeasuresQuery(buildTimeRange(), List.of(filter), metrics));

                assertThat(result.measures())
                    .extracting(metric -> metric.metric(), metric -> metric.measures().get(Measure.AVG).doubleValue())
                    .containsExactlyInAnyOrder(
                        tuple(Metric.NATIVE_OPERATION_GATEWAY_REQUEST_DURATION, 2.0),
                        tuple(Metric.NATIVE_OPERATION_BROKER_DURATION, 0.0)
                    );
            }
        }

        @Nested
        class NativeTimeSeries {

            static TimeSeriesQuery buildQuery() {
                var timeRange = buildTimeRange();
                var metrics = List.of(new MetricMeasuresQuery(Metric.NATIVE_CONNECTIONS_SUMMARY, Set.of(Measure.COUNT)));
                var interval = Duration.ofHours(1).toMillis();
                var filter = new Filter(Filter.Name.API, Filter.Operator.IN, List.of("kafka-api-001"));
                List<FacetName> facets = List.of(Facet.NATIVE_CONNECTION_STATUS);
                return new TimeSeriesQuery(timeRange, List.of(filter), interval, metrics, facets);
            }

            @Test
            void should_return_native_connection_time_series_buckets_stacked_by_status() {
                var query = buildQuery();
                var result = cut.searchNativeApiTimeSeries(QUERY_CONTEXT, query);

                assertThat(result).isNotNull();
                assertThat(result.metrics()).hasSize(1);

                var timeSeriesBuckets = result.metrics().getFirst().buckets();
                assertThat(timeSeriesBuckets).isNotEmpty();

                // The date_histogram spans the whole window (empty hours included). Flatten the per-status
                // (NATIVE_CONNECTION_STATUS) facet buckets and assert the stacking contract: a known status
                // is keyed and counted (the fixtures seed CONNECTED connections for this API).
                var statusBuckets = timeSeriesBuckets
                    .stream()
                    .filter(bucket -> bucket.buckets() != null)
                    .flatMap(bucket -> bucket.buckets().stream())
                    .toList();
                assertThat(statusBuckets).isNotEmpty();
                assertThat(statusBuckets).anySatisfy(facetBucket -> {
                    assertThat(facetBucket.key()).isEqualTo("CONNECTED");
                    assertThat(facetBucket.measures().get(Measure.COUNT).longValue()).isPositive();
                });
            }

            @Test
            void should_return_native_connection_time_series_total_count_without_a_facet() {
                // No facet: the per-bucket sub-agg is a plain COUNT under the date_histogram (adaptMeasures),
                // not a terms stack. This exercises the no-facet branch round-tripping through
                // TimeSeriesResponseAdapter — the buckets carry measures directly (ofMeasures), not buckets.
                var timeRange = buildTimeRange();
                var metrics = List.of(new MetricMeasuresQuery(Metric.NATIVE_CONNECTIONS_SUMMARY, Set.of(Measure.COUNT)));
                var filter = new Filter(Filter.Name.API, Filter.Operator.IN, List.of("kafka-api-001"));
                var query = new TimeSeriesQuery(timeRange, List.of(filter), Duration.ofHours(1).toMillis(), metrics);

                var result = cut.searchNativeApiTimeSeries(QUERY_CONTEXT, query);

                assertThat(result).isNotNull();
                assertThat(result.metrics()).hasSize(1);

                var timeSeriesBuckets = result.metrics().getFirst().buckets();
                assertThat(timeSeriesBuckets).isNotEmpty();
                // COUNT sits on the time buckets themselves (no facet sub-buckets); the fixtures seed
                // connections for this API so the total across the window is positive.
                assertThat(timeSeriesBuckets).allSatisfy(bucket -> assertThat(bucket.buckets()).isNull());
                var total = timeSeriesBuckets
                    .stream()
                    .map(bucket -> bucket.measures().get(Measure.COUNT))
                    .filter(Objects::nonNull)
                    .mapToLong(Number::longValue)
                    .sum();
                assertThat(total).isPositive();
            }
        }

        @Nested
        class MessageMeasures {

            /** The API the message fixture attributes almost every document to. */
            static final String MESSAGE_API = "f1608475-dd77-4603-a084-75dd775603e9";

            /** The second API of the fixture, carrying the two {@code publish} documents. */
            static final String PUBLISH_API = "4a6895d5-a1bc-4041-a895-d5a1bce041ae";

            /** Sum of {@code count-increment} over the fixture's 24 message documents for those APIs. */
            static final long MESSAGES_IN_FULL_WINDOW = 410L;

            static long messagesOf(MeasuresResult result) {
                return result
                    .measures()
                    .stream()
                    .filter(measure -> measure.metric() == Metric.MESSAGES)
                    .findFirst()
                    .orElseThrow()
                    .measures()
                    .get(Measure.COUNT)
                    .longValue();
            }

            static MeasuresQuery buildQuery() {
                var timeRange = buildTimeRange();
                var metrics = List.of(
                    new MetricMeasuresQuery(Metric.MESSAGE_GATEWAY_LATENCY, Set.of(Measure.AVG)),
                    new MetricMeasuresQuery(Metric.MESSAGES, Set.of(Measure.COUNT))
                );

                var filter = new Filter(
                    Filter.Name.API,
                    Filter.Operator.IN,
                    List.of("4a6895d5-a1bc-4041-a895-d5a1bce041ae", "f1608475-dd77-4603-a084-75dd775603e9")
                );

                return new MeasuresQuery(timeRange, List.of(filter), metrics);
            }

            /**
             * The fixture's 24 message documents for these two APIs carry a {@code count-increment} of
             * 410 in total, and {@code MESSAGES}/{@code COUNT} sums that field.
             *
             * <p>Asserted as a number rather than as "not negative": the earlier form could not see
             * magnitude at all — zero is not negative either — so it passed whether the query matched
             * every document, a handful, or none. That is exactly the blindness this change needed the
             * test not to have, since it alters which documents are matched.
             */
            @Test
            void should_return_message_measures() {
                var query = buildQuery();
                var result = cut.searchMessageMeasures(QUERY_CONTEXT, query);

                assertThat(result).isNotNull();

                var measures = result.measures();
                assertThat(measures).hasSize(query.metrics().size());

                var messages = measures
                    .stream()
                    .filter(m -> m.metric() == Metric.MESSAGES)
                    .findFirst()
                    .orElseThrow();
                assertThat(messages.measures().get(Measure.COUNT).longValue()).isEqualTo(MESSAGES_IN_FULL_WINDOW);
            }

            /**
             * The join and the direct path agree over the whole window — which is the claim this change
             * rests on, and which could not be made before: the fixture pointed only 2 of its 9 message
             * {@code request-id}s at a connection document, so the joined path matched almost nothing
             * and the two paths were indistinguishable whichever was broken.
             *
             * <p>Adding an {@code ENTRYPOINT} condition forces the join back on — the entrypoint lives
             * only on the connection document — while selecting every connection the fixture holds for
             * these APIs, so the selected message set is unchanged and only the path differs.
             */
            @Test
            void should_return_the_same_total_whether_or_not_the_join_runs() {
                var metrics = List.of(new MetricMeasuresQuery(Metric.MESSAGES, Set.of(Measure.COUNT)));
                var api = new Filter(Filter.Name.API, Filter.Operator.IN, List.of(MESSAGE_API, PUBLISH_API));
                var everyEntrypoint = new Filter(
                    Filter.Name.ENTRYPOINT,
                    Filter.Operator.IN,
                    List.of("http-post", "http-get", "websocket", "sse")
                );

                var direct = cut.searchMessageMeasures(QUERY_CONTEXT, new MeasuresQuery(buildTimeRange(), List.of(api), metrics));
                var joined = cut.searchMessageMeasures(
                    QUERY_CONTEXT,
                    new MeasuresQuery(buildTimeRange(), List.of(api, everyEntrypoint), metrics)
                );

                assertThat(messagesOf(direct)).isEqualTo(MESSAGES_IN_FULL_WINDOW);
                assertThat(messagesOf(joined)).isEqualTo(MESSAGES_IN_FULL_WINDOW);
            }

            /**
             * Pins the one behaviour this change does alter, which is not a filter restatement.
             *
             * <p>The join applied the query's time range to the <em>connection</em> document as well
             * ({@code FilterAdapter#adaptForMessageConnexion} opens with it). Connection
             * {@code 5fc3b3e5} opens at 06:54:30 and carries three messages at 06:55:39, 06:56:44 and
             * 06:57:44 worth 31 messages between them. Queried from 06:55:00 the connection falls
             * outside the window while its messages do not: the join dropped all 31, the direct path
             * keeps them.
             *
             * <p>A stream opened before the window and still running is the normal case for SSE,
             * WebSocket and {@code http-get} against a short dashboard window, so this is the
             * difference operators will actually see. Adding the entrypoint condition restores the
             * join, and with it the old number — which is also why a board can look inconsistent:
             * adding a connection-side filter lowers the count for a reason unrelated to that filter.
             */
            @Test
            void should_count_messages_whose_connection_opened_before_the_window() {
                var from = NOW.plus(Duration.ofHours(6)).plus(Duration.ofMinutes(55));
                var window = new io.gravitee.repository.analytics.engine.api.query.TimeRange(from, TOMORROW);
                var metrics = List.of(new MetricMeasuresQuery(Metric.MESSAGES, Set.of(Measure.COUNT)));
                var api = new Filter(Filter.Name.API, Filter.Operator.IN, List.of(MESSAGE_API, PUBLISH_API));
                var everyEntrypoint = new Filter(
                    Filter.Name.ENTRYPOINT,
                    Filter.Operator.IN,
                    List.of("http-post", "http-get", "websocket", "sse")
                );

                var direct = cut.searchMessageMeasures(QUERY_CONTEXT, new MeasuresQuery(window, List.of(api), metrics));
                var joined = cut.searchMessageMeasures(QUERY_CONTEXT, new MeasuresQuery(window, List.of(api, everyEntrypoint), metrics));

                assertThat(messagesOf(direct)).isEqualTo(405L);
                assertThat(messagesOf(joined)).isEqualTo(374L);
            }
        }

        /**
         * The path the stamped documents unlock, and the one case the rest of this class cannot reach:
         * every other message fixture predates the connection dimensions, so every other case joins.
         *
         * <p>The fixture holds four stamped documents on {@code stamped-api-001}, late in the day, two
         * legs each: 20 messages on the gold plan, 10 on silver. A plan filter on them is answerable
         * only from the message documents themselves — there is no connection document behind them at
         * all, so a query that still joined would return nothing.
         */
        @Nested
        class MessageDirectPath {

            private static final String STAMPED_API = "stamped-api-001";

            private static MeasuresQuery plannedQuery(io.gravitee.repository.analytics.engine.api.query.TimeRange window, String plan) {
                var metrics = List.of(new MetricMeasuresQuery(Metric.MESSAGES, Set.of(Measure.COUNT)));
                var filters = List.of(
                    new Filter(Filter.Name.API, Filter.Operator.IN, List.of(STAMPED_API)),
                    new Filter(Filter.Name.PLAN, Filter.Operator.IN, List.of(plan))
                );
                return new MeasuresQuery(window, filters, metrics);
            }

            /** A window holding only stamped documents: the plan is read straight off the messages. */
            @Test
            void should_filter_on_a_plan_without_the_connection_join() {
                var from = NOW.plus(Duration.ofHours(8));
                var window = new io.gravitee.repository.analytics.engine.api.query.TimeRange(from, TOMORROW);

                var gold = cut.searchMessageMeasures(QUERY_CONTEXT, plannedQuery(window, "stamped-plan-gold"));
                var silver = cut.searchMessageMeasures(QUERY_CONTEXT, plannedQuery(window, "stamped-plan-silver"));

                assertThat(MessageMeasures.messagesOf(gold)).isEqualTo(20L);
                assertThat(MessageMeasures.messagesOf(silver)).isEqualTo(10L);
            }

            /**
             * The same filter over a window that reaches back into the unstamped documents. The
             * watermark keeps that window on the join, and the join finds no connection document for
             * this API — so the honest answer there is zero, not a number built from half the data.
             *
             * <p>That is the whole point of the gate: the two paths do not agree on data written
             * before the dimensions existed, so the choice between them cannot be left to chance.
             */
            @Test
            void should_keep_the_join_for_a_window_reaching_back_before_the_dimensions_existed() {
                var gold = cut.searchMessageMeasures(QUERY_CONTEXT, plannedQuery(buildTimeRange(), "stamped-plan-gold"));

                assertThat(MessageMeasures.messagesOf(gold)).isZero();
            }
        }

        /**
         * {@code searchMessageFacets} had no call site anywhere in the repository, so the skip added by
         * this change was never executed under test. The expected splits come from the fixture: 308
         * subscribe against 102 publish, and a perfect 205/205 across the two legs — the gateway writes
         * one document per leg, which is why an unscoped message count reads double.
         */
        @Nested
        class MessageFacets {

            private static FacetsQuery query(Facet facet, List<Filter> filters) {
                return new FacetsQuery(
                    buildTimeRange(),
                    filters,
                    List.of(new MetricMeasuresQuery(Metric.MESSAGES, Set.of(Measure.COUNT))),
                    List.of(facet)
                );
            }

            private static Filter api() {
                return new Filter(Filter.Name.API, Filter.Operator.IN, List.of(MessageMeasures.MESSAGE_API, MessageMeasures.PUBLISH_API));
            }

            @Test
            void should_split_messages_by_operation() {
                var result = cut.searchMessageFacets(QUERY_CONTEXT, query(Facet.MESSAGE_OPERATION_TYPE, List.of(api())));

                assertThat(result.metrics()).hasSize(1);
                assertThat(result.metrics().getFirst().buckets())
                    .extracting(bucket -> bucket.key(), bucket -> bucket.measures().get(Measure.COUNT).longValue())
                    .containsExactlyInAnyOrder(tuple("subscribe", 308L), tuple("publish", 102L));
            }

            @Test
            void should_split_messages_by_leg() {
                var result = cut.searchMessageFacets(QUERY_CONTEXT, query(Facet.MESSAGE_CONNECTOR_TYPE, List.of(api())));

                assertThat(result.metrics().getFirst().buckets())
                    .extracting(bucket -> bucket.key(), bucket -> bucket.measures().get(Measure.COUNT).longValue())
                    .containsExactlyInAnyOrder(tuple("entrypoint", 205L), tuple("endpoint", 205L));
            }

            /** Same selection through the joined path, so the skip cannot quietly change a breakdown. */
            @Test
            void should_split_the_same_way_when_the_join_runs() {
                var everyEntrypoint = new Filter(
                    Filter.Name.ENTRYPOINT,
                    Filter.Operator.IN,
                    List.of("http-post", "http-get", "websocket", "sse")
                );

                var result = cut.searchMessageFacets(QUERY_CONTEXT, query(Facet.MESSAGE_OPERATION_TYPE, List.of(api(), everyEntrypoint)));

                assertThat(result.metrics().getFirst().buckets())
                    .extracting(bucket -> bucket.key(), bucket -> bucket.measures().get(Measure.COUNT).longValue())
                    .containsExactlyInAnyOrder(tuple("subscribe", 308L), tuple("publish", 102L));
            }

            /**
             * Only the subscribe messages carry a gateway latency. Ranked by its average, the publish bucket would read no
             * value, which Elasticsearch ranks first: the ranked buckets are the ones carrying a latency, on the direct
             * and on the joined path alike.
             */
            @ParameterizedTest
            @ValueSource(booleans = { false, true })
            void should_rank_the_operations_by_an_average_over_the_messages_carrying_a_latency(boolean joined) {
                var everyEntrypoint = new Filter(
                    Filter.Name.ENTRYPOINT,
                    Filter.Operator.IN,
                    List.of("http-post", "http-get", "websocket", "sse")
                );
                var latency = new MetricMeasuresQuery(
                    Metric.MESSAGE_GATEWAY_LATENCY,
                    Set.of(Measure.AVG),
                    List.of(new MetricMeasuresQuery.Sort(Measure.AVG, MetricMeasuresQuery.Sort.Order.DESC))
                );
                var filters = joined ? List.of(api(), everyEntrypoint) : List.of(api());

                var result = cut.searchMessageFacets(
                    QUERY_CONTEXT,
                    new FacetsQuery(buildTimeRange(), filters, List.of(latency), List.of(Facet.MESSAGE_OPERATION_TYPE), 1)
                );

                assertThat(result.metrics().getFirst().buckets())
                    .extracting(bucket -> bucket.key(), bucket -> bucket.measures().get(Measure.AVG).doubleValue())
                    .containsExactly(tuple("subscribe", 5.0));
            }
        }

        /**
         * {@code searchMessageTimeSeries} had no call site either. The buckets span the window with
         * empty intervals included, so the contract asserted here is the total across them, which must
         * match what the measures query reports for the same window.
         */
        @Nested
        class MessageTimeSeries {

            @Test
            void should_bucket_messages_over_time_and_total_the_full_window() {
                var api = new Filter(
                    Filter.Name.API,
                    Filter.Operator.IN,
                    List.of(MessageMeasures.MESSAGE_API, MessageMeasures.PUBLISH_API)
                );
                var query = new TimeSeriesQuery(
                    buildTimeRange(),
                    List.of(api),
                    Duration.ofHours(1).toMillis(),
                    List.of(new MetricMeasuresQuery(Metric.MESSAGES, Set.of(Measure.COUNT))),
                    List.of()
                );

                var result = cut.searchMessageTimeSeries(QUERY_CONTEXT, query);

                assertThat(result.metrics()).hasSize(1);
                var buckets = result.metrics().getFirst().buckets();
                assertThat(buckets).isNotEmpty();

                var total = buckets
                    .stream()
                    .map(bucket -> bucket.measures().get(Measure.COUNT))
                    .filter(Objects::nonNull)
                    .mapToLong(Number::longValue)
                    .sum();

                assertThat(total).isEqualTo(MessageMeasures.MESSAGES_IN_FULL_WINDOW);
            }

            /** Only the subscribe messages carry a gateway latency: the operations ranked in each interval carry one. */
            @ParameterizedTest
            @ValueSource(booleans = { false, true })
            void should_break_the_latency_down_by_operation_over_the_messages_carrying_one(boolean joined) {
                var api = new Filter(
                    Filter.Name.API,
                    Filter.Operator.IN,
                    List.of(MessageMeasures.MESSAGE_API, MessageMeasures.PUBLISH_API)
                );
                var everyEntrypoint = new Filter(
                    Filter.Name.ENTRYPOINT,
                    Filter.Operator.IN,
                    List.of("http-post", "http-get", "websocket", "sse")
                );
                var latency = new MetricMeasuresQuery(
                    Metric.MESSAGE_GATEWAY_LATENCY,
                    Set.of(Measure.AVG),
                    List.of(new MetricMeasuresQuery.Sort(Measure.AVG, MetricMeasuresQuery.Sort.Order.DESC))
                );
                var query = new TimeSeriesQuery(
                    buildTimeRange(),
                    joined ? List.of(api, everyEntrypoint) : List.of(api),
                    Duration.ofHours(1).toMillis(),
                    List.of(latency),
                    List.of(Facet.MESSAGE_OPERATION_TYPE),
                    1,
                    List.of()
                );

                var result = cut.searchMessageTimeSeries(QUERY_CONTEXT, query);

                var keys = result
                    .metrics()
                    .getFirst()
                    .buckets()
                    .stream()
                    .flatMap(bucket -> bucket.buckets() == null ? Stream.empty() : bucket.buckets().stream())
                    .map(bucket -> bucket.key())
                    .distinct()
                    .toList();
                assertThat(keys).containsExactly("subscribe");
            }
        }

        @Nested
        class HTTPMeasuresWithMissingEntrypointId {

            private static final String API_WITHOUT_ENTRYPOINT = "b7e3f1a2-8c4d-4f9e-a3f1-a28c4d4f9e7b";

            @Test
            void should_include_documents_with_missing_entrypoint_id_in_http_measures() {
                var timeRange = buildTimeRange();
                var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)));

                var filter = new Filter(Filter.Name.API, Filter.Operator.IN, List.of(API_WITHOUT_ENTRYPOINT));

                var query = new MeasuresQuery(timeRange, List.of(filter), metrics);
                var result = cut.searchHTTPMeasures(QUERY_CONTEXT, query);

                assertThat(result).isNotNull();
                assertThat(result.measures()).hasSize(1);

                var measure = result.measures().getFirst();
                assertThat(measure.metric()).isEqualTo(Metric.HTTP_REQUESTS);
                assertThat(measure.measures()).containsKey(Measure.COUNT);
                assertThat(measure.measures().get(Measure.COUNT).longValue()).isEqualTo(1L);
            }
        }

        /**
         * The scope decisions proven on documents rather than on the query body: an API exposed over the two
         * promoted entrypoints is counted by the default HTTP scope, while the same API's agent-to-agent
         * traffic (deliberately deferred) and its sse subscription stay out of it.
         */
        @Nested
        class PromotedEntrypoints {

            private static final String PROMOTED_API = "promoted-entrypoints-api-001";

            private long countWith(Filter... filters) {
                var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)));
                var result = cut.searchHTTPMeasures(QUERY_CONTEXT, new MeasuresQuery(buildTimeRange(), List.of(filters), metrics));

                return result.measures().getFirst().measures().get(Measure.COUNT).longValue();
            }

            private static Filter api() {
                return new Filter(Filter.Name.API, Filter.Operator.IN, List.of(PROMOTED_API));
            }

            @Test
            void should_count_the_promoted_entrypoints_only() {
                // mcp, mcp-studio and agent-to-agent; the sse document of the same API is left out.
                assertThat(countWith(api())).isEqualTo(3L);
            }

            @Test
            void should_still_honour_an_explicit_filter_on_a_promoted_entrypoint() {
                var entrypoint = new Filter(Filter.Name.ENTRYPOINT, Filter.Operator.IN, List.of("mcp-studio"));

                assertThat(countWith(api(), entrypoint)).isEqualTo(1L);
            }
        }

        @Nested
        class LLM {

            private static final String LLM_API_ID = "llm-api-001";

            @Test
            void should_return_llm_total_token_sum_and_request_count() {
                var timeRange = buildTimeRange();
                var metrics = List.of(new MetricMeasuresQuery(Metric.LLM_PROMPT_TOTAL_TOKEN, Set.of(Measure.SUM, Measure.COUNT)));

                var filter = new Filter(Filter.Name.API, Filter.Operator.IN, List.of(LLM_API_ID));

                var query = new MeasuresQuery(timeRange, List.of(filter), metrics);
                var result = cut.searchHTTPMeasures(QUERY_CONTEXT, query);

                assertThat(result).isNotNull();
                assertThat(result.measures()).hasSize(1);

                var measure = result.measures().getFirst();
                assertThat(measure.metric()).isEqualTo(Metric.LLM_PROMPT_TOTAL_TOKEN);
                assertThat(measure.measures().get(Measure.SUM).doubleValue()).isCloseTo(950.0, offset(0.01));
                assertThat(measure.measures().get(Measure.COUNT).longValue()).isEqualTo(3L);
            }

            @Test
            void should_return_llm_total_token_average() {
                var timeRange = buildTimeRange();
                var metrics = List.of(new MetricMeasuresQuery(Metric.LLM_PROMPT_TOTAL_TOKEN, Set.of(Measure.AVG)));

                var filter = new Filter(Filter.Name.API, Filter.Operator.IN, List.of(LLM_API_ID));

                var query = new MeasuresQuery(timeRange, List.of(filter), metrics);
                var result = cut.searchHTTPMeasures(QUERY_CONTEXT, query);

                assertThat(result).isNotNull();
                assertThat(result.measures()).hasSize(1);

                var measure = result.measures().getFirst();
                assertThat(measure.metric()).isEqualTo(Metric.LLM_PROMPT_TOTAL_TOKEN);
                assertThat(measure.measures()).containsKey(Measure.AVG);
                assertThat(measure.measures().get(Measure.AVG).doubleValue()).isCloseTo(316.67, offset(0.1));
            }

            @Test
            void should_return_llm_total_token_cost_sum_and_request_count() {
                var timeRange = buildTimeRange();
                var metrics = List.of(new MetricMeasuresQuery(Metric.LLM_PROMPT_TOKEN_TOTAL_COST, Set.of(Measure.SUM, Measure.COUNT)));

                var filter = new Filter(Filter.Name.API, Filter.Operator.IN, List.of(LLM_API_ID));

                var query = new MeasuresQuery(timeRange, List.of(filter), metrics);
                var result = cut.searchHTTPMeasures(QUERY_CONTEXT, query);

                assertThat(result).isNotNull();
                assertThat(result.measures()).hasSize(1);

                var measure = result.measures().getFirst();
                assertThat(measure.metric()).isEqualTo(Metric.LLM_PROMPT_TOKEN_TOTAL_COST);
                assertThat(measure.measures().get(Measure.SUM).doubleValue()).isCloseTo(0.0095, offset(0.0001));
                assertThat(measure.measures().get(Measure.COUNT).longValue()).isEqualTo(3L);
            }

            @Test
            void should_return_llm_total_token_cost_average() {
                var timeRange = buildTimeRange();
                var metrics = List.of(new MetricMeasuresQuery(Metric.LLM_PROMPT_TOKEN_TOTAL_COST, Set.of(Measure.AVG)));

                var filter = new Filter(Filter.Name.API, Filter.Operator.IN, List.of(LLM_API_ID));

                var query = new MeasuresQuery(timeRange, List.of(filter), metrics);
                var result = cut.searchHTTPMeasures(QUERY_CONTEXT, query);

                assertThat(result).isNotNull();
                assertThat(result.measures()).hasSize(1);

                var measure = result.measures().getFirst();
                assertThat(measure.metric()).isEqualTo(Metric.LLM_PROMPT_TOKEN_TOTAL_COST);
                assertThat(measure.measures()).containsKey(Measure.AVG);
                assertThat(measure.measures().get(Measure.AVG).doubleValue()).isCloseTo(0.00317, offset(0.00001));
            }

            @Test
            void should_return_all_llm_measures_in_single_query() {
                var timeRange = buildTimeRange();
                var metrics = List.of(
                    new MetricMeasuresQuery(Metric.LLM_PROMPT_TOTAL_TOKEN, Set.of(Measure.SUM, Measure.AVG)),
                    new MetricMeasuresQuery(Metric.LLM_PROMPT_TOKEN_TOTAL_COST, Set.of(Measure.SUM, Measure.AVG))
                );

                var filter = new Filter(Filter.Name.API, Filter.Operator.IN, List.of(LLM_API_ID));

                var query = new MeasuresQuery(timeRange, List.of(filter), metrics);
                var result = cut.searchHTTPMeasures(QUERY_CONTEXT, query);

                assertThat(result).isNotNull();
                assertThat(result.measures()).hasSize(2);

                var tokenMeasure = result
                    .measures()
                    .stream()
                    .filter(m -> m.metric() == Metric.LLM_PROMPT_TOTAL_TOKEN)
                    .findFirst()
                    .orElseThrow();
                assertThat(tokenMeasure.measures()).containsKeys(Measure.SUM, Measure.AVG);
                assertThat(tokenMeasure.measures().get(Measure.SUM).doubleValue()).isCloseTo(950.0, offset(0.01));
                assertThat(tokenMeasure.measures().get(Measure.AVG).doubleValue()).isCloseTo(316.67, offset(0.1));

                var costMeasure = result
                    .measures()
                    .stream()
                    .filter(m -> m.metric() == Metric.LLM_PROMPT_TOKEN_TOTAL_COST)
                    .findFirst()
                    .orElseThrow();
                assertThat(costMeasure.measures()).containsKeys(Measure.SUM, Measure.AVG);
                assertThat(costMeasure.measures().get(Measure.SUM).doubleValue()).isCloseTo(0.0095, offset(0.0001));
                assertThat(costMeasure.measures().get(Measure.AVG).doubleValue()).isCloseTo(0.00317, offset(0.00001));
            }
        }

        @Nested
        class MCP {

            private static final String MCP_API_ID = "mcp-api-001";

            @Test
            void should_return_http_request_count_for_mcp_api() {
                var timeRange = buildTimeRange();
                var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)));
                var filter = new Filter(Filter.Name.API, Filter.Operator.IN, List.of(MCP_API_ID));

                var query = new MeasuresQuery(timeRange, List.of(filter), metrics);
                var result = cut.searchHTTPMeasures(QUERY_CONTEXT, query);

                assertThat(result).isNotNull();
                assertThat(result.measures()).hasSize(1);

                var measure = result.measures().getFirst();
                assertThat(measure.metric()).isEqualTo(Metric.HTTP_REQUESTS);
                assertThat(measure.measures()).containsKey(Measure.COUNT);
                assertThat(measure.measures().get(Measure.COUNT).doubleValue()).isEqualTo(5.0);
            }

            @Test
            void should_return_http_gateway_response_time_avg_for_mcp_api() {
                var timeRange = buildTimeRange();
                var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_GATEWAY_RESPONSE_TIME, Set.of(Measure.AVG)));
                var filter = new Filter(Filter.Name.API, Filter.Operator.IN, List.of(MCP_API_ID));

                var query = new MeasuresQuery(timeRange, List.of(filter), metrics);
                var result = cut.searchHTTPMeasures(QUERY_CONTEXT, query);

                assertThat(result).isNotNull();
                assertThat(result.measures()).hasSize(1);

                var measure = result.measures().getFirst();
                assertThat(measure.metric()).isEqualTo(Metric.HTTP_GATEWAY_RESPONSE_TIME);
                assertThat(measure.measures()).containsKey(Measure.AVG);
                assertThat(measure.measures().get(Measure.AVG).doubleValue()).isCloseTo(88.0, offset(0.01));
            }

            @Test
            void should_return_facets_by_mcp_proxy_method() {
                var timeRange = buildTimeRange();
                var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)));
                var filter = new Filter(Filter.Name.API, Filter.Operator.IN, List.of(MCP_API_ID));
                var query = new FacetsQuery(timeRange, List.of(filter), metrics, List.of(Facet.MCP_PROXY_METHOD));

                var result = cut.searchHTTPFacets(QUERY_CONTEXT, query);

                assertThat(result).isNotNull();
                assertThat(result.metrics()).hasSize(1);

                var metric = result.metrics().getFirst();
                assertThat(metric.metric()).isEqualTo(Metric.HTTP_REQUESTS);
                assertThat(metric.buckets()).isNotEmpty();

                var methodBuckets = metric.buckets();
                assertThat(methodBuckets.stream().map(FacetBucketResult::key).toList()).containsExactlyInAnyOrder(
                    "initialize",
                    "tools/call",
                    "resources/read",
                    "prompts/get"
                );

                var toolsCallBucket = methodBuckets
                    .stream()
                    .filter(b -> "tools/call".equals(b.key()))
                    .findFirst()
                    .orElseThrow();
                assertThat(toolsCallBucket.measures()).containsKey(Measure.COUNT);
                assertThat(toolsCallBucket.measures().get(Measure.COUNT).doubleValue()).isEqualTo(2.0);
            }

            @Test
            void should_return_facets_by_mcp_proxy_tool() {
                var timeRange = buildTimeRange();
                var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)));
                var filter = new Filter(Filter.Name.API, Filter.Operator.IN, List.of(MCP_API_ID));
                var query = new FacetsQuery(timeRange, List.of(filter), metrics, List.of(Facet.MCP_PROXY_TOOL));

                var result = cut.searchHTTPFacets(QUERY_CONTEXT, query);

                assertThat(result).isNotNull();
                assertThat(result.metrics()).hasSize(1);

                var metric = result.metrics().getFirst();
                assertThat(metric.metric()).isEqualTo(Metric.HTTP_REQUESTS);
                assertThat(metric.buckets()).isNotEmpty();

                var toolBuckets = metric.buckets();
                assertThat(toolBuckets.stream().map(FacetBucketResult::key).toList()).containsExactlyInAnyOrder("search", "fetch");
            }

            @Test
            void should_filter_by_mcp_proxy_method() {
                var timeRange = buildTimeRange();
                var metrics = List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT)));
                var filters = List.of(
                    new Filter(Filter.Name.API, Filter.Operator.IN, List.of(MCP_API_ID)),
                    new Filter(Filter.Name.MCP_PROXY_METHOD, Filter.Operator.EQ, "tools/call")
                );

                var query = new MeasuresQuery(timeRange, filters, metrics);
                var result = cut.searchHTTPMeasures(QUERY_CONTEXT, query);

                assertThat(result).isNotNull();
                assertThat(result.measures()).hasSize(1);

                var measure = result.measures().getFirst();
                assertThat(measure.metric()).isEqualTo(Metric.HTTP_REQUESTS);
                assertThat(measure.measures()).containsKey(Measure.COUNT);
                assertThat(measure.measures().get(Measure.COUNT).doubleValue()).isEqualTo(2.0);
            }
        }
    }
}
