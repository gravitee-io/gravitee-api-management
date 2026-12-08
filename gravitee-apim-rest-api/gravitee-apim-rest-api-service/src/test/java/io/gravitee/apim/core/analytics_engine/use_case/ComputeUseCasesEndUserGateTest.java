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
package io.gravitee.apim.core.analytics_engine.use_case;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import fixtures.core.model.AuditInfoFixtures;
import io.gravitee.apim.core.analytics.model.ApiDataKind;
import io.gravitee.apim.core.analytics_engine.domain_service.AnalyticsQueryContextLoaderResolver;
import io.gravitee.apim.core.analytics_engine.domain_service.AnalyticsQueryValidator;
import io.gravitee.apim.core.analytics_engine.domain_service.BucketNamesPostProcessor;
import io.gravitee.apim.core.analytics_engine.domain_service.EndUserDisplaySettingDomainService;
import io.gravitee.apim.core.analytics_engine.domain_service.UnitEnrichmentPostProcessor;
import io.gravitee.apim.core.analytics_engine.exception.InvalidQueryException;
import io.gravitee.apim.core.analytics_engine.model.AdditionalMetricName;
import io.gravitee.apim.core.analytics_engine.model.AnalyticsQueryContext;
import io.gravitee.apim.core.analytics_engine.model.AnalyticsScope;
import io.gravitee.apim.core.analytics_engine.model.FacetMetricMeasuresRequest;
import io.gravitee.apim.core.analytics_engine.model.FacetName;
import io.gravitee.apim.core.analytics_engine.model.FacetSpec;
import io.gravitee.apim.core.analytics_engine.model.FacetsRequest;
import io.gravitee.apim.core.analytics_engine.model.Filter;
import io.gravitee.apim.core.analytics_engine.model.FilterSpec;
import io.gravitee.apim.core.analytics_engine.model.MeasuresRequest;
import io.gravitee.apim.core.analytics_engine.model.MetricMeasuresRequest;
import io.gravitee.apim.core.analytics_engine.model.MetricSpec;
import io.gravitee.apim.core.analytics_engine.model.TimeRange;
import io.gravitee.apim.core.analytics_engine.model.TimeSeriesRequest;
import io.gravitee.apim.core.analytics_engine.service_provider.AnalyticsQueryContextProvider;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.observability.model.AdditionalMetricField;
import io.gravitee.apim.core.observability.model.FilterOperator;
import io.gravitee.apim.core.parameters.model.ParameterContext;
import io.gravitee.apim.core.parameters.query_service.ParametersQueryService;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.parameters.ParameterReferenceType;
import io.gravitee.rest.api.service.common.ExecutionContext;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * While the organization does not display the end user ({@code logging.user.displayed}), every entry point of the three
 * compute use cases refuses a request naming {@code USER} or {@code NATIVE_PRINCIPAL} before loading a scope, validating
 * or querying anything.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ComputeUseCasesEndUserGateTest {

    private static final AuditInfo AUDIT_INFO = AuditInfoFixtures.anAuditInfo("org-id", "env-id", "user-id");
    private static final TimeRange TIME_RANGE = new TimeRange(Instant.parse("2025-01-01T00:00:00Z"), Instant.parse("2025-01-02T00:00:00Z"));
    private static final Filter USER_CONDITION = new Filter(FilterSpec.Name.USER, FilterOperator.EQ, "alice");
    private static final Filter GATEWAY_CONDITION = new Filter(FilterSpec.Name.GATEWAY, FilterOperator.EQ, "gw-1");
    private static final Filter PRINCIPAL_CONDITION = new Filter(FilterSpec.Name.NATIVE_PRINCIPAL, FilterOperator.EQ, "orders-service");
    // The additional metric holding the principal: a second name for NATIVE_PRINCIPAL, reaching the same stored values.
    private static final AdditionalMetricName PRINCIPAL_ADDITIONAL_METRIC = new AdditionalMetricName(
        AdditionalMetricField.parse("additional-metrics.keyword_native-kafka_principal").orElseThrow()
    );
    private static final Filter PRINCIPAL_ADDITIONAL_METRIC_CONDITION = new Filter(
        PRINCIPAL_ADDITIONAL_METRIC,
        FilterOperator.EQ,
        "orders-service"
    );
    private static final Set<String> AUTHORIZED_APIS = Set.of("api-1");

    private final ParametersQueryService parametersQueryService = mock(ParametersQueryService.class);
    private final EndUserDisplaySettingDomainService endUserDisplaySetting = new EndUserDisplaySettingDomainService(parametersQueryService);
    private final AnalyticsQueryContextProvider queryContextProvider = mock(AnalyticsQueryContextProvider.class);
    private final AnalyticsQueryValidator validator = mock(AnalyticsQueryValidator.class);
    private final AnalyticsQueryContextLoaderResolver contextLoader = mock(AnalyticsQueryContextLoaderResolver.class);

    private final ComputeMeasuresUseCase measures = new ComputeMeasuresUseCase(
        queryContextProvider,
        validator,
        List.of(),
        mock(UnitEnrichmentPostProcessor.class),
        contextLoader,
        endUserDisplaySetting
    );
    private final ComputeFacetsUseCase facets = new ComputeFacetsUseCase(
        queryContextProvider,
        validator,
        List.of(),
        mock(BucketNamesPostProcessor.class),
        mock(UnitEnrichmentPostProcessor.class),
        contextLoader,
        endUserDisplaySetting
    );
    private final ComputeTimeSeriesUseCase timeSeries = new ComputeTimeSeriesUseCase(
        queryContextProvider,
        validator,
        List.of(),
        mock(BucketNamesPostProcessor.class),
        mock(UnitEnrichmentPostProcessor.class),
        contextLoader,
        endUserDisplaySetting
    );

    @Nested
    class Measures {

        @Test
        void should_refuse_a_user_condition_while_the_organization_does_not_display_the_end_user() {
            var request = measuresRequest(List.of(USER_CONDITION), List.of());

            assertRefusedBeforeAnyRead(() -> measures.execute(new ComputeMeasuresUseCase.Input(AUDIT_INFO, request)));
        }

        @Test
        void should_refuse_a_user_per_metric_condition_while_the_organization_does_not_display_the_end_user() {
            var request = measuresRequest(List.of(), List.of(USER_CONDITION));

            assertRefusedBeforeAnyRead(() -> measures.execute(new ComputeMeasuresUseCase.Input(AUDIT_INFO, request)));
        }

        @Test
        void should_refuse_a_user_condition_on_authorized_apis_while_the_organization_does_not_display_the_end_user() {
            var request = measuresRequest(List.of(USER_CONDITION), List.of());

            assertRefusedBeforeAnyRead(() -> measures.executeForApis(AUDIT_INFO, request, AUTHORIZED_APIS));
        }

        @Test
        void should_compute_a_user_condition_while_the_organization_displays_the_end_user() {
            givenTheOrganizationDisplaysTheEndUser();
            var request = measuresRequest(List.of(USER_CONDITION), List.of());

            measures.execute(new ComputeMeasuresUseCase.Input(AUDIT_INFO, request));

            verify(validator).validateMeasuresRequest(request);
        }

        @Test
        void should_not_read_the_setting_for_a_request_naming_no_end_user() {
            givenALoadedScope();
            var request = measuresRequest(List.of(GATEWAY_CONDITION), List.of(GATEWAY_CONDITION));

            measures.execute(new ComputeMeasuresUseCase.Input(AUDIT_INFO, request));
            measures.executeForApis(AUDIT_INFO, request, AUTHORIZED_APIS);

            verifyNoInteractions(parametersQueryService);
        }
    }

    @Nested
    class Facets {

        @Test
        void should_refuse_a_user_condition_while_the_organization_does_not_display_the_end_user() {
            var request = facetsRequest(List.of(USER_CONDITION), List.of(), List.of(FacetSpec.Name.API));

            assertRefusedBeforeAnyRead(() -> facets.execute(new ComputeFacetsUseCase.Input(AUDIT_INFO, request)));
        }

        @Test
        void should_refuse_a_user_per_metric_condition_while_the_organization_does_not_display_the_end_user() {
            var request = facetsRequest(List.of(), List.of(USER_CONDITION), List.of(FacetSpec.Name.API));

            assertRefusedBeforeAnyRead(() -> facets.execute(new ComputeFacetsUseCase.Input(AUDIT_INFO, request)));
        }

        @Test
        void should_refuse_a_user_facet_while_the_organization_does_not_display_the_end_user() {
            var request = facetsRequest(List.of(), List.of(), List.of(FacetSpec.Name.USER));

            assertRefusedBeforeAnyRead(() -> facets.execute(new ComputeFacetsUseCase.Input(AUDIT_INFO, request)));
        }

        @Test
        void should_refuse_a_user_facet_on_authorized_apis_while_the_organization_does_not_display_the_end_user() {
            var request = facetsRequest(List.of(), List.of(), List.of(FacetSpec.Name.USER));

            assertRefusedBeforeAnyRead(() -> facets.executeForApis(AUDIT_INFO, request, AUTHORIZED_APIS));
        }

        @Test
        void should_compute_a_user_facet_while_the_organization_displays_the_end_user() {
            givenTheOrganizationDisplaysTheEndUser();
            var request = facetsRequest(List.of(), List.of(), List.of(FacetSpec.Name.USER));

            facets.execute(new ComputeFacetsUseCase.Input(AUDIT_INFO, request));

            verify(validator).validateFacetsRequest(request);
            verify(contextLoader).load(AUDIT_INFO, AnalyticsScope.MANAGEMENT, ApiDataKind.PER_REQUEST);
        }

        @Test
        void should_not_read_the_setting_for_a_request_naming_no_end_user() {
            givenALoadedScope();
            var request = facetsRequest(List.of(GATEWAY_CONDITION), List.of(GATEWAY_CONDITION), List.of(FacetSpec.Name.API));

            facets.execute(new ComputeFacetsUseCase.Input(AUDIT_INFO, request));
            facets.executeForApis(AUDIT_INFO, request, AUTHORIZED_APIS);

            verifyNoInteractions(parametersQueryService);
        }
    }

    @Nested
    class TimeSeries {

        @Test
        void should_refuse_a_user_condition_while_the_organization_does_not_display_the_end_user() {
            var request = timeSeriesRequest(List.of(USER_CONDITION), List.of(), List.of());

            assertRefusedBeforeAnyRead(() -> timeSeries.execute(new ComputeTimeSeriesUseCase.Input(AUDIT_INFO, request)));
        }

        @Test
        void should_refuse_a_user_per_metric_condition_while_the_organization_does_not_display_the_end_user() {
            var request = timeSeriesRequest(List.of(), List.of(USER_CONDITION), List.of());

            assertRefusedBeforeAnyRead(() -> timeSeries.execute(new ComputeTimeSeriesUseCase.Input(AUDIT_INFO, request)));
        }

        @Test
        void should_refuse_a_user_facet_while_the_organization_does_not_display_the_end_user() {
            var request = timeSeriesRequest(List.of(), List.of(), List.of(FacetSpec.Name.USER));

            assertRefusedBeforeAnyRead(() -> timeSeries.execute(new ComputeTimeSeriesUseCase.Input(AUDIT_INFO, request)));
        }

        @Test
        void should_refuse_a_user_facet_on_authorized_apis_while_the_organization_does_not_display_the_end_user() {
            var request = timeSeriesRequest(List.of(), List.of(), List.of(FacetSpec.Name.USER));

            assertRefusedBeforeAnyRead(() -> timeSeries.executeForApis(AUDIT_INFO, request, AUTHORIZED_APIS));
        }

        @Test
        void should_compute_a_user_facet_while_the_organization_displays_the_end_user() {
            givenTheOrganizationDisplaysTheEndUser();
            var request = timeSeriesRequest(List.of(), List.of(), List.of(FacetSpec.Name.USER));

            timeSeries.execute(new ComputeTimeSeriesUseCase.Input(AUDIT_INFO, request));

            verify(validator).validateTimeSeriesRequest(request);
            verify(contextLoader).load(AUDIT_INFO, AnalyticsScope.MANAGEMENT, ApiDataKind.PER_REQUEST);
        }

        @Test
        void should_not_read_the_setting_for_a_request_naming_no_end_user() {
            givenALoadedScope();
            var request = timeSeriesRequest(List.of(GATEWAY_CONDITION), List.of(GATEWAY_CONDITION), List.of(FacetSpec.Name.API));

            timeSeries.execute(new ComputeTimeSeriesUseCase.Input(AUDIT_INFO, request));
            timeSeries.executeForApis(AUDIT_INFO, request, AUTHORIZED_APIS);

            verifyNoInteractions(parametersQueryService);
        }
    }

    /**
     * The Kafka principal of a native connection identifies its caller as the end user of an HTTP call does: it follows the
     * same organization setting, and the refusal names the field the request used.
     */
    @Nested
    class KafkaPrincipal {

        @Test
        void should_refuse_a_principal_condition_while_the_organization_does_not_display_the_end_user() {
            var request = measuresRequest(List.of(PRINCIPAL_CONDITION), List.of());

            assertRefusedBeforeAnyRead(
                () -> measures.execute(new ComputeMeasuresUseCase.Input(AUDIT_INFO, request)),
                FilterSpec.Name.NATIVE_PRINCIPAL
            );
        }

        @Test
        void should_refuse_a_principal_per_metric_condition_on_authorized_apis_while_the_organization_does_not_display_the_end_user() {
            var request = measuresRequest(List.of(), List.of(PRINCIPAL_CONDITION));

            assertRefusedBeforeAnyRead(
                () -> measures.executeForApis(AUDIT_INFO, request, AUTHORIZED_APIS),
                FilterSpec.Name.NATIVE_PRINCIPAL
            );
        }

        @Test
        void should_refuse_a_principal_facet_while_the_organization_does_not_display_the_end_user() {
            var request = facetsRequest(List.of(), List.of(), List.of(FacetSpec.Name.NATIVE_PRINCIPAL));

            assertRefusedBeforeAnyRead(
                () -> facets.execute(new ComputeFacetsUseCase.Input(AUDIT_INFO, request)),
                FilterSpec.Name.NATIVE_PRINCIPAL
            );
        }

        @Test
        void should_refuse_a_principal_facet_on_authorized_apis_while_the_organization_does_not_display_the_end_user() {
            var request = timeSeriesRequest(List.of(), List.of(), List.of(FacetSpec.Name.NATIVE_PRINCIPAL));

            assertRefusedBeforeAnyRead(
                () -> timeSeries.executeForApis(AUDIT_INFO, request, AUTHORIZED_APIS),
                FilterSpec.Name.NATIVE_PRINCIPAL
            );
        }

        @Test
        void should_refuse_a_condition_on_the_principal_additional_metric_while_the_organization_does_not_display_the_end_user() {
            var request = measuresRequest(List.of(PRINCIPAL_ADDITIONAL_METRIC_CONDITION), List.of());

            assertRefusedBeforeAnyRead(
                () -> measures.execute(new ComputeMeasuresUseCase.Input(AUDIT_INFO, request)),
                FilterSpec.Name.NATIVE_PRINCIPAL
            );
        }

        @Test
        void should_refuse_a_per_metric_condition_on_the_principal_additional_metric_while_the_organization_does_not_display_the_end_user() {
            var request = timeSeriesRequest(List.of(), List.of(PRINCIPAL_ADDITIONAL_METRIC_CONDITION), List.of());

            assertRefusedBeforeAnyRead(
                () -> timeSeries.execute(new ComputeTimeSeriesUseCase.Input(AUDIT_INFO, request)),
                FilterSpec.Name.NATIVE_PRINCIPAL
            );
        }

        @Test
        void should_refuse_a_facet_on_the_principal_additional_metric_while_the_organization_does_not_display_the_end_user() {
            var request = facetsRequest(List.of(), List.of(), List.of(PRINCIPAL_ADDITIONAL_METRIC));

            assertRefusedBeforeAnyRead(
                () -> facets.execute(new ComputeFacetsUseCase.Input(AUDIT_INFO, request)),
                FilterSpec.Name.NATIVE_PRINCIPAL
            );
        }

        @Test
        void should_compute_a_principal_facet_while_the_organization_displays_the_end_user() {
            givenTheOrganizationDisplaysTheEndUser();
            var request = facetsRequest(List.of(PRINCIPAL_CONDITION), List.of(), List.of(FacetSpec.Name.NATIVE_PRINCIPAL));

            facets.execute(new ComputeFacetsUseCase.Input(AUDIT_INFO, request));

            verify(validator).validateFacetsRequest(request);
            verify(contextLoader).load(AUDIT_INFO, AnalyticsScope.MANAGEMENT, ApiDataKind.PER_REQUEST);
        }
    }

    private void assertRefusedBeforeAnyRead(ThrowingCallable compute) {
        assertRefusedBeforeAnyRead(compute, FilterSpec.Name.USER);
    }

    private void assertRefusedBeforeAnyRead(ThrowingCallable compute, FilterSpec.Name refusedFilter) {
        assertThatThrownBy(compute)
            .isInstanceOfSatisfying(InvalidQueryException.class, refusal ->
                assertThat(refusal.getTechnicalCode()).isEqualTo("observability.filter.end_user_not_displayed")
            )
            .hasMessage("Filter '" + refusedFilter.name() + "' needs the organization setting 'logging.user.displayed'");
        verifyNoInteractions(contextLoader, validator, queryContextProvider);
    }

    private void givenTheOrganizationDisplaysTheEndUser() {
        when(
            parametersQueryService.findAsBoolean(
                Key.LOGGING_USER_DISPLAYED,
                new ParameterContext(null, AUDIT_INFO.organizationId(), ParameterReferenceType.ORGANIZATION)
            )
        ).thenReturn(true);
        givenALoadedScope();
    }

    private void givenALoadedScope() {
        when(contextLoader.load(any(), any(), any())).thenReturn(
            new AnalyticsQueryContext(
                AUDIT_INFO,
                new ExecutionContext("org-id", "env-id"),
                AUTHORIZED_APIS,
                Map.of(),
                Map.of(),
                Map.of(),
                Optional.empty()
            )
        );
        when(queryContextProvider.resolve(any(MeasuresRequest.class))).thenReturn(Map.of());
        when(queryContextProvider.resolve(any(FacetsRequest.class))).thenReturn(Map.of());
        when(queryContextProvider.resolve(any(TimeSeriesRequest.class))).thenReturn(Map.of());
    }

    private static MeasuresRequest measuresRequest(List<Filter> filters, List<Filter> metricFilters) {
        return new MeasuresRequest(
            TIME_RANGE,
            filters,
            List.of(new MetricMeasuresRequest(MetricSpec.Name.HTTP_REQUESTS, List.of(MetricSpec.Measure.COUNT), metricFilters))
        );
    }

    private static FacetsRequest facetsRequest(List<Filter> filters, List<Filter> metricFilters, List<FacetName> by) {
        return new FacetsRequest(TIME_RANGE, filters, List.of(httpRequests(metricFilters)), by, null, List.of());
    }

    private static TimeSeriesRequest timeSeriesRequest(List<Filter> filters, List<Filter> metricFilters, List<FacetName> by) {
        return new TimeSeriesRequest(
            TIME_RANGE,
            Duration.ofHours(1).toMillis(),
            filters,
            List.of(httpRequests(metricFilters)),
            by,
            null,
            List.of()
        );
    }

    private static FacetMetricMeasuresRequest httpRequests(List<Filter> metricFilters) {
        return new FacetMetricMeasuresRequest(MetricSpec.Name.HTTP_REQUESTS, List.of(MetricSpec.Measure.COUNT), metricFilters, List.of());
    }
}
