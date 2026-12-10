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

import static io.gravitee.common.http.HttpStatusCode.BAD_REQUEST_400;
import static io.gravitee.common.http.HttpStatusCode.FORBIDDEN_403;
import static io.gravitee.common.http.HttpStatusCode.NOT_FOUND_404;
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import fixtures.core.model.ApiFixtures;
import io.gravitee.apim.core.api.exception.ApiNotFoundException;
import io.gravitee.apim.core.api.exception.InvalidPathsException;
import io.gravitee.apim.core.api.model.ApiWithFlows;
import io.gravitee.apim.core.api.use_case.UpdateApiDefinitionFromImportUseCase;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.definition.model.v4.resource.Resource;
import io.gravitee.rest.api.management.v2.rest.model.ApiV4;
import io.gravitee.rest.api.management.v2.rest.model.ExportApiV4;
import io.gravitee.rest.api.management.v2.rest.model.PlanMode;
import io.gravitee.rest.api.management.v2.rest.model.PlanSecurity;
import io.gravitee.rest.api.management.v2.rest.model.PlanSecurityType;
import io.gravitee.rest.api.management.v2.rest.model.PlanV4;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.ApiDefinitionVersionNotSupportedException;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;

class ApiResource_UpdateApiWithDefinitionTest extends ApiResourceTest {

    @Override
    protected String contextPath() {
        return "/environments/" + ENVIRONMENT + "/apis/" + API + "/_import/definition";
    }

    @Test
    void should_return_403_when_no_definition_update_permission() {
        when(
            permissionService.hasPermission(
                GraviteeContext.getExecutionContext(),
                RolePermission.API_DEFINITION,
                API,
                RolePermissionAction.UPDATE
            )
        ).thenReturn(false);

        Response response = rootTarget().request().put(Entity.json(new ExportApiV4()));

        assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
    }

    @Test
    void should_return_404_when_api_not_found() {
        when(updateApiDefinitionUseCase.execute(any())).thenThrow(new ApiNotFoundException(API));

        var exportApiV4 = buildMinimalExportApiV4();
        Response response = rootTarget().request().put(Entity.entity(exportApiV4, MediaType.APPLICATION_JSON));

        assertThat(response.getStatus()).isEqualTo(NOT_FOUND_404);
    }

    @Test
    void should_return_400_when_definition_version_not_supported() {
        when(updateApiDefinitionUseCase.execute(any())).thenThrow(
            new ApiDefinitionVersionNotSupportedException(DefinitionVersion.V2.getLabel())
        );

        var exportApiV4 = buildMinimalExportApiV4();
        Response response = rootTarget().request().put(Entity.entity(exportApiV4, MediaType.APPLICATION_JSON));

        assertThat(response.getStatus()).isEqualTo(400);
    }

    @Test
    void should_return_200_and_updated_api_on_success() {
        var existingApi = ApiFixtures.aProxyApiV4().toBuilder().id(API).environmentId(ENVIRONMENT).build();
        var apiWithFlows = new ApiWithFlows(existingApi, java.util.List.of());

        when(updateApiDefinitionUseCase.execute(any())).thenReturn(new UpdateApiDefinitionFromImportUseCase.Output(apiWithFlows));

        // mock getGenericApiEntityById used for isSynchronized check
        when(apiSearchServiceV4.findById(GraviteeContext.getExecutionContext(), API)).thenReturn(
            io.gravitee.rest.api.model.v4.api.ApiEntity.builder().id(API).name("Test API").apiVersion("1.0").build()
        );

        var exportApiV4 = buildMinimalExportApiV4();
        Response response = rootTarget().request().put(Entity.entity(exportApiV4, MediaType.APPLICATION_JSON));

        assertThat(response.getStatus()).isEqualTo(OK_200);
        var body = response.readEntity(ApiV4.class);
        assertThat(body).isNotNull();
        assertThat(body.getId()).isEqualTo(API);
    }

    @Test
    void should_return_resources_in_response_on_success() {
        var resource = Resource.builder().name("cache-resource").type("cache").enabled(true).configuration("{\"key\":\"value\"}").build();
        var baseApi = ApiFixtures.aProxyApiV4();
        var existingApi = baseApi
            .toBuilder()
            .id(API)
            .environmentId(ENVIRONMENT)
            .apiDefinitionValue(baseApi.getApiDefinitionHttpV4().toBuilder().resources(List.of(resource)).build())
            .build();
        var apiWithFlows = new ApiWithFlows(existingApi, List.of());

        when(updateApiDefinitionUseCase.execute(any())).thenReturn(new UpdateApiDefinitionFromImportUseCase.Output(apiWithFlows));
        when(apiSearchServiceV4.findById(GraviteeContext.getExecutionContext(), API)).thenReturn(
            io.gravitee.rest.api.model.v4.api.ApiEntity.builder().id(API).name("Test API").apiVersion("1.0").build()
        );

        Response response = rootTarget().request().put(Entity.entity(buildMinimalExportApiV4(), MediaType.APPLICATION_JSON));

        assertThat(response.getStatus()).isEqualTo(OK_200);
        var body = response.readEntity(ApiV4.class);
        assertThat(body.getResources()).isNotNull().hasSize(1);
        assertThat(body.getResources().getFirst().getName()).isEqualTo("cache-resource");
    }

    @Test
    void should_return_400_when_invalid_paths_exception() {
        when(updateApiDefinitionUseCase.execute(any())).thenThrow(new InvalidPathsException("Path [/foo] already exists"));

        var exportApiV4 = buildMinimalExportApiV4();
        Response response = rootTarget().request().put(Entity.entity(exportApiV4, MediaType.APPLICATION_JSON));

        assertThat(response.getStatus()).isEqualTo(BAD_REQUEST_400);
    }

    @Test
    void should_return_400_when_api_picture_is_invalid() {
        var exportApiV4 = buildMinimalExportApiV4();
        exportApiV4.setApiPicture("not-a-valid-image");

        Response response = rootTarget().request().put(Entity.entity(exportApiV4, MediaType.APPLICATION_JSON));

        assertThat(response.getStatus()).isEqualTo(BAD_REQUEST_400);
    }

    @Test
    void should_return_400_when_api_background_is_invalid() {
        var exportApiV4 = buildMinimalExportApiV4();
        exportApiV4.setApiBackground("not-a-valid-image");

        Response response = rootTarget().request().put(Entity.entity(exportApiV4, MediaType.APPLICATION_JSON));

        assertThat(response.getStatus()).isEqualTo(BAD_REQUEST_400);
    }

    @Test
    void should_import_the_plans_of_the_definition_for_a_caller_who_can_read_their_gateway_details() {
        givenTheUpdateSucceeds();

        Response response = rootTarget().request().put(Entity.entity(buildExportApiV4WithAPlan(), MediaType.APPLICATION_JSON));

        assertThat(response.getStatus()).isEqualTo(OK_200);
        assertThat(importedDefinition().getPlans()).hasSize(1);
    }

    @ParameterizedTest
    @EnumSource(value = RolePermission.class, names = { "API_PLAN", "API_GATEWAY_DEFINITION" })
    void should_ignore_the_plans_of_the_definition_for_a_caller_who_cannot_read_their_gateway_details(RolePermission permission) {
        givenTheUpdateSucceeds();
        when(
            permissionService.hasPermission(
                eq(GraviteeContext.getExecutionContext()),
                eq(permission),
                eq(API),
                eq(RolePermissionAction.READ)
            )
        ).thenReturn(false);

        Response response = rootTarget().request().put(Entity.entity(buildExportApiV4WithAPlan(), MediaType.APPLICATION_JSON));

        assertThat(response.getStatus()).isEqualTo(OK_200);
        assertThat(importedDefinition().getPlans()).isNull();
    }

    @Test
    void should_return_the_api_without_its_definition_details_to_a_caller_who_cannot_read_the_definition() {
        givenTheUpdateSucceeds();
        var flow = new io.gravitee.definition.model.v4.flow.Flow();
        flow.setName("stored-flow");
        var resource = Resource.builder().name("cache-resource").type("cache").enabled(true).configuration("{}").build();
        var base = ApiFixtures.aProxyApiV4();
        var updated = base
            .toBuilder()
            .id(API)
            .environmentId(ENVIRONMENT)
            .apiDefinitionValue(base.getApiDefinitionHttpV4().toBuilder().resources(List.of(resource)).build())
            .build();
        when(updateApiDefinitionUseCase.execute(any())).thenReturn(
            new UpdateApiDefinitionFromImportUseCase.Output(new ApiWithFlows(updated, List.of(flow)))
        );
        // The API as the read returns it, before the filter
        when(
            apiSearchServiceV4.findGenericById(
                eq(GraviteeContext.getExecutionContext()),
                eq(API),
                any(boolean.class),
                any(boolean.class),
                any(boolean.class)
            )
        ).thenReturn(
            io.gravitee.rest.api.model.v4.api.ApiEntity.builder()
                .id(API)
                .name("Test API")
                .apiVersion("1.0")
                .type(io.gravitee.definition.model.v4.ApiType.PROXY)
                .updatedAt(new java.util.Date())
                .flows(List.of(flow))
                .resources(List.of(resource))
                .build()
        );
        when(
            permissionService.hasPermission(
                eq(GraviteeContext.getExecutionContext()),
                eq(RolePermission.API_DEFINITION),
                eq(API),
                eq(RolePermissionAction.READ)
            )
        ).thenReturn(false);

        Response response = rootTarget().request().put(Entity.entity(buildMinimalExportApiV4(), MediaType.APPLICATION_JSON));

        assertThat(response.getStatus()).isEqualTo(OK_200);
        var body = response.readEntity(ApiV4.class);
        assertThat(body.getFlows()).isNullOrEmpty();
        assertThat(body.getResources()).isNullOrEmpty();
    }

    private void givenTheUpdateSucceeds() {
        var existingApi = ApiFixtures.aProxyApiV4().toBuilder().id(API).environmentId(ENVIRONMENT).build();
        when(updateApiDefinitionUseCase.execute(any())).thenReturn(
            new UpdateApiDefinitionFromImportUseCase.Output(new ApiWithFlows(existingApi, List.of()))
        );
        when(apiSearchServiceV4.findById(GraviteeContext.getExecutionContext(), API)).thenReturn(
            io.gravitee.rest.api.model.v4.api.ApiEntity.builder().id(API).name("Test API").apiVersion("1.0").build()
        );
    }

    private io.gravitee.apim.core.api.model.import_definition.ImportDefinition importedDefinition() {
        var captor = ArgumentCaptor.forClass(UpdateApiDefinitionFromImportUseCase.Input.class);
        verify(updateApiDefinitionUseCase).execute(captor.capture());
        return captor.getValue().importDefinition();
    }

    private ExportApiV4 buildExportApiV4WithAPlan() {
        var exportApiV4 = buildMinimalExportApiV4();
        var plan = new PlanV4();
        plan.setId("plan-id");
        plan.setName("plan");
        plan.setMode(PlanMode.STANDARD);
        plan.setSecurity(new PlanSecurity().type(PlanSecurityType.API_KEY).configuration(java.util.Map.of("key", "value")));
        exportApiV4.setPlans(Set.of(plan));
        return exportApiV4;
    }

    private ExportApiV4 buildMinimalExportApiV4() {
        var apiV4 = new io.gravitee.rest.api.management.v2.rest.model.ApiV4();
        apiV4.setId(API);
        apiV4.setName("Test API");
        apiV4.setApiVersion("1.0");
        apiV4.setDefinitionVersion(io.gravitee.rest.api.management.v2.rest.model.DefinitionVersion.V4);
        apiV4.setType(io.gravitee.rest.api.management.v2.rest.model.ApiType.PROXY);

        var exportApiV4 = new ExportApiV4();
        exportApiV4.setApi(apiV4);
        return exportApiV4;
    }
}
