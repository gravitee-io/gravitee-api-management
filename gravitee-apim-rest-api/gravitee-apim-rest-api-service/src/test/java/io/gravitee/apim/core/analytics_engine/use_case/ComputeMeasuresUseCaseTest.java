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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import fixtures.core.model.AuditInfoFixtures;
import io.gravitee.apim.core.analytics.model.ApiDataKind;
import io.gravitee.apim.core.analytics_engine.domain_service.AnalyticsQueryContextLoaderResolver;
import io.gravitee.apim.core.analytics_engine.domain_service.AnalyticsQueryValidator;
import io.gravitee.apim.core.analytics_engine.domain_service.EndUserDisplaySettingDomainService;
import io.gravitee.apim.core.analytics_engine.domain_service.QueryFilterTransformer;
import io.gravitee.apim.core.analytics_engine.domain_service.UnitEnrichmentPostProcessor;
import io.gravitee.apim.core.analytics_engine.model.*;
import io.gravitee.apim.core.analytics_engine.model.AnalyticsScope;
import io.gravitee.apim.core.analytics_engine.query_service.AnalyticsEngineQueryService;
import io.gravitee.apim.core.analytics_engine.service_provider.AnalyticsQueryContextProvider;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.observability.model.FilterOperator;
import io.gravitee.apim.infra.domain_service.analytics_engine.processors.ApplicationScopeFilterTransformer;
import io.gravitee.rest.api.service.common.ExecutionContext;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@ExtendWith(MockitoExtension.class)
class ComputeMeasuresUseCaseTest {

    private static final AuditInfo AUDIT_INFO = AuditInfoFixtures.anAuditInfo("org-id", "env-id", "user-id");

    private static final ExecutionContext EXECUTION_CONTEXT = new ExecutionContext("org-id", "env-id");

    private static final AnalyticsQueryContext ANALYTICS_CONTEXT = new AnalyticsQueryContext(
        AUDIT_INFO,
        EXECUTION_CONTEXT,
        Set.of("api-1", "api-2"),
        Map.of("api-1", "My API 1", "api-2", "My API 2"),
        Map.of(),
        Map.of(),
        Optional.empty()
    );

    @Mock
    private AnalyticsQueryContextProvider queryContextProvider;

    @Mock
    private AnalyticsQueryValidator validator;

    @Mock
    private AnalyticsQueryContextLoaderResolver contextLoader;

    @Mock
    private EndUserDisplaySettingDomainService endUserDisplaySetting;

    @Mock
    private UnitEnrichmentPostProcessor unitEnrichmentPostProcessor;

    @Mock
    private QueryFilterTransformer transformer1;

    @Mock
    private QueryFilterTransformer transformer2;

    @Mock
    private AnalyticsEngineQueryService queryService;

    @BeforeEach
    void setUp() {
        when(contextLoader.load(any(), any(), any())).thenReturn(ANALYTICS_CONTEXT);
        when(unitEnrichmentPostProcessor.enrichUnits(any(MeasuresResponse.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void should_load_context_from_audit_info() {
        var useCase = new ComputeMeasuresUseCase(
            queryContextProvider,
            validator,
            List.of(),
            unitEnrichmentPostProcessor,
            contextLoader,
            endUserDisplaySetting
        );
        var request = aMeasuresRequest();

        when(queryContextProvider.resolve(request)).thenReturn(Map.of());

        useCase.execute(new ComputeMeasuresUseCase.Input(AUDIT_INFO, request));

        verify(contextLoader).load(AUDIT_INFO, AnalyticsScope.MANAGEMENT, ApiDataKind.AGGREGATES);
    }

    @Test
    void should_load_the_apis_whose_requests_the_user_reads_when_a_condition_identifies_a_caller() {
        var useCase = new ComputeMeasuresUseCase(
            queryContextProvider,
            validator,
            List.of(),
            unitEnrichmentPostProcessor,
            contextLoader,
            endUserDisplaySetting
        );
        var request = aMeasuresRequest().withFilters(List.of(new Filter(FilterSpec.Name.CONSUMER_IP, FilterOperator.EQ, "10.0.0.1")));

        when(queryContextProvider.resolve(request)).thenReturn(Map.of());

        useCase.execute(new ComputeMeasuresUseCase.Input(AUDIT_INFO, request));

        verify(contextLoader).load(AUDIT_INFO, AnalyticsScope.MANAGEMENT, ApiDataKind.PER_REQUEST);
    }

    @Test
    void should_forward_input_scope_to_context_loader() {
        var useCase = new ComputeMeasuresUseCase(
            queryContextProvider,
            validator,
            List.of(),
            unitEnrichmentPostProcessor,
            contextLoader,
            endUserDisplaySetting
        );
        var request = aMeasuresRequest();

        when(queryContextProvider.resolve(request)).thenReturn(Map.of());

        useCase.execute(new ComputeMeasuresUseCase.Input(AUDIT_INFO, request, AnalyticsScope.PORTAL));

        verify(contextLoader).load(AUDIT_INFO, AnalyticsScope.PORTAL, ApiDataKind.AGGREGATES);
    }

    @Test
    void should_apply_transformer_filters_to_query() {
        var apiFilter = new Filter(FilterSpec.Name.API, FilterOperator.IN, Set.of("api-1"));
        when(transformer1.transform(eq(ANALYTICS_CONTEXT), any())).thenReturn(List.of(apiFilter));

        var useCase = new ComputeMeasuresUseCase(
            queryContextProvider,
            validator,
            List.of(transformer1),
            unitEnrichmentPostProcessor,
            contextLoader,
            endUserDisplaySetting
        );
        var request = aMeasuresRequest();

        when(queryContextProvider.resolve(request)).thenReturn(Map.of(queryService, request));
        when(queryService.searchMeasures(any(), any())).thenReturn(new MeasuresResponse(List.of()));

        useCase.execute(new ComputeMeasuresUseCase.Input(AUDIT_INFO, request));

        var requestCaptor = ArgumentCaptor.forClass(MeasuresRequest.class);
        verify(queryService).searchMeasures(eq(EXECUTION_CONTEXT), requestCaptor.capture());

        assertThat(requestCaptor.getValue().filters()).contains(apiFilter);
    }

    @Test
    void should_chain_filters_from_multiple_transformers() {
        var filter1 = new Filter(FilterSpec.Name.API, FilterOperator.IN, Set.of("api-1"));
        var filter2 = new Filter(FilterSpec.Name.APPLICATION, FilterOperator.IN, Set.of("app-1"));

        when(transformer1.transform(eq(ANALYTICS_CONTEXT), any())).thenReturn(List.of(filter1));
        when(transformer2.transform(eq(ANALYTICS_CONTEXT), any())).thenReturn(List.of(filter1, filter2));

        var useCase = new ComputeMeasuresUseCase(
            queryContextProvider,
            validator,
            List.of(transformer1, transformer2),
            unitEnrichmentPostProcessor,
            contextLoader,
            endUserDisplaySetting
        );
        var request = aMeasuresRequest();

        when(queryContextProvider.resolve(request)).thenReturn(Map.of(queryService, request));
        when(queryService.searchMeasures(any(), any())).thenReturn(new MeasuresResponse(List.of()));

        useCase.execute(new ComputeMeasuresUseCase.Input(AUDIT_INFO, request));

        var requestCaptor = ArgumentCaptor.forClass(MeasuresRequest.class);
        verify(queryService).searchMeasures(eq(EXECUTION_CONTEXT), requestCaptor.capture());

        assertThat(requestCaptor.getValue().filters()).containsExactly(filter1, filter2);
    }

    @Test
    void should_pass_request_filters_to_transformer() {
        when(transformer1.transform(any(), any())).thenAnswer(inv -> inv.getArgument(1));

        var useCase = new ComputeMeasuresUseCase(
            queryContextProvider,
            validator,
            List.of(transformer1),
            unitEnrichmentPostProcessor,
            contextLoader,
            endUserDisplaySetting
        );
        var request = aMeasuresRequest();

        when(queryContextProvider.resolve(request)).thenReturn(Map.of(queryService, request));
        when(queryService.searchMeasures(any(), any())).thenReturn(new MeasuresResponse(List.of()));

        useCase.execute(new ComputeMeasuresUseCase.Input(AUDIT_INFO, request));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Filter>> filtersCaptor = ArgumentCaptor.forClass(List.class);
        verify(transformer1).transform(eq(ANALYTICS_CONTEXT), filtersCaptor.capture());

        assertThat(filtersCaptor.getValue()).isEqualTo(request.filters());
    }

    @Test
    void should_merge_responses_from_multiple_services() {
        var service1 = mock(AnalyticsEngineQueryService.class);
        var service2 = mock(AnalyticsEngineQueryService.class);

        var measure1 = new MetricMeasuresResponse(
            MetricSpec.Name.HTTP_REQUESTS,
            null,
            List.of(new Measure(MetricSpec.Measure.COUNT, 42)),
            List.of()
        );
        var measure2 = new MetricMeasuresResponse(
            MetricSpec.Name.MESSAGES,
            null,
            List.of(new Measure(MetricSpec.Measure.COUNT, 10)),
            List.of()
        );

        when(service1.searchMeasures(any(), any())).thenReturn(new MeasuresResponse(List.of(measure1)));
        when(service2.searchMeasures(any(), any())).thenReturn(new MeasuresResponse(List.of(measure2)));

        var useCase = new ComputeMeasuresUseCase(
            queryContextProvider,
            validator,
            List.of(),
            unitEnrichmentPostProcessor,
            contextLoader,
            endUserDisplaySetting
        );
        var request = aMeasuresRequest();

        var request1 = new MeasuresRequest(request.timeRange(), request.filters(), List.of(request.metrics().getFirst()));
        var request2 = new MeasuresRequest(
            request.timeRange(),
            request.filters(),
            List.of(new MetricMeasuresRequest(MetricSpec.Name.MESSAGES, List.of(MetricSpec.Measure.COUNT)))
        );

        when(queryContextProvider.resolve(request)).thenReturn(Map.of(service1, request1, service2, request2));

        var output = useCase.execute(new ComputeMeasuresUseCase.Input(AUDIT_INFO, request));

        assertThat(output.response().metrics()).containsExactlyInAnyOrder(measure1, measure2);
    }

    @Test
    void should_restrict_the_request_and_metric_filters_of_a_portal_query_to_the_applications_of_the_context() {
        var portalContext = new AnalyticsQueryContext(
            AUDIT_INFO,
            EXECUTION_CONTEXT,
            Set.of("api-1"),
            Map.of(),
            Map.of(),
            Map.of(),
            Optional.of(Set.of("app-1"))
        );
        when(contextLoader.load(any(), any(), any())).thenReturn(portalContext);
        var useCase = new ComputeMeasuresUseCase(
            queryContextProvider,
            validator,
            List.of(new ApplicationScopeFilterTransformer()),
            unitEnrichmentPostProcessor,
            contextLoader,
            endUserDisplaySetting
        );
        var metricFilter = new Filter(FilterSpec.Name.HTTP_METHOD, FilterOperator.EQ, "GET");
        var request = new MeasuresRequest(
            aMeasuresRequest().timeRange(),
            List.of(),
            List.of(new MetricMeasuresRequest(MetricSpec.Name.HTTP_REQUESTS, List.of(MetricSpec.Measure.COUNT), List.of(metricFilter)))
        );
        when(queryContextProvider.resolve(request)).thenReturn(Map.of(queryService, request));
        when(queryService.searchMeasures(any(), any())).thenReturn(new MeasuresResponse(List.of()));

        useCase.execute(new ComputeMeasuresUseCase.Input(AUDIT_INFO, request, AnalyticsScope.PORTAL));

        var requestCaptor = ArgumentCaptor.forClass(MeasuresRequest.class);
        verify(queryService).searchMeasures(eq(EXECUTION_CONTEXT), requestCaptor.capture());
        var applicationScope = new Filter(FilterSpec.Name.APPLICATION, FilterOperator.IN, Set.of("app-1"));
        assertThat(requestCaptor.getValue().filters()).containsExactly(applicationScope);
        assertThat(requestCaptor.getValue().metrics().getFirst().filters()).containsExactly(metricFilter, applicationScope);
    }

    private static MeasuresRequest aMeasuresRequest() {
        return new MeasuresRequest(
            new TimeRange(Instant.parse("2025-01-01T00:00:00Z"), Instant.parse("2025-01-02T00:00:00Z")),
            List.of(),
            List.of(new MetricMeasuresRequest(MetricSpec.Name.HTTP_REQUESTS, List.of(MetricSpec.Measure.COUNT)))
        );
    }
}
