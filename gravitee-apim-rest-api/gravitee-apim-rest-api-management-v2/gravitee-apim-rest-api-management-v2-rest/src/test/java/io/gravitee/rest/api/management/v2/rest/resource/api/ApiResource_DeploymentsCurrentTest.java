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
package io.gravitee.rest.api.management.v2.rest.resource.api;

import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import fixtures.definition.ApiDefinitionFixtures;
import fixtures.definition.PlanFixtures;
import io.gravitee.apim.core.api.use_case.GetApiDefinitionUseCase;
import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.common.GraviteeContext;
import jakarta.ws.rs.core.Response;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;

public class ApiResource_DeploymentsCurrentTest extends ApiResourceTest {

    @Autowired
    GetApiDefinitionUseCase getApiDefinitionUseCase;

    @Override
    protected String contextPath() {
        return "/environments/" + ENVIRONMENT + "/apis";
    }

    @Test
    public void should_get_api_v4_deployments() {
        when(getApiDefinitionUseCase.execute(any())).thenReturn(new GetApiDefinitionUseCase.Output(ApiDefinitionFixtures.anApiV4()));

        final Response response = rootTarget(API + "/deployments/current").request().get();
        assertThat(response.getStatus()).isEqualTo(OK_200);
    }

    @Test
    public void should_get_native_api_v4_deployments() {
        when(getApiDefinitionUseCase.execute(any())).thenReturn(new GetApiDefinitionUseCase.Output(ApiDefinitionFixtures.aNativeApiV4()));

        final Response response = rootTarget(API + "/deployments/current").request().get();
        assertThat(response.getStatus()).isEqualTo(OK_200);
    }

    @Test
    public void should_get_api_v2_deployments() {
        when(getApiDefinitionUseCase.execute(any())).thenReturn(new GetApiDefinitionUseCase.Output(ApiDefinitionFixtures.anApiV2()));

        final Response response = rootTarget(API + "/deployments/current").request().get();
        assertThat(response.getStatus()).isEqualTo(OK_200);
    }

    @Test
    public void should_throw_with_insufficient_rights() {
        when(
            permissionService.hasPermission(eq(GraviteeContext.getExecutionContext()), eq(RolePermission.API_DEFINITION), eq(API), any())
        ).thenReturn(false);
        final Response response = rootTarget(API + "/deployments/current").request().get();
        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.FORBIDDEN_403);
    }

    @Test
    public void should_return_the_plan_gateway_details_to_a_caller_who_can_read_them() {
        givenAV4DeploymentWithAPlan();

        final Response response = rootTarget(API + "/deployments/current").request().get();

        assertThat(response.getStatus()).isEqualTo(OK_200);
        assertThat(response.readEntity(String.class)).contains("stored-config", "stored-rule", "stored-tag");
    }

    @ParameterizedTest
    @EnumSource(value = RolePermission.class, names = { "API_PLAN", "API_GATEWAY_DEFINITION" })
    public void should_leave_the_plan_gateway_details_of_a_v4_api_out_for_a_caller_who_cannot_read_them(RolePermission permission) {
        givenAV4DeploymentWithAPlan();
        denyRead(permission);

        final Response response = rootTarget(API + "/deployments/current").request().get();

        assertThat(response.getStatus()).isEqualTo(OK_200);
        assertThat(response.readEntity(String.class))
            .contains(PlanFixtures.HttpV4Definition.anApiKeyV4().getId())
            .doesNotContain("stored-config", "stored-rule", "stored-tag");
    }

    @ParameterizedTest
    @EnumSource(value = RolePermission.class, names = { "API_PLAN", "API_GATEWAY_DEFINITION" })
    public void should_leave_the_plan_gateway_details_of_a_v2_api_out_for_a_caller_who_cannot_read_them(RolePermission permission) {
        var plan = PlanFixtures.anApiKeyV2();
        plan.setSecurityDefinition("stored-config");
        plan.setSelectionRule("stored-rule");
        var api = ApiDefinitionFixtures.anApiV2();
        api.setPlans(List.of(plan));
        when(getApiDefinitionUseCase.execute(any())).thenReturn(new GetApiDefinitionUseCase.Output(api));
        denyRead(permission);

        final Response response = rootTarget(API + "/deployments/current").request().get();

        assertThat(response.getStatus()).isEqualTo(OK_200);
        assertThat(response.readEntity(String.class)).contains(plan.getId()).doesNotContain("stored-config", "stored-rule");
    }

    private void givenAV4DeploymentWithAPlan() {
        var plan = PlanFixtures.HttpV4Definition.anApiKeyV4();
        plan.getSecurity().setConfiguration("{\"stored\":\"stored-config\"}");
        plan.setSelectionRule("stored-rule");
        plan.setTags(Set.of("stored-tag"));
        var api = ApiDefinitionFixtures.anApiV4();
        api.setPlans(List.of(plan));
        when(getApiDefinitionUseCase.execute(any())).thenReturn(new GetApiDefinitionUseCase.Output(api));
    }

    private void denyRead(RolePermission permission) {
        when(
            permissionService.hasPermission(
                eq(GraviteeContext.getExecutionContext()),
                eq(permission),
                eq(API),
                eq(RolePermissionAction.READ)
            )
        ).thenReturn(false);
    }
}
