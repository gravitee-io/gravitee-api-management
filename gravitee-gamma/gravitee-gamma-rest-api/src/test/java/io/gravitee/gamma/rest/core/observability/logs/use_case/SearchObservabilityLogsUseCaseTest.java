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
package io.gravitee.gamma.rest.core.observability.logs.use_case;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.observability.model.AdditionalMetricField;
import io.gravitee.gamma.rest.core.guardrail.GuardrailAuditFixture;
import io.gravitee.gamma.rest.core.observability.analytics.port.service_provider.ObservabilityAnalyticsDataPort;
import io.gravitee.gamma.rest.core.observability.capabilities.domain_service.LogsReadDomainService;
import io.gravitee.gamma.rest.core.observability.exception.InvalidObservabilityQueryException;
import io.gravitee.gamma.rest.core.observability.filter.domain_service.EndUserDisplayDomainService;
import io.gravitee.gamma.rest.core.observability.filter.domain_service.ObservabilityFilterValidator;
import io.gravitee.gamma.rest.core.observability.filter.exception.UnsupportedObservabilityFilterException;
import io.gravitee.gamma.rest.core.observability.filter.model.ApiType;
import io.gravitee.gamma.rest.core.observability.filter.model.ExtensibleFilters;
import io.gravitee.gamma.rest.core.observability.filter.model.FilterCondition;
import io.gravitee.gamma.rest.core.observability.filter.model.FilterOperator;
import io.gravitee.gamma.rest.core.observability.filter.model.FilterSpec;
import io.gravitee.gamma.rest.core.observability.filter.model.FilterType;
import io.gravitee.gamma.rest.core.observability.filter.model.RecordType;
import io.gravitee.gamma.rest.core.observability.filter.model.Signal;
import io.gravitee.gamma.rest.core.observability.filter.model.StaticFilters;
import io.gravitee.gamma.rest.core.observability.filter.port.service_provider.EntrypointScopeProvider;
import io.gravitee.gamma.rest.core.observability.filter.port.service_provider.FilterRegistry;
import io.gravitee.gamma.rest.core.observability.logs.domain_service.AccessibleApiScopeDomainService;
import io.gravitee.gamma.rest.core.observability.logs.domain_service.LogsExportAuditDomainService;
import io.gravitee.gamma.rest.core.observability.logs.model.EntrypointScope;
import io.gravitee.gamma.rest.core.observability.logs.model.ExportLimits;
import io.gravitee.gamma.rest.core.observability.logs.model.LogEntry;
import io.gravitee.gamma.rest.core.observability.logs.model.LogsPage;
import io.gravitee.gamma.rest.core.observability.logs.model.LogsSearchQuery;
import io.gravitee.gamma.rest.core.observability.logs.model.TrafficScope;
import io.gravitee.gamma.rest.core.observability.logs.port.service_provider.ObservabilityLogsDataPort;
import io.gravitee.gamma.rest.core.observability.logs.port.service_provider.ObservabilityLogsDataPort.AccessibleApi;
import io.gravitee.gamma.rest.infra.adapter.EntrypointScopeProviderAdapter;
import io.gravitee.gamma.rest.infra.adapter.SpiFilterRegistry;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class SearchObservabilityLogsUseCaseTest {

    private static final String ORG_ID = "org-1";
    private static final String ENV_ID = "env-1";
    private static final Instant FROM = Instant.parse("2026-06-10T00:00:00Z");
    private static final Instant TO = Instant.parse("2026-06-11T00:00:00Z");

    /** The default limits: 10,000 rows of 1,000 per page, within a 10,000-row result window. */
    private static final ExportLimits DEFAULT_EXPORT_LIMITS = new ExportLimits(10_000, 1_000, 10_000);

    private static final String TIER = "additional-metrics.keyword_fraud-check_tier";
    /** The production specs of additional metric fields, which the mocked registry answers for the names stubbed. */
    private static final FilterRegistry DYNAMIC_SPECS = new SpiFilterRegistry(List.of());

    @Mock
    private ObservabilityLogsDataPort logsDataPort;

    @Mock
    private FilterRegistry filterRegistry;

    private AccessibleApiScopeDomainService accessibleApiScope;

    /** The production provider, watched so a test can say a search never asked it for entrypoints. */
    private final EntrypointScopeProvider entrypointScopeProvider = spy(new EntrypointScopeProviderAdapter());

    private SearchObservabilityLogsUseCase useCase;

    @BeforeEach
    void setUp() {
        accessibleApiScope = new AccessibleApiScopeDomainService();
        var filterValidator = new ObservabilityFilterValidator(filterRegistry);
        useCase = new SearchObservabilityLogsUseCase(
            logsDataPort,
            filterValidator,
            accessibleApiScope,
            entrypointScopeProvider,
            new EndUserDisplayDomainService(organizationId -> false),
            () -> DEFAULT_EXPORT_LIMITS,
            new LogsExportAuditDomainService(new GuardrailAuditFixture().service),
            new LogsReadDomainService(mock(ObservabilityAnalyticsDataPort.class))
        );

        when(filterRegistry.getFilters(any(), any())).thenReturn(
            List.of(
                new FilterSpec(
                    "API",
                    "API",
                    FilterType.KEYWORD,
                    List.of(FilterOperator.EQ, FilterOperator.IN),
                    null,
                    null,
                    Set.of(Signal.LOGS, Signal.ANALYTICS),
                    io.gravitee.gamma.rest.core.observability.filter.model.ApiType.ALL
                ),
                new FilterSpec(
                    "HTTP_STATUS",
                    "Status Code",
                    FilterType.NUMBER,
                    List.of(FilterOperator.EQ, FilterOperator.GTE, FilterOperator.LTE),
                    null,
                    new FilterSpec.Range(100, 599),
                    Set.of(Signal.LOGS, Signal.ANALYTICS),
                    Set.of(io.gravitee.gamma.rest.core.observability.filter.model.ApiType.HTTP_PROXY)
                ),
                new FilterSpec(
                    "API_TYPE",
                    "API Type",
                    FilterType.ENUM,
                    List.of(FilterOperator.EQ, FilterOperator.IN),
                    null,
                    null,
                    Set.of(Signal.LOGS, Signal.ANALYTICS),
                    io.gravitee.gamma.rest.core.observability.filter.model.ApiType.ALL
                ),
                new FilterSpec(
                    "APPLICATION",
                    "Application",
                    FilterType.KEYWORD,
                    List.of(FilterOperator.EQ, FilterOperator.IN),
                    null,
                    null,
                    Set.of(Signal.LOGS, Signal.ANALYTICS),
                    io.gravitee.gamma.rest.core.observability.filter.model.ApiType.ALL
                ),
                new FilterSpec(
                    "GATEWAY",
                    "Gateway",
                    FilterType.KEYWORD,
                    List.of(FilterOperator.EQ, FilterOperator.IN),
                    null,
                    null,
                    Set.of(Signal.ANALYTICS),
                    io.gravitee.gamma.rest.core.observability.filter.model.ApiType.ALL
                ),
                new FilterSpec(
                    "AUTHZ_DECISION",
                    "Decision",
                    FilterType.ENUM,
                    List.of(FilterOperator.EQ, FilterOperator.IN),
                    List.of(
                        new FilterSpec.EnumValue("PERMIT", "Permit"),
                        new FilterSpec.EnumValue("FORBID", "Forbid"),
                        new FilterSpec.EnumValue("NOT_APPLICABLE", "Not applicable")
                    ),
                    null,
                    Set.of(Signal.LOGS),
                    Set.of(io.gravitee.gamma.rest.core.observability.filter.model.ApiType.AUTHZ_DECISION)
                ),
                new FilterSpec(
                    "RECORD_TYPE",
                    "Record Type",
                    FilterType.ENUM,
                    List.of(FilterOperator.EQ, FilterOperator.IN),
                    List.of(
                        new FilterSpec.EnumValue("REQUEST", "Request"),
                        new FilterSpec.EnumValue("AUTHZ_DECISION", "Authz decision"),
                        new FilterSpec.EnumValue("GUARDRAIL_DECISION", "Guardrail decision")
                    ),
                    null,
                    Set.of(Signal.LOGS),
                    io.gravitee.gamma.rest.core.observability.filter.model.ApiType.ALL
                ),
                StaticFilters.AUTHZ_OPERATION.toSpec(),
                StaticFilters.AUTHZ_INDETERMINATE_CAUSE.toSpec(),
                StaticFilters.GUARDRAIL.toSpec(),
                StaticFilters.GUARDRAIL_SEARCH.toSpec(),
                StaticFilters.GUARDRAIL_OUTCOME.toSpec(),
                StaticFilters.URI.toSpec(),
                StaticFilters.USER.toSpec()
            )
        );
    }

    @Nested
    class DecisionRecordType {

        @Test
        void should_name_the_missing_record_type_when_a_decision_filter_reaches_the_request_search() {
            assertThatThrownBy(() ->
                useCase.execute(
                    new SearchObservabilityLogsUseCase.Input(
                        ORG_ID,
                        ENV_ID,
                        List.of(new FilterCondition("AUTHZ_DECISION", FilterOperator.EQ, List.of("FORBID"))),
                        FROM,
                        TO,
                        1,
                        20
                    )
                )
            )
                .isInstanceOf(UnsupportedObservabilityFilterException.class)
                .hasMessageContaining("AUTHZ_DECISION")
                .hasMessageContaining("RECORD_TYPE")
                .extracting("technicalCode")
                .isEqualTo("observability.filter.requires_decision_record_type");

            verifyNoInteractions(logsDataPort);
        }

        @Test
        void should_refuse_a_condition_the_decision_search_cannot_apply() {
            assertThatThrownBy(() ->
                useCase.execute(
                    new SearchObservabilityLogsUseCase.Input(
                        ORG_ID,
                        ENV_ID,
                        List.of(
                            new FilterCondition("RECORD_TYPE", FilterOperator.EQ, List.of("AUTHZ_DECISION")),
                            new FilterCondition("APPLICATION", FilterOperator.EQ, List.of("app-1"))
                        ),
                        FROM,
                        TO,
                        1,
                        20
                    )
                )
            )
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("APPLICATION")
                .hasMessageContaining("AUTHZ_DECISION")
                .extracting("technicalCode")
                .isEqualTo("observability.filter.not_applicable_to_decisions");

            verifyNoInteractions(logsDataPort);
        }

        @Test
        void should_refuse_an_additional_metric_field_naming_it() {
            when(filterRegistry.specFor(TIER)).thenReturn(DYNAMIC_SPECS.specFor(TIER));

            assertThatThrownBy(() ->
                useCase.execute(
                    new SearchObservabilityLogsUseCase.Input(
                        ORG_ID,
                        ENV_ID,
                        List.of(
                            new FilterCondition("RECORD_TYPE", FilterOperator.EQ, List.of("AUTHZ_DECISION")),
                            new FilterCondition(TIER, FilterOperator.EQ, List.of("high"))
                        ),
                        FROM,
                        TO,
                        1,
                        20
                    )
                )
            )
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageStartingWith("Filters [" + TIER + "] do not apply to RECORD_TYPE=AUTHZ_DECISION")
                .extracting("technicalCode")
                .isEqualTo("observability.filter.not_applicable_to_decisions");

            verifyNoInteractions(logsDataPort);
        }

        @Test
        void should_refuse_a_multi_valued_record_type_rather_than_truncating_it() {
            assertThatThrownBy(() ->
                useCase.execute(
                    new SearchObservabilityLogsUseCase.Input(
                        ORG_ID,
                        ENV_ID,
                        List.of(new FilterCondition("RECORD_TYPE", FilterOperator.IN, List.of("REQUEST", "AUTHZ_DECISION"))),
                        FROM,
                        TO,
                        1,
                        20
                    )
                )
            )
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("single value")
                .extracting("technicalCode")
                .isEqualTo("observability.filter.multiple_record_types");

            verifyNoInteractions(logsDataPort);
        }

        @Test
        void should_refuse_a_decision_filter_carrying_no_value_rather_than_returning_everything() {
            assertThatThrownBy(() ->
                useCase.execute(
                    new SearchObservabilityLogsUseCase.Input(
                        ORG_ID,
                        ENV_ID,
                        List.of(
                            new FilterCondition("RECORD_TYPE", FilterOperator.EQ, List.of("AUTHZ_DECISION")),
                            new FilterCondition("AUTHZ_DECISION", FilterOperator.IN, List.of())
                        ),
                        FROM,
                        TO,
                        1,
                        20
                    )
                )
            ).isInstanceOf(UnsupportedObservabilityFilterException.class);

            verifyNoInteractions(logsDataPort);
        }

        @Test
        void should_carry_the_decision_filter_through_to_the_data_port() {
            when(logsDataPort.loadAccessibleApis(ORG_ID, ENV_ID)).thenReturn(
                List.of(new AccessibleApi("api-1", "API One", ApiType.HTTP_PROXY))
            );
            when(logsDataPort.searchLogs(any(), any(), any())).thenReturn(new LogsPage(List.of(), 0));

            useCase.execute(
                new SearchObservabilityLogsUseCase.Input(
                    ORG_ID,
                    ENV_ID,
                    List.of(
                        new FilterCondition("RECORD_TYPE", FilterOperator.EQ, List.of("AUTHZ_DECISION")),
                        new FilterCondition("AUTHZ_DECISION", FilterOperator.IN, List.of("PERMIT", "FORBID"))
                    ),
                    FROM,
                    TO,
                    1,
                    20
                )
            );

            var captor = ArgumentCaptor.forClass(LogsSearchQuery.class);
            verify(logsDataPort).searchLogs(any(), any(), captor.capture());
            assertThat(captor.getValue().conditions()).extracting(FilterCondition::name).containsExactly("AUTHZ_DECISION");
        }

        @Test
        void should_refuse_the_operation_filter_now_that_a_decision_carries_no_operation() {
            assertThatThrownBy(() ->
                useCase.execute(
                    new SearchObservabilityLogsUseCase.Input(
                        ORG_ID,
                        ENV_ID,
                        List.of(
                            new FilterCondition("RECORD_TYPE", FilterOperator.EQ, List.of("AUTHZ_DECISION")),
                            new FilterCondition("AUTHZ_OPERATION", FilterOperator.EQ, List.of("evaluation"))
                        ),
                        FROM,
                        TO,
                        1,
                        20
                    )
                )
            )
                .isInstanceOf(UnsupportedObservabilityFilterException.class)
                .hasMessageContaining("AUTHZ_OPERATION");

            verifyNoInteractions(logsDataPort);
        }

        @Test
        void should_carry_the_indeterminate_cause_filter_through_to_the_data_port() {
            when(logsDataPort.loadAccessibleApis(ORG_ID, ENV_ID)).thenReturn(
                List.of(new AccessibleApi("api-1", "API One", ApiType.HTTP_PROXY))
            );
            when(logsDataPort.searchLogs(any(), any(), any())).thenReturn(new LogsPage(List.of(), 0));

            useCase.execute(
                new SearchObservabilityLogsUseCase.Input(
                    ORG_ID,
                    ENV_ID,
                    List.of(
                        new FilterCondition("RECORD_TYPE", FilterOperator.EQ, List.of("AUTHZ_DECISION")),
                        new FilterCondition("AUTHZ_INDETERMINATE_CAUSE", FilterOperator.IN, List.of("NOT_READY", "TIMEOUT"))
                    ),
                    FROM,
                    TO,
                    1,
                    20
                )
            );

            var captor = ArgumentCaptor.forClass(LogsSearchQuery.class);
            verify(logsDataPort).searchLogs(any(), any(), captor.capture());
            assertThat(captor.getValue().conditions()).extracting(FilterCondition::name).containsExactly("AUTHZ_INDETERMINATE_CAUSE");
        }

        @Test
        void should_accept_api_scope_conditions_alongside_the_record_type() {
            when(logsDataPort.loadAccessibleApis(ORG_ID, ENV_ID)).thenReturn(
                List.of(new AccessibleApi("api-1", "API One", ApiType.HTTP_PROXY))
            );
            when(logsDataPort.searchLogs(any(), any(), any())).thenReturn(new LogsPage(List.of(), 0));

            useCase.execute(
                new SearchObservabilityLogsUseCase.Input(
                    ORG_ID,
                    ENV_ID,
                    List.of(
                        new FilterCondition("RECORD_TYPE", FilterOperator.EQ, List.of("AUTHZ_DECISION")),
                        new FilterCondition("API", FilterOperator.EQ, List.of("api-1"))
                    ),
                    FROM,
                    TO,
                    1,
                    20
                )
            );

            var captor = ArgumentCaptor.forClass(LogsSearchQuery.class);
            verify(logsDataPort).searchLogs(any(), any(), captor.capture());
            assertThat(captor.getValue().recordType()).isEqualTo(RecordType.AUTHZ_DECISION);
            assertThat(captor.getValue().conditions()).isEmpty();
        }
    }

    @Nested
    class GuardrailDecisionRecordType {

        @Test
        void should_search_guardrail_decisions_narrowed_on_the_guardrail() {
            when(logsDataPort.loadAccessibleApis(ORG_ID, ENV_ID)).thenReturn(List.of(new AccessibleApi("api-1", "API One", ApiType.LLM)));
            when(logsDataPort.searchLogs(any(), any(), any())).thenReturn(new LogsPage(List.of(), 0));

            useCase.execute(
                input(
                    new FilterCondition("RECORD_TYPE", FilterOperator.EQ, List.of("GUARDRAIL_DECISION")),
                    new FilterCondition("GUARDRAIL", FilterOperator.IN, List.of("guardrail-a")),
                    new FilterCondition("GUARDRAIL_OUTCOME", FilterOperator.IN, List.of("DENY", "TRANSFORM"))
                )
            );

            var captor = ArgumentCaptor.forClass(LogsSearchQuery.class);
            verify(logsDataPort).searchLogs(any(), any(), captor.capture());
            assertThat(captor.getValue().recordType()).isEqualTo(RecordType.GUARDRAIL_DECISION);
            assertThat(captor.getValue().apiIds()).containsExactly("api-1");
            assertThat(captor.getValue().conditions()).extracting(FilterCondition::name).containsExactly("GUARDRAIL", "GUARDRAIL_OUTCOME");
            // Entrypoints only exist on request documents.
            assertThat(captor.getValue().entrypointScope()).isNull();
        }

        @Test
        void should_carry_the_search_text_to_the_data_port() {
            when(logsDataPort.loadAccessibleApis(ORG_ID, ENV_ID)).thenReturn(List.of(new AccessibleApi("api-1", "API One", ApiType.LLM)));
            when(logsDataPort.searchLogs(any(), any(), any())).thenReturn(new LogsPage(List.of(), 0));

            useCase.execute(
                input(
                    new FilterCondition("RECORD_TYPE", FilterOperator.EQ, List.of("GUARDRAIL_DECISION")),
                    new FilterCondition("GUARDRAIL_SEARCH", FilterOperator.CONTAINS, List.of("aws"))
                )
            );

            var captor = ArgumentCaptor.forClass(LogsSearchQuery.class);
            verify(logsDataPort).searchLogs(any(), any(), captor.capture());
            assertThat(captor.getValue().conditions()).extracting(FilterCondition::name).containsExactly("GUARDRAIL_SEARCH");
            assertThat(captor.getValue().apisById()).containsKey("api-1");
        }

        @Test
        void should_answer_an_empty_page_without_searching_when_the_caller_reads_no_api() {
            when(logsDataPort.loadAccessibleApis(ORG_ID, ENV_ID)).thenReturn(List.of());

            var output = useCase.execute(input(new FilterCondition("RECORD_TYPE", FilterOperator.EQ, List.of("GUARDRAIL_DECISION"))));

            assertThat(output.data().data()).isEmpty();
            assertThat(output.data().totalCount()).hasValue(0);
            verify(logsDataPort, never()).searchLogs(any(), any(), any());
        }

        @Test
        void should_refuse_a_guardrail_filter_on_a_request_search_naming_the_record_type_to_ask_for() {
            assertThatThrownBy(() -> useCase.execute(input(new FilterCondition("GUARDRAIL", FilterOperator.EQ, List.of("guardrail-a")))))
                .isInstanceOf(UnsupportedObservabilityFilterException.class)
                .hasMessageContaining("GUARDRAIL")
                .hasMessageContaining("RECORD_TYPE = GUARDRAIL_DECISION")
                .extracting("technicalCode")
                .isEqualTo("observability.filter.requires_guardrail_decision_record_type");
        }

        @Test
        void should_refuse_a_filter_the_guardrail_decision_search_cannot_apply() {
            assertThatThrownBy(() ->
                useCase.execute(
                    input(
                        new FilterCondition("RECORD_TYPE", FilterOperator.EQ, List.of("GUARDRAIL_DECISION")),
                        new FilterCondition("AUTHZ_DECISION", FilterOperator.EQ, List.of("FORBID"))
                    )
                )
            )
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageStartingWith("Filters [AUTHZ_DECISION] do not apply to RECORD_TYPE=GUARDRAIL_DECISION")
                .hasMessageContaining("Supported: API, API_TYPE, GUARDRAIL, GUARDRAIL_OUTCOME, GUARDRAIL_SEARCH and the time range")
                .extracting("technicalCode")
                .isEqualTo("observability.filter.not_applicable_to_decisions");
        }

        /** The validator refuses any repeated filter, so a second search is never read as nothing. */
        @Test
        void should_refuse_a_second_search_rather_than_read_the_first_one_alone() {
            assertThatThrownBy(() ->
                useCase.execute(
                    input(
                        new FilterCondition("RECORD_TYPE", FilterOperator.EQ, List.of("GUARDRAIL_DECISION")),
                        new FilterCondition("GUARDRAIL_SEARCH", FilterOperator.CONTAINS, List.of("aws")),
                        new FilterCondition("GUARDRAIL_SEARCH", FilterOperator.CONTAINS, List.of("pii"))
                    )
                )
            )
                .isInstanceOf(ValidationDomainException.class)
                .extracting("technicalCode")
                .isEqualTo("observability.filter.repeated");
        }

        @Test
        void should_refuse_a_guardrail_filter_on_an_authorization_decision_search() {
            assertThatThrownBy(() ->
                useCase.execute(
                    input(
                        new FilterCondition("RECORD_TYPE", FilterOperator.EQ, List.of("AUTHZ_DECISION")),
                        new FilterCondition("GUARDRAIL", FilterOperator.EQ, List.of("guardrail-a"))
                    )
                )
            )
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageStartingWith("Filters [GUARDRAIL] do not apply to RECORD_TYPE=AUTHZ_DECISION");
        }

        @Test
        void should_refuse_to_search_both_kinds_of_decision_at_once() {
            assertThatThrownBy(() ->
                useCase.execute(
                    input(new FilterCondition("RECORD_TYPE", FilterOperator.IN, List.of("AUTHZ_DECISION", "GUARDRAIL_DECISION")))
                )
            )
                .isInstanceOf(ValidationDomainException.class)
                .extracting("technicalCode")
                .isEqualTo("observability.filter.multiple_record_types");
        }

        /** Entrypoints only exist on request documents: a Guardrail search narrowed by kind reads no entrypoint scope. */
        @Test
        void should_not_widen_a_guardrail_search_narrowed_by_kind_with_entrypoint_apis() {
            when(logsDataPort.loadAccessibleApis(ORG_ID, ENV_ID)).thenReturn(List.of(new AccessibleApi("api-1", "API One", ApiType.LLM)));
            when(logsDataPort.searchLogs(any(), any(), any())).thenReturn(new LogsPage(List.of(), 0));

            useCase.execute(
                input(
                    new FilterCondition("RECORD_TYPE", FilterOperator.EQ, List.of("GUARDRAIL_DECISION")),
                    new FilterCondition("API_TYPE", FilterOperator.IN, List.of("LLM"))
                )
            );

            verifyNoInteractions(entrypointScopeProvider);
            var captor = ArgumentCaptor.forClass(LogsSearchQuery.class);
            verify(logsDataPort).searchLogs(any(), any(), captor.capture());
            assertThat(captor.getValue().entrypointScope()).isNull();
        }

        @Test
        void should_match_the_search_text_on_the_names_of_the_apis_in_scope_in_any_case() {
            when(logsDataPort.loadAccessibleApis(ORG_ID, ENV_ID)).thenReturn(
                List.of(
                    new AccessibleApi("api-1", "Support Assistant", ApiType.LLM),
                    new AccessibleApi("api-2", "Sales ASSISTANT", ApiType.LLM),
                    new AccessibleApi("api-3", "Billing", ApiType.LLM)
                )
            );
            when(logsDataPort.searchLogs(any(), any(), any())).thenReturn(new LogsPage(List.of(), 0));

            useCase.execute(
                input(
                    new FilterCondition("RECORD_TYPE", FilterOperator.EQ, List.of("GUARDRAIL_DECISION")),
                    new FilterCondition("GUARDRAIL_SEARCH", FilterOperator.CONTAINS, List.of(" assistant "))
                )
            );

            var captor = ArgumentCaptor.forClass(LogsSearchQuery.class);
            verify(logsDataPort).searchLogs(any(), any(), captor.capture());
            assertThat(captor.getValue().textApiIds()).containsExactlyInAnyOrder("api-1", "api-2");
        }

        @Test
        void should_match_no_api_name_without_a_search_text() {
            when(logsDataPort.loadAccessibleApis(ORG_ID, ENV_ID)).thenReturn(List.of(new AccessibleApi("api-1", "API One", ApiType.LLM)));
            when(logsDataPort.searchLogs(any(), any(), any())).thenReturn(new LogsPage(List.of(), 0));

            useCase.execute(input(new FilterCondition("RECORD_TYPE", FilterOperator.EQ, List.of("GUARDRAIL_DECISION"))));

            var captor = ArgumentCaptor.forClass(LogsSearchQuery.class);
            verify(logsDataPort).searchLogs(any(), any(), captor.capture());
            assertThat(captor.getValue().textApiIds()).isEmpty();
        }

        private SearchObservabilityLogsUseCase.Input input(FilterCondition... conditions) {
            return new SearchObservabilityLogsUseCase.Input(ORG_ID, ENV_ID, List.of(conditions), FROM, TO, 1, 20);
        }
    }

    @Nested
    class Scoping {

        @Test
        void should_return_empty_page_when_no_accessible_apis() {
            when(logsDataPort.loadAccessibleApis(ORG_ID, ENV_ID)).thenReturn(List.of());

            var output = useCase.execute(new SearchObservabilityLogsUseCase.Input(ORG_ID, ENV_ID, List.of(), FROM, TO, 1, 20));

            assertThat(output.data()).isEqualTo(LogsPage.EMPTY);
            assertThat(output.page()).isEqualTo(1);
            assertThat(output.perPage()).isEqualTo(20);
            verify(logsDataPort).loadAccessibleApis(ORG_ID, ENV_ID);
        }

        @Test
        void should_filter_accessible_apis_by_supported_api_types() {
            when(logsDataPort.loadAccessibleApis(ORG_ID, ENV_ID)).thenReturn(
                List.of(
                    new AccessibleApi("api-proxy", "Proxy API", ApiType.HTTP_PROXY),
                    new AccessibleApi("api-message", "Message API", ApiType.MESSAGE),
                    new AccessibleApi("api-llm", "LLM API", ApiType.LLM),
                    new AccessibleApi("api-native", "Native API", ApiType.NATIVE),
                    new AccessibleApi("api-edge", "Edge API", ApiType.EDGE)
                )
            );
            when(logsDataPort.searchLogs(eq(ORG_ID), eq(ENV_ID), any())).thenReturn(LogsPage.EMPTY);

            useCase.execute(new SearchObservabilityLogsUseCase.Input(ORG_ID, ENV_ID, List.of(), FROM, TO, 1, 20));

            var captor = ArgumentCaptor.forClass(LogsSearchQuery.class);
            verify(logsDataPort).searchLogs(eq(ORG_ID), eq(ENV_ID), captor.capture());
            assertThat(captor.getValue().apiIds()).containsExactlyInAnyOrder("api-proxy", "api-llm", "api-native", "api-message");
        }

        @Test
        void should_narrow_scope_to_native_api_type() {
            when(logsDataPort.loadAccessibleApis(ORG_ID, ENV_ID)).thenReturn(
                List.of(
                    new AccessibleApi("api-proxy", "Proxy API", ApiType.HTTP_PROXY),
                    new AccessibleApi("api-native", "Native API", ApiType.NATIVE)
                )
            );
            when(logsDataPort.searchLogs(eq(ORG_ID), eq(ENV_ID), any())).thenReturn(LogsPage.EMPTY);

            var filters = List.of(new FilterCondition("API_TYPE", FilterOperator.EQ, List.of("NATIVE")));
            useCase.execute(new SearchObservabilityLogsUseCase.Input(ORG_ID, ENV_ID, filters, FROM, TO, 1, 20));

            var captor = ArgumentCaptor.forClass(LogsSearchQuery.class);
            verify(logsDataPort).searchLogs(eq(ORG_ID), eq(ENV_ID), captor.capture());
            assertThat(captor.getValue().apiIds()).containsExactly("api-native");
        }

        @Test
        void should_intersect_user_api_filter_with_accessible_apis() {
            when(logsDataPort.loadAccessibleApis(ORG_ID, ENV_ID)).thenReturn(
                List.of(new AccessibleApi("api-1", "API 1", ApiType.HTTP_PROXY), new AccessibleApi("api-2", "API 2", ApiType.HTTP_PROXY))
            );
            when(logsDataPort.searchLogs(eq(ORG_ID), eq(ENV_ID), any())).thenReturn(LogsPage.EMPTY);

            var filters = List.of(new FilterCondition("API", FilterOperator.EQ, List.of("api-1")));
            useCase.execute(new SearchObservabilityLogsUseCase.Input(ORG_ID, ENV_ID, filters, FROM, TO, 1, 20));

            var captor = ArgumentCaptor.forClass(LogsSearchQuery.class);
            verify(logsDataPort).searchLogs(eq(ORG_ID), eq(ENV_ID), captor.capture());
            assertThat(captor.getValue().apiIds()).containsExactly("api-1");
        }

        @Test
        void should_return_empty_page_when_user_api_filter_excludes_all_accessible_apis() {
            when(logsDataPort.loadAccessibleApis(ORG_ID, ENV_ID)).thenReturn(
                List.of(new AccessibleApi("api-1", "API 1", ApiType.HTTP_PROXY))
            );

            var filters = List.of(new FilterCondition("API", FilterOperator.EQ, List.of("api-unknown")));
            var output = useCase.execute(new SearchObservabilityLogsUseCase.Input(ORG_ID, ENV_ID, filters, FROM, TO, 1, 20));

            assertThat(output.data()).isEqualTo(LogsPage.EMPTY);
        }

        @Test
        void should_narrow_scope_to_requested_api_type() {
            when(logsDataPort.loadAccessibleApis(ORG_ID, ENV_ID)).thenReturn(
                List.of(
                    new AccessibleApi("api-proxy", "Proxy API", ApiType.HTTP_PROXY),
                    new AccessibleApi("api-llm", "LLM API", ApiType.LLM),
                    new AccessibleApi("api-mcp", "MCP API", ApiType.MCP)
                )
            );
            when(logsDataPort.searchLogs(eq(ORG_ID), eq(ENV_ID), any())).thenReturn(LogsPage.EMPTY);

            var filters = List.of(new FilterCondition("API_TYPE", FilterOperator.EQ, List.of("LLM")));
            useCase.execute(new SearchObservabilityLogsUseCase.Input(ORG_ID, ENV_ID, filters, FROM, TO, 1, 20));

            var captor = ArgumentCaptor.forClass(LogsSearchQuery.class);
            verify(logsDataPort).searchLogs(eq(ORG_ID), eq(ENV_ID), captor.capture());
            assertThat(captor.getValue().apiIds()).containsExactly("api-llm");
        }

        @Test
        void should_narrow_scope_to_multiple_api_types() {
            when(logsDataPort.loadAccessibleApis(ORG_ID, ENV_ID)).thenReturn(
                List.of(
                    new AccessibleApi("api-proxy", "Proxy API", ApiType.HTTP_PROXY),
                    new AccessibleApi("api-llm", "LLM API", ApiType.LLM),
                    new AccessibleApi("api-mcp", "MCP API", ApiType.MCP)
                )
            );
            when(logsDataPort.searchLogs(eq(ORG_ID), eq(ENV_ID), any())).thenReturn(LogsPage.EMPTY);

            // Kinds only the API type decides; MCP, which the mcp entrypoint also adds, is TrafficScopeResolution's.
            var filters = List.of(new FilterCondition("API_TYPE", FilterOperator.IN, List.of("LLM", "HTTP_PROXY")));
            useCase.execute(new SearchObservabilityLogsUseCase.Input(ORG_ID, ENV_ID, filters, FROM, TO, 1, 20));

            var captor = ArgumentCaptor.forClass(LogsSearchQuery.class);
            verify(logsDataPort).searchLogs(eq(ORG_ID), eq(ENV_ID), captor.capture());
            assertThat(captor.getValue().apiIds()).containsExactlyInAnyOrder("api-llm", "api-proxy");
        }

        @Test
        void should_return_empty_page_when_api_type_is_unsupported_for_logs() {
            when(logsDataPort.loadAccessibleApis(ORG_ID, ENV_ID)).thenReturn(
                List.of(
                    new AccessibleApi("api-proxy", "Proxy API", ApiType.HTTP_PROXY),
                    new AccessibleApi("api-edge", "Edge API", ApiType.EDGE)
                )
            );

            var filters = List.of(new FilterCondition("API_TYPE", FilterOperator.EQ, List.of("EDGE")));
            var output = useCase.execute(new SearchObservabilityLogsUseCase.Input(ORG_ID, ENV_ID, filters, FROM, TO, 1, 20));

            assertThat(output.data()).isEqualTo(LogsPage.EMPTY);
        }

        @Test
        void should_serve_message_apis() {
            when(logsDataPort.loadAccessibleApis(ORG_ID, ENV_ID)).thenReturn(
                List.of(
                    new AccessibleApi("api-message", "Message API", ApiType.MESSAGE),
                    new AccessibleApi("api-proxy", "Proxy API", ApiType.HTTP_PROXY)
                )
            );
            when(logsDataPort.searchLogs(eq(ORG_ID), eq(ENV_ID), any())).thenReturn(LogsPage.EMPTY);

            var filters = List.of(new FilterCondition("API_TYPE", FilterOperator.EQ, List.of("MESSAGE")));
            useCase.execute(new SearchObservabilityLogsUseCase.Input(ORG_ID, ENV_ID, filters, FROM, TO, 1, 20));

            var captor = ArgumentCaptor.forClass(LogsSearchQuery.class);
            verify(logsDataPort).searchLogs(eq(ORG_ID), eq(ENV_ID), captor.capture());
            assertThat(captor.getValue().apiIds()).containsExactly("api-message");
        }

        @Test
        void should_not_pass_api_type_condition_to_data_port() {
            when(logsDataPort.loadAccessibleApis(ORG_ID, ENV_ID)).thenReturn(List.of(new AccessibleApi("api-llm", "LLM API", ApiType.LLM)));
            when(logsDataPort.searchLogs(eq(ORG_ID), eq(ENV_ID), any())).thenReturn(LogsPage.EMPTY);

            var filters = List.of(new FilterCondition("API_TYPE", FilterOperator.EQ, List.of("LLM")));
            useCase.execute(new SearchObservabilityLogsUseCase.Input(ORG_ID, ENV_ID, filters, FROM, TO, 1, 20));

            var captor = ArgumentCaptor.forClass(LogsSearchQuery.class);
            verify(logsDataPort).searchLogs(eq(ORG_ID), eq(ENV_ID), captor.capture());
            assertThat(captor.getValue().conditions()).noneMatch(c -> "API_TYPE".equals(c.name()));
        }
    }

    @Nested
    class FilterValidation {

        @Test
        void should_reject_unknown_filter_name() {
            var filters = List.of(new FilterCondition("UNKNOWN_FILTER", FilterOperator.EQ, List.of("val")));

            assertThatThrownBy(() ->
                useCase.execute(new SearchObservabilityLogsUseCase.Input(ORG_ID, ENV_ID, filters, FROM, TO, 1, 20))
            ).isInstanceOf(UnsupportedObservabilityFilterException.class);
            verifyNoInteractions(logsDataPort);
        }

        @Test
        void should_reject_filter_whose_signals_exclude_logs() {
            var filters = List.of(new FilterCondition("GATEWAY", FilterOperator.EQ, List.of("gw-1")));

            assertThatThrownBy(() ->
                useCase.execute(new SearchObservabilityLogsUseCase.Input(ORG_ID, ENV_ID, filters, FROM, TO, 1, 20))
            ).isInstanceOf(UnsupportedObservabilityFilterException.class);
            verifyNoInteractions(logsDataPort);
        }

        @Test
        void should_reject_operator_not_advertised_by_the_catalog() {
            var filters = List.of(new FilterCondition("HTTP_STATUS", FilterOperator.CONTAINS, List.of("200")));

            assertThatThrownBy(() ->
                useCase.execute(new SearchObservabilityLogsUseCase.Input(ORG_ID, ENV_ID, filters, FROM, TO, 1, 20))
            ).isInstanceOf(UnsupportedObservabilityFilterException.class);
            verifyNoInteractions(logsDataPort);
        }

        @ParameterizedTest
        @EnumSource(value = FilterOperator.class, names = { "STARTS_WITH", "EQ" })
        void should_hand_the_request_uri_to_the_engine_as_starts_with(FilterOperator operator) {
            when(logsDataPort.loadAccessibleApis(ORG_ID, ENV_ID)).thenReturn(
                List.of(new AccessibleApi("api-1", "API 1", ApiType.HTTP_PROXY))
            );
            when(logsDataPort.searchLogs(eq(ORG_ID), eq(ENV_ID), any())).thenReturn(LogsPage.EMPTY);

            var filters = List.of(new FilterCondition("URI", operator, List.of("/api")));
            useCase.execute(new SearchObservabilityLogsUseCase.Input(ORG_ID, ENV_ID, filters, FROM, TO, 1, 20));

            var captor = ArgumentCaptor.forClass(LogsSearchQuery.class);
            verify(logsDataPort).searchLogs(any(), any(), captor.capture());
            assertThat(captor.getValue().conditions()).containsExactly(
                new FilterCondition("URI", FilterOperator.STARTS_WITH, List.of("/api"))
            );
        }

        @Test
        void should_hand_an_additional_metric_condition_to_the_engine_as_written() {
            when(filterRegistry.specFor(TIER)).thenReturn(DYNAMIC_SPECS.specFor(TIER));
            when(logsDataPort.loadAccessibleApis(ORG_ID, ENV_ID)).thenReturn(
                List.of(new AccessibleApi("api-1", "API 1", ApiType.HTTP_PROXY))
            );
            when(logsDataPort.searchLogs(eq(ORG_ID), eq(ENV_ID), any())).thenReturn(LogsPage.EMPTY);

            var filters = List.of(new FilterCondition(TIER, FilterOperator.IN, List.of("high", "medium")));
            useCase.execute(new SearchObservabilityLogsUseCase.Input(ORG_ID, ENV_ID, filters, FROM, TO, 1, 20));

            var captor = ArgumentCaptor.forClass(LogsSearchQuery.class);
            verify(logsDataPort).searchLogs(any(), any(), captor.capture());
            assertThat(captor.getValue().conditions()).containsExactly(
                new FilterCondition(TIER, FilterOperator.IN, List.of("high", "medium"))
            );
        }

        @Test
        void should_reject_a_malformed_additional_metric_name_naming_it() {
            var malformed = "additional-metrics.keyword_bad\"name";
            when(filterRegistry.nameRefusal(malformed)).thenReturn(DYNAMIC_SPECS.nameRefusal(malformed));
            var filters = List.of(new FilterCondition(malformed, FilterOperator.EQ, List.of("x")));

            assertThatThrownBy(() -> useCase.execute(new SearchObservabilityLogsUseCase.Input(ORG_ID, ENV_ID, filters, FROM, TO, 1, 20)))
                .hasMessage("Filter '" + malformed + "' is not a valid field name: " + AdditionalMetricField.ADDITIONAL_METRIC_NAME_RULE)
                .extracting("technicalCode")
                .isEqualTo("observability.filter.invalid_name");
            verifyNoInteractions(logsDataPort);
        }

        @Test
        void should_refuse_an_end_user_condition_before_any_data_access_while_the_organization_does_not_display_it() {
            var filters = List.of(new FilterCondition("USER", FilterOperator.IN, List.of("idp-subject-42")));

            assertThatThrownBy(() -> useCase.execute(new SearchObservabilityLogsUseCase.Input(ORG_ID, ENV_ID, filters, FROM, TO, 1, 20)))
                .isInstanceOf(UnsupportedObservabilityFilterException.class)
                .extracting("technicalCode")
                .isEqualTo("observability.filter.end_user_not_displayed");
            verifyNoInteractions(logsDataPort);
        }

        @Test
        void should_hand_an_end_user_condition_to_the_engine_once_the_organization_displays_it() {
            var displaying = new SearchObservabilityLogsUseCase(
                logsDataPort,
                new ObservabilityFilterValidator(filterRegistry),
                accessibleApiScope,
                new EntrypointScopeProviderAdapter(),
                new EndUserDisplayDomainService(ORG_ID::equals),
                () -> DEFAULT_EXPORT_LIMITS,
                new LogsExportAuditDomainService(new GuardrailAuditFixture().service),
                new LogsReadDomainService(mock(ObservabilityAnalyticsDataPort.class))
            );
            when(logsDataPort.loadAccessibleApis(ORG_ID, ENV_ID)).thenReturn(
                List.of(new AccessibleApi("api-1", "API 1", ApiType.HTTP_PROXY))
            );
            when(logsDataPort.searchLogs(eq(ORG_ID), eq(ENV_ID), any())).thenReturn(LogsPage.EMPTY);
            var userCondition = new FilterCondition("USER", FilterOperator.IN, List.of("idp-subject-42"));

            displaying.execute(new SearchObservabilityLogsUseCase.Input(ORG_ID, ENV_ID, List.of(userCondition), FROM, TO, 1, 20));

            var captor = ArgumentCaptor.forClass(LogsSearchQuery.class);
            verify(logsDataPort).searchLogs(any(), any(), captor.capture());
            assertThat(captor.getValue().conditions()).containsExactly(userCondition);
        }

        @Test
        void should_accept_valid_logs_filter() {
            when(logsDataPort.loadAccessibleApis(ORG_ID, ENV_ID)).thenReturn(
                List.of(new AccessibleApi("api-1", "API 1", ApiType.HTTP_PROXY))
            );
            when(logsDataPort.searchLogs(eq(ORG_ID), eq(ENV_ID), any())).thenReturn(LogsPage.EMPTY);

            var filters = List.of(new FilterCondition("HTTP_STATUS", FilterOperator.EQ, List.of("200")));
            var output = useCase.execute(new SearchObservabilityLogsUseCase.Input(ORG_ID, ENV_ID, filters, FROM, TO, 1, 20));

            assertThat(output.data()).isNotNull();
        }
    }

    @Nested
    class TimeRange {

        @Test
        void should_reject_invalid_time_range() {
            var from = Instant.parse("2026-06-11T12:00:00Z");
            var to = Instant.parse("2026-06-10T12:00:00Z");

            assertThatThrownBy(() -> useCase.execute(new SearchObservabilityLogsUseCase.Input(ORG_ID, ENV_ID, List.of(), from, to, 1, 20)))
                .isInstanceOf(InvalidObservabilityQueryException.class)
                .extracting("technicalCode")
                .isEqualTo("observability.query.invalid_time_range");

            verifyNoInteractions(logsDataPort);
        }

        @ParameterizedTest
        @CsvSource(value = { "null, 2026-06-11T00:00:00Z, from", "2026-06-10T00:00:00Z, null, to" }, nullValues = "null")
        void should_reject_a_missing_bound(Instant from, Instant to, String missingBound) {
            assertThatThrownBy(() -> useCase.execute(new SearchObservabilityLogsUseCase.Input(ORG_ID, ENV_ID, List.of(), from, to, 1, 20)))
                .isInstanceOf(InvalidObservabilityQueryException.class)
                .hasMessageContaining("'" + missingBound + "'")
                .extracting("technicalCode")
                .isEqualTo("observability.query.time_range_required");

            verifyNoInteractions(logsDataPort);
        }

        @Test
        void should_pass_time_range_to_port() {
            when(logsDataPort.loadAccessibleApis(ORG_ID, ENV_ID)).thenReturn(
                List.of(new AccessibleApi("api-1", "API 1", ApiType.HTTP_PROXY))
            );
            when(logsDataPort.searchLogs(eq(ORG_ID), eq(ENV_ID), any())).thenReturn(LogsPage.EMPTY);

            var from = Instant.parse("2026-06-10T00:00:00Z");
            var to = Instant.parse("2026-06-11T00:00:00Z");
            useCase.execute(new SearchObservabilityLogsUseCase.Input(ORG_ID, ENV_ID, List.of(), from, to, 1, 20));

            var captor = ArgumentCaptor.forClass(LogsSearchQuery.class);
            verify(logsDataPort).searchLogs(eq(ORG_ID), eq(ENV_ID), captor.capture());
            assertThat(captor.getValue().from()).isEqualTo(from.toEpochMilli());
            assertThat(captor.getValue().to()).isEqualTo(to.toEpochMilli());
        }
    }

    /** AIM: Studio is an MCP API, Orders a PROXY API exposing mcp, Petstore a plain PROXY API. */
    @Nested
    class TrafficScopeResolution {

        private static final List<AccessibleApi> READABLE = List.of(
            new AccessibleApi("studio", "Studio", ApiType.MCP),
            new AccessibleApi("orders", "Orders", ApiType.HTTP_PROXY),
            new AccessibleApi("petstore", "Petstore", ApiType.HTTP_PROXY)
        );

        @BeforeEach
        void readable_apis() {
            when(logsDataPort.loadAccessibleApis(ORG_ID, ENV_ID)).thenReturn(READABLE);
            when(logsDataPort.searchLogs(eq(ORG_ID), eq(ENV_ID), any())).thenReturn(LogsPage.EMPTY);
        }

        @Test
        void should_search_every_readable_api_through_the_calls_an_entrypoint_adds_to_the_module_kinds() {
            var aim = List.of(new FilterCondition("API_TYPE", FilterOperator.IN, List.of("MCP", "LLM", "A2A")));

            useCase.execute(new SearchObservabilityLogsUseCase.Input(ORG_ID, ENV_ID, aim, FROM, TO, 1, 20));

            var query = capturedQuery();
            assertThat(query.apiIds()).containsExactlyInAnyOrder("studio", "orders", "petstore");
            assertThat(query.trafficScope()).isEqualTo(new TrafficScope(Set.of("studio"), Set.of("mcp", "agent-to-agent")));
            assertThat(query.apisById().get("orders").apiType()).as("rows keep the stored type").isEqualTo("HTTP_PROXY");
        }

        /** Decisions carry no entrypoint: a traffic scope there would widen the search to every readable API. */
        @Test
        void should_scope_a_decision_search_by_type_alone_even_when_an_entrypoint_adds_the_kind() {
            var aimDecisions = List.of(
                new FilterCondition("RECORD_TYPE", FilterOperator.EQ, List.of("AUTHZ_DECISION")),
                new FilterCondition("API_TYPE", FilterOperator.IN, List.of("MCP", "LLM", "A2A"))
            );

            useCase.execute(new SearchObservabilityLogsUseCase.Input(ORG_ID, ENV_ID, aimDecisions, FROM, TO, 1, 20));

            var query = capturedQuery();
            assertThat(query.apiIds()).containsExactly("studio");
            assertThat(query.trafficScope()).isNull();
        }

        @Test
        void should_leave_the_search_unchanged_when_no_kind_scope_is_requested() {
            useCase.execute(new SearchObservabilityLogsUseCase.Input(ORG_ID, ENV_ID, List.of(), FROM, TO, 1, 20));

            assertThat(capturedQuery().trafficScope()).isNull();
        }

        @Test
        void should_leave_the_search_unchanged_when_no_entrypoint_adds_the_requested_kinds() {
            var apim = List.of(new FilterCondition("API_TYPE", FilterOperator.EQ, List.of("HTTP_PROXY")));

            useCase.execute(new SearchObservabilityLogsUseCase.Input(ORG_ID, ENV_ID, apim, FROM, TO, 1, 20));

            var query = capturedQuery();
            assertThat(query.apiIds()).containsExactlyInAnyOrder("orders", "petstore");
            assertThat(query.trafficScope()).isNull();
        }

        private LogsSearchQuery capturedQuery() {
            var captor = ArgumentCaptor.forClass(LogsSearchQuery.class);
            verify(logsDataPort).searchLogs(eq(ORG_ID), eq(ENV_ID), captor.capture());
            return captor.getValue();
        }
    }

    @Nested
    class EntrypointScopeResolution {

        @Test
        void should_exclude_only_the_entrypoints_outside_the_logs_scope_when_none_is_requested() {
            when(logsDataPort.loadAccessibleApis(ORG_ID, ENV_ID)).thenReturn(
                List.of(new AccessibleApi("api-1", "API 1", ApiType.HTTP_PROXY))
            );
            when(logsDataPort.searchLogs(eq(ORG_ID), eq(ENV_ID), any())).thenReturn(LogsPage.EMPTY);

            useCase.execute(new SearchObservabilityLogsUseCase.Input(ORG_ID, ENV_ID, List.of(), FROM, TO, 1, 20));

            var query = capturedQuery();
            assertThat(query.entrypointScope().kind()).isEqualTo(EntrypointScope.Kind.EXCLUDING);
            // The logs screen lists connections, so the async entrypoints of a Message API stay in, as do
            // native connections, an unknown entrypoint and a request refused before one was resolved.
            // Only the families that scope themselves and what the signals do not cover are excluded.
            assertThat(query.entrypointScope().ids())
                .containsExactly("edge", "authzen", "tcp-proxy")
                .doesNotContain("sse", "webhook", "websocket", "native-kafka", "http-proxy", "mcp-studio");
            assertThat(query.conditions()).noneMatch(condition -> "ENTRYPOINT".equals(condition.name()));
        }

        @Test
        void should_honour_an_explicit_entrypoint_condition_exactly_and_fold_it_into_the_scope() {
            when(filterRegistry.getFilters(any(), any())).thenReturn(List.of(StaticFilters.ENTRYPOINT.toSpec()));
            when(logsDataPort.loadAccessibleApis(ORG_ID, ENV_ID)).thenReturn(List.of(new AccessibleApi("api-1", "API 1", ApiType.MCP)));
            when(logsDataPort.searchLogs(eq(ORG_ID), eq(ENV_ID), any())).thenReturn(LogsPage.EMPTY);
            var conditions = List.of(new FilterCondition("ENTRYPOINT", FilterOperator.IN, List.of("mcp-studio", "(none)")));

            useCase.execute(new SearchObservabilityLogsUseCase.Input(ORG_ID, ENV_ID, conditions, FROM, TO, 1, 20));

            var query = capturedQuery();
            assertThat(query.entrypointScope()).isEqualTo(EntrypointScope.exactly(List.of("mcp-studio", "(none)")));
            assertThat(query.conditions()).noneMatch(condition -> "ENTRYPOINT".equals(condition.name()));
        }

        @Test
        void should_carry_no_entrypoint_scope_on_a_decision_search_since_decisions_have_no_entrypoint() {
            when(logsDataPort.loadAccessibleApis(ORG_ID, ENV_ID)).thenReturn(List.of(new AccessibleApi("api-1", "API 1", ApiType.AUTHZ)));
            when(logsDataPort.searchLogs(eq(ORG_ID), eq(ENV_ID), any())).thenReturn(LogsPage.EMPTY);
            var conditions = List.of(new FilterCondition("RECORD_TYPE", FilterOperator.EQ, List.of("AUTHZ_DECISION")));

            useCase.execute(new SearchObservabilityLogsUseCase.Input(ORG_ID, ENV_ID, conditions, FROM, TO, 1, 20));

            assertThat(capturedQuery().entrypointScope()).isNull();
        }

        private LogsSearchQuery capturedQuery() {
            var captor = ArgumentCaptor.forClass(LogsSearchQuery.class);
            verify(logsDataPort).searchLogs(eq(ORG_ID), eq(ENV_ID), captor.capture());
            return captor.getValue();
        }
    }

    @Nested
    class PaginationDefaults {

        @Test
        void should_use_default_page_and_perPage_when_zero_or_negative() {
            when(logsDataPort.loadAccessibleApis(ORG_ID, ENV_ID)).thenReturn(
                List.of(new AccessibleApi("api-1", "API 1", ApiType.HTTP_PROXY))
            );
            when(logsDataPort.searchLogs(eq(ORG_ID), eq(ENV_ID), any())).thenReturn(LogsPage.EMPTY);

            var output = useCase.execute(new SearchObservabilityLogsUseCase.Input(ORG_ID, ENV_ID, List.of(), FROM, TO, 0, -1));

            var captor = ArgumentCaptor.forClass(LogsSearchQuery.class);
            verify(logsDataPort).searchLogs(eq(ORG_ID), eq(ENV_ID), captor.capture());
            assertThat(captor.getValue().page()).isEqualTo(1);
            assertThat(captor.getValue().perPage()).isEqualTo(20);
            assertThat(output.page()).isEqualTo(1);
            assertThat(output.perPage()).isEqualTo(20);
        }

        @Test
        void should_use_default_page_and_perPage_when_null() {
            when(logsDataPort.loadAccessibleApis(ORG_ID, ENV_ID)).thenReturn(
                List.of(new AccessibleApi("api-1", "API 1", ApiType.HTTP_PROXY))
            );
            when(logsDataPort.searchLogs(eq(ORG_ID), eq(ENV_ID), any())).thenReturn(LogsPage.EMPTY);

            var output = useCase.execute(new SearchObservabilityLogsUseCase.Input(ORG_ID, ENV_ID, List.of(), FROM, TO, null, null));

            assertThat(output.page()).isEqualTo(1);
            assertThat(output.perPage()).isEqualTo(20);
        }

        @Test
        void should_clamp_perPage_to_max() {
            when(logsDataPort.loadAccessibleApis(ORG_ID, ENV_ID)).thenReturn(
                List.of(new AccessibleApi("api-1", "API 1", ApiType.HTTP_PROXY))
            );
            when(logsDataPort.searchLogs(eq(ORG_ID), eq(ENV_ID), any())).thenReturn(LogsPage.EMPTY);

            var output = useCase.execute(new SearchObservabilityLogsUseCase.Input(ORG_ID, ENV_ID, List.of(), FROM, TO, 1, 500));

            var captor = ArgumentCaptor.forClass(LogsSearchQuery.class);
            verify(logsDataPort).searchLogs(eq(ORG_ID), eq(ENV_ID), captor.capture());
            assertThat(captor.getValue().perPage()).isEqualTo(100);
            assertThat(output.perPage()).isEqualTo(100);
        }
    }
}
