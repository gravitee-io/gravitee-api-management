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
package io.gravitee.gamma.rest.resource.observability.logs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import io.gravitee.apim.core.observability.model.AdditionalMetricField;
import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.gamma.rest.core.guardrail.GuardrailAuditFixture;
import io.gravitee.gamma.rest.core.observability.analytics.model.DataKind;
import io.gravitee.gamma.rest.core.observability.analytics.port.service_provider.ObservabilityAnalyticsDataPort;
import io.gravitee.gamma.rest.core.observability.capabilities.domain_service.LogsReadDomainService;
import io.gravitee.gamma.rest.core.observability.filter.domain_service.EndUserDisplayDomainService;
import io.gravitee.gamma.rest.core.observability.filter.domain_service.ObservabilityFilterValidator;
import io.gravitee.gamma.rest.core.observability.filter.model.ApiType;
import io.gravitee.gamma.rest.core.observability.filter.model.FilterCondition;
import io.gravitee.gamma.rest.core.observability.logs.domain_service.AccessibleApiScopeDomainService;
import io.gravitee.gamma.rest.core.observability.logs.domain_service.LogsExportAuditDomainService;
import io.gravitee.gamma.rest.core.observability.logs.exception.InvalidLogsExportException;
import io.gravitee.gamma.rest.core.observability.logs.model.AuthzDecision;
import io.gravitee.gamma.rest.core.observability.logs.model.ExportLimits;
import io.gravitee.gamma.rest.core.observability.logs.model.GuardrailDecision;
import io.gravitee.gamma.rest.core.observability.logs.model.HttpPayload;
import io.gravitee.gamma.rest.core.observability.logs.model.LogDetail;
import io.gravitee.gamma.rest.core.observability.logs.model.LogEntry;
import io.gravitee.gamma.rest.core.observability.logs.model.LogsPage;
import io.gravitee.gamma.rest.core.observability.logs.model.LogsSearchQuery;
import io.gravitee.gamma.rest.core.observability.logs.model.MessageLog;
import io.gravitee.gamma.rest.core.observability.logs.model.MessageLogsPage;
import io.gravitee.gamma.rest.core.observability.logs.port.service_provider.ObservabilityLogsDataPort;
import io.gravitee.gamma.rest.core.observability.logs.port.service_provider.ObservabilityLogsDataPort.AccessibleApi;
import io.gravitee.gamma.rest.core.observability.logs.use_case.GetAuthzDecisionUseCase;
import io.gravitee.gamma.rest.core.observability.logs.use_case.GetObservabilityLogDetailUseCase;
import io.gravitee.gamma.rest.core.observability.logs.use_case.SearchObservabilityLogMessagesUseCase;
import io.gravitee.gamma.rest.core.observability.logs.use_case.SearchObservabilityLogsUseCase;
import io.gravitee.gamma.rest.infra.adapter.EntrypointScopeProviderAdapter;
import io.gravitee.gamma.rest.infra.adapter.SpiFilterRegistry;
import io.gravitee.gamma.rest.resource.AbstractResourceTest;
import io.gravitee.gamma.rest.resource.observability.logs.LogsResourceTest.LogsTestConfiguration;
import io.gravitee.gamma.rest.spring.ResourceContextConfiguration;
import io.gravitee.rest.api.model.EnvironmentEntity;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import jakarta.inject.Inject;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;

@ContextConfiguration(classes = { ResourceContextConfiguration.class, LogsTestConfiguration.class })
class LogsResourceTest extends AbstractResourceTest {

    private static final String ENVIRONMENT = "fake-env";
    private static final String OTHER_ENVIRONMENT = "other-env";

    @Inject
    private SearchObservabilityLogsUseCase searchLogsUseCase;

    @Inject
    private GetObservabilityLogDetailUseCase getLogDetailUseCase;

    @Inject
    private GetAuthzDecisionUseCase getAuthzDecisionUseCase;

    @Inject
    private SearchObservabilityLogMessagesUseCase searchLogMessagesUseCase;

    /** The default limits: 10,000 rows of 1,000 per page, within a 10,000-row result window. */
    private static final ExportLimits DEFAULT_EXPORT_LIMITS = new ExportLimits(10_000, 1_000, 10_000);

    private static SearchObservabilityLogsUseCase.Output searchOutput(LogsPage page, int pageNumber, int perPage) {
        return new SearchObservabilityLogsUseCase.Output(page, pageNumber, perPage, DEFAULT_EXPORT_LIMITS, false);
    }

    @Override
    protected String contextPath() {
        return "/organizations/" + ORGANIZATION + "/environments/" + ENVIRONMENT + "/observability/logs";
    }

    @BeforeEach
    void prepareEnvironment() {
        EnvironmentEntity env = new EnvironmentEntity();
        env.setId(ENVIRONMENT);
        env.setOrganizationId(ORGANIZATION);
        when(environmentService.findByOrgAndIdOrHrid(ORGANIZATION, ENVIRONMENT)).thenReturn(env);
    }

    @AfterEach
    void resetUseCases() {
        reset(searchLogsUseCase, getLogDetailUseCase, getAuthzDecisionUseCase, searchLogMessagesUseCase);
    }

    @Nested
    class SearchLogs {

        @Test
        void should_return_200_with_paginated_envelope() {
            var entry = LogEntry.builder()
                .apiId("api-1")
                .apiName("Petstore")
                .requestId("req-1")
                .timestamp(Instant.parse("2026-06-10T10:00:00Z"))
                .status(200)
                .method("GET")
                .uri("/pets")
                .gatewayResponseTime(42)
                .build();
            when(searchLogsUseCase.execute(any())).thenReturn(searchOutput(new LogsPage(List.of(entry), 1), 1, 20));

            Response response = rootTarget("search").request().post(Entity.entity(Map.of(), MediaType.APPLICATION_JSON_TYPE));

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
            JsonNode body = response.readEntity(JsonNode.class);
            assertThat(body.get("data")).hasSize(1);
            assertThat(body.get("data").get(0).get("apiId").asText()).isEqualTo("api-1");
            assertThat(body.get("data").get(0).get("apiName").asText()).isEqualTo("Petstore");
            assertThat(body.get("data").get(0).get("status").asInt()).isEqualTo(200);
            // timestamp is emitted as integer epoch millis (not a fractional Instant) so the UI can pass it to new Date()
            assertThat(body.get("data").get(0).get("timestampEpochMs").isIntegralNumber()).isTrue();
            assertThat(body.get("data").get(0).get("timestampEpochMs").asLong()).isEqualTo(
                Instant.parse("2026-06-10T10:00:00Z").toEpochMilli()
            );
            assertThat(body.get("pagination").get("totalCount").asLong()).isEqualTo(1L);
            assertThat(body.get("pagination").get("page").asInt()).isEqualTo(1);
        }

        @Test
        void should_return_what_a_guardrail_decided_on_a_guardrail_decision_row() {
            var entry = LogEntry.builder()
                .apiId("api-1")
                .apiName("Support assistant")
                .requestId("req-1")
                .timestamp(Instant.parse("2026-06-10T10:00:00Z"))
                .guardrail(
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
                )
                .build();
            when(searchLogsUseCase.execute(any())).thenReturn(searchOutput(new LogsPage(List.of(entry), 1), 1, 20));

            Response response = rootTarget("search").request().post(Entity.entity(Map.of(), MediaType.APPLICATION_JSON_TYPE));

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
            JsonNode row = response.readEntity(JsonNode.class).get("data").get(0);
            assertThat(row.get("apiName").asText()).isEqualTo("Support assistant");
            assertThat(row.get("requestId").asText()).isEqualTo("req-1");
            assertThat(row.has("authz")).isFalse();
            JsonNode guardrail = row.get("guardrail");
            assertThat(guardrail.get("eventId").asText()).isEqualTo("evt-1");
            assertThat(guardrail.get("guardrailId").asText()).isEqualTo("guardrail-a");
            assertThat(guardrail.get("revision").asText()).isEqualTo("3");
            assertThat(guardrail.get("checkpoint").asText()).isEqualTo("response.llm-proxy");
            assertThat(guardrail.get("outcome").asText()).isEqualTo("TRANSFORM");
            assertThat(guardrail.get("enforced").asText()).isEqualTo("TRANSFORM");
            assertThat(guardrail.get("transformationType").asText()).isEqualTo("REDACT");
            assertThat(guardrail.get("verdict").asText()).isEqualTo("REDACT");
            assertThat(guardrail.get("steps").get(0).get("guardrailPolicy").asText()).isEqualTo("Redact PII");
            assertThat(guardrail.get("steps").get(0).get("verdict").asText()).isEqualTo("REDACT");
            assertThat(guardrail.get("steps").get(0).get("reason").asText()).isEqualTo("1 passage");
            assertThat(guardrail.has("reasons")).isFalse();
            assertThat(guardrail.get("findings").get(0).get("guardrailPolicy").asText()).isEqualTo("Redact PII");
            assertThat(guardrail.get("findings").get(0).get("rule").asText()).isEqualTo("EMAIL");
            assertThat(guardrail.get("findings").get(0).get("location").asText()).isEqualTo("$.messages[0].content");
            assertThat(guardrail.get("findings").get(0).get("effect").asText()).isEqualTo("TRANSFORM");
            assertThat(guardrail.get("durationNanos").asLong()).isEqualTo(4_200L);
        }

        @Test
        void should_emit_the_trace_id_only_on_a_traced_request() {
            // NON_NULL keeps the key out of the payload entirely when tracing is off, so the UI reads its
            // absence as "no trace to open" rather than having to treat an empty string as a special case.
            var traced = LogEntry.builder().apiId("api-1").requestId("req-1").traceId("4bf92f3577b34da6a3ce929d0e0e4736").build();
            var untraced = LogEntry.builder().apiId("api-1").requestId("req-2").build();
            when(searchLogsUseCase.execute(any())).thenReturn(searchOutput(new LogsPage(List.of(traced, untraced), 2), 1, 20));

            Response response = rootTarget("search").request().post(Entity.entity(Map.of(), MediaType.APPLICATION_JSON_TYPE));

            JsonNode body = response.readEntity(JsonNode.class);
            assertThat(body.get("data").get(0).get("traceId").asText()).isEqualTo("4bf92f3577b34da6a3ce929d0e0e4736");
            assertThat(body.get("data").get(1).has("traceId")).isFalse();
        }

        @Test
        void should_emit_the_kafka_principal_only_on_a_row_that_carries_it() {
            var withPrincipal = LogEntry.builder()
                .apiId("api-1")
                .requestId("req-1")
                .clientId("rdkafka")
                .principal("orders-service")
                .build();
            var withoutPrincipal = LogEntry.builder().apiId("api-1").requestId("req-2").clientId("rdkafka").build();
            when(searchLogsUseCase.execute(any())).thenReturn(
                searchOutput(new LogsPage(List.of(withPrincipal, withoutPrincipal), 2), 1, 20)
            );

            Response response = rootTarget("search").request().post(Entity.entity(Map.of(), MediaType.APPLICATION_JSON_TYPE));

            JsonNode body = response.readEntity(JsonNode.class);
            assertThat(body.get("data").get(0).get("principal").asText()).isEqualTo("orders-service");
            assertThat(body.get("data").get(0).get("clientId").asText()).isEqualTo("rdkafka");
            assertThat(body.get("data").get(1).has("principal")).isFalse();
        }

        @Test
        void should_emit_the_custom_metrics_on_every_row_empty_when_the_request_carries_none() {
            var inDocumentOrder = new LinkedHashMap<String, String>();
            inDocumentOrder.put("zone", "eu-west");
            inDocumentOrder.put("customer.tier", "gold");
            inDocumentOrder.put("apple", "a");
            var withCustom = LogEntry.builder().apiId("api-1").requestId("req-1").customMetrics(inDocumentOrder).build();
            var withoutCustom = LogEntry.builder().apiId("api-1").requestId("req-2").build();
            when(searchLogsUseCase.execute(any())).thenReturn(searchOutput(new LogsPage(List.of(withCustom, withoutCustom), 2), 1, 20));

            Response response = rootTarget("search").request().post(Entity.entity(Map.of(), MediaType.APPLICATION_JSON_TYPE));

            JsonNode body = response.readEntity(JsonNode.class);
            assertThat(body.get("data").get(0).get("customMetrics").get("customer.tier").asText()).isEqualTo("gold");
            assertThat(body.get("data").get(0).get("customMetrics").fieldNames())
                .toIterable()
                .containsExactly("zone", "customer.tier", "apple");
            assertThat(body.get("data").get(1).get("customMetrics").isObject()).isTrue();
            assertThat(body.get("data").get(1).get("customMetrics")).isEmpty();
            assertThat(body.get("data").get(1).get("additionalMetrics").isObject()).isTrue();
            assertThat(body.get("data").get(1).get("additionalMetrics")).isEmpty();
        }

        @Test
        void should_forward_page_and_perPage_to_use_case() {
            when(searchLogsUseCase.execute(any())).thenReturn(searchOutput(LogsPage.EMPTY, 2, 5));

            rootTarget("search")
                .queryParam("page", 2)
                .queryParam("perPage", 5)
                .request()
                .post(Entity.entity(Map.of(), MediaType.APPLICATION_JSON_TYPE));

            var captor = ArgumentCaptor.forClass(SearchObservabilityLogsUseCase.Input.class);
            Mockito.verify(searchLogsUseCase).execute(captor.capture());
            assertThat(captor.getValue().page()).isEqualTo(2);
            assertThat(captor.getValue().perPage()).isEqualTo(5);
        }

        @Test
        void should_forward_filters_and_time_range_to_use_case() {
            when(searchLogsUseCase.execute(any())).thenReturn(searchOutput(LogsPage.EMPTY, 1, 20));

            var body = Map.of(
                "timeRange",
                Map.of("from", "2026-06-10T00:00:00Z", "to", "2026-06-11T00:00:00Z"),
                "filters",
                List.of(Map.of("name", "HTTP_STATUS", "operator", "EQ", "value", "200"))
            );

            rootTarget("search").request().post(Entity.entity(body, MediaType.APPLICATION_JSON_TYPE));

            var captor = ArgumentCaptor.forClass(SearchObservabilityLogsUseCase.Input.class);
            verify(searchLogsUseCase).execute(captor.capture());
            assertThat(captor.getValue().from()).isNotNull();
            assertThat(captor.getValue().to()).isNotNull();
            assertThat(captor.getValue().filters()).hasSize(1);
            assertThat(captor.getValue().filters().getFirst().name()).isEqualTo("HTTP_STATUS");
        }

        @Test
        void should_return_200_with_empty_body() {
            when(searchLogsUseCase.execute(any())).thenReturn(searchOutput(LogsPage.EMPTY, 1, 20));

            Response response = rootTarget("search").request().post(Entity.entity("", MediaType.APPLICATION_JSON_TYPE));

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
        }

        @Test
        void should_return_400_when_a_filter_value_is_not_a_scalar_or_an_array_of_scalars() {
            var body = Map.of("filters", List.of(Map.of("name", "API", "operator", "IN", "value", List.of(Map.of("id", "api-1")))));

            Response response = rootTarget("search").request().post(Entity.entity(body, MediaType.APPLICATION_JSON_TYPE));

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.BAD_REQUEST_400);
            assertThat(response.readEntity(JsonNode.class).get("technicalCode").asText()).isEqualTo(
                "observability.filter.invalid_value_shape"
            );
            verifyNoInteractions(searchLogsUseCase);
        }

        @Test
        void should_return_400_rather_than_500_when_the_filters_hold_a_null() {
            var body = new HashMap<String, Object>();
            body.put("filters", Arrays.asList((Object) null));

            Response response = rootTarget("search").request().post(Entity.entity(body, MediaType.APPLICATION_JSON_TYPE));

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.BAD_REQUEST_400);
            assertThat(response.readEntity(JsonNode.class).get("technicalCode").asText()).isEqualTo("observability.query.null_entry");
            verifyNoInteractions(searchLogsUseCase);
        }

        @Test
        void should_return_200_to_the_library_search_payload() {
            when(searchLogsUseCase.execute(any())).thenReturn(searchOutput(LogsPage.EMPTY, 1, 20));
            var body = Map.of(
                "timeRange",
                Map.of("from", "2026-10-11T12:00:00.000Z", "to", "2026-10-12T12:00:00.000Z"),
                "filters",
                List.of(
                    Map.of("name", "API", "operator", "IN", "value", List.of("api-1", "api-2")),
                    Map.of("name", "HTTP_STATUS", "operator", "EQ", "value", "500")
                )
            );

            Response response = rootTarget("search")
                .queryParam("page", 1)
                .queryParam("perPage", 20)
                .request()
                .post(Entity.entity(body, MediaType.APPLICATION_JSON_TYPE));

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
        }

        @ParameterizedTest
        @MethodSource("io.gravitee.gamma.rest.resource.observability.logs.LogsResourceTest#bodiesWithAnUnknownKey")
        void should_return_400_naming_an_unknown_key(Map<String, Object> body, String unknownKey) {
            Response response = rootTarget("search").request().post(Entity.entity(body, MediaType.APPLICATION_JSON_TYPE));

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.BAD_REQUEST_400);
            assertThat(response.readEntity(JsonNode.class).get("message").asText()).isEqualTo(
                "Property [" + unknownKey + "] is not recognized as a valid property"
            );
            verifyNoInteractions(searchLogsUseCase);
        }

        /** The rows a caller reads decide what the search answers: no environment permission is required. */
        @Test
        void should_search_without_any_environment_permission() {
            when(permissionService.hasPermission(any(), any(), any(), any())).thenReturn(false);
            when(searchLogsUseCase.execute(any())).thenReturn(searchOutput(LogsPage.EMPTY, 1, 20));

            Response response = rootTarget("search").request().post(Entity.entity(Map.of(), MediaType.APPLICATION_JSON_TYPE));

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
            verify(searchLogsUseCase).execute(any());
        }

        @Test
        void should_search_the_rows_when_caller_only_holds_environment_api_read() {
            givenOnlyReadPermission(RolePermission.ENVIRONMENT_API, ENVIRONMENT);
            when(searchLogsUseCase.execute(any())).thenReturn(searchOutput(LogsPage.EMPTY, 1, 20));

            Response response = rootTarget("search").request().post(Entity.entity(Map.of(), MediaType.APPLICATION_JSON_TYPE));

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
            verify(searchLogsUseCase).execute(any());
        }

        @Test
        void should_search_the_rows_when_environment_platform_read_is_held_on_another_environment() {
            givenOnlyReadPermission(RolePermission.ENVIRONMENT_PLATFORM, OTHER_ENVIRONMENT);
            when(searchLogsUseCase.execute(any())).thenReturn(searchOutput(LogsPage.EMPTY, 1, 20));

            Response response = rootTarget("search").request().post(Entity.entity(Map.of(), MediaType.APPLICATION_JSON_TYPE));

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
            verify(searchLogsUseCase).execute(any());
        }

        @Test
        void should_search_the_rows_when_caller_only_holds_environment_dashboard_read() {
            givenOnlyReadPermission(RolePermission.ENVIRONMENT_DASHBOARD, ENVIRONMENT);
            when(searchLogsUseCase.execute(any())).thenReturn(searchOutput(LogsPage.EMPTY, 1, 20));

            Response response = rootTarget("search").request().post(Entity.entity(Map.of(), MediaType.APPLICATION_JSON_TYPE));

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
            verify(searchLogsUseCase).execute(any());
        }

        @Test
        void should_search_when_caller_holds_environment_platform_read() {
            givenOnlyReadPermission(RolePermission.ENVIRONMENT_PLATFORM, ENVIRONMENT);
            when(searchLogsUseCase.execute(any())).thenReturn(searchOutput(new LogsPage(List.of(), 0), 1, 20));

            Response response = rootTarget("search").request().post(Entity.entity(Map.of(), MediaType.APPLICATION_JSON_TYPE));

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
        }
    }

    static Stream<Arguments> bodiesWithAnUnknownKey() {
        var timeRange = Map.of("from", "2026-10-11T12:00:00Z", "to", "2026-10-12T12:00:00Z");
        return Stream.of(
            arguments(Map.of("timeRange", timeRange, "apiId", "api-1"), "apiId"),
            arguments(Map.of("timeRange", Map.of("form", "2026-10-11T12:00:00Z", "to", "2026-10-12T12:00:00Z")), "form"),
            arguments(Map.of("filters", List.of(Map.of("name", "API", "operator", "IN", "values", List.of("api-1")))), "values")
        );
    }

    static Stream<Arguments> additionalMetricRefusals() {
        return Stream.of(
            arguments(
                "a malformed name",
                List.of(Map.of("name", "additional-metrics.keyword_bad\"name", "operator", "EQ", "value", "x")),
                "Filter 'additional-metrics.keyword_bad\"name' is not a valid field name: " +
                    AdditionalMetricField.ADDITIONAL_METRIC_NAME_RULE,
                "observability.filter.invalid_name"
            ),
            arguments(
                "a field indexed as text",
                List.of(Map.of("name", "additional-metrics.json_fraud-signals", "operator", "EQ", "value", "x")),
                "Operator 'EQ' is not supported yet for filter 'additional-metrics.json_fraud-signals'",
                "observability.filter.unsupported_operator"
            ),
            arguments(
                "decimals on a whole number field",
                List.of(Map.of("name", "additional-metrics.long_failover_count", "operator", "GTE", "value", "1.5")),
                "Value '1.5' is not a whole number, as filter 'additional-metrics.long_failover_count' requires",
                "observability.filter.invalid_number"
            ),
            arguments(
                "an int_ value beyond the integer range",
                List.of(Map.of("name", "additional-metrics.int_retry_count", "operator", "GTE", "value", "2147483648")),
                "Value '2147483648' is outside the range [-2147483648, 2147483647] of filter 'additional-metrics.int_retry_count'",
                "observability.filter.value_out_of_range"
            ),
            arguments(
                "a double_ value beyond the finite doubles",
                List.of(Map.of("name", "additional-metrics.double_fraud-check_score", "operator", "GTE", "value", "1e400")),
                "Value '1e400' is outside the range [-1.7976931348623157E308, 1.7976931348623157E308] of filter 'additional-metrics.double_fraud-check_score'",
                "observability.filter.value_out_of_range"
            ),
            arguments(
                "a bool_ value other than true or false",
                List.of(Map.of("name", "additional-metrics.bool_fraud-check_flagged", "operator", "EQ", "value", "yes")),
                "Value 'yes' is not a valid value for filter 'additional-metrics.bool_fraud-check_flagged'",
                "observability.filter.unknown_enum_value"
            ),
            arguments(
                "a blank custom name",
                List.of(Map.of("name", "custom. ", "operator", "EQ", "value", "x")),
                "Filter 'custom. ' is not a valid field name: " + AdditionalMetricField.CUSTOM_NAME_RULE,
                "observability.filter.invalid_name"
            ),
            arguments(
                "a name under no dynamic root",
                List.of(Map.of("name", "CUSTOM.tier", "operator", "EQ", "value", "x")),
                "Filter 'CUSTOM.tier' is not supported by this backend",
                "observability.filter.unknown_name"
            ),
            arguments(
                "a bound on a custom field",
                List.of(Map.of("name", "custom.fraud-tier", "operator", "GTE", "value", "1")),
                "Operator 'GTE' is not supported yet for filter 'custom.fraud-tier'",
                "observability.filter.unsupported_operator"
            ),
            arguments(
                "the decision search",
                List.of(
                    Map.of("name", "RECORD_TYPE", "operator", "EQ", "value", "AUTHZ_DECISION"),
                    Map.of("name", "additional-metrics.keyword_fraud-check_tier", "operator", "EQ", "value", "high")
                ),
                "Filters [additional-metrics.keyword_fraud-check_tier] do not apply to RECORD_TYPE=AUTHZ_DECISION.",
                "observability.filter.not_applicable_to_decisions"
            )
        );
    }

    @Nested
    class ExportMode {

        private Response search(Map<String, Object> body) {
            return rootTarget("search").request().post(Entity.json(body));
        }

        private Response search(int page, int perPage, Map<String, Object> body) {
            return rootTarget("search").queryParam("page", page).queryParam("perPage", perPage).request().post(Entity.json(body));
        }

        private static Map<String, Object> body(Boolean export) {
            var body = new java.util.LinkedHashMap<String, Object>();
            body.put("timeRange", Map.of("from", "2026-06-10T00:00:00Z", "to", "2026-06-11T00:00:00Z"));
            if (export != null) {
                body.put("export", export);
            }
            return body;
        }

        @Test
        void should_serve_the_export_limits_and_the_end_user_setting_on_a_search_page() {
            when(searchLogsUseCase.execute(any())).thenReturn(
                new SearchObservabilityLogsUseCase.Output(
                    new LogsPage(List.of(), 12_345),
                    1,
                    20,
                    new ExportLimits(10_000, 1_000, 10_000),
                    true
                )
            );

            var response = search(body(null));

            assertThat(response.getStatus()).isEqualTo(200);
            var json = response.readEntity(JsonNode.class);
            assertThat(json.get("exportLimits")).isEqualTo(
                JsonNodeFactory.instance.objectNode().put("cap", 10_000).put("pageSize", 1_000).put("capReached", true)
            );
            assertThat(json.get("endUserDisplayed").asBoolean()).isTrue();
            assertThat(json.get("pagination").get("totalCount").asLong()).isEqualTo(12_345);
            assertThat(json.get("pagination").get("pageCount").asInt()).isEqualTo(618);
            assertThat(json.get("pagination").get("totalCountIsLowerBound").asBoolean()).isFalse();
        }

        @Test
        void should_tell_a_search_page_its_count_is_a_lower_bound() {
            when(searchLogsUseCase.execute(any())).thenReturn(
                new SearchObservabilityLogsUseCase.Output(
                    LogsPage.lowerBound(List.of(), 10_000),
                    1,
                    20,
                    new ExportLimits(10_000, 1_000, 10_000),
                    false
                )
            );

            var json = search(body(null)).readEntity(JsonNode.class);

            assertThat(json.get("pagination").get("totalCount").asLong()).isEqualTo(10_000);
            assertThat(json.get("pagination").get("totalCountIsLowerBound").asBoolean()).isTrue();
            assertThat(json.get("exportLimits").get("capReached").asBoolean()).isTrue();
        }

        @Test
        void should_tell_a_search_page_the_cap_is_not_reached_below_it() {
            when(searchLogsUseCase.execute(any())).thenReturn(
                new SearchObservabilityLogsUseCase.Output(
                    new LogsPage(List.of(), 1_500),
                    1,
                    20,
                    new ExportLimits(10_000, 1_000, 10_000),
                    false
                )
            );

            var json = search(body(false)).readEntity(JsonNode.class);

            assertThat(json.get("exportLimits").get("capReached").asBoolean()).isFalse();
            assertThat(json.get("endUserDisplayed").asBoolean()).isFalse();
        }

        @Test
        void should_report_the_page_size_bounded_by_the_cap() {
            when(searchLogsUseCase.execute(any())).thenReturn(
                new SearchObservabilityLogsUseCase.Output(LogsPage.EMPTY, 1, 20, new ExportLimits(400, 1_000, 10_000), false)
            );

            var limits = search(body(null)).readEntity(JsonNode.class).get("exportLimits");

            assertThat(limits.get("cap").asInt()).isEqualTo(400);
            assertThat(limits.get("pageSize").asInt()).isEqualTo(400);
        }

        @Test
        void should_forward_the_export_flag_to_the_use_case() {
            when(searchLogsUseCase.execute(any())).thenReturn(
                new SearchObservabilityLogsUseCase.Output(
                    LogsPage.uncounted(List.of()),
                    3,
                    1_000,
                    new ExportLimits(10_000, 1_000, 10_000),
                    false
                )
            );

            search(3, 1_000, body(true));

            var captor = ArgumentCaptor.forClass(SearchObservabilityLogsUseCase.Input.class);
            verify(searchLogsUseCase).execute(captor.capture());
            assertThat(captor.getValue().export()).isTrue();
            assertThat(captor.getValue().page()).isEqualTo(3);
            assertThat(captor.getValue().perPage()).isEqualTo(1_000);
        }

        @Test
        void should_hand_an_export_page_the_caller_its_audit_entry_names() {
            when(searchLogsUseCase.execute(any())).thenReturn(
                new SearchObservabilityLogsUseCase.Output(LogsPage.uncounted(List.of()), 1, 1_000, DEFAULT_EXPORT_LIMITS, false)
            );

            search(1, 1_000, body(true));

            var captor = ArgumentCaptor.forClass(SearchObservabilityLogsUseCase.Input.class);
            verify(searchLogsUseCase).execute(captor.capture());
            var auditInfo = captor.getValue().auditInfo();
            assertThat(auditInfo.organizationId()).isEqualTo(ORGANIZATION);
            assertThat(auditInfo.environmentId()).isEqualTo(ENVIRONMENT);
            assertThat(auditInfo.actor().userId()).isEqualTo(USER_NAME);
        }

        @Test
        void should_search_the_screen_page_when_the_flag_is_absent() {
            when(searchLogsUseCase.execute(any())).thenReturn(searchOutput(LogsPage.EMPTY, 1, 20));

            search(body(null));

            var captor = ArgumentCaptor.forClass(SearchObservabilityLogsUseCase.Input.class);
            verify(searchLogsUseCase).execute(captor.capture());
            assertThat(captor.getValue().export()).isFalse();
        }

        @Test
        void should_leave_out_every_count_on_an_export_page() {
            when(searchLogsUseCase.execute(any())).thenReturn(
                new SearchObservabilityLogsUseCase.Output(
                    LogsPage.uncounted(List.of()),
                    3,
                    1_000,
                    new ExportLimits(10_000, 1_000, 10_000),
                    false
                )
            );

            var json = search(3, 1_000, body(true)).readEntity(JsonNode.class);

            assertThat(json.get("pagination").has("totalCount")).isFalse();
            assertThat(json.get("pagination").has("pageCount")).isFalse();
            assertThat(json.get("pagination").has("totalCountIsLowerBound")).isFalse();
            assertThat(json.get("pagination").get("page").asInt()).isEqualTo(3);
            assertThat(json.get("pagination").get("perPage").asInt()).isEqualTo(1_000);
            assertThat(json.get("pagination").get("pageItemsCount").asInt()).isZero();
            assertThat(json.get("exportLimits").has("capReached")).isFalse();
            assertThat(json.get("exportLimits").get("cap").asInt()).isEqualTo(10_000);
        }

        @Test
        void should_tell_an_export_page_that_older_matches_are_out_of_reach() {
            when(searchLogsUseCase.execute(any())).thenReturn(
                new SearchObservabilityLogsUseCase.Output(
                    LogsPage.uncounted(List.of(), true),
                    1,
                    1_000,
                    new ExportLimits(10_000, 1_000, 10_000),
                    false
                )
            );

            var json = search(1, 1_000, body(true)).readEntity(JsonNode.class);

            assertThat(json.get("pagination").get("totalCountIsLowerBound").asBoolean()).isTrue();
            assertThat(json.get("pagination").has("totalCount")).isFalse();
            assertThat(json.get("pagination").has("pageCount")).isFalse();
            assertThat(json.get("exportLimits").has("capReached")).isFalse();
        }

        @ParameterizedTest
        @MethodSource("refusals")
        void should_answer_400_naming_the_export_rule(InvalidLogsExportException refusal, String code) {
            when(searchLogsUseCase.execute(any())).thenThrow(refusal);

            var response = search(11, 1_000, body(true));

            assertThat(response.getStatus()).isEqualTo(400);
            var json = response.readEntity(JsonNode.class);
            assertThat(json.get("technicalCode").asText()).isEqualTo(code);
            assertThat(json.get("message").asText()).isEqualTo(refusal.getMessage());
        }

        static Stream<Arguments> refusals() {
            return Stream.of(
                Arguments.of(InvalidLogsExportException.invalidPage("page", 0), "observability.export.invalid_page"),
                Arguments.of(InvalidLogsExportException.pageSizeExceeded(1_001, 1_000), "observability.export.page_size_exceeded"),
                Arguments.of(InvalidLogsExportException.pastCap(11, 1_000, 10_000), "observability.export.past_cap"),
                Arguments.of(InvalidLogsExportException.requestLogsOnly("AUTHZ_DECISION"), "observability.export.request_logs_only")
            );
        }

        @Test
        void should_answer_400_to_the_eleventh_export_page_of_a_thousand_rows_through_the_real_rules() {
            when(searchLogsUseCase.execute(any())).thenAnswer(invocation -> realUseCase().execute(invocation.getArgument(0)));

            var response = search(11, 1_000, body(true));

            assertThat(response.getStatus()).isEqualTo(400);
            var json = response.readEntity(JsonNode.class);
            assertThat(json.get("technicalCode").asText()).isEqualTo("observability.export.past_cap");
            assertThat(json.get("message").asText()).isEqualTo(
                "Page 11 of 1000 rows starts at row 10001, past the 10000 rows an export can hold"
            );
        }

        @Test
        void should_answer_400_to_an_export_page_of_a_thousand_and_one_rows_through_the_real_rules() {
            when(searchLogsUseCase.execute(any())).thenAnswer(invocation -> realUseCase().execute(invocation.getArgument(0)));

            var response = search(1, 1_001, body(true));

            assertThat(response.getStatus()).isEqualTo(400);
            assertThat(response.readEntity(JsonNode.class).get("technicalCode").asText()).isEqualTo(
                "observability.export.page_size_exceeded"
            );
        }

        @Test
        void should_answer_400_to_export_page_zero_through_the_real_rules() {
            when(searchLogsUseCase.execute(any())).thenAnswer(invocation -> realUseCase().execute(invocation.getArgument(0)));

            var response = search(0, 1_000, body(true));

            assertThat(response.getStatus()).isEqualTo(400);
            var json = response.readEntity(JsonNode.class);
            assertThat(json.get("technicalCode").asText()).isEqualTo("observability.export.invalid_page");
            assertThat(json.get("message").asText()).isEqualTo("'page' must be a positive number in export mode, was 0");
        }

        @Test
        void should_still_read_search_page_zero_as_the_first_page() {
            when(searchLogsUseCase.execute(any())).thenAnswer(invocation -> realUseCase().execute(invocation.getArgument(0)));

            var response = search(0, 20, body(null));

            assertThat(response.getStatus()).isEqualTo(200);
            assertThat(response.readEntity(JsonNode.class).get("pagination").get("page").asInt()).isEqualTo(1);
        }

        /**
         * The real page rules on a mocked data port, for a caller who reads logs. Export refusals come before the logs are
         * read; a search page passes them and reaches the data port, which lists no API, so it answers an empty page.
         */
        private SearchObservabilityLogsUseCase realUseCase() {
            return realUseCase(mock(ObservabilityLogsDataPort.class), true);
        }

        private SearchObservabilityLogsUseCase realUseCase(ObservabilityLogsDataPort logsDataPort, boolean readsLogs) {
            var analyticsDataPort = mock(ObservabilityAnalyticsDataPort.class);
            when(analyticsDataPort.loadAccessibleApis(any(), any(), eq(DataKind.PER_REQUEST))).thenReturn(
                readsLogs ? List.of(new AccessibleApi("api-1", "API 1", null)) : List.of()
            );
            return new SearchObservabilityLogsUseCase(
                logsDataPort,
                new ObservabilityFilterValidator(new SpiFilterRegistry(List.of())),
                new AccessibleApiScopeDomainService(),
                new EntrypointScopeProviderAdapter(),
                new EndUserDisplayDomainService(organizationId -> false),
                () -> DEFAULT_EXPORT_LIMITS,
                new LogsExportAuditDomainService(new GuardrailAuditFixture().service),
                new LogsReadDomainService(analyticsDataPort)
            );
        }

        @Test
        void should_answer_403_to_an_export_page_of_a_caller_who_reads_no_log_of_the_environment() {
            var nonMember = mock(ObservabilityLogsDataPort.class);
            when(searchLogsUseCase.execute(any())).thenAnswer(invocation ->
                realUseCase(nonMember, false).execute(invocation.getArgument(0))
            );

            var response = search(1, 1_000, body(true));

            assertThat(response.getStatus()).isEqualTo(403);
            assertThat(response.readEntity(JsonNode.class)).isEqualTo(
                JsonNodeFactory.instance
                    .objectNode()
                    .put("message", "Export mode needs read access to the logs of at least one API of this environment")
                    .put("http_status", 403)
                    .put("technicalCode", "observability.export.no_log_access")
            );
            verify(nonMember, never()).searchLogs(any(), any(), any());
        }

        @Test
        void should_still_answer_an_empty_search_page_to_that_caller() {
            var nonMember = mock(ObservabilityLogsDataPort.class);
            when(searchLogsUseCase.execute(any())).thenAnswer(invocation ->
                realUseCase(nonMember, false).execute(invocation.getArgument(0))
            );

            var response = search(1, 20, body(null));

            assertThat(response.getStatus()).isEqualTo(200);
            assertThat(response.readEntity(JsonNode.class).get("data")).isEmpty();
        }

        @Test
        void should_answer_400_to_an_export_flag_that_is_not_a_boolean() {
            var body = body(null);
            body.put("export", Map.of("enabled", true));

            var response = search(body);

            assertThat(response.getStatus()).isEqualTo(400);
            verify(searchLogsUseCase, never()).execute(any());
        }
    }

    /**
     * Dynamic names through the real use case and registry behind the resource: every 400 names the field so the caller
     * can attach it to its condition, and a value reaches the search as written.
     */
    @Nested
    class AdditionalMetricFields {

        private static final Map<String, String> TIME_RANGE = Map.of("from", "2026-06-10T00:00:00Z", "to", "2026-06-11T00:00:00Z");
        private final ObservabilityLogsDataPort logsDataPort = mock(ObservabilityLogsDataPort.class);
        private final SearchObservabilityLogsUseCase realUseCase = new SearchObservabilityLogsUseCase(
            logsDataPort,
            new ObservabilityFilterValidator(new SpiFilterRegistry(List.of())),
            new AccessibleApiScopeDomainService(),
            new EntrypointScopeProviderAdapter(),
            new EndUserDisplayDomainService(organizationId -> false),
            () -> DEFAULT_EXPORT_LIMITS,
            new LogsExportAuditDomainService(new GuardrailAuditFixture().service),
            new LogsReadDomainService(mock(ObservabilityAnalyticsDataPort.class))
        );

        @ParameterizedTest(name = "{0}")
        @MethodSource("io.gravitee.gamma.rest.resource.observability.logs.LogsResourceTest#additionalMetricRefusals")
        void should_answer_400_naming_the_field(String refused, List<Map<String, String>> filters, String message, String code) {
            when(searchLogsUseCase.execute(any())).thenAnswer(invocation -> realUseCase.execute(invocation.getArgument(0)));

            Response response = rootTarget("search")
                .request()
                .post(Entity.entity(Map.of("timeRange", TIME_RANGE, "filters", filters), MediaType.APPLICATION_JSON_TYPE));

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.BAD_REQUEST_400);
            JsonNode body = response.readEntity(JsonNode.class);
            assertThat(body.get("message").asText()).startsWith(message);
            assertThat(body.get("technicalCode").asText()).isEqualTo(code);
            verifyNoInteractions(logsDataPort);
        }

        /** The organization of these tests leaves {@code logging.user.displayed} off. */
        @Test
        void should_answer_400_to_an_end_user_condition_while_the_organization_does_not_display_it() {
            when(searchLogsUseCase.execute(any())).thenAnswer(invocation -> realUseCase.execute(invocation.getArgument(0)));
            var filters = List.of(Map.of("name", "USER", "operator", "EQ", "value", "alice"));

            Response response = rootTarget("search")
                .request()
                .post(Entity.entity(Map.of("timeRange", TIME_RANGE, "filters", filters), MediaType.APPLICATION_JSON_TYPE));

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.BAD_REQUEST_400);
            assertThat(response.readEntity(JsonNode.class).get("technicalCode").asText()).isEqualTo(
                "observability.filter.end_user_not_displayed"
            );
            verifyNoInteractions(logsDataPort);
        }

        @ParameterizedTest
        @CsvSource(
            delimiter = '|',
            value = { "additional-metrics.long_failover_count|GTE|' 1'", "additional-metrics.int_retry_count|EQ|'3 '" }
        )
        void should_search_on_a_number_written_with_spaces(String name, String operator, String value) {
            when(searchLogsUseCase.execute(any())).thenAnswer(invocation -> realUseCase.execute(invocation.getArgument(0)));
            when(logsDataPort.loadAccessibleApis(any(), any())).thenReturn(
                List.of(new AccessibleApi("api-1", "API 1", ApiType.HTTP_PROXY))
            );
            when(logsDataPort.searchLogs(any(), any(), any())).thenReturn(LogsPage.EMPTY);
            var filters = List.of(Map.of("name", name, "operator", operator, "value", value));

            Response response = rootTarget("search")
                .request()
                .post(Entity.entity(Map.of("timeRange", TIME_RANGE, "filters", filters), MediaType.APPLICATION_JSON_TYPE));

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
            var captor = ArgumentCaptor.forClass(LogsSearchQuery.class);
            verify(logsDataPort).searchLogs(any(), any(), captor.capture());
            assertThat(captor.getValue().conditions()).extracting(FilterCondition::values).containsExactly(List.of(value));
        }

        @Test
        void should_search_on_a_custom_key_no_row_carries_yet_with_its_custom_name() {
            when(searchLogsUseCase.execute(any())).thenAnswer(invocation -> realUseCase.execute(invocation.getArgument(0)));
            when(logsDataPort.loadAccessibleApis(any(), any())).thenReturn(
                List.of(new AccessibleApi("api-1", "API 1", ApiType.HTTP_PROXY))
            );
            when(logsDataPort.searchLogs(any(), any(), any())).thenReturn(LogsPage.EMPTY);
            var filters = List.of(Map.of("name", "custom.never-written", "operator", "IN", "value", List.of("gold", "silver")));

            Response response = rootTarget("search")
                .request()
                .post(Entity.entity(Map.of("timeRange", TIME_RANGE, "filters", filters), MediaType.APPLICATION_JSON_TYPE));

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
            var captor = ArgumentCaptor.forClass(LogsSearchQuery.class);
            verify(logsDataPort).searchLogs(any(), any(), captor.capture());
            assertThat(captor.getValue().conditions())
                .extracting(FilterCondition::name, FilterCondition::values)
                .containsExactly(tuple("custom.never-written", List.of("gold", "silver")));
        }

        @Test
        void should_forward_a_dynamic_name_as_written() {
            when(searchLogsUseCase.execute(any())).thenReturn(searchOutput(LogsPage.EMPTY, 1, 20));
            var body = Map.of(
                "filters",
                List.of(Map.of("name", "additional-metrics.keyword_fraud-check_tier", "operator", "IN", "value", List.of("high", "low")))
            );

            Response response = rootTarget("search").request().post(Entity.entity(body, MediaType.APPLICATION_JSON_TYPE));

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
            var captor = ArgumentCaptor.forClass(SearchObservabilityLogsUseCase.Input.class);
            verify(searchLogsUseCase).execute(captor.capture());
            assertThat(captor.getValue().filters().getFirst().name()).isEqualTo("additional-metrics.keyword_fraud-check_tier");
            assertThat(captor.getValue().filters().getFirst().values()).containsExactly("high", "low");
        }
    }

    @Nested
    class GetLogDetail {

        private static final String API_ID = "api-1";
        private static final String REQUEST_ID = "req-123";

        @Test
        void should_return_200_with_merged_detail() {
            var detail = LogDetail.builder()
                .requestId(REQUEST_ID)
                .apiId(API_ID)
                .transactionId("txn-1")
                .traceId("4bf92f3577b34da6a3ce929d0e0e4736")
                .timestamp(Instant.parse("2026-06-10T14:32:01Z"))
                .status(200)
                .method("GET")
                .uri("/pets/42")
                .planName("Gold")
                .applicationName("Mobile App")
                .gatewayHostname("gw-eu.example.com")
                .gatewayResponseTime(12L)
                .entrypointRequest(
                    HttpPayload.builder().method("GET").uri("/pets/42").headers(Map.of("Accept", List.of("application/json"))).build()
                )
                .entrypointResponse(HttpPayload.builder().status(200).body("{\"id\":42}").build())
                .build();
            when(getLogDetailUseCase.execute(any())).thenReturn(new GetObservabilityLogDetailUseCase.Output(Optional.of(detail)));

            Response response = rootTarget(REQUEST_ID).queryParam("apiId", API_ID).request().get();

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
            JsonNode body = response.readEntity(JsonNode.class);
            assertThat(body.get("requestId").asText()).isEqualTo(REQUEST_ID);
            assertThat(body.get("apiId").asText()).isEqualTo(API_ID);
            assertThat(body.get("status").asInt()).isEqualTo(200);
            assertThat(body.get("timestampEpochMs").isIntegralNumber()).isTrue();
            assertThat(body.get("timestampEpochMs").asLong()).isEqualTo(Instant.parse("2026-06-10T14:32:01Z").toEpochMilli());
            assertThat(body.get("planName").asText()).isEqualTo("Gold");
            assertThat(body.get("traceId").asText()).isEqualTo("4bf92f3577b34da6a3ce929d0e0e4736");
            assertThat(body.get("entrypointRequest").get("method").asText()).isEqualTo("GET");
            assertThat(body.get("entrypointResponse").get("body").asText()).isEqualTo("{\"id\":42}");
        }

        @Test
        void should_emit_the_kafka_principal_of_the_detail_only_when_it_carries_one() {
            var withPrincipal = LogDetail.builder()
                .requestId(REQUEST_ID)
                .apiId(API_ID)
                .clientId("rdkafka")
                .principal("orders-service")
                .build();
            var withoutPrincipal = LogDetail.builder().requestId("req-456").apiId(API_ID).clientId("rdkafka").build();
            when(getLogDetailUseCase.execute(any())).thenAnswer(invocation -> {
                GetObservabilityLogDetailUseCase.Input input = invocation.getArgument(0);
                return new GetObservabilityLogDetailUseCase.Output(
                    Optional.of(REQUEST_ID.equals(input.requestId()) ? withPrincipal : withoutPrincipal)
                );
            });

            JsonNode carried = rootTarget(REQUEST_ID).queryParam("apiId", API_ID).request().get().readEntity(JsonNode.class);
            JsonNode absent = rootTarget("req-456").queryParam("apiId", API_ID).request().get().readEntity(JsonNode.class);

            assertThat(carried.get("principal").asText()).isEqualTo("orders-service");
            assertThat(carried.get("clientId").asText()).isEqualTo("rdkafka");
            assertThat(absent.has("principal")).isFalse();
        }

        @Test
        void should_emit_the_custom_metrics_of_the_detail_empty_when_the_request_carries_none() {
            var withCustom = LogDetail.builder().requestId(REQUEST_ID).apiId(API_ID).customMetrics(Map.of("customer.tier", "gold")).build();
            var withoutCustom = LogDetail.builder().requestId("req-456").apiId(API_ID).build();
            when(getLogDetailUseCase.execute(any())).thenAnswer(invocation -> {
                GetObservabilityLogDetailUseCase.Input input = invocation.getArgument(0);
                return new GetObservabilityLogDetailUseCase.Output(
                    Optional.of(REQUEST_ID.equals(input.requestId()) ? withCustom : withoutCustom)
                );
            });

            JsonNode carried = rootTarget(REQUEST_ID).queryParam("apiId", API_ID).request().get().readEntity(JsonNode.class);
            JsonNode empty = rootTarget("req-456").queryParam("apiId", API_ID).request().get().readEntity(JsonNode.class);

            assertThat(carried.get("customMetrics").get("customer.tier").asText()).isEqualTo("gold");
            assertThat(empty.get("customMetrics").isObject()).isTrue();
            assertThat(empty.get("customMetrics")).isEmpty();
            assertThat(empty.get("additionalMetrics").isObject()).isTrue();
            assertThat(empty.get("additionalMetrics")).isEmpty();
        }

        @Test
        void should_return_400_when_apiId_is_missing() {
            Response response = rootTarget(REQUEST_ID).request().get();

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.BAD_REQUEST_400);
            verifyNoInteractions(getLogDetailUseCase);
        }

        @Test
        void should_return_404_when_log_not_found() {
            when(getLogDetailUseCase.execute(any())).thenReturn(new GetObservabilityLogDetailUseCase.Output(Optional.empty()));

            Response response = rootTarget(REQUEST_ID).queryParam("apiId", API_ID).request().get();

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.NOT_FOUND_404);
        }

        @Test
        void should_return_404_when_caller_has_no_api_log_permission() {
            when(permissionService.hasPermission(any(), eq(RolePermission.API_LOG), eq(API_ID), eq(RolePermissionAction.READ))).thenReturn(
                false
            );

            Response response = rootTarget(REQUEST_ID).queryParam("apiId", API_ID).request().get();

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.NOT_FOUND_404);
            verifyNoInteractions(getLogDetailUseCase);
        }

        @Test
        void should_forward_apiId_and_requestId_to_use_case() {
            when(getLogDetailUseCase.execute(any())).thenReturn(new GetObservabilityLogDetailUseCase.Output(Optional.empty()));

            rootTarget(REQUEST_ID).queryParam("apiId", API_ID).request().get();

            var captor = ArgumentCaptor.forClass(GetObservabilityLogDetailUseCase.Input.class);
            verify(getLogDetailUseCase).execute(captor.capture());
            assertThat(captor.getValue().apiId()).isEqualTo(API_ID);
            assertThat(captor.getValue().requestId()).isEqualTo(REQUEST_ID);
        }
    }

    @Nested
    class GetDecision {

        private static final String EVENT_ID = "evt-1";
        private static final String API_ID = "api-1";
        private static final String REQUEST_ID = "req-123";

        @Test
        void should_return_the_decision_in_the_same_shape_a_row_has() {
            var decision = LogEntry.builder()
                .apiId(API_ID)
                .requestId(REQUEST_ID)
                .timestamp(Instant.parse("2026-06-10T14:32:01Z"))
                .authz(
                    AuthzDecision.builder()
                        .eventId(EVENT_ID)
                        .decision("FORBID")
                        .outcome("DENY")
                        .enforced("DENY")
                        .subjectId("alice")
                        .policyGeneration("3")
                        .matchedRules(List.of(new AuthzDecision.MatchedRule("p1", "orders", "2026-09-23T10:00:00Z", "FORBID")))
                        .build()
                )
                .build();
            when(getAuthzDecisionUseCase.execute(any())).thenReturn(new GetAuthzDecisionUseCase.Output(Optional.of(decision)));

            Response response = rootTarget("decisions/" + EVENT_ID).queryParam("apiId", API_ID).request().get();

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
            JsonNode body = response.readEntity(JsonNode.class);
            assertThat(body.get("apiId").asText()).isEqualTo(API_ID);
            assertThat(body.get("authz").get("eventId").asText()).isEqualTo(EVENT_ID);
            assertThat(body.get("authz").get("decision").asText()).isEqualTo("FORBID");
            assertThat(body.get("authz").get("policyGeneration").asText()).isEqualTo("3");
            assertThat(body.get("authz").get("outcome").asText()).isEqualTo("DENY");
            assertThat(body.get("authz").get("enforced").asText()).isEqualTo("DENY");
            assertThat(body.get("authz").get("matchedRules").get(0).get("version").asText()).isEqualTo("2026-09-23T10:00:00Z");
            assertThat(body.get("authz").has("operation")).isFalse();
            assertThat(body.get("authz").has("matchedPolicyNames")).isFalse();
        }

        @Test
        void should_forward_apiId_and_eventId_to_the_use_case() {
            when(getAuthzDecisionUseCase.execute(any())).thenReturn(new GetAuthzDecisionUseCase.Output(Optional.empty()));

            rootTarget("decisions/" + EVENT_ID).queryParam("apiId", API_ID).request().get();

            var captor = ArgumentCaptor.forClass(GetAuthzDecisionUseCase.Input.class);
            verify(getAuthzDecisionUseCase).execute(captor.capture());
            assertThat(captor.getValue().apiId()).isEqualTo(API_ID);
            assertThat(captor.getValue().eventId()).isEqualTo(EVENT_ID);
        }

        @Test
        void should_return_400_when_apiId_is_missing() {
            Response response = rootTarget("decisions/" + EVENT_ID).request().get();

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.BAD_REQUEST_400);
            verifyNoInteractions(getAuthzDecisionUseCase);
        }

        @Test
        void should_return_404_when_the_decision_does_not_exist() {
            when(getAuthzDecisionUseCase.execute(any())).thenReturn(new GetAuthzDecisionUseCase.Output(Optional.empty()));

            Response response = rootTarget("decisions/" + EVENT_ID).queryParam("apiId", API_ID).request().get();

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.NOT_FOUND_404);
        }

        @Test
        void should_collapse_a_permission_denial_into_the_same_404() {
            when(permissionService.hasPermission(any(), eq(RolePermission.API_LOG), eq(API_ID), eq(RolePermissionAction.READ))).thenReturn(
                false
            );

            Response response = rootTarget("decisions/" + EVENT_ID).queryParam("apiId", API_ID).request().get();

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.NOT_FOUND_404);
            verifyNoInteractions(getAuthzDecisionUseCase);
        }
    }

    @Nested
    class GetLogMessages {

        private static final String REQUEST_ID = "req-1";
        private static final String API_ID = "api-1";

        @Test
        void should_return_the_messages_in_a_paginated_envelope() {
            when(permissionService.hasPermission(any(), eq(RolePermission.API_LOG), eq(API_ID), eq(RolePermissionAction.READ))).thenReturn(
                true
            );
            var message = MessageLog.builder()
                .requestId(REQUEST_ID)
                .timestamp("2026-08-24T13:14:59.395Z")
                .operation("PUBLISH")
                .entrypoint(MessageLog.Message.builder().connectorId("http-post").payload("{}").build())
                .endpoint(MessageLog.Message.builder().connectorId("kafka").payload("{}").build())
                .build();
            when(searchLogMessagesUseCase.execute(any())).thenReturn(
                new SearchObservabilityLogMessagesUseCase.Output(new MessageLogsPage(List.of(message), 1), 1, 20)
            );

            var response = rootTarget(REQUEST_ID + "/messages").queryParam("apiId", API_ID).request().get();

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
            JsonNode body = response.readEntity(JsonNode.class);
            assertThat(body.get("pagination").get("totalCount").asLong()).isEqualTo(1);
            var first = body.get("data").get(0);
            assertThat(first.get("operation").asText()).isEqualTo("PUBLISH");
            assertThat(first.get("entrypoint").get("connectorId").asText()).isEqualTo("http-post");
            assertThat(first.get("endpoint").get("connectorId").asText()).isEqualTo("kafka");
        }

        @Test
        void should_return_400_when_apiId_is_missing() {
            var response = rootTarget(REQUEST_ID + "/messages").request().get();

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.BAD_REQUEST_400);
            verifyNoInteractions(searchLogMessagesUseCase);
        }

        @Test
        void should_collapse_a_forbidden_api_into_404_so_it_cannot_be_probed() {
            when(permissionService.hasPermission(any(), eq(RolePermission.API_LOG), eq(API_ID), eq(RolePermissionAction.READ))).thenReturn(
                false
            );

            var response = rootTarget(REQUEST_ID + "/messages").queryParam("apiId", API_ID).request().get();

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.NOT_FOUND_404);
            verifyNoInteractions(searchLogMessagesUseCase);
        }
    }

    @Configuration
    static class LogsTestConfiguration {

        @Bean
        SearchObservabilityLogsUseCase searchObservabilityLogsUseCase() {
            return mock(SearchObservabilityLogsUseCase.class);
        }

        @Bean
        GetObservabilityLogDetailUseCase getObservabilityLogDetailUseCase() {
            return mock(GetObservabilityLogDetailUseCase.class);
        }

        @Bean
        GetAuthzDecisionUseCase getAuthzDecisionUseCase() {
            return mock(GetAuthzDecisionUseCase.class);
        }

        @Bean
        SearchObservabilityLogMessagesUseCase searchObservabilityLogMessagesUseCase() {
            return mock(SearchObservabilityLogMessagesUseCase.class);
        }
    }
}
