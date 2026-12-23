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
package io.gravitee.apim.infra.crud_service.log;

import static org.assertj.core.api.Assertions.as;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import io.gravitee.apim.core.log.model.SearchWindow;
import io.gravitee.common.http.HttpMethod;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.repository.analytics.AnalyticsException;
import io.gravitee.repository.analytics.engine.api.query.AdditionalMetricField;
import io.gravitee.repository.analytics.engine.api.query.Filter;
import io.gravitee.repository.analytics.engine.api.query.TrafficScope;
import io.gravitee.repository.common.query.QueryContext;
import io.gravitee.repository.log.v4.api.AnalyticsRepository;
import io.gravitee.repository.log.v4.api.LogRepository;
import io.gravitee.repository.log.v4.api.MetricsRepository;
import io.gravitee.repository.log.v4.model.LogResponse;
import io.gravitee.repository.log.v4.model.analytics.FilterValuesQuery;
import io.gravitee.repository.log.v4.model.analytics.FilterValuesResult;
import io.gravitee.repository.log.v4.model.connection.ConnectionLogDetail;
import io.gravitee.repository.log.v4.model.connection.ConnectionLogDetailQuery;
import io.gravitee.repository.log.v4.model.connection.ConnectionLogRequestIds;
import io.gravitee.repository.log.v4.model.connection.Metrics;
import io.gravitee.repository.log.v4.model.connection.MetricsQuery;
import io.gravitee.rest.api.model.analytics.SearchLogsFilters;
import io.gravitee.rest.api.model.analytics.SearchLogsFilters.AdditionalMetricCondition;
import io.gravitee.rest.api.model.common.PageableImpl;
import io.gravitee.rest.api.model.v4.log.SearchLogsResponse;
import io.gravitee.rest.api.model.v4.log.connection.BaseConnectionLog;
import io.gravitee.rest.api.service.common.GraviteeContext;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ConnectionLogsCrudServiceImplTest {

    LogRepository logRepository;

    ConnectionLogsCrudServiceImpl logCrudService;
    MetricsRepository metricsRepository;
    AnalyticsRepository analyticsRepository;

    @BeforeEach
    void setUp() {
        logRepository = mock(LogRepository.class);
        metricsRepository = mock(MetricsRepository.class);
        analyticsRepository = mock(AnalyticsRepository.class);
        logCrudService = new ConnectionLogsCrudServiceImpl(logRepository, metricsRepository, analyticsRepository);
    }

    @Nested
    class SearchApiConnectionLogDetail {

        @Test
        void should_search_api_connection_log_detail() throws AnalyticsException {
            when(logRepository.searchConnectionLogDetail(any(QueryContext.class), any())).thenReturn(
                Optional.of(ConnectionLogDetail.builder().build())
            );

            logCrudService.searchApiConnectionLog(GraviteeContext.getExecutionContext(), "apiId", "requestId");

            var captorQueryContext = ArgumentCaptor.forClass(QueryContext.class);
            var captorConnectionLogDetailQuery = ArgumentCaptor.forClass(ConnectionLogDetailQuery.class);
            verify(logRepository).searchConnectionLogDetail(captorQueryContext.capture(), captorConnectionLogDetailQuery.capture());

            final QueryContext queryContext = captorQueryContext.getValue();
            assertThat(queryContext.getOrgId()).isEqualTo("DEFAULT");
            assertThat(queryContext.getEnvId()).isEqualTo("DEFAULT");

            assertThat(captorConnectionLogDetailQuery.getValue()).isEqualTo(
                ConnectionLogDetailQuery.builder()
                    .filter(ConnectionLogDetailQuery.Filter.builder().apiIds(Set.of("apiId")).requestIds(Set.of("requestId")).build())
                    .build()
            );
        }

        @Test
        void should_return_empty_api_connection_log_detail() throws AnalyticsException {
            when(logRepository.searchConnectionLogDetail(any(QueryContext.class), any())).thenReturn(Optional.empty());

            assertThat(logCrudService.searchApiConnectionLog(GraviteeContext.getExecutionContext(), "apiId", "requestId")).isEmpty();
        }

        @Test
        void should_return_api_connection_log_detail() throws AnalyticsException {
            when(logRepository.searchConnectionLogDetail(any(QueryContext.class), any())).thenReturn(
                Optional.of(
                    ConnectionLogDetail.builder()
                        .timestamp("2023-10-27T07:41:39.317+02:00")
                        .apiId("apiId")
                        .requestId("requestId")
                        .clientIdentifier("8eec8b53-edae-4954-ac8b-53edae1954e4")
                        .requestEnded(true)
                        .entrypointRequest(
                            ConnectionLogDetail.Request.builder()
                                .method("GET")
                                .uri("/test?param=paramValue")
                                .headers(
                                    Map.of(
                                        "Accept-Encoding",
                                        List.of("gzip, deflate, br"),
                                        "Host",
                                        List.of("localhost:8082"),
                                        "X-Gravitee-Transaction-Id",
                                        List.of("e220afa7-4c77-4280-a0af-a74c7782801c"),
                                        "X-Gravitee-Request-Id",
                                        List.of("e220afa7-4c77-4280-a0af-a74c7782801c")
                                    )
                                )
                                .build()
                        )
                        .endpointRequest(
                            ConnectionLogDetail.Request.builder()
                                .method("GET")
                                .uri("")
                                .headers(
                                    Map.of(
                                        "Accept-Encoding",
                                        List.of("gzip, deflate, br"),
                                        "Host",
                                        List.of("localhost:8082"),
                                        "X-Gravitee-Request-Id",
                                        List.of("e220afa7-4c77-4280-a0af-a74c7782801c"),
                                        "X-Gravitee-Transaction-Id",
                                        List.of("e220afa7-4c77-4280-a0af-a74c7782801c")
                                    )
                                )
                                .build()
                        )
                        .entrypointResponse(
                            ConnectionLogDetail.Response.builder()
                                .status(200)
                                .headers(
                                    Map.of(
                                        "Content-Type",
                                        List.of("text/plain"),
                                        "X-Gravitee-Client-Identifier",
                                        List.of("8eec8b53-edae-4954-ac8b-53edae1954e4"),
                                        "X-Gravitee-Request-Id",
                                        List.of("e220afa7-4c77-4280-a0af-a74c7782801c"),
                                        "X-Gravitee-Transaction-Id",
                                        List.of("e220afa7-4c77-4280-a0af-a74c7782801c")
                                    )
                                )
                                .build()
                        )
                        .endpointResponse(ConnectionLogDetail.Response.builder().status(200).headers(Map.of()).build())
                        .build()
                )
            );

            var result = logCrudService.searchApiConnectionLog(GraviteeContext.getExecutionContext(), "apiId", "requestId");

            SoftAssertions.assertSoftly(soft -> {
                assertThat(result).hasValueSatisfying(connectionLogDetail -> {
                    assertThat(connectionLogDetail)
                        .hasFieldOrPropertyWithValue("apiId", "apiId")
                        .hasFieldOrPropertyWithValue("requestId", "requestId")
                        .hasFieldOrPropertyWithValue("timestamp", "2023-10-27T07:41:39.317+02:00")
                        .hasFieldOrPropertyWithValue("clientIdentifier", "8eec8b53-edae-4954-ac8b-53edae1954e4")
                        .hasFieldOrPropertyWithValue("requestEnded", true);
                    assertThat(connectionLogDetail.getEntrypointRequest())
                        .hasFieldOrPropertyWithValue("method", "GET")
                        .hasFieldOrPropertyWithValue("uri", "/test?param=paramValue")
                        .extracting(
                            io.gravitee.rest.api.model.v4.log.connection.ConnectionLogDetail.Request::getHeaders,
                            as(InstanceOfAssertFactories.map(String.class, List.class))
                        )
                        .containsAllEntriesOf(
                            Map.of(
                                "Accept-Encoding",
                                List.of("gzip, deflate, br"),
                                "Host",
                                List.of("localhost:8082"),
                                "X-Gravitee-Transaction-Id",
                                List.of("e220afa7-4c77-4280-a0af-a74c7782801c"),
                                "X-Gravitee-Request-Id",
                                List.of("e220afa7-4c77-4280-a0af-a74c7782801c")
                            )
                        );
                    assertThat(connectionLogDetail.getEndpointRequest())
                        .hasFieldOrPropertyWithValue("method", "GET")
                        .hasFieldOrPropertyWithValue("uri", "")
                        .extracting(
                            io.gravitee.rest.api.model.v4.log.connection.ConnectionLogDetail.Request::getHeaders,
                            as(InstanceOfAssertFactories.map(String.class, List.class))
                        )
                        .containsAllEntriesOf(
                            Map.of(
                                "Accept-Encoding",
                                List.of("gzip, deflate, br"),
                                "Host",
                                List.of("localhost:8082"),
                                "X-Gravitee-Request-Id",
                                List.of("e220afa7-4c77-4280-a0af-a74c7782801c"),
                                "X-Gravitee-Transaction-Id",
                                List.of("e220afa7-4c77-4280-a0af-a74c7782801c")
                            )
                        );
                    assertThat(connectionLogDetail.getEntrypointResponse())
                        .hasFieldOrPropertyWithValue("status", 200)
                        .extracting(
                            io.gravitee.rest.api.model.v4.log.connection.ConnectionLogDetail.Response::getHeaders,
                            as(InstanceOfAssertFactories.map(String.class, List.class))
                        )
                        .containsAllEntriesOf(
                            Map.of(
                                "Content-Type",
                                List.of("text/plain"),
                                "X-Gravitee-Client-Identifier",
                                List.of("8eec8b53-edae-4954-ac8b-53edae1954e4"),
                                "X-Gravitee-Request-Id",
                                List.of("e220afa7-4c77-4280-a0af-a74c7782801c"),
                                "X-Gravitee-Transaction-Id",
                                List.of("e220afa7-4c77-4280-a0af-a74c7782801c")
                            )
                        );
                    assertThat(connectionLogDetail.getEndpointResponse())
                        .hasFieldOrPropertyWithValue("status", 200)
                        .extracting(
                            io.gravitee.rest.api.model.v4.log.connection.ConnectionLogDetail.Response::getHeaders,
                            as(InstanceOfAssertFactories.map(String.class, List.class))
                        )
                        .isEmpty();
                });
            });
        }
    }

    @Nested
    class SearchApiConnectionLogsWithinAWindow {

        private MetricsQuery searchedQuery() throws AnalyticsException {
            var captor = ArgumentCaptor.forClass(MetricsQuery.class);
            verify(metricsRepository).searchMetrics(any(QueryContext.class), captor.capture(), eq(List.of(DefinitionVersion.V4)));
            return captor.getValue();
        }

        @Test
        void should_send_the_last_row_and_skip_the_count_of_an_export_window() throws AnalyticsException {
            when(metricsRepository.searchMetrics(any(QueryContext.class), any(), eq(List.of(DefinitionVersion.V4)))).thenReturn(
                new LogResponse<>(0, List.of(Metrics.builder().requestId("r-1").build()))
            );

            var result = logCrudService.searchApiConnectionLogs(
                GraviteeContext.getExecutionContext(),
                Set.of("api-1"),
                SearchLogsFilters.builder().from(0L).to(1L).build(),
                new PageableImpl(3, 1000),
                SearchWindow.export(2500),
                List.of(DefinitionVersion.V4)
            );

            assertThat(result.logs()).hasSize(1);
            var query = searchedQuery();
            assertThat(query.getPage()).isEqualTo(3);
            assertThat(query.getSize()).isEqualTo(1000);
            assertThat(query.getMaxRows()).isEqualTo(2500);
            assertThat(query.isCountTotal()).isFalse();
        }

        @Test
        void should_keep_the_search_without_a_window_unbounded_and_counted() throws AnalyticsException {
            when(metricsRepository.searchMetrics(any(QueryContext.class), any(), eq(List.of(DefinitionVersion.V4)))).thenReturn(
                new LogResponse<>(0, List.of())
            );

            logCrudService.searchApiConnectionLogs(
                GraviteeContext.getExecutionContext(),
                Set.of("api-1"),
                SearchLogsFilters.builder().from(0L).to(1L).build(),
                new PageableImpl(1, 20),
                List.of(DefinitionVersion.V4)
            );

            var query = searchedQuery();
            assertThat(query.getMaxRows()).isNull();
            assertThat(query.isCountTotal()).isTrue();
        }

        @Test
        void should_cut_a_body_text_search_at_the_last_row_like_any_search() throws AnalyticsException {
            when(logRepository.searchConnectionLogRequestIds(any(QueryContext.class), any(), eq(List.of(DefinitionVersion.V4)))).thenReturn(
                new ConnectionLogRequestIds(List.of("r-2", "r-1"), true)
            );
            when(metricsRepository.searchMetrics(any(QueryContext.class), any(), eq(List.of(DefinitionVersion.V4)))).thenReturn(
                new LogResponse<>(0, List.of(Metrics.builder().requestId("r-1").build()))
            );

            logCrudService.searchApiConnectionLogs(
                GraviteeContext.getExecutionContext(),
                Set.of("api-1"),
                SearchLogsFilters.builder().from(0L).to(1L).bodyText("needle").build(),
                new PageableImpl(3, 1000),
                SearchWindow.export(2500),
                List.of(DefinitionVersion.V4)
            );

            var query = searchedQuery();
            assertThat(query.getPage()).isEqualTo(3);
            assertThat(query.getSize()).isEqualTo(1000);
            assertThat(query.getMaxRows()).isEqualTo(2500);
            assertThat(query.isCountTotal()).isFalse();
            assertThat(query.getFilter().getRequestIds()).containsExactlyInAnyOrder("r-1", "r-2");
        }

        @Test
        void should_search_the_metrics_alone_as_asked_when_no_body_text_is_given() throws AnalyticsException {
            when(metricsRepository.searchMetrics(any(QueryContext.class), any(), eq(List.of(DefinitionVersion.V4)))).thenReturn(
                new LogResponse<>(42, List.of(Metrics.builder().requestId("r-1").build()))
            );

            var result = logCrudService.searchApiConnectionLogs(
                GraviteeContext.getExecutionContext(),
                Set.of("api-1"),
                SearchLogsFilters.builder().from(0L).to(1L).statuses(Set.of(500)).build(),
                new PageableImpl(3, 20),
                SearchWindow.UNBOUNDED,
                List.of(DefinitionVersion.V4)
            );

            assertThat(searchedQuery())
                .usingRecursiveComparison()
                .isEqualTo(
                    MetricsQuery.builder()
                        .page(3)
                        .size(20)
                        .countTotal(true)
                        .filter(MetricsQuery.Filter.builder().from(0L).to(1L).apiIds(Set.of("api-1")).statuses(Set.of(500)).build())
                        .build()
                );
            assertThat(result.total()).isEqualTo(42);
            assertThat(result.totalIsLowerBound()).isFalse();
            verifyNoInteractions(logRepository, analyticsRepository);
        }
    }

    @Nested
    class SearchApiConnectionLogsWithBodyText {

        private void bodyMatches(ConnectionLogRequestIds requestIds) throws AnalyticsException {
            when(logRepository.searchConnectionLogRequestIds(any(QueryContext.class), any(), eq(List.of(DefinitionVersion.V4)))).thenReturn(
                requestIds
            );
        }

        private ConnectionLogDetailQuery.Filter bodySearchFilter() throws AnalyticsException {
            var captor = ArgumentCaptor.forClass(ConnectionLogDetailQuery.Filter.class);
            verify(logRepository).searchConnectionLogRequestIds(
                any(QueryContext.class),
                captor.capture(),
                eq(List.of(DefinitionVersion.V4))
            );
            return captor.getValue();
        }

        private MetricsQuery metricsQuery() throws AnalyticsException {
            var captor = ArgumentCaptor.forClass(MetricsQuery.class);
            verify(metricsRepository).searchMetrics(any(QueryContext.class), captor.capture(), eq(List.of(DefinitionVersion.V4)));
            return captor.getValue();
        }

        private void metricsFound(LogResponse<Metrics> response) throws AnalyticsException {
            when(metricsRepository.searchMetrics(any(QueryContext.class), any(), eq(List.of(DefinitionVersion.V4)))).thenReturn(response);
        }

        private SearchLogsResponse<BaseConnectionLog> search(SearchLogsFilters filters, PageableImpl pageable) {
            return logCrudService.searchApiConnectionLogs(
                GraviteeContext.getExecutionContext(),
                Set.of("api-1"),
                filters,
                pageable,
                List.of(DefinitionVersion.V4)
            );
        }

        @Test
        void should_return_empty_when_no_body_text_matches() throws AnalyticsException {
            bodyMatches(ConnectionLogRequestIds.NONE);

            var result = search(SearchLogsFilters.builder().from(0L).to(1L).bodyText("needle").build(), new PageableImpl(1, 10));

            assertThat(result.total()).isZero();
            assertThat(result.logs()).isEmpty();
            verify(metricsRepository, never()).searchMetrics(any(), any(), any());
        }

        @Test
        void should_search_the_metrics_of_the_body_matches_with_the_callers_page() throws AnalyticsException {
            bodyMatches(new ConnectionLogRequestIds(List.of("r-2", "r-1"), true));
            metricsFound(new LogResponse<>(12, List.of(Metrics.builder().requestId("r-1").build())));

            var result = search(SearchLogsFilters.builder().from(0L).to(1L).bodyText("needle").build(), new PageableImpl(3, 5));

            var bodySearch = bodySearchFilter();
            assertThat(bodySearch.getBodyText()).isEqualTo("needle");
            assertThat(bodySearch.getApiIds()).containsExactly("api-1");
            var query = metricsQuery();
            assertThat(query.getFilter().getRequestIds()).containsExactlyInAnyOrder("r-1", "r-2");
            assertThat(query.getPage()).isEqualTo(3);
            assertThat(query.getSize()).isEqualTo(5);
            assertThat(query.isCountTotal()).isTrue();
            assertThat(result.total()).isEqualTo(12);
            assertThat(result.logs()).hasSize(1);
            assertThat(result.totalIsLowerBound()).isFalse();
        }

        @Test
        void should_count_a_lower_bound_when_older_body_matches_are_out_of_reach() throws AnalyticsException {
            bodyMatches(new ConnectionLogRequestIds(List.of("r-2", "r-1"), false));
            metricsFound(new LogResponse<>(2, List.of(Metrics.builder().requestId("r-2").build())));

            var result = search(SearchLogsFilters.builder().from(0L).to(1L).bodyText("needle").build(), new PageableImpl(1, 1));

            assertThat(result.total()).isEqualTo(2);
            assertThat(result.totalIsLowerBound()).isTrue();
        }

        @Test
        void should_keep_the_lower_bound_of_a_count_cut_at_the_result_window() throws AnalyticsException {
            bodyMatches(new ConnectionLogRequestIds(List.of("r-1"), true));
            metricsFound(LogResponse.lowerBound(10_000, List.of(Metrics.builder().requestId("r-1").build())));

            var result = search(SearchLogsFilters.builder().from(0L).to(1L).bodyText("needle").build(), new PageableImpl(1, 10));

            assertThat(result.total()).isEqualTo(10_000);
            assertThat(result.totalIsLowerBound()).isTrue();
        }

        /**
         * Request bodies carry no entrypoint, so the body match cannot apply a traffic scope: it only searches the
         * APIs of the module's kinds and those with calls through an entrypoint adding one, never every readable API.
         */
        @Test
        void should_search_the_bodies_of_the_apis_the_traffic_scope_can_select_only() throws AnalyticsException {
            when(analyticsRepository.searchFilterValues(any(QueryContext.class), any())).thenReturn(
                new FilterValuesResult(List.of("orders"), null, 1)
            );
            bodyMatches(ConnectionLogRequestIds.NONE);

            logCrudService.searchApiConnectionLogs(
                GraviteeContext.getExecutionContext(),
                Set.of("studio", "orders", "petstore"),
                SearchLogsFilters.builder()
                    .from(0L)
                    .to(1L)
                    .bodyText("needle")
                    .trafficScope(new SearchLogsFilters.TrafficScope(Set.of("studio"), Set.of("mcp")))
                    .build(),
                new PageableImpl(1, 10),
                List.of(DefinitionVersion.V4)
            );

            var valuesCaptor = ArgumentCaptor.forClass(FilterValuesQuery.class);
            verify(analyticsRepository).searchFilterValues(any(QueryContext.class), valuesCaptor.capture());
            assertThat(valuesCaptor.getValue().apiIds()).containsExactlyInAnyOrder("orders", "petstore");
            assertThat(valuesCaptor.getValue().trafficScope()).isEqualTo(new TrafficScope(Set.of(), Set.of("mcp")));
            assertThat(bodySearchFilter().getApiIds()).containsExactlyInAnyOrder("studio", "orders");
        }

        @Test
        void should_find_nothing_without_reading_the_bodies_when_the_traffic_scope_keeps_no_api() throws AnalyticsException {
            when(analyticsRepository.searchFilterValues(any(QueryContext.class), any())).thenReturn(
                new FilterValuesResult(List.of(), null, 0)
            );

            var result = logCrudService.searchApiConnectionLogs(
                GraviteeContext.getExecutionContext(),
                Set.of("orders", "petstore"),
                SearchLogsFilters.builder()
                    .from(0L)
                    .to(1L)
                    .bodyText("needle")
                    .trafficScope(new SearchLogsFilters.TrafficScope(Set.of("studio"), Set.of("mcp")))
                    .build(),
                new PageableImpl(1, 10),
                List.of(DefinitionVersion.V4)
            );

            assertThat(result.total()).isZero();
            assertThat(result.logs()).isEmpty();
            assertThat(result.totalIsLowerBound()).isFalse();
            verify(logRepository, never()).searchConnectionLogRequestIds(any(), any(), any());
            verify(metricsRepository, never()).searchMetrics(any(QueryContext.class), any(), any());
        }

        @Test
        void should_find_nothing_without_reading_the_bodies_when_no_api_is_searched() throws AnalyticsException {
            var result = logCrudService.searchApiConnectionLogs(
                GraviteeContext.getExecutionContext(),
                Set.of(),
                SearchLogsFilters.builder().from(0L).to(1L).bodyText("needle").build(),
                new PageableImpl(1, 10),
                List.of(DefinitionVersion.V4)
            );

            assertThat(result.total()).isZero();
            assertThat(result.logs()).isEmpty();
            assertThat(result.totalIsLowerBound()).isFalse();
            verify(logRepository, never()).searchConnectionLogRequestIds(any(), any(), any());
            verify(metricsRepository, never()).searchMetrics(any(QueryContext.class), any(), any());
        }

        @Test
        void should_search_every_apis_bodies_when_the_search_names_no_api_set() throws AnalyticsException {
            bodyMatches(ConnectionLogRequestIds.NONE);

            var result = logCrudService.searchApiConnectionLogs(
                GraviteeContext.getExecutionContext(),
                SearchLogsFilters.builder().from(0L).to(1L).bodyText("needle").build(),
                new PageableImpl(1, 10),
                List.of(DefinitionVersion.V4)
            );

            assertThat(result.total()).isZero();
            assertThat(bodySearchFilter().getApiIds()).isNull();
        }

        @Test
        void should_skip_the_body_search_when_body_text_is_blank() throws AnalyticsException {
            metricsFound(new LogResponse<>(0, List.of()));

            search(SearchLogsFilters.builder().from(0L).to(1L).bodyText("").build(), new PageableImpl(1, 10));

            verify(logRepository, never()).searchConnectionLogRequestIds(any(), any(), any());
            verify(metricsRepository).searchMetrics(any(QueryContext.class), any(), eq(List.of(DefinitionVersion.V4)));
        }

        @Test
        void should_skip_the_body_search_when_body_text_is_null() throws AnalyticsException {
            metricsFound(new LogResponse<>(0, List.of()));

            search(SearchLogsFilters.builder().from(0L).to(1L).bodyText(null).build(), new PageableImpl(1, 10));

            verify(logRepository, never()).searchConnectionLogRequestIds(any(), any(), any());
            verify(metricsRepository).searchMetrics(any(QueryContext.class), any(), eq(List.of(DefinitionVersion.V4)));
        }

        @Test
        void should_narrow_the_body_search_to_the_applications_and_plans_asked() throws AnalyticsException {
            bodyMatches(new ConnectionLogRequestIds(List.of("r-1"), true));
            metricsFound(new LogResponse<>(1, List.of(Metrics.builder().requestId("r-1").build())));

            var result = search(
                SearchLogsFilters.builder()
                    .from(0L)
                    .to(1L)
                    .bodyText("needle")
                    .applicationIds(Set.of("app-1"))
                    .planIds(Set.of("plan-1"))
                    .statuses(Set.of(500))
                    .build(),
                new PageableImpl(1, 10)
            );

            assertThat(bodySearchFilter()).isEqualTo(
                ConnectionLogDetailQuery.Filter.builder()
                    .from(0L)
                    .to(1L)
                    .apiIds(Set.of("api-1"))
                    .applicationIds(Set.of("app-1"))
                    .planIds(Set.of("plan-1"))
                    .bodyText("needle")
                    .build()
            );
            assertThat(result.total()).isEqualTo(1);
            assertThat(result.totalIsLowerBound()).isFalse();
        }

        @Test
        void should_not_pass_metric_fields_to_v4_log_filter_when_combined_with_statuses() throws AnalyticsException {
            bodyMatches(new ConnectionLogRequestIds(List.of("r-1"), true));
            metricsFound(new LogResponse<>(1, List.of(Metrics.builder().requestId("r-1").build())));

            search(
                SearchLogsFilters.builder()
                    .from(0L)
                    .to(1L)
                    .bodyText("needle")
                    .statuses(Set.of(200))
                    .methods(Set.of(HttpMethod.GET))
                    .uri("/test")
                    .build(),
                new PageableImpl(1, 10)
            );

            var logFilter = bodySearchFilter();
            assertThat(logFilter.getBodyText()).isEqualTo("needle");
            assertThat(logFilter.getApiIds()).containsExactly("api-1");
            assertThat(logFilter.getStatuses()).isNull();
            assertThat(logFilter.getMethods()).isNull();
            assertThat(logFilter.getUri()).isNull();

            var metricsFilter = metricsQuery().getFilter();
            assertThat(metricsFilter.getStatuses()).containsExactly(200);
            assertThat(metricsFilter.getMethods()).containsExactly(HttpMethod.GET);
            assertThat(metricsFilter.getUri()).isEqualTo("/test");
            assertThat(metricsFilter.getRequestIds()).containsExactly("r-1");
        }

        @Test
        void should_pass_an_endpoint_prefix_to_the_metrics_search_only() throws AnalyticsException {
            bodyMatches(new ConnectionLogRequestIds(List.of("r-1"), true));
            metricsFound(new LogResponse<>(1, List.of(Metrics.builder().requestId("r-1").build())));

            search(
                SearchLogsFilters.builder().from(0L).to(1L).bodyText("needle").endpoint("https://backend.example.com").build(),
                new PageableImpl(1, 10)
            );

            assertThat(bodySearchFilter().getUri()).isNull();
            assertThat(metricsQuery().getFilter().getUri()).isNull();
            assertThat(metricsQuery().getFilter().getEndpoint()).isEqualTo("https://backend.example.com");
        }

        @Test
        void should_pass_dashboard_dimensions_to_the_metrics_search_only() throws AnalyticsException {
            bodyMatches(new ConnectionLogRequestIds(List.of("r-1"), true));
            metricsFound(new LogResponse<>(1, List.of(Metrics.builder().requestId("r-1").build())));

            search(
                SearchLogsFilters.builder()
                    .from(0L)
                    .to(1L)
                    .bodyText("needle")
                    .dimensions(
                        List.of(
                            new SearchLogsFilters.DimensionCondition(
                                "CONSUMER_IP",
                                SearchLogsFilters.DimensionCondition.Operator.EQ,
                                List.of("10.0.0.8")
                            ),
                            new SearchLogsFilters.DimensionCondition(
                                "HTTP_PATH",
                                SearchLogsFilters.DimensionCondition.Operator.EQ,
                                List.of("/orders")
                            )
                        )
                    )
                    .build(),
                new PageableImpl(1, 10)
            );

            assertThat(bodySearchFilter().getUri()).isNull();
            assertThat(metricsQuery().getFilter().getUri()).isNull();
            assertThat(metricsQuery().getFilter().getEndpoint()).isNull();
            assertThat(metricsQuery().getFilter().getDimensions()).containsExactly(
                new MetricsQuery.Filter.DimensionCondition("CONSUMER_IP", Filter.Operator.EQ, List.of("10.0.0.8")),
                new MetricsQuery.Filter.DimensionCondition("HTTP_PATH", Filter.Operator.EQ, List.of("/orders"))
            );
        }
    }

    @Nested
    class SearchApplicationConnectionLogs {

        @Test
        void should_search_connection_logs_with_empty_query() throws AnalyticsException {
            when(
                metricsRepository.searchMetrics(any(QueryContext.class), any(), eq(List.of(DefinitionVersion.V2, DefinitionVersion.V4)))
            ).thenReturn(new LogResponse<>(1, List.of()));

            logCrudService.searchApplicationConnectionLogs(
                GraviteeContext.getExecutionContext(),
                "application-id",
                SearchLogsFilters.builder().build(),
                new PageableImpl(1, 20)
            );

            var captorQueryContext = ArgumentCaptor.forClass(QueryContext.class);
            var captorMetricsQuery = ArgumentCaptor.forClass(MetricsQuery.class);
            verify(metricsRepository).searchMetrics(
                captorQueryContext.capture(),
                captorMetricsQuery.capture(),
                eq(List.of(DefinitionVersion.V2, DefinitionVersion.V4))
            );

            final QueryContext queryContext = captorQueryContext.getValue();
            assertThat(queryContext.getOrgId()).isEqualTo("DEFAULT");
            assertThat(queryContext.getEnvId()).isEqualTo("DEFAULT");

            assertThat(captorMetricsQuery.getValue()).isEqualTo(
                MetricsQuery.builder().filter(MetricsQuery.Filter.builder().applicationIds(Set.of("application-id")).build()).build()
            );
        }

        @Test
        void should_search_connection_logs_with_query() throws AnalyticsException {
            when(
                metricsRepository.searchMetrics(any(QueryContext.class), any(), eq(List.of(DefinitionVersion.V2, DefinitionVersion.V4)))
            ).thenReturn(new LogResponse<>(1, List.of()));

            logCrudService.searchApplicationConnectionLogs(
                GraviteeContext.getExecutionContext(),
                "application-id",
                SearchLogsFilters.builder()
                    .to(1L)
                    .from(0L)
                    .apiIds(Set.of("api-1"))
                    .applicationIds(Set.of("app-1"))
                    .entrypointIds(Set.of("entrypoint-id"))
                    .planIds(Set.of("plan-1"))
                    .methods(Set.of(HttpMethod.GET))
                    .statuses(Set.of(3))
                    .errorKeys(Set.of("GATEWAY_OAUTH2_ACCESS_DENIED"))
                    .tenants(Set.of("tenant-1"))
                    .build(),
                new PageableImpl(1, 20)
            );

            var captorQueryContext = ArgumentCaptor.forClass(QueryContext.class);
            var captorMetricsQuery = ArgumentCaptor.forClass(MetricsQuery.class);
            verify(metricsRepository).searchMetrics(
                captorQueryContext.capture(),
                captorMetricsQuery.capture(),
                eq(List.of(DefinitionVersion.V2, DefinitionVersion.V4))
            );

            final QueryContext queryContext = captorQueryContext.getValue();
            assertThat(queryContext.getOrgId()).isEqualTo("DEFAULT");
            assertThat(queryContext.getEnvId()).isEqualTo("DEFAULT");

            assertThat(captorMetricsQuery.getValue()).isEqualTo(
                MetricsQuery.builder()
                    .filter(
                        MetricsQuery.Filter.builder()
                            .to(1L)
                            .from(0L)
                            .apiIds(Set.of("api-1"))
                            .applicationIds(Set.of("application-id"))
                            .entrypointIds(Set.of("entrypoint-id"))
                            .planIds(Set.of("plan-1"))
                            .methods(Set.of(HttpMethod.GET))
                            .statuses(Set.of(3))
                            .errorKeys(Set.of("GATEWAY_OAUTH2_ACCESS_DENIED"))
                            .tenants(Set.of("tenant-1"))
                            .build()
                    )
                    .build()
            );
        }

        private static final List<DefinitionVersion> V2_AND_V4 = List.of(DefinitionVersion.V2, DefinitionVersion.V4);

        private static SearchLogsFilters bodyTextFilters() {
            return SearchLogsFilters.builder()
                .to(1L)
                .from(0L)
                .apiIds(Set.of("api-1"))
                .applicationIds(Set.of("app-1"))
                .entrypointIds(Set.of("entrypoint-id"))
                .planIds(Set.of("plan-1"))
                .methods(Set.of(HttpMethod.GET))
                .statuses(Set.of(3))
                .bodyText("curl")
                .build();
        }

        @Test
        void should_search_only_the_bodies_of_the_application_and_plans_when_no_body_text_matches() throws AnalyticsException {
            when(logRepository.searchConnectionLogRequestIds(any(QueryContext.class), any(), eq(V2_AND_V4))).thenReturn(
                ConnectionLogRequestIds.NONE
            );

            var result = logCrudService.searchApplicationConnectionLogs(
                GraviteeContext.getExecutionContext(),
                "application-id",
                bodyTextFilters(),
                new PageableImpl(1, 3)
            );

            var queryContextCaptor = ArgumentCaptor.forClass(QueryContext.class);
            var filterCaptor = ArgumentCaptor.forClass(ConnectionLogDetailQuery.Filter.class);
            verify(logRepository).searchConnectionLogRequestIds(queryContextCaptor.capture(), filterCaptor.capture(), eq(V2_AND_V4));
            verify(metricsRepository, never()).searchMetrics(any(), any(), any());

            assertThat(queryContextCaptor.getValue().getOrgId()).isEqualTo("DEFAULT");
            assertThat(queryContextCaptor.getValue().getEnvId()).isEqualTo("DEFAULT");
            assertThat(filterCaptor.getValue()).isEqualTo(
                ConnectionLogDetailQuery.Filter.builder()
                    .to(1L)
                    .from(0L)
                    .apiIds(Set.of("api-1"))
                    .applicationIds(Set.of("application-id"))
                    .planIds(Set.of("plan-1"))
                    .bodyText("curl")
                    .build()
            );
            assertThat(result.total()).isZero();
        }

        @Test
        void should_search_the_metrics_of_the_body_matches_with_the_callers_page() throws AnalyticsException {
            when(logRepository.searchConnectionLogRequestIds(any(QueryContext.class), any(), eq(V2_AND_V4))).thenReturn(
                new ConnectionLogRequestIds(List.of("r-3", "r-2", "r-1"), true)
            );
            when(metricsRepository.searchMetrics(any(QueryContext.class), any(), eq(V2_AND_V4))).thenReturn(
                new LogResponse<>(3, List.of(Metrics.builder().requestId("r-3").build()))
            );

            var result = logCrudService.searchApplicationConnectionLogs(
                GraviteeContext.getExecutionContext(),
                "application-id",
                bodyTextFilters(),
                new PageableImpl(3, 1)
            );

            var metricsQueryCaptor = ArgumentCaptor.forClass(MetricsQuery.class);
            verify(metricsRepository).searchMetrics(any(QueryContext.class), metricsQueryCaptor.capture(), eq(V2_AND_V4));
            assertThat(metricsQueryCaptor.getValue()).isEqualTo(
                MetricsQuery.builder()
                    .filter(
                        MetricsQuery.Filter.builder()
                            .to(1L)
                            .from(0L)
                            .apiIds(Set.of("api-1"))
                            .applicationIds(Set.of("application-id"))
                            .entrypointIds(Set.of("entrypoint-id"))
                            .planIds(Set.of("plan-1"))
                            .methods(Set.of(HttpMethod.GET))
                            .statuses(Set.of(3))
                            .requestIds(Set.of("r-1", "r-2", "r-3"))
                            .build()
                    )
                    .page(3)
                    .size(1)
                    .build()
            );
            assertThat(result.total()).isEqualTo(3);
            assertThat(result.totalIsLowerBound()).isFalse();
        }

        @Test
        void should_count_a_lower_bound_when_older_body_matches_are_out_of_reach() throws AnalyticsException {
            when(logRepository.searchConnectionLogRequestIds(any(QueryContext.class), any(), eq(V2_AND_V4))).thenReturn(
                new ConnectionLogRequestIds(List.of("r-3", "r-2", "r-1"), false)
            );
            when(metricsRepository.searchMetrics(any(QueryContext.class), any(), eq(V2_AND_V4))).thenReturn(
                new LogResponse<>(3, List.of(Metrics.builder().requestId("r-3").build()))
            );

            var result = logCrudService.searchApplicationConnectionLogs(
                GraviteeContext.getExecutionContext(),
                "application-id",
                bodyTextFilters(),
                new PageableImpl(1, 1)
            );

            assertThat(result.total()).isEqualTo(3);
            assertThat(result.totalIsLowerBound()).isTrue();
        }
    }

    @Nested
    class SearchApiConnectionLogsEntrypointScope {

        @Test
        void should_pass_the_entrypoint_scope_to_the_metrics_query() throws AnalyticsException {
            when(metricsRepository.searchMetrics(any(QueryContext.class), any(), eq(List.of(DefinitionVersion.V4)))).thenReturn(
                new LogResponse<>(0, List.of())
            );

            logCrudService.searchApiConnectionLogs(
                GraviteeContext.getExecutionContext(),
                Set.of("api-1"),
                SearchLogsFilters.builder()
                    .from(0L)
                    .to(1L)
                    .entrypointScope(SearchLogsFilters.EntrypointScope.exactly(List.of("mcp-studio", "(none)")))
                    .build(),
                new PageableImpl(1, 10),
                List.of(DefinitionVersion.V4)
            );

            var metricsCaptor = ArgumentCaptor.forClass(MetricsQuery.class);
            verify(metricsRepository).searchMetrics(any(QueryContext.class), metricsCaptor.capture(), eq(List.of(DefinitionVersion.V4)));
            assertThat(metricsCaptor.getValue().getFilter().getEntrypointScope()).isEqualTo(
                new MetricsQuery.Filter.EntrypointScope(MetricsQuery.Filter.EntrypointScope.Kind.EXACTLY, List.of("mcp-studio", "(none)"))
            );
        }

        @Test
        void should_pass_the_traffic_scope_to_the_metrics_query() throws AnalyticsException {
            when(metricsRepository.searchMetrics(any(QueryContext.class), any(), eq(List.of(DefinitionVersion.V4)))).thenReturn(
                new LogResponse<>(0, List.of())
            );

            logCrudService.searchApiConnectionLogs(
                GraviteeContext.getExecutionContext(),
                Set.of("studio", "orders"),
                SearchLogsFilters.builder()
                    .from(0L)
                    .to(1L)
                    .trafficScope(new SearchLogsFilters.TrafficScope(Set.of("studio"), Set.of("mcp")))
                    .build(),
                new PageableImpl(1, 10),
                List.of(DefinitionVersion.V4)
            );

            var metricsCaptor = ArgumentCaptor.forClass(MetricsQuery.class);
            verify(metricsRepository).searchMetrics(any(QueryContext.class), metricsCaptor.capture(), eq(List.of(DefinitionVersion.V4)));
            assertThat(metricsCaptor.getValue().getFilter().getTrafficScope()).isEqualTo(new TrafficScope(Set.of("studio"), Set.of("mcp")));
        }
    }

    @Nested
    class AdditionalMetricConditions {

        private static final List<AdditionalMetricCondition> CONDITIONS = List.of(
            new AdditionalMetricCondition(
                "additional-metrics.keyword_fraud-check_tier",
                AdditionalMetricCondition.Operator.IN,
                List.of("high", "medium")
            ),
            new AdditionalMetricCondition("additional-metrics.long_failover_count", AdditionalMetricCondition.Operator.GTE, List.of("1")),
            new AdditionalMetricCondition("additional-metrics.long_failover_count", AdditionalMetricCondition.Operator.LTE, List.of("2"))
        );

        private static final List<MetricsQuery.Filter.AdditionalMetricCondition> EXPECTED = List.of(
            new MetricsQuery.Filter.AdditionalMetricCondition(
                new AdditionalMetricField(AdditionalMetricField.ValueType.KEYWORD, "keyword_fraud-check_tier"),
                Filter.Operator.IN,
                List.of("high", "medium")
            ),
            new MetricsQuery.Filter.AdditionalMetricCondition(
                new AdditionalMetricField(AdditionalMetricField.ValueType.LONG, "long_failover_count"),
                Filter.Operator.GTE,
                List.of("1")
            ),
            new MetricsQuery.Filter.AdditionalMetricCondition(
                new AdditionalMetricField(AdditionalMetricField.ValueType.LONG, "long_failover_count"),
                Filter.Operator.LTE,
                List.of("2")
            )
        );

        @Test
        void should_read_each_name_into_the_field_it_designates_on_the_request_search() throws AnalyticsException {
            when(metricsRepository.searchMetrics(any(QueryContext.class), any(), eq(List.of(DefinitionVersion.V4)))).thenReturn(
                new LogResponse<>(0, List.of())
            );

            logCrudService.searchApiConnectionLogs(
                GraviteeContext.getExecutionContext(),
                Set.of("api-1"),
                SearchLogsFilters.builder().from(0L).to(1L).additionalMetrics(CONDITIONS).build(),
                new PageableImpl(1, 10),
                List.of(DefinitionVersion.V4)
            );

            var metricsCaptor = ArgumentCaptor.forClass(MetricsQuery.class);
            verify(metricsRepository).searchMetrics(any(QueryContext.class), metricsCaptor.capture(), eq(List.of(DefinitionVersion.V4)));
            assertThat(metricsCaptor.getValue().getFilter().getAdditionalMetrics()).containsExactlyElementsOf(EXPECTED);
        }

        @Test
        void should_apply_them_to_the_requests_a_body_search_found() throws AnalyticsException {
            when(logRepository.searchConnectionLogRequestIds(any(QueryContext.class), any(), eq(List.of(DefinitionVersion.V4)))).thenReturn(
                new ConnectionLogRequestIds(List.of("r-1"), true)
            );
            when(metricsRepository.searchMetrics(any(QueryContext.class), any(), eq(List.of(DefinitionVersion.V4)))).thenReturn(
                new LogResponse<>(1, List.of(Metrics.builder().requestId("r-1").build()))
            );

            logCrudService.searchApiConnectionLogs(
                GraviteeContext.getExecutionContext(),
                Set.of("api-1"),
                SearchLogsFilters.builder().from(0L).to(1L).bodyText("needle").additionalMetrics(CONDITIONS).build(),
                new PageableImpl(1, 10),
                List.of(DefinitionVersion.V4)
            );

            var metricsCaptor = ArgumentCaptor.forClass(MetricsQuery.class);
            verify(metricsRepository).searchMetrics(any(QueryContext.class), metricsCaptor.capture(), eq(List.of(DefinitionVersion.V4)));
            assertThat(metricsCaptor.getValue().getFilter().getRequestIds()).containsExactly("r-1");
            assertThat(metricsCaptor.getValue().getFilter().getAdditionalMetrics()).containsExactlyElementsOf(EXPECTED);
        }

        @Test
        void should_read_a_custom_name_into_the_keyword_field_under_the_custom_root() throws AnalyticsException {
            when(metricsRepository.searchMetrics(any(QueryContext.class), any(), eq(List.of(DefinitionVersion.V4)))).thenReturn(
                new LogResponse<>(0, List.of())
            );
            var fraudTier = new AdditionalMetricCondition("custom.fraud-tier", AdditionalMetricCondition.Operator.IN, List.of("high"));

            logCrudService.searchApiConnectionLogs(
                GraviteeContext.getExecutionContext(),
                Set.of("api-1"),
                SearchLogsFilters.builder().from(0L).to(1L).additionalMetrics(List.of(fraudTier)).build(),
                new PageableImpl(1, 10),
                List.of(DefinitionVersion.V4)
            );

            var metricsCaptor = ArgumentCaptor.forClass(MetricsQuery.class);
            verify(metricsRepository).searchMetrics(any(QueryContext.class), metricsCaptor.capture(), eq(List.of(DefinitionVersion.V4)));
            var field = new AdditionalMetricField(AdditionalMetricField.Root.CUSTOM, AdditionalMetricField.ValueType.KEYWORD, "fraud-tier");
            assertThat(metricsCaptor.getValue().getFilter().getAdditionalMetrics()).containsExactly(
                new MetricsQuery.Filter.AdditionalMetricCondition(field, Filter.Operator.IN, List.of("high"))
            );
            assertThat(field.name()).isEqualTo("custom.fraud-tier");
        }

        @Test
        void should_leave_the_metrics_query_without_conditions_when_none_is_given() throws AnalyticsException {
            when(metricsRepository.searchMetrics(any(QueryContext.class), any(), eq(List.of(DefinitionVersion.V4)))).thenReturn(
                new LogResponse<>(0, List.of())
            );

            logCrudService.searchApiConnectionLogs(
                GraviteeContext.getExecutionContext(),
                Set.of("api-1"),
                SearchLogsFilters.builder().from(0L).to(1L).build(),
                new PageableImpl(1, 10),
                List.of(DefinitionVersion.V4)
            );

            var metricsCaptor = ArgumentCaptor.forClass(MetricsQuery.class);
            verify(metricsRepository).searchMetrics(any(QueryContext.class), metricsCaptor.capture(), eq(List.of(DefinitionVersion.V4)));
            assertThat(metricsCaptor.getValue().getFilter().getAdditionalMetrics()).isNull();
        }

        @Test
        void should_refuse_a_name_outside_the_grammar() {
            var malformed = new AdditionalMetricCondition(
                "additional-metrics.keyword_bad\"name",
                AdditionalMetricCondition.Operator.EQ,
                List.of("x")
            );

            assertThatThrownBy(() ->
                logCrudService.searchApiConnectionLogs(
                    GraviteeContext.getExecutionContext(),
                    Set.of("api-1"),
                    SearchLogsFilters.builder().from(0L).to(1L).additionalMetrics(List.of(malformed)).build(),
                    new PageableImpl(1, 10),
                    List.of(DefinitionVersion.V4)
                )
            )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("additional-metrics.keyword_bad\"name");
            verifyNoInteractions(metricsRepository);
        }
    }
}
