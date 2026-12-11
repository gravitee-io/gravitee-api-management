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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.log.crud_service.GuardrailDecisionLogsCrudService;
import io.gravitee.apim.core.log.model.GuardrailDecisionLog;
import io.gravitee.apim.core.log.model.GuardrailDecisionLogFilters;
import io.gravitee.repository.analytics.AnalyticsException;
import io.gravitee.repository.common.query.QueryContext;
import io.gravitee.repository.log.v4.api.MetricsRepository;
import io.gravitee.repository.log.v4.model.LogResponse;
import io.gravitee.repository.log.v4.model.guardrail.GuardrailDecisionLogQuery;
import io.gravitee.rest.api.model.common.PageableImpl;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import java.util.List;
import java.util.Set;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class GuardrailDecisionLogsCrudServiceImplTest {

    private static final ExecutionContext CONTEXT = new ExecutionContext("org-1", "env-1");

    private MetricsRepository metricsRepository;
    private GuardrailDecisionLogsCrudService service;

    @BeforeEach
    void setUp() {
        metricsRepository = mock(MetricsRepository.class);
        service = new GuardrailDecisionLogsCrudServiceImpl(metricsRepository);
    }

    @Test
    void does_not_query_the_index_when_no_api_is_in_scope() throws Exception {
        var response = service.searchDecisionLogs(
            CONTEXT,
            GuardrailDecisionLogFilters.builder().apiIds(Set.of()).build(),
            new PageableImpl(1, 20)
        );

        assertThat(response.total()).isZero();
        assertThat(response.logs()).isEmpty();
        verify(metricsRepository, never()).searchGuardrailDecisionLogs(any(), any());
    }

    @Test
    void carries_the_scope_the_filters_the_range_and_the_page_into_the_query() throws Exception {
        when(metricsRepository.searchGuardrailDecisionLogs(any(), any())).thenReturn(new LogResponse<>(0L, List.of()));

        service.searchDecisionLogs(
            CONTEXT,
            GuardrailDecisionLogFilters.builder()
                .apiIds(Set.of("api-1", "api-2"))
                .from(1000L)
                .to(2000L)
                .guardrailIds(Set.of("guardrail-a"))
                .outcomes(Set.of("DENY"))
                .text("aws")
                .textApiIds(Set.of("api-2"))
                .build(),
            new PageableImpl(3, 50)
        );

        var contextCaptor = ArgumentCaptor.forClass(QueryContext.class);
        var queryCaptor = ArgumentCaptor.forClass(GuardrailDecisionLogQuery.class);
        verify(metricsRepository).searchGuardrailDecisionLogs(contextCaptor.capture(), queryCaptor.capture());

        SoftAssertions.assertSoftly(soft -> {
            soft.assertThat(contextCaptor.getValue().placeholder()).containsEntry("orgId", "org-1").containsEntry("envId", "env-1");
            soft.assertThat(queryCaptor.getValue().getApiIds()).containsExactlyInAnyOrder("api-1", "api-2");
            soft.assertThat(queryCaptor.getValue().getFrom()).isEqualTo(1000L);
            soft.assertThat(queryCaptor.getValue().getTo()).isEqualTo(2000L);
            soft.assertThat(queryCaptor.getValue().getGuardrailIds()).containsExactly("guardrail-a");
            soft.assertThat(queryCaptor.getValue().getOutcomes()).containsExactly("DENY");
            soft.assertThat(queryCaptor.getValue().getText()).isEqualTo("aws");
            soft.assertThat(queryCaptor.getValue().getTextApiIds()).containsExactly("api-2");
            soft.assertThat(queryCaptor.getValue().getPage()).isEqualTo(3);
            soft.assertThat(queryCaptor.getValue().getSize()).isEqualTo(50);
        });
    }

    @Test
    void maps_every_field_of_a_decision() throws Exception {
        when(metricsRepository.searchGuardrailDecisionLogs(any(), any())).thenReturn(new LogResponse<>(9L, List.of(aStoredDecision())));

        var response = service.searchDecisionLogs(
            CONTEXT,
            GuardrailDecisionLogFilters.builder().apiIds(Set.of("api-1")).build(),
            new PageableImpl(1, 20)
        );

        assertThat(response.total()).isEqualTo(9L);
        assertThat(response.logs()).containsExactly(theSameDecision());
    }

    @Test
    void keeps_a_total_the_store_counted_as_a_lower_bound() throws Exception {
        when(metricsRepository.searchGuardrailDecisionLogs(any(), any())).thenReturn(LogResponse.lowerBound(10_000L, List.of()));

        var response = service.searchDecisionLogs(
            CONTEXT,
            GuardrailDecisionLogFilters.builder().apiIds(Set.of("api-1")).build(),
            new PageableImpl(1, 20)
        );

        assertThat(response.total()).isEqualTo(10_000L);
        assertThat(response.totalIsLowerBound()).isTrue();
    }

    @Test
    void turns_a_failed_search_into_a_technical_error() throws Exception {
        when(metricsRepository.searchGuardrailDecisionLogs(any(), any())).thenThrow(new AnalyticsException("down"));

        assertThatThrownBy(() ->
            service.searchDecisionLogs(
                CONTEXT,
                GuardrailDecisionLogFilters.builder().apiIds(Set.of("api-1")).build(),
                new PageableImpl(1, 20)
            )
        ).isInstanceOf(TechnicalManagementException.class);
    }

    /** A page past the store's result window is the caller's error: a 400, not a 500. */
    @Test
    void turns_a_page_the_store_refuses_into_a_validation_error() throws Exception {
        when(metricsRepository.searchGuardrailDecisionLogs(any(), any())).thenThrow(
            new IllegalArgumentException("Page 600 of 20 goes past the 10000 Guardrail decisions a search serves.")
        );

        assertThatThrownBy(() ->
            service.searchDecisionLogs(
                CONTEXT,
                GuardrailDecisionLogFilters.builder().apiIds(Set.of("api-1")).build(),
                new PageableImpl(600, 20)
            )
        )
            .isInstanceOf(ValidationDomainException.class)
            .hasMessageContaining("Page 600 of 20");
    }

    private static io.gravitee.repository.log.v4.model.guardrail.GuardrailDecisionLog aStoredDecision() {
        return io.gravitee.repository.log.v4.model.guardrail.GuardrailDecisionLog.builder()
            .eventId("evt-1")
            .timestamp(1000L)
            .apiId("api-1")
            .requestId("req-1")
            .guardrailId("guardrail-a")
            .revision("3")
            .checkpoint("response.llm-proxy")
            .outcome("TRANSFORM")
            .enforced("TRANSFORM")
            .transformationType("REDACT")
            .verdict("REDACT")
            .steps(
                List.of(new io.gravitee.repository.log.v4.model.guardrail.GuardrailDecisionLog.Step("Redact PII", "REDACT", "1 passage"))
            )
            .findings(
                List.of(
                    new io.gravitee.repository.log.v4.model.guardrail.GuardrailDecisionLog.Finding(
                        "Redact PII",
                        "EMAIL",
                        "$.choices[0].message.content",
                        "TRANSFORM"
                    )
                )
            )
            .durationNanos(9_100_000L)
            .build();
    }

    private static GuardrailDecisionLog theSameDecision() {
        return GuardrailDecisionLog.builder()
            .eventId("evt-1")
            .timestamp(1000L)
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
            .findings(List.of(new GuardrailDecisionLog.Finding("Redact PII", "EMAIL", "$.choices[0].message.content", "TRANSFORM")))
            .durationNanos(9_100_000L)
            .build();
    }
}
