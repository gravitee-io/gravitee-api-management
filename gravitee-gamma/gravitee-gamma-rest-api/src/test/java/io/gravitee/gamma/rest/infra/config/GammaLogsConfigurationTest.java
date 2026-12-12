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
package io.gravitee.gamma.rest.infra.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.gravitee.apim.core.analytics.query_service.AnalyticsQueryService;
import io.gravitee.apim.core.api.crud_service.ApiCrudService;
import io.gravitee.apim.core.api_product.query_service.ApiProductQueryService;
import io.gravitee.apim.core.application.crud_service.ApplicationCrudService;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.gateway.query_service.InstanceQueryService;
import io.gravitee.apim.core.log.crud_service.AggregatedMessageLogCrudService;
import io.gravitee.apim.core.log.crud_service.AuthzDecisionLogsCrudService;
import io.gravitee.apim.core.log.crud_service.ConnectionLogsCrudService;
import io.gravitee.apim.core.log.crud_service.GuardrailDecisionLogsCrudService;
import io.gravitee.apim.core.plan.crud_service.PlanCrudService;
import io.gravitee.apim.core.user.domain_service.UserContextLoader;
import io.gravitee.common.util.RelaxedPropertySource;
import io.gravitee.gamma.rest.core.observability.analytics.port.service_provider.ObservabilityAnalyticsDataPort;
import io.gravitee.gamma.rest.core.observability.capabilities.domain_service.LogsReadDomainService;
import io.gravitee.gamma.rest.core.observability.capabilities.use_case.GetObservabilityCapabilitiesUseCase;
import io.gravitee.gamma.rest.core.observability.catalog.port.service_provider.AdditionalMetricGrammarPort;
import io.gravitee.gamma.rest.core.observability.filter.domain_service.EndUserDisplayDomainService;
import io.gravitee.gamma.rest.core.observability.filter.domain_service.ObservabilityFilterValidator;
import io.gravitee.gamma.rest.core.observability.filter.port.service_provider.EndUserDisplayPort;
import io.gravitee.gamma.rest.core.observability.filter.port.service_provider.EntrypointScopeProvider;
import io.gravitee.gamma.rest.core.observability.logs.exception.InvalidLogsExportException;
import io.gravitee.gamma.rest.core.observability.logs.exception.LogsExportForbiddenException;
import io.gravitee.gamma.rest.core.observability.logs.model.ExportLimits;
import io.gravitee.gamma.rest.core.observability.logs.port.service_provider.ExportLimitsPort;
import io.gravitee.gamma.rest.core.observability.logs.port.service_provider.ObservabilityLogsDataPort.AccessibleApi;
import io.gravitee.gamma.rest.core.observability.logs.use_case.SearchObservabilityLogsUseCase;
import io.gravitee.repository.log.v4.api.MetricsRepository;
import io.gravitee.rest.api.service.PermissionService;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;

/** The export settings as {@code gravitee.yml} names them, read by the logs configuration of the module. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class GammaLogsConfigurationTest {

    private static final int RESULT_WINDOW = 10_000;

    private final ObservabilityAnalyticsDataPort analyticsDataPort = mock(ObservabilityAnalyticsDataPort.class);

    @BeforeEach
    void givenACallerWhoReadsTheRequestsOfOneApi() {
        when(analyticsDataPort.loadAccessibleApis(any(), any(), any())).thenReturn(List.of(new AccessibleApi("api-1", "API 1", null)));
    }

    private AnnotationConfigApplicationContext gamma(Map<String, Object> settings) {
        return gamma(new MapPropertySource("gravitee.yml", settings));
    }

    private AnnotationConfigApplicationContext gamma(PropertySource<?> settings) {
        var parent = new AnnotationConfigApplicationContext();
        var metricsRepository = mock(MetricsRepository.class);
        when(metricsRepository.maxResultWindow()).thenReturn(RESULT_WINDOW);
        parent.registerBean(MetricsRepository.class, () -> metricsRepository);
        parent.registerBean(ObservabilityAnalyticsDataPort.class, () -> analyticsDataPort);
        for (var type : List.of(
            AggregatedMessageLogCrudService.class,
            ConnectionLogsCrudService.class,
            AuthzDecisionLogsCrudService.class,
            GuardrailDecisionLogsCrudService.class,
            AnalyticsQueryService.class,
            UserContextLoader.class,
            PlanCrudService.class,
            ApplicationCrudService.class,
            InstanceQueryService.class,
            ApiProductQueryService.class,
            ApiCrudService.class,
            AdditionalMetricGrammarPort.class,
            EndUserDisplayPort.class,
            ObservabilityFilterValidator.class,
            EntrypointScopeProvider.class,
            EndUserDisplayDomainService.class,
            AuditDomainService.class,
            PermissionService.class
        )) {
            registerMock(parent, type);
        }
        parent.refresh();
        var gamma = new AnnotationConfigApplicationContext();
        gamma.setParent(parent);
        gamma.getEnvironment().getPropertySources().addFirst(settings);
        // Both configurations, as GammaObservabilityConfiguration imports them: the logs read rule comes from the scan of
        // the capabilities one.
        gamma.register(GammaLogsConfiguration.class, GammaObservabilityCapabilitiesConfiguration.class);
        gamma.refresh();
        return gamma;
    }

    private static <T> void registerMock(AnnotationConfigApplicationContext context, Class<T> type) {
        context.registerBean(type, () -> mock(type));
    }

    @Test
    void should_hold_ten_thousand_rows_in_pages_of_a_thousand_by_default() {
        try (var gamma = gamma(Map.of())) {
            assertThat(gamma.getBean(ExportLimitsPort.class).exportLimits()).isEqualTo(new ExportLimits(10_000, 1_000, RESULT_WINDOW));
        }
    }

    @Test
    void should_read_both_settings_under_their_gravitee_yml_names() {
        var settings = Map.<String, Object>of("gamma.observability.export.max-rows", "5000", "gamma.observability.export.page-size", "500");

        try (var gamma = gamma(settings)) {
            assertThat(gamma.getBean(ExportLimitsPort.class).exportLimits()).isEqualTo(new ExportLimits(5_000, 500, RESULT_WINDOW));
        }
    }

    /** gravitee-node reads the environment variables this way, once their {@code GRAVITEE_} prefix is dropped. */
    @Test
    void should_read_the_environment_variables_without_the_hyphens_only() {
        var environmentVariables = new RelaxedPropertySource(
            "environment-variables",
            Map.of("GAMMA_OBSERVABILITY_EXPORT_MAXROWS", "5000", "GAMMA_OBSERVABILITY_EXPORT_PAGE_SIZE", "500")
        );

        try (var gamma = gamma(environmentVariables)) {
            assertThat(gamma.getBean(ExportLimitsPort.class).exportLimits()).isEqualTo(new ExportLimits(5_000, 1_000, RESULT_WINDOW));
        }
    }

    @Test
    void should_refuse_the_sixth_page_of_a_thousand_rows_when_an_export_holds_five_thousand() {
        try (var gamma = gamma(Map.of("gamma.observability.export.max-rows", "5000"))) {
            var sixthPage = new SearchObservabilityLogsUseCase.Input(
                "org-1",
                "env-1",
                List.of(),
                Instant.parse("2026-06-10T00:00:00Z"),
                Instant.parse("2026-06-11T00:00:00Z"),
                6,
                1_000,
                true,
                AuditInfo.builder()
                    .organizationId("org-1")
                    .environmentId("env-1")
                    .actor(AuditActor.builder().userId("user-1").build())
                    .build()
            );

            assertThatThrownBy(() -> gamma.getBean(SearchObservabilityLogsUseCase.class).execute(sixthPage))
                .isInstanceOf(InvalidLogsExportException.class)
                .extracting("technicalCode")
                .isEqualTo("observability.export.past_cap");
        }
    }

    @Nested
    class LogsReadRule {

        private static final SearchObservabilityLogsUseCase.Input EXPORT_PAGE = new SearchObservabilityLogsUseCase.Input(
            "org-1",
            "env-1",
            List.of(),
            Instant.parse("2026-06-10T00:00:00Z"),
            Instant.parse("2026-06-11T00:00:00Z"),
            1,
            1_000,
            true,
            AuditInfo.builder().organizationId("org-1").environmentId("env-1").actor(AuditActor.builder().userId("user-1").build()).build()
        );

        @Test
        void should_hand_the_export_gate_and_the_capabilities_the_one_rule_of_the_context() {
            try (var gamma = gamma(Map.of())) {
                assertThat(gamma.getBeansOfType(LogsReadDomainService.class)).hasSize(1);
                assertThat(gamma.getBean(SearchObservabilityLogsUseCase.class)).isNotNull();
                assertThat(gamma.getBean(GetObservabilityCapabilitiesUseCase.class)).isNotNull();
            }
        }

        @Test
        void should_refuse_an_export_page_where_the_capabilities_deny_the_logs() {
            when(analyticsDataPort.loadAccessibleApis(any(), any(), any())).thenReturn(List.of());

            try (var gamma = gamma(Map.of())) {
                var capabilities = gamma
                    .getBean(GetObservabilityCapabilitiesUseCase.class)
                    .execute(new GetObservabilityCapabilitiesUseCase.Input("org-1", "env-1"))
                    .capabilities();

                assertThat(capabilities.logsRead()).isFalse();
                assertThatThrownBy(() -> gamma.getBean(SearchObservabilityLogsUseCase.class).execute(EXPORT_PAGE))
                    .isInstanceOf(LogsExportForbiddenException.class)
                    .extracting("technicalCode")
                    .isEqualTo("observability.export.no_log_access");
            }
        }
    }
}
