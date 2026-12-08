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
package io.gravitee.apim.core.logs_engine.use_case;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import fixtures.core.model.ApiFixtures;
import fixtures.core.model.AuditInfoFixtures;
import fixtures.repository.ConnectionLogFixtures;
import inmemory.ConnectionLogsCrudServiceInMemory;
import io.gravitee.apim.core.analytics.model.ApiDataKind;
import io.gravitee.apim.core.analytics_engine.domain_service.EndUserDisplaySettingDomainService;
import io.gravitee.apim.core.analytics_engine.exception.InvalidQueryException;
import io.gravitee.apim.core.analytics_engine.model.FilterSpec;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.api_product.model.ApiProduct;
import io.gravitee.apim.core.api_product.query_service.ApiProductQueryService;
import io.gravitee.apim.core.application.crud_service.ApplicationCrudService;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.gateway.model.BaseInstance;
import io.gravitee.apim.core.gateway.query_service.InstanceQueryService;
import io.gravitee.apim.core.log.crud_service.ConnectionLogsCrudService;
import io.gravitee.apim.core.logs_engine.domain_service.LogNamesPostProcessor;
import io.gravitee.apim.core.logs_engine.exception.UnsupportedFilterOperatorException;
import io.gravitee.apim.core.logs_engine.model.ApiLog;
import io.gravitee.apim.core.logs_engine.model.ApiLogDiagnostic;
import io.gravitee.apim.core.logs_engine.model.ArrayFilter;
import io.gravitee.apim.core.logs_engine.model.Filter;
import io.gravitee.apim.core.logs_engine.model.FilterName;
import io.gravitee.apim.core.logs_engine.model.NumericFilter;
import io.gravitee.apim.core.logs_engine.model.Operator;
import io.gravitee.apim.core.logs_engine.model.Pagination;
import io.gravitee.apim.core.logs_engine.model.SearchLogsRequest;
import io.gravitee.apim.core.logs_engine.model.StringFilter;
import io.gravitee.apim.core.logs_engine.model.TimeRange;
import io.gravitee.apim.core.logs_engine.use_case.SearchEnvironmentLogsUseCase.Input;
import io.gravitee.apim.core.parameters.model.ParameterContext;
import io.gravitee.apim.core.parameters.query_service.ParametersQueryService;
import io.gravitee.apim.core.plan.crud_service.PlanCrudService;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.user.domain_service.UserContextLoader;
import io.gravitee.apim.core.user.model.UserContext;
import io.gravitee.apim.infra.domain_service.analytics_engine.definition.AnalyticsDefinitionYAMLQueryService;
import io.gravitee.common.http.HttpMethod;
import io.gravitee.rest.api.model.analytics.Range;
import io.gravitee.rest.api.model.analytics.SearchLogsFilters;
import io.gravitee.rest.api.model.common.Pageable;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.parameters.ParameterReferenceType;
import io.gravitee.rest.api.model.v4.log.connection.BaseConnectionLog;
import io.gravitee.rest.api.model.v4.log.connection.ConnectionDiagnosticModel;
import io.gravitee.rest.api.model.v4.log.connection.ConnectionLogDetail;
import io.gravitee.rest.api.service.common.ExecutionContext;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class SearchEnvironmentLogsUseCaseTest {

    private static final AuditInfo AUDIT_INFO = AuditInfoFixtures.anAuditInfo("org-id", "env-id", "user-id");
    private static final Api API1 = ApiFixtures.aProxyApiV4();
    private static final BaseConnectionLog LOG1 = new ConnectionLogFixtures(
        API1.getId(),
        "1",
        UUID.randomUUID().toString()
    ).aConnectionLog();

    private ConnectionLogsCrudService connectionLogsCrudService;
    private UserContextLoader userContextLoader;
    private LogNamesPostProcessor logNamesPostProcessor;
    private PlanCrudService planCrudService;
    private ApplicationCrudService applicationCrudService;
    private InstanceQueryService instanceQueryService;
    private ApiProductQueryService apiProductQueryService;
    private ParametersQueryService parametersQueryService;
    private SearchEnvironmentLogsUseCase useCase;

    @BeforeEach
    void setUp() {
        connectionLogsCrudService = mock(ConnectionLogsCrudService.class);
        userContextLoader = mock(UserContextLoader.class);
        logNamesPostProcessor = mock(LogNamesPostProcessor.class);
        planCrudService = mock(PlanCrudService.class);
        applicationCrudService = mock(ApplicationCrudService.class);
        instanceQueryService = mock(InstanceQueryService.class);
        apiProductQueryService = mock(ApiProductQueryService.class);
        parametersQueryService = mock(ParametersQueryService.class);
        useCase = new SearchEnvironmentLogsUseCase(
            connectionLogsCrudService,
            userContextLoader,
            logNamesPostProcessor,
            planCrudService,
            applicationCrudService,
            instanceQueryService,
            apiProductQueryService,
            new EndUserDisplaySettingDomainService(parametersQueryService)
        );
    }

    private void givenTheOrganizationDisplaysEndUsers() {
        when(
            parametersQueryService.findAsBoolean(
                Key.LOGGING_USER_DISPLAYED,
                new ParameterContext(null, AUDIT_INFO.organizationId(), ParameterReferenceType.ORGANIZATION)
            )
        ).thenReturn(true);
    }

    @Nested
    class Filters {

        @Test
        void should_build_filters_with_time_range() {
            var timeRange = new TimeRange(
                OffsetDateTime.of(2024, 1, 1, 10, 0, 0, 0, ZoneOffset.UTC),
                OffsetDateTime.of(2024, 1, 1, 11, 0, 0, 0, ZoneOffset.UTC)
            );
            var request = new SearchLogsRequest(timeRange, null, 1, 10);

            var response = when_searching(request);

            var filtersCaptor = ArgumentCaptor.forClass(SearchLogsFilters.class);
            verify(connectionLogsCrudService).searchApiConnectionLogs(any(), filtersCaptor.capture(), any(), any());

            assertThat(filtersCaptor.getValue())
                .extracting(SearchLogsFilters::from, SearchLogsFilters::to)
                .containsExactly(timeRange.from().toInstant().toEpochMilli(), timeRange.to().toInstant().toEpochMilli());

            assertThat(response.response().pagination().totalCount()).isEqualTo(1);
        }

        @Test
        void should_handle_null_filters_and_time_range() {
            var request = new SearchLogsRequest(null, null, 1, 10);

            var response = when_searching(request);

            var filtersCaptor = ArgumentCaptor.forClass(SearchLogsFilters.class);
            verify(connectionLogsCrudService).searchApiConnectionLogs(any(), filtersCaptor.capture(), any(), any());

            assertThat(filtersCaptor.getValue().from()).isNull();
            assertThat(filtersCaptor.getValue().to()).isNull();
            assertThat(filtersCaptor.getValue().apiIds()).containsExactly(API1.getId());

            assertThat(response.response().pagination().totalCount()).isEqualTo(1);
        }

        @Test
        void should_map_basic_string_and_array_filters() {
            var request = new SearchLogsRequest(
                null,
                List.of(
                    new Filter(new StringFilter(FilterName.API, Operator.EQ, API1.getId())),
                    new Filter(new ArrayFilter(FilterName.APPLICATION, Operator.IN, List.of("app-A", "app-B"))),
                    new Filter(new StringFilter(FilterName.ENTRYPOINT, Operator.EQ, "http")),
                    new Filter(new ArrayFilter(FilterName.PLAN, Operator.IN, List.of("premium"))),
                    new Filter(new StringFilter(FilterName.HTTP_STATUS, Operator.EQ, "200"))
                ),
                1,
                10
            );

            var response = when_searching(request);

            var filtersCaptor = ArgumentCaptor.forClass(SearchLogsFilters.class);
            verify(connectionLogsCrudService).searchApiConnectionLogs(any(), filtersCaptor.capture(), any(), any());

            var filters = filtersCaptor.getValue();
            assertThat(filters.apiIds()).containsExactly(API1.getId());
            assertThat(filters.applicationIds()).containsExactlyInAnyOrder("app-A", "app-B");
            assertThat(filters.entrypointIds()).containsExactly("http");
            assertThat(filters.planIds()).containsExactly("premium");
            assertThat(filters.statuses()).containsExactlyInAnyOrder(200);

            assertThat(response.response().pagination().totalCount()).isEqualTo(1);
        }

        @Test
        void should_reject_an_array_filter_with_an_operator_it_does_not_support() {
            // The request schema routes EQ to StringFilter, so only an internal caller can build this.
            var request = new SearchLogsRequest(
                null,
                List.of(new Filter(new ArrayFilter(FilterName.APPLICATION, Operator.EQ, List.of("app-1")))),
                1,
                10
            );

            assertThatThrownBy(() -> useCase.execute(new Input(AUDIT_INFO, request)))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessage("Filter APPLICATION does not support operator EQ.");
        }

        @ParameterizedTest
        @MethodSource("httpMethodFiltersProvider")
        void should_intersect_http_method_filters(List<Filter> filters, io.gravitee.common.http.HttpMethod[] expectedMethods) {
            var request = new SearchLogsRequest(null, filters, 1, 10);

            when_searching(request);

            var filtersCaptor = ArgumentCaptor.forClass(SearchLogsFilters.class);
            verify(connectionLogsCrudService).searchApiConnectionLogs(any(), filtersCaptor.capture(), any(), any());

            assertThat(filtersCaptor.getValue().methods()).containsExactlyInAnyOrder(expectedMethods);
        }

        static Stream<Arguments> httpMethodFiltersProvider() {
            return Stream.of(
                // Intersection: EQ GET && IN [GET, POST] -> GET
                Arguments.of(
                    List.of(
                        new Filter(new StringFilter(FilterName.HTTP_METHOD, Operator.EQ, "GET")),
                        new Filter(new ArrayFilter(FilterName.HTTP_METHOD, Operator.IN, List.of("POST", "GET")))
                    ),
                    new io.gravitee.common.http.HttpMethod[] { io.gravitee.common.http.HttpMethod.GET }
                ),
                // Intersection: IN [GET, POST] && IN [POST, PUT] -> POST
                Arguments.of(
                    List.of(
                        new Filter(new ArrayFilter(FilterName.HTTP_METHOD, Operator.IN, List.of("GET", "POST"))),
                        new Filter(new ArrayFilter(FilterName.HTTP_METHOD, Operator.IN, List.of("POST", "PUT")))
                    ),
                    new io.gravitee.common.http.HttpMethod[] { io.gravitee.common.http.HttpMethod.POST }
                ),
                // Intersection: EQ GET && EQ POST -> EMPTY
                Arguments.of(
                    List.of(
                        new Filter(new StringFilter(FilterName.HTTP_METHOD, Operator.EQ, "GET")),
                        new Filter(new StringFilter(FilterName.HTTP_METHOD, Operator.EQ, "POST"))
                    ),
                    new io.gravitee.common.http.HttpMethod[] {}
                ),
                // Intersection: IN [GET, POST] && EQ PUT -> EMPTY
                Arguments.of(
                    List.of(
                        new Filter(new ArrayFilter(FilterName.HTTP_METHOD, Operator.IN, List.of("GET", "POST"))),
                        new Filter(new StringFilter(FilterName.HTTP_METHOD, Operator.EQ, "PUT"))
                    ),
                    new io.gravitee.common.http.HttpMethod[] {}
                ),
                // No intersection logic needed for single filter
                Arguments.of(
                    List.of(new Filter(new ArrayFilter(FilterName.HTTP_METHOD, Operator.IN, List.of("GET", "POST", "PUT")))),
                    new io.gravitee.common.http.HttpMethod[] {
                        io.gravitee.common.http.HttpMethod.GET,
                        io.gravitee.common.http.HttpMethod.POST,
                        io.gravitee.common.http.HttpMethod.PUT,
                    }
                ),
                // Invalid Method mapping
                Arguments.of(
                    List.of(new Filter(new StringFilter(FilterName.HTTP_METHOD, Operator.EQ, "INVALID_VERB"))),
                    new io.gravitee.common.http.HttpMethod[] { io.gravitee.common.http.HttpMethod.OTHER }
                )
            );
        }

        @ParameterizedTest
        @MethodSource("apiFiltersProvider")
        void should_intersect_api_filters(List<Filter> filters, String[] expectedApiIds) {
            var request = new SearchLogsRequest(null, filters, 1, 10);

            when_searching(request);

            var filtersCaptor = ArgumentCaptor.forClass(SearchLogsFilters.class);
            verify(connectionLogsCrudService).searchApiConnectionLogs(any(), filtersCaptor.capture(), any(), any());

            assertThat(filtersCaptor.getValue().apiIds()).containsExactlyInAnyOrder(expectedApiIds);
        }

        static Stream<Arguments> apiFiltersProvider() {
            return Stream.of(
                Arguments.of(
                    List.of(
                        new Filter(new StringFilter(FilterName.API, Operator.EQ, API1.getId())),
                        new Filter(new ArrayFilter(FilterName.API, Operator.IN, List.of(API1.getId(), "api-2")))
                    ),
                    new String[] { API1.getId() }
                ),
                Arguments.of(
                    List.of(
                        new Filter(new ArrayFilter(FilterName.API, Operator.IN, List.of(API1.getId(), "api-2"))),
                        new Filter(new ArrayFilter(FilterName.API, Operator.IN, List.of(API1.getId(), "api-3")))
                    ),
                    new String[] { API1.getId() }
                ),
                Arguments.of(
                    List.of(new Filter(new ArrayFilter(FilterName.API, Operator.IN, List.of(API1.getId(), "api-2", "api-3")))),
                    new String[] { API1.getId() }
                )
            );
        }

        @ParameterizedTest
        @MethodSource("applicationFiltersProvider")
        void should_intersect_application_filters(List<Filter> filters, String[] expectedAppIds) {
            var request = new SearchLogsRequest(null, filters, 1, 10);

            when_searching(request);

            var filtersCaptor = ArgumentCaptor.forClass(SearchLogsFilters.class);
            verify(connectionLogsCrudService).searchApiConnectionLogs(any(), filtersCaptor.capture(), any(), any());

            assertThat(filtersCaptor.getValue().applicationIds()).containsExactlyInAnyOrder(expectedAppIds);
        }

        static Stream<Arguments> applicationFiltersProvider() {
            return Stream.of(
                Arguments.of(
                    List.of(
                        new Filter(new StringFilter(FilterName.APPLICATION, Operator.EQ, "app-1")),
                        new Filter(new ArrayFilter(FilterName.APPLICATION, Operator.IN, List.of("app-1", "app-2")))
                    ),
                    new String[] { "app-1" }
                ),
                Arguments.of(
                    List.of(
                        new Filter(new ArrayFilter(FilterName.APPLICATION, Operator.IN, List.of("app-1", "app-2"))),
                        new Filter(new ArrayFilter(FilterName.APPLICATION, Operator.IN, List.of("app-2", "app-3")))
                    ),
                    new String[] { "app-2" }
                ),
                Arguments.of(
                    List.of(
                        new Filter(new StringFilter(FilterName.APPLICATION, Operator.EQ, "app-1")),
                        new Filter(new StringFilter(FilterName.APPLICATION, Operator.EQ, "app-2"))
                    ),
                    new String[] {}
                )
            );
        }

        @ParameterizedTest
        @MethodSource("planFiltersProvider")
        void should_intersect_plan_filters(List<Filter> filters, String[] expectedPlanIds) {
            var request = new SearchLogsRequest(null, filters, 1, 10);

            when_searching(request);

            var filtersCaptor = ArgumentCaptor.forClass(SearchLogsFilters.class);
            verify(connectionLogsCrudService).searchApiConnectionLogs(any(), filtersCaptor.capture(), any(), any());

            assertThat(filtersCaptor.getValue().planIds()).containsExactlyInAnyOrder(expectedPlanIds);
        }

        static Stream<Arguments> planFiltersProvider() {
            return Stream.of(
                Arguments.of(
                    List.of(
                        new Filter(new StringFilter(FilterName.PLAN, Operator.EQ, "plan-1")),
                        new Filter(new ArrayFilter(FilterName.PLAN, Operator.IN, List.of("plan-1", "plan-2")))
                    ),
                    new String[] { "plan-1" }
                ),
                Arguments.of(
                    List.of(
                        new Filter(new ArrayFilter(FilterName.PLAN, Operator.IN, List.of("plan-1", "plan-2"))),
                        new Filter(new ArrayFilter(FilterName.PLAN, Operator.IN, List.of("plan-2", "plan-3")))
                    ),
                    new String[] { "plan-2" }
                ),
                Arguments.of(
                    List.of(
                        new Filter(new StringFilter(FilterName.PLAN, Operator.EQ, "plan-1")),
                        new Filter(new StringFilter(FilterName.PLAN, Operator.EQ, "plan-2"))
                    ),
                    new String[] {}
                )
            );
        }

        @ParameterizedTest
        @MethodSource("entrypointFiltersProvider")
        void should_intersect_entrypoint_filters(List<Filter> filters, String[] expectedEntrypointIds) {
            var request = new SearchLogsRequest(null, filters, 1, 10);

            when_searching(request);

            var filtersCaptor = ArgumentCaptor.forClass(SearchLogsFilters.class);
            verify(connectionLogsCrudService).searchApiConnectionLogs(any(), filtersCaptor.capture(), any(), any());

            assertThat(filtersCaptor.getValue().entrypointIds()).containsExactlyInAnyOrder(expectedEntrypointIds);
        }

        static Stream<Arguments> entrypointFiltersProvider() {
            return Stream.of(
                Arguments.of(
                    List.of(
                        new Filter(new StringFilter(FilterName.ENTRYPOINT, Operator.EQ, "entrypoint-1")),
                        new Filter(new ArrayFilter(FilterName.ENTRYPOINT, Operator.IN, List.of("entrypoint-1", "entrypoint-2")))
                    ),
                    new String[] { "entrypoint-1" }
                ),
                Arguments.of(
                    List.of(
                        new Filter(new ArrayFilter(FilterName.ENTRYPOINT, Operator.IN, List.of("entrypoint-1", "entrypoint-2"))),
                        new Filter(new ArrayFilter(FilterName.ENTRYPOINT, Operator.IN, List.of("entrypoint-2", "entrypoint-3")))
                    ),
                    new String[] { "entrypoint-2" }
                ),
                Arguments.of(
                    List.of(
                        new Filter(new StringFilter(FilterName.ENTRYPOINT, Operator.EQ, "entrypoint-1")),
                        new Filter(new StringFilter(FilterName.ENTRYPOINT, Operator.EQ, "entrypoint-2"))
                    ),
                    new String[] {}
                )
            );
        }

        @ParameterizedTest
        @MethodSource("apiProductFiltersProvider")
        void should_intersect_api_product_filters(List<Filter> filters, String[] expectedApiProductIds) {
            var request = new SearchLogsRequest(null, filters, 1, 10);

            when_searching(request);

            var filtersCaptor = ArgumentCaptor.forClass(SearchLogsFilters.class);
            verify(connectionLogsCrudService).searchApiConnectionLogs(any(), filtersCaptor.capture(), any(), any());

            assertThat(filtersCaptor.getValue().apiProductIds()).containsExactlyInAnyOrder(expectedApiProductIds);
        }

        static Stream<Arguments> apiProductFiltersProvider() {
            return Stream.of(
                // EQ intersected with IN: only the common value survives
                Arguments.of(
                    List.of(
                        new Filter(new StringFilter(FilterName.API_PRODUCT, Operator.EQ, "product-1")),
                        new Filter(new ArrayFilter(FilterName.API_PRODUCT, Operator.IN, List.of("product-1", "product-2")))
                    ),
                    new String[] { "product-1" }
                ),
                // Two IN filters: intersection is returned
                Arguments.of(
                    List.of(
                        new Filter(new ArrayFilter(FilterName.API_PRODUCT, Operator.IN, List.of("product-1", "product-2"))),
                        new Filter(new ArrayFilter(FilterName.API_PRODUCT, Operator.IN, List.of("product-2", "product-3")))
                    ),
                    new String[] { "product-2" }
                ),
                // Two conflicting EQ filters: empty result
                Arguments.of(
                    List.of(
                        new Filter(new StringFilter(FilterName.API_PRODUCT, Operator.EQ, "product-1")),
                        new Filter(new StringFilter(FilterName.API_PRODUCT, Operator.EQ, "product-2"))
                    ),
                    new String[] {}
                ),
                // Single IN filter: all values pass through
                Arguments.of(
                    List.of(
                        new Filter(new ArrayFilter(FilterName.API_PRODUCT, Operator.IN, List.of("product-1", "product-2", "product-3")))
                    ),
                    new String[] { "product-1", "product-2", "product-3" }
                )
            );
        }

        @ParameterizedTest
        @MethodSource("tenantFiltersProvider")
        void should_intersect_tenant_filters(List<Filter> filters, String[] expectedTenants) {
            var request = new SearchLogsRequest(null, filters, 1, 10);

            when_searching(request);

            var filtersCaptor = ArgumentCaptor.forClass(SearchLogsFilters.class);
            verify(connectionLogsCrudService).searchApiConnectionLogs(any(), filtersCaptor.capture(), any(), any());

            assertThat(filtersCaptor.getValue().tenants()).containsExactlyInAnyOrder(expectedTenants);
        }

        static Stream<Arguments> tenantFiltersProvider() {
            return Stream.of(
                Arguments.of(
                    List.of(new Filter(new StringFilter(FilterName.TENANT, Operator.EQ, "tenant-1"))),
                    new String[] { "tenant-1" }
                ),
                Arguments.of(
                    List.of(new Filter(new ArrayFilter(FilterName.TENANT, Operator.IN, List.of("tenant-1", "tenant-2")))),
                    new String[] { "tenant-1", "tenant-2" }
                ),
                Arguments.of(
                    List.of(
                        new Filter(new StringFilter(FilterName.TENANT, Operator.EQ, "tenant-1")),
                        new Filter(new ArrayFilter(FilterName.TENANT, Operator.IN, List.of("tenant-1", "tenant-2")))
                    ),
                    new String[] { "tenant-1" }
                ),
                Arguments.of(
                    List.of(
                        new Filter(new StringFilter(FilterName.TENANT, Operator.EQ, "tenant-1")),
                        new Filter(new StringFilter(FilterName.TENANT, Operator.EQ, "tenant-2"))
                    ),
                    new String[] {}
                )
            );
        }

        @Test
        void should_leave_tenants_empty_when_no_tenant_filter_is_sent() {
            when_searching(new SearchLogsRequest(null, List.of(), 1, 10));

            var filtersCaptor = ArgumentCaptor.forClass(SearchLogsFilters.class);
            verify(connectionLogsCrudService).searchApiConnectionLogs(any(), filtersCaptor.capture(), any(), any());

            assertThat(filtersCaptor.getValue().tenants()).isEmpty();
        }

        @ParameterizedTest
        @MethodSource("nativePrincipalFiltersProvider")
        void should_intersect_native_principal_filters(List<Filter> filters, String[] expectedPrincipals) {
            givenTheOrganizationDisplaysEndUsers();
            var request = new SearchLogsRequest(null, filters, 1, 10);

            when_searching(request);

            var filtersCaptor = ArgumentCaptor.forClass(SearchLogsFilters.class);
            verify(connectionLogsCrudService).searchApiConnectionLogs(any(), filtersCaptor.capture(), any(), any());

            assertThat(filtersCaptor.getValue().nativePrincipals()).containsExactlyInAnyOrder(expectedPrincipals);
        }

        static Stream<Arguments> nativePrincipalFiltersProvider() {
            return Stream.of(
                Arguments.of(List.of(), new String[] {}),
                Arguments.of(
                    List.of(new Filter(new StringFilter(FilterName.NATIVE_PRINCIPAL, Operator.EQ, "orders-service"))),
                    new String[] { "orders-service" }
                ),
                Arguments.of(
                    List.of(new Filter(new ArrayFilter(FilterName.NATIVE_PRINCIPAL, Operator.IN, List.of("orders-service", "alice")))),
                    new String[] { "orders-service", "alice" }
                ),
                Arguments.of(
                    List.of(
                        new Filter(new StringFilter(FilterName.NATIVE_PRINCIPAL, Operator.EQ, "orders-service")),
                        new Filter(new ArrayFilter(FilterName.NATIVE_PRINCIPAL, Operator.IN, List.of("orders-service", "alice")))
                    ),
                    new String[] { "orders-service" }
                )
            );
        }

        @ParameterizedTest
        @MethodSource("nativePrincipalFilterProvider")
        void should_refuse_a_native_principal_filter_while_the_organization_does_not_display_end_users(Filter filter) {
            var request = new SearchLogsRequest(null, List.of(filter), 1, 10);

            assertThatThrownBy(() -> when_searching(request))
                .isInstanceOfSatisfying(InvalidQueryException.class, refusal ->
                    assertThat(refusal.getTechnicalCode()).isEqualTo("observability.filter.end_user_not_displayed")
                )
                .hasMessage("Filter 'NATIVE_PRINCIPAL' needs the organization setting 'logging.user.displayed'");
            verifyNoInteractions(connectionLogsCrudService);
        }

        static Stream<Filter> nativePrincipalFilterProvider() {
            return Stream.of(
                new Filter(new StringFilter(FilterName.NATIVE_PRINCIPAL, Operator.EQ, "orders-service")),
                new Filter(new ArrayFilter(FilterName.NATIVE_PRINCIPAL, Operator.IN, List.of("orders-service")))
            );
        }

        @Test
        void should_not_read_the_end_user_setting_without_a_native_principal_filter() {
            var request = new SearchLogsRequest(
                null,
                List.of(new Filter(new StringFilter(FilterName.NATIVE_CLIENT_ID, Operator.EQ, "orders-client"))),
                1,
                10
            );

            when_searching(request);

            verifyNoInteractions(parametersQueryService);
        }

        @ParameterizedTest
        @MethodSource("httpStatusFiltersProvider")
        void should_intersect_http_status_filters(List<Filter> filters, Integer[] expectedStatuses) {
            var request = new SearchLogsRequest(null, filters, 1, 10);

            when_searching(request);

            var filtersCaptor = ArgumentCaptor.forClass(SearchLogsFilters.class);
            verify(connectionLogsCrudService).searchApiConnectionLogs(any(), filtersCaptor.capture(), any(), any());

            assertThat(filtersCaptor.getValue().statuses()).containsExactlyInAnyOrder(expectedStatuses);
        }

        static Stream<Arguments> httpStatusFiltersProvider() {
            return Stream.of(
                Arguments.of(
                    List.of(
                        new Filter(new StringFilter(FilterName.HTTP_STATUS, Operator.EQ, "200")),
                        new Filter(new ArrayFilter(FilterName.HTTP_STATUS, Operator.IN, List.of("200", "201")))
                    ),
                    new Integer[] { 200 }
                ),
                Arguments.of(
                    List.of(
                        new Filter(new ArrayFilter(FilterName.HTTP_STATUS, Operator.IN, List.of("200", "201"))),
                        new Filter(new ArrayFilter(FilterName.HTTP_STATUS, Operator.IN, List.of("201", "204")))
                    ),
                    new Integer[] { 201 }
                ),
                Arguments.of(
                    List.of(
                        new Filter(new StringFilter(FilterName.HTTP_STATUS, Operator.EQ, "200")),
                        new Filter(new StringFilter(FilterName.HTTP_STATUS, Operator.EQ, "400"))
                    ),
                    new Integer[] {}
                )
            );
        }

        @ParameterizedTest
        @MethodSource("mcpMethodFiltersProvider")
        void should_intersect_mcp_method_filters(List<Filter> filters, String[] expectedMcpMethods) {
            var request = new SearchLogsRequest(null, filters, 1, 10);

            when_searching(request);

            var filtersCaptor = ArgumentCaptor.forClass(SearchLogsFilters.class);
            verify(connectionLogsCrudService).searchApiConnectionLogs(any(), filtersCaptor.capture(), any(), any());

            assertThat(filtersCaptor.getValue().mcpMethods()).containsExactlyInAnyOrder(expectedMcpMethods);
        }

        static Stream<Arguments> mcpMethodFiltersProvider() {
            return Stream.of(
                Arguments.of(
                    List.of(
                        new Filter(new StringFilter(FilterName.MCP_METHOD, Operator.EQ, "initialize")),
                        new Filter(new ArrayFilter(FilterName.MCP_METHOD, Operator.IN, List.of("initialize", "tools/list")))
                    ),
                    new String[] { "initialize" }
                ),
                Arguments.of(
                    List.of(
                        new Filter(new ArrayFilter(FilterName.MCP_METHOD, Operator.IN, List.of("initialize", "tools/list"))),
                        new Filter(new ArrayFilter(FilterName.MCP_METHOD, Operator.IN, List.of("tools/list", "resources/read")))
                    ),
                    new String[] { "tools/list" }
                ),
                Arguments.of(
                    List.of(
                        new Filter(new StringFilter(FilterName.MCP_METHOD, Operator.EQ, "initialize")),
                        new Filter(new StringFilter(FilterName.MCP_METHOD, Operator.EQ, "ping"))
                    ),
                    new String[] {}
                ),
                Arguments.of(
                    List.of(new Filter(new ArrayFilter(FilterName.MCP_METHOD, Operator.IN, List.of("initialize", "ping", "tools/list")))),
                    new String[] { "initialize", "ping", "tools/list" }
                )
            );
        }

        @ParameterizedTest
        @MethodSource("transactionIdFiltersProvider")
        void should_intersect_transaction_id_filters(List<Filter> filters, String[] expectedTransactionIds) {
            var request = new SearchLogsRequest(null, filters, 1, 10);

            when_searching(request);

            var filtersCaptor = ArgumentCaptor.forClass(SearchLogsFilters.class);
            verify(connectionLogsCrudService).searchApiConnectionLogs(any(), filtersCaptor.capture(), any(), any());

            assertThat(filtersCaptor.getValue().transactionIds()).containsExactlyInAnyOrder(expectedTransactionIds);
        }

        static Stream<Arguments> transactionIdFiltersProvider() {
            return Stream.of(
                Arguments.of(
                    List.of(
                        new Filter(new StringFilter(FilterName.TRANSACTION_ID, Operator.EQ, "txn-123")),
                        new Filter(new ArrayFilter(FilterName.TRANSACTION_ID, Operator.IN, List.of("txn-123", "txn-456")))
                    ),
                    new String[] { "txn-123" }
                ),
                Arguments.of(
                    List.of(
                        new Filter(new ArrayFilter(FilterName.TRANSACTION_ID, Operator.IN, List.of("txn-123", "txn-456"))),
                        new Filter(new ArrayFilter(FilterName.TRANSACTION_ID, Operator.IN, List.of("txn-456", "txn-789")))
                    ),
                    new String[] { "txn-456" }
                ),
                Arguments.of(
                    List.of(
                        new Filter(new StringFilter(FilterName.TRANSACTION_ID, Operator.EQ, "txn-123")),
                        new Filter(new StringFilter(FilterName.TRANSACTION_ID, Operator.EQ, "txn-456"))
                    ),
                    new String[] {}
                ),
                Arguments.of(
                    List.of(new Filter(new ArrayFilter(FilterName.TRANSACTION_ID, Operator.IN, List.of("txn-123", "txn-456", "txn-789")))),
                    new String[] { "txn-123", "txn-456", "txn-789" }
                )
            );
        }

        @ParameterizedTest
        @MethodSource("requestIdFiltersProvider")
        void should_intersect_request_id_filters(List<Filter> filters, String[] expectedRequestIds) {
            var request = new SearchLogsRequest(null, filters, 1, 10);

            when_searching(request);

            var filtersCaptor = ArgumentCaptor.forClass(SearchLogsFilters.class);
            verify(connectionLogsCrudService).searchApiConnectionLogs(any(), filtersCaptor.capture(), any(), any());

            assertThat(filtersCaptor.getValue().requestIds()).containsExactlyInAnyOrder(expectedRequestIds);
        }

        static Stream<Arguments> requestIdFiltersProvider() {
            return Stream.of(
                Arguments.of(
                    List.of(
                        new Filter(new StringFilter(FilterName.REQUEST_ID, Operator.EQ, "req-123")),
                        new Filter(new ArrayFilter(FilterName.REQUEST_ID, Operator.IN, List.of("req-123", "req-456")))
                    ),
                    new String[] { "req-123" }
                ),
                Arguments.of(
                    List.of(
                        new Filter(new ArrayFilter(FilterName.REQUEST_ID, Operator.IN, List.of("req-123", "req-456"))),
                        new Filter(new ArrayFilter(FilterName.REQUEST_ID, Operator.IN, List.of("req-456", "req-789")))
                    ),
                    new String[] { "req-456" }
                ),
                Arguments.of(
                    List.of(
                        new Filter(new StringFilter(FilterName.REQUEST_ID, Operator.EQ, "req-123")),
                        new Filter(new StringFilter(FilterName.REQUEST_ID, Operator.EQ, "req-456"))
                    ),
                    new String[] {}
                ),
                Arguments.of(
                    List.of(new Filter(new ArrayFilter(FilterName.REQUEST_ID, Operator.IN, List.of("req-123", "req-456", "req-789")))),
                    new String[] { "req-123", "req-456", "req-789" }
                )
            );
        }

        @ParameterizedTest
        @MethodSource("uriFiltersProvider")
        void should_map_uri_filter(List<Filter> filters, String expectedUri) {
            var request = new SearchLogsRequest(null, filters, 1, 10);

            when_searching(request);

            var filtersCaptor = ArgumentCaptor.forClass(SearchLogsFilters.class);
            verify(connectionLogsCrudService).searchApiConnectionLogs(any(), filtersCaptor.capture(), any(), any());

            if (expectedUri == null) {
                assertThat(filtersCaptor.getValue().uri()).isNull();
            } else {
                assertThat(filtersCaptor.getValue().uri()).isEqualTo(expectedUri);
            }
        }

        static Stream<Arguments> uriFiltersProvider() {
            return Stream.of(
                Arguments.of(List.of(new Filter(new StringFilter(FilterName.URI, Operator.STARTS_WITH, "/api/users"))), "/api/users"),
                // EQ is the deprecated alias of STARTS_WITH on URI, kept so links saved since 4.13.0 still resolve.
                Arguments.of(List.of(new Filter(new StringFilter(FilterName.URI, Operator.EQ, "/api/users"))), "/api/users"),
                Arguments.of(
                    List.of(
                        new Filter(new StringFilter(FilterName.URI, Operator.EQ, "/api/users")),
                        new Filter(new StringFilter(FilterName.URI, Operator.EQ, "/api/products"))
                    ),
                    "/api/products" // Last EQ wins
                )
            );
        }

        @Test
        void should_reject_a_path_filter_with_the_in_operator() {
            // The engine holds a single path pattern. This used to return early and leave the search
            // unfiltered, which is the APIM-14817 failure mode.
            when(userContextLoader.loadApis(any(), eq(ApiDataKind.PER_REQUEST))).thenReturn(
                new UserContext(
                    AUDIT_INFO,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of(List.of(API1))
                )
            );
            var request = new SearchLogsRequest(
                null,
                List.of(new Filter(new ArrayFilter(FilterName.URI, Operator.IN, List.of("/api/users", "/api/products")))),
                1,
                10
            );

            assertThatThrownBy(() -> useCase.execute(new Input(AUDIT_INFO, request)))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessage("Filter URI does not support operator IN.");
        }

        @Test
        void should_reject_a_response_time_list() {
            // The engine holds one bound, so keeping the first element of an unordered set would drop the rest
            // and pick a different one between runs. The catalog advertises EQ/GTE/LTE, but the API is reachable
            // without it.
            var request = new SearchLogsRequest(
                null,
                List.of(new Filter(new ArrayFilter(FilterName.RESPONSE_TIME, Operator.IN, List.of("100", "200")))),
                1,
                10
            );

            assertThatThrownBy(() -> useCase.execute(new Input(AUDIT_INFO, request)))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessage("Filter RESPONSE_TIME does not support operator IN.");
        }

        @ParameterizedTest(name = "{0} {1}")
        @MethodSource("unsupportedStringFilterOperators")
        void should_reject_a_string_filter_with_an_operator_it_does_not_support(FilterName name, Operator operator) {
            var request = new SearchLogsRequest(null, List.of(new Filter(new StringFilter(name, operator, "/api"))), 1, 10);

            assertThatThrownBy(() -> useCase.execute(new Input(AUDIT_INFO, request)))
                .isInstanceOf(UnsupportedFilterOperatorException.class)
                .hasMessage("Filter " + name + " does not support operator " + operator + ".");
        }

        static Stream<Arguments> unsupportedStringFilterOperators() {
            return Stream.of(
                Arguments.of(FilterName.URI, Operator.CONTAINS),
                Arguments.of(FilterName.API, Operator.STARTS_WITH),
                Arguments.of(FilterName.API, Operator.CONTAINS),
                Arguments.of(FilterName.API, Operator.IN)
            );
        }

        @Test
        void should_map_payload_contains_filter_to_body_text() {
            var request = new SearchLogsRequest(
                null,
                List.of(new Filter(new StringFilter(FilterName.PAYLOAD, Operator.CONTAINS, "error 500"))),
                1,
                10
            );

            when_searching(request);

            var filtersCaptor = ArgumentCaptor.forClass(SearchLogsFilters.class);
            verify(connectionLogsCrudService).searchApiConnectionLogs(any(), filtersCaptor.capture(), any(), any());

            assertThat(filtersCaptor.getValue().bodyText()).isEqualTo("error 500");
        }

        @Test
        void should_set_body_text_to_null_when_no_payload_filter() {
            var request = new SearchLogsRequest(
                null,
                List.of(new Filter(new StringFilter(FilterName.API, Operator.EQ, API1.getId()))),
                1,
                10
            );

            when_searching(request);

            var filtersCaptor = ArgumentCaptor.forClass(SearchLogsFilters.class);
            verify(connectionLogsCrudService).searchApiConnectionLogs(any(), filtersCaptor.capture(), any(), any());

            assertThat(filtersCaptor.getValue().bodyText()).isNull();
        }

        @Test
        void should_use_last_payload_value_when_multiple_payload_filters() {
            var request = new SearchLogsRequest(
                null,
                List.of(
                    new Filter(new StringFilter(FilterName.PAYLOAD, Operator.CONTAINS, "first")),
                    new Filter(new StringFilter(FilterName.PAYLOAD, Operator.CONTAINS, "second"))
                ),
                1,
                10
            );

            when_searching(request);

            var filtersCaptor = ArgumentCaptor.forClass(SearchLogsFilters.class);
            verify(connectionLogsCrudService).searchApiConnectionLogs(any(), filtersCaptor.capture(), any(), any());

            assertThat(filtersCaptor.getValue().bodyText()).isEqualTo("second");
        }

        @Test
        void should_combine_payload_with_other_filters() {
            var request = new SearchLogsRequest(
                null,
                List.of(
                    new Filter(new StringFilter(FilterName.PAYLOAD, Operator.CONTAINS, "error")),
                    new Filter(new ArrayFilter(FilterName.HTTP_STATUS, Operator.IN, List.of("500", "502"))),
                    new Filter(new StringFilter(FilterName.URI, Operator.EQ, "/api/test"))
                ),
                1,
                10
            );

            when_searching(request);

            var filtersCaptor = ArgumentCaptor.forClass(SearchLogsFilters.class);
            verify(connectionLogsCrudService).searchApiConnectionLogs(any(), filtersCaptor.capture(), any(), any());

            var filters = filtersCaptor.getValue();
            assertThat(filters.bodyText()).isEqualTo("error");
            assertThat(filters.statuses()).containsExactlyInAnyOrder(500, 502);
            assertThat(filters.uri()).isEqualTo("/api/test");
        }

        @Test
        void should_combine_payload_with_other_filters_on_later_pages() {
            var request = new SearchLogsRequest(
                null,
                List.of(
                    new Filter(new StringFilter(FilterName.PAYLOAD, Operator.CONTAINS, "error")),
                    new Filter(new ArrayFilter(FilterName.HTTP_STATUS, Operator.IN, List.of("500", "502")))
                ),
                3,
                5
            );

            when(connectionLogsCrudService.searchApiConnectionLogs(any(), any(), any(), any())).thenReturn(
                new io.gravitee.rest.api.model.v4.log.SearchLogsResponse<>(25, List.of(LOG1))
            );
            when(userContextLoader.loadApis(any(), eq(ApiDataKind.PER_REQUEST))).thenReturn(
                new UserContext(
                    AUDIT_INFO,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of(List.of(API1))
                )
            );
            when(planCrudService.findByIds(any())).thenReturn(List.of());
            when(applicationCrudService.findByIds(any(), any())).thenReturn(List.of());
            when(logNamesPostProcessor.mapLogNames(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));
            when(apiProductQueryService.findByEnvironmentIdAndIdIn(any(), any())).thenReturn(Set.of());

            var output = useCase.execute(new Input(AUDIT_INFO, request));

            var filtersCaptor = ArgumentCaptor.forClass(SearchLogsFilters.class);
            var pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
            verify(connectionLogsCrudService).searchApiConnectionLogs(any(), filtersCaptor.capture(), pageableCaptor.capture(), any());

            assertThat(filtersCaptor.getValue().bodyText()).isEqualTo("error");
            assertThat(filtersCaptor.getValue().statuses()).containsExactlyInAnyOrder(500, 502);
            assertThat(pageableCaptor.getValue().getPageNumber()).isEqualTo(3);
            assertThat(pageableCaptor.getValue().getPageSize()).isEqualTo(5);
            assertThat(output.response().pagination().totalCount()).isEqualTo(25);
        }

        @Test
        void should_reject_blank_payload_value() {
            var request = new SearchLogsRequest(
                null,
                List.of(new Filter(new StringFilter(FilterName.PAYLOAD, Operator.CONTAINS, "   "))),
                1,
                10
            );

            assertThatThrownBy(() -> useCase.execute(new Input(AUDIT_INFO, request)))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("non-blank");
        }

        @Test
        void should_reject_invalid_payload_operator() {
            var request = new SearchLogsRequest(
                null,
                List.of(new Filter(new StringFilter(FilterName.PAYLOAD, Operator.EQ, "error"))),
                1,
                10
            );

            assertThatThrownBy(() -> useCase.execute(new Input(AUDIT_INFO, request)))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("CONTAINS");
        }

        @Test
        void should_map_status_code_group_filter() {
            var request = new SearchLogsRequest(
                null,
                List.of(new Filter(new ArrayFilter(FilterName.HTTP_STATUS_CODE_GROUP, Operator.IN, List.of("4XX", "5XX")))),
                1,
                10
            );

            when_searching(request);

            var filtersCaptor = ArgumentCaptor.forClass(SearchLogsFilters.class);
            verify(connectionLogsCrudService).searchApiConnectionLogs(any(), filtersCaptor.capture(), any(), any());

            assertThat(filtersCaptor.getValue().statusCodeGroups()).containsExactlyInAnyOrder("4XX", "5XX");
        }

        @Test
        void should_normalise_status_code_group_case() {
            var request = new SearchLogsRequest(
                null,
                List.of(new Filter(new StringFilter(FilterName.HTTP_STATUS_CODE_GROUP, Operator.EQ, "5xx"))),
                1,
                10
            );

            when_searching(request);

            var filtersCaptor = ArgumentCaptor.forClass(SearchLogsFilters.class);
            verify(connectionLogsCrudService).searchApiConnectionLogs(any(), filtersCaptor.capture(), any(), any());

            assertThat(filtersCaptor.getValue().statusCodeGroups()).containsExactly("5XX");
        }

        @Test
        void should_reject_unknown_status_code_group() {
            when(userContextLoader.loadApis(any(), eq(ApiDataKind.PER_REQUEST))).thenReturn(
                new UserContext(
                    AUDIT_INFO,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of(List.of(API1))
                )
            );
            // A typo must not silently widen the search back to every status.
            var request = new SearchLogsRequest(
                null,
                List.of(new Filter(new StringFilter(FilterName.HTTP_STATUS_CODE_GROUP, Operator.EQ, "6XX"))),
                1,
                10
            );

            assertThatThrownBy(() -> useCase.execute(new Input(AUDIT_INFO, request)))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("Unknown HTTP status code group '6XX'");
        }

        @Test
        void should_map_http_status_bounds_to_a_status_range() {
            var request = new SearchLogsRequest(
                null,
                List.of(
                    new Filter(new NumericFilter(FilterName.HTTP_STATUS, Operator.GTE, 400)),
                    new Filter(new NumericFilter(FilterName.HTTP_STATUS, Operator.LTE, 499))
                ),
                1,
                10
            );

            when_searching(request);

            var filtersCaptor = ArgumentCaptor.forClass(SearchLogsFilters.class);
            verify(connectionLogsCrudService).searchApiConnectionLogs(any(), filtersCaptor.capture(), any(), any());

            assertThat(filtersCaptor.getValue().statusRanges()).containsExactly(
                SearchLogsFilters.StatusRange.builder().gte(400).lte(499).build()
            );
        }

        @Test
        void should_reject_an_inverted_http_status_range() {
            when(userContextLoader.loadApis(any(), eq(ApiDataKind.PER_REQUEST))).thenReturn(
                new UserContext(
                    AUDIT_INFO,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of(List.of(API1))
                )
            );
            var request = new SearchLogsRequest(
                null,
                List.of(
                    new Filter(new NumericFilter(FilterName.HTTP_STATUS, Operator.GTE, 500)),
                    new Filter(new NumericFilter(FilterName.HTTP_STATUS, Operator.LTE, 400))
                ),
                1,
                10
            );

            assertThatThrownBy(() -> useCase.execute(new Input(AUDIT_INFO, request)))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("Invalid HTTP_STATUS range");
        }

        @ParameterizedTest
        @MethodSource("responseTimeFiltersProvider")
        void should_map_response_time_filters(List<Filter> filters, List<Range> expectedRanges) {
            var request = new SearchLogsRequest(null, filters, 1, 10);

            when_searching(request);

            var filtersCaptor = ArgumentCaptor.forClass(SearchLogsFilters.class);
            verify(connectionLogsCrudService).searchApiConnectionLogs(any(), filtersCaptor.capture(), any(), any());

            assertThat(filtersCaptor.getValue().responseTimeRanges()).isEqualTo(expectedRanges);
        }

        static Stream<Arguments> responseTimeFiltersProvider() {
            return Stream.of(
                // Single GTE filter -> range with from only
                Arguments.of(
                    List.of(new Filter(new NumericFilter(FilterName.RESPONSE_TIME, Operator.GTE, 100))),
                    List.of(new Range(100L, null))
                ),
                // Single LTE filter -> range with to only
                Arguments.of(
                    List.of(new Filter(new NumericFilter(FilterName.RESPONSE_TIME, Operator.LTE, 500))),
                    List.of(new Range(null, 500L))
                ),
                // GTE + LTE -> range with both bounds
                Arguments.of(
                    List.of(
                        new Filter(new NumericFilter(FilterName.RESPONSE_TIME, Operator.GTE, 100)),
                        new Filter(new NumericFilter(FilterName.RESPONSE_TIME, Operator.LTE, 500))
                    ),
                    List.of(new Range(100L, 500L))
                ),
                // Overlapping GTE: GTE 100 then GTE 200 -> last wins (200)
                Arguments.of(
                    List.of(
                        new Filter(new NumericFilter(FilterName.RESPONSE_TIME, Operator.GTE, 100)),
                        new Filter(new NumericFilter(FilterName.RESPONSE_TIME, Operator.GTE, 200))
                    ),
                    List.of(new Range(200L, null))
                ),
                // Overlapping LTE: LTE 500 then LTE 300 -> last wins (300)
                Arguments.of(
                    List.of(
                        new Filter(new NumericFilter(FilterName.RESPONSE_TIME, Operator.LTE, 500)),
                        new Filter(new NumericFilter(FilterName.RESPONSE_TIME, Operator.LTE, 300))
                    ),
                    List.of(new Range(null, 300L))
                ),
                // Overlapping GTE + LTE combined: GTE 100, GTE 200, LTE 500 -> last GTE wins
                Arguments.of(
                    List.of(
                        new Filter(new NumericFilter(FilterName.RESPONSE_TIME, Operator.GTE, 100)),
                        new Filter(new NumericFilter(FilterName.RESPONSE_TIME, Operator.GTE, 200)),
                        new Filter(new NumericFilter(FilterName.RESPONSE_TIME, Operator.LTE, 500))
                    ),
                    List.of(new Range(200L, 500L))
                ),
                // No response time filters -> empty list
                Arguments.of(List.of(new Filter(new StringFilter(FilterName.API, Operator.EQ, API1.getId()))), List.of())
            );
        }

        @Test
        void should_apply_response_time_eq_as_a_single_point_range() {
            // The catalog advertises EQ on response time, and the engine can only bound — so EQ collapses to
            // [v, v]. It used to be dropped silently, which is the APIM-14817 class of bug.
            var request = new SearchLogsRequest(
                null,
                List.of(new Filter(new NumericFilter(FilterName.RESPONSE_TIME, Operator.EQ, 100))),
                1,
                10
            );

            when_searching(request);

            var filtersCaptor = ArgumentCaptor.forClass(SearchLogsFilters.class);
            verify(connectionLogsCrudService).searchApiConnectionLogs(any(), filtersCaptor.capture(), any(), any());

            assertThat(filtersCaptor.getValue().responseTimeRanges()).containsExactly(new Range(100L, 100L));
        }

        @Test
        void should_reject_numeric_filter_with_unsupported_operator() {
            when(userContextLoader.loadApis(any(), eq(ApiDataKind.PER_REQUEST))).thenReturn(
                new UserContext(
                    AUDIT_INFO,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of(List.of(API1))
                )
            );
            var request = new SearchLogsRequest(
                null,
                List.of(new Filter(new NumericFilter(FilterName.RESPONSE_TIME, Operator.IN, 200))),
                1,
                10
            );

            assertThatThrownBy(() -> useCase.execute(new Input(AUDIT_INFO, request)))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessage("Filter RESPONSE_TIME does not support operator IN.");
        }

        @Test
        void should_throw_validation_exception_when_response_time_filter_value_is_null() {
            when(userContextLoader.loadApis(any(), eq(ApiDataKind.PER_REQUEST))).thenReturn(
                new UserContext(
                    AUDIT_INFO,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of(List.of(API1))
                )
            );

            var request = new SearchLogsRequest(
                null,
                List.of(new Filter(new NumericFilter(FilterName.RESPONSE_TIME, Operator.LTE, null))),
                1,
                10
            );

            assertThatThrownBy(() -> useCase.execute(new Input(AUDIT_INFO, request)))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessage("Filter RESPONSE_TIME requires a non-null value");
        }

        @Test
        void should_throw_validation_exception_when_time_range_from_is_after_to() {
            when(userContextLoader.loadApis(any(), eq(ApiDataKind.PER_REQUEST))).thenReturn(
                new UserContext(
                    AUDIT_INFO,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of(List.of(API1))
                )
            );

            var timeRange = new TimeRange(
                OffsetDateTime.of(2024, 1, 2, 10, 0, 0, 0, ZoneOffset.UTC),
                OffsetDateTime.of(2024, 1, 1, 10, 0, 0, 0, ZoneOffset.UTC)
            );
            var request = new SearchLogsRequest(timeRange, null, 1, 10);

            assertThatThrownBy(() -> useCase.execute(new Input(AUDIT_INFO, request)))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessage("Invalid time range: 'from' must be before 'to'.");
        }

        @Test
        void should_allow_time_range_when_from_equals_to() {
            var sameTime = OffsetDateTime.of(2024, 1, 1, 10, 0, 0, 0, ZoneOffset.UTC);
            var timeRange = new TimeRange(sameTime, sameTime);
            var request = new SearchLogsRequest(timeRange, null, 1, 10);

            when_searching(request);

            var filtersCaptor = ArgumentCaptor.forClass(SearchLogsFilters.class);
            verify(connectionLogsCrudService).searchApiConnectionLogs(any(), filtersCaptor.capture(), any(), any());

            assertThat(filtersCaptor.getValue().from()).isEqualTo(sameTime.toInstant().toEpochMilli());
            assertThat(filtersCaptor.getValue().to()).isEqualTo(sameTime.toInstant().toEpochMilli());
        }

        @Test
        void should_throw_validation_exception_when_response_time_gte_is_negative() {
            when(userContextLoader.loadApis(any(), eq(ApiDataKind.PER_REQUEST))).thenReturn(
                new UserContext(
                    AUDIT_INFO,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of(List.of(API1))
                )
            );

            var request = new SearchLogsRequest(
                null,
                List.of(new Filter(new NumericFilter(FilterName.RESPONSE_TIME, Operator.GTE, -1))),
                1,
                10
            );

            assertThatThrownBy(() -> useCase.execute(new Input(AUDIT_INFO, request)))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessage("Filter RESPONSE_TIME does not accept negative values.");
        }

        @Test
        void should_throw_validation_exception_when_response_time_lte_is_negative() {
            when(userContextLoader.loadApis(any(), eq(ApiDataKind.PER_REQUEST))).thenReturn(
                new UserContext(
                    AUDIT_INFO,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of(List.of(API1))
                )
            );

            var request = new SearchLogsRequest(
                null,
                List.of(new Filter(new NumericFilter(FilterName.RESPONSE_TIME, Operator.LTE, -5))),
                1,
                10
            );

            assertThatThrownBy(() -> useCase.execute(new Input(AUDIT_INFO, request)))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessage("Filter RESPONSE_TIME does not accept negative values.");
        }

        @Test
        void should_throw_validation_exception_when_response_time_gte_is_greater_than_lte() {
            when(userContextLoader.loadApis(any(), eq(ApiDataKind.PER_REQUEST))).thenReturn(
                new UserContext(
                    AUDIT_INFO,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of(List.of(API1))
                )
            );

            var request = new SearchLogsRequest(
                null,
                List.of(
                    new Filter(new NumericFilter(FilterName.RESPONSE_TIME, Operator.GTE, 500)),
                    new Filter(new NumericFilter(FilterName.RESPONSE_TIME, Operator.LTE, 100))
                ),
                1,
                10
            );

            assertThatThrownBy(() -> useCase.execute(new Input(AUDIT_INFO, request)))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessage("Invalid RESPONSE_TIME range: 'from' (gte) must not be greater than 'to' (lte).");
        }

        @Test
        void should_allow_response_time_filter_with_zero_value() {
            var request = new SearchLogsRequest(
                null,
                List.of(
                    new Filter(new NumericFilter(FilterName.RESPONSE_TIME, Operator.GTE, 0)),
                    new Filter(new NumericFilter(FilterName.RESPONSE_TIME, Operator.LTE, 0))
                ),
                1,
                10
            );

            when_searching(request);

            var filtersCaptor = ArgumentCaptor.forClass(SearchLogsFilters.class);
            verify(connectionLogsCrudService).searchApiConnectionLogs(any(), filtersCaptor.capture(), any(), any());

            assertThat(filtersCaptor.getValue().responseTimeRanges()).isEqualTo(List.of(new Range(0L, 0L)));
        }

        @ParameterizedTest
        @MethodSource("nonProxyApiProvider")
        void should_exclude_non_proxy_api_ids_from_filters(Api nonProxyApi) {
            when(userContextLoader.loadApis(any(), eq(ApiDataKind.PER_REQUEST))).thenReturn(
                new UserContext(
                    AUDIT_INFO,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of(List.of(API1, nonProxyApi))
                )
            );
            when(connectionLogsCrudService.searchApiConnectionLogs(any(), any(), any(), any())).thenReturn(
                new io.gravitee.rest.api.model.v4.log.SearchLogsResponse<>(1, List.of(LOG1))
            );
            when(planCrudService.findByIds(any())).thenReturn(List.of());
            when(applicationCrudService.findByIds(any(), any())).thenReturn(List.of());
            when(logNamesPostProcessor.mapLogNames(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));

            var request = new SearchLogsRequest(null, null, 1, 10);
            useCase.execute(new Input(AUDIT_INFO, request));

            var filtersCaptor = ArgumentCaptor.forClass(SearchLogsFilters.class);
            verify(connectionLogsCrudService).searchApiConnectionLogs(any(), filtersCaptor.capture(), any(), any());

            assertThat(filtersCaptor.getValue().apiIds()).containsExactly(API1.getId()).doesNotContain(nonProxyApi.getId());
        }

        static Stream<Arguments> nonProxyApiProvider() {
            return Stream.of(
                Arguments.of(ApiFixtures.aMessageApiV4().toBuilder().id("message-api").build()),
                Arguments.of(ApiFixtures.aNativeApi().toBuilder().id("native-api").build())
            );
        }

        @ParameterizedTest
        @MethodSource("proxyLikeApiProvider")
        void should_include_llm_and_mcp_proxy_api_ids_in_filters(Api proxyLikeApi) {
            when(userContextLoader.loadApis(any(), eq(ApiDataKind.PER_REQUEST))).thenReturn(
                new UserContext(
                    AUDIT_INFO,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of(List.of(API1, proxyLikeApi))
                )
            );
            when(connectionLogsCrudService.searchApiConnectionLogs(any(), any(), any(), any())).thenReturn(
                new io.gravitee.rest.api.model.v4.log.SearchLogsResponse<>(1, List.of(LOG1))
            );
            when(planCrudService.findByIds(any())).thenReturn(List.of());
            when(applicationCrudService.findByIds(any(), any())).thenReturn(List.of());
            when(logNamesPostProcessor.mapLogNames(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));

            var request = new SearchLogsRequest(null, null, 1, 10);
            useCase.execute(new Input(AUDIT_INFO, request));

            var filtersCaptor = ArgumentCaptor.forClass(SearchLogsFilters.class);
            verify(connectionLogsCrudService).searchApiConnectionLogs(any(), filtersCaptor.capture(), any(), any());

            assertThat(filtersCaptor.getValue().apiIds()).contains(API1.getId(), proxyLikeApi.getId());
        }

        static Stream<Arguments> proxyLikeApiProvider() {
            return Stream.of(
                Arguments.of(ApiFixtures.aLLMProxyApiV4().toBuilder().id("llm-api").build()),
                Arguments.of(ApiFixtures.aMCPProxyApiV4().toBuilder().id("mcp-api").build()),
                Arguments.of(ApiFixtures.aProxyApiV4().toBuilder().id("v4-api").build())
            );
        }

        @Test
        void should_return_empty_when_only_non_proxy_apis_exist() {
            var messageApi = ApiFixtures.aMessageApiV4().toBuilder().id("message-api").build();
            var nativeApi = ApiFixtures.aNativeApi().toBuilder().id("native-api").build();
            when(userContextLoader.loadApis(any(), eq(ApiDataKind.PER_REQUEST))).thenReturn(
                new UserContext(
                    AUDIT_INFO,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of(List.of(messageApi, nativeApi))
                )
            );

            var request = new SearchLogsRequest(null, null, 1, 10);
            var output = useCase.execute(new Input(AUDIT_INFO, request));

            verify(connectionLogsCrudService, never()).searchApiConnectionLogs(any(), any(), any(), any());
            assertThat(output.response().data()).isEmpty();
            assertThat(output.response().pagination().totalCount()).isZero();
        }
    }

    @Nested
    class PaginationTest {

        @Test
        void should_use_default_pagination_when_not_provided() {
            var request = new SearchLogsRequest(null, null, null, null);

            when_searching(request);

            var pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
            verify(connectionLogsCrudService).searchApiConnectionLogs(any(), any(), pageableCaptor.capture(), any());

            assertThat(pageableCaptor.getValue().getPageNumber()).isEqualTo(1);
            assertThat(pageableCaptor.getValue().getPageSize()).isEqualTo(10);
        }

        @Test
        void should_use_provided_pagination() {
            var request = new SearchLogsRequest(null, null, 5, 50);

            when_searching(request);

            var pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
            verify(connectionLogsCrudService).searchApiConnectionLogs(any(), any(), pageableCaptor.capture(), any());

            assertThat(pageableCaptor.getValue().getPageNumber()).isEqualTo(5);
            assertThat(pageableCaptor.getValue().getPageSize()).isEqualTo(50);
        }
    }

    @Nested
    class ExecutionContextTest {

        @Test
        void should_use_audit_info_for_execution_context() {
            var request = new SearchLogsRequest(null, null, null, null);

            when_searching(request);

            var ctxCaptor = ArgumentCaptor.forClass(ExecutionContext.class);
            verify(connectionLogsCrudService).searchApiConnectionLogs(ctxCaptor.capture(), any(), any(), any());

            assertThat(ctxCaptor.getValue().getOrganizationId()).isEqualTo("org-id");
            assertThat(ctxCaptor.getValue().getEnvironmentId()).isEqualTo("env-id");
        }
    }

    @Nested
    class ResultMapping {

        @Test
        void should_return_empty_response_when_service_returns_no_logs() {
            when(userContextLoader.loadApis(any(), eq(ApiDataKind.PER_REQUEST))).thenReturn(
                new UserContext(
                    AUDIT_INFO,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of(List.of(API1))
                )
            );
            when(connectionLogsCrudService.searchApiConnectionLogs(any(), any(), any(), any())).thenReturn(
                new io.gravitee.rest.api.model.v4.log.SearchLogsResponse<>(0, List.of())
            );
            when(logNamesPostProcessor.mapLogNames(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));

            var response = useCase.execute(new Input(AUDIT_INFO, new SearchLogsRequest(null, null, 1, 10))).response();

            assertThat(response.data()).isEmpty();
            assertThat(response.pagination())
                .extracting(
                    Pagination::page,
                    Pagination::perPage,
                    Pagination::pageCount,
                    Pagination::pageItemsCount,
                    Pagination::totalCount
                )
                .containsExactly(1, 10, 0, 0, 0L);
        }

        @Test
        void should_map_response_payload_fully() {
            var timestamp = OffsetDateTime.parse("2024-01-01T10:00:00Z");
            var connectionLog = BaseConnectionLog.builder()
                .apiId("my-api-id")
                .timestamp(timestamp.toString())
                .requestId("req-id")
                .clientIdentifier("client-id")
                .method(HttpMethod.GET)
                .status(200)
                .requestEnded(true)
                .transactionId("tx-id")
                .planId("plan-id")
                .applicationId("app-id")
                .uri("/uri")
                .endpoint("http://backend")
                .gatewayResponseTime(100L)
                .message("error message")
                .errorKey("error-key")
                .errorComponentName("error-component")
                .errorComponentType("error-type")
                .warnings(List.of(new ConnectionDiagnosticModel("type", "name", "key", "msg")))
                .additionalMetrics(Map.of("custom", "metric"))
                .mcpMethod("tools/list")
                .apiProductId("f5e6a5a0-1234-4b3a-9c1e-aabbccddeeff")
                .build();

            when(apiProductQueryService.findByEnvironmentIdAndIdIn(any(), any())).thenReturn(
                Set.of(
                    ApiProduct.builder()
                        .id("f5e6a5a0-1234-4b3a-9c1e-aabbccddeeff")
                        .name("My Partner Product")
                        .environmentId("env-id")
                        .build()
                )
            );

            when(userContextLoader.loadApis(any(), eq(ApiDataKind.PER_REQUEST))).thenReturn(
                new UserContext(
                    AUDIT_INFO,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of(List.of(API1))
                )
            );
            when(connectionLogsCrudService.searchApiConnectionLogs(any(), any(), any(), any())).thenReturn(
                new io.gravitee.rest.api.model.v4.log.SearchLogsResponse<>(1, List.of(connectionLog))
            );
            when(planCrudService.findByIds(any())).thenReturn(List.of());
            when(applicationCrudService.findByIds(any(), any())).thenReturn(List.of());
            when(logNamesPostProcessor.mapLogNames(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));

            var response = useCase.execute(new Input(AUDIT_INFO, new SearchLogsRequest(null, null, 1, 10))).response();

            assertThat(response.data()).hasSize(1);
            var log = response.data().getFirst();

            SoftAssertions.assertSoftly(soft -> {
                soft.assertThat(log.apiId()).isEqualTo("my-api-id");
                soft.assertThat(log.requestId()).isEqualTo("req-id");
                soft.assertThat(log.timestamp()).isEqualTo(timestamp);
                soft.assertThat(log.clientIdentifier()).isEqualTo("client-id");
                soft.assertThat(log.method()).isEqualTo(io.gravitee.apim.core.logs_engine.model.HttpMethod.GET);
                soft.assertThat(log.status()).isEqualTo(200);
                soft.assertThat(log.requestEnded()).isTrue();
                soft.assertThat(log.transactionId()).isEqualTo("tx-id");
                soft.assertThat(log.plan().id()).isEqualTo("plan-id");
                soft.assertThat(log.application().id()).isEqualTo("app-id");
                soft.assertThat(log.uri()).isEqualTo("/uri");
                soft.assertThat(log.endpoint()).isEqualTo("http://backend");
                soft.assertThat(log.gatewayResponseTime()).isEqualTo(100);
                soft.assertThat(log.message()).isEqualTo("error message");
                soft.assertThat(log.errorKey()).isEqualTo("error-key");
                soft.assertThat(log.errorComponentName()).isEqualTo("error-component");
                soft.assertThat(log.errorComponentType()).isEqualTo("error-type");

                soft.assertThat(log.warnings()).containsExactly(new ApiLogDiagnostic("type", "name", "key", "msg"));

                soft.assertThat(log.additionalMetrics()).containsEntry("custom", "metric");
                soft.assertThat(log.mcpMethod()).isEqualTo("tools/list");
                soft.assertThat(log.apiProductId()).isEqualTo("f5e6a5a0-1234-4b3a-9c1e-aabbccddeeff");
                soft.assertThat(log.apiProductName()).isEqualTo("My Partner Product");
            });
        }

        @Test
        void should_cap_gateway_response_time_to_integer_max() {
            var log = BaseConnectionLog.builder().timestamp(OffsetDateTime.now().toString()).gatewayResponseTime(Long.MAX_VALUE).build();

            when(userContextLoader.loadApis(any(), eq(ApiDataKind.PER_REQUEST))).thenReturn(
                new UserContext(
                    AUDIT_INFO,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of(List.of(API1))
                )
            );
            when(connectionLogsCrudService.searchApiConnectionLogs(any(), any(), any(), any())).thenReturn(
                new io.gravitee.rest.api.model.v4.log.SearchLogsResponse<>(1, List.of(log))
            );
            when(planCrudService.findByIds(any())).thenReturn(List.of());
            when(applicationCrudService.findByIds(any(), any())).thenReturn(List.of());
            when(logNamesPostProcessor.mapLogNames(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));

            var response = useCase.execute(new Input(AUDIT_INFO, new SearchLogsRequest(null, null, 1, 10))).response();

            assertThat(response.data()).hasSize(1);
            assertThat(response.data().getFirst().gatewayResponseTime()).isEqualTo(Integer.MAX_VALUE);
        }

        @Test
        void should_handle_null_fields_in_mapping() {
            var log = BaseConnectionLog.builder()
                .timestamp(null)
                .planId(null)
                .applicationId(null)
                .method(null)
                .warnings(null)
                .additionalMetrics(null)
                .build();

            when(userContextLoader.loadApis(any(), eq(ApiDataKind.PER_REQUEST))).thenReturn(
                new UserContext(
                    AUDIT_INFO,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of(List.of(API1))
                )
            );
            when(connectionLogsCrudService.searchApiConnectionLogs(any(), any(), any(), any())).thenReturn(
                new io.gravitee.rest.api.model.v4.log.SearchLogsResponse<>(1, List.of(log))
            );
            when(logNamesPostProcessor.mapLogNames(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));

            var response = useCase.execute(new Input(AUDIT_INFO, new SearchLogsRequest(null, null, 1, 10))).response();

            var apiLog = response.data().getFirst();
            assertThat(apiLog.timestamp()).isNull();
            assertThat(apiLog.plan()).isNull();
            assertThat(apiLog.application()).isNull();
            assertThat(apiLog.method()).isNull();
            assertThat(apiLog.warnings()).isEmpty();
            assertThat(apiLog.additionalMetrics()).isEmpty();
            assertThat(apiLog.mcpMethod()).isNull();
        }

        @Test
        void should_calculate_pagination_metadata_correctly() {
            // Case 1: Total 11, PerPage 10 -> 2 pages
            when(userContextLoader.loadApis(any(), eq(ApiDataKind.PER_REQUEST))).thenReturn(
                new UserContext(
                    AUDIT_INFO,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of(List.of(API1))
                )
            );
            when(connectionLogsCrudService.searchApiConnectionLogs(any(), any(), any(), any())).thenReturn(
                new io.gravitee.rest.api.model.v4.log.SearchLogsResponse<>(11, Collections.emptyList())
            );
            when(logNamesPostProcessor.mapLogNames(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));

            var result = useCase.execute(new Input(AUDIT_INFO, new SearchLogsRequest(null, null, 1, 10))).response();

            assertThat(result.pagination().pageCount()).isEqualTo(2);
            assertThat(result.pagination().totalCount()).isEqualTo(11);

            // Case 2: Total 10, PerPage 10 -> 1 page
            when(connectionLogsCrudService.searchApiConnectionLogs(any(), any(), any(), any())).thenReturn(
                new io.gravitee.rest.api.model.v4.log.SearchLogsResponse<>(10, Collections.emptyList())
            );

            result = useCase.execute(new Input(AUDIT_INFO, new SearchLogsRequest(null, null, 1, 10))).response();
            assertThat(result.pagination().pageCount()).isEqualTo(1);
        }
    }

    @Nested
    class NameEnrichment {

        @Test
        void should_batch_load_plan_and_application_names() {
            var connectionLog = BaseConnectionLog.builder()
                .apiId(API1.getId())
                .timestamp(OffsetDateTime.now().toString())
                .requestId("req-id")
                .planId("plan-1")
                .applicationId("app-1")
                .build();

            when(userContextLoader.loadApis(any(), eq(ApiDataKind.PER_REQUEST))).thenReturn(
                new UserContext(
                    AUDIT_INFO,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of(List.of(API1))
                )
            );
            when(connectionLogsCrudService.searchApiConnectionLogs(any(), any(), any(), any())).thenReturn(
                new io.gravitee.rest.api.model.v4.log.SearchLogsResponse<>(1, List.of(connectionLog))
            );
            when(planCrudService.findByIds(List.of("plan-1"))).thenReturn(List.of(Plan.builder().id("plan-1").name("Gold Plan").build()));
            when(applicationCrudService.findByIds(List.of("app-1"), "env-id")).thenReturn(
                List.of(io.gravitee.rest.api.model.BaseApplicationEntity.builder().id("app-1").name("My App").build())
            );
            when(logNamesPostProcessor.mapLogNames(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));

            useCase.execute(new Input(AUDIT_INFO, new SearchLogsRequest(null, null, 1, 10)));

            var contextCaptor = ArgumentCaptor.forClass(UserContext.class);
            verify(logNamesPostProcessor).mapLogNames(contextCaptor.capture(), any());

            var enrichedContext = contextCaptor.getValue();
            assertThat(enrichedContext.planNameById()).isPresent();
            assertThat(enrichedContext.planNameById().get()).containsEntry("plan-1", "Gold Plan");
            assertThat(enrichedContext.applicationNameById()).isPresent();
            assertThat(enrichedContext.applicationNameById().get()).containsEntry("app-1", "My App");
        }

        @Test
        void should_not_load_names_when_plan_and_application_are_null() {
            var connectionLog = BaseConnectionLog.builder()
                .apiId(API1.getId())
                .timestamp(OffsetDateTime.now().toString())
                .requestId("req-id")
                .planId(null)
                .applicationId(null)
                .build();

            when(userContextLoader.loadApis(any(), eq(ApiDataKind.PER_REQUEST))).thenReturn(
                new UserContext(
                    AUDIT_INFO,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of(List.of(API1))
                )
            );
            when(connectionLogsCrudService.searchApiConnectionLogs(any(), any(), any(), any())).thenReturn(
                new io.gravitee.rest.api.model.v4.log.SearchLogsResponse<>(1, List.of(connectionLog))
            );
            when(logNamesPostProcessor.mapLogNames(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));

            useCase.execute(new Input(AUDIT_INFO, new SearchLogsRequest(null, null, 1, 10)));

            verify(planCrudService, never()).findByIds(any());
            verify(applicationCrudService, never()).findByIds(any(), any());
        }

        @Test
        void should_batch_load_gateway_hostnames() {
            var connectionLog = BaseConnectionLog.builder()
                .apiId(API1.getId())
                .timestamp(OffsetDateTime.now().toString())
                .requestId("req-id")
                .gateway("gw-1")
                .build();

            when(userContextLoader.loadApis(any(), eq(ApiDataKind.PER_REQUEST))).thenReturn(
                new UserContext(
                    AUDIT_INFO,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of(List.of(API1))
                )
            );
            when(connectionLogsCrudService.searchApiConnectionLogs(any(), any(), any(), any())).thenReturn(
                new io.gravitee.rest.api.model.v4.log.SearchLogsResponse<>(1, List.of(connectionLog))
            );
            when(instanceQueryService.findByIds(any(), eq(List.of("gw-1")))).thenReturn(
                List.of(BaseInstance.builder().id("gw-1").hostname("gateway-host-1").build())
            );
            when(logNamesPostProcessor.mapLogNames(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));

            useCase.execute(new Input(AUDIT_INFO, new SearchLogsRequest(null, null, 1, 10)));

            var contextCaptor = ArgumentCaptor.forClass(UserContext.class);
            verify(logNamesPostProcessor).mapLogNames(contextCaptor.capture(), any());

            var enrichedContext = contextCaptor.getValue();
            assertThat(enrichedContext.gatewayHostnameById()).isPresent();
            assertThat(enrichedContext.gatewayHostnameById().get()).containsEntry("gw-1", "gateway-host-1");
        }

        @Test
        void should_not_load_gateway_hostnames_when_gateway_is_null() {
            var connectionLog = BaseConnectionLog.builder()
                .apiId(API1.getId())
                .timestamp(OffsetDateTime.now().toString())
                .requestId("req-id")
                .gateway(null)
                .build();

            when(userContextLoader.loadApis(any(), eq(ApiDataKind.PER_REQUEST))).thenReturn(
                new UserContext(
                    AUDIT_INFO,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of(List.of(API1))
                )
            );
            when(connectionLogsCrudService.searchApiConnectionLogs(any(), any(), any(), any())).thenReturn(
                new io.gravitee.rest.api.model.v4.log.SearchLogsResponse<>(1, List.of(connectionLog))
            );
            when(logNamesPostProcessor.mapLogNames(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));

            useCase.execute(new Input(AUDIT_INFO, new SearchLogsRequest(null, null, 1, 10)));

            verify(instanceQueryService, never()).findByIds(any(), any());
        }

        @Test
        void should_gracefully_handle_instance_not_found() {
            var connectionLog = BaseConnectionLog.builder()
                .apiId(API1.getId())
                .timestamp(OffsetDateTime.now().toString())
                .requestId("req-id")
                .gateway("gw-unknown")
                .build();

            when(userContextLoader.loadApis(any(), eq(ApiDataKind.PER_REQUEST))).thenReturn(
                new UserContext(
                    AUDIT_INFO,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of(List.of(API1))
                )
            );
            when(connectionLogsCrudService.searchApiConnectionLogs(any(), any(), any(), any())).thenReturn(
                new io.gravitee.rest.api.model.v4.log.SearchLogsResponse<>(1, List.of(connectionLog))
            );
            when(instanceQueryService.findByIds(any(), eq(List.of("gw-unknown")))).thenReturn(List.of());
            when(logNamesPostProcessor.mapLogNames(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));

            useCase.execute(new Input(AUDIT_INFO, new SearchLogsRequest(null, null, 1, 10)));

            var contextCaptor = ArgumentCaptor.forClass(UserContext.class);
            verify(logNamesPostProcessor).mapLogNames(contextCaptor.capture(), any());

            var enrichedContext = contextCaptor.getValue();
            assertThat(enrichedContext.gatewayHostnameById()).isPresent();
            assertThat(enrichedContext.gatewayHostnameById().get()).doesNotContainKey("gw-unknown");
        }

        @Test
        void should_delegate_to_log_names_post_processor() {
            when(userContextLoader.loadApis(any(), eq(ApiDataKind.PER_REQUEST))).thenReturn(
                new UserContext(
                    AUDIT_INFO,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of(List.of(API1))
                )
            );
            when(connectionLogsCrudService.searchApiConnectionLogs(any(), any(), any(), any())).thenReturn(
                new io.gravitee.rest.api.model.v4.log.SearchLogsResponse<>(0, List.of())
            );
            when(logNamesPostProcessor.mapLogNames(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));

            useCase.execute(new Input(AUDIT_INFO, new SearchLogsRequest(null, null, 1, 10)));

            verify(logNamesPostProcessor).mapLogNames(any(), any());
        }

        @Test
        void should_batch_enrich_api_product_names() {
            var productId = "f5e6a5a0-1234-4b3a-9c1e-aabbccddeeff";
            var connectionLog = BaseConnectionLog.builder()
                .apiId(API1.getId())
                .timestamp(OffsetDateTime.now().toString())
                .requestId("req-id")
                .apiProductId(productId)
                .build();

            when(userContextLoader.loadApis(any(), eq(ApiDataKind.PER_REQUEST))).thenReturn(
                new UserContext(
                    AUDIT_INFO,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of(List.of(API1))
                )
            );
            when(connectionLogsCrudService.searchApiConnectionLogs(any(), any(), any(), any())).thenReturn(
                new io.gravitee.rest.api.model.v4.log.SearchLogsResponse<>(1, List.of(connectionLog))
            );
            when(logNamesPostProcessor.mapLogNames(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));
            when(apiProductQueryService.findByEnvironmentIdAndIdIn(eq("env-id"), eq(Set.of(productId)))).thenReturn(
                Set.of(ApiProduct.builder().id(productId).name("My Partner Product").environmentId("env-id").build())
            );

            var response = useCase.execute(new Input(AUDIT_INFO, new SearchLogsRequest(null, null, 1, 10))).response();

            assertThat(response.data()).hasSize(1);
            assertThat(response.data().getFirst().apiProductId()).isEqualTo(productId);
            assertThat(response.data().getFirst().apiProductName()).isEqualTo("My Partner Product");
        }

        @Test
        void should_set_standalone_api_label_and_skip_db_query_when_no_logs_have_a_product_id() {
            var connectionLog = BaseConnectionLog.builder()
                .apiId(API1.getId())
                .timestamp(OffsetDateTime.now().toString())
                .requestId("req-id")
                .apiProductId(null)
                .build();

            when(userContextLoader.loadApis(any(), eq(ApiDataKind.PER_REQUEST))).thenReturn(
                new UserContext(
                    AUDIT_INFO,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of(List.of(API1))
                )
            );
            when(connectionLogsCrudService.searchApiConnectionLogs(any(), any(), any(), any())).thenReturn(
                new io.gravitee.rest.api.model.v4.log.SearchLogsResponse<>(1, List.of(connectionLog))
            );
            when(logNamesPostProcessor.mapLogNames(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));

            var response = useCase.execute(new Input(AUDIT_INFO, new SearchLogsRequest(null, null, 1, 10))).response();

            verify(apiProductQueryService, never()).findByEnvironmentIdAndIdIn(any(), any());
            assertThat(response.data().getFirst().apiProductName()).isEqualTo("Standalone API");
        }

        @Test
        void should_leave_api_product_name_null_when_product_id_not_found_in_service() {
            var unknownProductId = UUID.randomUUID().toString();
            var connectionLog = BaseConnectionLog.builder()
                .apiId(API1.getId())
                .timestamp(OffsetDateTime.now().toString())
                .requestId("req-id")
                .apiProductId(unknownProductId)
                .build();

            when(userContextLoader.loadApis(any(), eq(ApiDataKind.PER_REQUEST))).thenReturn(
                new UserContext(
                    AUDIT_INFO,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of(List.of(API1))
                )
            );
            when(connectionLogsCrudService.searchApiConnectionLogs(any(), any(), any(), any())).thenReturn(
                new io.gravitee.rest.api.model.v4.log.SearchLogsResponse<>(1, List.of(connectionLog))
            );
            when(logNamesPostProcessor.mapLogNames(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));
            when(apiProductQueryService.findByEnvironmentIdAndIdIn(any(), any())).thenReturn(Set.of());

            var response = useCase.execute(new Input(AUDIT_INFO, new SearchLogsRequest(null, null, 1, 10))).response();

            assertThat(response.data()).hasSize(1);
            assertThat(response.data().getFirst().apiProductId()).isEqualTo(unknownProductId);
            assertThat(response.data().getFirst().apiProductName()).isNull();
        }
    }

    /**
     * API_TYPE does not add a clause: a log row carries no kind of its own, so the filter narrows which APIs
     * are in scope. That makes its edge cases scope-shaped rather than clause-shaped.
     */
    @Nested
    class ApiTypeFilter {

        private static final Api LLM_API = ApiFixtures.aProxyApiV4()
            .toBuilder()
            .id("llm-api")
            .type(io.gravitee.definition.model.v4.ApiType.LLM_PROXY)
            .build();

        @BeforeEach
        void stubTwoApiKinds() {
            when(userContextLoader.loadApis(any(), eq(ApiDataKind.PER_REQUEST))).thenReturn(
                new UserContext(
                    AUDIT_INFO,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of(List.of(API1, LLM_API))
                )
            );
            when(connectionLogsCrudService.searchApiConnectionLogs(any(), any(), any(), any())).thenReturn(
                new io.gravitee.rest.api.model.v4.log.SearchLogsResponse<>(1, List.of(LOG1))
            );
            when(planCrudService.findByIds(any())).thenReturn(List.of());
            when(applicationCrudService.findByIds(any(), any())).thenReturn(List.of());
            when(apiProductQueryService.findByEnvironmentIdAndIdIn(any(), any())).thenReturn(Set.of());
            when(logNamesPostProcessor.mapLogNames(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));
        }

        @Test
        void should_narrow_the_scope_to_the_requested_kind() {
            search(new Filter(new ArrayFilter(FilterName.API_TYPE, Operator.IN, List.of("HTTP_PROXY"))));

            assertThat(capturedFilters().apiIds()).containsExactly(API1.getId());
        }

        @Test
        void should_accept_several_kinds() {
            search(new Filter(new ArrayFilter(FilterName.API_TYPE, Operator.IN, List.of("HTTP_PROXY", "LLM"))));

            assertThat(capturedFilters().apiIds()).containsExactlyInAnyOrder(API1.getId(), LLM_API.getId());
        }

        @Test
        void should_accept_the_kind_as_a_single_value() {
            search(new Filter(new StringFilter(FilterName.API_TYPE, Operator.EQ, "LLM")));

            assertThat(capturedFilters().apiIds()).containsExactly(LLM_API.getId());
        }

        @Test
        void should_return_nothing_for_a_kind_the_logs_signal_does_not_serve() {
            // MESSAGE is a real API kind, just not one the logs search covers. Returning everything would make
            // the filter look ignored, which is the bug this ticket is about.
            var output = search(new Filter(new StringFilter(FilterName.API_TYPE, Operator.EQ, "MESSAGE")));

            assertThat(output.response().data()).isEmpty();
            verify(connectionLogsCrudService, never()).searchApiConnectionLogs(any(), any(), any(), any());
        }

        @Test
        void should_reject_an_unknown_kind() {
            // A name no kind answers to cannot mean anything. Narrowing to nothing would read as "no data"
            // rather than "you asked for something that does not exist" — the same reason an unknown status
            // code group is refused rather than quietly dropped.
            assertThatThrownBy(() -> search(new Filter(new StringFilter(FilterName.API_TYPE, Operator.EQ, "NOT_A_KIND"))))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("Unknown API type 'NOT_A_KIND'");

            verify(connectionLogsCrudService, never()).searchApiConnectionLogs(any(), any(), any(), any());
        }

        @ParameterizedTest(name = "{1}")
        @MethodSource("unsupportedApiTypeFilters")
        void should_reject_an_api_type_operator_it_does_not_support(Filter filter, Operator operator) {
            // The kind is read before the other filters, so it needs its own guard.
            assertThatThrownBy(() -> search(filter))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessage("Filter API_TYPE does not support operator " + operator + ".");

            verify(connectionLogsCrudService, never()).searchApiConnectionLogs(any(), any(), any(), any());
        }

        static Stream<Arguments> unsupportedApiTypeFilters() {
            return Stream.of(
                Arguments.of(new Filter(new StringFilter(FilterName.API_TYPE, Operator.CONTAINS, "LLM")), Operator.CONTAINS),
                Arguments.of(new Filter(new NumericFilter(FilterName.API_TYPE, Operator.GTE, 1)), Operator.GTE)
            );
        }

        @Test
        void should_reject_an_unknown_kind_among_valid_ones() {
            assertThatThrownBy(() -> search(new Filter(new ArrayFilter(FilterName.API_TYPE, Operator.IN, List.of("HTTP_PROXY", "TYPO")))))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("Unknown API type 'TYPO'");
        }

        @Test
        void should_know_every_api_type_the_catalog_advertises() {
            // The use case cannot read the catalog, so its vocabulary is pinned here instead: a kind added to
            // analytics-definition.yaml must be either served or explicitly listed as unserved, never a 400.
            assertThat(SearchEnvironmentLogsUseCase.knownApiTypes()).containsExactlyInAnyOrderElementsOf(catalogApiTypeValues());
        }

        @Test
        void should_intersect_two_api_type_conditions() {
            search(
                new Filter(new ArrayFilter(FilterName.API_TYPE, Operator.IN, List.of("HTTP_PROXY"))),
                new Filter(new ArrayFilter(FilterName.API_TYPE, Operator.IN, List.of("LLM")))
            );

            // Conditions on the same field accumulate, matching how the other multi-valued filters behave.
            assertThat(capturedFilters().apiIds()).containsExactlyInAnyOrder(API1.getId(), LLM_API.getId());
        }

        @Test
        void should_combine_with_an_api_filter() {
            search(
                new Filter(new ArrayFilter(FilterName.API_TYPE, Operator.IN, List.of("HTTP_PROXY", "LLM"))),
                new Filter(new ArrayFilter(FilterName.API, Operator.IN, List.of(LLM_API.getId())))
            );

            assertThat(capturedFilters().apiIds()).containsExactly(LLM_API.getId());
        }

        private SearchEnvironmentLogsUseCase.Output search(Filter... filters) {
            return useCase.execute(new Input(AUDIT_INFO, new SearchLogsRequest(null, List.of(filters), 1, 10)));
        }

        private SearchLogsFilters capturedFilters() {
            var captor = ArgumentCaptor.forClass(SearchLogsFilters.class);
            verify(connectionLogsCrudService).searchApiConnectionLogs(any(), captor.capture(), any(), any());
            return captor.getValue();
        }

        /** The {@code API_TYPE} values the real catalog advertises. */
        private List<String> catalogApiTypeValues() {
            return new AnalyticsDefinitionYAMLQueryService()
                .findFilter(FilterSpec.Name.API_TYPE)
                .orElseThrow(() -> new AssertionError("API_TYPE is missing from the catalog"))
                .enumValues();
        }
    }

    private SearchEnvironmentLogsUseCase.Output when_searching(SearchLogsRequest request) {
        when(connectionLogsCrudService.searchApiConnectionLogs(any(), any(), any(), any())).thenReturn(
            new io.gravitee.rest.api.model.v4.log.SearchLogsResponse<>(1, List.of(LOG1))
        );
        when(userContextLoader.loadApis(any(), eq(ApiDataKind.PER_REQUEST))).thenReturn(
            new UserContext(AUDIT_INFO, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(List.of(API1)))
        );
        when(planCrudService.findByIds(any())).thenReturn(List.of());
        when(applicationCrudService.findByIds(any(), any())).thenReturn(List.of());
        when(logNamesPostProcessor.mapLogNames(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));
        when(apiProductQueryService.findByEnvironmentIdAndIdIn(any(), any())).thenReturn(Set.of());
        return useCase.execute(new Input(AUDIT_INFO, request));
    }

    @Nested
    class PayloadSearchOnStoredLogs {

        private final ConnectionLogsCrudServiceInMemory storedLogs = new ConnectionLogsCrudServiceInMemory();

        @Test
        void should_serve_full_later_pages_and_count_every_log_matching_the_body_and_the_status() {
            var fixtures = new ConnectionLogFixtures(API1.getId(), "app", "plan");
            List<BaseConnectionLog> logs = IntStream.range(0, 12)
                .<BaseConnectionLog>mapToObj(i ->
                    fixtures.aConnectionLog("request-" + i).toBuilder().status(i % 2 == 0 ? 500 : 200).build()
                )
                .toList();
            storedLogs.initWithConnectionLogs(logs);
            storedLogs.initWithConnectionLogDetails(
                logs
                    .stream()
                    .<ConnectionLogDetail>map(log ->
                        ConnectionLogDetail.builder()
                            .requestId(log.getRequestId())
                            .apiId(log.getApiId())
                            .timestamp(log.getTimestamp())
                            .entrypointRequest(
                                ConnectionLogDetail.Request.builder().body(logs.indexOf(log) < 10 ? "an error body" : "a fine body").build()
                            )
                            .entrypointResponse(ConnectionLogDetail.Response.builder().status(log.getStatus()).build())
                            .build()
                    )
                    .toList()
            );
            var request = new SearchLogsRequest(
                null,
                List.of(
                    new Filter(new StringFilter(FilterName.PAYLOAD, Operator.CONTAINS, "error")),
                    new Filter(new ArrayFilter(FilterName.HTTP_STATUS, Operator.IN, List.of("500")))
                ),
                2,
                2
            );

            var output = useCaseOn(storedLogs).execute(new Input(AUDIT_INFO, request));

            assertThat(output.response().data()).extracting(ApiLog::requestId).containsExactly("request-4", "request-6");
            assertThat(output.response().pagination().totalCount()).isEqualTo(5L);
            assertThat(output.response().pagination().pageCount()).isEqualTo(3);
        }

        @Test
        void should_reach_an_applications_body_matches_behind_newer_matches_of_another() {
            givenAQuietApplicationBehindABusyOne();

            var output = useCaseOn(storedLogs).execute(
                new Input(AUDIT_INFO, payloadSearchWith(new ArrayFilter(FilterName.APPLICATION, Operator.IN, List.of("quiet"))))
            );

            assertThat(output.response().data()).extracting(ApiLog::requestId).containsExactly("quiet-2", "quiet-1", "quiet-0");
            assertThat(output.response().pagination().totalCount()).isEqualTo(3L);
        }

        @Test
        void should_reach_a_plans_body_matches_behind_newer_matches_of_another() {
            givenAQuietApplicationBehindABusyOne();

            var output = useCaseOn(storedLogs).execute(
                new Input(AUDIT_INFO, payloadSearchWith(new ArrayFilter(FilterName.PLAN, Operator.IN, List.of("quiet-plan"))))
            );

            assertThat(output.response().data()).extracting(ApiLog::requestId).containsExactly("quiet-2", "quiet-1", "quiet-0");
            assertThat(output.response().pagination().totalCount()).isEqualTo(3L);
        }

        /** 3 body matches of a quiet application and plan, then 10 newer ones of a busy one; the store reads 5. */
        private void givenAQuietApplicationBehindABusyOne() {
            var start = Instant.parse("2020-02-01T20:00:00Z");
            var fixtures = new ConnectionLogFixtures(API1.getId(), "quiet", "quiet-plan");
            var logs = new ArrayList<BaseConnectionLog>();
            IntStream.range(0, 3).forEach(i ->
                logs.add(fixtures.aConnectionLog("quiet-" + i).toBuilder().timestamp(start.plusSeconds(i).toString()).build())
            );
            IntStream.range(0, 10).forEach(i ->
                logs.add(
                    fixtures
                        .aConnectionLog("busy-" + i)
                        .toBuilder()
                        .applicationId("busy")
                        .planId("busy-plan")
                        .timestamp(start.plusSeconds(10 + i).toString())
                        .build()
                )
            );
            storedLogs.initWithConnectionLogs(logs);
            storedLogs.initWithConnectionLogDetails(
                logs
                    .stream()
                    .<ConnectionLogDetail>map(log ->
                        ConnectionLogDetail.builder()
                            .requestId(log.getRequestId())
                            .apiId(log.getApiId())
                            .timestamp(log.getTimestamp())
                            .entrypointRequest(ConnectionLogDetail.Request.builder().body("an error body").build())
                            .build()
                    )
                    .toList()
            );
            storedLogs.withBodyMatchLimit(5);
        }

        private static SearchLogsRequest payloadSearchWith(ArrayFilter filter) {
            return new SearchLogsRequest(
                null,
                List.of(new Filter(new StringFilter(FilterName.PAYLOAD, Operator.CONTAINS, "error")), new Filter(filter)),
                1,
                10
            );
        }

        private SearchEnvironmentLogsUseCase useCaseOn(ConnectionLogsCrudService logs) {
            when(userContextLoader.loadApis(any(), eq(ApiDataKind.PER_REQUEST))).thenReturn(
                new UserContext(
                    AUDIT_INFO,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.of(List.of(API1))
                )
            );
            when(planCrudService.findByIds(any())).thenReturn(List.of());
            when(applicationCrudService.findByIds(any(), any())).thenReturn(List.of());
            when(logNamesPostProcessor.mapLogNames(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));
            when(apiProductQueryService.findByEnvironmentIdAndIdIn(any(), any())).thenReturn(Set.of());
            return new SearchEnvironmentLogsUseCase(
                logs,
                userContextLoader,
                logNamesPostProcessor,
                planCrudService,
                applicationCrudService,
                instanceQueryService,
                apiProductQueryService,
                new EndUserDisplaySettingDomainService(parametersQueryService)
            );
        }
    }
}
