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
package io.gravitee.rest.api.management.rest.resource;

import static io.gravitee.common.http.HttpStatusCode.FORBIDDEN_403;
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.definition.model.v4.plan.PlanSecurity;
import io.gravitee.rest.api.model.api.ApiEntity;
import io.gravitee.rest.api.model.api.DuplicateApiEntity;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.model.v4.plan.PlanEntity;
import io.gravitee.rest.api.service.ApiExportService;
import io.gravitee.rest.api.service.common.GraviteeContext;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.Response;
import java.util.Date;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class ApiResourcePlanSecurityTest extends AbstractResourceTest {

    private static final String API = "my-api";

    @Override
    protected String contextPath() {
        return "apis/";
    }

    @BeforeEach
    void init() {
        var api = new ApiEntity();
        api.setId(API);
        api.setName(API);
        api.setVersion("1");
        api.setUpdatedAt(new Date());
        doReturn(api).when(apiService).findById(GraviteeContext.getExecutionContext(), API);
        // route by the redaction so the test reads this request's own response, not a shared-mock invocation count
        when(
            apiExportService.exportAsRedactedJson(
                any(),
                eq(API),
                anyString(),
                argThat(ApiExportService.Redaction::dropPlanSecurityConfiguration),
                any(String[].class)
            )
        ).thenReturn("{\"security\":\"JWT\"}");
        when(
            apiExportService.exportAsRedactedJson(
                any(),
                eq(API),
                anyString(),
                argThat(redaction -> !redaction.dropPlanSecurityConfiguration()),
                any(String[].class)
            )
        ).thenReturn("{\"security\":\"JWT\",\"securityDefinition\":\"signing-key\"}");
    }

    @AfterEach
    void cleanUp() {
        reset(apiService, apiExportService, apiDuplicatorService, planSearchService);
    }

    @Nested
    class Export {

        @Test
        void should_export_the_plan_security_configuration_to_a_caller_who_can_read_the_gateway_definition() {
            Response response = envTarget(API).path("export").request().get();

            assertThat(response.getStatus()).isEqualTo(OK_200);
            assertThat(response.readEntity(String.class)).contains("signing-key");
        }

        @Test
        void should_export_the_plan_security_type_only_to_a_caller_who_cannot_read_the_gateway_definition() {
            denyGatewayDefinitionRead();

            Response response = envTarget(API).path("export").request().get();

            assertThat(response.getStatus()).isEqualTo(OK_200);
            assertThat(response.readEntity(String.class)).doesNotContain("signing-key").contains("JWT");
        }
    }

    @Nested
    class Definition {

        @Test
        void should_return_the_plan_security_configuration_to_a_caller_who_can_read_the_gateway_definition() {
            Response response = envTarget(API).path("definition").request().get();

            assertThat(response.getStatus()).isEqualTo(OK_200);
            assertThat(response.readEntity(String.class)).contains("signing-key");
        }

        @Test
        void should_return_the_plan_security_type_only_to_a_caller_who_cannot_read_the_gateway_definition() {
            denyGatewayDefinitionRead();

            Response response = envTarget(API).path("definition").request().get();

            assertThat(response.getStatus()).isEqualTo(OK_200);
            assertThat(response.readEntity(String.class)).doesNotContain("signing-key").contains("JWT");
        }
    }

    @Nested
    class Duplicate {

        @BeforeEach
        void stubPlans() {
            var plan = new PlanEntity();
            plan.setId("plan-id");
            plan.setSecurity(PlanSecurity.builder().type("jwt").configuration("{\"resolverParameter\":\"signing-key\"}").build());
            when(planSearchService.findByApi(GraviteeContext.getExecutionContext(), API, false)).thenReturn(Set.of(plan));
            when(apiDuplicatorService.duplicate(any(), any(), any())).thenReturn(new ApiEntity());
        }

        @Test
        void should_refuse_a_caller_who_cannot_read_the_gateway_definition_to_copy_plans_holding_a_security_configuration() {
            denyGatewayDefinitionRead();

            Response response = envTarget(API).path("duplicate").request().post(Entity.json(aDuplicateApi(List.of())));

            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
            verify(apiDuplicatorService, never()).duplicate(any(), any(), any());
        }

        @Test
        void should_duplicate_without_plans_for_a_caller_who_cannot_read_the_gateway_definition() {
            denyGatewayDefinitionRead();

            Response response = envTarget(API).path("duplicate").request().post(Entity.json(aDuplicateApi(List.of("plans"))));

            assertThat(response.getStatus()).isEqualTo(OK_200);
        }

        @Test
        void should_duplicate_plans_holding_a_security_configuration_for_a_caller_who_can_read_the_gateway_definition() {
            Response response = envTarget(API).path("duplicate").request().post(Entity.json(aDuplicateApi(List.of())));

            assertThat(response.getStatus()).isEqualTo(OK_200);
        }

        private DuplicateApiEntity aDuplicateApi(List<String> filteredFields) {
            var duplicate = new DuplicateApiEntity();
            duplicate.setContextPath("/copy");
            duplicate.setVersion("1");
            duplicate.setFilteredFields(filteredFields);
            return duplicate;
        }
    }

    private void denyGatewayDefinitionRead() {
        when(
            permissionService.hasPermission(
                GraviteeContext.getExecutionContext(),
                RolePermission.API_GATEWAY_DEFINITION,
                API,
                RolePermissionAction.READ
            )
        ).thenReturn(false);
    }
}
