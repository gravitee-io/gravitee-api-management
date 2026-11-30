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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import fixtures.core.model.DashboardWidgetFixtures;
import inmemory.DashboardCrudServiceInMemory;
import io.gravitee.apim.core.analytics_engine.domain_service.AnalyticsQueryValidator;
import io.gravitee.apim.core.analytics_engine.domain_service.EndUserDisplaySettingDomainService;
import io.gravitee.apim.core.dashboard.domain_service.DashboardDomainService;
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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ListDashboardsUseCaseTest {

    private static final String ENVIRONMENT_ID = "env-1";
    private static final String ORGANIZATION_ID = "org-1";

    private final ParametersQueryService parametersQueryService = mock(ParametersQueryService.class);

    private final DashboardCrudServiceInMemory dashboardCrudServiceInMemory = new DashboardCrudServiceInMemory();
    private ListDashboardsUseCase listDashboardsUseCase;

    @BeforeEach
    void setUp() {
        var analyticsQueryValidator = new AnalyticsQueryValidator(new AnalyticsDefinitionYAMLQueryService());
        var dashboardDomainService = new DashboardDomainService(dashboardCrudServiceInMemory, analyticsQueryValidator);
        listDashboardsUseCase = new ListDashboardsUseCase(
            dashboardDomainService,
            new EndUserDisplaySettingDomainService(parametersQueryService)
        );
    }

    @AfterEach
    void tearDown() {
        dashboardCrudServiceInMemory.reset();
    }

    @Test
    void should_return_dashboards_for_environment() {
        var dashboard1 = Dashboard.builder().id("d1").environmentId(ENVIRONMENT_ID).name("Dashboard 1").build();
        var dashboard2 = Dashboard.builder().id("d2").environmentId(ENVIRONMENT_ID).name("Dashboard 2").build();
        dashboardCrudServiceInMemory.initWith(List.of(dashboard1, dashboard2));

        var output = listDashboardsUseCase.execute(new ListDashboardsUseCase.Input(ORGANIZATION_ID, ENVIRONMENT_ID));

        assertThat(output.dashboards()).containsExactly(dashboard1, dashboard2);
    }

    @Test
    void should_return_empty_list_when_no_dashboards() {
        var output = listDashboardsUseCase.execute(new ListDashboardsUseCase.Input(ORGANIZATION_ID, ENVIRONMENT_ID));

        assertThat(output.dashboards()).isEmpty();
    }

    @Test
    void should_only_return_dashboards_for_requested_environment() {
        var dashboard1 = Dashboard.builder().id("d1").environmentId(ENVIRONMENT_ID).name("Dashboard 1").build();
        var dashboard2 = Dashboard.builder().id("d2").environmentId("other-env").name("Dashboard 2").build();
        dashboardCrudServiceInMemory.initWith(List.of(dashboard1, dashboard2));

        var output = listDashboardsUseCase.execute(new ListDashboardsUseCase.Input(ORGANIZATION_ID, ENVIRONMENT_ID));

        assertThat(output.dashboards()).containsExactly(dashboard1);
    }

    @Nested
    class EndUser {

        @Test
        void should_mask_the_end_user_values_while_the_organization_does_not_display_them() {
            var plain = Dashboard.builder().id("d1").environmentId(ENVIRONMENT_ID).name("Plain").build();
            dashboardCrudServiceInMemory.initWith(List.of(plain, aDashboardFilteringOnTheEndUser("d2")));

            var dashboards = listDashboardsUseCase.execute(new ListDashboardsUseCase.Input(ORGANIZATION_ID, ENVIRONMENT_ID)).dashboards();

            assertThat(dashboards.getFirst()).isEqualTo(plain);
            assertThat(endUserValues(dashboards.get(1))).isNotEmpty().allMatch(Objects::isNull);
        }

        @Test
        void should_return_the_end_user_values_while_the_organization_displays_them() {
            givenTheOrganizationDisplaysTheEndUser();
            var stored = aDashboardFilteringOnTheEndUser("d1");
            dashboardCrudServiceInMemory.initWith(List.of(stored));

            var dashboards = listDashboardsUseCase.execute(new ListDashboardsUseCase.Input(ORGANIZATION_ID, ENVIRONMENT_ID)).dashboards();

            assertThat(dashboards).containsExactly(stored);
        }

        @Test
        void should_not_read_the_setting_when_no_dashboard_holds_end_user_values() {
            dashboardCrudServiceInMemory.initWith(
                List.of(Dashboard.builder().id("d1").environmentId(ENVIRONMENT_ID).name("Plain").build())
            );

            listDashboardsUseCase.execute(new ListDashboardsUseCase.Input(ORGANIZATION_ID, ENVIRONMENT_ID));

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
        var requests = dashboard.getWidgets().stream().map(DashboardWidget::getRequest).toList();
        var requestFilters = requests.stream().flatMap(request -> Stream.ofNullable(request.getFilters()).flatMap(List::stream));
        var metricFilters = requests
            .stream()
            .flatMap(request -> Stream.ofNullable(request.getMetrics()).flatMap(List::stream))
            .flatMap(metric -> Stream.ofNullable(metric.getFilters()).flatMap(List::stream));
        return Stream.concat(requestFilters, metricFilters)
            .filter(filter -> "USER".equals(filter.getName()))
            .map(DashboardWidget.Filter::getValue);
    }
}
