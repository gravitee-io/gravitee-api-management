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

import static assertions.MAPIAssertions.assertThat;
import static io.gravitee.common.http.HttpStatusCode.BAD_REQUEST_400;
import static io.gravitee.common.http.HttpStatusCode.FORBIDDEN_403;
import static io.gravitee.common.http.HttpStatusCode.NOT_FOUND_404;
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.argThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import fixtures.ApiFixtures;
import fixtures.FlowFixtures;
import fixtures.ListenerFixtures;
import inmemory.InMemoryAlternative;
import io.gravitee.apim.core.api.domain_service.ValidateApiDomainService;
import io.gravitee.apim.core.group.model.Group;
import io.gravitee.apim.core.membership.model.Membership;
import io.gravitee.apim.core.membership.model.PrimaryOwnerEntity;
import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.rest.api.management.v2.rest.model.Api;
import io.gravitee.rest.api.management.v2.rest.model.ApiFederated;
import io.gravitee.rest.api.management.v2.rest.model.ApiLifecycleState;
import io.gravitee.rest.api.management.v2.rest.model.ApiType;
import io.gravitee.rest.api.management.v2.rest.model.ApiV2;
import io.gravitee.rest.api.management.v2.rest.model.ApiV4;
import io.gravitee.rest.api.management.v2.rest.model.Error;
import io.gravitee.rest.api.management.v2.rest.model.FlowV4;
import io.gravitee.rest.api.management.v2.rest.model.GenericApi;
import io.gravitee.rest.api.management.v2.rest.model.Listener;
import io.gravitee.rest.api.management.v2.rest.model.StepV4;
import io.gravitee.rest.api.management.v2.rest.model.UpdateApiV2;
import io.gravitee.rest.api.management.v2.rest.model.UpdateApiV4;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.model.v4.api.ApiEntity;
import io.gravitee.rest.api.model.v4.api.UpdateApiEntity;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.ApiNotFoundException;
import jakarta.inject.Inject;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.Response;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

public class ApiResource_UpdateApiTest extends ApiResourceTest {

    @Inject
    ValidateApiDomainService validateApiDomainService;

    private static final Instant INSTANT_NOW = Instant.parse("2023-10-22T10:15:30Z");

    @Override
    protected String contextPath() {
        return "/environments/" + ENVIRONMENT + "/apis";
    }

    @AfterEach
    public void tearDown() {
        Stream.of(membershipQueryServiceInMemory, groupQueryServiceInMemory).forEach(InMemoryAlternative::reset);
    }

    @Test
    public void should_return_404_if_not_found() {
        UpdateApiV4 updateApiV4 = ApiFixtures.anUpdateApiV4();
        when(apiSearchServiceV4.findGenericById(GraviteeContext.getExecutionContext(), API, false, false, false)).thenThrow(
            new ApiNotFoundException(API)
        );

        final Response response = rootTarget(API).request().put(Entity.json(updateApiV4));
        assertEquals(NOT_FOUND_404, response.getStatus());

        var error = response.readEntity(Error.class);
        assertEquals(NOT_FOUND_404, (int) error.getHttpStatus());
        assertEquals("Api [" + API + "] cannot be found.", error.getMessage());
    }

    @Test
    public void should_return_403_if_incorrect_permissions() {
        UpdateApiV4 updateApiV4 = ApiFixtures.anUpdateApiV4();
        when(
            permissionService.hasPermission(
                eq(GraviteeContext.getExecutionContext()),
                eq(RolePermission.API_DEFINITION),
                eq(API),
                eq(RolePermissionAction.UPDATE)
            )
        ).thenReturn(false);
        when(
            permissionService.hasPermission(
                eq(GraviteeContext.getExecutionContext()),
                eq(RolePermission.API_GATEWAY_DEFINITION),
                eq(API),
                eq(RolePermissionAction.UPDATE)
            )
        ).thenReturn(false);
        final Response response = rootTarget(API).request().put(Entity.json(updateApiV4));
        assertEquals(FORBIDDEN_403, response.getStatus());

        var error = response.readEntity(Error.class);
        assertEquals(FORBIDDEN_403, (int) error.getHttpStatus());
        assertEquals("You do not have sufficient rights to access this resource", error.getMessage());
    }

    @Test
    public void should_update_v4_api() {
        ApiEntity apiEntity = ApiFixtures.aModelHttpApiV4().toBuilder().id(API).build();
        UpdateApiV4 updateApiV4 = ApiFixtures.anUpdateApiV4();

        when(apiSearchServiceV4.findGenericById(GraviteeContext.getExecutionContext(), API, false, false, false)).thenReturn(apiEntity);
        when(
            apiServiceV4.update(eq(GraviteeContext.getExecutionContext()), eq(API), any(UpdateApiEntity.class), eq(false), eq(USER_NAME))
        ).thenReturn(apiEntity);
        when(apiStateServiceV4.isSynchronized(eq(GraviteeContext.getExecutionContext()), eq(apiEntity))).thenReturn(true);

        final Response response = rootTarget(API).request().put(Entity.json(updateApiV4));
        assertEquals(OK_200, response.getStatus());

        final ApiV4 apiV4 = response.readEntity(ApiV4.class);
        assertEquals(API, apiV4.getId());
        assertEquals(GenericApi.DeploymentStateEnum.DEPLOYED, apiV4.getDeploymentState());

        verify(apiServiceV4).update(
            eq(GraviteeContext.getExecutionContext()),
            eq(API),
            argThat(updateApiEntity -> {
                assertEquals(updateApiV4.getName(), updateApiEntity.getName());
                assertEquals(API, updateApiEntity.getId());
                return true;
            }),
            eq(false),
            eq(USER_NAME)
        );
    }

    @Test
    public void should_return_400_when_a_step_has_a_scalar_configuration() {
        ApiEntity apiEntity = ApiFixtures.aModelHttpApiV4().toBuilder().id(API).build();
        when(apiSearchServiceV4.findGenericById(GraviteeContext.getExecutionContext(), API, false, false, false)).thenReturn(apiEntity);

        var updateApiV4 = ApiFixtures.anUpdateApiV4().flows(
            List.of(new FlowV4().request(List.of(new StepV4().enabled(true).policy("my-policy").configuration("a-string"))))
        );

        final Response response = rootTarget(API).request().put(Entity.json(updateApiV4));
        assertEquals(BAD_REQUEST_400, response.getStatus());
    }

    @Test
    public void should_return_400_when_path_mapping_is_invalid() {
        ApiEntity apiEntity = ApiFixtures.aModelHttpApiV4().toBuilder().id(API).build();
        when(apiSearchServiceV4.findGenericById(GraviteeContext.getExecutionContext(), API, false, false, false)).thenReturn(apiEntity);

        var updateApiV4 = ApiFixtures.anUpdateApiV4().listeners(
            List.of(new Listener(ListenerFixtures.aHttpListener().pathMappings(List.of("/a/**"))))
        );

        final Response response = rootTarget(API).request().put(Entity.json(updateApiV4));
        assertEquals(BAD_REQUEST_400, response.getStatus());

        var error = response.readEntity(Error.class);
        assertEquals(BAD_REQUEST_400, (int) error.getHttpStatus());
        assertEquals("api.listeners.http.pathMappings.invalid", error.getTechnicalCode());
    }

    @Test
    public void should_return_400_when_path_mappings_contain_duplicates() {
        ApiEntity apiEntity = ApiFixtures.aModelHttpApiV4().toBuilder().id(API).build();
        when(apiSearchServiceV4.findGenericById(GraviteeContext.getExecutionContext(), API, false, false, false)).thenReturn(apiEntity);

        var updateApiV4 = ApiFixtures.anUpdateApiV4().listeners(
            List.of(new Listener(ListenerFixtures.aHttpListener().pathMappings(List.of("/a", "/a"))))
        );

        final Response response = rootTarget(API).request().put(Entity.json(updateApiV4));
        assertEquals(BAD_REQUEST_400, response.getStatus());

        var error = response.readEntity(Error.class);
        assertEquals(BAD_REQUEST_400, (int) error.getHttpStatus());
        assertEquals("api.listeners.http.pathMappings.invalid", error.getTechnicalCode());
    }

    @Test
    public void should_return_bad_request_when_updating_v2_api_with_v4_defition() {
        final io.gravitee.rest.api.model.api.ApiEntity apiEntity = ApiFixtures.aModelApiV2().toBuilder().id(API).build();
        final UpdateApiV4 updateApiV4 = ApiFixtures.anUpdateApiV4();

        when(apiSearchServiceV4.findGenericById(GraviteeContext.getExecutionContext(), API, false, false, false)).thenReturn(apiEntity);

        final Response response = rootTarget(API).request().put(Entity.json(updateApiV4));
        assertEquals(BAD_REQUEST_400, response.getStatus());

        var error = response.readEntity(Error.class);
        assertEquals(BAD_REQUEST_400, (int) error.getHttpStatus());
        assertEquals("Api [" + API + "] is not valid.", error.getMessage());
    }

    @Test
    public void should_update_v2_api() {
        io.gravitee.rest.api.model.api.ApiEntity apiEntity = ApiFixtures.aModelApiV2().toBuilder().id(API).build();
        UpdateApiV2 updateApiV2 = ApiFixtures.anUpdateApiV2();

        when(apiSearchServiceV4.findGenericById(GraviteeContext.getExecutionContext(), API, false, false, false)).thenReturn(apiEntity);
        when(
            apiService.update(
                eq(GraviteeContext.getExecutionContext()),
                eq(API),
                any(io.gravitee.rest.api.model.api.UpdateApiEntity.class),
                eq(false)
            )
        ).thenReturn(apiEntity);
        when(apiStateServiceV4.isSynchronized(eq(GraviteeContext.getExecutionContext()), eq(apiEntity))).thenReturn(false);

        final Response response = rootTarget(API).request().put(Entity.json(updateApiV2));
        assertEquals(OK_200, response.getStatus());

        final ApiV2 apiV2 = response.readEntity(ApiV2.class);
        assertEquals(API, apiV2.getId());
        assertEquals(GenericApi.DeploymentStateEnum.NEED_REDEPLOY, apiV2.getDeploymentState());

        verify(apiService).update(
            eq(GraviteeContext.getExecutionContext()),
            eq(API),
            argThat(updateApiEntity -> {
                assertEquals(updateApiV2.getName(), updateApiEntity.getName());
                assertEquals(updateApiEntity.getGraviteeDefinitionVersion(), DefinitionVersion.V2.getLabel());
                return true;
            }),
            eq(false)
        );
    }

    @Test
    public void should_return_false_for_allowedInApiProducts_when_entity_has_null() {
        ApiEntity apiEntity = ApiFixtures.aModelHttpApiV4().toBuilder().id(API).allowedInApiProducts(null).build();
        UpdateApiV4 updateApiV4 = ApiFixtures.anUpdateApiV4();

        when(apiSearchServiceV4.findGenericById(GraviteeContext.getExecutionContext(), API, false, false, false)).thenReturn(apiEntity);
        when(
            apiServiceV4.update(eq(GraviteeContext.getExecutionContext()), eq(API), any(UpdateApiEntity.class), eq(false), eq(USER_NAME))
        ).thenReturn(apiEntity.toBuilder().allowedInApiProducts(false).build());
        when(apiStateServiceV4.isSynchronized(eq(GraviteeContext.getExecutionContext()), any())).thenReturn(true);

        final Response response = rootTarget(API).request().put(Entity.json(updateApiV4));
        assertEquals(OK_200, response.getStatus());

        final ApiV4 apiV4 = response.readEntity(ApiV4.class);
        assertNotNull(apiV4);
        assertEquals(Boolean.FALSE, apiV4.getAllowedInApiProducts());
    }

    @Test
    public void should_preserve_true_for_allowedInApiProducts_when_entity_has_true() {
        ApiEntity apiEntity = ApiFixtures.aModelHttpApiV4().toBuilder().id(API).allowedInApiProducts(true).build();
        UpdateApiV4 updateApiV4 = ApiFixtures.anUpdateApiV4();

        when(apiSearchServiceV4.findGenericById(GraviteeContext.getExecutionContext(), API, false, false, false)).thenReturn(apiEntity);
        when(
            apiServiceV4.update(eq(GraviteeContext.getExecutionContext()), eq(API), any(UpdateApiEntity.class), eq(false), eq(USER_NAME))
        ).thenReturn(apiEntity);
        when(apiStateServiceV4.isSynchronized(eq(GraviteeContext.getExecutionContext()), any())).thenReturn(true);

        final Response response = rootTarget(API).request().put(Entity.json(updateApiV4));
        assertEquals(OK_200, response.getStatus());

        final ApiV4 apiV4 = response.readEntity(ApiV4.class);
        assertNotNull(apiV4);
        assertEquals(Boolean.TRUE, apiV4.getAllowedInApiProducts());
    }

    @Test
    public void should_return_bad_request_when_updating_v4_api_with_v2_defition() {
        final ApiEntity apiEntity = ApiFixtures.aModelHttpApiV4().toBuilder().id(API).build();
        final UpdateApiV2 updateApiV2 = ApiFixtures.anUpdateApiV2();

        when(apiSearchServiceV4.findGenericById(GraviteeContext.getExecutionContext(), API, false, false, false)).thenReturn(apiEntity);

        final Response response = rootTarget(API).request().put(Entity.json(updateApiV2));
        assertEquals(BAD_REQUEST_400, response.getStatus());

        var error = response.readEntity(Error.class);
        assertEquals(BAD_REQUEST_400, (int) error.getHttpStatus());
        assertEquals("Api [" + API + "] is not valid.", error.getMessage());
    }

    @Test
    public void should_update_federation_api() {
        var updatedName = "updated-name";
        var updatedDescription = "updated-description";
        var updatedVersion = "2.0.0";
        var updatedLifecycle = ApiLifecycleState.PUBLISHED;
        TimeProvider.overrideClock(Clock.fixed(INSTANT_NOW, ZoneId.systemDefault()));
        primaryOwnerInit();
        var existingApi = fixtures.core.model.ApiFixtures.aFederatedApi();
        apiCrudService.initWith(List.of(existingApi));

        groupQueryServiceInMemory.initWith(
            List.of(
                Group.builder()
                    .id("group1")
                    .environmentId("environment-id")
                    .eventRules(List.of(new Group.GroupEventRule(Group.GroupEvent.API_CREATE)))
                    .build(),
                Group.builder().id("group2").build()
            )
        );

        var updateApiFederated = ApiFixtures.anUpdateApiFederated()
            .name(updatedName)
            .description(updatedDescription)
            .apiVersion(updatedVersion)
            .lifecycleState(updatedLifecycle);

        final Response response = rootTarget(API).request().put(Entity.json(updateApiFederated));

        assertThat(response)
            .hasStatus(HttpStatusCode.OK_200)
            .asEntity(Api.class)
            .extracting(Api::getApiFederated)
            .extracting(ApiFederated::getName, ApiFederated::getDescription, ApiFederated::getApiVersion, ApiFederated::getLifecycleState)
            .containsExactly(updatedName, updatedDescription, updatedVersion, updatedLifecycle);
    }

    @Test
    public void should_update_native_v4_api() {
        var updatedName = "updated-name";
        var updatedDescription = "updated-description";
        var updatedVersion = "2.0.0";
        var updatedLifecycle = ApiLifecycleState.PUBLISHED;
        TimeProvider.overrideClock(Clock.fixed(INSTANT_NOW, ZoneId.systemDefault()));
        primaryOwnerInit();
        var existingEntity = ApiFixtures.aModelNativeApiV4().withId(API);
        var existingApi = fixtures.core.model.ApiFixtures.aNativeApi().toBuilder().id(API).build();

        apiCrudService.initWith(List.of(existingApi));
        when(apiSearchServiceV4.findGenericById(GraviteeContext.getExecutionContext(), API, false, false, false)).thenReturn(
            existingEntity
        );

        groupQueryServiceInMemory.initWith(
            List.of(
                Group.builder()
                    .id("group1")
                    .environmentId("environment-id")
                    .eventRules(List.of(new Group.GroupEventRule(Group.GroupEvent.API_CREATE)))
                    .build(),
                Group.builder().id("group2").build()
            )
        );

        var apiWithUpdatedFields = existingApi
            .toBuilder()
            .name(updatedName)
            .description(updatedDescription)
            .version(updatedVersion)
            .apiLifecycleState(io.gravitee.apim.core.api.model.Api.ApiLifecycleState.PUBLISHED)
            .visibility(io.gravitee.apim.core.api.model.Api.Visibility.PUBLIC)
            .build();

        when(validateApiDomainService.validateAndSanitizeForUpdate(eq(existingApi), any(), any(), any(), any())).thenReturn(
            apiWithUpdatedFields
        );

        var updateApiV4 = ApiFixtures.anUpdateApiV4()
            .type(ApiType.NATIVE)
            .name(updatedName)
            .description(updatedDescription)
            .apiVersion(updatedVersion)
            .lifecycleState(updatedLifecycle);

        final Response response = rootTarget(API).request().put(Entity.json(updateApiV4));

        assertThat(response)
            .hasStatus(HttpStatusCode.OK_200)
            .asEntity(Api.class)
            .extracting(Api::getApiV4)
            .extracting(ApiV4::getName, ApiV4::getDescription, ApiV4::getApiVersion, ApiV4::getLifecycleState)
            .containsExactly(updatedName, updatedDescription, updatedVersion, updatedLifecycle);
    }

    @Test
    public void should_add_label_and_update_api() {
        String labelToAdd = "new-label";
        primaryOwnerInit();
        io.gravitee.rest.api.model.PrimaryOwnerEntity expectedPrimaryOwner = io.gravitee.rest.api.model.PrimaryOwnerEntity.builder()
            .id(USER_NAME)
            .type(String.valueOf(Membership.Type.USER))
            .displayName("John Doe")
            .build();
        ApiEntity existingApi = ApiFixtures.aModelHttpApiV4()
            .toBuilder()
            .id(API)
            .labels(List.of())
            .primaryOwner(expectedPrimaryOwner)
            .build();
        UpdateApiV4 updateApiV4 = ApiFixtures.anUpdateApiV4();
        updateApiV4.setLabels(List.of(labelToAdd));

        when(apiSearchServiceV4.findGenericById(GraviteeContext.getExecutionContext(), API, false, false, false)).thenReturn(existingApi);
        when(apiStateServiceV4.isSynchronized(eq(GraviteeContext.getExecutionContext()), eq(existingApi))).thenReturn(true);
        when(
            apiServiceV4.update(eq(GraviteeContext.getExecutionContext()), eq(API), any(UpdateApiEntity.class), eq(false), eq(USER_NAME))
        ).thenAnswer(invocation -> {
            UpdateApiEntity updateEntity = invocation.getArgument(2);
            return existingApi.toBuilder().labels(updateEntity.getLabels()).primaryOwner(expectedPrimaryOwner).build();
        });

        final Response response = rootTarget(API).request().put(Entity.json(updateApiV4));
        assertEquals(OK_200, response.getStatus());

        final ApiV4 apiV4 = response.readEntity(ApiV4.class);
        assertEquals(API, apiV4.getId());
        assertTrue(apiV4.getLabels().contains(labelToAdd));
        assertNotNull(apiV4.getPrimaryOwner());
        assertEquals("John Doe", apiV4.getPrimaryOwner().getDisplayName());
    }

    @Test
    public void should_keep_stored_flows_of_v4_api_when_caller_cannot_read_definition() {
        var storedFlow = FlowFixtures.aModelFlowHttpV4();
        storedFlow.setName("stored");
        ApiEntity apiEntity = ApiFixtures.aModelHttpApiV4().toBuilder().id(API).flows(List.of(storedFlow)).build();
        UpdateApiV4 updateApiV4 = ApiFixtures.anUpdateApiV4();
        updateApiV4.setFlows(List.of());
        withoutDefinitionRead();

        when(apiSearchServiceV4.findGenericById(GraviteeContext.getExecutionContext(), API, true, false, false)).thenReturn(apiEntity);
        when(
            apiServiceV4.update(eq(GraviteeContext.getExecutionContext()), eq(API), any(UpdateApiEntity.class), eq(false), eq(USER_NAME))
        ).thenReturn(apiEntity);

        final Response response = rootTarget(API).request().put(Entity.json(updateApiV4));
        assertEquals(OK_200, response.getStatus());
        assertThat(response.readEntity(ApiV4.class).getFlows()).isNullOrEmpty();

        verify(apiServiceV4).update(
            eq(GraviteeContext.getExecutionContext()),
            eq(API),
            argThat(updateApiEntity -> List.of(storedFlow).equals(updateApiEntity.getFlows())),
            eq(false),
            eq(USER_NAME)
        );
    }

    @Test
    public void should_report_the_deployment_state_of_the_api_before_filtering_it_for_a_caller_who_cannot_read_definition() {
        ApiEntity apiEntity = ApiFixtures.aModelHttpApiV4().toBuilder().id(API).flows(List.of(FlowFixtures.aModelFlowHttpV4())).build();
        withoutDefinitionRead();
        when(apiSearchServiceV4.findGenericById(GraviteeContext.getExecutionContext(), API, true, false, false)).thenReturn(apiEntity);
        when(
            apiServiceV4.update(eq(GraviteeContext.getExecutionContext()), eq(API), any(UpdateApiEntity.class), eq(false), eq(USER_NAME))
        ).thenReturn(apiEntity);
        // In sync only as stored: the filtered API has no flows
        when(apiStateServiceV4.isSynchronized(eq(GraviteeContext.getExecutionContext()), eq(apiEntity))).thenAnswer(invocation ->
            !((ApiEntity) invocation.getArgument(1)).getFlows().isEmpty()
        );

        final Response response = rootTarget(API).request().put(Entity.json(ApiFixtures.anUpdateApiV4()));

        assertEquals(OK_200, response.getStatus());
        assertEquals(GenericApi.DeploymentStateEnum.DEPLOYED, response.readEntity(ApiV4.class).getDeploymentState());
    }

    @Test
    public void should_take_flows_of_v4_api_from_request_when_caller_can_read_definition() {
        var storedFlow = FlowFixtures.aModelFlowHttpV4();
        ApiEntity apiEntity = ApiFixtures.aModelHttpApiV4().toBuilder().id(API).flows(List.of(storedFlow)).build();
        UpdateApiV4 updateApiV4 = ApiFixtures.anUpdateApiV4();
        updateApiV4.setFlows(List.of());

        when(apiSearchServiceV4.findGenericById(GraviteeContext.getExecutionContext(), API, false, false, false)).thenReturn(apiEntity);
        when(
            apiServiceV4.update(eq(GraviteeContext.getExecutionContext()), eq(API), any(UpdateApiEntity.class), eq(false), eq(USER_NAME))
        ).thenReturn(apiEntity);

        final Response response = rootTarget(API).request().put(Entity.json(updateApiV4));
        assertEquals(OK_200, response.getStatus());
        assertThat(response.readEntity(ApiV4.class).getFlows()).hasSize(1);

        verify(apiServiceV4).update(
            eq(GraviteeContext.getExecutionContext()),
            eq(API),
            argThat(updateApiEntity -> updateApiEntity.getFlows() != null && updateApiEntity.getFlows().isEmpty()),
            eq(false),
            eq(USER_NAME)
        );
    }

    @Test
    public void should_keep_stored_flows_of_v2_api_when_caller_cannot_read_definition() {
        var storedFlow = FlowFixtures.aModelFlowV2();
        storedFlow.setName("stored");
        io.gravitee.rest.api.model.api.ApiEntity apiEntity = ApiFixtures.aModelApiV2()
            .toBuilder()
            .id(API)
            .flows(List.of(storedFlow))
            .build();
        UpdateApiV2 updateApiV2 = ApiFixtures.anUpdateApiV2();
        updateApiV2.setFlows(List.of());
        withoutDefinitionRead();

        when(apiSearchServiceV4.findGenericById(GraviteeContext.getExecutionContext(), API, true, false, false)).thenReturn(apiEntity);
        when(
            apiService.update(
                eq(GraviteeContext.getExecutionContext()),
                eq(API),
                any(io.gravitee.rest.api.model.api.UpdateApiEntity.class),
                eq(false)
            )
        ).thenReturn(apiEntity);

        final Response response = rootTarget(API).request().put(Entity.json(updateApiV2));
        assertEquals(OK_200, response.getStatus());
        assertThat(response.readEntity(ApiV2.class).getFlows()).isNullOrEmpty();

        verify(apiService).update(
            eq(GraviteeContext.getExecutionContext()),
            eq(API),
            argThat(updateApiEntity -> List.of(storedFlow).equals(updateApiEntity.getFlows())),
            eq(false)
        );
    }

    @Test
    public void should_keep_stored_flows_of_native_v4_api_when_caller_cannot_read_definition() {
        TimeProvider.overrideClock(Clock.fixed(INSTANT_NOW, ZoneId.systemDefault()));
        primaryOwnerInit();
        var storedFlow = FlowFixtures.aModelFlowNativeV4();
        storedFlow.setName("stored");
        var existingEntity = ApiFixtures.aModelNativeApiV4().withId(API);
        existingEntity.setFlows(List.of(storedFlow));
        var existingApi = fixtures.core.model.ApiFixtures.aNativeApi().toBuilder().id(API).build();
        apiCrudService.initWith(List.of(existingApi));
        withoutDefinitionRead();
        when(apiSearchServiceV4.findGenericById(GraviteeContext.getExecutionContext(), API, true, false, false)).thenReturn(existingEntity);
        when(validateApiDomainService.validateAndSanitizeForUpdate(eq(existingApi), any(), any(), any(), any())).thenReturn(existingApi);

        var updateApiV4 = ApiFixtures.anUpdateApiV4().type(ApiType.NATIVE).flows(List.of());

        final Response response = rootTarget(API).request().put(Entity.json(updateApiV4));
        assertEquals(OK_200, response.getStatus());

        verify(validateApiDomainService).validateAndSanitizeForUpdate(
            eq(existingApi),
            argThat(apiToUpdate -> List.of(storedFlow).equals(apiToUpdate.getApiDefinitionNativeV4().getFlows())),
            any(),
            any(),
            any()
        );
    }

    @Test
    public void should_return_403_when_user_has_only_definition_read() {
        UpdateApiV4 updateApiV4 = ApiFixtures.anUpdateApiV4();
        when(
            permissionService.hasPermission(
                eq(GraviteeContext.getExecutionContext()),
                eq(RolePermission.API_DEFINITION),
                eq(API),
                eq(RolePermissionAction.UPDATE)
            )
        ).thenReturn(false);
        when(
            permissionService.hasPermission(
                eq(GraviteeContext.getExecutionContext()),
                eq(RolePermission.API_GATEWAY_DEFINITION),
                eq(API),
                eq(RolePermissionAction.UPDATE)
            )
        ).thenReturn(false);

        final Response response = rootTarget(API).request().put(Entity.json(updateApiV4));
        assertEquals(FORBIDDEN_403, response.getStatus());
    }

    private void withoutDefinitionRead() {
        when(
            permissionService.hasPermission(
                eq(GraviteeContext.getExecutionContext()),
                eq(RolePermission.API_DEFINITION),
                eq(API),
                eq(RolePermissionAction.READ)
            )
        ).thenReturn(false);
    }

    void primaryOwnerInit() {
        final var API_NAME = "my-api";
        final var ROLE_ID = "api-po-id-fake-org";
        Map.Entry<String, PrimaryOwnerEntity> entry = Map.entry(
            API_NAME,
            PrimaryOwnerEntity.builder().id(API_NAME).type(PrimaryOwnerEntity.Type.USER).build()
        );

        roleQueryService.resetSystemRoles(ORGANIZATION);
        primaryOwnerDomainService.initWith(List.of(entry));
        membershipQueryServiceInMemory.initWith(
            List.of(
                Membership.builder()
                    .memberId(USER_NAME)
                    .referenceId(API_NAME)
                    .roleId(ROLE_ID)
                    .referenceType(Membership.ReferenceType.API)
                    .memberType(Membership.Type.USER)
                    .build()
            )
        );
    }
}
