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

import io.gravitee.definition.model.Proxy;
import io.gravitee.definition.model.VirtualHost;
import io.gravitee.definition.model.flow.Flow;
import io.gravitee.rest.api.model.PlanEntity;
import io.gravitee.rest.api.model.Visibility;
import io.gravitee.rest.api.model.api.ApiEntity;
import io.gravitee.rest.api.model.api.ApiLifecycleState;
import io.gravitee.rest.api.model.api.DuplicateApiEntity;
import io.gravitee.rest.api.model.api.UpdateApiEntity;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.model.promotion.PromotionEntity;
import io.gravitee.rest.api.model.promotion.PromotionRequestEntity;
import io.gravitee.rest.api.service.common.GraviteeContext;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.Response;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The API read and update endpoints for a caller who cannot read the API definition (API flows) or the plan gateway details
 * (API_PLAN[READ] and API_GATEWAY_DEFINITION[READ]).
 */
public class ApiResourcePlanAndFlowReadTest extends AbstractResourceTest {

    private static final String API = "my-api";

    private static final List<Flow> STORED_FLOWS = List.of(aFlow("stored"));
    private static final String EXPORTED_API = """
        {"id":"my-api","plans":[{"id":"stored-plan","security":"API_KEY","securityDefinition":"stored-config","flows":[]}]}""";

    @Override
    protected String contextPath() {
        return "apis/";
    }

    @BeforeEach
    public void init() {
        doReturn(aStoredApi()).when(apiService).findById(GraviteeContext.getExecutionContext(), API);
        doReturn(aStoredApi()).when(apiService).update(eq(GraviteeContext.getExecutionContext()), eq(API), any(), eq(true));
        when(apiExportService.exportAsJson(any(), eq(API), anyString(), any(String[].class))).thenReturn(EXPORTED_API);
    }

    @AfterEach
    public void cleanUp() {
        reset(apiService, apiExportService, jsonPatchService, promotionService, apiDuplicatorService);
    }

    @Test
    public void update_should_take_flows_and_plans_from_the_request_for_a_caller_who_can_read_them() {
        Response response = envTarget(API).request().put(Entity.json(anUpdate()));

        assertThat(response.getStatus()).isEqualTo(OK_200);
        verify(apiService).update(
            eq(GraviteeContext.getExecutionContext()),
            eq(API),
            argThat(update -> update.getFlows().isEmpty() && update.getPlans().size() == 1),
            eq(true)
        );
    }

    @Test
    public void update_should_keep_stored_flows_for_a_caller_who_cannot_read_the_definition() {
        deny(RolePermission.API_DEFINITION);

        Response response = envTarget(API).request().put(Entity.json(anUpdate()));

        assertThat(response.getStatus()).isEqualTo(OK_200);
        verify(apiService).update(
            eq(GraviteeContext.getExecutionContext()),
            eq(API),
            argThat(update -> STORED_FLOWS.equals(update.getFlows())),
            eq(true)
        );
    }

    @Test
    public void update_should_leave_plans_unchanged_for_a_caller_who_cannot_read_the_plan_gateway_details() {
        deny(RolePermission.API_GATEWAY_DEFINITION);

        Response response = envTarget(API).request().put(Entity.json(anUpdate()));

        assertThat(response.getStatus()).isEqualTo(OK_200);
        verify(apiService).update(
            eq(GraviteeContext.getExecutionContext()),
            eq(API),
            argThat(update -> update.getPlans() == null),
            eq(true)
        );
    }

    @Test
    public void deploy_should_return_the_pictures_as_stored() {
        when(apiService.deploy(any(), eq(API), any(), any(), any())).thenReturn(aStoredApi());

        Response response = envTarget(API).path("deploy").request().post(Entity.json(null));

        assertThat(response.getStatus()).isEqualTo(OK_200);
        assertThat(response.readEntity(ApiEntity.class).getPictureUrl()).isNull();
    }

    @Test
    public void get_should_return_flows_to_a_caller_who_can_read_the_definition() {
        Response response = envTarget(API).request().get();

        assertThat(response.getStatus()).isEqualTo(OK_200);
        assertThat(response.readEntity(ApiEntity.class).getFlows()).hasSize(1);
    }

    @Test
    public void get_should_not_return_flows_to_a_caller_who_cannot_read_the_definition() {
        deny(RolePermission.API_DEFINITION);

        Response response = envTarget(API).request().get();

        assertThat(response.getStatus()).isEqualTo(OK_200);
        assertThat(response.readEntity(ApiEntity.class).getFlows()).isNullOrEmpty();
    }

    @Test
    public void update_should_not_return_flows_to_a_caller_who_cannot_read_the_definition() {
        deny(RolePermission.API_DEFINITION);

        Response response = envTarget(API).request().put(Entity.json(anUpdate()));

        assertThat(response.getStatus()).isEqualTo(OK_200);
        assertThat(response.readEntity(ApiEntity.class).getFlows()).isNullOrEmpty();
    }

    @Test
    public void environment_import_should_not_return_plans_to_a_caller_who_cannot_read_the_plan_gateway_details() {
        deny(RolePermission.API_GATEWAY_DEFINITION);
        when(apiDuplicatorService.updateWithImportedDefinition(any(), any(Object.class))).thenReturn(aStoredApi());

        Response response = envTarget("import").request().put(Entity.json("{\"id\":\"my-api\"}"));

        assertThat(response.getStatus()).isEqualTo(OK_200);
        assertThat(response.readEntity(ApiEntity.class).getPlans()).isNullOrEmpty();
    }

    @Test
    public void environment_import_should_return_plans_to_a_caller_who_can_read_them() {
        when(apiDuplicatorService.updateWithImportedDefinition(any(), any(Object.class))).thenReturn(aStoredApi());

        Response response = envTarget("import").request().put(Entity.json("{\"id\":\"my-api\"}"));

        assertThat(response.getStatus()).isEqualTo(OK_200);
        assertThat(response.readEntity(ApiEntity.class).getPlans()).hasSize(1);
    }

    @Test
    public void get_should_return_plans_to_a_caller_who_can_read_the_plan_gateway_details() {
        Response response = envTarget(API).request().get();

        assertThat(response.getStatus()).isEqualTo(OK_200);
        assertThat(response.readEntity(ApiEntity.class).getPlans()).extracting(PlanEntity::getId).containsExactly("stored-plan");
    }

    @Test
    public void get_should_not_return_plans_to_a_caller_who_cannot_read_the_plan_gateway_details() {
        deny(RolePermission.API_GATEWAY_DEFINITION);

        Response response = envTarget(API).request().get();

        assertThat(response.getStatus()).isEqualTo(OK_200);
        assertThat(response.readEntity(ApiEntity.class).getPlans()).isNullOrEmpty();
    }

    @Test
    public void update_should_not_return_plans_to_a_caller_who_cannot_read_the_plan_gateway_details() {
        deny(RolePermission.API_PLAN);

        Response response = envTarget(API).request().put(Entity.json(anUpdate()));

        assertThat(response.getStatus()).isEqualTo(OK_200);
        assertThat(response.readEntity(ApiEntity.class).getPlans()).isNullOrEmpty();
    }

    @Test
    public void export_should_return_plan_gateway_details_to_a_caller_who_can_read_them() {
        Response response = envTarget(API).path("export").request().get();

        assertThat(response.getStatus()).isEqualTo(OK_200);
        assertThat(response.readEntity(String.class)).contains("stored-config");
    }

    @Test
    public void export_should_leave_plan_gateway_details_out_for_a_caller_who_cannot_read_them() {
        deny(RolePermission.API_GATEWAY_DEFINITION);

        Response response = envTarget(API).path("export").request().get();

        assertThat(response.getStatus()).isEqualTo(OK_200);
        assertThat(response.readEntity(String.class)).contains("stored-plan", "API_KEY").doesNotContain("stored-config", "flows");
    }

    @Test
    public void definition_should_leave_plan_gateway_details_out_for_a_caller_who_cannot_read_them() {
        deny(RolePermission.API_PLAN);

        Response response = envTarget(API).path("definition").request().get();

        assertThat(response.getStatus()).isEqualTo(OK_200);
        assertThat(response.readEntity(String.class)).contains("stored-plan").doesNotContain("stored-config");
    }

    @Test
    public void definition_patch_should_apply_to_the_definition_the_caller_can_read() {
        deny(RolePermission.API_GATEWAY_DEFINITION);
        when(jsonPatchService.execute(anyString(), any())).thenAnswer(invocation -> invocation.getArgument(0));

        Response response = envTarget(API).path("definition").queryParam("dryRun", true).request().method("PATCH", Entity.json(List.of()));

        assertThat(response.getStatus()).isEqualTo(OK_200);
        assertThat(response.readEntity(String.class)).contains("stored-plan").doesNotContain("stored-config");
        verify(jsonPatchService).execute(argThat(definition -> !definition.contains("stored-config")), any());
    }

    @Test
    public void definition_patch_should_apply_to_the_full_definition_for_a_caller_who_can_read_it() {
        when(jsonPatchService.execute(anyString(), any())).thenAnswer(invocation -> invocation.getArgument(0));

        Response response = envTarget(API).path("definition").queryParam("dryRun", true).request().method("PATCH", Entity.json(List.of()));

        assertThat(response.getStatus()).isEqualTo(OK_200);
        assertThat(response.readEntity(String.class)).contains("stored-config");
    }

    @Test
    public void promote_should_leave_the_plan_gateway_details_out_of_the_promoted_definition_for_a_caller_who_cannot_read_them()
        throws Exception {
        givenAPromotion();
        deny(RolePermission.API_GATEWAY_DEFINITION);

        Response response = envTarget(API).path("_promote").request().post(Entity.json(new PromotionRequestEntity()));

        assertThat(response.getStatus()).isEqualTo(OK_200);
        assertThat(response.readEntity(PromotionEntity.class).getApiDefinition()).contains("stored-plan").doesNotContain("stored-config");
    }

    @Test
    public void promote_should_return_the_promoted_definition_in_full_to_a_caller_who_can_read_it() throws Exception {
        givenAPromotion();

        Response response = envTarget(API).path("_promote").request().post(Entity.json(new PromotionRequestEntity()));

        assertThat(response.getStatus()).isEqualTo(OK_200);
        assertThat(response.readEntity(PromotionEntity.class).getApiDefinition()).contains("stored-config");
    }

    private void givenAPromotion() throws Exception {
        var promotion = new PromotionEntity();
        promotion.setId("promotion");
        promotion.setApiDefinition(EXPORTED_API);
        when(promotionService.create(any(), any(), eq(API), any(), any())).thenReturn(promotion);
        when(promotionService.promote(any(), eq("promotion"))).thenReturn(promotion);
    }

    @Test
    public void crd_should_be_exported_to_a_caller_who_can_read_the_plan_gateway_details() {
        when(apiExportService.exportAsCustomResourceDefinition(any(), eq(API), any())).thenReturn("kind: ApiDefinition");

        Response response = envTarget(API).path("crd").request().get();

        assertThat(response.getStatus()).isEqualTo(OK_200);
    }

    @Test
    public void crd_should_be_refused_to_a_caller_who_cannot_read_the_plan_gateway_details() {
        deny(RolePermission.API_GATEWAY_DEFINITION);

        Response response = envTarget(API).path("crd").request().get();

        assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
        assertThat(response.readEntity(Map.class)).containsEntry("technicalCode", "permission.missing");
        verify(apiExportService, never()).exportAsCustomResourceDefinition(any(), any(), any());
    }

    @Test
    public void duplicate_should_refuse_to_copy_the_plans_for_a_caller_who_cannot_read_their_gateway_details() {
        deny(RolePermission.API_GATEWAY_DEFINITION);

        Response response = envTarget(API).path("duplicate").request().post(Entity.json(aDuplicate(List.of())));

        assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
        assertThat(response.readEntity(Map.class)).containsEntry("technicalCode", "permission.missing");
        verify(apiDuplicatorService, never()).duplicate(any(), any(), any());
    }

    @Test
    public void duplicate_should_copy_the_api_without_its_plans_for_a_caller_who_cannot_read_their_gateway_details() {
        deny(RolePermission.API_GATEWAY_DEFINITION);
        when(apiDuplicatorService.duplicate(any(), any(), any())).thenReturn(aStoredApi());

        Response response = envTarget(API).path("duplicate").request().post(Entity.json(aDuplicate(List.of("plans"))));

        assertThat(response.getStatus()).isEqualTo(OK_200);
    }

    @Test
    public void crd_should_be_refused_to_a_caller_who_cannot_read_the_plans() {
        deny(RolePermission.API_PLAN);

        Response response = envTarget(API).path("crd").request().get();

        assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
        verify(apiExportService, never()).exportAsCustomResourceDefinition(any(), any(), any());
    }

    @Test
    public void duplicate_without_filtered_fields_should_refuse_to_copy_the_plans() {
        deny(RolePermission.API_GATEWAY_DEFINITION);

        Response response = envTarget(API).path("duplicate").request().post(Entity.json(aDuplicate(null)));

        assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
        verify(apiDuplicatorService, never()).duplicate(any(), any(), any());
    }

    @Test
    public void definition_patch_response_should_leave_plan_gateway_details_out() {
        deny(RolePermission.API_GATEWAY_DEFINITION);
        when(jsonPatchService.execute(anyString(), any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(apiDuplicatorService.updateWithImportedDefinition(any(), anyString())).thenReturn(aStoredApi());

        Response response = envTarget(API).path("definition").request().method("PATCH", Entity.json(List.of()));

        assertThat(response.getStatus()).isEqualTo(OK_200);
        assertThat(response.readEntity(String.class)).contains("stored-plan").doesNotContain("stored-config");
    }

    @Test
    public void deploy_should_not_return_plans_to_a_caller_who_cannot_read_the_plan_gateway_details() {
        deny(RolePermission.API_GATEWAY_DEFINITION);
        when(apiService.deploy(any(), eq(API), any(), any(), any())).thenReturn(aStoredApi());

        Response response = envTarget(API).path("deploy").request().post(Entity.json(null));

        assertThat(response.getStatus()).isEqualTo(OK_200);
        assertThat(response.readEntity(ApiEntity.class).getPlans()).isNullOrEmpty();
    }

    private static DuplicateApiEntity aDuplicate(List<String> filteredFields) {
        var duplicate = new DuplicateApiEntity();
        duplicate.setContextPath("/copy");
        duplicate.setVersion("1");
        duplicate.setFilteredFields(filteredFields);
        return duplicate;
    }

    private UpdateApiEntity anUpdate() {
        var update = new UpdateApiEntity();
        update.setName(API);
        update.setVersion("1");
        update.setDescription("description");
        update.setVisibility(Visibility.PUBLIC);
        update.setLifecycleState(ApiLifecycleState.CREATED);
        update.setProxy(aProxy());
        update.setFlows(List.of());
        update.setPlans(Set.of(aPlan("sent-plan")));
        return update;
    }

    private void deny(RolePermission permission) {
        when(permissionService.hasPermission(GraviteeContext.getExecutionContext(), permission, API, RolePermissionAction.READ)).thenReturn(
            false
        );
    }

    /** A fresh instance per call: the resource filters the entity it returns in place. */
    private static ApiEntity aStoredApi() {
        var api = new ApiEntity();
        api.setId(API);
        api.setName(API);
        api.setVersion("1");
        api.setUpdatedAt(new Date());
        api.setProxy(aProxy());
        api.setFlows(STORED_FLOWS);
        api.setPlans(Set.of(aPlan("stored-plan")));
        return api;
    }

    private static Proxy aProxy() {
        var proxy = new Proxy();
        proxy.setVirtualHosts(List.of(new VirtualHost("/test")));
        return proxy;
    }

    private static Flow aFlow(String name) {
        var flow = new Flow();
        flow.setName(name);
        return flow;
    }

    private static PlanEntity aPlan(String id) {
        var plan = new PlanEntity();
        plan.setId(id);
        plan.setName(id);
        plan.setApi(API);
        return plan;
    }
}
