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
package io.gravitee.rest.api.management.v2.rest.resource.api.analytics;

import static io.gravitee.common.http.HttpStatusCode.FORBIDDEN_403;
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import assertions.MAPIAssertions;
import fakes.FakeAnalyticsQueryService;
import fixtures.core.model.ApiFixtures;
import inmemory.ApiCrudServiceInMemory;
import inmemory.InstanceQueryServiceInMemory;
import inmemory.PlanCrudServiceInMemory;
import io.gravitee.apim.core.analytics.model.HistogramAnalytics;
import io.gravitee.apim.core.analytics.model.ResponseStatusOvertime;
import io.gravitee.repository.management.model.Parameter;
import io.gravitee.repository.management.model.ParameterReferenceType;
import io.gravitee.rest.api.management.v2.rest.model.ApiAnalyticsAverageConnectionDurationResponse;
import io.gravitee.rest.api.management.v2.rest.model.ApiAnalyticsAverageMessagesPerRequestResponse;
import io.gravitee.rest.api.management.v2.rest.model.ApiAnalyticsOverPeriodResponse;
import io.gravitee.rest.api.management.v2.rest.model.ApiAnalyticsRequestsCountResponse;
import io.gravitee.rest.api.management.v2.rest.model.ApiAnalyticsResponseStatusOvertimeResponse;
import io.gravitee.rest.api.management.v2.rest.model.ApiAnalyticsResponseStatusRangesResponse;
import io.gravitee.rest.api.management.v2.rest.model.ApiMetricsDetailResponse;
import io.gravitee.rest.api.management.v2.rest.model.BaseApplication;
import io.gravitee.rest.api.management.v2.rest.model.BasePlan;
import io.gravitee.rest.api.management.v2.rest.model.HttpMethod;
import io.gravitee.rest.api.management.v2.rest.resource.api.ApiResourceTest;
import io.gravitee.rest.api.model.BaseApplicationEntity;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.model.v4.analytics.ApiMetricsDetail;
import io.gravitee.rest.api.model.v4.analytics.AverageConnectionDuration;
import io.gravitee.rest.api.model.v4.analytics.AverageMessagesPerRequest;
import io.gravitee.rest.api.model.v4.analytics.RequestsCount;
import io.gravitee.rest.api.model.v4.analytics.ResponseStatusRanges;
import io.gravitee.rest.api.service.common.GraviteeContext;
import jakarta.inject.Inject;
import jakarta.ws.rs.client.WebTarget;
import jakarta.ws.rs.core.Response;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * @author Yann TAVERNIER (yann.tavernier at graviteesource.com)
 * @author GraviteeSource Team
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ApiAnalyticsResourceTest extends ApiResourceTest {

    WebTarget requestsCountTarget;
    WebTarget statusCodesByEntrypointTarget;
    WebTarget statusCodesOvertimeTarget;
    WebTarget averageMessagesPerRequestTarget;
    WebTarget averageConnectionDurationTarget;
    WebTarget responseTimeOverTimeTarget;

    @Inject
    FakeAnalyticsQueryService fakeAnalyticsQueryService;

    @Inject
    ApiCrudServiceInMemory apiCrudServiceInMemory;

    @Inject
    private PlanCrudServiceInMemory planCrudServiceInMemory;

    @Inject
    private InstanceQueryServiceInMemory instanceQueryServiceInMemory;

    @Override
    protected String contextPath() {
        return "/environments/" + ENVIRONMENT + "/apis/" + API + "/analytics";
    }

    @BeforeEach
    public void setup() {
        GraviteeContext.setCurrentEnvironment(ENVIRONMENT);
        GraviteeContext.setCurrentOrganization(ORGANIZATION);
    }

    @Override
    @AfterEach
    public void tearDown() {
        super.tearDown();
        GraviteeContext.cleanContext();
        fakeAnalyticsQueryService.reset();
        apiCrudServiceInMemory.reset();
        planCrudServiceInMemory.reset();
    }

    @Nested
    class RequestsCountAnalytics {

        @BeforeEach
        public void prepareTarget() {
            requestsCountTarget = rootTarget().path("requests-count");
        }

        @Test
        void should_return_403_if_incorrect_permissions() {
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.API_ANALYTICS,
                    API,
                    RolePermissionAction.READ
                )
            ).thenReturn(false);

            final Response response = requestsCountTarget.request().get();

            MAPIAssertions.assertThat(response)
                .hasStatus(FORBIDDEN_403)
                .asError()
                .hasHttpStatus(FORBIDDEN_403)
                .hasMessage("You do not have sufficient rights to access this resource");
        }

        @Test
        void should_return_requests_count() {
            apiCrudServiceInMemory.initWith(List.of(ApiFixtures.aMessageApiV4().toBuilder().environmentId(ENVIRONMENT).build()));
            fakeAnalyticsQueryService.requestsCount = RequestsCount.builder()
                .total(11L)
                .countsByEntrypoint(Map.of("http-get", 10L, "sse", 1L))
                .build();

            final Response response = requestsCountTarget.request().get();

            MAPIAssertions.assertThat(response)
                .hasStatus(OK_200)
                .asEntity(ApiAnalyticsRequestsCountResponse.class)
                .satisfies(r -> {
                    assertThat(r.getTotal()).isEqualTo(11L);
                    assertThat(r.getCountsByEntrypoint()).containsAllEntriesOf(Map.of("http-get", 10, "sse", 1));
                });
        }
    }

    @Nested
    class AverageMessagesPerRequestAnalytics {

        @BeforeEach
        public void prepareTarget() {
            averageMessagesPerRequestTarget = rootTarget().path("average-messages-per-request");
        }

        @Test
        void should_return_403_if_incorrect_permissions() {
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.API_ANALYTICS,
                    API,
                    RolePermissionAction.READ
                )
            ).thenReturn(false);

            final Response response = averageMessagesPerRequestTarget.request().get();

            MAPIAssertions.assertThat(response)
                .hasStatus(FORBIDDEN_403)
                .asError()
                .hasHttpStatus(FORBIDDEN_403)
                .hasMessage("You do not have sufficient rights to access this resource");
        }

        @Test
        void should_return_average_messages_per_request() {
            apiCrudServiceInMemory.initWith(List.of(ApiFixtures.aMessageApiV4().toBuilder().environmentId(ENVIRONMENT).build()));
            fakeAnalyticsQueryService.averageMessagesPerRequest = AverageMessagesPerRequest.builder()
                .globalAverage(55.0)
                .averagesByEntrypoint(Map.of("http-get", 10.0, "sse", 100.0))
                .build();

            final Response response = averageMessagesPerRequestTarget.request().get();

            MAPIAssertions.assertThat(response)
                .hasStatus(OK_200)
                .asEntity(ApiAnalyticsAverageMessagesPerRequestResponse.class)
                .satisfies(r -> {
                    assertThat(r.getAverage()).isEqualTo(55.0);
                    assertThat(r.getAveragesByEntrypoint()).containsAllEntriesOf(Map.of("http-get", 10.0, "sse", 100.0));
                });
        }
    }

    @Nested
    class AverageConnectionDurationAnalytics {

        @BeforeEach
        public void prepareTarget() {
            averageConnectionDurationTarget = rootTarget().path("average-connection-duration");
        }

        @Test
        void should_return_403_if_incorrect_permissions() {
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.API_ANALYTICS,
                    API,
                    RolePermissionAction.READ
                )
            ).thenReturn(false);

            final Response response = averageConnectionDurationTarget.request().get();

            MAPIAssertions.assertThat(response)
                .hasStatus(FORBIDDEN_403)
                .asError()
                .hasHttpStatus(FORBIDDEN_403)
                .hasMessage("You do not have sufficient rights to access this resource");
        }

        @Test
        void should_return_average_messages_per_request() {
            apiCrudServiceInMemory.initWith(List.of(ApiFixtures.aMessageApiV4().toBuilder().environmentId(ENVIRONMENT).build()));
            fakeAnalyticsQueryService.averageConnectionDuration = AverageConnectionDuration.builder()
                .globalAverage(55.0)
                .averagesByEntrypoint(Map.of("http-get", 10.0, "sse", 100.0))
                .build();

            final Response response = averageConnectionDurationTarget.request().get();

            MAPIAssertions.assertThat(response)
                .hasStatus(OK_200)
                .asEntity(ApiAnalyticsAverageConnectionDurationResponse.class)
                .satisfies(r -> {
                    assertThat(r.getAverage()).isEqualTo(55.0);
                    assertThat(r.getAveragesByEntrypoint()).containsAllEntriesOf(Map.of("http-get", 10.0, "sse", 100.0));
                });
        }
    }

    @Nested
    class ResponseStatusRangesAnalytics {

        @BeforeEach
        public void prepareTarget() {
            statusCodesByEntrypointTarget = rootTarget().path("response-status-ranges");
        }

        @Test
        void should_return_403_if_incorrect_permissions() {
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.API_ANALYTICS,
                    API,
                    RolePermissionAction.READ
                )
            ).thenReturn(false);

            final Response response = statusCodesByEntrypointTarget.request().get();

            MAPIAssertions.assertThat(response)
                .hasStatus(FORBIDDEN_403)
                .asError()
                .hasHttpStatus(FORBIDDEN_403)
                .hasMessage("You do not have sufficient rights to access this resource");
        }

        @Test
        void should_return_status_codes_by_entrypoint() {
            var FROM = 1728981738L;
            var TO = 1729068138L;
            apiCrudServiceInMemory.initWith(List.of(ApiFixtures.aMessageApiV4().toBuilder().environmentId(ENVIRONMENT).build()));
            fakeAnalyticsQueryService.responseStatusRanges = ResponseStatusRanges.builder()
                .statusRangesCountByEntrypoint(Map.of("http-get", Map.of("100.0-200.0", 1L), "http-post", Map.of("100.0-200.0", 1L)))
                .build();

            final Response response = statusCodesByEntrypointTarget.queryParam("from", FROM).queryParam("to", TO).request().get();

            MAPIAssertions.assertThat(response)
                .hasStatus(OK_200)
                .asEntity(ApiAnalyticsResponseStatusRangesResponse.class)
                .extracting(ApiAnalyticsResponseStatusRangesResponse::getRangesByEntrypoint)
                .isNotNull()
                .satisfies(rangesByEntrypoint -> {
                    assertThat(rangesByEntrypoint).hasSize(2);
                    assertThat(rangesByEntrypoint.keySet()).containsExactlyInAnyOrder("http-get", "http-post");
                });
        }
    }

    @Nested
    class GetResponseTimeOverTime {

        @BeforeEach
        public void prepareTarget() {
            responseTimeOverTimeTarget = rootTarget().path("response-time-over-time");
        }

        @Test
        void should_return_403_if_incorrect_permissions() {
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.API_ANALYTICS,
                    API,
                    RolePermissionAction.READ
                )
            ).thenReturn(false);

            final Response response = responseTimeOverTimeTarget.request().get();

            MAPIAssertions.assertThat(response)
                .hasStatus(FORBIDDEN_403)
                .asError()
                .hasHttpStatus(FORBIDDEN_403)
                .hasMessage("You do not have sufficient rights to access this resource");
        }

        @Test
        void should_return_status_codes_by_entrypoint() {
            apiCrudServiceInMemory.initWith(List.of(ApiFixtures.aMessageApiV4().toBuilder().environmentId(ENVIRONMENT).build()));
            // the order of keys is important
            fakeAnalyticsQueryService.averageAggregate = new LinkedHashMap<>();
            fakeAnalyticsQueryService.averageAggregate.put("1970-01-01T00:00:00", 1.2D);
            fakeAnalyticsQueryService.averageAggregate.put("1970-01-01T00:30:00", 1.6D);

            final Response response = responseTimeOverTimeTarget.request().get();

            MAPIAssertions.assertThat(response)
                .hasStatus(OK_200)
                .asEntity(ApiAnalyticsOverPeriodResponse.class)
                .extracting(ApiAnalyticsOverPeriodResponse::getData)
                .isNotNull()
                .satisfies(output -> assertThat(output).hasSize(2).containsExactly(1L, 2L));
        }
    }

    @Nested
    class ResponseStatusOvertimeAnalytics {

        @BeforeEach
        public void prepareTarget() {
            statusCodesOvertimeTarget = rootTarget().path("response-status-overtime");
        }

        @Test
        void should_return_403_if_incorrect_permissions() {
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.API_ANALYTICS,
                    API,
                    RolePermissionAction.READ
                )
            ).thenReturn(false);

            final Response response = statusCodesOvertimeTarget.request().get();

            MAPIAssertions.assertThat(response)
                .hasStatus(FORBIDDEN_403)
                .asError()
                .hasHttpStatus(FORBIDDEN_403)
                .hasMessage("You do not have sufficient rights to access this resource");
        }

        @Test
        void should_return_status_codes_overtime() {
            var expectedTimeRange = new ResponseStatusOvertime.TimeRange(
                Instant.now().minusSeconds(60),
                Instant.now(),
                Duration.ofMinutes(10)
            );
            var expectedData = Map.of("200", List.of(0L, 0L, 0L, 2L, 2L, 0L, 1L, 0L, 0L));
            apiCrudServiceInMemory.initWith(List.of(ApiFixtures.aMessageApiV4().toBuilder().environmentId(ENVIRONMENT).build()));
            fakeAnalyticsQueryService.responseStatusOvertime = ResponseStatusOvertime.builder()
                .timeRange(expectedTimeRange)
                .data(expectedData)
                .build();

            final Response response = statusCodesOvertimeTarget.request().get();

            MAPIAssertions.assertThat(response)
                .hasStatus(OK_200)
                .asEntity(ApiAnalyticsResponseStatusOvertimeResponse.class)
                .isNotNull()
                .satisfies(result ->
                    SoftAssertions.assertSoftly(softly -> {
                        softly.assertThat(result.getData()).isEqualTo(expectedData);
                        softly
                            .assertThat(result.getTimeRange())
                            .extracting(
                                io.gravitee.rest.api.management.v2.rest.model.AnalyticTimeRange::getFrom,
                                io.gravitee.rest.api.management.v2.rest.model.AnalyticTimeRange::getTo,
                                io.gravitee.rest.api.management.v2.rest.model.AnalyticTimeRange::getInterval
                            )
                            .contains(
                                expectedTimeRange.from().toEpochMilli(),
                                expectedTimeRange.to().toEpochMilli(),
                                expectedTimeRange.interval().toMillis()
                            );
                    })
                );
        }
    }

    @Nested
    class PerformApiAnalytics {

        @Nested
        class HistogramAnalyticsTest {

            @Test
            void should_return_histogram_analytics_response() {
                // Arrange
                apiCrudServiceInMemory.initWith(List.of(ApiFixtures.aMessageApiV4().toBuilder().environmentId(ENVIRONMENT).build()));
                // Simulate a histogram analytics result
                var expectedTimestamp = new io.gravitee.apim.core.analytics.model.Timestamp(
                    Instant.now().minusSeconds(60),
                    Instant.now(),
                    Duration.ofMinutes(10)
                );
                var expectedBuckets = List.of(
                    (HistogramAnalytics.Bucket) new HistogramAnalytics.CountBucket(
                        "by_status",
                        "status",
                        Map.of("200", List.of(0L, 0L, 1L), "404", List.of(0L, 2L, 0L))
                    )
                );
                fakeAnalyticsQueryService.histogramAnalytics = new HistogramAnalytics(expectedTimestamp, expectedBuckets);

                var response = rootTarget()
                    .queryParam("type", "HISTOGRAM")
                    .queryParam("from", expectedTimestamp.from().toEpochMilli())
                    .queryParam("to", expectedTimestamp.to().toEpochMilli())
                    .queryParam("interval", expectedTimestamp.interval().toMillis())
                    .queryParam("aggregations", "FIELD:status")
                    .request()
                    .get();

                MAPIAssertions.assertThat(response)
                    .hasStatus(OK_200)
                    .asEntity(io.gravitee.rest.api.management.v2.rest.model.ApiAnalyticsResponse.class)
                    .satisfies(result -> {
                        var histogram = result.getHistogramAnalytics();
                        assertThat(histogram).isNotNull();
                        assertThat(histogram.getTimestamp()).isNotNull();
                        assertThat(histogram.getTimestamp().getFrom()).isEqualTo(expectedTimestamp.from().toEpochMilli());
                        assertThat(histogram.getTimestamp().getTo()).isEqualTo(expectedTimestamp.to().toEpochMilli());
                        assertThat(histogram.getTimestamp().getInterval()).isEqualTo(expectedTimestamp.interval().toMillis());
                        assertThat(histogram.getValues()).hasSize(1);
                        var bucket = histogram.getValues().getFirst();
                        assertThat(bucket.getName()).isEqualTo("by_status");
                        assertThat(bucket.getField()).isEqualTo("status");
                        assertThat(bucket.getBuckets()).size().isEqualTo(2);
                    });
            }

            @Test
            void should_return_histogram_analytics_response_for_avg_gateway_response_time_ms() {
                apiCrudServiceInMemory.initWith(List.of(ApiFixtures.aMessageApiV4().toBuilder().environmentId(ENVIRONMENT).build()));
                var expectedTimestamp = new io.gravitee.apim.core.analytics.model.Timestamp(
                    Instant.now().minusSeconds(60),
                    Instant.now(),
                    Duration.ofMinutes(10)
                );
                var expectedBuckets = List.of(
                    (HistogramAnalytics.Bucket) new HistogramAnalytics.MetricBucket(
                        "avg_gateway-response-time-ms",
                        "gateway-response-time-ms",
                        List.of(120D, 110D)
                    )
                );
                fakeAnalyticsQueryService.histogramAnalytics = new HistogramAnalytics(expectedTimestamp, expectedBuckets);

                var response = rootTarget()
                    .queryParam("type", "HISTOGRAM")
                    .queryParam("from", expectedTimestamp.from().toEpochMilli())
                    .queryParam("to", expectedTimestamp.to().toEpochMilli())
                    .queryParam("interval", expectedTimestamp.interval().toMillis())
                    .queryParam("aggregations", "AVG:gateway-response-time-ms")
                    .request()
                    .get();

                MAPIAssertions.assertThat(response)
                    .hasStatus(OK_200)
                    .asEntity(io.gravitee.rest.api.management.v2.rest.model.ApiAnalyticsResponse.class)
                    .satisfies(result -> {
                        var histogram = result.getHistogramAnalytics();
                        assertThat(histogram).isNotNull();
                        assertThat(histogram.getTimestamp()).isNotNull();
                        assertThat(histogram.getTimestamp().getFrom()).isEqualTo(expectedTimestamp.from().toEpochMilli());
                        assertThat(histogram.getTimestamp().getTo()).isEqualTo(expectedTimestamp.to().toEpochMilli());
                        assertThat(histogram.getTimestamp().getInterval()).isEqualTo(expectedTimestamp.interval().toMillis());
                        assertThat(histogram.getValues()).hasSize(1);
                        var bucket = histogram.getValues().getFirst();
                        assertThat(bucket.getName()).isEqualTo("avg_gateway-response-time-ms");
                        assertThat(bucket.getField()).isEqualTo("gateway-response-time-ms");
                        assertThat(bucket.getBuckets()).hasSize(1);
                        var avgBucket = bucket.getBuckets().getFirst();
                        assertThat(avgBucket.getName()).isEqualTo("avg_gateway-response-time-ms");
                        assertThat(avgBucket.getData()).containsExactly(120D, 110D);
                    });
            }

            @Test
            void should_return_bad_request_when_aggregation_type_is_invalid() {
                apiCrudServiceInMemory.initWith(List.of(ApiFixtures.aMessageApiV4().toBuilder().environmentId(ENVIRONMENT).build()));
                var expectedTimestamp = new io.gravitee.apim.core.analytics.model.Timestamp(
                    Instant.now().minusSeconds(60),
                    Instant.now(),
                    Duration.ofMinutes(10)
                );
                var response = rootTarget()
                    .queryParam("type", "HISTOGRAM")
                    .queryParam("from", expectedTimestamp.from().toEpochMilli())
                    .queryParam("to", expectedTimestamp.to().toEpochMilli())
                    .queryParam("interval", expectedTimestamp.interval().toMillis())
                    .queryParam("aggregations", "INVALID:status")
                    .request()
                    .get();

                MAPIAssertions.assertThat(response)
                    .hasStatus(400)
                    .asError()
                    .hasHttpStatus(400)
                    .hasMessage("Aggregation types supported: field, avg, min, max.");
            }

            @Test
            void should_return_histogram_analytics_response_with_query_parameter() {
                apiCrudServiceInMemory.initWith(List.of(ApiFixtures.aMessageApiV4().toBuilder().environmentId(ENVIRONMENT).build()));

                var expectedTimestamp = new io.gravitee.apim.core.analytics.model.Timestamp(
                    Instant.now().minusSeconds(60),
                    Instant.now(),
                    Duration.ofMinutes(10)
                );
                String query = "status:200 AND method:GET";

                var expectedBuckets = List.of(
                    (HistogramAnalytics.Bucket) new HistogramAnalytics.CountBucket(
                        "by_status",
                        "status",
                        Map.of("200", List.of(0L, 0L, 1L), "404", List.of(0L, 2L, 0L))
                    )
                );
                fakeAnalyticsQueryService.histogramAnalytics = new HistogramAnalytics(expectedTimestamp, expectedBuckets);

                var response = rootTarget()
                    .queryParam("type", "HISTOGRAM")
                    .queryParam("from", expectedTimestamp.from().toEpochMilli())
                    .queryParam("to", expectedTimestamp.to().toEpochMilli())
                    .queryParam("interval", expectedTimestamp.interval().toMillis())
                    .queryParam("aggregations", "FIELD:status")
                    .queryParam("query", query)
                    .request()
                    .get();

                MAPIAssertions.assertThat(response)
                    .hasStatus(OK_200)
                    .asEntity(io.gravitee.rest.api.management.v2.rest.model.ApiAnalyticsResponse.class)
                    .satisfies(result -> {
                        var histogram = result.getHistogramAnalytics();
                        assertThat(histogram).isNotNull();
                        assertThat(histogram.getTimestamp()).isNotNull();
                        assertThat(histogram.getTimestamp().getFrom()).isEqualTo(expectedTimestamp.from().toEpochMilli());
                        assertThat(histogram.getTimestamp().getTo()).isEqualTo(expectedTimestamp.to().toEpochMilli());
                        assertThat(histogram.getTimestamp().getInterval()).isEqualTo(expectedTimestamp.interval().toMillis());
                        assertThat(histogram.getValues()).hasSize(1);
                        var bucket = histogram.getValues().getFirst();
                        assertThat(bucket.getName()).isEqualTo("by_status");
                        assertThat(bucket.getField()).isEqualTo("status");
                        assertThat(bucket.getBuckets()).size().isEqualTo(2);
                    });
            }

            @Test
            void should_return_bad_request_when_histogram_without_interval() {
                apiCrudServiceInMemory.initWith(List.of(ApiFixtures.aMessageApiV4().toBuilder().environmentId(ENVIRONMENT).build()));
                var expectedTimestamp = new io.gravitee.apim.core.analytics.model.Timestamp(
                    Instant.now().minusSeconds(60),
                    Instant.now(),
                    Duration.ofMinutes(10)
                );
                var response = rootTarget()
                    .queryParam("type", "HISTOGRAM")
                    .queryParam("from", expectedTimestamp.from().toEpochMilli())
                    .queryParam("to", expectedTimestamp.to().toEpochMilli())
                    // No interval param
                    .request()
                    .get();

                MAPIAssertions.assertThat(response)
                    .hasStatus(400)
                    .asError()
                    .hasHttpStatus(400)
                    .hasMessage("Interval is required and must be a positive number.");
            }

            @Test
            void should_return_bad_request_when_analytics_type_is_invalid() {
                apiCrudServiceInMemory.initWith(List.of(ApiFixtures.aMessageApiV4().toBuilder().environmentId(ENVIRONMENT).build()));
                var expectedTimestamp = new io.gravitee.apim.core.analytics.model.Timestamp(
                    Instant.now().minusSeconds(60),
                    Instant.now(),
                    Duration.ofMinutes(10)
                );
                List<String> invalidTypes = List.of("group-by", "histogr", "whatever");
                for (String invalidType : invalidTypes) {
                    var response = rootTarget()
                        .queryParam("type", invalidType)
                        .queryParam("from", expectedTimestamp.from().toEpochMilli())
                        .queryParam("to", expectedTimestamp.to().toEpochMilli())
                        .queryParam("interval", expectedTimestamp.interval().toMillis())
                        .request()
                        .get();

                    MAPIAssertions.assertThat(response)
                        .hasStatus(400)
                        .asError()
                        .hasHttpStatus(400)
                        .hasMessage("Valid type parameter is required. Supported types are: [histogram, group_by, stats, count]");
                }
            }

            @Test
            void should_return_bad_request_when_histogram_type_has_trailing_space() {
                apiCrudServiceInMemory.initWith(List.of(ApiFixtures.aMessageApiV4().toBuilder().environmentId(ENVIRONMENT).build()));
                var expectedTimestamp = new io.gravitee.apim.core.analytics.model.Timestamp(
                    Instant.now().minusSeconds(60),
                    Instant.now(),
                    Duration.ofMinutes(10)
                );
                var response = rootTarget()
                    .queryParam("type", "HISTOGRAM ")
                    .queryParam("from", expectedTimestamp.from().toEpochMilli())
                    .queryParam("to", expectedTimestamp.to().toEpochMilli())
                    .queryParam("interval", expectedTimestamp.interval().toMillis())
                    .request()
                    .get();

                MAPIAssertions.assertThat(response)
                    .hasStatus(400)
                    .asError()
                    .hasHttpStatus(400)
                    .hasMessage("Valid type parameter is required. Supported types are: [histogram, group_by, stats, count]");
            }
        }

        @Nested
        class GroupByAnalytics {

            @Test
            void should_return_group_by_analytics_response() {
                apiCrudServiceInMemory.initWith(List.of(ApiFixtures.aMessageApiV4().toBuilder().environmentId(ENVIRONMENT).build()));

                String ranges = "100:199;200:299;300:399;400:499;500:599";

                var expectedAnalytics = io.gravitee.apim.core.analytics.model.GroupByAnalytics.builder()
                    .values(Map.of("100:199", 0L, "200:299", 5L, "300:399", 0L, "400:499", 1L, "500:599", 0L))
                    .order(List.of("100:199", "200:299", "300:399", "400:499", "500:599"))
                    .build();

                var expectedMetadata = Map.of(
                    "100:199",
                    Map.of("name", "100:199", "order", "0"),
                    "200:299",
                    Map.of("name", "200:299", "order", "1"),
                    "300:399",
                    Map.of("name", "300:399", "order", "2"),
                    "400:499",
                    Map.of("name", "400:499", "order", "3"),
                    "500:599",
                    Map.of("name", "500:599", "order", "4")
                );

                fakeAnalyticsQueryService.groupByAnalytics = expectedAnalytics;

                var response = rootTarget()
                    .queryParam("type", "GROUP_BY")
                    .queryParam("field", "status")
                    .queryParam("ranges", ranges)
                    .queryParam("from", Instant.now().minusSeconds(60).toEpochMilli())
                    .queryParam("to", Instant.now().toEpochMilli())
                    .request()
                    .get();

                MAPIAssertions.assertThat(response)
                    .hasStatus(OK_200)
                    .asEntity(io.gravitee.rest.api.management.v2.rest.model.ApiAnalyticsResponse.class)
                    .satisfies(result -> {
                        var groupBy = result.getGroupByAnalytics();
                        assertThat(groupBy).isNotNull();
                        assertThat(groupBy.getAnalyticsType()).isEqualTo(
                            io.gravitee.rest.api.management.v2.rest.model.AnalyticsType.GROUP_BY
                        );
                        assertThat(groupBy.getValues()).hasSize(5);
                        assertThat(groupBy.getValues()).containsEntry("200:299", 5L);
                        assertThat(groupBy.getValues()).containsEntry("400:499", 1L);
                        assertThat(groupBy.getMetadata()).isEqualTo(expectedMetadata);
                    });
            }

            @Test
            void should_return_group_by_analytics_response_with_query_parameter() {
                apiCrudServiceInMemory.initWith(List.of(ApiFixtures.aMessageApiV4().toBuilder().environmentId(ENVIRONMENT).build()));

                String ranges = "100:199;200:299;300:399;400:499;500:599";
                String query = "status:200 AND method:GET";

                var expectedAnalytics = io.gravitee.apim.core.analytics.model.GroupByAnalytics.builder()
                    .values(Map.of("100:199", 0L, "200:299", 5L, "300:399", 0L, "400:499", 1L, "500:599", 0L))
                    .order(List.of("100:199", "200:299", "300:399", "400:499", "500:599"))
                    .build();

                var expectedMetadata = Map.of(
                    "100:199",
                    Map.of("name", "100:199", "order", "0"),
                    "200:299",
                    Map.of("name", "200:299", "order", "1"),
                    "300:399",
                    Map.of("name", "300:399", "order", "2"),
                    "400:499",
                    Map.of("name", "400:499", "order", "3"),
                    "500:599",
                    Map.of("name", "500:599", "order", "4")
                );

                fakeAnalyticsQueryService.groupByAnalytics = expectedAnalytics;

                var response = rootTarget()
                    .queryParam("type", "GROUP_BY")
                    .queryParam("field", "status")
                    .queryParam("ranges", ranges)
                    .queryParam("from", Instant.now().minusSeconds(60).toEpochMilli())
                    .queryParam("to", Instant.now().toEpochMilli())
                    .queryParam("query", query)
                    .request()
                    .get();

                MAPIAssertions.assertThat(response)
                    .hasStatus(OK_200)
                    .asEntity(io.gravitee.rest.api.management.v2.rest.model.ApiAnalyticsResponse.class)
                    .satisfies(result -> {
                        var groupBy = result.getGroupByAnalytics();
                        assertThat(groupBy).isNotNull();
                        assertThat(groupBy.getAnalyticsType()).isEqualTo(
                            io.gravitee.rest.api.management.v2.rest.model.AnalyticsType.GROUP_BY
                        );
                        assertThat(groupBy.getValues()).hasSize(5);
                        assertThat(groupBy.getValues()).containsEntry("200:299", 5L);
                        assertThat(groupBy.getValues()).containsEntry("400:499", 1L);
                        assertThat(groupBy.getMetadata()).isEqualTo(expectedMetadata);
                    });
            }
        }

        @Nested
        class StatsAnalytics {

            @Test
            void should_return_stats_analytics_response() {
                apiCrudServiceInMemory.initWith(List.of(ApiFixtures.aMessageApiV4().toBuilder().environmentId(ENVIRONMENT).build()));
                fakeAnalyticsQueryService.statsAnalytics = new io.gravitee.apim.core.analytics.model.StatsAnalytics(
                    1.1f,
                    2.2f,
                    3.3f,
                    4.4f,
                    5.5f,
                    6.6f,
                    7.7f,
                    8.8f
                );

                var response = rootTarget()
                    .queryParam("type", "STATS")
                    .queryParam("field", "response-time")
                    .queryParam("from", 1000L)
                    .queryParam("to", 2000L)
                    .request()
                    .get();

                MAPIAssertions.assertThat(response)
                    .hasStatus(OK_200)
                    .asEntity(io.gravitee.rest.api.management.v2.rest.model.ApiAnalyticsResponse.class)
                    .satisfies(result -> {
                        var stats = result.getStatsAnalytics();
                        assertThat(stats).isNotNull();
                        assertThat(stats.getAvg()).isEqualTo(1.1f);
                        assertThat(stats.getMin()).isEqualTo(2.2f);
                        assertThat(stats.getMax()).isEqualTo(3.3f);
                        assertThat(stats.getSum()).isEqualTo(4.4f);
                        assertThat(stats.getCount()).isEqualTo(5.5f);
                        assertThat(stats.getRps()).isEqualTo(6.6f);
                        assertThat(stats.getRpm()).isEqualTo(7.7f);
                        assertThat(stats.getRph()).isEqualTo(8.8f);
                    });
            }

            @Test
            void should_return_empty_stats_if_no_data() {
                apiCrudServiceInMemory.initWith(List.of(ApiFixtures.aMessageApiV4().toBuilder().environmentId(ENVIRONMENT).build()));
                fakeAnalyticsQueryService.statsAnalytics = null;

                var response = rootTarget()
                    .queryParam("type", "STATS")
                    .queryParam("field", "response-time")
                    .queryParam("from", 1000L)
                    .queryParam("to", 2000L)
                    .request()
                    .get();

                MAPIAssertions.assertThat(response)
                    .hasStatus(OK_200)
                    .asEntity(io.gravitee.rest.api.management.v2.rest.model.ApiAnalyticsResponse.class)
                    .satisfies(result -> {
                        var stats = result.getStatsAnalytics();
                        assertThat(stats).isNotNull();
                        assertThat(stats.getAvg()).isNull();
                        assertThat(stats.getMin()).isNull();
                        assertThat(stats.getMax()).isNull();
                        assertThat(stats.getSum()).isNull();
                        assertThat(stats.getCount()).isEqualTo(0L);
                        assertThat(stats.getRps()).isEqualTo(0L);
                        assertThat(stats.getRpm()).isEqualTo(0L);
                        assertThat(stats.getRph()).isEqualTo(0L);
                    });
            }

            @Test
            void should_return_stats_with_query_param() {
                apiCrudServiceInMemory.initWith(List.of(ApiFixtures.aMessageApiV4().toBuilder().environmentId(ENVIRONMENT).build()));
                fakeAnalyticsQueryService.statsAnalytics = new io.gravitee.apim.core.analytics.model.StatsAnalytics(
                    1L,
                    2L,
                    3L,
                    4L,
                    5,
                    6L,
                    7L,
                    8L
                );

                var response = rootTarget()
                    .queryParam("type", "STATS")
                    .queryParam("field", "response-time")
                    .queryParam("from", 1000L)
                    .queryParam("to", 2000L)
                    .queryParam("query", "status:200 AND method:GET")
                    .request()
                    .get();

                MAPIAssertions.assertThat(response)
                    .hasStatus(200)
                    .asEntity(io.gravitee.rest.api.management.v2.rest.model.ApiAnalyticsResponse.class)
                    .satisfies(result -> {
                        var stats = result.getStatsAnalytics();
                        assertThat(stats).isNotNull();
                        assertThat(stats.getAvg()).isEqualTo(1L);
                        assertThat(stats.getMin()).isEqualTo(2L);
                        assertThat(stats.getMax()).isEqualTo(3L);
                        assertThat(stats.getSum()).isEqualTo(4L);
                        assertThat(stats.getCount()).isEqualTo(5);
                        assertThat(stats.getRps()).isEqualTo(6L);
                        assertThat(stats.getRpm()).isEqualTo(7L);
                        assertThat(stats.getRph()).isEqualTo(8L);
                    });
            }
        }

        @Nested
        class RequestsCountAggregateAnalytics {

            @Test
            void should_return_requests_count() {
                apiCrudServiceInMemory.initWith(List.of(ApiFixtures.aMessageApiV4().toBuilder().environmentId(ENVIRONMENT).build()));
                fakeAnalyticsQueryService.requestsCount = RequestsCount.builder()
                    .total(11L)
                    .countsByEntrypoint(Map.of("http-get", 10L, "sse", 1L))
                    .build();

                final Response response = rootTarget()
                    .queryParam("type", "COUNT")
                    .queryParam("apiId", "api-id")
                    .queryParam("from", 1000L)
                    .queryParam("to", 2000L)
                    .request()
                    .get();

                MAPIAssertions.assertThat(response)
                    .hasStatus(OK_200)
                    .asEntity(io.gravitee.rest.api.management.v2.rest.model.ApiAnalyticsResponse.class)
                    .satisfies(r -> {
                        assertThat(r.getCountAnalytics().getCount()).isEqualTo(11L);
                    });
            }

            @Test
            void should_return_count_with_query_param() {
                apiCrudServiceInMemory.initWith(List.of(ApiFixtures.aMessageApiV4().toBuilder().environmentId(ENVIRONMENT).build()));
                fakeAnalyticsQueryService.requestsCount = RequestsCount.builder()
                    .total(11L)
                    .countsByEntrypoint(Map.of("http-get", 10L, "sse", 1L))
                    .build();

                var response = rootTarget()
                    .queryParam("type", "COUNT")
                    .queryParam("field", "api-id")
                    .queryParam("from", 1000L)
                    .queryParam("to", 2000L)
                    .queryParam("query", "status:200 AND method:GET")
                    .request()
                    .get();

                MAPIAssertions.assertThat(response)
                    .hasStatus(200)
                    .asEntity(io.gravitee.rest.api.management.v2.rest.model.ApiAnalyticsResponse.class)
                    .satisfies(result -> {
                        assertThat(result.getCountAnalytics().getCount()).isNotNull();
                    });
            }
        }
    }

    @Nested
    class SearchApiMetricsDetail {

        @Test
        void should_return_403_if_incorrect_permissions() {
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.API_ANALYTICS,
                    API,
                    RolePermissionAction.READ
                )
            ).thenReturn(false);

            final Response response = rootTarget().path("request-id").request().get();

            MAPIAssertions.assertThat(response)
                .hasStatus(FORBIDDEN_403)
                .asError()
                .hasHttpStatus(FORBIDDEN_403)
                .hasMessage("You do not have sufficient rights to access this resource");
        }

        @Test
        void should_get_api_metrics_detail() {
            var applicationId = "application-id";
            var planId = "plan-id";
            var requestId = "request-id";

            var appName = "app-name";
            applicationCrudService.initWith(List.of(BaseApplicationEntity.builder().id(applicationId).name(appName).build()));

            var planName = "plan-name";
            planCrudServiceInMemory.initWith(
                List.of(
                    fixtures.core.model.PlanFixtures.aPlanHttpV4()
                        .toBuilder()
                        .apiId(API)
                        .name(planName)
                        .id(planId)
                        .validation(io.gravitee.apim.core.plan.model.Plan.PlanValidationType.MANUAL)
                        .build()
                )
            );

            var instanceId = "instance-id";
            var gatewayHostname = "gateway.example.com";
            var gatewayIp = "192.168.1.100";
            instanceQueryServiceInMemory.initWith(
                List.of(
                    io.gravitee.apim.core.gateway.model.Instance.builder()
                        .id(instanceId)
                        .hostname(gatewayHostname)
                        .ip(gatewayIp)
                        .environments(Set.of(ENVIRONMENT))
                        .build()
                )
            );

            var timestamp = "2025-08-01T17:29:20.385+02:00";
            var transactionId = "transaction-id";
            var host = "request.host.example.com";
            var uri = "/example/api";
            var status = 200;
            var requestContentLength = 100;
            var responseContentLength = 200;
            var gatewayLatency = 300;
            var gatewayResponseTime = 400;
            var endpointResponseTime = 100;
            var remoteAddress = "192.168.1.1";
            var endpoint = "https://endpoint.example.com/foo";
            fakeAnalyticsQueryService.apiMetricsDetail = ApiMetricsDetail.builder()
                .timestamp(timestamp)
                .apiId(API)
                .requestId(requestId)
                .applicationId(applicationId)
                .planId(planId)
                .transactionId(transactionId)
                .host(host)
                .uri(uri)
                .status(status)
                .gateway(instanceId)
                .requestContentLength((long) requestContentLength)
                .responseContentLength((long) responseContentLength)
                .gatewayLatency(gatewayLatency)
                .gatewayResponseTime(gatewayResponseTime)
                .remoteAddress(remoteAddress)
                .method(io.gravitee.common.http.HttpMethod.GET)
                .endpointResponseTime(endpointResponseTime)
                .endpoint(endpoint)
                .build();

            final Response response = rootTarget().path(requestId).request().get();

            MAPIAssertions.assertThat(response)
                .hasStatus(OK_200)
                .asEntity(ApiMetricsDetailResponse.class)
                .satisfies(apiMetricsDetail -> {
                    assertThat(apiMetricsDetail.getTimestamp()).isEqualTo(timestamp);
                    assertThat(apiMetricsDetail.getApiId()).isEqualTo(API);
                    assertThat(apiMetricsDetail.getRequestId()).isEqualTo(requestId);
                    assertThat(apiMetricsDetail.getTransactionId()).isEqualTo(transactionId);
                    assertThat(apiMetricsDetail.getHost()).isEqualTo(host);
                    assertThat(apiMetricsDetail.getUri()).isEqualTo(uri);
                    assertThat(apiMetricsDetail.getStatus()).isEqualTo(status);
                    assertThat(apiMetricsDetail.getRequestContentLength()).isEqualTo(requestContentLength);
                    assertThat(apiMetricsDetail.getResponseContentLength()).isEqualTo(responseContentLength);
                    assertThat(apiMetricsDetail.getGatewayLatency()).isEqualTo(gatewayLatency);
                    assertThat(apiMetricsDetail.getGatewayResponseTime()).isEqualTo(gatewayResponseTime);
                    assertThat(apiMetricsDetail.getRemoteAddress()).isEqualTo(remoteAddress);
                    assertThat(apiMetricsDetail.getMethod()).isEqualTo(HttpMethod.GET);
                    assertThat(apiMetricsDetail.getEndpointResponseTime()).isEqualTo(endpointResponseTime);
                    assertThat(apiMetricsDetail.getEndpoint()).isEqualTo(endpoint);
                    assertThat(apiMetricsDetail.getGateway()).isEqualTo(instanceId);
                    assertThat(apiMetricsDetail.getGatewayHostname()).isEqualTo(gatewayHostname);
                    assertThat(apiMetricsDetail.getGatewayIp()).isEqualTo(gatewayIp);

                    assertThat(apiMetricsDetail.getApplication())
                        .extracting(BaseApplication::getId, BaseApplication::getName)
                        .containsExactly(applicationId, appName);

                    assertThat(apiMetricsDetail.getPlan()).extracting(BasePlan::getId, BasePlan::getName).containsExactly(planId, planName);
                });
        }
    }

    @Nested
    class EndUser {

        @BeforeEach
        void givenAnApi() {
            apiCrudServiceInMemory.initWith(List.of(ApiFixtures.aMessageApiV4().toBuilder().environmentId(ENVIRONMENT).build()));
        }

        @Test
        void should_refuse_grouping_by_the_end_user_while_the_organization_does_not_display_it() {
            var response = rootTarget()
                .queryParam("type", "GROUP_BY")
                .queryParam("field", "user")
                .queryParam("from", Instant.now().minusSeconds(60).toEpochMilli())
                .queryParam("to", Instant.now().toEpochMilli())
                .request()
                .get();

            assertRefused(response);
        }

        @Test
        void should_refuse_grouping_by_the_kafka_principal_naming_it_while_the_organization_does_not_display_end_users() {
            var response = rootTarget()
                .queryParam("type", "GROUP_BY")
                .queryParam("field", "additional-metrics.keyword_native-kafka_principal")
                .queryParam("from", Instant.now().minusSeconds(60).toEpochMilli())
                .queryParam("to", Instant.now().toEpochMilli())
                .request()
                .get();

            MAPIAssertions.assertThat(response)
                .hasStatus(400)
                .asError()
                .hasMessage("Filter 'NATIVE_PRINCIPAL' needs the organization setting 'logging.user.displayed'")
                .extracting(error -> error.getTechnicalCode())
                .isEqualTo("observability.filter.end_user_not_displayed");
        }

        @Test
        void should_refuse_a_histogram_aggregating_the_end_user_while_the_organization_does_not_display_it() {
            var response = rootTarget()
                .queryParam("type", "HISTOGRAM")
                .queryParam("from", Instant.now().minusSeconds(60).toEpochMilli())
                .queryParam("to", Instant.now().toEpochMilli())
                .queryParam("interval", Duration.ofMinutes(10).toMillis())
                .queryParam("aggregations", "FIELD:user")
                .request()
                .get();

            assertRefused(response);
        }

        @Test
        void should_group_by_the_end_user_while_the_organization_displays_it() {
            parametersQueryService.initWith(
                List.of(new Parameter(Key.LOGGING_USER_DISPLAYED.key(), ORGANIZATION, ParameterReferenceType.ORGANIZATION, "true"))
            );
            fakeAnalyticsQueryService.groupByAnalytics = io.gravitee.apim.core.analytics.model.GroupByAnalytics.builder()
                .values(Map.of("alice", 3L))
                .order(List.of("alice"))
                .build();

            var response = rootTarget()
                .queryParam("type", "GROUP_BY")
                .queryParam("field", "user")
                .queryParam("from", Instant.now().minusSeconds(60).toEpochMilli())
                .queryParam("to", Instant.now().toEpochMilli())
                .request()
                .get();

            MAPIAssertions.assertThat(response)
                .hasStatus(OK_200)
                .asEntity(io.gravitee.rest.api.management.v2.rest.model.ApiAnalyticsResponse.class)
                .satisfies(result -> assertThat(result.getGroupByAnalytics().getValues()).containsEntry("alice", 3L));
        }

        private void assertRefused(Response response) {
            MAPIAssertions.assertThat(response)
                .hasStatus(400)
                .asError()
                .hasMessage("Filter 'USER' needs the organization setting 'logging.user.displayed'")
                .extracting(error -> error.getTechnicalCode())
                .isEqualTo("observability.filter.end_user_not_displayed");
        }
    }
}
