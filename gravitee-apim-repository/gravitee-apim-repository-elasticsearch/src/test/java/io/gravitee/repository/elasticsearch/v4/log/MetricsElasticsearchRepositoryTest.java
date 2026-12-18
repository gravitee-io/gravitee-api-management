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
package io.gravitee.repository.elasticsearch.v4.log;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.gravitee.common.http.HttpMethod;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.repository.common.query.QueryContext;
import io.gravitee.repository.elasticsearch.AbstractElasticsearchRepositoryTest;
import io.gravitee.repository.elasticsearch.TimeProvider;
import io.gravitee.repository.elasticsearch.configuration.RepositoryConfiguration;
import io.gravitee.repository.log.v4.model.LogResponse;
import io.gravitee.repository.log.v4.model.connection.Metrics;
import io.gravitee.repository.log.v4.model.connection.MetricsQuery;
import io.gravitee.repository.log.v4.model.connection.MetricsQuery.Filter;
import io.gravitee.repository.log.v4.model.message.MessageMetrics;
import io.gravitee.repository.log.v4.model.message.MessageMetricsQuery;
import jakarta.annotation.PostConstruct;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.ReflectionTestUtils;

public class MetricsElasticsearchRepositoryTest extends AbstractElasticsearchRepositoryTest {

    /** Has a message API connection still open, reported at opening only, and a v2 request. */
    private static final String APPLICATION_WITH_AN_OPEN_CONNECTION = "a7c9e3b1-0000-4000-8000-0000000000a1";
    private static final String OPEN_CONNECTION = "c0ffee00-0000-4000-8000-000000000001";
    private static final String V2_REQUEST_OF_THAT_APPLICATION = "d1e2f3a4-0000-4000-8000-0000000000c3";

    private final QueryContext queryContext = new QueryContext("org#1", "env#1");

    @Autowired
    private MetricsElasticsearchRepository metricsV4Repository;

    @Autowired
    private TimeProvider timeProvider;

    @Autowired
    private RepositoryConfiguration configuration;

    private String today;
    private String yesterday;

    @PostConstruct
    public void init() {
        today = timeProvider.getDateToday();
        yesterday = timeProvider.getDateYesterday();
    }

    @Nested
    class SearchMetricssV4 {

        @Test
        void should_return_the_1st_page_of_connection_logs_of_an_api() {
            var result = metricsV4Repository.searchMetrics(
                queryContext,
                MetricsQuery.builder()
                    .filter(Filter.builder().apiIds(Set.of("f1608475-dd77-4603-a084-75dd775603e9")).build())
                    .size(2)
                    .build(),
                List.of(DefinitionVersion.V4)
            );
            assertThat(result).isNotNull();
            assertThat(result.total()).isEqualTo(8);
            assertThat(result.data()).isEqualTo(
                List.of(
                    Metrics.builder()
                        .requestId("e71f2ae0-7673-4d7e-9f2a-e076730d7e69")
                        .apiId("f1608475-dd77-4603-a084-75dd775603e9")
                        .applicationId("613dc986-41ce-4b5b-bdc9-8641cedb5bdb")
                        .planId("733b78f1-1a16-4c16-bb78-f11a16ac1693")
                        .clientIdentifier("12ca17b49af2289436f303e0166030a21e525d266e209267433801a8fd4071a0")
                        .transactionId("e71f2ae0-7673-4d7e-9f2a-e076730d7e69")
                        .requestEnded(true)
                        .method(HttpMethod.PUT)
                        .status(404)
                        .timestamp(today + "T06:57:44.893Z")
                        .gateway("2c99d50d-d318-42d3-99d5-0dd31862d3d2")
                        .uri("/jgi-message-logs-kafka/")
                        .gatewayResponseTime(2L)
                        .requestContentLength(0L)
                        .responseContentLength(41L)
                        .host("apim-master-gateway.team-apim.gravitee.dev")
                        .subscriptionId("127.0.0.1")
                        .build(),
                    Metrics.builder()
                        .requestId("8d6d8bd5-bc42-4aea-ad8b-d5bc421aea48")
                        .apiId("f1608475-dd77-4603-a084-75dd775603e9")
                        .applicationId("1e478236-e6e4-4cf5-8782-36e6e4ccf57d")
                        .planId("733b78f1-1a16-4c16-bb78-f11a16ac1693")
                        .clientIdentifier("12ca17b49af2289436f303e0166030a21e525d266e209267433801a8fd4071a0")
                        .transactionId("8d6d8bd5-bc42-4aea-ad8b-d5bc421aea48")
                        .requestEnded(true)
                        .method(HttpMethod.GET)
                        .status(404)
                        .timestamp(today + "T06:56:44.552Z")
                        .gateway("2c99d50d-d318-42d3-99d5-0dd31862d3d2")
                        .uri("/jgi-message-logs-kafka/")
                        .gatewayResponseTime(2L)
                        .requestContentLength(0L)
                        .responseContentLength(41L)
                        .host("apim-master-gateway.team-apim.gravitee.dev")
                        .subscriptionId("127.0.0.1")
                        .build()
                )
            );
        }

        @Test
        void should_return_a_page_of_connection_logs_of_an_api() {
            var result = metricsV4Repository.searchMetrics(
                queryContext,
                MetricsQuery.builder()
                    .page(3)
                    .size(2)
                    .filter(Filter.builder().apiIds(Set.of("f1608475-dd77-4603-a084-75dd775603e9")).build())
                    .build(),
                List.of(DefinitionVersion.V4)
            );
            assertThat(result).isNotNull();
            assertThat(result.total()).isEqualTo(8);
            assertThat(result.data()).isEqualTo(
                List.of(
                    Metrics.builder()
                        .requestId("5fc3b3e5-7aa7-408e-83b3-e57aa7708ed4")
                        .apiId("f1608475-dd77-4603-a084-75dd775603e9")
                        .applicationId("1e478236-e6e4-4cf5-8782-36e6e4ccf57d")
                        .planId("972b5d75-7901-4afd-ab5d-757901eafd0b")
                        .clientIdentifier("12ca17b49af2289436f303e0166030a21e525d266e209267433801a8fd4071a0")
                        .transactionId("5fc3b3e5-7aa7-408e-83b3-e57aa7708ed4")
                        .requestEnded(true)
                        .method(HttpMethod.DELETE)
                        .status(404)
                        .timestamp(today + "T06:54:30.047Z")
                        .gateway("2c99d50d-d318-42d3-99d5-0dd31862d3d2")
                        .uri("/jgi-message-logs-kafka/")
                        .gatewayResponseTime(213L)
                        .requestContentLength(0L)
                        .responseContentLength(41L)
                        .host("apim-master-gateway.team-apim.gravitee.dev")
                        .subscriptionId("127.0.0.1")
                        .build(),
                    Metrics.builder()
                        .requestId("b2c3d4e5-f6a7-8901-b2c3-d4e5f6a78901")
                        .apiId("f1608475-dd77-4603-a084-75dd775603e9")
                        .applicationId("1e478236-e6e4-4cf5-8782-36e6e4ccf57d")
                        .planId("972b5d75-7901-4afd-ab5d-757901eafd0b")
                        .clientIdentifier("12ca17b49af2289436f303e0166030a21e525d266e209267433801a8fd4071a0")
                        .transactionId("b2c3d4e5-f6a7-8901-b2c3-d4e5f6a78901")
                        .requestEnded(true)
                        .method(HttpMethod.DELETE)
                        .status(404)
                        .timestamp(today + "T06:54:30.046Z")
                        .gateway("2c99d50d-d318-42d3-99d5-0dd31862d3d2")
                        .uri("/jgi-message-logs-kafka/")
                        .gatewayResponseTime(200L)
                        .requestContentLength(0L)
                        .responseContentLength(41L)
                        .host("apim-master-gateway.team-apim.gravitee.dev")
                        .subscriptionId("127.0.0.1")
                        .errorKey("NO_ENDPOINT_FOUND")
                        .build()
                )
            );
        }

        @Test
        void should_return_a_page_of_connection_logs_from_yesterday() {
            var from =
                ZonedDateTime.ofInstant(TimeProvider.now(), TimeProvider.zone())
                    .minusDays(1)
                    .withHour(0)
                    .withMinute(1)
                    .withSecond(0)
                    .withNano(0)
                    .toEpochSecond() *
                1000;

            var to =
                ZonedDateTime.ofInstant(TimeProvider.now(), TimeProvider.zone())
                    .minusDays(1)
                    .withHour(23)
                    .withMinute(59)
                    .withSecond(0)
                    .withNano(0)
                    .toEpochSecond() *
                1000;

            var result = metricsV4Repository.searchMetrics(
                queryContext,
                MetricsQuery.builder().page(1).size(10).filter(Filter.builder().from(from).to(to).build()).build(),
                List.of(DefinitionVersion.V4)
            );
            assertThat(result).isNotNull();
            assertThat(result.total()).isEqualTo(3);
            assertThat(result.data())
                .extracting(Metrics::getRequestId)
                .containsExactly(
                    "ebaa9b08-eac8-490d-aa9b-08eac8590d3c",
                    "aed3a207-d5c0-4073-93a2-07d5c0007336",
                    "3aa93e93-eaa3-4fcd-a93e-93eaa3bfcd41"
                );
        }

        @Test
        void should_return_a_page_of_connection_logs_from_whenever_to_yesterday() {
            var to =
                ZonedDateTime.ofInstant(TimeProvider.now(), TimeProvider.zone())
                    .minusDays(1)
                    .withHour(23)
                    .withMinute(59)
                    .withSecond(0)
                    .withNano(0)
                    .toEpochSecond() *
                1000;

            var result = metricsV4Repository.searchMetrics(
                queryContext,
                MetricsQuery.builder().page(1).size(10).filter(Filter.builder().to(to).build()).build(),
                List.of(DefinitionVersion.V4)
            );
            assertThat(result).isNotNull();
            assertThat(result.total()).isEqualTo(3);
            assertThat(result.data())
                .extracting(Metrics::getRequestId)
                .containsExactly(
                    "ebaa9b08-eac8-490d-aa9b-08eac8590d3c",
                    "aed3a207-d5c0-4073-93a2-07d5c0007336",
                    "3aa93e93-eaa3-4fcd-a93e-93eaa3bfcd41"
                );
        }

        @Test
        void should_return_a_page_of_connection_logs_from_today_to_whenever() {
            var from =
                ZonedDateTime.ofInstant(TimeProvider.now(), TimeProvider.zone())
                    .withHour(0)
                    .withMinute(1)
                    .withSecond(0)
                    .withNano(0)
                    .toEpochSecond() *
                1000;

            var result = metricsV4Repository.searchMetrics(
                queryContext,
                MetricsQuery.builder()
                    .page(1)
                    .size(10)
                    .filter(Filter.builder().apiIds(Set.of("f1608475-dd77-4603-a084-75dd775603e9")).from(from).build())
                    .build(),
                List.of(DefinitionVersion.V4)
            );
            assertThat(result).isNotNull();
            assertThat(result.total()).isEqualTo(6);
            assertThat(result.data())
                .extracting(Metrics::getRequestId)
                .containsExactly(
                    "e71f2ae0-7673-4d7e-9f2a-e076730d7e69",
                    "8d6d8bd5-bc42-4aea-ad8b-d5bc421aea48",
                    "26c61cfc-a4cc-4272-861c-fca4cc2272ab",
                    "a1b2c3d4-e5f6-7890-a1b2-c3d4e5f67890",
                    "5fc3b3e5-7aa7-408e-83b3-e57aa7708ed4",
                    "b2c3d4e5-f6a7-8901-b2c3-d4e5f6a78901"
                );
        }

        @Test
        void should_return_the_applications_logs() {
            var result = metricsV4Repository.searchMetrics(
                queryContext,
                MetricsQuery.builder()
                    .page(1)
                    .size(10)
                    .filter(
                        Filter.builder()
                            .applicationIds(Set.of("f37a5799-0490-43f6-ba57-990490f3f678", "613dc986-41ce-4b5b-bdc9-8641cedb5bdb"))
                            .build()
                    )
                    .build(),
                List.of(DefinitionVersion.V4)
            );
            assertThat(result).isNotNull();
            assertThat(result.total()).isEqualTo(4);
            assertThat(result.data())
                .extracting(Metrics::getRequestId, Metrics::getTimestamp)
                .containsExactly(
                    tuple("e71f2ae0-7673-4d7e-9f2a-e076730d7e69", today + "T06:57:44.893Z"),
                    tuple("ebaa9b08-eac8-490d-aa9b-08eac8590d3c", yesterday + "T14:08:59.901Z"),
                    tuple("aed3a207-d5c0-4073-93a2-07d5c0007336", yesterday + "T14:08:45.994Z"),
                    tuple("3aa93e93-eaa3-4fcd-a93e-93eaa3bfcd41", yesterday + "T13:51:36.161Z")
                );
        }

        @Test
        void should_return_the_connection_logs_for_plans() {
            var result = metricsV4Repository.searchMetrics(
                queryContext,
                MetricsQuery.builder()
                    .page(1)
                    .size(10)
                    .filter(
                        Filter.builder()
                            .planIds(Set.of("972b5d75-7901-4afd-ab5d-757901eafd0b", "733b78f1-1a16-4c16-bb78-f11a16ac1693"))
                            .build()
                    )
                    .build(),
                List.of(DefinitionVersion.V4)
            );
            assertThat(result).isNotNull();
            assertThat(result.total()).isEqualTo(6);
            assertThat(result.data())
                .extracting(Metrics::getRequestId, Metrics::getTimestamp)
                .containsExactly(
                    tuple("e71f2ae0-7673-4d7e-9f2a-e076730d7e69", today + "T06:57:44.893Z"),
                    tuple("8d6d8bd5-bc42-4aea-ad8b-d5bc421aea48", today + "T06:56:44.552Z"),
                    tuple("26c61cfc-a4cc-4272-861c-fca4cc2272ab", today + "T06:55:39.245Z"),
                    tuple("a1b2c3d4-e5f6-7890-a1b2-c3d4e5f67890", today + "T06:55:39.244Z"),
                    tuple("5fc3b3e5-7aa7-408e-83b3-e57aa7708ed4", today + "T06:54:30.047Z"),
                    tuple("b2c3d4e5-f6a7-8901-b2c3-d4e5f6a78901", today + "T06:54:30.046Z")
                );
        }

        @Test
        void should_return_the_connection_logs_for_methods() {
            var result = metricsV4Repository.searchMetrics(
                queryContext,
                MetricsQuery.builder()
                    .page(1)
                    .size(10)
                    .filter(Filter.builder().methods(Set.of(HttpMethod.GET, HttpMethod.POST)).build())
                    .build(),
                List.of(DefinitionVersion.V4)
            );
            assertThat(result).isNotNull();
            assertThat(result.total()).isEqualTo(6);
            assertThat(result.data())
                .extracting(Metrics::getRequestId, Metrics::getMethod)
                .containsExactly(
                    tuple("8d6d8bd5-bc42-4aea-ad8b-d5bc421aea48", HttpMethod.GET),
                    tuple("26c61cfc-a4cc-4272-861c-fca4cc2272ab", HttpMethod.POST),
                    tuple("a1b2c3d4-e5f6-7890-a1b2-c3d4e5f67890", HttpMethod.POST),
                    tuple("ebaa9b08-eac8-490d-aa9b-08eac8590d3c", HttpMethod.POST),
                    tuple("aed3a207-d5c0-4073-93a2-07d5c0007336", HttpMethod.GET),
                    tuple("3aa93e93-eaa3-4fcd-a93e-93eaa3bfcd41", HttpMethod.GET)
                );
        }

        @Test
        void should_return_the_connection_logs_for_statuses() {
            var result = metricsV4Repository.searchMetrics(
                queryContext,
                MetricsQuery.builder().page(1).size(10).filter(Filter.builder().statuses(Set.of(500, 200)).build()).build(),
                List.of(DefinitionVersion.V4)
            );
            assertThat(result).isNotNull();
            assertThat(result.total()).isEqualTo(2);
            assertThat(result.totalIsLowerBound()).isFalse();
            assertThat(result.data())
                .extracting(Metrics::getRequestId, Metrics::getStatus)
                .containsExactly(tuple("aed3a207-d5c0-4073-93a2-07d5c0007336", 200), tuple("3aa93e93-eaa3-4fcd-a93e-93eaa3bfcd41", 500));
        }

        @Test
        void should_count_no_more_connections_than_the_pages_can_reach() {
            var result = searchWithMaxResultWindow(
                3,
                MetricsQuery.builder()
                    .filter(Filter.builder().apiIds(Set.of("f1608475-dd77-4603-a084-75dd775603e9")).build())
                    .size(2)
                    .build(),
                List.of(DefinitionVersion.V4)
            );

            assertThat(result.total()).isEqualTo(3);
            assertThat(result.data()).hasSize(2);
            assertThat(result.totalIsLowerBound()).isTrue();
        }

        @Test
        void should_count_every_connection_when_the_pages_reach_exactly_all_of_them() {
            var query = MetricsQuery.builder()
                .filter(Filter.builder().apiIds(Set.of("f1608475-dd77-4603-a084-75dd775603e9")).build())
                .size(2)
                .build();
            var connections = metricsV4Repository.searchMetrics(queryContext, query, List.of(DefinitionVersion.V4)).total();

            var result = searchWithMaxResultWindow((int) connections, query, List.of(DefinitionVersion.V4));

            assertThat(connections).isGreaterThan(2);
            assertThat(result.total()).isEqualTo(connections);
            assertThat(result.totalIsLowerBound()).isFalse();
        }
    }

    @Nested
    class SearchMetricsByRequestIds {

        private final ListAppender<ILoggingEvent> logs = new ListAppender<>();

        @BeforeEach
        void captureLogs() {
            logs.start();
            repositoryLogger().addAppender(logs);
        }

        @AfterEach
        void releaseLogs() {
            repositoryLogger().detachAppender(logs);
        }

        @Test
        void should_name_the_max_terms_count_setting_when_elasticsearch_refuses_the_request_ids() {
            var requestIds = IntStream.rangeClosed(0, 65_536)
                .mapToObj(i -> "request-" + i)
                .collect(Collectors.toSet());
            var query = MetricsQuery.builder().filter(Filter.builder().requestIds(requestIds).build()).build();

            assertThatThrownBy(() -> metricsV4Repository.searchMetrics(queryContext, query, List.of(DefinitionVersion.V4))).isInstanceOf(
                RuntimeException.class
            );
            assertThat(warnings())
                .singleElement()
                .satisfies(warning -> assertThat(warning).contains("65537 request ids", RepositoryConfiguration.MAX_TERMS_COUNT_KEY));
        }

        @Test
        void should_not_blame_the_setting_for_a_failed_search_of_too_few_ids_to_reach_a_terms_limit() {
            var query = MetricsQuery.builder()
                .filter(Filter.builder().requestIds(Set.of("request-1")).build())
                .page(1_000)
                .size(100)
                .build();

            assertThatThrownBy(() -> metricsV4Repository.searchMetrics(queryContext, query, List.of(DefinitionVersion.V4))).isInstanceOf(
                RuntimeException.class
            );
            assertThat(warnings()).isEmpty();
        }

        @Test
        void should_not_blame_the_setting_for_a_search_it_refuses_before_sending_it() {
            var query = MetricsQuery.builder().filter(Filter.builder().requestIds(Set.of("request-1")).build()).countTotal(false).build();

            assertThatThrownBy(() ->
                metricsV4Repository.searchMetrics(queryContext, query, List.of(DefinitionVersion.V4, DefinitionVersion.V2))
            ).isInstanceOf(IllegalArgumentException.class);
            assertThat(warnings()).isEmpty();
        }

        private List<String> warnings() {
            return logs.list
                .stream()
                .filter(event -> event.getLevel() == Level.WARN)
                .map(ILoggingEvent::getFormattedMessage)
                .toList();
        }

        private static Logger repositoryLogger() {
            return (Logger) LoggerFactory.getLogger(MetricsElasticsearchRepository.class);
        }
    }

    @Nested
    class SearchMetricssV2AndV4 {

        @Test
        void should_return_the_1st_page_of_connection_logs_of_a_v4_api() {
            var result = metricsV4Repository.searchMetrics(
                queryContext,
                MetricsQuery.builder()
                    .filter(Filter.builder().apiIds(Set.of("f1608475-dd77-4603-a084-75dd775603e9")).build())
                    .size(2)
                    .build(),
                List.of(DefinitionVersion.V4, DefinitionVersion.V2)
            );
            assertThat(result).isNotNull();
            assertThat(result.total()).isEqualTo(8);
            assertThat(result.data()).isEqualTo(
                List.of(
                    Metrics.builder()
                        .requestId("e71f2ae0-7673-4d7e-9f2a-e076730d7e69")
                        .apiId("f1608475-dd77-4603-a084-75dd775603e9")
                        .applicationId("613dc986-41ce-4b5b-bdc9-8641cedb5bdb")
                        .planId("733b78f1-1a16-4c16-bb78-f11a16ac1693")
                        .clientIdentifier("12ca17b49af2289436f303e0166030a21e525d266e209267433801a8fd4071a0")
                        .transactionId("e71f2ae0-7673-4d7e-9f2a-e076730d7e69")
                        .requestEnded(true)
                        .method(HttpMethod.PUT)
                        .status(404)
                        .timestamp(today + "T06:57:44.893Z")
                        .gateway("2c99d50d-d318-42d3-99d5-0dd31862d3d2")
                        .uri("/jgi-message-logs-kafka/")
                        .gatewayResponseTime(2L)
                        .requestContentLength(0L)
                        .responseContentLength(41L)
                        .host("apim-master-gateway.team-apim.gravitee.dev")
                        .subscriptionId("127.0.0.1")
                        .build(),
                    Metrics.builder()
                        .requestId("8d6d8bd5-bc42-4aea-ad8b-d5bc421aea48")
                        .apiId("f1608475-dd77-4603-a084-75dd775603e9")
                        .applicationId("1e478236-e6e4-4cf5-8782-36e6e4ccf57d")
                        .planId("733b78f1-1a16-4c16-bb78-f11a16ac1693")
                        .clientIdentifier("12ca17b49af2289436f303e0166030a21e525d266e209267433801a8fd4071a0")
                        .transactionId("8d6d8bd5-bc42-4aea-ad8b-d5bc421aea48")
                        .requestEnded(true)
                        .method(HttpMethod.GET)
                        .status(404)
                        .timestamp(today + "T06:56:44.552Z")
                        .gateway("2c99d50d-d318-42d3-99d5-0dd31862d3d2")
                        .uri("/jgi-message-logs-kafka/")
                        .gatewayResponseTime(2L)
                        .requestContentLength(0L)
                        .responseContentLength(41L)
                        .host("apim-master-gateway.team-apim.gravitee.dev")
                        .subscriptionId("127.0.0.1")
                        .build()
                )
            );
        }

        @Test
        void should_return_a_page_of_connection_logs_of_a_v4_api() {
            var result = metricsV4Repository.searchMetrics(
                queryContext,
                MetricsQuery.builder()
                    .page(3)
                    .size(2)
                    .filter(Filter.builder().apiIds(Set.of("f1608475-dd77-4603-a084-75dd775603e9")).build())
                    .build(),
                List.of(DefinitionVersion.V4, DefinitionVersion.V2)
            );
            assertThat(result).isNotNull();
            assertThat(result.total()).isEqualTo(8);
            assertThat(result.data()).isEqualTo(
                List.of(
                    Metrics.builder()
                        .requestId("5fc3b3e5-7aa7-408e-83b3-e57aa7708ed4")
                        .apiId("f1608475-dd77-4603-a084-75dd775603e9")
                        .applicationId("1e478236-e6e4-4cf5-8782-36e6e4ccf57d")
                        .planId("972b5d75-7901-4afd-ab5d-757901eafd0b")
                        .clientIdentifier("12ca17b49af2289436f303e0166030a21e525d266e209267433801a8fd4071a0")
                        .transactionId("5fc3b3e5-7aa7-408e-83b3-e57aa7708ed4")
                        .requestEnded(true)
                        .method(HttpMethod.DELETE)
                        .status(404)
                        .timestamp(today + "T06:54:30.047Z")
                        .gateway("2c99d50d-d318-42d3-99d5-0dd31862d3d2")
                        .uri("/jgi-message-logs-kafka/")
                        .gatewayResponseTime(213L)
                        .requestContentLength(0L)
                        .responseContentLength(41L)
                        .host("apim-master-gateway.team-apim.gravitee.dev")
                        .subscriptionId("127.0.0.1")
                        .build(),
                    Metrics.builder()
                        .requestId("b2c3d4e5-f6a7-8901-b2c3-d4e5f6a78901")
                        .apiId("f1608475-dd77-4603-a084-75dd775603e9")
                        .applicationId("1e478236-e6e4-4cf5-8782-36e6e4ccf57d")
                        .planId("972b5d75-7901-4afd-ab5d-757901eafd0b")
                        .clientIdentifier("12ca17b49af2289436f303e0166030a21e525d266e209267433801a8fd4071a0")
                        .transactionId("b2c3d4e5-f6a7-8901-b2c3-d4e5f6a78901")
                        .requestEnded(true)
                        .method(HttpMethod.DELETE)
                        .status(404)
                        .timestamp(today + "T06:54:30.046Z")
                        .gateway("2c99d50d-d318-42d3-99d5-0dd31862d3d2")
                        .uri("/jgi-message-logs-kafka/")
                        .gatewayResponseTime(200L)
                        .requestContentLength(0L)
                        .responseContentLength(41L)
                        .host("apim-master-gateway.team-apim.gravitee.dev")
                        .subscriptionId("127.0.0.1")
                        .errorKey("NO_ENDPOINT_FOUND")
                        .build()
                )
            );
        }

        @Test
        void should_return_a_page_of_connection_logs_from_yesterday_from_multi_indexes() {
            var from =
                ZonedDateTime.ofInstant(TimeProvider.now(), TimeProvider.zone())
                    .minusDays(1)
                    .withHour(0)
                    .withMinute(1)
                    .withSecond(0)
                    .withNano(0)
                    .toEpochSecond() *
                1000;

            var to =
                ZonedDateTime.ofInstant(TimeProvider.now(), TimeProvider.zone())
                    .minusDays(1)
                    .withHour(23)
                    .withMinute(59)
                    .withSecond(0)
                    .withNano(0)
                    .toEpochSecond() *
                1000;

            var result = metricsV4Repository.searchMetrics(
                queryContext,
                MetricsQuery.builder().page(1).size(20).filter(Filter.builder().from(from).to(to).build()).build(),
                List.of(DefinitionVersion.V4, DefinitionVersion.V2)
            );
            assertThat(result).isNotNull();
            assertThat(result.total()).isEqualTo(14);
            assertThat(result.data())
                .extracting(Metrics::getRequestId)
                .contains(
                    // V4
                    "ebaa9b08-eac8-490d-aa9b-08eac8590d3c",
                    "aed3a207-d5c0-4073-93a2-07d5c0007336",
                    "3aa93e93-eaa3-4fcd-a93e-93eaa3bfcd41",
                    // V2
                    "AVyN4EtnFQI2bNU8MTYY",
                    "AVyN4SJ6FQI2bNU8MTYv",
                    "AVxa0gYCLKmeaYDnLd34"
                );
        }

        @Test
        void should_return_a_page_of_connection_logs_from_whenever_to_yesterday_from_multi_indexes() {
            var to =
                ZonedDateTime.ofInstant(TimeProvider.now(), TimeProvider.zone())
                    .minusDays(1)
                    .withHour(23)
                    .withMinute(59)
                    .withSecond(0)
                    .withNano(0)
                    .toEpochSecond() *
                1000;

            var result = metricsV4Repository.searchMetrics(
                queryContext,
                MetricsQuery.builder().page(1).size(20).filter(Filter.builder().to(to).build()).build(),
                List.of(DefinitionVersion.V4, DefinitionVersion.V2)
            );
            assertThat(result).isNotNull();
            assertThat(result.total()).isEqualTo(14);
            assertThat(result.data())
                .extracting(Metrics::getRequestId)
                .contains(
                    // V4
                    "ebaa9b08-eac8-490d-aa9b-08eac8590d3c",
                    "aed3a207-d5c0-4073-93a2-07d5c0007336",
                    "3aa93e93-eaa3-4fcd-a93e-93eaa3bfcd41",
                    // V2
                    "AVyN4EtnFQI2bNU8MTYY",
                    "AVyN4SJ6FQI2bNU8MTYv",
                    "AVxa0gYCLKmeaYDnLd34"
                );
        }

        @Test
        void should_return_a_page_of_connection_logs_from_today_to_whenever_from_multi_indexes() {
            var from =
                ZonedDateTime.ofInstant(TimeProvider.now(), TimeProvider.zone())
                    .withHour(0)
                    .withMinute(1)
                    .withSecond(0)
                    .withNano(0)
                    .toEpochSecond() *
                1000;

            var result = metricsV4Repository.searchMetrics(
                queryContext,
                MetricsQuery.builder()
                    .page(1)
                    .size(20)
                    .filter(
                        Filter.builder()
                            .from(from)
                            .apiIds(
                                Set.of(
                                    "f1608475-dd77-4603-a084-75dd775603e9",
                                    "48bddce0-11ea-4ff4-bddc-e011ea5ff4be",
                                    "be0aa9c9-ca1c-4d0a-8aa9-c9ca1c5d0aab",
                                    "bf19088c-f2c7-4fec-9908-8cf2c75fece4",
                                    "e2c0ecd5-893a-458d-80ec-d5893ab58d12"
                                )
                            )
                            .build()
                    )
                    .build(),
                List.of(DefinitionVersion.V4, DefinitionVersion.V2)
            );
            assertThat(result).isNotNull();
            assertThat(result.total()).isEqualTo(12);
            assertThat(result.data())
                .extracting(Metrics::getRequestId)
                .contains(
                    // V4 HTTP
                    "e71f2ae0-7673-4d7e-9f2a-e076730d7e69",
                    "8d6d8bd5-bc42-4aea-ad8b-d5bc421aea48",
                    "26c61cfc-a4cc-4272-861c-fca4cc2272ab",
                    "5fc3b3e5-7aa7-408e-83b3-e57aa7708ed4",
                    // V2
                    "AVsJ2NpUuDfGHrKOwwSX",
                    "AVsGhMNOooztmMPf1gPL",
                    "AVxVhwWQrXoTnnvkvhKV"
                );
        }

        @Test
        void should_return_the_applications_logs() {
            var result = metricsV4Repository.searchMetrics(
                queryContext,
                MetricsQuery.builder()
                    .page(1)
                    .size(10)
                    .filter(
                        Filter.builder()
                            .applicationIds(Set.of("f37a5799-0490-43f6-ba57-990490f3f678", "613dc986-41ce-4b5b-bdc9-8641cedb5bdb"))
                            .build()
                    )
                    .build(),
                List.of(DefinitionVersion.V4, DefinitionVersion.V2)
            );
            assertThat(result).isNotNull();
            assertThat(result.total()).isEqualTo(4);
            assertThat(result.data())
                .extracting(Metrics::getRequestId, Metrics::getTimestamp)
                .containsExactly(
                    tuple("e71f2ae0-7673-4d7e-9f2a-e076730d7e69", today + "T06:57:44.893Z"),
                    tuple("ebaa9b08-eac8-490d-aa9b-08eac8590d3c", yesterday + "T14:08:59.901Z"),
                    tuple("aed3a207-d5c0-4073-93a2-07d5c0007336", yesterday + "T14:08:45.994Z"),
                    tuple("3aa93e93-eaa3-4fcd-a93e-93eaa3bfcd41", yesterday + "T13:51:36.161Z")
                );
        }

        @Test
        void should_show_a_message_connection_still_open_and_one_that_ended_once_among_v2_requests() {
            var result = metricsV4Repository.searchMetrics(
                queryContext,
                MetricsQuery.builder()
                    .page(1)
                    .size(10)
                    .filter(
                        Filter.builder()
                            .applicationIds(Set.of(APPLICATION_WITH_AN_OPEN_CONNECTION, "f37a5799-0490-43f6-ba57-990490f3f678"))
                            .build()
                    )
                    .build(),
                List.of(DefinitionVersion.V4, DefinitionVersion.V2)
            );

            assertThat(result.total()).isEqualTo(4);
            assertThat(result.data())
                .extracting(Metrics::getRequestId, Metrics::isRequestEnded)
                .containsExactly(
                    tuple(OPEN_CONNECTION, false),
                    tuple(V2_REQUEST_OF_THAT_APPLICATION, true),
                    tuple("aed3a207-d5c0-4073-93a2-07d5c0007336", true),
                    tuple("3aa93e93-eaa3-4fcd-a93e-93eaa3bfcd41", true)
                );
        }

        @Test
        void should_count_no_more_rows_than_the_pages_can_reach() {
            var result = searchWithMaxResultWindow(
                3,
                MetricsQuery.builder()
                    .size(2)
                    .filter(
                        Filter.builder()
                            .applicationIds(Set.of(APPLICATION_WITH_AN_OPEN_CONNECTION, "f37a5799-0490-43f6-ba57-990490f3f678"))
                            .build()
                    )
                    .build(),
                List.of(DefinitionVersion.V4, DefinitionVersion.V2)
            );

            assertThat(result.total()).isEqualTo(3);
            assertThat(result.data()).hasSize(2);
            assertThat(result.totalIsLowerBound()).isTrue();
        }

        @Test
        void should_page_through_message_connections_and_v2_requests_together() {
            var result = metricsV4Repository.searchMetrics(
                queryContext,
                MetricsQuery.builder()
                    .page(2)
                    .size(2)
                    .filter(
                        Filter.builder()
                            .applicationIds(Set.of(APPLICATION_WITH_AN_OPEN_CONNECTION, "f37a5799-0490-43f6-ba57-990490f3f678"))
                            .build()
                    )
                    .build(),
                List.of(DefinitionVersion.V4, DefinitionVersion.V2)
            );

            assertThat(result.total()).isEqualTo(4);
            assertThat(result.data())
                .extracting(Metrics::getRequestId)
                .containsExactly("aed3a207-d5c0-4073-93a2-07d5c0007336", "3aa93e93-eaa3-4fcd-a93e-93eaa3bfcd41");
        }

        @Test
        void should_return_the_connection_logs_for_plans() {
            var result = metricsV4Repository.searchMetrics(
                queryContext,
                MetricsQuery.builder()
                    .page(1)
                    .size(10)
                    .filter(
                        Filter.builder()
                            .planIds(Set.of("972b5d75-7901-4afd-ab5d-757901eafd0b", "733b78f1-1a16-4c16-bb78-f11a16ac1693"))
                            .build()
                    )
                    .build(),
                List.of(DefinitionVersion.V4, DefinitionVersion.V2)
            );
            assertThat(result).isNotNull();
            assertThat(result.total()).isEqualTo(6);
            assertThat(result.data())
                .extracting(Metrics::getRequestId, Metrics::getTimestamp)
                .containsExactly(
                    tuple("e71f2ae0-7673-4d7e-9f2a-e076730d7e69", today + "T06:57:44.893Z"),
                    tuple("8d6d8bd5-bc42-4aea-ad8b-d5bc421aea48", today + "T06:56:44.552Z"),
                    tuple("26c61cfc-a4cc-4272-861c-fca4cc2272ab", today + "T06:55:39.245Z"),
                    tuple("a1b2c3d4-e5f6-7890-a1b2-c3d4e5f67890", today + "T06:55:39.244Z"),
                    tuple("5fc3b3e5-7aa7-408e-83b3-e57aa7708ed4", today + "T06:54:30.047Z"),
                    tuple("b2c3d4e5-f6a7-8901-b2c3-d4e5f6a78901", today + "T06:54:30.046Z")
                );
        }

        @Test
        void should_return_the_connection_logs_for_methods_from_multi_indexes() {
            var result = metricsV4Repository.searchMetrics(
                queryContext,
                MetricsQuery.builder()
                    .page(1)
                    .size(30)
                    .filter(Filter.builder().methods(Set.of(HttpMethod.GET, HttpMethod.POST)).build())
                    .build(),
                List.of(DefinitionVersion.V4, DefinitionVersion.V2)
            );
            assertThat(result).isNotNull();
            assertThat(result.total()).isEqualTo(23);
            assertThat(result.data())
                .extracting(Metrics::getRequestId, Metrics::getMethod)
                .contains(
                    // V4
                    tuple("8d6d8bd5-bc42-4aea-ad8b-d5bc421aea48", HttpMethod.GET),
                    tuple("26c61cfc-a4cc-4272-861c-fca4cc2272ab", HttpMethod.POST),
                    tuple("ebaa9b08-eac8-490d-aa9b-08eac8590d3c", HttpMethod.POST),
                    tuple("aed3a207-d5c0-4073-93a2-07d5c0007336", HttpMethod.GET),
                    tuple("3aa93e93-eaa3-4fcd-a93e-93eaa3bfcd41", HttpMethod.GET),
                    // V2
                    tuple("AVxViNrrrXoTnnvkvhK9", HttpMethod.GET),
                    tuple("AVxa0i0fLKmeaYDnLd3-", HttpMethod.GET),
                    tuple("AVxViO53rXoTnnvkvhLA", HttpMethod.POST)
                );
        }

        @Test
        void should_return_the_connection_logs_for_statuses_across_indexes() {
            var result = metricsV4Repository.searchMetrics(
                queryContext,
                MetricsQuery.builder().page(1).size(20).filter(Filter.builder().statuses(Set.of(500, 200)).build()).build(),
                List.of(DefinitionVersion.V4, DefinitionVersion.V2)
            );

            var apiV2RequestIndexRequestId = "AVsJ2NpUuDfGHrKOwwSX";
            var apiV2RequestIndexStatus = 200;

            var apiV4RequestIndexRequestId = "3aa93e93-eaa3-4fcd-a93e-93eaa3bfcd41";
            var apiV4RequestIndexStatus = 500;

            assertThat(result).isNotNull();
            assertThat(result.total()).isEqualTo(15);
            assertThat(result.data())
                .extracting(Metrics::getRequestId, Metrics::getStatus)
                .contains(
                    tuple(apiV2RequestIndexRequestId, apiV2RequestIndexStatus),
                    tuple(apiV4RequestIndexRequestId, apiV4RequestIndexStatus)
                );
        }
    }

    @Nested
    class SearchMessageMetrics {

        @Test
        void should_find_one_hit_with_webhook_and_additional_data() {
            var result = metricsV4Repository.searchMessageMetrics(
                queryContext,
                MessageMetricsQuery.builder()
                    .filter(
                        MessageMetricsQuery.Filter.builder()
                            .operation("subscribe")
                            .connectorType("entrypoint")
                            .connectorId("webhook")
                            .apiId("eec4f752-f4bc-4c63-bc70-9eaaa2be24d5")
                            .requestId("55138ad4-9c01-4e78-b027-b60ad9742441")
                            .build()
                    )
                    .page(1)
                    .size(2)
                    .build()
            );

            SoftAssertions.assertSoftly(soft -> {
                soft.assertThat(result).isNotNull();
                soft.assertThat(result.total()).isEqualTo(1);
                soft.assertThat(result.data()).hasSize(1);
                soft
                    .assertThat(result.data())
                    .first()
                    .isInstanceOfSatisfying(MessageMetrics.class, messageMetrics -> {
                        soft.assertThat(messageMetrics.getTimestamp()).isEqualTo(today + "T06:58:41.222Z");
                        soft.assertThat(messageMetrics.getApiId()).isEqualTo("eec4f752-f4bc-4c63-bc70-9eaaa2be24d5");
                        soft.assertThat(messageMetrics.getRequestId()).isEqualTo("55138ad4-9c01-4e78-b027-b60ad9742441");
                        soft.assertThat(messageMetrics.getConnectorId()).isEqualTo("webhook");
                        soft.assertThat(messageMetrics.getConnectorType()).isEqualTo("entrypoint");
                        soft.assertThat(messageMetrics.getOperation()).isEqualTo("subscribe");
                        soft.assertThat(messageMetrics.getContentLength()).isEqualTo(12L);
                        soft
                            .assertThat(messageMetrics.getClientIdentifier())
                            .isEqualTo("12ca17b49af2289436f303e0166030a21e525d266e209267433801a8fd4071a0");
                        soft.assertThat(messageMetrics.getGateway()).isEqualTo("a125e26c-b289-4dbf-a5e2-6cb2897dbf20");
                        soft.assertThat(messageMetrics.getCount()).isEqualTo(1L);
                        soft.assertThat(messageMetrics.getCountIncrement()).isEqualTo(1L);
                        soft.assertThat(messageMetrics.getErrorCount()).isEqualTo(1L);
                        soft.assertThat(messageMetrics.getErrorCountIncrement()).isEqualTo(1L);
                        soft.assertThat(messageMetrics.getGatewayLatencyMs()).isEqualTo(512L);
                        soft.assertThat(messageMetrics.getCustom()).containsExactly(Map.entry("bespoke", "all mine"));
                        soft
                            .assertThat(messageMetrics.getAdditionalMetrics())
                            .containsAllEntriesOf(
                                Map.of(
                                    "int_test",
                                    42,
                                    "long_test",
                                    100000000000000L,
                                    "double_test",
                                    3.1415,
                                    "bool_test",
                                    true,
                                    "keyword_test",
                                    "foo",
                                    "string_test",
                                    "hello world",
                                    "json_test",
                                    "{\"message\": \"hello\"}"
                                )
                            );
                    });
            });
        }

        @Test
        void should_find_two_hits_with_webhook_and_additional_data() {
            var result = metricsV4Repository.searchMessageMetrics(
                queryContext,
                MessageMetricsQuery.builder()
                    .filter(
                        MessageMetricsQuery.Filter.builder()
                            .operation("subscribe")
                            .connectorType("entrypoint")
                            .connectorId("webhook")
                            .apiId("eec4f752-f4bc-4c63-bc70-9eaaa2be24d5")
                            .build()
                    )
                    .page(1)
                    .size(3)
                    .build()
            );

            SoftAssertions.assertSoftly(soft -> {
                soft.assertThat(result).isNotNull();
                soft.assertThat(result.total()).isEqualTo(2);
                soft.assertThat(result.data()).hasSize(2);
                soft
                    .assertThat(result.data())
                    .extracting(MessageMetrics::getCorrelationId)
                    .containsExactly("55138ad4-9987-4ecd-b2a5-0abe18692111", "8919324a-9c01-4e78-b027-b60ad9742441");
                soft
                    .assertThat(result.data())
                    .extracting(MessageMetrics::getRequestId)
                    .containsExactly("8919324a-9987-4ecd-b2a5-0abe18692111", "55138ad4-9c01-4e78-b027-b60ad9742441");
            });
        }

        @Test
        void should_find_one_hits_in_time_range() {
            var result = metricsV4Repository.searchMessageMetrics(
                queryContext,
                MessageMetricsQuery.builder()
                    .filter(
                        MessageMetricsQuery.Filter.builder()
                            .apiId("eec4f752-f4bc-4c63-bc70-9eaaa2be24d5")
                            .from(OffsetDateTime.parse(today + "T06:58:00.000Z").toInstant().toEpochMilli())
                            .to(OffsetDateTime.parse(today + "T06:59:00.000Z").toInstant().toEpochMilli())
                            .build()
                    )
                    .page(1)
                    .size(2)
                    .build()
            );

            SoftAssertions.assertSoftly(soft -> {
                soft.assertThat(result).isNotNull();
                soft.assertThat(result.data()).hasSize(1);
                soft
                    .assertThat(result.data())
                    .extracting(MessageMetrics::getCorrelationId)
                    .containsExactly("8919324a-9c01-4e78-b027-b60ad9742441");
                soft
                    .assertThat(result.data())
                    .extracting(MessageMetrics::getRequestId)
                    .containsExactly("55138ad4-9c01-4e78-b027-b60ad9742441");
            });
        }

        @Test
        void should_find_all_entrypoint() {
            var result = metricsV4Repository.searchMessageMetrics(
                queryContext,
                MessageMetricsQuery.builder()
                    .filter(MessageMetricsQuery.Filter.builder().connectorType("entrypoint").build())
                    .page(1)
                    .size(10)
                    .build()
            );
            assertThat(result).isNotNull();
            assertThat(result.total()).isEqualTo(9);
            assertThat(result.data()).hasSize(9);
        }

        @Test
        void should_find_all_endpoint_subscribe() {
            var result = metricsV4Repository.searchMessageMetrics(
                queryContext,
                MessageMetricsQuery.builder()
                    .filter(MessageMetricsQuery.Filter.builder().connectorType("endpoint").operation("subscribe").build())
                    .page(1)
                    .size(10)
                    .build()
            );
            assertThat(result).isNotNull();
            assertThat(result.total()).isEqualTo(3);
            assertThat(result.data()).hasSize(3);
        }

        @Test
        void should_find_all() {
            var result = metricsV4Repository.searchMessageMetrics(
                queryContext,
                MessageMetricsQuery.builder().filter(MessageMetricsQuery.Filter.builder().build()).page(1).size(20).build()
            );
            assertThat(result).isNotNull();
            assertThat(result.total()).isEqualTo(13);
            assertThat(result.data()).hasSize(13);
        }

        @Test
        void should_find_none() {
            var result = metricsV4Repository.searchMessageMetrics(
                queryContext,
                MessageMetricsQuery.builder()
                    .filter(
                        MessageMetricsQuery.Filter.builder()
                            .operation("subscribe")
                            .connectorType("entrypoint")
                            .connectorId("webhook")
                            .apiId("foo")
                            .build()
                    )
                    .page(1)
                    .size(10)
                    .build()
            );
            assertThat(result).isNotNull();
            assertThat(result.total()).isZero();
            assertThat(result.data()).isEmpty();
        }
    }

    @Nested
    class SearchWebhookMessageMetricsByStatusOrDiscarded {

        private static final String WEBHOOK_API = "webhook-discarded-api-001";

        @Test
        void should_find_only_discarded_messages() {
            assertThat(requestIds(Map.of("bool_webhook_discarded", List.of("true")), null)).containsExactly("discarded-msg-001");
        }

        @Test
        void should_find_messages_matching_the_status_only_as_before() {
            assertThat(requestIds(Map.of("int_webhook_resp-status", List.of("500")), null)).containsExactly("failed-msg-001");
        }

        @Test
        void should_find_no_message_when_status_and_discarded_must_both_match() {
            assertThat(
                requestIds(Map.of("int_webhook_resp-status", List.of("500"), "bool_webhook_discarded", List.of("true")), null)
            ).isEmpty();
        }

        @Test
        void should_find_messages_matching_the_status_or_discarded() {
            assertThat(
                requestIds(null, Map.of("int_webhook_resp-status", List.of("500"), "bool_webhook_discarded", List.of("true")))
            ).containsExactly("failed-msg-001", "discarded-msg-001");
        }

        @Test
        void should_still_and_the_other_filters_with_the_status_or_discarded_group() {
            var anyOf = Map.of("int_webhook_resp-status", List.of("500"), "bool_webhook_discarded", List.of("true"));

            assertThat(requestIds(Map.of("keyword_webhook_app-id", List.of("app-1")), anyOf)).containsExactly(
                "failed-msg-001",
                "discarded-msg-001"
            );
            assertThat(requestIds(Map.of("keyword_webhook_app-id", List.of("app-2")), anyOf)).isEmpty();
        }

        private List<String> requestIds(Map<String, List<String>> additional, Map<String, List<String>> anyAdditional) {
            var result = metricsV4Repository.searchMessageMetrics(
                queryContext,
                MessageMetricsQuery.builder()
                    .filter(
                        MessageMetricsQuery.Filter.builder()
                            .apiId(WEBHOOK_API)
                            .connectorId("webhook")
                            .additional(additional)
                            .anyAdditional(anyAdditional)
                            .build()
                    )
                    .page(1)
                    .size(10)
                    .build()
            );
            return result.data().stream().map(MessageMetrics::getRequestId).toList();
        }
    }

    @Nested
    class SearchConnectionLogErrorKeys {

        @Test
        void should_return_empty_list_when_no_logs_for_api() {
            var result = metricsV4Repository.searchConnectionLogErrorKeys(queryContext, List.of("non-existing-api-id"), null, null);

            assertThat(result).isEmpty();
        }

        @Test
        void should_return_distinct_error_keys_for_api() {
            var from = timeProvider.getNow().minus(1, ChronoUnit.DAYS).toEpochMilli();
            var to = timeProvider.getNow().plus(1, ChronoUnit.DAYS).toEpochMilli();

            var result = metricsV4Repository.searchConnectionLogErrorKeys(
                queryContext,
                List.of("f1608475-dd77-4603-a084-75dd775603e9"),
                from,
                to
            );

            assertThat(result)
                .hasSize(2)
                .containsExactlyInAnyOrder("GATEWAY_CLIENT_CONNECTION_ERROR", "NO_ENDPOINT_FOUND")
                .doesNotHaveDuplicates();
        }

        @Test
        void should_not_return_error_keys_from_other_apis() {
            var result = metricsV4Repository.searchConnectionLogErrorKeys(
                queryContext,
                List.of("4a6895d5-a1bc-4041-a895-d5a1bce041ae"),
                null,
                null
            );

            assertThat(result).isEmpty();
        }

        @Test
        void should_return_distinct_error_keys_of_every_given_api() {
            var from = timeProvider.getNow().minus(1, ChronoUnit.DAYS).toEpochMilli();
            var to = timeProvider.getNow().plus(1, ChronoUnit.DAYS).toEpochMilli();

            var result = metricsV4Repository.searchConnectionLogErrorKeys(
                queryContext,
                List.of("4a6895d5-a1bc-4041-a895-d5a1bce041ae", "f1608475-dd77-4603-a084-75dd775603e9"),
                from,
                to
            );

            assertThat(result).containsExactlyInAnyOrder("GATEWAY_CLIENT_CONNECTION_ERROR", "NO_ENDPOINT_FOUND");
        }

        @Test
        void should_return_no_error_key_when_no_api_is_given() {
            var from = timeProvider.getNow().minus(1, ChronoUnit.DAYS).toEpochMilli();
            var to = timeProvider.getNow().plus(1, ChronoUnit.DAYS).toEpochMilli();

            var result = metricsV4Repository.searchConnectionLogErrorKeys(queryContext, List.of(), from, to);

            assertThat(result).isEmpty();
        }
    }

    private LogResponse<Metrics> searchWithMaxResultWindow(int maxResultWindow, MetricsQuery query, List<DefinitionVersion> versions) {
        int previous = configuration.getMaxResultWindow();
        ReflectionTestUtils.setField(configuration, "maxResultWindow", maxResultWindow);
        try {
            return metricsV4Repository.searchMetrics(queryContext, query, versions);
        } finally {
            ReflectionTestUtils.setField(configuration, "maxResultWindow", previous);
        }
    }
}
