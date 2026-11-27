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

import static io.gravitee.common.http.HttpStatusCode.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.JsonNode;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.definition.model.flow.Flow;
import io.gravitee.rest.api.management.rest.model.ErrorEntity;
import io.gravitee.rest.api.model.*;
import io.gravitee.rest.api.model.api.ApiEntity;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.model.v4.plan.GenericPlanEntity;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.client.WebTarget;
import jakarta.ws.rs.core.GenericType;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

/**
 * @author Florent CHAMFROY (florent.chamfroy at graviteesource.com)
 * @author GraviteeSource Team
 */
public class ApiPlansResourceTest extends AbstractResourceTest {

    private static final String API = "my-api";
    private static final String PLAN = "my-plan";
    private static final String SECURITY_DEFINITION = "{\"signature\":\"HMAC_HS256\",\"resolverParameter\":\"plan-key\"}";

    @Override
    protected String contextPath() {
        return "apis";
    }

    @BeforeEach
    public void init() {
        Mockito.reset(planService, apiService, apiSearchServiceV4, groupService, accessControlService);
        when(
            permissionService.hasPermission(
                any(ExecutionContext.class),
                any(RolePermission.class),
                anyString(),
                any(RolePermissionAction[].class)
            )
        ).thenReturn(true);
        mockLegacyApi();
        GraviteeContext.cleanContext();
    }

    @AfterEach
    public void tearDown() {
        GraviteeContext.cleanContext();
    }

    @Test
    public void shouldReturnBadRequestWhenGettingPlansForV4Api() {
        mockUnsupportedApi(DefinitionVersion.V4);

        final Response response = envTarget().path(API).path("plans").request().get();

        assertEquals(BAD_REQUEST_400, response.getStatus());
        verify(apiService, never()).findById(any(), eq(API));
        verify(planService, never()).findByApi(any(), any());
    }

    @Test
    public void shouldReturnBadRequestWhenGettingSinglePlanForV4Api() {
        mockUnsupportedApi(DefinitionVersion.V4);

        final Response response = planTarget().request().get();

        assertEquals(BAD_REQUEST_400, response.getStatus());
        verify(planService, never()).findById(any(), any());
    }

    @Test
    public void shouldReturnBadRequestWhenGettingPlansForFederatedApi() {
        mockUnsupportedApi(DefinitionVersion.FEDERATED);

        final Response response = envTarget().path(API).path("plans").request().get();

        assertEquals(BAD_REQUEST_400, response.getStatus());
        verify(apiService, never()).findById(any(), eq(API));
    }

    @Test
    public void shouldReturnBadRequestWhenGettingPlansForFederatedAgentApi() {
        mockUnsupportedApi(DefinitionVersion.FEDERATED_AGENT);

        final Response response = envTarget().path(API).path("plans").request().get();

        assertEquals(BAD_REQUEST_400, response.getStatus());
        verify(apiService, never()).findById(any(), eq(API));
    }

    @Test
    public void shouldReturnBadRequestWithCorrectErrorCodeForV4Api() {
        mockUnsupportedApi(DefinitionVersion.V4);

        final Response response = envTarget().path(API).path("plans").request().get();

        assertEquals(BAD_REQUEST_400, response.getStatus());
        ErrorEntity error = response.readEntity(ErrorEntity.class);
        assertEquals("api.managementV1.definitionVersionNotSupported", error.getTechnicalCode());
        assertEquals("4.0.0", error.getParameters().get("definitionVersion"));
    }

    @Test
    public void shouldGetApiPlansWhenDefinitionVersionIsNull() {
        ApiEntity legacyApiWithoutVersion = new ApiEntity();
        legacyApiWithoutVersion.setId(API);
        legacyApiWithoutVersion.setVisibility(Visibility.PUBLIC);
        when(apiSearchServiceV4.findGenericById(any(ExecutionContext.class), eq(API), eq(false), eq(false), eq(false))).thenReturn(
            legacyApiWithoutVersion
        );
        when(apiService.findById(any(ExecutionContext.class), eq(API))).thenReturn(legacyApiWithoutVersion);

        PlanEntity publishedPlan = buildPlan("published-plan", PlanStatus.PUBLISHED, 1);
        when(planService.findByApi(GraviteeContext.getExecutionContext(), API)).thenReturn(Set.of(publishedPlan));
        when(groupService.isUserAuthorizedToAccessApiData(any(ApiEntity.class), any(), any())).thenReturn(true);

        final Response response = envTarget().path(API).path("plans").request().get();

        assertEquals(OK_200, response.getStatus());
        verify(apiService).findById(GraviteeContext.getExecutionContext(), API);
    }

    @Test
    public void shouldReturnForbiddenWhenGettingPlansForPrivateV2ApiWithoutPermission() {
        ApiEntity privateApi = new ApiEntity();
        privateApi.setId(API);
        privateApi.setVisibility(Visibility.PRIVATE);
        privateApi.setGraviteeDefinitionVersion(DefinitionVersion.V2.getLabel());
        when(apiSearchServiceV4.findGenericById(any(ExecutionContext.class), eq(API), eq(false), eq(false), eq(false))).thenReturn(
            privateApi
        );
        when(apiService.findById(any(ExecutionContext.class), eq(API))).thenReturn(privateApi);
        when(
            permissionService.hasPermission(
                any(ExecutionContext.class),
                eq(RolePermission.API_PLAN),
                eq(API),
                any(RolePermissionAction[].class)
            )
        ).thenReturn(false);
        when(
            permissionService.hasPermission(
                any(ExecutionContext.class),
                eq(RolePermission.API_LOG),
                eq(API),
                any(RolePermissionAction[].class)
            )
        ).thenReturn(false);

        final Response response = envTarget().path(API).path("plans").request().get();

        assertEquals(FORBIDDEN_403, response.getStatus());
        verify(planService, never()).findByApi(any(), any());
    }

    @Test
    public void shouldReturnBadRequestWhenCreatingPlanForV4Api() {
        mockUnsupportedApi(DefinitionVersion.V4);

        final Response response = envTarget().path(API).path("plans").request().post(Entity.json(newPlanEntity()));

        assertEquals(BAD_REQUEST_400, response.getStatus());
        verify(planService, never()).create(any(), any());
    }

    @Test
    public void shouldReturnBadRequestWhenUpdatingPlanForV4Api() {
        mockUnsupportedApi(DefinitionVersion.V4);

        UpdatePlanEntity updatePlanEntity = new UpdatePlanEntity();
        updatePlanEntity.setName("updated-plan");
        updatePlanEntity.setValidation(PlanValidationType.AUTO);

        final Response response = envTarget().path(API).path("plans").path(PLAN).request().put(Entity.json(updatePlanEntity));

        assertEquals(BAD_REQUEST_400, response.getStatus());
        verify(planService, never()).update(any(), any());
    }

    @Test
    public void shouldReturnBadRequestWhenDeletingPlanForV4Api() {
        mockUnsupportedApi(DefinitionVersion.V4);

        final Response response = envTarget().path(API).path("plans").path(PLAN).request().delete();

        assertEquals(BAD_REQUEST_400, response.getStatus());
        verify(planService, never()).delete(any(), any());
    }

    @Test
    public void shouldReturnBadRequestWhenClosingPlanForV4Api() {
        mockUnsupportedApi(DefinitionVersion.V4);

        final Response response = envTarget().path(API).path("plans").path(PLAN).path("_close").request().post(Entity.json(""));

        assertEquals(BAD_REQUEST_400, response.getStatus());
        verify(planService, never()).close(any(), any());
    }

    @Test
    public void shouldReturnBadRequestWhenPublishingPlanForV4Api() {
        mockUnsupportedApi(DefinitionVersion.V4);

        final Response response = envTarget().path(API).path("plans").path(PLAN).path("_publish").request().post(Entity.json(""));

        assertEquals(BAD_REQUEST_400, response.getStatus());
        verify(planService, never()).publish(any(), any());
    }

    @Test
    public void shouldReturnBadRequestWhenDeprecatingPlanForV4Api() {
        mockUnsupportedApi(DefinitionVersion.V4);

        final Response response = envTarget().path(API).path("plans").path(PLAN).path("_deprecate").request().post(Entity.json(""));

        assertEquals(BAD_REQUEST_400, response.getStatus());
        verify(planService, never()).deprecate(any(), any());
    }

    @Test
    void should_return_403_when_getting_plans_of_public_api_exposed_in_no_portal_without_permission() {
        withoutPlanOrLogPermission();
        when(accessControlService.canConsumeApiFromPortal(any(ExecutionContext.class), any(ApiEntity.class))).thenReturn(false);

        final Response response = envTarget().path(API).path("plans").request().get();

        assertEquals(FORBIDDEN_403, response.getStatus());
        verify(planService, never()).findByApi(any(), any());
    }

    @Test
    void should_return_403_when_getting_a_plan_of_public_api_exposed_in_no_portal_without_permission() {
        withoutPlanOrLogPermission();
        when(accessControlService.canConsumeApiFromPortal(any(ExecutionContext.class), any(ApiEntity.class))).thenReturn(false);

        final Response response = envTarget().path(API).path("plans").path(PLAN).request().get();

        assertEquals(FORBIDDEN_403, response.getStatus());
        verify(planService, never()).findById(any(), any());
    }

    @Test
    void should_return_only_plan_summary_to_portal_visibility_caller_without_permissions() {
        mockPortalVisibleV2ApiWithPlan();
        withoutPermission(RolePermission.API_PLAN);
        withoutPermission(RolePermission.API_GATEWAY_DEFINITION);

        assertPlanSummaryOnly(getPlan(), PlanStatus.PUBLISHED);
    }

    @Test
    void should_return_only_plan_summary_to_caller_without_gateway_definition_read() {
        mockPortalVisibleV2ApiWithPlan();
        withoutPermission(RolePermission.API_GATEWAY_DEFINITION);

        assertPlanSummaryOnly(getPlan(), PlanStatus.PUBLISHED);
    }

    @Test
    void should_return_only_plan_summary_to_member_with_plan_read_without_gateway_definition_read() {
        mockPortalVisibleV2ApiWithPlan();
        notExposedInPortal();
        withoutAnyPermission();
        withReadPermission(RolePermission.API_PLAN);

        assertPlanSummaryOnly(getPlan(), PlanStatus.PUBLISHED);
    }

    @Test
    void should_return_only_plan_summary_to_caller_without_plan_read() {
        mockPortalVisibleV2ApiWithPlan();
        withoutPermission(RolePermission.API_PLAN);

        assertPlanSummaryOnly(getPlan(), PlanStatus.PUBLISHED);
    }

    @Test
    void should_return_full_plan_to_caller_with_plan_and_gateway_definition_read() {
        mockPortalVisibleV2ApiWithPlan();
        notExposedInPortal();
        withOnlyPlanAndGatewayDefinitionRead();

        assertFullPlan(getPlan(), PlanStatus.PUBLISHED);
    }

    @Test
    void should_return_only_plan_summary_after_update_to_caller_without_gateway_definition_read() {
        mockV2ApiWithPlanWrites();
        withoutPermission(RolePermission.API_GATEWAY_DEFINITION);

        final Response response = planTarget().request().put(Entity.json(planUpdate()));

        assertThat(response.getStatus()).isEqualTo(OK_200);
        assertPlanSummaryOnly(response.readEntity(JsonNode.class), PlanStatus.PUBLISHED);
    }

    @Test
    void should_return_full_plan_after_create_to_caller_without_gateway_definition_read() {
        withoutPermission(RolePermission.API_GATEWAY_DEFINITION);
        when(planService.create(eq(GraviteeContext.getExecutionContext()), any(NewPlanEntity.class))).thenReturn(
            planWithFlowsAndSecurityDefinition(PlanStatus.STAGING)
        );
        NewPlanEntity newPlanEntity = new NewPlanEntity();
        newPlanEntity.setName("JWT plan");
        newPlanEntity.setDescription("JWT plan description");
        newPlanEntity.setValidation(PlanValidationType.MANUAL);
        newPlanEntity.setSecurity(PlanSecurityType.JWT);
        newPlanEntity.setType(PlanType.API);
        newPlanEntity.setStatus(PlanStatus.STAGING);

        final Response response = envTarget().path(API).path("plans").request().post(Entity.json(newPlanEntity));

        assertThat(response.getStatus()).isEqualTo(CREATED_201);
        assertFullPlan(response.readEntity(JsonNode.class), PlanStatus.STAGING);
    }

    @Test
    void should_return_only_plan_summary_after_update_to_caller_without_plan_read() {
        mockV2ApiWithPlanWrites();
        withoutAnyPermission();
        withReadPermission(RolePermission.API_GATEWAY_DEFINITION);
        withPlanUpdatePermission();

        final Response response = planTarget().request().put(Entity.json(planUpdate()));

        assertThat(response.getStatus()).isEqualTo(OK_200);
        assertPlanSummaryOnly(response.readEntity(JsonNode.class), PlanStatus.PUBLISHED);
    }

    @Test
    void should_keep_stored_plan_fields_when_caller_without_gateway_definition_read_sends_plan_summary_back() {
        mockReadableV2Api();
        mockV2ApiWithPlanWrites();
        withoutPermission(RolePermission.API_GATEWAY_DEFINITION);
        JsonNode summary = getPlan();
        assertAbsent(summary, "securityDefinition", "tags", "selection_rule", "excluded_groups");

        final Response response = planTarget().request().put(Entity.json(summary.toString()));

        assertThat(response.getStatus()).isEqualTo(OK_200);
        assertStoredPlanFieldsKept(capturedPlanUpdate());
    }

    @Test
    void should_keep_stored_plan_fields_on_update_by_caller_without_gateway_definition_read() {
        mockV2ApiWithPlanWrites();
        withoutPermission(RolePermission.API_GATEWAY_DEFINITION);

        final Response response = planTarget().request().put(Entity.json(planUpdateWithOtherPlanFields()));

        assertThat(response.getStatus()).isEqualTo(OK_200);
        UpdatePlanEntity planUpdate = capturedPlanUpdate();
        assertStoredPlanFieldsKept(planUpdate);
        assertThat(planUpdate.getDescription()).isEqualTo("Updated description");
    }

    @Test
    void should_keep_stored_plan_fields_on_update_by_caller_without_plan_read() {
        mockV2ApiWithPlanWrites();
        withoutAnyPermission();
        withReadPermission(RolePermission.API_GATEWAY_DEFINITION);
        withPlanUpdatePermission();

        final Response response = planTarget().request().put(Entity.json(planUpdateWithOtherPlanFields()));

        assertThat(response.getStatus()).isEqualTo(OK_200);
        assertStoredPlanFieldsKept(capturedPlanUpdate());
    }

    @Test
    void should_update_plan_fields_from_body_for_caller_with_plan_and_gateway_definition_read() {
        mockV2ApiWithPlanWrites();

        final Response response = planTarget().request().put(Entity.json(planUpdateWithOtherPlanFields()));

        assertThat(response.getStatus()).isEqualTo(OK_200);
        UpdatePlanEntity planUpdate = capturedPlanUpdate();
        assertThat(planUpdate.getSecurityDefinition()).isEqualTo("{\"signature\":\"HMAC_HS512\"}");
        assertThat(planUpdate.getFlows()).extracting(Flow::getName).containsExactly("other-flow");
        assertThat(planUpdate.getTags()).containsExactly("external");
        assertThat(planUpdate.getSelectionRule()).isEqualTo("#context.attributes['other'] != null");
        assertThat(planUpdate.getExcludedGroups()).containsExactly("other-group");
    }

    @Test
    void should_clear_plan_fields_from_body_for_caller_with_plan_and_gateway_definition_read() {
        mockV2ApiWithPlanWrites();
        UpdatePlanEntity clearingUpdate = planUpdate();
        clearingUpdate.setFlows(List.of());

        final Response response = planTarget().request().put(Entity.json(clearingUpdate));

        assertThat(response.getStatus()).isEqualTo(OK_200);
        UpdatePlanEntity planUpdate = capturedPlanUpdate();
        assertThat(planUpdate.getSecurityDefinition()).isNull();
        assertThat(planUpdate.getFlows()).isEmpty();
        assertThat(planUpdate.getTags()).isNull();
        assertThat(planUpdate.getSelectionRule()).isNull();
        assertThat(planUpdate.getExcludedGroups()).isNull();
    }

    @ParameterizedTest
    @CsvSource({ "_close,CLOSED", "_publish,PUBLISHED", "_deprecate,DEPRECATED", "_depreciate,DEPRECATED" })
    void should_return_only_plan_summary_after_status_change_to_caller_without_gateway_definition_read(
        String action,
        PlanStatus expectedStatus
    ) {
        mockV2ApiWithPlanWrites();
        withoutPermission(RolePermission.API_GATEWAY_DEFINITION);

        final Response response = planTarget().path(action).request().post(Entity.json(""));

        assertThat(response.getStatus()).isEqualTo(OK_200);
        assertPlanSummaryOnly(response.readEntity(JsonNode.class), expectedStatus);
    }

    @Test
    void should_return_full_plan_after_update_to_caller_with_plan_and_gateway_definition_read() {
        mockV2ApiWithPlanWrites();
        withOnlyPlanAndGatewayDefinitionRead();
        withPlanUpdatePermission();

        final Response response = planTarget().request().put(Entity.json(planUpdate()));

        assertThat(response.getStatus()).isEqualTo(OK_200);
        assertFullPlan(response.readEntity(JsonNode.class), PlanStatus.PUBLISHED);
    }

    @ParameterizedTest
    @CsvSource({ "_close,CLOSED", "_publish,PUBLISHED", "_deprecate,DEPRECATED", "_depreciate,DEPRECATED" })
    void should_return_full_plan_after_status_change_to_caller_with_plan_and_gateway_definition_read(
        String action,
        PlanStatus expectedStatus
    ) {
        mockV2ApiWithPlanWrites();
        withOnlyPlanAndGatewayDefinitionRead();
        withPlanUpdatePermission();

        final Response response = planTarget().path(action).request().post(Entity.json(""));

        assertThat(response.getStatus()).isEqualTo(OK_200);
        assertFullPlan(response.readEntity(JsonNode.class), expectedStatus);
    }

    @Test
    void should_list_plan_summaries_to_portal_visibility_caller_without_permissions() {
        mockPortalVisibleV2ApiWithPlan();
        withoutPermission(RolePermission.API_PLAN);
        withoutPermission(RolePermission.API_GATEWAY_DEFINITION);
        withoutPermission(RolePermission.API_LOG);

        final Response response = envTarget().path(API).path("plans").request().get();

        assertThat(response.getStatus()).isEqualTo(OK_200);
        assertSinglePlanSummary(response.readEntity(JsonNode.class));
    }

    @ParameterizedTest
    @EnumSource(value = RolePermission.class, names = { "API_PLAN", "API_LOG" })
    void should_list_plan_summaries_to_member_with_read_permission_without_gateway_definition_read(RolePermission permission) {
        mockPortalVisibleV2ApiWithPlan();
        notExposedInPortal();
        withoutAnyPermission();
        withReadPermission(permission);

        final Response response = envTarget().path(API).path("plans").request().get();

        assertThat(response.getStatus()).isEqualTo(OK_200);
        assertSinglePlanSummary(response.readEntity(JsonNode.class));
    }

    @Test
    void should_list_full_plans_to_caller_with_plan_and_gateway_definition_read() {
        mockPortalVisibleV2ApiWithPlan();
        notExposedInPortal();
        withOnlyPlanAndGatewayDefinitionRead();

        final Response response = envTarget().path(API).path("plans").request().get();

        assertThat(response.getStatus()).isEqualTo(OK_200);
        JsonNode plans = response.readEntity(JsonNode.class);
        assertThat(plans).hasSize(1);
        assertFullPlan(plans.get(0), PlanStatus.PUBLISHED);
    }

    @Test
    public void shouldGetApiPlansForV2Api() {
        mockReadableV2Api();
        PlanEntity publishedPlan = buildPlan("published-plan", PlanStatus.PUBLISHED, 1);
        PlanEntity stagingPlan = buildPlan("staging-plan", PlanStatus.STAGING, 2);
        when(planService.findByApi(GraviteeContext.getExecutionContext(), API)).thenReturn(Set.of(publishedPlan, stagingPlan));
        when(groupService.isUserAuthorizedToAccessApiData(any(ApiEntity.class), any(), any())).thenReturn(true);

        final Response response = envTarget().path(API).path("plans").request().get();

        assertEquals(OK_200, response.getStatus());
        List<PlanEntity> plans = response.readEntity(new GenericType<>() {});
        assertNotNull(plans);
        assertEquals(1, plans.size());
        assertEquals("published-plan", plans.get(0).getId());
        verify(apiService).findById(GraviteeContext.getExecutionContext(), API);
    }

    @Test
    public void shouldGetSingleApiPlanForPublicV2Api() {
        PlanEntity planEntity = buildPlan(PLAN, PlanStatus.PUBLISHED, 1);
        when(planService.findById(GraviteeContext.getExecutionContext(), PLAN)).thenReturn(planEntity);

        final Response response = envTarget().path(API).path("plans").path(PLAN).request().get();

        assertEquals(OK_200, response.getStatus());
        assertEquals(PLAN, response.readEntity(PlanEntity.class).getId());
        verify(apiService).findById(GraviteeContext.getExecutionContext(), API);
    }

    @Test
    public void shouldCreateApiPlan() {
        final Response response = envTarget().path(API).path("plans").request().post(Entity.json(newPlanEntity()));
        assertEquals(CREATED_201, response.getStatus());
        assertEquals(
            envTarget().path(API).path("plans").path("new-plan-id").getUri().toString(),
            response.getHeaders().getFirst(HttpHeaders.LOCATION)
        );
    }

    @Test
    public void shouldCloseApiPlan() {
        PlanEntity existingPlan = new PlanEntity();
        existingPlan.setName(PLAN);
        existingPlan.setReferenceId(API);
        existingPlan.setReferenceType(GenericPlanEntity.ReferenceType.API);

        PlanEntity closedPlan = new PlanEntity();
        closedPlan.setId("closed-plan-id");
        when(planService.findById(GraviteeContext.getExecutionContext(), PLAN)).thenReturn(existingPlan);
        when(planService.close(eq(GraviteeContext.getExecutionContext()), any())).thenReturn(closedPlan);

        final Response response = planTarget().path("_close").request().post(Entity.json(""));

        assertEquals(OK_200, response.getStatus());
        verify(planService, times(1)).close(eq(GraviteeContext.getExecutionContext()), eq(PLAN));
        verify(apiService, never()).update(eq(GraviteeContext.getExecutionContext()), eq(API), any());
    }

    @Test
    public void shouldDeleteApiPlan() {
        PlanEntity existingPlan = new PlanEntity();
        existingPlan.setName(PLAN);
        existingPlan.setReferenceId(API);
        existingPlan.setReferenceType(GenericPlanEntity.ReferenceType.API);

        when(planService.findById(GraviteeContext.getExecutionContext(), PLAN)).thenReturn(existingPlan);

        final Response response = planTarget().request().delete();

        assertEquals(NO_CONTENT_204, response.getStatus());
        verify(planService, times(1)).delete(eq(GraviteeContext.getExecutionContext()), eq(PLAN));
    }

    @Test
    public void shouldReturnBadRequestWhenGettingAnApiProductPlan() {
        mockApiProductPlan();

        final Response response = planTarget().request().get();

        assertEquals(BAD_REQUEST_400, response.getStatus());
    }

    @Test
    public void shouldReturnBadRequestWhenUpdatingAnApiProductPlan() {
        mockApiProductPlan();

        UpdatePlanEntity updatePlanEntity = new UpdatePlanEntity();
        updatePlanEntity.setId(PLAN);
        updatePlanEntity.setName("updated-plan");
        updatePlanEntity.setDescription("updated-description");
        updatePlanEntity.setValidation(PlanValidationType.AUTO);

        final Response response = planTarget().request().put(Entity.json(updatePlanEntity));

        assertEquals(BAD_REQUEST_400, response.getStatus());
        verify(planService, never()).update(any(), any());
    }

    @Test
    public void shouldReturnBadRequestWhenDeletingAnApiProductPlan() {
        mockApiProductPlan();

        final Response response = planTarget().request().delete();

        assertEquals(BAD_REQUEST_400, response.getStatus());
        verify(planService, never()).delete(any(), any());
    }

    @Test
    public void shouldReturnBadRequestWhenClosingAnApiProductPlan() {
        mockApiProductPlan();

        final Response response = planTarget().path("_close").request().post(Entity.json(""));

        assertEquals(BAD_REQUEST_400, response.getStatus());
        verify(planService, never()).close(any(), any());
    }

    @Test
    public void shouldReturnBadRequestWhenPublishingAnApiProductPlan() {
        mockApiProductPlan();

        final Response response = planTarget().path("_publish").request().post(Entity.json(""));

        assertEquals(BAD_REQUEST_400, response.getStatus());
        verify(planService, never()).publish(any(), any());
    }

    @Test
    public void shouldReturnBadRequestWhenDeprecatingAnApiProductPlan() {
        mockApiProductPlan();

        final Response response = planTarget().path("_deprecate").request().post(Entity.json(""));

        assertEquals(BAD_REQUEST_400, response.getStatus());
        verify(planService, never()).deprecate(any(), any());
    }

    private void mockApiProductPlan() {
        mockReadableV2Api();
        PlanEntity apiProductPlan = new PlanEntity();
        apiProductPlan.setId(PLAN);
        apiProductPlan.setReferenceId("an-api-product");
        apiProductPlan.setReferenceType(GenericPlanEntity.ReferenceType.API_PRODUCT);
        when(planService.findById(GraviteeContext.getExecutionContext(), PLAN)).thenReturn(apiProductPlan);
    }

    private void mockPortalVisibleV2ApiWithPlan() {
        mockReadableV2Api();
        when(accessControlService.canConsumeApiFromPortal(any(ExecutionContext.class), any(ApiEntity.class))).thenReturn(true);
        when(planService.findById(GraviteeContext.getExecutionContext(), PLAN)).thenReturn(
            planWithFlowsAndSecurityDefinition(PlanStatus.PUBLISHED)
        );
        when(planService.findByApi(GraviteeContext.getExecutionContext(), API)).thenReturn(
            Set.of(planWithFlowsAndSecurityDefinition(PlanStatus.PUBLISHED))
        );
        when(groupService.isUserAuthorizedToAccessApiData(any(ApiEntity.class), any(), any())).thenReturn(true);
    }

    private JsonNode getPlan() {
        final Response response = planTarget().request().get();

        assertThat(response.getStatus()).isEqualTo(OK_200);
        return response.readEntity(JsonNode.class);
    }

    private void mockV2ApiWithPlanWrites() {
        when(planService.findById(GraviteeContext.getExecutionContext(), PLAN)).thenReturn(
            planWithFlowsAndSecurityDefinition(PlanStatus.STAGING)
        );
        when(planService.update(eq(GraviteeContext.getExecutionContext()), any(UpdatePlanEntity.class))).thenReturn(
            planWithFlowsAndSecurityDefinition(PlanStatus.PUBLISHED)
        );
        when(planService.close(GraviteeContext.getExecutionContext(), PLAN)).thenReturn(
            planWithFlowsAndSecurityDefinition(PlanStatus.CLOSED)
        );
        when(planService.publish(GraviteeContext.getExecutionContext(), PLAN)).thenReturn(
            planWithFlowsAndSecurityDefinition(PlanStatus.PUBLISHED)
        );
        when(planService.deprecate(GraviteeContext.getExecutionContext(), PLAN)).thenReturn(
            planWithFlowsAndSecurityDefinition(PlanStatus.DEPRECATED)
        );
    }

    private static PlanEntity planWithFlowsAndSecurityDefinition(PlanStatus status) {
        Flow flow = new Flow();
        flow.setName("plan-flow");
        PlanEntity plan = new PlanEntity();
        plan.setId(PLAN);
        plan.setName("JWT plan");
        plan.setReferenceId(API);
        plan.setReferenceType(GenericPlanEntity.ReferenceType.API);
        plan.setApi(API);
        plan.setStatus(status);
        plan.setType(PlanType.API);
        plan.setValidation(PlanValidationType.MANUAL);
        plan.setSecurity(PlanSecurityType.JWT);
        plan.setSecurityDefinition(SECURITY_DEFINITION);
        plan.setFlows(List.of(flow));
        plan.setDescription("JWT plan description");
        plan.setCharacteristics(List.of("secured"));
        plan.setOrder(2);
        plan.setCommentRequired(true);
        plan.setCommentMessage("Why do you need it?");
        plan.setGeneralConditions("conditions-page");
        plan.setTags(Set.of("internal"));
        plan.setSelectionRule("#context.attributes['jwt'] != null");
        plan.setExcludedGroups(List.of("excluded-group"));
        plan.setCrossId("plan-cross-id");
        plan.setHrid("plan-hrid");
        plan.setEnvironmentId("DEFAULT");
        plan.setCreatedAt(new Date(1_000L));
        plan.setUpdatedAt(new Date(2_000L));
        plan.setPublishedAt(new Date(3_000L));
        plan.setClosedAt(new Date(4_000L));
        return plan;
    }

    private static UpdatePlanEntity planUpdate() {
        UpdatePlanEntity updatePlanEntity = new UpdatePlanEntity();
        updatePlanEntity.setId(PLAN);
        updatePlanEntity.setName("JWT plan");
        updatePlanEntity.setDescription("JWT plan description");
        updatePlanEntity.setValidation(PlanValidationType.AUTO);
        return updatePlanEntity;
    }

    private static UpdatePlanEntity planUpdateWithOtherPlanFields() {
        Flow flow = new Flow();
        flow.setName("other-flow");
        UpdatePlanEntity updatePlanEntity = planUpdate();
        updatePlanEntity.setDescription("Updated description");
        updatePlanEntity.setSecurityDefinition("{\"signature\":\"HMAC_HS512\"}");
        updatePlanEntity.setFlows(List.of(flow));
        updatePlanEntity.setTags(Set.of("external"));
        updatePlanEntity.setSelectionRule("#context.attributes['other'] != null");
        updatePlanEntity.setExcludedGroups(List.of("other-group"));
        return updatePlanEntity;
    }

    private UpdatePlanEntity capturedPlanUpdate() {
        ArgumentCaptor<UpdatePlanEntity> captor = ArgumentCaptor.forClass(UpdatePlanEntity.class);
        verify(planService).update(eq(GraviteeContext.getExecutionContext()), captor.capture());
        return captor.getValue();
    }

    private static void assertStoredPlanFieldsKept(UpdatePlanEntity planUpdate) {
        assertThat(planUpdate.getSecurityDefinition()).isEqualTo(SECURITY_DEFINITION);
        assertThat(planUpdate.getFlows()).extracting(Flow::getName).containsExactly("plan-flow");
        assertThat(planUpdate.getTags()).containsExactly("internal");
        assertThat(planUpdate.getSelectionRule()).isEqualTo("#context.attributes['jwt'] != null");
        assertThat(planUpdate.getExcludedGroups()).containsExactly("excluded-group");
    }

    private static void assertFullPlan(JsonNode plan, PlanStatus expectedStatus) {
        assertThat(plan.get("status").asText()).isEqualTo(expectedStatus.name());
        assertThat(plan.get("security").asText()).isEqualTo(PlanSecurityType.JWT.name());
        assertThat(plan.get("securityDefinition").asText()).isEqualTo(SECURITY_DEFINITION);
        assertThat(plan.get("flows")).hasSize(1);
        assertThat(plan.get("flows").get(0).get("name").asText()).isEqualTo("plan-flow");
        assertThat(plan.get("tags")).hasSize(1);
        assertThat(plan.get("selection_rule").asText()).isEqualTo("#context.attributes['jwt'] != null");
        assertThat(plan.get("excluded_groups")).hasSize(1);
        assertThat(plan.get("crossId").asText()).isEqualTo("plan-cross-id");
    }

    private static void assertSinglePlanSummary(JsonNode plans) {
        assertThat(plans).hasSize(1);
        assertPlanSummaryOnly(plans.get(0), PlanStatus.PUBLISHED);
    }

    private static void assertPlanSummaryOnly(JsonNode plan, PlanStatus expectedStatus) {
        assertThat(plan.get("id").asText()).isEqualTo(PLAN);
        assertThat(plan.get("name").asText()).isEqualTo("JWT plan");
        assertThat(plan.get("security").asText()).isEqualTo(PlanSecurityType.JWT.name());
        assertThat(plan.get("status").asText()).isEqualTo(expectedStatus.name());
        assertThat(plan.get("type").asText()).isEqualTo(PlanType.API.name());
        assertThat(plan.get("validation").asText()).isEqualTo(PlanValidationType.MANUAL.name());
        assertThat(plan.get("api").asText()).isEqualTo(API);
        assertThat(plan.get("description").asText()).isEqualTo("JWT plan description");
        assertThat(plan.get("characteristics")).hasSize(1);
        assertThat(plan.get("order").asInt()).isEqualTo(2);
        assertThat(plan.get("comment_required").asBoolean()).isTrue();
        assertThat(plan.get("comment_message").asText()).isEqualTo("Why do you need it?");
        assertThat(plan.get("general_conditions").asText()).isEqualTo("conditions-page");
        assertThat(plan.path("flows")).isEmpty();
        assertAbsent(
            plan,
            "securityDefinition",
            "tags",
            "selection_rule",
            "excluded_groups",
            "crossId",
            "hrid",
            "environmentId",
            "created_at",
            "updated_at",
            "published_at",
            "closed_at"
        );
    }

    private static void assertAbsent(JsonNode plan, String... fields) {
        for (String field : fields) {
            JsonNode value = plan.path(field);
            assertThat(value.isMissingNode() || value.isNull()).as(field).isTrue();
        }
    }

    private void withoutPermission(RolePermission permission) {
        when(
            permissionService.hasPermission(any(ExecutionContext.class), eq(permission), eq(API), any(RolePermissionAction[].class))
        ).thenReturn(false);
    }

    private void withoutAnyPermission() {
        when(
            permissionService.hasPermission(
                any(ExecutionContext.class),
                any(RolePermission.class),
                anyString(),
                any(RolePermissionAction[].class)
            )
        ).thenReturn(false);
    }

    private void withOnlyPlanAndGatewayDefinitionRead() {
        withoutAnyPermission();
        withReadPermission(RolePermission.API_PLAN);
        withReadPermission(RolePermission.API_GATEWAY_DEFINITION);
    }

    private void withPlanUpdatePermission() {
        when(
            permissionService.hasPermission(
                any(ExecutionContext.class),
                eq(RolePermission.API_PLAN),
                eq(API),
                eq(RolePermissionAction.UPDATE)
            )
        ).thenReturn(true);
    }

    private void notExposedInPortal() {
        when(accessControlService.canConsumeApiFromPortal(any(ExecutionContext.class), any(ApiEntity.class))).thenReturn(false);
    }

    private void withReadPermission(RolePermission permission) {
        when(
            permissionService.hasPermission(any(ExecutionContext.class), eq(permission), eq(API), eq(RolePermissionAction.READ))
        ).thenReturn(true);
    }

    private void withoutPlanOrLogPermission() {
        withoutPermission(RolePermission.API_PLAN);
        withoutPermission(RolePermission.API_LOG);
    }

    private void mockLegacyApi() {
        ApiEntity legacyApi = new ApiEntity();
        legacyApi.setId(API);
        legacyApi.setVisibility(Visibility.PUBLIC);
        legacyApi.setGraviteeDefinitionVersion(DefinitionVersion.V2.getLabel());
        when(apiSearchServiceV4.findGenericById(any(ExecutionContext.class), eq(API), eq(false), eq(false), eq(false))).thenReturn(
            legacyApi
        );
        when(apiService.findById(any(ExecutionContext.class), eq(API))).thenReturn(legacyApi);

        PlanEntity createdPlanEntity = new PlanEntity();
        createdPlanEntity.setId("new-plan-id");
        when(planService.create(eq(GraviteeContext.getExecutionContext()), any())).thenReturn(createdPlanEntity);
    }

    private void mockUnsupportedApi(DefinitionVersion definitionVersion) {
        io.gravitee.rest.api.model.v4.api.ApiEntity api = new io.gravitee.rest.api.model.v4.api.ApiEntity();
        api.setId(API);
        api.setDefinitionVersion(definitionVersion);
        when(apiSearchServiceV4.findGenericById(GraviteeContext.getExecutionContext(), API, false, false, false)).thenReturn(api);
    }

    private static NewPlanEntity newPlanEntity() {
        NewPlanEntity newPlanEntity = new NewPlanEntity();
        newPlanEntity.setName(PLAN);
        newPlanEntity.setDescription("my-plan-description");
        newPlanEntity.setValidation(PlanValidationType.AUTO);
        newPlanEntity.setSecurity(PlanSecurityType.KEY_LESS);
        newPlanEntity.setType(PlanType.API);
        newPlanEntity.setStatus(PlanStatus.STAGING);
        return newPlanEntity;
    }

    private void mockReadableV2Api() {
        ApiEntity v2Api = readableV2Api();
        when(apiSearchServiceV4.findGenericById(GraviteeContext.getExecutionContext(), API, false, false, false)).thenReturn(v2Api);
        when(apiService.findById(GraviteeContext.getExecutionContext(), API)).thenReturn(v2Api);
    }

    private WebTarget planTarget() {
        return envTarget().path(API).path("plans").path(PLAN);
    }

    private static ApiEntity readableV2Api() {
        ApiEntity api = new ApiEntity();
        api.setId(API);
        api.setVisibility(Visibility.PUBLIC);
        api.setGraviteeDefinitionVersion(DefinitionVersion.V2.getLabel());
        return api;
    }

    private static PlanEntity buildPlan(String id, PlanStatus status, int order) {
        PlanEntity plan = new PlanEntity();
        plan.setId(id);
        plan.setReferenceId(API);
        plan.setReferenceType(GenericPlanEntity.ReferenceType.API);
        plan.setStatus(status);
        plan.setOrder(order);
        plan.setSecurity(PlanSecurityType.KEY_LESS);
        return plan;
    }
}
