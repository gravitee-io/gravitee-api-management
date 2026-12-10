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
package io.gravitee.apim.core.dashboard.use_case;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import fixtures.core.model.DashboardWidgetFixtures;
import inmemory.DashboardCrudServiceInMemory;
import io.gravitee.apim.core.analytics_engine.domain_service.AnalyticsQueryValidator;
import io.gravitee.apim.core.analytics_engine.domain_service.EndUserDisplaySettingDomainService;
import io.gravitee.apim.core.dashboard.domain_service.DashboardDomainService;
import io.gravitee.apim.core.dashboard.exception.DashboardNotFoundException;
import io.gravitee.apim.core.dashboard.model.Dashboard;
import io.gravitee.apim.core.dashboard.model.DashboardWidget;
import io.gravitee.apim.core.parameters.model.ParameterContext;
import io.gravitee.apim.core.parameters.query_service.ParametersQueryService;
import io.gravitee.apim.infra.domain_service.analytics_engine.definition.AnalyticsDefinitionYAMLQueryService;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.parameters.ParameterReferenceType;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class GetDashboardUseCaseTest {

    private static final String DASHBOARD_ID = "dashboard-id";
    private static final String ORGANIZATION_ID = "org-1";

    private final ParametersQueryService parametersQueryService = mock(ParametersQueryService.class);

    private final DashboardCrudServiceInMemory dashboardCrudServiceInMemory = new DashboardCrudServiceInMemory();
    private GetDashboardUseCase useCase;

    @BeforeEach
    void setUp() {
        var analyticsQueryValidator = new AnalyticsQueryValidator(new AnalyticsDefinitionYAMLQueryService());
        useCase = new GetDashboardUseCase(
            new DashboardDomainService(dashboardCrudServiceInMemory, analyticsQueryValidator),
            new EndUserDisplaySettingDomainService(parametersQueryService)
        );
    }

    @Test
    void should_return_dashboard_of_the_environment() {
        var dashboard = Dashboard.builder().id(DASHBOARD_ID).environmentId("env-1").name("Mine").build();
        dashboardCrudServiceInMemory.initWith(List.of(dashboard));

        var output = useCase.execute(new GetDashboardUseCase.Input(ORGANIZATION_ID, "env-1", DASHBOARD_ID));

        assertThat(output.dashboard()).isEqualTo(dashboard);
    }

    @Test
    void should_throw_when_dashboard_belongs_to_another_environment() {
        dashboardCrudServiceInMemory.initWith(
            List.of(Dashboard.builder().id(DASHBOARD_ID).environmentId("other-env").name("Foreign").build())
        );

        assertThatThrownBy(() -> useCase.execute(new GetDashboardUseCase.Input(ORGANIZATION_ID, "env-1", DASHBOARD_ID))).isInstanceOf(
            DashboardNotFoundException.class
        );
    }

    @Nested
    class EndUser {

        @Test
        void should_mask_the_end_user_values_while_the_organization_does_not_display_them() {
            dashboardCrudServiceInMemory.initWith(List.of(aDashboardFilteringOnTheEndUser(DASHBOARD_ID)));

            var dashboard = useCase.execute(new GetDashboardUseCase.Input(ORGANIZATION_ID, "env-1", DASHBOARD_ID)).dashboard();

            assertThat(endUserValues(dashboard)).isNotEmpty().allMatch(Objects::isNull);
            assertThat(dashboard.getWidgets()).hasSameSizeAs(DashboardWidgetFixtures.namingTheEndUser());
        }

        @Test
        void should_mask_the_kafka_principal_values_while_the_organization_does_not_display_end_users() {
            dashboardCrudServiceInMemory.initWith(
                List.of(
                    Dashboard.builder()
                        .id(DASHBOARD_ID)
                        .environmentId("env-1")
                        .name("Orders")
                        .widgets(DashboardWidgetFixtures.namingTheKafkaPrincipal())
                        .build()
                )
            );

            var dashboard = useCase.execute(new GetDashboardUseCase.Input(ORGANIZATION_ID, "env-1", DASHBOARD_ID)).dashboard();

            assertThat(filterValues(dashboard, "NATIVE_PRINCIPAL")).isNotEmpty().allMatch(Objects::isNull);
        }

        @Test
        void should_return_the_end_user_values_while_the_organization_displays_them() {
            givenTheOrganizationDisplaysTheEndUser();
            var stored = aDashboardFilteringOnTheEndUser(DASHBOARD_ID);
            dashboardCrudServiceInMemory.initWith(List.of(stored));

            var dashboard = useCase.execute(new GetDashboardUseCase.Input(ORGANIZATION_ID, "env-1", DASHBOARD_ID)).dashboard();

            assertThat(dashboard).isEqualTo(stored);
        }

        @Test
        void should_not_read_the_setting_for_a_dashboard_without_end_user_values() {
            dashboardCrudServiceInMemory.initWith(
                List.of(Dashboard.builder().id(DASHBOARD_ID).environmentId("env-1").name("Mine").build())
            );

            useCase.execute(new GetDashboardUseCase.Input(ORGANIZATION_ID, "env-1", DASHBOARD_ID));

            verifyNoInteractions(parametersQueryService);
        }
    }

    private void givenTheOrganizationDisplaysTheEndUser() {
        when(
            parametersQueryService.findAsBoolean(
                Key.LOGGING_USER_DISPLAYED,
                new ParameterContext(null, ORGANIZATION_ID, ParameterReferenceType.ORGANIZATION)
            )
        ).thenReturn(true);
    }

    private static Dashboard aDashboardFilteringOnTheEndUser(String id) {
        return Dashboard.builder().id(id).environmentId("env-1").name("Alice").widgets(DashboardWidgetFixtures.namingTheEndUser()).build();
    }

    private static Stream<Object> endUserValues(Dashboard dashboard) {
        return filterValues(dashboard, "USER");
    }

    private static Stream<Object> filterValues(Dashboard dashboard, String filterName) {
        var requests = dashboard.getWidgets().stream().map(DashboardWidget::getRequest).toList();
        var requestFilters = requests.stream().flatMap(request -> Stream.ofNullable(request.getFilters()).flatMap(List::stream));
        var metricFilters = requests
            .stream()
            .flatMap(request -> Stream.ofNullable(request.getMetrics()).flatMap(List::stream))
            .flatMap(metric -> Stream.ofNullable(metric.getFilters()).flatMap(List::stream));
        return Stream.concat(requestFilters, metricFilters)
            .filter(filter -> filterName.equals(filter.getName()))
            .map(DashboardWidget.Filter::getValue);
    }
}
