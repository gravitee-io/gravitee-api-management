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
package io.gravitee.rest.api.management.v2.rest.resource.analytics.dashboards;

import static io.gravitee.common.http.HttpStatusCode.BAD_REQUEST_400;
import static io.gravitee.common.http.HttpStatusCode.FORBIDDEN_403;
import static io.gravitee.common.http.HttpStatusCode.NOT_FOUND_404;
import static io.gravitee.common.http.HttpStatusCode.NO_CONTENT_204;
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static jakarta.ws.rs.client.Entity.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import fixtures.DashboardFixtures;
import fixtures.core.model.DashboardWidgetFixtures;
import inmemory.DashboardCrudServiceInMemory;
import io.gravitee.apim.core.dashboard.model.Dashboard;
import io.gravitee.repository.management.model.Parameter;
import io.gravitee.repository.management.model.ParameterReferenceType;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.ArrayFilter;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.FacetName;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.Filter;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.FilterName;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.MetricName;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.NumberFilter;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.Operator;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.StringFilter;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.WidgetRequest;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.WidgetType;
import io.gravitee.rest.api.management.v2.rest.resource.AbstractResourceTest;
import io.gravitee.rest.api.model.EnvironmentEntity;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.common.GraviteeContext;
import jakarta.inject.Inject;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.client.WebTarget;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.core.SecurityContext;
import java.security.Principal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.glassfish.jersey.server.ResourceConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mockito;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class DashboardResourceTest extends AbstractResourceTest {

    private static final String ENVIRONMENT = "my-env";
    private static final String DASHBOARD_ID = "dashboard-123";
    private static final String NON_EXISTENT_ID = "non-existent-id";
    private static final String FOREIGN_ENVIRONMENT = "another-env";
    private static final String FOREIGN_DASHBOARD_ID = "foreign-dashboard";

    @Inject
    private DashboardCrudServiceInMemory dashboardCrudServiceInMemory;

    @Override
    protected String contextPath() {
        return "/environments/" + ENVIRONMENT + "/analytics/dashboards";
    }

    @Override
    protected void decorate(ResourceConfig resourceConfig) {
        resourceConfig.register(
            (ContainerRequestFilter) requestContext ->
                requestContext.setSecurityContext(
                    new SecurityContext() {
                        @Override
                        public Principal getUserPrincipal() {
                            var userDetails = new io.gravitee.rest.api.management.v2.rest.UserDetails(USER_NAME, "", List.of());
                            userDetails.setOrganizationId(ORGANIZATION);
                            var principal = new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                                userDetails,
                                new Object()
                            );
                            org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(principal);
                            return principal;
                        }

                        @Override
                        public boolean isUserInRole(String string) {
                            return false;
                        }

                        @Override
                        public boolean isSecure() {
                            return true;
                        }

                        @Override
                        public String getAuthenticationScheme() {
                            return "BASIC";
                        }
                    }
                ),
            5
        );
        resourceConfig.register(GraviteeContextRequestFilter.class);
        var mockResponse = Mockito.mock(HttpServletResponse.class);
        resourceConfig.register(
            new org.glassfish.hk2.utilities.binding.AbstractBinder() {
                @Override
                protected void configure() {
                    bind(mockResponse).to(HttpServletResponse.class);
                }
            }
        );
    }

    private WebTarget target;

    @BeforeEach
    void init() {
        super.setUp();
        GraviteeContext.cleanContext();

        EnvironmentEntity environmentEntity = EnvironmentEntity.builder().id(ENVIRONMENT).organizationId(ORGANIZATION).build();
        when(environmentService.findByOrgAndIdOrHrid(ORGANIZATION, ENVIRONMENT)).thenReturn(environmentEntity);

        GraviteeContext.setCurrentEnvironment(ENVIRONMENT);
        GraviteeContext.setCurrentOrganization(ORGANIZATION);

        target = rootTarget().path(DASHBOARD_ID);

        dashboardCrudServiceInMemory.initWith(
            List.of(
                DashboardFixtures.aDashboard(DASHBOARD_ID, ENVIRONMENT, USER_NAME),
                DashboardFixtures.aDashboard(FOREIGN_DASHBOARD_ID, FOREIGN_ENVIRONMENT, "another-user")
            )
        );
    }

    private Dashboard storedForeignDashboard() {
        return dashboardCrudServiceInMemory.findByIdAndEnvironmentId(FOREIGN_DASHBOARD_ID, FOREIGN_ENVIRONMENT).orElseThrow();
    }

    @AfterEach
    public void tearDown() {
        super.tearDown();
        GraviteeContext.cleanContext();
        dashboardCrudServiceInMemory.reset();
    }

    @Nested
    class GetDashboardTest {

        @Test
        void should_get_dashboard() {
            var response = target.request().get();

            assertThat(response.getStatus()).isEqualTo(OK_200);

            var result = response.readEntity(io.gravitee.rest.api.management.v2.rest.model.analytics.engine.Dashboard.class);

            assertAll(
                () -> assertThat(result.getId()).isEqualTo(DASHBOARD_ID),
                () -> assertThat(result.getName()).isEqualTo("My Dashboard"),
                () -> assertThat(result.getCreatedBy()).isEqualTo(USER_NAME),
                () -> assertThat(result.getLabels()).isEqualTo(Map.of("team", "apim")),
                () -> assertThat(result.getWidgets()).hasSize(3)
            );

            var statsWidget = result.getWidgets().getFirst();

            assertAll(
                () -> assertThat(statsWidget.getId()).isEqualTo("1"),
                () -> assertThat(statsWidget.getTitle()).isEqualTo("Requests"),
                () -> assertThat(statsWidget.getType()).isEqualTo(WidgetType.STATS),
                () -> assertThat(statsWidget.getLayout().getCols()).isEqualTo(1),
                () -> assertThat(statsWidget.getLayout().getRows()).isEqualTo(1),
                () -> assertThat(statsWidget.getLayout().getX()).isEqualTo(0),
                () -> assertThat(statsWidget.getLayout().getY()).isEqualTo(0),
                () -> assertThat(statsWidget.getRequest().getType()).isEqualTo(WidgetRequest.TypeEnum.MEASURES),
                () -> assertThat(statsWidget.getRequest().getTimeRange().getFrom()).isEqualTo(OffsetDateTime.parse("2025-10-07T06:50:30Z")),
                () -> assertThat(statsWidget.getRequest().getTimeRange().getTo()).isEqualTo(OffsetDateTime.parse("2025-12-07T11:35:30Z")),
                () -> assertThat(statsWidget.getRequest().getMetrics()).hasSize(1),
                () -> assertThat(statsWidget.getRequest().getMetrics().getFirst().getName()).isEqualTo(MetricName.HTTP_REQUESTS)
            );

            var doughnutWidget = result.getWidgets().get(1);

            assertAll(
                () -> assertThat(doughnutWidget.getId()).isEqualTo("2"),
                () -> assertThat(doughnutWidget.getTitle()).isEqualTo("HTTP Statuses"),
                () -> assertThat(doughnutWidget.getType()).isEqualTo(WidgetType.DOUGHNUT),
                () -> assertThat(doughnutWidget.getLayout().getCols()).isEqualTo(1),
                () -> assertThat(doughnutWidget.getLayout().getRows()).isEqualTo(2),
                () -> assertThat(doughnutWidget.getRequest().getType()).isEqualTo(WidgetRequest.TypeEnum.FACETS),
                () -> assertThat(doughnutWidget.getRequest().getBy()).containsExactly(FacetName.HTTP_STATUS_CODE_GROUP),
                () -> assertThat(doughnutWidget.getRequest().getMetrics().getFirst().getName()).isEqualTo(MetricName.HTTP_REQUESTS)
            );

            var lineWidget = result.getWidgets().get(2);

            assertAll(
                () -> assertThat(lineWidget.getId()).isEqualTo("3"),
                () -> assertThat(lineWidget.getTitle()).isEqualTo("Top APIs"),
                () -> assertThat(lineWidget.getType()).isEqualTo(WidgetType.TIME_SERIES_LINE),
                () -> assertThat(lineWidget.getLayout().getCols()).isEqualTo(3),
                () -> assertThat(lineWidget.getLayout().getRows()).isEqualTo(2),
                () -> assertThat(lineWidget.getRequest().getType()).isEqualTo(WidgetRequest.TypeEnum.FACETS),
                () -> assertThat(lineWidget.getRequest().getBy()).containsExactly(FacetName.API),
                () -> assertThat(lineWidget.getRequest().getLimit()).isEqualTo(5),
                () -> assertThat(lineWidget.getRequest().getMetrics().getFirst().getName()).isEqualTo(MetricName.HTTP_REQUESTS)
            );
        }

        @Test
        void should_get_dashboard_with_filters() {
            dashboardCrudServiceInMemory.reset();
            dashboardCrudServiceInMemory.initWith(List.of(DashboardFixtures.aDashboardWithFilters(DASHBOARD_ID, ENVIRONMENT, USER_NAME)));

            var response = target.request().get();

            assertThat(response.getStatus()).isEqualTo(OK_200);

            var result = response.readEntity(io.gravitee.rest.api.management.v2.rest.model.analytics.engine.Dashboard.class);
            var widget = result.getWidgets().getFirst();
            var requestFilters = widget.getRequest().getFilters();
            assertThat(requestFilters).hasSize(2);

            var stringFilter = (StringFilter) requestFilters.getFirst().getActualInstance();
            assertAll(
                () -> assertThat(stringFilter.getName()).isEqualTo(FilterName.API),
                () -> assertThat(stringFilter.getOperator()).isEqualTo(Operator.EQ),
                () -> assertThat(stringFilter.getValue()).isEqualTo("my-api")
            );

            var arrayFilter = (ArrayFilter) requestFilters.get(1).getActualInstance();
            assertAll(
                () -> assertThat(arrayFilter.getName()).isEqualTo(FilterName.HTTP_STATUS_CODE_GROUP),
                () -> assertThat(arrayFilter.getOperator()).isEqualTo(Operator.IN),
                () -> assertThat(arrayFilter.getValue()).containsExactly("2xx", "4xx")
            );

            var metricFilters = widget.getRequest().getMetrics().getFirst().getFilters();
            assertThat(metricFilters).hasSize(1);

            var numberFilter = (NumberFilter) metricFilters.getFirst().getActualInstance();
            assertAll(
                () -> assertThat(numberFilter.getName()).isEqualTo(FilterName.HTTP_STATUS),
                () -> assertThat(numberFilter.getOperator()).isEqualTo(Operator.GTE),
                () -> assertThat(numberFilter.getValue()).isEqualTo(200)
            );
        }

        @Test
        void should_return_404_when_dashboard_not_found() {
            var response = rootTarget().path(NON_EXISTENT_ID).request().get();

            assertThat(response.getStatus()).isEqualTo(NOT_FOUND_404);
        }

        @Test
        void should_return_404_when_dashboard_belongs_to_another_environment() {
            var response = rootTarget().path(FOREIGN_DASHBOARD_ID).request().get();

            assertThat(response.getStatus()).isEqualTo(NOT_FOUND_404);
        }

        @Test
        void should_return_403_if_incorrect_permissions() {
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.ENVIRONMENT_DASHBOARD,
                    ENVIRONMENT,
                    RolePermissionAction.READ
                )
            ).thenReturn(false);
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.ENVIRONMENT_API,
                    ENVIRONMENT,
                    RolePermissionAction.READ
                )
            ).thenReturn(false);
            when(membershipService.getMembershipsByMemberAndReference(any(), any(), any())).thenReturn(Set.of());

            var response = target.request().get();

            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
        }
    }

    @Nested
    class UpdateDashboardTest {

        @Test
        void should_update_dashboard() {
            var response = target.request().put(json(DashboardFixtures.anUpdateDashboard()));

            assertThat(response.getStatus()).isEqualTo(OK_200);

            var result = response.readEntity(io.gravitee.rest.api.management.v2.rest.model.analytics.engine.Dashboard.class);
            assertAll(
                () -> assertThat(result.getId()).isEqualTo(DASHBOARD_ID),
                () -> assertThat(result.getName()).isEqualTo("Updated Dashboard"),
                () -> assertThat(result.getLabels()).isEqualTo(Map.of("team", "platform")),
                () -> assertThat(result.getWidgets()).hasSize(2)
            );

            var statsWidget = result.getWidgets().getFirst();
            assertAll(
                () -> assertThat(statsWidget.getId()).isEqualTo("10"),
                () -> assertThat(statsWidget.getTitle()).isEqualTo("Error Rate"),
                () -> assertThat(statsWidget.getType()).isEqualTo(WidgetType.STATS),
                () -> assertThat(statsWidget.getRequest().getType()).isEqualTo(WidgetRequest.TypeEnum.MEASURES),
                () -> assertThat(statsWidget.getRequest().getTimeRange().getFrom()).isEqualTo(OffsetDateTime.parse("2025-10-07T06:50:30Z")),
                () -> assertThat(statsWidget.getRequest().getMetrics().getFirst().getName()).isEqualTo(MetricName.HTTP_ERROR_RATE)
            );

            var pieWidget = result.getWidgets().get(1);
            assertAll(
                () -> assertThat(pieWidget.getId()).isEqualTo("11"),
                () -> assertThat(pieWidget.getTitle()).isEqualTo("Top Applications"),
                () -> assertThat(pieWidget.getType()).isEqualTo(WidgetType.PIE),
                () -> assertThat(pieWidget.getRequest().getType()).isEqualTo(WidgetRequest.TypeEnum.FACETS),
                () -> assertThat(pieWidget.getRequest().getBy()).containsExactly(FacetName.APPLICATION),
                () -> assertThat(pieWidget.getRequest().getLimit()).isEqualTo(10)
            );

            var stored = dashboardCrudServiceInMemory.findByIdAndEnvironmentId(DASHBOARD_ID, ENVIRONMENT).orElseThrow();
            assertThat(stored.getName()).isEqualTo("Updated Dashboard");
            assertThat(stored.getLabels()).isEqualTo(Map.of("team", "platform"));
            assertThat(stored.getWidgets()).hasSize(2);
            assertThat(stored.getWidgets().getFirst().getType()).isEqualTo("stats");
            assertThat(stored.getWidgets().getFirst().getRequest().getType()).isEqualTo("measures");
            assertThat(stored.getWidgets().getFirst().getRequest().getMetrics())
                .hasSize(1)
                .first()
                .satisfies(m -> assertThat(m.getName()).isEqualTo("HTTP_ERROR_RATE"));
            assertThat(stored.getWidgets().get(1).getType()).isEqualTo("pie");
            assertThat(stored.getWidgets().get(1).getRequest().getBy()).containsExactly("APPLICATION");
            assertThat(stored.getWidgets().get(1).getRequest().getLimit()).isEqualTo(10);
        }

        @Test
        void should_update_dashboard_with_filters() {
            var response = target.request().put(json(DashboardFixtures.aCreateDashboardWithFilters()));

            assertThat(response.getStatus()).isEqualTo(OK_200);

            var result = response.readEntity(io.gravitee.rest.api.management.v2.rest.model.analytics.engine.Dashboard.class);
            var widget = result.getWidgets().getFirst();
            var requestFilters = widget.getRequest().getFilters();
            assertThat(requestFilters).hasSize(2);

            var stringFilter = (StringFilter) requestFilters.getFirst().getActualInstance();
            assertAll(
                () -> assertThat(stringFilter.getName()).isEqualTo(FilterName.API),
                () -> assertThat(stringFilter.getOperator()).isEqualTo(Operator.EQ),
                () -> assertThat(stringFilter.getValue()).isEqualTo("my-api")
            );

            var arrayFilter = (ArrayFilter) requestFilters.get(1).getActualInstance();
            assertAll(
                () -> assertThat(arrayFilter.getName()).isEqualTo(FilterName.HTTP_STATUS_CODE_GROUP),
                () -> assertThat(arrayFilter.getOperator()).isEqualTo(Operator.IN),
                () -> assertThat(arrayFilter.getValue()).containsExactly("2xx", "4xx")
            );

            var metricFilters = widget.getRequest().getMetrics().getFirst().getFilters();
            assertThat(metricFilters).hasSize(1);

            var numberFilter = (NumberFilter) metricFilters.getFirst().getActualInstance();
            assertAll(
                () -> assertThat(numberFilter.getName()).isEqualTo(FilterName.HTTP_STATUS),
                () -> assertThat(numberFilter.getOperator()).isEqualTo(Operator.GTE),
                () -> assertThat(numberFilter.getValue()).isEqualTo(200)
            );

            var stored = dashboardCrudServiceInMemory.findByIdAndEnvironmentId(DASHBOARD_ID, ENVIRONMENT).orElseThrow();
            var storedRequest = stored.getWidgets().getFirst().getRequest();

            assertThat(storedRequest.getFilters()).hasSize(2);
            assertThat(storedRequest.getFilters().getFirst().getName()).isEqualTo("API");
            assertThat(storedRequest.getFilters().getFirst().getOperator()).isEqualTo("EQ");
            assertThat(storedRequest.getFilters().getFirst().getValue()).isEqualTo("my-api");
            assertThat(storedRequest.getFilters().get(1).getName()).isEqualTo("HTTP_STATUS_CODE_GROUP");
            assertThat(storedRequest.getFilters().get(1).getOperator()).isEqualTo("IN");
            assertThat(storedRequest.getFilters().get(1).getValue()).isEqualTo(List.of("2xx", "4xx"));

            assertThat(storedRequest.getMetrics().getFirst().getFilters()).hasSize(1);
            assertThat(storedRequest.getMetrics().getFirst().getFilters().getFirst().getName()).isEqualTo("HTTP_STATUS");
            assertThat(storedRequest.getMetrics().getFirst().getFilters().getFirst().getOperator()).isEqualTo("GTE");
            assertThat(storedRequest.getMetrics().getFirst().getFilters().getFirst().getValue()).isEqualTo(200);
        }

        @Test
        void should_return_404_when_dashboard_not_found() {
            var response = rootTarget().path(NON_EXISTENT_ID).request().put(json(DashboardFixtures.anUpdateDashboardMinimal()));
            assertThat(response.getStatus()).isEqualTo(NOT_FOUND_404);
        }

        @Test
        void should_return_404_and_change_nothing_when_dashboard_belongs_to_another_environment() {
            var before = storedForeignDashboard().toBuilder().build();

            var response = rootTarget().path(FOREIGN_DASHBOARD_ID).request().put(json(DashboardFixtures.anUpdateDashboard()));

            assertThat(response.getStatus()).isEqualTo(NOT_FOUND_404);
            assertThat(storedForeignDashboard()).isEqualTo(before);
        }

        @Test
        void should_return_400_if_missing_body() {
            var response = target.request().put(json(""));
            assertThat(response.getStatus()).isEqualTo(BAD_REQUEST_400);
        }

        @ParameterizedTest
        @MethodSource("provideInvalidName")
        void should_return_400_if_name_is_invalid(String name) {
            var updateDashboard = DashboardFixtures.anUpdateDashboardMinimal();
            updateDashboard.setName(name);
            var response = target.request().put(json(updateDashboard));
            assertThat(response.getStatus()).isEqualTo(BAD_REQUEST_400);
        }

        @ParameterizedTest
        @MethodSource("provideInvalidName")
        void should_return_400_if_widget_title_is_invalid(String name) {
            var updateDashboard = DashboardFixtures.anUpdateDashboard();
            updateDashboard.getWidgets().getFirst().setTitle(name);
            var response = target.request().put(json(updateDashboard));
            assertThat(response.getStatus()).isEqualTo(BAD_REQUEST_400);
        }

        private static Stream<String> provideInvalidName() {
            return Stream.of("ab", "a".repeat(257));
        }

        @Test
        void should_return_403_if_incorrect_permissions() {
            shouldReturn403(RolePermission.ENVIRONMENT_DASHBOARD, ENVIRONMENT, RolePermissionAction.UPDATE, () ->
                target.request().put(json(DashboardFixtures.anUpdateDashboardMinimal()))
            );
        }
    }

    @Nested
    class DeleteDashboardTest {

        @Test
        void should_delete_dashboard() {
            var response = target.request().delete();

            assertThat(response.getStatus()).isEqualTo(NO_CONTENT_204);

            assertThat(dashboardCrudServiceInMemory.findByIdAndEnvironmentId(DASHBOARD_ID, ENVIRONMENT)).isEmpty();
        }

        @Test
        void should_return_404_when_dashboard_not_found() {
            var response = rootTarget().path(NON_EXISTENT_ID).request().delete();

            assertThat(response.getStatus()).isEqualTo(NOT_FOUND_404);
        }

        @Test
        void should_return_404_and_keep_the_dashboard_when_it_belongs_to_another_environment() {
            var response = rootTarget().path(FOREIGN_DASHBOARD_ID).request().delete();

            assertThat(response.getStatus()).isEqualTo(NOT_FOUND_404);
            assertThat(dashboardCrudServiceInMemory.findByIdAndEnvironmentId(FOREIGN_DASHBOARD_ID, FOREIGN_ENVIRONMENT)).isPresent();
        }

        @Test
        void should_return_403_if_incorrect_permissions() {
            shouldReturn403(RolePermission.ENVIRONMENT_DASHBOARD, ENVIRONMENT, RolePermissionAction.DELETE, () ->
                target.request().delete()
            );
        }
    }

    @Nested
    class EndUser {

        private static final String END_USER_DASHBOARD_ID = "end-user-dashboard";
        private static final ObjectMapper JSON = new ObjectMapper();
        private static final String MASKED_CONDITION = "{\"name\":\"USER\",\"operator\":\"EQ\",\"value\":null}";

        @BeforeEach
        void givenADashboardFilteringOnTheEndUser() {
            dashboardCrudServiceInMemory.initWith(
                List.of(
                    Dashboard.builder()
                        .id(END_USER_DASHBOARD_ID)
                        .environmentId(ENVIRONMENT)
                        .name("Alice")
                        .createdBy(USER_NAME)
                        .widgets(DashboardWidgetFixtures.namingTheEndUser())
                        .build()
                )
            );
        }

        @Test
        void should_return_the_end_user_condition_without_its_value_while_the_organization_does_not_display_it() throws Exception {
            var body = rootTarget().path(END_USER_DASHBOARD_ID).request().get(String.class);

            assertThat(body).doesNotContain("alice");
            assertThat(JSON.readTree(body).at("/widgets/0/request/filters")).isEqualTo(JSON.readTree("[" + MASKED_CONDITION + "]"));
        }

        @Test
        void should_list_the_end_user_condition_without_its_value_while_the_organization_does_not_display_it() throws Exception {
            var body = rootTarget().request().get(String.class);

            assertThat(body).doesNotContain("alice");
            assertThat(JSON.readTree(body).at("/data/0/widgets/0/request/filters")).isEqualTo(JSON.readTree("[" + MASKED_CONDITION + "]"));
        }

        @Test
        void should_return_the_end_user_value_while_the_organization_displays_it() throws Exception {
            parametersQueryService.initWith(
                List.of(new Parameter(Key.LOGGING_USER_DISPLAYED.key(), ORGANIZATION, ParameterReferenceType.ORGANIZATION, "true"))
            );

            var body = rootTarget().path(END_USER_DASHBOARD_ID).request().get(String.class);

            assertThat(JSON.readTree(body).at("/widgets/0/request/filters/0/value").asText()).isEqualTo("alice");
        }

        /** A dashboard read while the end user is hidden carries its USER condition without a value: saving it back as is is refused. */
        @Test
        void should_refuse_saving_back_a_read_dashboard_until_its_end_user_widget_is_removed() throws Exception {
            var read = JSON.readTree(rootTarget().path(END_USER_DASHBOARD_ID).request().get(String.class));
            var sentBack = DashboardFixtures.aCreateDashboardWithFilters();
            sentBack.setName(read.path("name").asText());
            sentBack
                .getWidgets()
                .getFirst()
                .getRequest()
                .setFilters(List.of(new Filter(new StringFilter().name(FilterName.USER).operator(Operator.EQ).value(null))));

            var refused = rootTarget().path(END_USER_DASHBOARD_ID).request().put(json(sentBack));

            assertThat(refused.getStatus()).isEqualTo(BAD_REQUEST_400);
            var error = JSON.readTree(refused.readEntity(String.class));
            assertThat(error.path("technicalCode").asText()).isEqualTo("observability.filter.end_user_not_displayed");
            assertThat(error.path("message").asText()).isEqualTo(
                "Dashboard widgets name the end user (USER) while the organization setting 'logging.user.displayed' is off: remove them or enable the setting"
            );
            assertThat(dashboardCrudServiceInMemory.storage().getFirst().getWidgets()).isEqualTo(
                DashboardWidgetFixtures.namingTheEndUser()
            );

            var withoutEndUser = DashboardFixtures.aCreateDashboardWithFilters();
            withoutEndUser.setName(read.path("name").asText());

            assertThat(rootTarget().path(END_USER_DASHBOARD_ID).request().put(json(withoutEndUser)).getStatus()).isEqualTo(OK_200);
        }
    }
}
