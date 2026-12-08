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

import fixtures.core.model.DashboardWidgetFixtures;
import inmemory.AuditCrudServiceInMemory;
import inmemory.DashboardCrudServiceInMemory;
import inmemory.ParametersQueryServiceInMemory;
import inmemory.UserCrudServiceInMemory;
import io.gravitee.apim.core.analytics_engine.domain_service.AnalyticsQueryValidator;
import io.gravitee.apim.core.analytics_engine.domain_service.EndUserDisplaySettingDomainService;
import io.gravitee.apim.core.analytics_engine.exception.InvalidQueryException;
import io.gravitee.apim.core.analytics_engine.query_service.AnalyticsDefinitionQueryService;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.dashboard.domain_service.DashboardDomainService;
import io.gravitee.apim.core.dashboard.model.Dashboard;
import io.gravitee.apim.core.dashboard.model.DashboardWidget;
import io.gravitee.apim.infra.domain_service.analytics_engine.definition.AnalyticsDefinitionYAMLQueryService;
import io.gravitee.apim.infra.json.jackson.JacksonJsonDiffProcessor;
import io.gravitee.repository.management.model.Parameter;
import io.gravitee.repository.management.model.ParameterReferenceType;
import io.gravitee.rest.api.model.parameters.Key;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class CreateDashboardUseCaseTest {

    private static final String END_USER_REFUSAL =
        "Dashboard widgets name the end user (USER) while the organization setting 'logging.user.displayed' is off: remove them or enable the setting";
    private static final String KAFKA_PRINCIPAL_REFUSAL =
        "Dashboard widgets name the end user (NATIVE_PRINCIPAL) while the organization setting 'logging.user.displayed' is off: remove them or enable the setting";

    private DashboardCrudServiceInMemory dashboardCrudServiceInMemory;
    private AuditCrudServiceInMemory auditCrudServiceInMemory;
    private final ParametersQueryServiceInMemory parameters = new ParametersQueryServiceInMemory();
    private final EndUserDisplaySettingDomainService endUserDisplaySetting = new EndUserDisplaySettingDomainService(parameters);
    private CreateDashboardUseCase useCase;

    private static AuditInfo auditInfo() {
        return AuditInfo.builder()
            .organizationId("org-1")
            .environmentId("env-1")
            .actor(io.gravitee.apim.core.audit.model.AuditActor.builder().userId("user-1").build())
            .build();
    }

    private static DashboardWidget widgetWithMeasuresRequest() {
        return DashboardWidget.builder()
            .id("1")
            .title("Requests")
            .type("stats")
            .layout(DashboardWidget.Layout.builder().cols(1).rows(1).x(0).y(0).build())
            .request(
                DashboardWidget.Request.builder()
                    .type("measures")
                    .timeRange(
                        DashboardWidget.TimeRange.builder()
                            .from(Instant.parse("2025-10-07T06:50:30Z"))
                            .to(Instant.parse("2025-12-07T11:35:30Z"))
                            .build()
                    )
                    .metrics(List.of(DashboardWidget.MetricRequest.builder().name("HTTP_REQUESTS").measures(List.of("COUNT")).build()))
                    .build()
            )
            .build();
    }

    private static DashboardWidget widgetWithFacetsRequestEmptyBy() {
        return DashboardWidget.builder()
            .id("2")
            .title("Facets")
            .type("doughnut")
            .layout(DashboardWidget.Layout.builder().cols(1).rows(1).x(0).y(0).build())
            .request(
                DashboardWidget.Request.builder()
                    .type("facets")
                    .timeRange(
                        DashboardWidget.TimeRange.builder()
                            .from(Instant.parse("2025-10-07T06:50:30Z"))
                            .to(Instant.parse("2025-12-07T11:35:30Z"))
                            .build()
                    )
                    .by(List.of())
                    .metrics(List.of(DashboardWidget.MetricRequest.builder().name("HTTP_REQUESTS").measures(List.of("COUNT")).build()))
                    .build()
            )
            .build();
    }

    @BeforeEach
    void setUp() {
        dashboardCrudServiceInMemory = new DashboardCrudServiceInMemory();
        auditCrudServiceInMemory = new inmemory.AuditCrudServiceInMemory();
        var auditDomainService = new AuditDomainService(
            auditCrudServiceInMemory,
            new UserCrudServiceInMemory(),
            new JacksonJsonDiffProcessor()
        );
        var definitionQueryService = new AnalyticsDefinitionYAMLQueryService();
        var analyticsQueryValidator = new AnalyticsQueryValidator(definitionQueryService);
        var dashboardDomainService = new DashboardDomainService(dashboardCrudServiceInMemory, analyticsQueryValidator);
        useCase = new CreateDashboardUseCase(dashboardDomainService, auditDomainService, endUserDisplaySetting);
    }

    @AfterEach
    void tearDown() {
        dashboardCrudServiceInMemory.reset();
    }

    @Nested
    class HappyPath {

        @Test
        void should_create_dashboard_when_widgets_are_valid() {
            var dashboard = Dashboard.builder().name("My Dashboard").widgets(List.of(widgetWithMeasuresRequest())).build();

            var output = useCase.execute(new CreateDashboardUseCase.Input(dashboard, auditInfo()));

            assertThat(output.dashboard()).isNotNull();
            assertThat(output.dashboard().getName()).isEqualTo("My Dashboard");
            assertThat(output.dashboard().getId()).isNotBlank();
            assertThat(dashboardCrudServiceInMemory.storage()).hasSize(1);
            assertThat(dashboardCrudServiceInMemory.storage().getFirst().getName()).isEqualTo("My Dashboard");
            assertThat(auditCrudServiceInMemory.storage()).hasSize(1);
        }

        @Test
        void should_create_dashboard_when_no_widgets() {
            var dashboard = Dashboard.builder().name("Empty").widgets(List.of()).build();

            var output = useCase.execute(new CreateDashboardUseCase.Input(dashboard, auditInfo()));

            assertThat(output.dashboard().getName()).isEqualTo("Empty");
            assertThat(dashboardCrudServiceInMemory.storage()).hasSize(1);
            assertThat(auditCrudServiceInMemory.storage()).hasSize(1);
        }

        @Test
        void should_create_dashboard_when_widgets_null() {
            var dashboard = Dashboard.builder().name("No widgets").widgets(null).build();

            var output = useCase.execute(new CreateDashboardUseCase.Input(dashboard, auditInfo()));

            assertThat(output.dashboard().getName()).isEqualTo("No widgets");
            assertThat(dashboardCrudServiceInMemory.storage()).hasSize(1);
        }
    }

    @Nested
    class Validation {

        @Test
        void should_throw_when_facets_request_has_empty_by() {
            var dashboard = Dashboard.builder().name("Bad").widgets(List.of(widgetWithFacetsRequestEmptyBy())).build();

            assertThatThrownBy(() -> useCase.execute(new CreateDashboardUseCase.Input(dashboard, auditInfo())))
                .isInstanceOf(InvalidQueryException.class)
                .hasMessageContaining("by clause");
            assertThat(dashboardCrudServiceInMemory.storage()).isEmpty();
        }
    }

    @Nested
    class EndUser {

        @ParameterizedTest
        @MethodSource("fixtures.core.model.DashboardWidgetFixtures#namingTheEndUser")
        void should_refuse_a_widget_naming_the_end_user_while_the_organization_does_not_display_it(DashboardWidget widget) {
            var dashboard = Dashboard.builder().name("Alice").widgets(List.of(widget)).build();

            assertThatThrownBy(() -> useCase.execute(new CreateDashboardUseCase.Input(dashboard, auditInfo()))).isInstanceOfSatisfying(
                InvalidQueryException.class,
                refusal -> {
                    assertThat(refusal.getTechnicalCode()).isEqualTo("observability.filter.end_user_not_displayed");
                    assertThat(refusal.getMessage()).isEqualTo(END_USER_REFUSAL);
                }
            );
            assertThat(dashboardCrudServiceInMemory.storage()).isEmpty();
            assertThat(auditCrudServiceInMemory.storage()).isEmpty();
        }

        @ParameterizedTest
        @MethodSource("fixtures.core.model.DashboardWidgetFixtures#namingTheKafkaPrincipal")
        void should_refuse_a_widget_naming_the_kafka_principal_while_the_organization_does_not_display_the_end_user(
            DashboardWidget widget
        ) {
            var dashboard = Dashboard.builder().name("Alice").widgets(List.of(widget)).build();

            assertThatThrownBy(() -> useCase.execute(new CreateDashboardUseCase.Input(dashboard, auditInfo()))).isInstanceOfSatisfying(
                InvalidQueryException.class,
                refusal -> {
                    assertThat(refusal.getTechnicalCode()).isEqualTo("observability.filter.end_user_not_displayed");
                    assertThat(refusal.getMessage()).isEqualTo(KAFKA_PRINCIPAL_REFUSAL);
                }
            );
            assertThat(dashboardCrudServiceInMemory.storage()).isEmpty();
        }

        /** The end-user check runs before the dashboard's own validation, so a hidden end user is refused first. */
        @Test
        void should_refuse_the_end_user_before_validating_the_dashboard() {
            var dashboard = Dashboard.builder().name(" ").widgets(List.of(DashboardWidgetFixtures.measuresFilteringOnTheEndUser())).build();

            assertThatThrownBy(() -> useCase.execute(new CreateDashboardUseCase.Input(dashboard, auditInfo()))).isInstanceOfSatisfying(
                InvalidQueryException.class,
                refusal -> {
                    assertThat(refusal.getTechnicalCode()).isEqualTo("observability.filter.end_user_not_displayed");
                    assertThat(refusal.getMessage()).isEqualTo(END_USER_REFUSAL);
                }
            );
        }

        @Test
        void should_create_a_widget_naming_the_end_user_while_the_organization_displays_it() {
            givenTheOrganizationDisplaysTheEndUser();
            var dashboard = Dashboard.builder()
                .name("Alice")
                .widgets(List.of(DashboardWidgetFixtures.measuresFilteringOnTheEndUser()))
                .build();

            useCase.execute(new CreateDashboardUseCase.Input(dashboard, auditInfo()));

            assertThat(dashboardCrudServiceInMemory.storage()).hasSize(1);
        }
    }

    private void givenTheOrganizationDisplaysTheEndUser() {
        parameters.initWith(List.of(new Parameter(Key.LOGGING_USER_DISPLAYED.key(), "org-1", ParameterReferenceType.ORGANIZATION, "true")));
    }
}
