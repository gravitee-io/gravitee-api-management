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
package io.gravitee.gamma.rest.infra.adapter;

import static io.gravitee.gamma.rest.core.observability.filter.model.ApiType.AUTHZ_DECISION;
import static io.gravitee.gamma.rest.core.observability.filter.model.ApiType.GUARDRAIL_DECISION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.gravitee.apim.core.analytics.model.ApiDataKind;
import io.gravitee.apim.core.analytics.query_service.AnalyticsQueryService;
import io.gravitee.apim.core.api.crud_service.ApiCrudService;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.api_product.model.ApiProduct;
import io.gravitee.apim.core.api_product.query_service.ApiProductQueryService;
import io.gravitee.apim.core.application.crud_service.ApplicationCrudService;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.gateway.query_service.InstanceQueryService;
import io.gravitee.apim.core.log.crud_service.AggregatedMessageLogCrudService;
import io.gravitee.apim.core.log.crud_service.AuthzDecisionLogsCrudService;
import io.gravitee.apim.core.log.crud_service.ConnectionLogsCrudService;
import io.gravitee.apim.core.log.crud_service.GuardrailDecisionLogsCrudService;
import io.gravitee.apim.core.log.model.AggregatedMessageLog;
import io.gravitee.apim.core.log.model.AuthzDecisionLog;
import io.gravitee.apim.core.log.model.AuthzDecisionLogFilters;
import io.gravitee.apim.core.log.model.GuardrailDecisionLog;
import io.gravitee.apim.core.log.model.GuardrailDecisionLogFilters;
import io.gravitee.apim.core.log.model.MessageOperation;
import io.gravitee.apim.core.plan.crud_service.PlanCrudService;
import io.gravitee.apim.core.user.domain_service.UserContextLoader;
import io.gravitee.apim.core.user.model.UserContext;
import io.gravitee.apim.infra.adapter.ConnectionLogAdapter;
import io.gravitee.common.http.HttpMethod;
import io.gravitee.definition.model.v4.ApiType;
import io.gravitee.gamma.rest.core.observability.filter.exception.UnsupportedObservabilityFilterException;
import io.gravitee.gamma.rest.core.observability.filter.model.FilterCondition;
import io.gravitee.gamma.rest.core.observability.filter.model.FilterOperator;
import io.gravitee.gamma.rest.core.observability.filter.model.RecordType;
import io.gravitee.gamma.rest.core.observability.filter.model.Signal;
import io.gravitee.gamma.rest.core.observability.filter.model.StaticFilters;
import io.gravitee.gamma.rest.core.observability.logs.model.ApiReference;
import io.gravitee.gamma.rest.core.observability.logs.model.AuthzDecision;
import io.gravitee.gamma.rest.core.observability.logs.model.EntrypointScope;
import io.gravitee.gamma.rest.core.observability.logs.model.FailureOrigin;
import io.gravitee.gamma.rest.core.observability.logs.model.GuardrailDecision;
import io.gravitee.gamma.rest.core.observability.logs.model.LogEntry;
import io.gravitee.gamma.rest.core.observability.logs.model.LogsSearchQuery;
import io.gravitee.gamma.rest.core.observability.logs.model.MessageLogsPage;
import io.gravitee.gamma.rest.core.observability.logs.model.TrafficScope;
import io.gravitee.repository.log.v4.model.connection.NativeApiMetricKeys;
import io.gravitee.rest.api.model.analytics.SearchLogsFilters;
import io.gravitee.rest.api.model.analytics.SearchLogsFilters.AdditionalMetricCondition;
import io.gravitee.rest.api.model.v4.log.SearchLogsResponse;
import io.gravitee.rest.api.model.v4.log.connection.BaseConnectionLog;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ObservabilityLogsDataPortAdapterTest {

    private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";

    private static final String ORG = "org-1";
    private static final String ENV = "env-1";

    @Mock
    private ConnectionLogsCrudService connectionLogsCrudService;

    @Mock
    private AuthzDecisionLogsCrudService authzDecisionLogsCrudService;

    @Mock
    private GuardrailDecisionLogsCrudService guardrailDecisionLogsCrudService;

    @Mock
    private AnalyticsQueryService analyticsQueryService;

    @Mock
    private UserContextLoader userContextLoader;

    @Mock
    private AggregatedMessageLogCrudService aggregatedMessageLogCrudService;

    @Mock
    private PlanCrudService planCrudService;

    @Mock
    private ApplicationCrudService applicationCrudService;

    @Mock
    private InstanceQueryService instanceQueryService;

    @Mock
    private ApiProductQueryService apiProductQueryService;

    @Mock
    private ApiCrudService apiCrudService;

    private ObservabilityLogsDataPortAdapter adapter;

    @BeforeEach
    void setUp() {
        adapter = new ObservabilityLogsDataPortAdapter(
            aggregatedMessageLogCrudService,
            connectionLogsCrudService,
            authzDecisionLogsCrudService,
            guardrailDecisionLogsCrudService,
            analyticsQueryService,
            userContextLoader,
            planCrudService,
            applicationCrudService,
            instanceQueryService,
            apiProductQueryService,
            apiCrudService,
            new AdditionalMetricGrammarPortAdapter(),
            organizationId -> false
        );
    }

    @Test
    void should_reject_filter_not_translatable_to_log_search() {
        var query = queryWith(new FilterCondition("API_TYPE", FilterOperator.EQ, List.of("HTTP_PROXY")));

        assertThatThrownBy(() -> adapter.searchLogs(ORG, ENV, query))
            .isInstanceOf(UnsupportedObservabilityFilterException.class)
            .hasMessageContaining("API_TYPE");

        verifyNoInteractions(connectionLogsCrudService);
    }

    @Test
    void should_propagate_api_type_onto_log_rows() {
        when(connectionLogsCrudService.searchApiConnectionLogs(any(), any(SearchLogsFilters.class), any(), any())).thenReturn(
            new SearchLogsResponse<>(1, List.of(BaseConnectionLog.builder().apiId("api-1").build()))
        );

        var page = adapter.searchLogs(ORG, ENV, queryWith());

        assertThat(page.data()).hasSize(1);
        assertThat(page.data().getFirst().apiType()).isEqualTo("HTTP_PROXY");
        assertThat(page.data().getFirst().apiName()).isEqualTo("API 1");
    }

    @Test
    void should_carry_a_count_the_log_search_calls_a_lower_bound() {
        when(connectionLogsCrudService.searchApiConnectionLogs(any(), any(SearchLogsFilters.class), any(), any())).thenReturn(
            new SearchLogsResponse<>(10_000, List.of(BaseConnectionLog.builder().apiId("api-1").build()), null, true)
        );

        var page = adapter.searchLogs(ORG, ENV, queryWith());

        assertThat(page.totalCount()).hasValue(10_000);
        assertThat(page.totalCountIsLowerBound()).isTrue();
    }

    @Test
    void should_carry_an_exact_count_as_exact() {
        when(connectionLogsCrudService.searchApiConnectionLogs(any(), any(SearchLogsFilters.class), any(), any())).thenReturn(
            new SearchLogsResponse<>(1, List.of(BaseConnectionLog.builder().apiId("api-1").build()))
        );

        var page = adapter.searchLogs(ORG, ENV, queryWith());

        assertThat(page.totalCount()).hasValue(1);
        assertThat(page.totalCountIsLowerBound()).isFalse();
    }

    @Test
    void should_carry_the_trace_id_onto_log_rows() {
        // The correlation key is what turns a request row into a jump to its OTel trace, so it has to
        // travel on the light row, not only on the detail the drawer fetches afterwards.
        when(connectionLogsCrudService.searchApiConnectionLogs(any(), any(SearchLogsFilters.class), any(), any())).thenReturn(
            new SearchLogsResponse<>(1, List.of(BaseConnectionLog.builder().apiId("api-1").traceId(TRACE_ID).build()))
        );

        var row = adapter.searchLogs(ORG, ENV, queryWith()).data().getFirst();

        assertThat(row.traceId()).isEqualTo(TRACE_ID);
    }

    @Test
    void should_leave_the_trace_id_null_on_a_request_recorded_without_tracing() {
        // Tracing is off on most APIs; the row must then carry no key at all so the UI can drop the
        // action rather than offer a link to a trace that was never recorded.
        when(connectionLogsCrudService.searchApiConnectionLogs(any(), any(SearchLogsFilters.class), any(), any())).thenReturn(
            new SearchLogsResponse<>(1, List.of(BaseConnectionLog.builder().apiId("api-1").build()))
        );

        var row = adapter.searchLogs(ORG, ENV, queryWith()).data().getFirst();

        assertThat(row.traceId()).isNull();
    }

    @Test
    void should_hoist_the_kafka_client_software_onto_log_rows() {
        // The table offers a "Client library" column, so the light row has to carry the two fields —
        // not only the detail. They live in additional-metrics, like the client id already hoisted here.
        when(connectionLogsCrudService.searchApiConnectionLogs(any(), any(SearchLogsFilters.class), any(), any())).thenReturn(
            new SearchLogsResponse<>(
                1,
                List.of(
                    BaseConnectionLog.builder()
                        .apiId("api-1")
                        .additionalMetrics(
                            Map.of(
                                NativeApiMetricKeys.CLIENT_ID,
                                "rdkafka",
                                NativeApiMetricKeys.CLIENT_SOFTWARE_NAME,
                                "librdkafka",
                                NativeApiMetricKeys.CLIENT_SOFTWARE_VERSION,
                                "2.6.1"
                            )
                        )
                        .build()
                )
            )
        );

        var row = adapter.searchLogs(ORG, ENV, queryWith()).data().getFirst();

        assertThat(row.clientId()).isEqualTo("rdkafka");
        assertThat(row.clientSoftwareName()).isEqualTo("librdkafka");
        assertThat(row.clientSoftwareVersion()).isEqualTo("2.6.1");
    }

    @Test
    void should_leave_the_client_software_null_on_a_row_written_before_the_gateway_read_it() {
        // Distinct from the "unknown" sentinel a client advertises: here the gateway never wrote the
        // fields, and the UI must be able to drop the cell rather than render a misleading value.
        when(connectionLogsCrudService.searchApiConnectionLogs(any(), any(SearchLogsFilters.class), any(), any())).thenReturn(
            new SearchLogsResponse<>(
                1,
                List.of(
                    BaseConnectionLog.builder().apiId("api-1").additionalMetrics(Map.of(NativeApiMetricKeys.CLIENT_ID, "rdkafka")).build()
                )
            )
        );

        var row = adapter.searchLogs(ORG, ENV, queryWith()).data().getFirst();

        assertThat(row.clientSoftwareName()).isNull();
        assertThat(row.clientSoftwareVersion()).isNull();
    }

    @Test
    void should_hoist_the_kafka_principal_onto_the_row_once_the_organization_displays_end_users() {
        givenALogRowOfPrincipal("orders-service");

        var row = adapter.searchLogs(ORG, ENV, queryDisplayingTheEndUser()).data().getFirst();

        assertThat(row.principal()).isEqualTo("orders-service");
        assertThat(row.additionalMetrics()).containsEntry(NativeApiMetricKeys.PRINCIPAL, "orders-service");
    }

    @Test
    void should_leave_the_kafka_principal_off_the_row_and_its_additional_metrics_while_the_organization_does_not_display_end_users() {
        givenALogRowOfPrincipal("orders-service");

        var row = adapter.searchLogs(ORG, ENV, queryWith()).data().getFirst();

        assertThat(row.principal()).isNull();
        assertThat(row.additionalMetrics())
            .doesNotContainKey(NativeApiMetricKeys.PRINCIPAL)
            .containsEntry(NativeApiMetricKeys.CLIENT_ID, "rdkafka");
        assertThat(row.clientId()).isEqualTo("rdkafka");
    }

    @Test
    void should_leave_the_principal_null_when_the_api_does_not_report_it() {
        when(connectionLogsCrudService.searchApiConnectionLogs(any(), any(SearchLogsFilters.class), any(), any())).thenReturn(
            new SearchLogsResponse<>(
                1,
                List.of(
                    BaseConnectionLog.builder().apiId("api-1").additionalMetrics(Map.of(NativeApiMetricKeys.CLIENT_ID, "rdkafka")).build()
                )
            )
        );

        var row = adapter.searchLogs(ORG, ENV, queryDisplayingTheEndUser()).data().getFirst();

        assertThat(row.principal()).isNull();
    }

    @Test
    void should_serve_the_kafka_principal_on_the_log_detail_once_the_organization_displays_end_users() {
        givenADetailOfPrincipal("orders-service");

        var detail = adapterDisplayingEndUsers().getLogDetail(ORG, ENV, "api-1", "req-1").orElseThrow();

        assertThat(detail.principal()).isEqualTo("orders-service");
        assertThat(detail.additionalMetrics()).containsEntry(NativeApiMetricKeys.PRINCIPAL, "orders-service");
    }

    @Test
    void should_leave_the_kafka_principal_off_the_log_detail_and_its_additional_metrics_while_the_organization_does_not_display_end_users() {
        givenADetailOfPrincipal("orders-service");

        var detail = adapter.getLogDetail(ORG, ENV, "api-1", "req-1").orElseThrow();

        assertThat(detail.principal()).isNull();
        assertThat(detail.additionalMetrics())
            .doesNotContainKey(NativeApiMetricKeys.PRINCIPAL)
            .containsEntry(NativeApiMetricKeys.CLIENT_ID, "rdkafka");
        assertThat(detail.clientId()).isEqualTo("rdkafka");
    }

    private void givenALogRowOfPrincipal(String principal) {
        when(connectionLogsCrudService.searchApiConnectionLogs(any(), any(SearchLogsFilters.class), any(), any())).thenReturn(
            new SearchLogsResponse<>(
                1,
                List.of(
                    BaseConnectionLog.builder()
                        .apiId("api-1")
                        .additionalMetrics(Map.of(NativeApiMetricKeys.PRINCIPAL, principal, NativeApiMetricKeys.CLIENT_ID, "rdkafka"))
                        .build()
                )
            )
        );
    }

    private void givenADetailOfPrincipal(String principal) {
        when(analyticsQueryService.findApiMetricsDetail(any(), eq("api-1"), eq("req-1"))).thenReturn(
            Optional.of(
                io.gravitee.rest.api.model.v4.analytics.ApiMetricsDetail.builder()
                    .apiId("api-1")
                    .requestId("req-1")
                    .additionalMetrics(Map.of(NativeApiMetricKeys.PRINCIPAL, principal, NativeApiMetricKeys.CLIENT_ID, "rdkafka"))
                    .build()
            )
        );
    }

    private ObservabilityLogsDataPortAdapter adapterDisplayingEndUsers() {
        return new ObservabilityLogsDataPortAdapter(
            aggregatedMessageLogCrudService,
            connectionLogsCrudService,
            authzDecisionLogsCrudService,
            guardrailDecisionLogsCrudService,
            analyticsQueryService,
            userContextLoader,
            planCrudService,
            applicationCrudService,
            instanceQueryService,
            apiProductQueryService,
            apiCrudService,
            new AdditionalMetricGrammarPortAdapter(),
            ORG::equals
        );
    }

    @Nested
    class HttpStatusFilter {

        @Test
        void should_translate_eq_to_single_status() {
            stubEmptySearchResult();
            var query = queryWith(new FilterCondition("HTTP_STATUS", FilterOperator.EQ, List.of("200")));

            adapter.searchLogs(ORG, ENV, query);

            assertThat(captureSearchFilters().statuses()).containsExactly(200);
        }

        @Test
        void should_translate_gte_to_status_range_with_open_upper_bound() {
            stubEmptySearchResult();
            var query = queryWith(new FilterCondition("HTTP_STATUS", FilterOperator.GTE, List.of("500")));

            adapter.searchLogs(ORG, ENV, query);

            var ranges = captureSearchFilters().statusRanges();
            assertThat(ranges).hasSize(1);
            assertThat(ranges.getFirst().gte()).isEqualTo(500);
            assertThat(ranges.getFirst().lte()).isNull();
        }

        @Test
        void should_translate_lte_to_status_range_with_open_lower_bound() {
            stubEmptySearchResult();
            var query = queryWith(new FilterCondition("HTTP_STATUS", FilterOperator.LTE, List.of("299")));

            adapter.searchLogs(ORG, ENV, query);

            var ranges = captureSearchFilters().statusRanges();
            assertThat(ranges).hasSize(1);
            assertThat(ranges.getFirst().gte()).isNull();
            assertThat(ranges.getFirst().lte()).isEqualTo(299);
        }

        @Test
        void should_merge_gte_and_lte_into_single_closed_range() {
            stubEmptySearchResult();
            var query = queryWith(
                new FilterCondition("HTTP_STATUS", FilterOperator.GTE, List.of("400")),
                new FilterCondition("HTTP_STATUS", FilterOperator.LTE, List.of("500"))
            );

            adapter.searchLogs(ORG, ENV, query);

            var ranges = captureSearchFilters().statusRanges();
            assertThat(ranges).hasSize(1);
            assertThat(ranges.getFirst().gte()).isEqualTo(400);
            assertThat(ranges.getFirst().lte()).isEqualTo(500);
        }

        @Test
        void should_reject_inverted_gte_lte_range() {
            var query = queryWith(
                new FilterCondition("HTTP_STATUS", FilterOperator.GTE, List.of("500")),
                new FilterCondition("HTTP_STATUS", FilterOperator.LTE, List.of("200"))
            );

            assertThatThrownBy(() -> adapter.searchLogs(ORG, ENV, query))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("gte")
                .hasMessageContaining("lte");
        }

        @Test
        void should_reject_out_of_range_status_code() {
            var query = queryWith(new FilterCondition("HTTP_STATUS", FilterOperator.EQ, List.of("1000")));

            assertThatThrownBy(() -> adapter.searchLogs(ORG, ENV, query))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("1000");
        }

        @Test
        void should_reject_status_code_below_minimum() {
            var query = queryWith(new FilterCondition("HTTP_STATUS", FilterOperator.EQ, List.of("99")));

            assertThatThrownBy(() -> adapter.searchLogs(ORG, ENV, query))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("99");
        }

        @Test
        void should_reject_non_numeric_status_code() {
            var query = queryWith(new FilterCondition("HTTP_STATUS", FilterOperator.EQ, List.of("abc")));

            assertThatThrownBy(() -> adapter.searchLogs(ORG, ENV, query))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("abc");
        }
    }

    @Nested
    class HttpStatusCodeGroupFilter {

        @Test
        void should_pass_single_group_key() {
            stubEmptySearchResult();
            var query = queryWith(new FilterCondition("HTTP_STATUS_CODE_GROUP", FilterOperator.EQ, List.of("2XX")));

            adapter.searchLogs(ORG, ENV, query);

            assertThat(captureSearchFilters().statusCodeGroups()).containsExactly("2XX");
        }

        @Test
        void should_pass_multiple_group_keys() {
            stubEmptySearchResult();
            var query = queryWith(new FilterCondition("HTTP_STATUS_CODE_GROUP", FilterOperator.IN, List.of("2XX", "4XX")));

            adapter.searchLogs(ORG, ENV, query);

            assertThat(captureSearchFilters().statusCodeGroups()).containsExactlyInAnyOrder("2XX", "4XX");
        }

        @Test
        void should_normalize_group_key_to_uppercase() {
            stubEmptySearchResult();
            var query = queryWith(new FilterCondition("HTTP_STATUS_CODE_GROUP", FilterOperator.EQ, List.of("5xx")));

            adapter.searchLogs(ORG, ENV, query);

            assertThat(captureSearchFilters().statusCodeGroups()).containsExactly("5XX");
        }

        @Test
        void should_not_mix_groups_into_status_ranges() {
            stubEmptySearchResult();
            var query = queryWith(new FilterCondition("HTTP_STATUS_CODE_GROUP", FilterOperator.EQ, List.of("2XX")));

            adapter.searchLogs(ORG, ENV, query);

            assertThat(captureSearchFilters().statusRanges()).isEmpty();
        }

        @Test
        void should_reject_unknown_group() {
            var query = queryWith(new FilterCondition("HTTP_STATUS_CODE_GROUP", FilterOperator.EQ, List.of("9XX")));

            assertThatThrownBy(() -> adapter.searchLogs(ORG, ENV, query))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("9XX");
        }
    }

    @Nested
    class LlmMcpFilters {

        @Test
        void should_translate_llm_proxy_model() {
            stubEmptySearchResult();
            var query = queryWith(new FilterCondition("LLM_PROXY_MODEL", FilterOperator.IN, List.of("gpt-4", "claude-3")));

            adapter.searchLogs(ORG, ENV, query);

            assertThat(captureSearchFilters().llmProxyModels()).containsExactlyInAnyOrder("gpt-4", "claude-3");
        }

        @Test
        void should_translate_llm_proxy_provider() {
            stubEmptySearchResult();
            var query = queryWith(new FilterCondition("LLM_PROXY_PROVIDER", FilterOperator.IN, List.of("openai")));

            adapter.searchLogs(ORG, ENV, query);

            assertThat(captureSearchFilters().llmProxyProviders()).containsExactly("openai");
        }

        @Test
        void should_translate_mcp_proxy_tool() {
            stubEmptySearchResult();
            var query = queryWith(new FilterCondition("MCP_PROXY_TOOL", FilterOperator.IN, List.of("tool-1")));

            adapter.searchLogs(ORG, ENV, query);

            assertThat(captureSearchFilters().mcpProxyTools()).containsExactly("tool-1");
        }

        @Test
        void should_translate_mcp_proxy_resource() {
            stubEmptySearchResult();
            var query = queryWith(new FilterCondition("MCP_PROXY_RESOURCE", FilterOperator.IN, List.of("res-1")));

            adapter.searchLogs(ORG, ENV, query);

            assertThat(captureSearchFilters().mcpProxyResources()).containsExactly("res-1");
        }

        @Test
        void should_translate_mcp_proxy_prompt() {
            stubEmptySearchResult();
            var query = queryWith(new FilterCondition("MCP_PROXY_PROMPT", FilterOperator.IN, List.of("prompt-1")));

            adapter.searchLogs(ORG, ENV, query);

            assertThat(captureSearchFilters().mcpProxyPrompts()).containsExactly("prompt-1");
        }
    }

    @Nested
    class TenantFilter {

        @Test
        void should_translate_tenant() {
            stubEmptySearchResult();
            var query = queryWith(new FilterCondition("TENANT", FilterOperator.IN, List.of("tenant-a", "tenant-b")));

            adapter.searchLogs(ORG, ENV, query);

            assertThat(captureSearchFilters().tenants()).containsExactlyInAnyOrder("tenant-a", "tenant-b");
        }

        @Test
        void should_leave_tenants_empty_when_not_requested() {
            stubEmptySearchResult();

            adapter.searchLogs(ORG, ENV, queryWith());

            assertThat(captureSearchFilters().tenants()).isEmpty();
        }
    }

    @Nested
    class ResponseTimeFilter {

        @Test
        void should_translate_gte_to_response_time_from() {
            stubEmptySearchResult();
            var query = queryWith(new FilterCondition("HTTP_GATEWAY_RESPONSE_TIME", FilterOperator.GTE, List.of("100")));

            adapter.searchLogs(ORG, ENV, query);

            var ranges = captureSearchFilters().responseTimeRanges();
            assertThat(ranges).hasSize(1);
            assertThat(ranges.getFirst().from()).isEqualTo(100L);
            assertThat(ranges.getFirst().to()).isNull();
        }

        @Test
        void should_translate_lte_to_response_time_to() {
            stubEmptySearchResult();
            var query = queryWith(new FilterCondition("HTTP_GATEWAY_RESPONSE_TIME", FilterOperator.LTE, List.of("500")));

            adapter.searchLogs(ORG, ENV, query);

            var ranges = captureSearchFilters().responseTimeRanges();
            assertThat(ranges).hasSize(1);
            assertThat(ranges.getFirst().from()).isNull();
            assertThat(ranges.getFirst().to()).isEqualTo(500L);
        }

        @Test
        void should_translate_eq_to_exact_range() {
            stubEmptySearchResult();
            var query = queryWith(new FilterCondition("HTTP_GATEWAY_RESPONSE_TIME", FilterOperator.EQ, List.of("250")));

            adapter.searchLogs(ORG, ENV, query);

            var ranges = captureSearchFilters().responseTimeRanges();
            assertThat(ranges).hasSize(1);
            assertThat(ranges.getFirst().from()).isEqualTo(250L);
            assertThat(ranges.getFirst().to()).isEqualTo(250L);
        }
    }

    @Nested
    class OtherFilters {

        @Test
        void should_translate_http_method() {
            stubEmptySearchResult();
            var query = queryWith(new FilterCondition("HTTP_METHOD", FilterOperator.EQ, List.of("GET")));

            adapter.searchLogs(ORG, ENV, query);

            assertThat(captureSearchFilters().methods()).containsExactly(HttpMethod.GET);
        }

        @Test
        void should_fallback_to_other_for_unknown_method() {
            stubEmptySearchResult();
            var query = queryWith(new FilterCondition("HTTP_METHOD", FilterOperator.EQ, List.of("UNKNOWN")));

            adapter.searchLogs(ORG, ENV, query);

            assertThat(captureSearchFilters().methods()).containsExactly(HttpMethod.OTHER);
        }

        @Test
        void should_translate_application_filter() {
            stubEmptySearchResult();
            var query = queryWith(new FilterCondition("APPLICATION", FilterOperator.IN, List.of("app-1", "app-2")));

            adapter.searchLogs(ORG, ENV, query);

            assertThat(captureSearchFilters().applicationIds()).containsExactlyInAnyOrder("app-1", "app-2");
        }

        @Test
        void should_translate_uri_filter() {
            stubEmptySearchResult();
            var query = queryWith(new FilterCondition("URI", FilterOperator.STARTS_WITH, List.of("/api/v1/users")));

            adapter.searchLogs(ORG, ENV, query);

            assertThat(captureSearchFilters().uri()).isEqualTo("/api/v1/users");
        }

        @Test
        void should_translate_an_endpoint_prefix_as_typed() {
            stubEmptySearchResult();
            var query = queryWith(new FilterCondition("ENDPOINT", FilterOperator.STARTS_WITH, List.of("https://backend.example.com")));

            adapter.searchLogs(ORG, ENV, query);

            assertThat(captureSearchFilters().endpoint()).isEqualTo("https://backend.example.com");
            assertThat(captureSearchFilters().uri()).isNull();
        }

        @Test
        void should_translate_one_consumer_address_as_a_dimension() {
            stubEmptySearchResult();
            var query = queryWith(new FilterCondition("CONSUMER_IP", FilterOperator.EQ, List.of("10.0.0.8")));

            adapter.searchLogs(ORG, ENV, query);

            assertThat(captureSearchFilters().dimensions()).containsExactly(
                new SearchLogsFilters.DimensionCondition(
                    "CONSUMER_IP",
                    SearchLogsFilters.DimensionCondition.Operator.EQ,
                    List.of("10.0.0.8")
                )
            );
            assertThat(captureSearchFilters().uri()).isNull();
            assertThat(captureSearchFilters().endpoint()).isNull();
        }

        @Test
        void should_translate_several_consumer_addresses_as_one_dimension() {
            stubEmptySearchResult();
            var query = queryWith(new FilterCondition("CONSUMER_IP", FilterOperator.IN, List.of("10.0.0.8", "10.0.0.9")));

            adapter.searchLogs(ORG, ENV, query);

            assertThat(captureSearchFilters().dimensions()).containsExactly(
                new SearchLogsFilters.DimensionCondition(
                    "CONSUMER_IP",
                    SearchLogsFilters.DimensionCondition.Operator.IN,
                    List.of("10.0.0.8", "10.0.0.9")
                )
            );
            assertThat(captureSearchFilters().uri()).isNull();
            assertThat(captureSearchFilters().endpoint()).isNull();
        }

        @Test
        void should_translate_an_http_path_as_an_exact_dimension() {
            stubEmptySearchResult();
            var query = queryWith(new FilterCondition("HTTP_PATH", FilterOperator.EQ, List.of("/orders")));

            adapter.searchLogs(ORG, ENV, query);

            assertThat(captureSearchFilters().dimensions()).containsExactly(
                new SearchLogsFilters.DimensionCondition("HTTP_PATH", SearchLogsFilters.DimensionCondition.Operator.EQ, List.of("/orders"))
            );
            assertThat(captureSearchFilters().uri()).isNull();
            assertThat(captureSearchFilters().endpoint()).isNull();
        }

        @Test
        void should_translate_the_other_dashboard_dimensions() {
            stubEmptySearchResult();
            var query = queryWith(
                new FilterCondition("HOST", FilterOperator.EQ, List.of("api.example.com")),
                new FilterCondition("HTTP_PATH_MAPPING", FilterOperator.IN, List.of("/orders/:id")),
                new FilterCondition("GEO_IP_COUNTRY", FilterOperator.EQ, List.of("FR")),
                new FilterCondition("GEO_IP_REGION", FilterOperator.EQ, List.of("IDF")),
                new FilterCondition("GEO_IP_CITY", FilterOperator.EQ, List.of("Paris")),
                new FilterCondition("GEO_IP_CONTINENT", FilterOperator.EQ, List.of("EU")),
                new FilterCondition("HTTP_USER_AGENT_OS_NAME", FilterOperator.EQ, List.of("Linux")),
                new FilterCondition("HTTP_USER_AGENT_DEVICE", FilterOperator.EQ, List.of("Other")),
                new FilterCondition("GATEWAY", FilterOperator.EQ, List.of("gw-1"))
            );

            adapter.searchLogs(ORG, ENV, query);

            assertThat(captureSearchFilters().uri()).isNull();
            assertThat(captureSearchFilters().endpoint()).isNull();
            assertThat(captureSearchFilters().dimensions())
                .extracting(SearchLogsFilters.DimensionCondition::name)
                .containsExactly(
                    "HOST",
                    "HTTP_PATH_MAPPING",
                    "GEO_IP_COUNTRY",
                    "GEO_IP_REGION",
                    "GEO_IP_CITY",
                    "GEO_IP_CONTINENT",
                    "HTTP_USER_AGENT_OS_NAME",
                    "HTTP_USER_AGENT_DEVICE",
                    "GATEWAY"
                );
        }

        @Test
        void should_reject_a_blank_endpoint_the_way_payload_does() {
            var query = queryWith(new FilterCondition("ENDPOINT", FilterOperator.STARTS_WITH, List.of("   ")));

            assertThatThrownBy(() -> adapter.searchLogs(ORG, ENV, query))
                .isInstanceOf(UnsupportedObservabilityFilterException.class)
                .hasMessageContaining("non-blank");
            verifyNoInteractions(connectionLogsCrudService);
        }

        @Test
        void should_keep_an_endpoint_prefix_when_a_blank_value_comes_first() {
            stubEmptySearchResult();
            var query = queryWith(new FilterCondition("ENDPOINT", FilterOperator.STARTS_WITH, List.of("", "https://backend.example.com")));

            adapter.searchLogs(ORG, ENV, query);

            assertThat(captureSearchFilters().endpoint()).isEqualTo("https://backend.example.com");
        }

        @Test
        void should_reject_a_blank_dimension_the_way_payload_does() {
            var query = queryWith(new FilterCondition("CONSUMER_IP", FilterOperator.EQ, List.of("   ")));

            assertThatThrownBy(() -> adapter.searchLogs(ORG, ENV, query))
                .isInstanceOf(UnsupportedObservabilityFilterException.class)
                .hasMessageContaining("non-blank");
            verifyNoInteractions(connectionLogsCrudService);
        }

        @Test
        void should_reject_a_consumer_ip_that_is_not_an_address() {
            var query = queryWith(new FilterCondition("CONSUMER_IP", FilterOperator.EQ, List.of("10.0.0")));

            assertThatThrownBy(() -> adapter.searchLogs(ORG, ENV, query))
                .isInstanceOf(UnsupportedObservabilityFilterException.class)
                .hasMessageContaining("is not an IP address")
                .extracting(ex -> ((UnsupportedObservabilityFilterException) ex).getTechnicalCode())
                .isEqualTo("observability.filter.invalid_ip_address");
            verifyNoInteractions(connectionLogsCrudService);
        }

        @Test
        void should_translate_an_ipv6_consumer_address_as_a_dimension() {
            stubEmptySearchResult();
            var query = queryWith(new FilterCondition("CONSUMER_IP", FilterOperator.EQ, List.of("2001:db8::1")));

            adapter.searchLogs(ORG, ENV, query);

            assertThat(captureSearchFilters().dimensions()).containsExactly(
                new SearchLogsFilters.DimensionCondition(
                    "CONSUMER_IP",
                    SearchLogsFilters.DimensionCondition.Operator.EQ,
                    List.of("2001:db8::1")
                )
            );
        }

        @Test
        void should_reject_a_zone_suffixed_consumer_ip() {
            var query = queryWith(new FilterCondition("CONSUMER_IP", FilterOperator.EQ, List.of("fe80::1%eth0")));

            assertThatThrownBy(() -> adapter.searchLogs(ORG, ENV, query))
                .isInstanceOf(UnsupportedObservabilityFilterException.class)
                .extracting(ex -> ((UnsupportedObservabilityFilterException) ex).getTechnicalCode())
                .isEqualTo("observability.filter.invalid_ip_address");
            verifyNoInteractions(connectionLogsCrudService);
        }

        @Test
        void should_keep_a_dimension_value_when_a_blank_value_comes_first() {
            stubEmptySearchResult();
            var query = queryWith(new FilterCondition("CONSUMER_IP", FilterOperator.EQ, List.of("", "10.0.0.8")));

            adapter.searchLogs(ORG, ENV, query);

            assertThat(captureSearchFilters().dimensions()).containsExactly(
                new SearchLogsFilters.DimensionCondition(
                    "CONSUMER_IP",
                    SearchLogsFilters.DimensionCondition.Operator.EQ,
                    List.of("10.0.0.8")
                )
            );
        }

        @Test
        void should_drop_blank_values_from_an_in_dimension() {
            stubEmptySearchResult();
            var query = queryWith(new FilterCondition("HOST", FilterOperator.IN, List.of("", "api.example.com", "   ")));

            adapter.searchLogs(ORG, ENV, query);

            assertThat(captureSearchFilters().dimensions()).containsExactly(
                new SearchLogsFilters.DimensionCondition(
                    "HOST",
                    SearchLogsFilters.DimensionCondition.Operator.IN,
                    List.of("api.example.com")
                )
            );
        }
    }

    /**
     * {@link ObservabilityLogsDataPortAdapter#LOG_DIMENSIONS} must stay aligned with the catalog.
     * A missing switch arm is caught by {@link #every_connection_logs_filter_should_change_the_search_filters},
     * which fails when a LOGS filter neither changes {@code SearchLogsFilters} nor refuses.
     */
    @Test
    void log_dimension_allowlist_should_stay_on_logs_in_the_catalog() {
        SoftAssertions softly = new SoftAssertions();
        for (String name : ObservabilityLogsDataPortAdapter.LOG_DIMENSIONS) {
            var filter = StaticFilters.valueOf(name);
            softly.assertThat(filter.toSpec().signals()).as("%s must stay on logs", name).contains(Signal.LOGS, Signal.ANALYTICS);
        }
        softly.assertThat(ObservabilityLogsDataPortAdapter.LOG_DIMENSIONS).doesNotContain("ZONE");
        softly.assertAll();
    }

    /**
     * A connection-log filter this adapter does not copy onto {@code SearchLogsFilters} is a no-op.
     * A refusal is a different outcome and is recorded on its own, so one failure does not hide the rest.
     * API and ENTRYPOINT are applied before this switch. Decision-only filters are not connection logs.
     */
    @Test
    void every_connection_logs_filter_should_change_the_search_filters() {
        stubEmptySearchResult();
        var unfiltered = captureSearchFiltersAfter(List.of());
        var softly = new SoftAssertions();

        for (StaticFilters filter : StaticFilters.values()) {
            var spec = filter.toSpec();
            if (!spec.signals().contains(Signal.LOGS) || appliedOutsideThisTranslation(filter)) {
                continue;
            }
            for (FilterOperator operator : spec.operators()) {
                clearInvocations(connectionLogsCrudService);
                try {
                    var filtered = captureSearchFiltersAfter(
                        List.of(new FilterCondition(filter.filterName(), operator, List.of(sampleValue(filter))))
                    );
                    softly
                        .assertThat(filtered)
                        .as("Filter %s with operator %s does not change the search filters", filter.filterName(), operator)
                        .isNotEqualTo(unfiltered);
                } catch (RuntimeException ex) {
                    softly.fail("Filter %s with operator %s was refused: %s", filter.filterName(), operator, ex.getMessage());
                }
            }
        }

        softly.assertAll();
    }

    @Nested
    class NativeKafkaFields {

        @Test
        void should_translate_native_connection_status_filter() {
            stubEmptySearchResult();
            var query = queryWith(
                new FilterCondition("NATIVE_CONNECTION_STATUS", FilterOperator.IN, List.of("CONNECTED", "SESSION_ERROR"))
            );

            adapter.searchLogs(ORG, ENV, query);

            assertThat(captureSearchFilters().nativeConnectionStatuses()).containsExactlyInAnyOrder("CONNECTED", "SESSION_ERROR");
        }

        @Test
        void should_translate_kafka_client_id_filter() {
            stubEmptySearchResult();
            var query = queryWith(new FilterCondition("NATIVE_CLIENT_ID", FilterOperator.IN, List.of("rdkafka", "adminclient-1")));

            adapter.searchLogs(ORG, ENV, query);

            assertThat(captureSearchFilters().nativeClientIds()).containsExactlyInAnyOrder("rdkafka", "adminclient-1");
        }

        @Test
        void should_translate_kafka_client_library_filter() {
            stubEmptySearchResult();
            // 'unknown' is a selectable population, not an absence: it is every client that advertised
            // no library (KafkaJS, anything on ApiVersions v0-v2).
            var query = queryWith(new FilterCondition("NATIVE_CLIENT_SOFTWARE_NAME", FilterOperator.IN, List.of("librdkafka", "unknown")));

            adapter.searchLogs(ORG, ENV, query);

            assertThat(captureSearchFilters().nativeClientSoftwareNames()).containsExactlyInAnyOrder("librdkafka", "unknown");
        }

        @Test
        void should_translate_kafka_client_library_version_filter() {
            stubEmptySearchResult();
            var query = queryWith(new FilterCondition("NATIVE_CLIENT_SOFTWARE_VERSION", FilterOperator.IN, List.of("1.8.2", "2.6.1")));

            adapter.searchLogs(ORG, ENV, query);

            assertThat(captureSearchFilters().nativeClientSoftwareVersions()).containsExactlyInAnyOrder("1.8.2", "2.6.1");
        }

        @Test
        void should_translate_kafka_principal_filter() {
            stubEmptySearchResult();
            var query = queryWith(new FilterCondition("NATIVE_PRINCIPAL", FilterOperator.IN, List.of("orders-service", "orders256")));

            adapter.searchLogs(ORG, ENV, query);

            assertThat(captureSearchFilters().nativePrincipals()).containsExactlyInAnyOrder("orders-service", "orders256");
        }

        @Test
        void should_translate_failure_origin_filter() {
            stubEmptySearchResult();
            var query = queryWith(new FilterCondition("FAILURE_ORIGIN", FilterOperator.IN, List.of("GATEWAY_TO_BROKER", "NONE")));

            adapter.searchLogs(ORG, ENV, query);

            assertThat(captureSearchFilters().failureOrigins()).containsExactlyInAnyOrder("GATEWAY_TO_BROKER", "NONE");
        }

        @Test
        void should_hoist_native_fields_and_derive_failure_origin() {
            when(connectionLogsCrudService.searchApiConnectionLogs(any(), any(SearchLogsFilters.class), any(), any())).thenReturn(
                new SearchLogsResponse<>(
                    1,
                    List.of(
                        BaseConnectionLog.builder()
                            .apiId("api-1")
                            .errorKey("BROKER_NOT_AVAILABLE")
                            .additionalMetrics(
                                Map.of(
                                    "keyword_native-kafka_connection-status",
                                    "SESSION_ERROR",
                                    "keyword_native-kafka_client-id",
                                    "orders-consumer",
                                    "keyword_native-kafka_broker-id",
                                    "1",
                                    "long_native-kafka_connection-duration-ms",
                                    1250L
                                )
                            )
                            .build()
                    )
                )
            );

            var page = adapter.searchLogs(ORG, ENV, queryWith());

            var entry = page.data().getFirst();
            assertThat(entry.connectionStatus()).isEqualTo("SESSION_ERROR");
            assertThat(entry.failureOrigin()).isEqualTo(FailureOrigin.GATEWAY_TO_BROKER);
            assertThat(entry.clientId()).isEqualTo("orders-consumer");
            assertThat(entry.brokerId()).isEqualTo("1");
            assertThat(entry.connectionDurationMs()).isEqualTo(1250L);
        }

        @Test
        void should_read_duration_from_legacy_keyword_key_as_fallback() {
            when(connectionLogsCrudService.searchApiConnectionLogs(any(), any(SearchLogsFilters.class), any(), any())).thenReturn(
                new SearchLogsResponse<>(
                    1,
                    List.of(
                        BaseConnectionLog.builder()
                            .apiId("api-1")
                            .additionalMetrics(
                                Map.of(
                                    "keyword_native-kafka_connection-status",
                                    "CONNECTION_ERROR",
                                    "keyword_native-kafka_connection-duration-ms",
                                    "740"
                                )
                            )
                            .build()
                    )
                )
            );

            var page = adapter.searchLogs(ORG, ENV, queryWith());

            assertThat(page.data().getFirst().connectionDurationMs()).isEqualTo(740L);
        }

        @Test
        void should_propagate_host_and_subscription_id_onto_log_rows() {
            when(connectionLogsCrudService.searchApiConnectionLogs(any(), any(SearchLogsFilters.class), any(), any())).thenReturn(
                new SearchLogsResponse<>(
                    1,
                    List.of(BaseConnectionLog.builder().apiId("api-1").host("kafka.orders.gravitee.dev").subscriptionId("sub-1").build())
                )
            );

            var page = adapter.searchLogs(ORG, ENV, queryWith());

            assertThat(page.data().getFirst().host()).isEqualTo("kafka.orders.gravitee.dev");
            assertThat(page.data().getFirst().subscriptionId()).isEqualTo("sub-1");
        }

        @Test
        void should_not_derive_failure_origin_for_rows_without_connection_status() {
            when(connectionLogsCrudService.searchApiConnectionLogs(any(), any(SearchLogsFilters.class), any(), any())).thenReturn(
                new SearchLogsResponse<>(1, List.of(BaseConnectionLog.builder().apiId("api-1").errorKey("GATEWAY_TIMEOUT").build()))
            );

            var page = adapter.searchLogs(ORG, ENV, queryWith());

            var entry = page.data().getFirst();
            assertThat(entry.connectionStatus()).isNull();
            assertThat(entry.failureOrigin()).isNull();
            assertThat(entry.clientId()).isNull();
            assertThat(entry.brokerId()).isNull();
            assertThat(entry.connectionDurationMs()).isNull();
        }
    }

    @Nested
    class AdditionalMetricFields {

        @Test
        void should_carry_each_condition_by_its_wire_name() {
            stubEmptySearchResult();
            var query = queryWith(
                new FilterCondition("additional-metrics.keyword_fraud-check_tier", FilterOperator.IN, List.of("high", "medium")),
                new FilterCondition("additional-metrics.long_failover_count", FilterOperator.GTE, List.of("1")),
                new FilterCondition("additional-metrics.long_failover_count", FilterOperator.LTE, List.of("2")),
                new FilterCondition("additional-metrics.bool_cache_hit", FilterOperator.EQ, List.of("true"))
            );

            adapter.searchLogs(ORG, ENV, query);

            assertThat(captureSearchFilters().additionalMetrics()).containsExactly(
                new AdditionalMetricCondition(
                    "additional-metrics.keyword_fraud-check_tier",
                    AdditionalMetricCondition.Operator.IN,
                    List.of("high", "medium")
                ),
                new AdditionalMetricCondition(
                    "additional-metrics.long_failover_count",
                    AdditionalMetricCondition.Operator.GTE,
                    List.of("1")
                ),
                new AdditionalMetricCondition(
                    "additional-metrics.long_failover_count",
                    AdditionalMetricCondition.Operator.LTE,
                    List.of("2")
                ),
                new AdditionalMetricCondition("additional-metrics.bool_cache_hit", AdditionalMetricCondition.Operator.EQ, List.of("true"))
            );
        }

        @Test
        void should_carry_a_custom_condition_by_its_custom_name() {
            stubEmptySearchResult();
            var query = queryWith(
                new FilterCondition("custom.fraud-tier", FilterOperator.IN, List.of("high", "medium")),
                new FilterCondition("custom.merchant-id", FilterOperator.EQ, List.of("m-42"))
            );

            adapter.searchLogs(ORG, ENV, query);

            assertThat(captureSearchFilters().additionalMetrics()).containsExactly(
                new AdditionalMetricCondition("custom.fraud-tier", AdditionalMetricCondition.Operator.IN, List.of("high", "medium")),
                new AdditionalMetricCondition("custom.merchant-id", AdditionalMetricCondition.Operator.EQ, List.of("m-42"))
            );
        }

        @Test
        void should_keep_them_next_to_the_built_in_filters() {
            stubEmptySearchResult();
            var query = queryWith(
                new FilterCondition("HTTP_STATUS", FilterOperator.EQ, List.of("200")),
                new FilterCondition("additional-metrics.keyword_fraud-check_tier", FilterOperator.EQ, List.of("high"))
            );

            adapter.searchLogs(ORG, ENV, query);

            var filters = captureSearchFilters();
            assertThat(filters.statuses()).containsExactly(200);
            assertThat(filters.additionalMetrics())
                .extracting(AdditionalMetricCondition::name)
                .containsExactly("additional-metrics.keyword_fraud-check_tier");
        }

        @Test
        void should_leave_them_empty_when_not_requested() {
            stubEmptySearchResult();

            adapter.searchLogs(ORG, ENV, queryWith());

            assertThat(captureSearchFilters().additionalMetrics()).isEmpty();
        }

        @ParameterizedTest
        @EnumSource(AdditionalMetricCondition.Operator.class)
        void should_carry_every_operator_a_condition_can_take(AdditionalMetricCondition.Operator operator) {
            stubEmptySearchResult();
            var query = queryWith(
                new FilterCondition("additional-metrics.long_failover_count", FilterOperator.valueOf(operator.name()), List.of("1"))
            );

            adapter.searchLogs(ORG, ENV, query);

            assertThat(captureSearchFilters().additionalMetrics())
                .extracting(AdditionalMetricCondition::operator)
                .containsExactly(operator);
        }

        @Test
        void should_refuse_a_name_outside_the_grammar_naming_it() {
            var query = queryWith(new FilterCondition("additional-metrics.float_ratio", FilterOperator.EQ, List.of("1")));

            assertThatThrownBy(() -> adapter.searchLogs(ORG, ENV, query))
                .isInstanceOf(UnsupportedObservabilityFilterException.class)
                .hasMessage("Filter 'additional-metrics.float_ratio' is not yet supported for log search")
                .extracting("technicalCode")
                .isEqualTo("observability.filter.search_translation_not_supported");
            verifyNoInteractions(connectionLogsCrudService);
        }
    }

    @Nested
    class PayloadFilter {

        @Test
        void should_translate_payload_contains_to_body_text() {
            stubEmptySearchResult();
            var query = queryWith(new FilterCondition("PAYLOAD", FilterOperator.CONTAINS, List.of("error 500")));

            adapter.searchLogs(ORG, ENV, query);

            assertThat(captureSearchFilters().bodyText()).isEqualTo("error 500");
        }

        @Test
        void should_reject_empty_payload_values() {
            var query = queryWith(new FilterCondition("PAYLOAD", FilterOperator.CONTAINS, List.of()));

            assertThatThrownBy(() -> adapter.searchLogs(ORG, ENV, query))
                .isInstanceOf(UnsupportedObservabilityFilterException.class)
                .hasMessageContaining("non-blank");
        }

        @Test
        void should_use_first_value_when_multiple_payload_values_provided() {
            stubEmptySearchResult();
            var query = queryWith(new FilterCondition("PAYLOAD", FilterOperator.CONTAINS, List.of("first", "second")));

            adapter.searchLogs(ORG, ENV, query);

            assertThat(captureSearchFilters().bodyText()).isEqualTo("first");
        }

        @Test
        void should_combine_payload_with_other_filters() {
            stubEmptySearchResult();
            var query = queryWith(
                new FilterCondition("PAYLOAD", FilterOperator.CONTAINS, List.of("quantum")),
                new FilterCondition("HTTP_STATUS", FilterOperator.EQ, List.of("200")),
                new FilterCondition("HTTP_METHOD", FilterOperator.EQ, List.of("POST"))
            );

            adapter.searchLogs(ORG, ENV, query);

            var filters = captureSearchFilters();
            assertThat(filters.bodyText()).isEqualTo("quantum");
            assertThat(filters.statuses()).containsExactly(200);
            assertThat(filters.methods()).containsExactly(HttpMethod.POST);
        }

        @Test
        void should_translate_payload_with_special_characters() {
            stubEmptySearchResult();
            var query = queryWith(new FilterCondition("PAYLOAD", FilterOperator.CONTAINS, List.of("{\"key\":\"value\"}")));

            adapter.searchLogs(ORG, ENV, query);

            assertThat(captureSearchFilters().bodyText()).isEqualTo("{\"key\":\"value\"}");
        }
    }

    @Nested
    class TrafficScopeMapping {

        @Test
        void should_hand_the_traffic_scope_to_the_platform() {
            stubEmptySearchResult();
            var query = LogsSearchQuery.builder()
                .apiIds(Set.of("orders", "studio"))
                .apisById(Map.of())
                .conditions(List.of())
                .page(1)
                .perPage(20)
                .trafficScope(new TrafficScope(Set.of("studio"), Set.of("mcp")))
                .build();

            adapter.searchLogs(ORG, ENV, query);

            var captor = ArgumentCaptor.forClass(SearchLogsFilters.class);
            verify(connectionLogsCrudService).searchApiConnectionLogs(any(), captor.capture(), any(), any());
            assertThat(captor.getValue().trafficScope()).isEqualTo(new SearchLogsFilters.TrafficScope(Set.of("studio"), Set.of("mcp")));
        }

        @Test
        void should_leave_the_traffic_scope_unset_when_the_api_type_alone_decides() {
            stubEmptySearchResult();

            adapter.searchLogs(ORG, ENV, queryWith());

            var captor = ArgumentCaptor.forClass(SearchLogsFilters.class);
            verify(connectionLogsCrudService).searchApiConnectionLogs(any(), captor.capture(), any(), any());
            assertThat(captor.getValue().trafficScope()).isNull();
        }
    }

    @Nested
    class EntrypointScopeMapping {

        @Test
        void should_hand_the_entrypoint_scope_to_the_platform_as_is() {
            stubEmptySearchResult();
            var query = LogsSearchQuery.builder()
                .apiIds(Set.of("api-1"))
                .apisById(Map.of("api-1", new ApiReference("API 1", "HTTP_PROXY")))
                .conditions(List.of())
                .page(1)
                .perPage(20)
                .entrypointScope(EntrypointScope.exactly(List.of("mcp-studio", "(none)")))
                .build();

            adapter.searchLogs(ORG, ENV, query);

            var captor = ArgumentCaptor.forClass(SearchLogsFilters.class);
            verify(connectionLogsCrudService).searchApiConnectionLogs(any(), captor.capture(), any(), any());
            assertThat(captor.getValue().entrypointScope()).isEqualTo(
                new SearchLogsFilters.EntrypointScope(SearchLogsFilters.EntrypointScope.Kind.EXACTLY, List.of("mcp-studio", "(none)"))
            );
            assertThat(captor.getValue().entrypointIds()).as("the legacy ids are never set by Gamma").isNullOrEmpty();
        }

        @Test
        void should_leave_the_platform_scope_unset_when_the_query_carries_none() {
            stubEmptySearchResult();

            adapter.searchLogs(ORG, ENV, queryWith());

            var captor = ArgumentCaptor.forClass(SearchLogsFilters.class);
            verify(connectionLogsCrudService).searchApiConnectionLogs(any(), captor.capture(), any(), any());
            assertThat(captor.getValue().entrypointScope()).isNull();
        }

        @Test
        void should_refuse_an_entrypoint_condition_since_the_scope_is_its_only_channel() {
            var query = queryWith(new FilterCondition("ENTRYPOINT", FilterOperator.IN, List.of("mcp")));

            assertThatThrownBy(() -> adapter.searchLogs(ORG, ENV, query))
                .isInstanceOf(UnsupportedObservabilityFilterException.class)
                .hasMessageContaining("ENTRYPOINT");
        }
    }

    @Nested
    class EndUser {

        private static final String END_USER = "idp-subject-42";

        @Test
        void should_serve_the_end_user_on_log_rows_once_the_organization_displays_it() {
            givenALogRowOfEndUser();

            var row = adapter.searchLogs(ORG, ENV, queryDisplayingTheEndUser()).data().getFirst();

            assertThat(row.user()).isEqualTo(END_USER);
        }

        @Test
        void should_leave_the_end_user_off_log_rows_while_the_organization_does_not_display_it() {
            givenALogRowOfEndUser();

            // The setting the use case read is the one applied: the adapter does not read it a second time.
            var row = adapterDisplayingEndUsers().searchLogs(ORG, ENV, queryWith()).data().getFirst();

            assertThat(row.user()).isNull();
        }

        @Test
        void should_serve_the_end_user_on_the_log_detail_once_the_organization_displays_it() {
            givenADetailOfEndUser();

            var detail = adapterDisplayingEndUsers().getLogDetail(ORG, ENV, "api-1", "req-1").orElseThrow();

            assertThat(detail.user()).isEqualTo(END_USER);
        }

        @Test
        void should_leave_the_end_user_off_the_log_detail_while_the_organization_does_not_display_it() {
            givenADetailOfEndUser();

            var detail = adapter.getLogDetail(ORG, ENV, "api-1", "req-1").orElseThrow();

            assertThat(detail.user()).isNull();
        }

        @Test
        void should_translate_an_end_user_condition_into_the_users_of_the_search() {
            stubEmptySearchResult();
            var query = queryWith(new FilterCondition("USER", FilterOperator.IN, List.of(END_USER, "idp-subject-7")));

            adapterDisplayingEndUsers().searchLogs(ORG, ENV, query);

            assertThat(captureSearchFilters().users()).containsExactlyInAnyOrder(END_USER, "idp-subject-7");
        }

        private void givenALogRowOfEndUser() {
            when(connectionLogsCrudService.searchApiConnectionLogs(any(), any(SearchLogsFilters.class), any(), any())).thenReturn(
                new SearchLogsResponse<>(1, List.of(BaseConnectionLog.builder().apiId("api-1").user(END_USER).build()))
            );
        }

        private void givenADetailOfEndUser() {
            when(analyticsQueryService.findApiMetricsDetail(any(), eq("api-1"), eq("req-1"))).thenReturn(
                Optional.of(
                    io.gravitee.rest.api.model.v4.analytics.ApiMetricsDetail.builder()
                        .apiId("api-1")
                        .requestId("req-1")
                        .user(END_USER)
                        .build()
                )
            );
        }
    }

    private LogsSearchQuery queryDisplayingTheEndUser() {
        return LogsSearchQuery.builder()
            .apiIds(Set.of("api-1"))
            .apisById(Map.of("api-1", new ApiReference("API 1", "HTTP_PROXY")))
            .conditions(List.of())
            .page(1)
            .perPage(20)
            .displaysEndUser(true)
            .build();
    }

    private LogsSearchQuery queryWith(FilterCondition... conditions) {
        return LogsSearchQuery.builder()
            .apiIds(Set.of("api-1"))
            .apisById(Map.of("api-1", new ApiReference("API 1", "HTTP_PROXY")))
            .conditions(List.of(conditions))
            .page(1)
            .perPage(20)
            .build();
    }

    private void stubEmptySearchResult() {
        when(connectionLogsCrudService.searchApiConnectionLogs(any(), any(SearchLogsFilters.class), any(), any())).thenReturn(
            new SearchLogsResponse<>(0, List.of())
        );
    }

    private SearchLogsFilters captureSearchFilters() {
        var captor = ArgumentCaptor.forClass(SearchLogsFilters.class);
        verify(connectionLogsCrudService).searchApiConnectionLogs(any(), captor.capture(), any(), any());
        return captor.getValue();
    }

    private SearchLogsFilters captureSearchFiltersAfter(List<FilterCondition> conditions) {
        adapter.searchLogs(ORG, ENV, queryWith(conditions.toArray(FilterCondition[]::new)));
        return captureSearchFilters();
    }

    private static boolean appliedOutsideThisTranslation(StaticFilters filter) {
        var name = filter.name();
        if ("API".equals(name) || "ENTRYPOINT".equals(name)) {
            return true;
        }
        var types = filter.toSpec().apiTypes();
        return (types != null && !types.isEmpty() && types.stream().allMatch(type -> type == AUTHZ_DECISION || type == GUARDRAIL_DECISION));
    }

    private static String sampleValue(StaticFilters filter) {
        var values = filter.toSpec().enumValues();
        if (values != null && !values.isEmpty()) {
            return values.getFirst().value();
        }
        return switch (filter) {
            case HTTP_STATUS -> "200";
            case HTTP_GATEWAY_RESPONSE_TIME -> "10";
            case ENDPOINT -> "https://backend.example.com";
            case CONSUMER_IP -> "10.0.0.8";
            default -> "sample";
        };
    }

    /**
     * The two projections the connection indices cannot supply on their own: the entrypoint travels on
     * the connection document but was previously dropped by the mapping, and the api type is not on
     * the document at all — it is read by id from the API definition, scoped to the environment.
     */
    @Nested
    class Projections {

        @Test
        void should_carry_the_connection_entrypoint_onto_the_log_row() {
            when(connectionLogsCrudService.searchApiConnectionLogs(any(), any(SearchLogsFilters.class), any(), any())).thenReturn(
                new SearchLogsResponse<>(
                    1,
                    List.of(BaseConnectionLog.builder().apiId("api-1").requestId("req-1").entrypointId("sse").build())
                )
            );

            var page = adapter.searchLogs(ORG, ENV, queryWith());

            assertThat(page.data()).singleElement().extracting(LogEntry::entrypointId).isEqualTo("sse");
        }

        @Test
        void should_resolve_the_api_type_onto_the_log_detail() {
            when(apiCrudService.findById("api-1")).thenReturn(
                Optional.of(Api.builder().id("api-1").name("API 1").environmentId(ENV).type(ApiType.MESSAGE).build())
            );
            when(analyticsQueryService.findApiMetricsDetail(any(), eq("api-1"), eq("req-1"))).thenReturn(
                Optional.of(io.gravitee.rest.api.model.v4.analytics.ApiMetricsDetail.builder().apiId("api-1").requestId("req-1").build())
            );
            when(connectionLogsCrudService.searchApiConnectionLog(any(), any(), any())).thenReturn(Optional.empty());

            var detail = adapter.getLogDetail(ORG, ENV, "api-1", "req-1").orElseThrow();

            assertThat(detail.apiType()).isEqualTo("MESSAGE");
        }

        /**
         * The by-id read has no scope of its own, so the environment filter is the only thing keeping
         * an API of another environment from reporting its type here.
         */
        @Test
        void should_not_resolve_the_api_type_of_another_environment() {
            when(apiCrudService.findById("api-1")).thenReturn(
                Optional.of(Api.builder().id("api-1").name("API 1").environmentId("other-env").type(ApiType.MESSAGE).build())
            );
            when(analyticsQueryService.findApiMetricsDetail(any(), eq("api-1"), eq("req-1"))).thenReturn(
                Optional.of(io.gravitee.rest.api.model.v4.analytics.ApiMetricsDetail.builder().apiId("api-1").requestId("req-1").build())
            );
            when(connectionLogsCrudService.searchApiConnectionLog(any(), any(), any())).thenReturn(Optional.empty());

            var detail = adapter.getLogDetail(ORG, ENV, "api-1", "req-1").orElseThrow();

            assertThat(detail.apiType()).isNull();
        }
    }

    /**
     * The detail carries the same descriptive fields as the log search rows, read from the same sources,
     * so a direct link to a detail shows what the row it came from shows.
     */
    @Nested
    class DetailMatchesTheSearchRow {

        private static final String PRODUCT_ID = "product-1";

        @BeforeEach
        void stubApiLookup() {
            when(apiCrudService.findById("api-1")).thenReturn(
                Optional.of(Api.builder().id("api-1").name("Payments MCP").environmentId(ENV).type(ApiType.MCP_PROXY).build())
            );
            when(connectionLogsCrudService.searchApiConnectionLog(any(), any(), any())).thenReturn(Optional.empty());
        }

        private void stubMetrics(io.gravitee.rest.api.model.v4.analytics.ApiMetricsDetail metrics) {
            when(analyticsQueryService.findApiMetricsDetail(any(), eq("api-1"), eq("req-1"))).thenReturn(Optional.of(metrics));
        }

        private io.gravitee.rest.api.model.v4.analytics.ApiMetricsDetail.ApiMetricsDetailBuilder metrics() {
            return io.gravitee.rest.api.model.v4.analytics.ApiMetricsDetail.builder().apiId("api-1").requestId("req-1");
        }

        @Test
        void should_carry_the_api_name_the_entrypoint_and_the_mcp_method() {
            stubMetrics(
                metrics()
                    .entrypointId("mcp-proxy")
                    .additionalMetrics(Map.of(ConnectionLogAdapter.MCP_PROXY_METHOD_KEY, "tools/list"))
                    .build()
            );

            var detail = adapter.getLogDetail(ORG, ENV, "api-1", "req-1").orElseThrow();

            assertThat(detail.apiName()).isEqualTo("Payments MCP");
            assertThat(detail.entrypointId()).isEqualTo("mcp-proxy");
            assertThat(detail.mcpMethod()).isEqualTo("tools/list");
        }

        @Test
        void should_resolve_the_api_product_name_within_the_environment() {
            when(apiProductQueryService.findByEnvironmentIdAndIdIn(ENV, Set.of(PRODUCT_ID))).thenReturn(
                Set.of(ApiProduct.builder().id(PRODUCT_ID).environmentId(ENV).name("Payments bundle").build())
            );
            stubMetrics(metrics().apiProductId(PRODUCT_ID).build());

            var detail = adapter.getLogDetail(ORG, ENV, "api-1", "req-1").orElseThrow();

            assertThat(detail.apiProductId()).isEqualTo(PRODUCT_ID);
            assertThat(detail.apiProductName()).isEqualTo("Payments bundle");
        }

        @Test
        void should_label_a_request_outside_any_api_product_as_standalone() {
            stubMetrics(metrics().build());

            var detail = adapter.getLogDetail(ORG, ENV, "api-1", "req-1").orElseThrow();

            assertThat(detail.apiProductName()).isEqualTo("Standalone API");
            verifyNoInteractions(apiProductQueryService);
        }

        @Test
        void should_leave_the_mcp_method_null_outside_an_mcp_request() {
            stubMetrics(metrics().additionalMetrics(Map.of("keyword_llm-proxy_model", "gpt-4o-mini")).build());

            var detail = adapter.getLogDetail(ORG, ENV, "api-1", "req-1").orElseThrow();

            assertThat(detail.mcpMethod()).isNull();
        }
    }

    @Nested
    class DetailCredential {

        /**
         * The detail resolves the api type through a by-id read, so every detail test goes through it.
         * These cases are about the credential, not about the api type: answer empty so the type stays
         * null and the assertions below stay about what they name.
         */
        @BeforeEach
        void stubApiLookup() {
            when(apiCrudService.findById("api-1")).thenReturn(Optional.empty());
        }

        /**
         * Scope. securityType/securityToken are root document fields carried by every API type, so an HTTP
         * document reaches this mapping too. The pair is added for native Kafka connections and nothing
         * renders it elsewhere, so it stops here — widening it is a separate decision.
         *
         * <p>The sibling below covers the other, independent condition: the token is the credential itself
         * on an API-key plan, and that is what the allow-list guards, native or not.
         */
        @Test
        void should_not_expose_the_security_credential_on_a_non_native_document() {
            when(analyticsQueryService.findApiMetricsDetail(any(), eq("api-1"), eq("req-1"))).thenReturn(
                Optional.of(
                    io.gravitee.rest.api.model.v4.analytics.ApiMetricsDetail.builder()
                        .apiId("api-1")
                        .requestId("req-1")
                        .securityType("API_KEY")
                        .securityToken("f4c1a0de-live-api-key")
                        .build()
                )
            );
            when(connectionLogsCrudService.searchApiConnectionLog(any(), any(), any())).thenReturn(Optional.empty());

            var detail = adapter.getLogDetail(ORG, ENV, "api-1", "req-1").orElseThrow();

            // Out of scope, so neither field is emitted — this PR adds the pair for native connections and
            // no screen renders it elsewhere. The token would additionally be withheld by the allow-list.
            assertThat(detail.securityType()).isNull();
            assertThat(detail.securityToken()).isNull();
        }

        /**
         * The case the previous "is this a native document" guard let through: a native Kafka API may carry
         * an API-key plan (nothing in PlanValidatorDomainService forbids it), and the invariant that made the
         * token safe there — the reactor never writing the key — lives in another repository, so no test here
         * would catch its regression. Keying on the credential type fails closed instead.
         */
        @Test
        void should_not_expose_the_token_of_an_api_key_plan_even_on_a_native_document() {
            when(analyticsQueryService.findApiMetricsDetail(any(), eq("api-1"), eq("req-1"))).thenReturn(
                Optional.of(
                    io.gravitee.rest.api.model.v4.analytics.ApiMetricsDetail.builder()
                        .apiId("api-1")
                        .requestId("req-1")
                        .securityType("API_KEY")
                        .securityToken("f4c1a0de-live-api-key")
                        .additionalMetrics(Map.of(NativeApiMetricKeys.CONNECTION_STATUS, "CONNECTED"))
                        .build()
                )
            );
            when(connectionLogsCrudService.searchApiConnectionLog(any(), any(), any())).thenReturn(Optional.empty());

            var detail = adapter.getLogDetail(ORG, ENV, "api-1", "req-1").orElseThrow();

            // The type stays: knowing the connection authenticated with an API key is not a leak.
            assertThat(detail.securityType()).isEqualTo("API_KEY");
            assertThat(detail.securityToken()).isNull();
        }

        @Test
        void should_carry_the_trace_id_onto_the_detail() {
            when(analyticsQueryService.findApiMetricsDetail(any(), eq("api-1"), eq("req-1"))).thenReturn(
                Optional.of(
                    io.gravitee.rest.api.model.v4.analytics.ApiMetricsDetail.builder()
                        .apiId("api-1")
                        .requestId("req-1")
                        .traceId(TRACE_ID)
                        .build()
                )
            );
            when(connectionLogsCrudService.searchApiConnectionLog(any(), any(), any())).thenReturn(Optional.empty());

            var detail = adapter.getLogDetail(ORG, ENV, "api-1", "req-1").orElseThrow();

            assertThat(detail.traceId()).isEqualTo(TRACE_ID);
        }

        @Test
        void should_expose_the_security_credential_on_a_native_connection_document() {
            when(analyticsQueryService.findApiMetricsDetail(any(), eq("api-1"), eq("req-1"))).thenReturn(
                Optional.of(
                    io.gravitee.rest.api.model.v4.analytics.ApiMetricsDetail.builder()
                        .apiId("api-1")
                        .requestId("req-1")
                        .securityType("JWT")
                        .securityToken("oauth-client-1")
                        .additionalMetrics(Map.of(NativeApiMetricKeys.CONNECTION_STATUS, "CONNECTED"))
                        .build()
                )
            );
            when(connectionLogsCrudService.searchApiConnectionLog(any(), any(), any())).thenReturn(Optional.empty());

            var detail = adapter.getLogDetail(ORG, ENV, "api-1", "req-1").orElseThrow();

            assertThat(detail.securityType()).isEqualTo("JWT");
            assertThat(detail.securityToken()).isEqualTo("oauth-client-1");
        }
    }

    @Nested
    class AuthzDecisions {

        @Test
        void should_read_decisions_instead_of_connection_logs() {
            when(authzDecisionLogsCrudService.searchDecisionLogs(any(), any(), any())).thenReturn(
                new SearchLogsResponse<>(
                    3,
                    List.of(
                        AuthzDecisionLog.builder()
                            .eventId("evt-1")
                            .apiId("api-1")
                            .timestamp(1_000L)
                            .requestId("req-1")
                            .gatewayId("gateway-1")
                            .status("success")
                            .caller("pep")
                            .targetPdpId("pdp-a")
                            .policyGeneration("42")
                            .decision("FORBID")
                            .outcome("DENY")
                            .enforced("DENY")
                            .matchedRules(List.of(new AuthzDecisionLog.MatchedRule("p1", "orders", "2026-09-23T10:00:00Z", "FORBID")))
                            .reasons(List.of("blocked"))
                            .subjectType("User")
                            .subjectId("alice")
                            .action("read")
                            .resourceType("Doc")
                            .resourceId("d1")
                            .batchId("batch-1")
                            .batchIndex(1)
                            .batchSize(2)
                            .durationNanos(4_200L)
                            .errorType("TimeoutException")
                            .additionalMetrics(Map.of("json_authz_request", "{\"context\":{}}"))
                            .build()
                    )
                )
            );

            var page = adapter.searchLogs(ORG, ENV, decisionQuery());

            assertThat(page.totalCount()).hasValue(3);
            var entry = page.data().getFirst();
            assertThat(entry.apiName()).isEqualTo("API 1");
            assertThat(entry.timestamp()).isEqualTo(Instant.ofEpochMilli(1_000L));
            assertThat(entry.authz())
                .isNotNull()
                .isEqualTo(
                    AuthzDecision.builder()
                        .eventId("evt-1")
                        .decision("FORBID")
                        .outcome("DENY")
                        .enforced("DENY")
                        .status("success")
                        .caller("pep")
                        .targetPdpId("pdp-a")
                        .policyGeneration("42")
                        .matchedRules(List.of(new AuthzDecision.MatchedRule("p1", "orders", "2026-09-23T10:00:00Z", "FORBID")))
                        .reasons(List.of("blocked"))
                        .subjectType("User")
                        .subjectId("alice")
                        .action("read")
                        .resourceType("Doc")
                        .resourceId("d1")
                        .batchId("batch-1")
                        .batchIndex(1)
                        .batchSize(2)
                        .durationNanos(4_200L)
                        .errorType("TimeoutException")
                        .build()
                );
            assertThat(entry.additionalMetrics()).containsExactlyEntriesOf(Map.of("json_authz_request", "{\"context\":{}}"));
            verifyNoInteractions(connectionLogsCrudService);
        }

        @Test
        void should_count_decisions_past_the_result_window_exactly() {
            when(authzDecisionLogsCrudService.searchDecisionLogs(any(), any(), any())).thenReturn(
                new SearchLogsResponse<>(25_000, List.of())
            );

            var page = adapter.searchLogs(ORG, ENV, decisionQuery());

            assertThat(page.totalCount()).hasValue(25_000);
            assertThat(page.totalCountIsLowerBound()).isFalse();
        }

        @Test
        void should_leave_absent_decision_details_null() {
            when(authzDecisionLogsCrudService.searchDecisionLogs(any(), any(), any())).thenReturn(
                new SearchLogsResponse<>(1, List.of(AuthzDecisionLog.builder().eventId("evt-1").apiId("api-1").build()))
            );

            var entry = adapter.searchLogs(ORG, ENV, decisionQuery()).data().getFirst();

            assertThat(entry.timestamp()).isNull();
            assertThat(entry.authz().eventId()).isEqualTo("evt-1");
            assertThat(entry.authz().decision()).isNull();
            assertThat(entry.authz().subjectId()).isNull();
            assertThat(entry.authz().batchIndex()).isNull();
            assertThat(entry.additionalMetrics()).isEmpty();
        }

        @Test
        void should_translate_the_decision_condition_into_a_repository_filter() {
            when(authzDecisionLogsCrudService.searchDecisionLogs(any(), any(), any())).thenReturn(new SearchLogsResponse<>(0, List.of()));

            adapter.searchLogs(
                ORG,
                ENV,
                decisionQueryWith(new FilterCondition("AUTHZ_DECISION", FilterOperator.IN, List.of("PERMIT", "FORBID")))
            );

            var captor = ArgumentCaptor.forClass(AuthzDecisionLogFilters.class);
            verify(authzDecisionLogsCrudService).searchDecisionLogs(any(), captor.capture(), any());
            assertThat(captor.getValue().decisions()).containsExactly("PERMIT", "FORBID");
            assertThat(captor.getValue().apiIds()).containsExactly("api-1");
        }

        @Test
        void should_route_every_decision_condition_to_its_own_repository_field() {
            when(authzDecisionLogsCrudService.searchDecisionLogs(any(), any(), any())).thenReturn(new SearchLogsResponse<>(0, List.of()));

            adapter.searchLogs(
                ORG,
                ENV,
                decisionQueryWith(
                    new FilterCondition("AUTHZ_STATUS", FilterOperator.EQ, List.of("error")),
                    new FilterCondition("AUTHZ_INDETERMINATE_CAUSE", FilterOperator.EQ, List.of("NOT_READY")),
                    new FilterCondition("AUTHZ_ERROR_TYPE", FilterOperator.IN, List.of("evaluation_timeout")),
                    new FilterCondition("AUTHZ_PDP", FilterOperator.EQ, List.of("pdp-a")),
                    new FilterCondition("AUTHZ_MATCHED_POLICY", FilterOperator.EQ, List.of("forbid-delete")),
                    new FilterCondition("AUTHZ_POLICY_VERSION", FilterOperator.EQ, List.of("9")),
                    new FilterCondition("REQUEST_ID", FilterOperator.EQ, List.of("req-1")),
                    new FilterCondition("AUTHZ_REASON", FilterOperator.CONTAINS, List.of("forbid"))
                )
            );

            var captor = ArgumentCaptor.forClass(AuthzDecisionLogFilters.class);
            verify(authzDecisionLogsCrudService).searchDecisionLogs(any(), captor.capture(), any());
            var filters = captor.getValue();
            // Distinct values per field: swapping two mappings would otherwise still satisfy the assertions.
            assertThat(filters.statuses()).containsExactly("error");
            assertThat(filters.indeterminateCauses()).containsExactly("NOT_READY");
            assertThat(filters.errorTypes()).containsExactly("evaluation_timeout");
            assertThat(filters.targetPdpIds()).containsExactly("pdp-a");
            assertThat(filters.matchedPolicyNames()).containsExactly("forbid-delete");
            assertThat(filters.policyGenerations()).containsExactly("9");
            assertThat(filters.requestIds()).containsExactly("req-1");
            assertThat(filters.reasonContains()).isEqualTo("forbid");
        }

        @Test
        void should_pass_the_engine_generation_through_as_the_keyword_it_is_stored_as() {
            when(authzDecisionLogsCrudService.searchDecisionLogs(any(), any(), any())).thenReturn(new SearchLogsResponse<>(0, List.of()));

            adapter.searchLogs(ORG, ENV, decisionQueryWith(new FilterCondition("AUTHZ_POLICY_VERSION", FilterOperator.EQ, List.of("v9"))));

            var captor = ArgumentCaptor.forClass(AuthzDecisionLogFilters.class);
            verify(authzDecisionLogsCrudService).searchDecisionLogs(any(), captor.capture(), any());
            assertThat(captor.getValue().policyGenerations()).containsExactly("v9");
        }

        @Test
        void should_skip_a_blank_reason_value_rather_than_dropping_the_whole_clause() {
            when(authzDecisionLogsCrudService.searchDecisionLogs(any(), any(), any())).thenReturn(new SearchLogsResponse<>(0, List.of()));

            // The validator only refuses a condition whose values are all blank, so a leading blank would
            // otherwise silently return the unfiltered set under an active filter chip.
            adapter.searchLogs(
                ORG,
                ENV,
                decisionQueryWith(new FilterCondition("AUTHZ_REASON", FilterOperator.CONTAINS, Arrays.asList("", "forbid")))
            );

            var captor = ArgumentCaptor.forClass(AuthzDecisionLogFilters.class);
            verify(authzDecisionLogsCrudService).searchDecisionLogs(any(), captor.capture(), any());
            assertThat(captor.getValue().reasonContains()).isEqualTo("forbid");
        }

        @Test
        void should_leave_the_decision_filter_empty_when_none_is_requested() {
            when(authzDecisionLogsCrudService.searchDecisionLogs(any(), any(), any())).thenReturn(new SearchLogsResponse<>(0, List.of()));

            adapter.searchLogs(ORG, ENV, decisionQuery());

            var captor = ArgumentCaptor.forClass(AuthzDecisionLogFilters.class);
            verify(authzDecisionLogsCrudService).searchDecisionLogs(any(), captor.capture(), any());
            assertThat(captor.getValue().decisions()).isEmpty();
        }

        @Test
        void should_not_read_a_decision_for_an_api_the_caller_cannot_access() {
            when(userContextLoader.loadApi(any(), eq("api-1"), eq(ApiDataKind.PER_REQUEST))).thenAnswer(invocation ->
                invocation.getArgument(0)
            );

            var decision = adapter.getDecision(ORG, ENV, "api-1", "evt-1");

            assertThat(decision).isEmpty();
            // The scoping has to happen before the store is touched, otherwise the guard is decorative.
            verifyNoInteractions(authzDecisionLogsCrudService);
        }

        @Test
        void should_resolve_the_api_by_id_rather_than_loading_the_whole_environment() {
            grantAccessToApi1();
            when(authzDecisionLogsCrudService.findDecisionLog(any(), eq("api-1"), eq("evt-1"))).thenReturn(
                Optional.of(AuthzDecisionLog.builder().eventId("evt-1").apiId("api-1").build())
            );

            adapter.getDecision(ORG, ENV, "api-1", "evt-1");

            // Opening one decision must not pay for every api in the environment.
            verify(userContextLoader).loadApi(any(), eq("api-1"), eq(ApiDataKind.PER_REQUEST));
            verify(userContextLoader, never()).loadApis(any(), any());
        }

        @Test
        void should_read_the_decision_of_an_accessible_api_and_enrich_it_with_the_api_identity() {
            grantAccessToApi1();
            when(authzDecisionLogsCrudService.findDecisionLog(any(), eq("api-1"), eq("evt-1"))).thenReturn(
                Optional.of(AuthzDecisionLog.builder().eventId("evt-1").apiId("api-1").requestId("req-1").decision("PERMIT").build())
            );

            var decision = adapter.getDecision(ORG, ENV, "api-1", "evt-1");

            assertThat(decision).isPresent();
            assertThat(decision.get().requestId()).isEqualTo("req-1");
            assertThat(decision.get().apiName()).isEqualTo("API 1");
            assertThat(decision.get().apiType()).isEqualTo("AUTHZ");
        }

        @Test
        void should_report_no_decision_when_the_accessible_api_has_no_such_event() {
            grantAccessToApi1();
            when(authzDecisionLogsCrudService.findDecisionLog(any(), eq("api-1"), eq("gone"))).thenReturn(Optional.empty());

            assertThat(adapter.getDecision(ORG, ENV, "api-1", "gone")).isEmpty();
        }

        private void grantAccessToApi1() {
            when(userContextLoader.loadApi(any(), eq("api-1"), eq(ApiDataKind.PER_REQUEST))).thenAnswer(invocation ->
                ((UserContext) invocation.getArgument(0)).withApis(
                    List.of(Api.builder().id("api-1").name("API 1").type(ApiType.AUTHZ).build())
                )
            );
        }

        private LogsSearchQuery decisionQuery() {
            return decisionQueryWith();
        }

        private LogsSearchQuery decisionQueryWith(FilterCondition... conditions) {
            return LogsSearchQuery.builder()
                .apiIds(Set.of("api-1"))
                .apisById(Map.of("api-1", new ApiReference("API 1", "HTTP_PROXY")))
                .conditions(List.of(conditions))
                .page(1)
                .perPage(20)
                .recordType(RecordType.AUTHZ_DECISION)
                .build();
        }
    }

    @Nested
    class GuardrailDecisions {

        @Test
        void should_read_guardrail_decisions_instead_of_connection_logs_or_authz_decisions() {
            when(guardrailDecisionLogsCrudService.searchDecisionLogs(any(), any(), any())).thenReturn(
                new SearchLogsResponse<>(
                    3,
                    List.of(
                        GuardrailDecisionLog.builder()
                            .eventId("evt-1")
                            .timestamp(1_000L)
                            .apiId("api-1")
                            .requestId("req-1")
                            .guardrailId("guardrail-a")
                            .revision("3")
                            .checkpoint("response.llm-proxy")
                            .outcome("TRANSFORM")
                            .enforced("TRANSFORM")
                            .transformationType("REDACT")
                            .verdict("REDACT")
                            .steps(List.of(new GuardrailDecisionLog.Step("Redact PII", "REDACT", "1 passage")))
                            .findings(
                                List.of(new GuardrailDecisionLog.Finding("Redact PII", "EMAIL", "$.messages[0].content", "TRANSFORM"))
                            )
                            .durationNanos(4_200L)
                            .build()
                    )
                )
            );

            var page = adapter.searchLogs(ORG, ENV, guardrailQueryWith());

            assertThat(page.totalCount()).hasValue(3);
            var entry = page.data().getFirst();
            assertThat(entry.apiId()).isEqualTo("api-1");
            assertThat(entry.apiName()).isEqualTo("API 1");
            assertThat(entry.apiType()).isEqualTo("LLM");
            assertThat(entry.timestamp()).isEqualTo(Instant.ofEpochMilli(1_000L));
            assertThat(entry.requestId()).isEqualTo("req-1");
            assertThat(entry.authz()).isNull();
            assertThat(entry.guardrail()).isEqualTo(
                GuardrailDecision.builder()
                    .eventId("evt-1")
                    .guardrailId("guardrail-a")
                    .revision("3")
                    .checkpoint("response.llm-proxy")
                    .outcome("TRANSFORM")
                    .enforced("TRANSFORM")
                    .transformationType("REDACT")
                    .verdict("REDACT")
                    .steps(List.of(new GuardrailDecision.Step("Redact PII", "REDACT", "1 passage")))
                    .findings(List.of(new GuardrailDecision.Finding("Redact PII", "EMAIL", "$.messages[0].content", "TRANSFORM")))
                    .durationNanos(4_200L)
                    .build()
            );
            verifyNoInteractions(connectionLogsCrudService, authzDecisionLogsCrudService);
        }

        @Test
        void should_carry_a_guardrail_count_the_store_capped_as_a_lower_bound() {
            when(guardrailDecisionLogsCrudService.searchDecisionLogs(any(), any(), any()))
                .thenReturn(new SearchLogsResponse<>(10_000, List.of(), null, true))
                .thenReturn(new SearchLogsResponse<>(9_999, List.of()));

            var capped = adapter.searchLogs(ORG, ENV, guardrailQueryWith());
            var exact = adapter.searchLogs(ORG, ENV, guardrailQueryWith());

            assertThat(capped.totalCount()).hasValue(10_000);
            assertThat(capped.totalCountIsLowerBound()).isTrue();
            assertThat(exact.totalCount()).hasValue(9_999);
            assertThat(exact.totalCountIsLowerBound()).isFalse();
        }

        @Test
        void should_carry_the_api_scope_the_time_range_and_the_guardrail_into_the_search() {
            when(guardrailDecisionLogsCrudService.searchDecisionLogs(any(), any(), any())).thenReturn(
                new SearchLogsResponse<>(0, List.of())
            );

            adapter.searchLogs(
                ORG,
                ENV,
                guardrailQueryWith(
                    new FilterCondition("GUARDRAIL", FilterOperator.IN, List.of("guardrail-a", "guardrail-b")),
                    new FilterCondition("GUARDRAIL_OUTCOME", FilterOperator.EQ, List.of("DENY"))
                )
            );

            var captor = ArgumentCaptor.forClass(GuardrailDecisionLogFilters.class);
            verify(guardrailDecisionLogsCrudService).searchDecisionLogs(any(), captor.capture(), any());
            var filters = captor.getValue();
            assertThat(filters.apiIds()).containsExactly("api-1");
            assertThat(filters.from()).isEqualTo(1_000L);
            assertThat(filters.to()).isEqualTo(2_000L);
            assertThat(filters.guardrailIds()).containsExactly("guardrail-a", "guardrail-b");
            assertThat(filters.outcomes()).containsExactly("DENY");
        }

        @Test
        void should_search_the_text_and_the_apis_the_use_case_matched_on_it() {
            when(guardrailDecisionLogsCrudService.searchDecisionLogs(any(), any(), any())).thenReturn(
                new SearchLogsResponse<>(0, List.of())
            );

            adapter.searchLogs(
                ORG,
                ENV,
                LogsSearchQuery.builder()
                    .apiIds(Set.of("api-1", "api-2", "api-3"))
                    .apisById(
                        Map.of(
                            "api-1",
                            new ApiReference("Support Assistant", "LLM"),
                            "api-2",
                            new ApiReference("Sales ASSISTANT", "LLM"),
                            "api-3",
                            new ApiReference("Billing", "LLM")
                        )
                    )
                    .conditions(List.of(new FilterCondition("GUARDRAIL_SEARCH", FilterOperator.CONTAINS, List.of("assistant"))))
                    .textApiIds(Set.of("api-1", "api-2"))
                    .page(1)
                    .perPage(20)
                    .recordType(RecordType.GUARDRAIL_DECISION)
                    .build()
            );

            var captor = ArgumentCaptor.forClass(GuardrailDecisionLogFilters.class);
            verify(guardrailDecisionLogsCrudService).searchDecisionLogs(any(), captor.capture(), any());
            assertThat(captor.getValue().text()).isEqualTo("assistant");
            assertThat(captor.getValue().textApiIds()).containsExactlyInAnyOrder("api-1", "api-2");
        }

        @Test
        void should_search_no_text_when_none_is_asked() {
            when(guardrailDecisionLogsCrudService.searchDecisionLogs(any(), any(), any())).thenReturn(
                new SearchLogsResponse<>(0, List.of())
            );

            adapter.searchLogs(ORG, ENV, guardrailQueryWith());

            var captor = ArgumentCaptor.forClass(GuardrailDecisionLogFilters.class);
            verify(guardrailDecisionLogsCrudService).searchDecisionLogs(any(), captor.capture(), any());
            assertThat(captor.getValue().text()).isNull();
            assertThat(captor.getValue().textApiIds()).isEmpty();
        }

        private LogsSearchQuery guardrailQueryWith(FilterCondition... conditions) {
            return LogsSearchQuery.builder()
                .apiIds(Set.of("api-1"))
                .apisById(Map.of("api-1", new ApiReference("API 1", "LLM")))
                .conditions(List.of(conditions))
                .from(1_000L)
                .to(2_000L)
                .page(1)
                .perPage(20)
                .recordType(RecordType.GUARDRAIL_DECISION)
                .build();
        }
    }

    @Nested
    class SearchMessages {

        @Test
        void should_map_both_legs_of_a_message() {
            var message = AggregatedMessageLog.builder()
                .requestId("req-1")
                .apiId("api-1")
                .timestamp("2026-08-24T13:14:59.395Z")
                .clientIdentifier("client-1")
                .correlationId("corr-1")
                .operation(MessageOperation.PUBLISH)
                .entrypoint(
                    AggregatedMessageLog.Message.builder()
                        .id("msg-1")
                        .connectorId("http-post")
                        .payload("{\"order\":200}")
                        .isError(false)
                        .headers(Map.of("content-type", List.of("application/json")))
                        .build()
                )
                .endpoint(AggregatedMessageLog.Message.builder().id("msg-1").connectorId("kafka").payload("{\"order\":200}").build())
                .build();
            when(aggregatedMessageLogCrudService.searchApiAggregatedMessageLog(any(), eq("api-1"), eq("req-1"), any())).thenReturn(
                new SearchLogsResponse<>(1L, List.of(message))
            );

            var page = adapter.searchMessages("org-1", "env-1", "api-1", "req-1", 1, 20);

            assertThat(page.totalCount()).isEqualTo(1);
            var mapped = page.data().getFirst();
            assertThat(mapped.operation()).isEqualTo("PUBLISH");
            assertThat(mapped.timestamp()).isEqualTo("2026-08-24T13:14:59.395Z");
            assertThat(mapped.entrypoint().connectorId()).isEqualTo("http-post");
            assertThat(mapped.entrypoint().headers()).containsKey("content-type");
            assertThat(mapped.endpoint().connectorId()).isEqualTo("kafka");
        }

        @Test
        void should_return_an_empty_page_when_the_api_records_no_message_logs() {
            when(aggregatedMessageLogCrudService.searchApiAggregatedMessageLog(any(), eq("api-1"), eq("req-1"), any())).thenReturn(
                new SearchLogsResponse<>(0L, List.of())
            );

            assertThat(adapter.searchMessages("org-1", "env-1", "api-1", "req-1", 1, 20)).isEqualTo(MessageLogsPage.EMPTY);
        }

        /**
         * A page past the end is not a connection that recorded nothing: the total has to survive the
         * empty page, or the client cannot tell the two apart and has no count to paginate back with.
         * The sibling above cannot catch this — its total is already zero.
         */
        @Test
        void should_keep_the_total_on_a_page_past_the_end() {
            when(aggregatedMessageLogCrudService.searchApiAggregatedMessageLog(any(), eq("api-1"), eq("req-1"), any())).thenReturn(
                new SearchLogsResponse<>(30L, List.of())
            );

            var page = adapter.searchMessages("org-1", "env-1", "api-1", "req-1", 3, 20);

            assertThat(page.data()).isEmpty();
            assertThat(page.totalCount()).isEqualTo(30);
        }
    }

    /** Custom metrics travel on their own map, apart from the additional metrics, and the map is never absent. */
    @Nested
    class CustomMetrics {

        private static final Map<String, String> CUSTOM = Map.of("customer.tier", "gold", "region", "eu-west");

        @Test
        void should_carry_them_onto_the_log_row_apart_from_the_additional_metrics() {
            when(connectionLogsCrudService.searchApiConnectionLogs(any(), any(SearchLogsFilters.class), any(), any())).thenReturn(
                new SearchLogsResponse<>(
                    1,
                    List.of(
                        BaseConnectionLog.builder()
                            .apiId("api-1")
                            .customMetrics(CUSTOM)
                            .additionalMetrics(Map.of("keyword_fraud-check_tier", "high"))
                            .build()
                    )
                )
            );

            var row = adapter.searchLogs(ORG, ENV, queryWith()).data().getFirst();

            assertThat(row.customMetrics()).containsExactlyInAnyOrderEntriesOf(CUSTOM);
            assertThat(row.additionalMetrics()).containsExactly(Map.entry("keyword_fraud-check_tier", "high"));
        }

        @Test
        void should_keep_them_in_document_order() {
            var names = List.of("zone", "order.channel", "apple", "mid", "beta", "kilo", "alpha", "yankee", "delta", "echo");
            var inDocumentOrder = new LinkedHashMap<String, String>();
            names.forEach(name -> inDocumentOrder.put(name, "v"));
            when(connectionLogsCrudService.searchApiConnectionLogs(any(), any(SearchLogsFilters.class), any(), any())).thenReturn(
                new SearchLogsResponse<>(1, List.of(BaseConnectionLog.builder().apiId("api-1").customMetrics(inDocumentOrder).build()))
            );

            var row = adapter.searchLogs(ORG, ENV, queryWith()).data().getFirst();

            assertThat(row.customMetrics().keySet()).containsExactlyElementsOf(names);
        }

        @Test
        void should_answer_an_empty_map_on_a_row_without_any() {
            when(connectionLogsCrudService.searchApiConnectionLogs(any(), any(SearchLogsFilters.class), any(), any())).thenReturn(
                new SearchLogsResponse<>(1, List.of(BaseConnectionLog.builder().apiId("api-1").build()))
            );

            var row = adapter.searchLogs(ORG, ENV, queryWith()).data().getFirst();

            assertThat(row.customMetrics()).isNotNull().isEmpty();
        }

        @Test
        void should_answer_an_empty_map_on_an_authorization_decision_row() {
            when(authzDecisionLogsCrudService.searchDecisionLogs(any(), any(), any())).thenReturn(
                new SearchLogsResponse<>(1, List.of(AuthzDecisionLog.builder().eventId("evt-1").apiId("api-1").build()))
            );
            var query = LogsSearchQuery.builder()
                .apiIds(Set.of("api-1"))
                .apisById(Map.of("api-1", new ApiReference("API 1", "HTTP_PROXY")))
                .conditions(List.of())
                .page(1)
                .perPage(20)
                .recordType(RecordType.AUTHZ_DECISION)
                .build();

            var row = adapter.searchLogs(ORG, ENV, query).data().getFirst();

            assertThat(row.customMetrics()).isNotNull().isEmpty();
        }

        @Test
        void should_carry_them_onto_the_log_detail_apart_from_the_additional_metrics() {
            when(apiCrudService.findById("api-1")).thenReturn(Optional.empty());
            when(connectionLogsCrudService.searchApiConnectionLog(any(), any(), any())).thenReturn(Optional.empty());
            when(analyticsQueryService.findApiMetricsDetail(any(), eq("api-1"), eq("req-1"))).thenReturn(
                Optional.of(
                    io.gravitee.rest.api.model.v4.analytics.ApiMetricsDetail.builder()
                        .apiId("api-1")
                        .requestId("req-1")
                        .customMetrics(CUSTOM)
                        .additionalMetrics(Map.of("keyword_fraud-check_tier", "high"))
                        .build()
                )
            );

            var detail = adapter.getLogDetail(ORG, ENV, "api-1", "req-1").orElseThrow();

            assertThat(detail.customMetrics()).containsExactlyInAnyOrderEntriesOf(CUSTOM);
            assertThat(detail.additionalMetrics()).containsExactly(Map.entry("keyword_fraud-check_tier", "high"));
        }

        @Test
        void should_answer_empty_maps_on_a_detail_found_in_the_connection_log_only() {
            when(apiCrudService.findById("api-1")).thenReturn(Optional.empty());
            when(analyticsQueryService.findApiMetricsDetail(any(), eq("api-1"), eq("req-1"))).thenReturn(Optional.empty());
            when(connectionLogsCrudService.searchApiConnectionLog(any(), any(), any())).thenReturn(
                Optional.of(
                    io.gravitee.rest.api.model.v4.log.connection.ConnectionLogDetail.builder().apiId("api-1").requestId("req-1").build()
                )
            );

            var detail = adapter.getLogDetail(ORG, ENV, "api-1", "req-1").orElseThrow();

            assertThat(detail.customMetrics()).isNotNull().isEmpty();
            assertThat(detail.additionalMetrics()).isNotNull().isEmpty();
        }
    }
}
