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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

import inmemory.ConnectionLogsCrudServiceInMemory;
import io.gravitee.apim.core.analytics.query_service.AnalyticsQueryService;
import io.gravitee.apim.core.api.crud_service.ApiCrudService;
import io.gravitee.apim.core.api_product.query_service.ApiProductQueryService;
import io.gravitee.apim.core.application.crud_service.ApplicationCrudService;
import io.gravitee.apim.core.gateway.query_service.InstanceQueryService;
import io.gravitee.apim.core.log.crud_service.AggregatedMessageLogCrudService;
import io.gravitee.apim.core.log.crud_service.AuthzDecisionLogsCrudService;
import io.gravitee.apim.core.log.crud_service.GuardrailDecisionLogsCrudService;
import io.gravitee.apim.core.plan.crud_service.PlanCrudService;
import io.gravitee.apim.core.user.domain_service.UserContextLoader;
import io.gravitee.gamma.rest.core.observability.filter.domain_service.EndUserDisplayDomainService;
import io.gravitee.gamma.rest.core.observability.filter.domain_service.ObservabilityFilterValidator;
import io.gravitee.gamma.rest.core.observability.filter.model.ApiType;
import io.gravitee.gamma.rest.core.observability.filter.model.FilterCondition;
import io.gravitee.gamma.rest.core.observability.filter.model.FilterOperator;
import io.gravitee.gamma.rest.core.observability.filter.model.FilterSpec;
import io.gravitee.gamma.rest.core.observability.filter.model.FilterType;
import io.gravitee.gamma.rest.core.observability.filter.model.Signal;
import io.gravitee.gamma.rest.core.observability.filter.model.StaticFilters;
import io.gravitee.gamma.rest.core.observability.filter.port.service_provider.FilterRegistry;
import io.gravitee.gamma.rest.core.observability.logs.domain_service.AccessibleApiScopeDomainService;
import io.gravitee.gamma.rest.core.observability.logs.exception.InvalidLogsExportException;
import io.gravitee.gamma.rest.core.observability.logs.model.ExportLimits;
import io.gravitee.gamma.rest.core.observability.logs.model.LogEntry;
import io.gravitee.gamma.rest.core.observability.logs.port.service_provider.ObservabilityLogsDataPort.AccessibleApi;
import io.gravitee.gamma.rest.infra.adapter.AdditionalMetricGrammarPortAdapter;
import io.gravitee.gamma.rest.infra.adapter.EntrypointScopeProviderAdapter;
import io.gravitee.gamma.rest.infra.adapter.ObservabilityLogsDataPortAdapter;
import io.gravitee.rest.api.model.v4.log.connection.BaseConnectionLog;
import java.time.Instant;
import java.util.List;
import java.util.OptionalLong;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * The export mode of the logs search, through the real use case and data port adapter on an in-memory log store that
 * cuts pages as the Elasticsearch adapter does.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class SearchObservabilityLogsExportModeTest {

    private static final String ORG_ID = "org-1";
    private static final String ENV_ID = "env-1";
    private static final String API_ID = "api-1";
    private static final Instant FROM = Instant.parse("2026-06-10T00:00:00Z");
    private static final Instant TO = Instant.parse("2026-06-11T00:00:00Z");
    private static final ExportLimits DEFAULT_LIMITS = new ExportLimits(10_000, 1_000, 10_000);

    private final ConnectionLogsCrudServiceInMemory connectionLogs = new ConnectionLogsCrudServiceInMemory();
    private final FilterRegistry filterRegistry = mock(FilterRegistry.class);
    private ObservabilityLogsDataPortAdapter logsDataPort;

    @BeforeEach
    void setUp() {
        logsDataPort = spy(
            new ObservabilityLogsDataPortAdapter(
                mock(AggregatedMessageLogCrudService.class),
                connectionLogs,
                mock(AuthzDecisionLogsCrudService.class),
                mock(GuardrailDecisionLogsCrudService.class),
                mock(AnalyticsQueryService.class),
                mock(UserContextLoader.class),
                mock(PlanCrudService.class),
                mock(ApplicationCrudService.class),
                mock(InstanceQueryService.class),
                mock(ApiProductQueryService.class),
                mock(ApiCrudService.class),
                new AdditionalMetricGrammarPortAdapter(),
                organizationId -> false
            )
        );
        lenient()
            .doReturn(List.of(new AccessibleApi(API_ID, "API 1", ApiType.HTTP_PROXY)))
            .when(logsDataPort)
            .loadAccessibleApis(ORG_ID, ENV_ID);
        lenient()
            .doReturn(
                List.of(
                    StaticFilters.PAYLOAD.toSpec(),
                    StaticFilters.USER.toSpec(),
                    new FilterSpec(
                        "RECORD_TYPE",
                        "Record Type",
                        FilterType.ENUM,
                        List.of(FilterOperator.EQ, FilterOperator.IN),
                        List.of(
                            new FilterSpec.EnumValue("REQUEST", "Request"),
                            new FilterSpec.EnumValue("AUTHZ_DECISION", "Authz decision")
                        ),
                        null,
                        Set.of(Signal.LOGS),
                        ApiType.ALL
                    )
                )
            )
            .when(filterRegistry)
            .getFilters(any(), any());
    }

    private SearchObservabilityLogsUseCase useCase(ExportLimits limits, boolean displaysEndUser) {
        return new SearchObservabilityLogsUseCase(
            logsDataPort,
            new ObservabilityFilterValidator(filterRegistry),
            new AccessibleApiScopeDomainService(),
            new EntrypointScopeProviderAdapter(),
            new EndUserDisplayDomainService(organizationId -> displaysEndUser),
            () -> limits
        );
    }

    private static SearchObservabilityLogsUseCase.Input exportPage(int page, Integer perPage, FilterCondition... filters) {
        return new SearchObservabilityLogsUseCase.Input(ORG_ID, ENV_ID, List.of(filters), FROM, TO, page, perPage, true);
    }

    private static SearchObservabilityLogsUseCase.Input searchPage(int page, int perPage) {
        return new SearchObservabilityLogsUseCase.Input(ORG_ID, ENV_ID, List.of(), FROM, TO, page, perPage);
    }

    /** One request per second from the start of the range, the newest last, each with an end user. */
    private void givenMatchingRequests(int count) {
        connectionLogs.initWithConnectionLogs(
            IntStream.range(0, count)
                .mapToObj(i ->
                    BaseConnectionLog.builder()
                        .apiId(API_ID)
                        .requestId("req-" + i)
                        .timestamp(FROM.plusSeconds(i).toString())
                        .entrypointId("http-proxy")
                        .user("end-user-" + i)
                        .build()
                )
                .map(BaseConnectionLog.class::cast)
                .toList()
        );
    }

    private static List<String> requestIds(SearchObservabilityLogsUseCase.Output output) {
        return output.data().data().stream().map(LogEntry::requestId).toList();
    }

    @Nested
    class Pages {

        @Test
        void should_serve_ten_thousand_rows_in_ten_pages_over_ten_thousand_and_one_matches() {
            givenMatchingRequests(10_001);
            var useCase = useCase(DEFAULT_LIMITS, false);

            var pages = IntStream.rangeClosed(1, 10)
                .mapToObj(page -> useCase.execute(exportPage(page, 1_000)))
                .toList();

            assertThat(pages).allSatisfy(page -> assertThat(page.data().data()).hasSize(1_000));
            var exported = pages
                .stream()
                .flatMap(page -> requestIds(page).stream())
                .toList();
            assertThat(exported).hasSize(10_000).doesNotHaveDuplicates().startsWith("req-10000").endsWith("req-1");
        }

        @Test
        void should_refuse_the_eleventh_page_of_a_thousand_rows_before_reading_the_logs() {
            givenMatchingRequests(10_001);

            assertThatThrownBy(() -> useCase(DEFAULT_LIMITS, false).execute(exportPage(11, 1_000)))
                .isInstanceOf(InvalidLogsExportException.class)
                .extracting("technicalCode")
                .isEqualTo("observability.export.past_cap");
            verify(logsDataPort, never()).loadAccessibleApis(any(), any());
            verify(logsDataPort, never()).searchLogs(any(), any(), any());
        }

        @Test
        void should_refuse_the_sixth_page_of_a_thousand_rows_when_an_export_holds_five_thousand() {
            givenMatchingRequests(10_001);
            var useCase = useCase(new ExportLimits(5_000, 1_000, 10_000), false);

            assertThat(useCase.execute(exportPage(5, 1_000)).data().data()).hasSize(1_000);
            assertThatThrownBy(() -> useCase.execute(exportPage(6, 1_000)))
                .extracting("technicalCode")
                .isEqualTo("observability.export.past_cap");
        }

        @Test
        void should_refuse_page_zero_before_reading_the_logs() {
            assertThatThrownBy(() -> useCase(DEFAULT_LIMITS, false).execute(exportPage(0, 1_000)))
                .extracting("technicalCode")
                .isEqualTo("observability.export.invalid_page");
            verify(logsDataPort, never()).loadAccessibleApis(any(), any());
            verify(logsDataPort, never()).searchLogs(any(), any(), any());
        }

        @Test
        void should_refuse_a_page_of_a_thousand_and_one_rows() {
            assertThatThrownBy(() -> useCase(DEFAULT_LIMITS, false).execute(exportPage(1, 1_001)))
                .extracting("technicalCode")
                .isEqualTo("observability.export.page_size_exceeded");
            verify(logsDataPort, never()).searchLogs(any(), any(), any());
        }

        @Test
        void should_cut_the_page_that_runs_past_the_cap() {
            givenMatchingRequests(3_000);

            var lastPage = useCase(new ExportLimits(2_500, 1_000, 10_000), false).execute(exportPage(3, 1_000));

            assertThat(requestIds(lastPage)).hasSize(500).startsWith("req-999").endsWith("req-500");
        }

        @Test
        void should_read_pages_of_the_page_size_when_none_is_asked() {
            givenMatchingRequests(1_500);

            var output = useCase(DEFAULT_LIMITS, false).execute(exportPage(1, null));

            assertThat(output.perPage()).isEqualTo(1_000);
            assertThat(output.data().data()).hasSize(1_000);
        }

        @Test
        void should_serve_the_rows_the_search_serves_for_the_same_page() {
            givenMatchingRequests(250);
            var useCase = useCase(DEFAULT_LIMITS, false);

            assertThat(requestIds(useCase.execute(exportPage(2, 100)))).isEqualTo(requestIds(useCase.execute(searchPage(2, 100))));
        }
    }

    @Nested
    class Count {

        @Test
        void should_not_count_the_matches_of_an_export_page() {
            givenMatchingRequests(1_500);

            var output = useCase(DEFAULT_LIMITS, false).execute(exportPage(1, 1_000));

            assertThat(output.data().totalCount()).isEmpty();
            assertThat(output.capReached()).isEmpty();
        }

        @Test
        void should_leave_an_export_page_uncounted_when_no_api_is_in_scope() {
            doReturn(List.of()).when(logsDataPort).loadAccessibleApis(ORG_ID, ENV_ID);

            var output = useCase(DEFAULT_LIMITS, false).execute(exportPage(1, 1_000));

            assertThat(output.data().data()).isEmpty();
            assertThat(output.data().totalCount()).isEmpty();
            assertThat(output.exportLimits()).isEqualTo(DEFAULT_LIMITS);
        }

        @Test
        void should_tell_a_search_whether_its_matches_fill_an_export_past_ten_thousand_rows() {
            var limits = new ExportLimits(20_000, 1_000, 20_000);
            givenMatchingRequests(15_000);

            var below = useCase(limits, false).execute(searchPage(1, 20));
            givenMatchingRequests(20_000);
            var reached = useCase(limits, false).execute(searchPage(1, 20));

            assertThat(below.data().totalCount()).isEqualTo(OptionalLong.of(15_000));
            assertThat(below.capReached()).contains(false);
            assertThat(reached.capReached()).contains(true);
            assertThat(reached.exportLimits().cap()).isEqualTo(20_000);
        }
    }

    @Nested
    class Refused {

        @Test
        void should_refuse_to_export_decision_records() {
            var filter = new FilterCondition("RECORD_TYPE", FilterOperator.EQ, List.of("AUTHZ_DECISION"));

            assertThatThrownBy(() -> useCase(DEFAULT_LIMITS, false).execute(exportPage(1, 1_000, filter)))
                .isInstanceOf(InvalidLogsExportException.class)
                .hasMessage("Export mode reads request logs only, not RECORD_TYPE=AUTHZ_DECISION")
                .extracting("technicalCode")
                .isEqualTo("observability.export.request_logs_only");
            verify(logsDataPort, never()).searchLogs(any(), any(), any());
        }

        @Test
        void should_refuse_to_export_a_payload_match() {
            var filter = new FilterCondition("PAYLOAD", FilterOperator.CONTAINS, List.of("needle"));

            assertThatThrownBy(() -> useCase(DEFAULT_LIMITS, false).execute(exportPage(1, 1_000, filter)))
                .isInstanceOf(InvalidLogsExportException.class)
                .extracting("technicalCode")
                .isEqualTo("observability.export.payload_not_supported");
            verify(logsDataPort, never()).searchLogs(any(), any(), any());
        }
    }

    @Nested
    class EndUser {

        @Test
        void should_export_no_end_user_while_the_organization_does_not_display_it() {
            givenMatchingRequests(5);

            var output = useCase(DEFAULT_LIMITS, false).execute(exportPage(1, 1_000));

            assertThat(output.endUserDisplayed()).isFalse();
            assertThat(output.data().data())
                .hasSize(5)
                .allSatisfy(entry -> assertThat(entry.user()).isNull());
        }

        @Test
        void should_export_the_end_user_once_the_organization_displays_it() {
            givenMatchingRequests(5);

            var output = useCase(DEFAULT_LIMITS, true).execute(exportPage(1, 1_000));

            assertThat(output.endUserDisplayed()).isTrue();
            assertThat(output.data().data())
                .extracting(LogEntry::user)
                .containsExactly("end-user-4", "end-user-3", "end-user-2", "end-user-1", "end-user-0");
        }
    }
}
