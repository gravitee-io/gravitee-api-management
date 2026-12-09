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
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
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
import io.gravitee.gamma.rest.core.observability.analytics.model.DataKind;
import io.gravitee.gamma.rest.core.observability.analytics.port.service_provider.ObservabilityAnalyticsDataPort;
import io.gravitee.gamma.rest.core.observability.capabilities.domain_service.LogsReadDomainService;
import io.gravitee.gamma.rest.core.observability.capabilities.port.service_provider.DashboardPermissionPort;
import io.gravitee.gamma.rest.core.observability.capabilities.use_case.GetObservabilityCapabilitiesUseCase;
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
import io.gravitee.gamma.rest.core.observability.logs.exception.LogsExportForbiddenException;
import io.gravitee.gamma.rest.core.observability.logs.model.ExportLimits;
import io.gravitee.gamma.rest.core.observability.logs.model.LogEntry;
import io.gravitee.gamma.rest.core.observability.logs.model.LogsSearchQuery;
import io.gravitee.gamma.rest.core.observability.logs.port.service_provider.ObservabilityLogsDataPort.AccessibleApi;
import io.gravitee.gamma.rest.infra.adapter.AdditionalMetricGrammarPortAdapter;
import io.gravitee.gamma.rest.infra.adapter.EntrypointScopeProviderAdapter;
import io.gravitee.gamma.rest.infra.adapter.ObservabilityLogsDataPortAdapter;
import io.gravitee.rest.api.model.v4.log.connection.BaseConnectionLog;
import io.gravitee.rest.api.model.v4.log.connection.ConnectionLogDetail;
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
import org.mockito.ArgumentCaptor;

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
    /** Narrows the scope of a caller who reads logs to no API: the readable APIs open the gate, the filter empties the page. */
    private static final FilterCondition AN_UNREADABLE_API = new FilterCondition("API", FilterOperator.IN, List.of("api-unreadable"));

    private final ConnectionLogsCrudServiceInMemory connectionLogs = new ConnectionLogsCrudServiceInMemory();
    private final FilterRegistry filterRegistry = mock(FilterRegistry.class);
    private final ObservabilityAnalyticsDataPort analyticsDataPort = mock(ObservabilityAnalyticsDataPort.class);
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
            .when(analyticsDataPort.loadAccessibleApis(ORG_ID, ENV_ID, DataKind.PER_REQUEST))
            .thenReturn(List.of(new AccessibleApi(API_ID, "API 1", ApiType.HTTP_PROXY)));
        lenient()
            .doReturn(
                List.of(
                    StaticFilters.PAYLOAD.toSpec(),
                    StaticFilters.USER.toSpec(),
                    StaticFilters.API.toSpec(),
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
            () -> limits,
            new LogsReadDomainService(analyticsDataPort)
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
            var output = useCase(DEFAULT_LIMITS, false).execute(exportPage(1, 1_000, AN_UNREADABLE_API));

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
    }

    @Nested
    class Payload {

        /** Every other request carries the needle in its response body, the newest last. */
        private void givenRequestsWithEveryOtherBodyMatching(int count) {
            givenMatchingRequests(count);
            connectionLogs.initWithConnectionLogDetails(
                IntStream.range(0, count)
                    .filter(i -> i % 2 == 0)
                    .mapToObj(i ->
                        ConnectionLogDetail.builder()
                            .apiId(API_ID)
                            .requestId("req-" + i)
                            .timestamp(FROM.plusSeconds(i).toString())
                            .entrypointResponse(ConnectionLogDetail.Response.builder().body("needle " + i).build())
                            .build()
                    )
                    .map(ConnectionLogDetail.class::cast)
                    .toList()
            );
        }

        @Test
        void should_export_the_payload_matches_in_full_pages_newest_first() {
            givenRequestsWithEveryOtherBodyMatching(3_000);
            var payload = new FilterCondition("PAYLOAD", FilterOperator.CONTAINS, List.of("needle"));
            var useCase = useCase(DEFAULT_LIMITS, false);

            var first = useCase.execute(exportPage(1, 1_000, payload));
            var second = useCase.execute(exportPage(2, 1_000, payload));

            assertThat(requestIds(first)).hasSize(1_000).startsWith("req-2998").endsWith("req-1000");
            assertThat(requestIds(second)).hasSize(500).startsWith("req-998").endsWith("req-0");
            assertThat(first.data().totalCount()).isEmpty();
        }

        @Test
        void should_flag_an_export_page_whose_body_search_left_older_matches_out() {
            givenRequestsWithEveryOtherBodyMatching(30);
            var payload = new FilterCondition("PAYLOAD", FilterOperator.CONTAINS, List.of("needle"));

            var whole = useCase(DEFAULT_LIMITS, false).execute(exportPage(1, 1_000, payload));
            connectionLogs.withBodyMatchLimit(10);
            var cut = useCase(DEFAULT_LIMITS, false).execute(exportPage(1, 1_000, payload));

            assertThat(requestIds(whole)).hasSize(15);
            assertThat(whole.data().totalCountIsLowerBound()).isFalse();
            assertThat(requestIds(cut)).hasSize(10).startsWith("req-28").endsWith("req-10");
            assertThat(cut.data().totalCountIsLowerBound()).isTrue();
            assertThat(cut.data().totalCount()).isEmpty();
        }

        @Test
        void should_count_a_search_that_reached_only_the_newest_body_matches_as_a_lower_bound() {
            givenRequestsWithEveryOtherBodyMatching(30);
            var payload = new FilterCondition("PAYLOAD", FilterOperator.CONTAINS, List.of("needle"));
            var search = new SearchObservabilityLogsUseCase.Input(ORG_ID, ENV_ID, List.of(payload), FROM, TO, 1, 5);

            var exact = useCase(DEFAULT_LIMITS, false).execute(search);
            connectionLogs.withBodyMatchLimit(10);
            var cut = useCase(DEFAULT_LIMITS, false).execute(search);

            assertThat(exact.data().totalCount()).hasValue(15);
            assertThat(exact.data().totalCountIsLowerBound()).isFalse();
            assertThat(cut.data().totalCount()).hasValue(10);
            assertThat(cut.data().totalCountIsLowerBound()).isTrue();
            assertThat(requestIds(cut)).containsExactly("req-28", "req-26", "req-24", "req-22", "req-20");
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

    /**
     * Sam, 2026-12-09: an export page is gated on the {@code logsRead} capability, through the one rule both share, then
     * narrowed to the readable APIs. The capability is off when no API of the environment opens its requests to the
     * caller, an organization admin on an environment with no API included.
     */
    @Nested
    class Access {

        private void givenTheLogsCapabilityIs(boolean on) {
            doReturn(on ? List.of(new AccessibleApi(API_ID, "API 1", ApiType.HTTP_PROXY)) : List.of())
                .when(analyticsDataPort)
                .loadAccessibleApis(ORG_ID, ENV_ID, DataKind.PER_REQUEST);
        }

        private boolean logsCapability() {
            var capabilities = new GetObservabilityCapabilitiesUseCase(
                analyticsDataPort,
                mock(DashboardPermissionPort.class),
                new LogsReadDomainService(analyticsDataPort)
            );
            return capabilities.execute(new GetObservabilityCapabilitiesUseCase.Input(ORG_ID, ENV_ID)).capabilities().logsRead();
        }

        /** Neither the end-user setting nor the export limits may be read before the refusal. */
        private SearchObservabilityLogsUseCase useCaseReadingNoSettingFirst() {
            return new SearchObservabilityLogsUseCase(
                logsDataPort,
                new ObservabilityFilterValidator(filterRegistry),
                new AccessibleApiScopeDomainService(),
                new EntrypointScopeProviderAdapter(),
                new EndUserDisplayDomainService(organizationId -> {
                    throw new AssertionError("the end-user setting was read before the refusal");
                }),
                () -> {
                    throw new AssertionError("the export limits were read before the refusal");
                },
                new LogsReadDomainService(analyticsDataPort)
            );
        }

        @Test
        void should_refuse_an_export_page_when_the_logs_capability_is_off() {
            // Given
            givenTheLogsCapabilityIs(false);
            givenMatchingRequests(3);

            // When
            var refusal = catchThrowable(() -> useCaseReadingNoSettingFirst().execute(exportPage(1, 1_000)));

            // Then
            assertThat(logsCapability()).isFalse();
            assertThat(refusal)
                .isInstanceOf(LogsExportForbiddenException.class)
                .hasMessage("Export mode needs read access to the logs of at least one API of this environment")
                .extracting("technicalCode")
                .isEqualTo("observability.export.no_log_access");
            verify(logsDataPort, never()).loadAccessibleApis(any(), any());
            verify(logsDataPort, never()).searchLogs(any(), any(), any());
        }

        @Test
        void should_serve_an_export_page_matching_nothing_when_the_logs_capability_is_on() {
            // Given
            givenTheLogsCapabilityIs(true);
            givenMatchingRequests(0);

            // When
            var output = useCase(DEFAULT_LIMITS, false).execute(exportPage(1, 1_000));

            // Then
            assertThat(logsCapability()).isTrue();
            assertThat(output.data().data()).isEmpty();
        }

        /** The gate and the scope are two lookups of one rule: what opens the gate is what the page reads. */
        @Test
        void should_read_exactly_the_one_api_that_opens_the_logs_capability() {
            // Given
            givenTheLogsCapabilityIs(true);
            givenMatchingRequests(3);

            // When
            useCase(DEFAULT_LIMITS, false).execute(exportPage(1, 1_000));

            // Then
            assertThat(logsCapability()).isTrue();
            var query = ArgumentCaptor.forClass(LogsSearchQuery.class);
            verify(logsDataPort).searchLogs(eq(ORG_ID), eq(ENV_ID), query.capture());
            assertThat(query.getValue().apiIds()).containsExactly(API_ID);
        }

        /** Each page of an N-page export reads the list once: the gate and the scope share it. */
        @Test
        void should_load_the_readable_apis_once_per_export_page() {
            // Given
            givenTheLogsCapabilityIs(true);
            givenMatchingRequests(3);

            // When
            useCase(DEFAULT_LIMITS, false).execute(exportPage(1, 1_000));

            // Then
            verify(analyticsDataPort, times(1)).loadAccessibleApis(ORG_ID, ENV_ID, DataKind.PER_REQUEST);
            verify(logsDataPort, never()).loadAccessibleApis(any(), any());
        }

        @Test
        void should_still_serve_an_empty_search_page_when_the_logs_capability_is_off() {
            // Given
            givenTheLogsCapabilityIs(false);
            doReturn(List.of()).when(logsDataPort).loadAccessibleApis(ORG_ID, ENV_ID);
            givenMatchingRequests(3);

            // When
            var output = useCase(DEFAULT_LIMITS, false).execute(searchPage(1, 20));

            // Then
            assertThat(output.data().data()).isEmpty();
        }
    }
}
