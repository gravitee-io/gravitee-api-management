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

import static io.gravitee.rest.api.model.permissions.RolePermission.API_GATEWAY_DEFINITION;
import static io.gravitee.rest.api.model.permissions.RolePermission.API_PLAN;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.*;
import static java.util.Comparator.comparingInt;

import io.gravitee.common.http.MediaType;
import io.gravitee.rest.api.management.rest.resource.param.PlanSecurityParam;
import io.gravitee.rest.api.management.rest.resource.param.PlanStatusParam;
import io.gravitee.rest.api.model.*;
import io.gravitee.rest.api.model.api.ApiEntity;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.model.v4.plan.GenericPlanEntity;
import io.gravitee.rest.api.rest.annotation.Permission;
import io.gravitee.rest.api.rest.annotation.Permissions;
import io.gravitee.rest.api.service.AccessControlService;
import io.gravitee.rest.api.service.GroupService;
import io.gravitee.rest.api.service.PlanService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.ForbiddenAccessException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.Explode;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.*;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.container.ResourceContext;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.Response;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * @author David BRASSELY (david.brassely at graviteesource.com)
 * @author Nicolas GERAUD (nicolas.geraud at graviteesource.com)
 * @author GraviteeSource Team
 */
@Tag(
    name = "API Plans",
    description = "Manage API plans. Only V2 API definitions are supported on Management API v1. For V4 or Federated APIs, use Management API v2 (/management/v2/environments/{envId}/apis/{apiId}/plans)."
)
public class ApiPlansResource extends AbstractResource {

    static final String UNSUPPORTED_DEFINITION_VERSION = "API definition version not supported (use Management API v2 for V4/Federated)";
    static final String PLAN_SUMMARY_NOTE =
        " Callers without both the API_PLAN[READ] and API_GATEWAY_DEFINITION[READ] permissions get the plan summary:" +
        " flows and paths are empty, and the security definition, tags, selection rule, excluded groups and dates are left out." +
        " When such a caller updates the plan, these fields keep their stored values.";

    @Inject
    private PlanService planService;

    @Inject
    private GroupService groupService;

    @Inject
    private AccessControlService accessControlService;

    @Context
    private ResourceContext resourceContext;

    @SuppressWarnings("UnresolvedRestParam")
    @PathParam("api")
    @Parameter(name = "api", hidden = true)
    private String api;

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(summary = "List plans for an API", description = "List all the plans accessible to the current user." + PLAN_SUMMARY_NOTE)
    @ApiResponse(
        responseCode = "200",
        description = "List accessible plans for current user",
        content = @Content(
            mediaType = MediaType.APPLICATION_JSON,
            array = @ArraySchema(schema = @Schema(implementation = PlanEntity.class), uniqueItems = true)
        )
    )
    @ApiResponse(responseCode = "400", description = UNSUPPORTED_DEFINITION_VERSION)
    @ApiResponse(responseCode = "500", description = "Internal server error")
    public List<PlanEntity> getApiPlans(
        @QueryParam("status") @DefaultValue("PUBLISHED") @Parameter(
            explode = Explode.FALSE,
            schema = @Schema(type = "array")
        ) final PlanStatusParam wishedStatus,
        @QueryParam("security") @Parameter(explode = Explode.FALSE, schema = @Schema(type = "array")) final PlanSecurityParam security
    ) {
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        assertLegacyApiSupported(executionContext, api);
        ApiEntity apiEntity = apiService.findById(executionContext, api);

        if (
            !hasPermission(executionContext, RolePermission.API_PLAN, api, RolePermissionAction.READ) &&
            !hasPermission(executionContext, RolePermission.API_LOG, api, RolePermissionAction.READ) &&
            !isPublicAndExposedInPortal(executionContext, apiEntity)
        ) {
            throw new ForbiddenAccessException();
        }

        return planService
            .findByApi(executionContext, api)
            .stream()
            .filter(
                plan ->
                    wishedStatus.contains(plan.getStatus()) &&
                    ((isAuthenticated() && isAdmin()) ||
                        groupService.isUserAuthorizedToAccessApiData(apiEntity, plan.getExcludedGroups(), getAuthenticatedUserOrNull()))
            )
            .filter(plan -> security == null || security.contains(plan.getSecurity()))
            .sorted(comparingInt(PlanEntity::getOrder))
            .map(this::filterSensitiveData)
            .collect(Collectors.toList());
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(summary = "Create a plan", description = "User must have the MANAGE_PLANS permission to use this service")
    @ApiResponse(
        responseCode = "201",
        description = "Plan successfully created",
        content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = PlanEntity.class))
    )
    @ApiResponse(responseCode = "400", description = UNSUPPORTED_DEFINITION_VERSION)
    @ApiResponse(responseCode = "500", description = "Internal server error")
    @Permissions({ @Permission(value = API_PLAN, acls = CREATE) })
    public Response createApiPlan(@Parameter(name = "plan", required = true) @Valid @NotNull NewPlanEntity newPlanEntity) {
        assertLegacyApiSupported(GraviteeContext.getExecutionContext(), api);
        newPlanEntity.setReferenceId(api);
        newPlanEntity.setReferenceType(GenericPlanEntity.ReferenceType.API);

        PlanEntity planEntity = planService.create(GraviteeContext.getExecutionContext(), newPlanEntity);

        return Response.created(this.getLocationHeader(planEntity.getId())).entity(planEntity).build();
    }

    @PUT
    @Path("/{plan}")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(
        summary = "Update a plan",
        description = "User must have the MANAGE_PLANS permission to use this service." + PLAN_SUMMARY_NOTE
    )
    @ApiResponse(
        responseCode = "200",
        description = "Plan successfully updated",
        content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = PlanEntity.class))
    )
    @ApiResponse(responseCode = "400", description = "Bad plan format or " + UNSUPPORTED_DEFINITION_VERSION)
    @ApiResponse(responseCode = "500", description = "Internal server error")
    @Permissions({ @Permission(value = API_PLAN, acls = UPDATE) })
    public Response updateApiPlan(
        @PathParam("plan") String plan,
        @Parameter(name = "plan", required = true) @Valid @NotNull UpdatePlanEntity updatePlanEntity
    ) {
        assertLegacyApiSupported(GraviteeContext.getExecutionContext(), api);
        if (updatePlanEntity.getId() != null && !plan.equals(updatePlanEntity.getId())) {
            return Response.status(Response.Status.BAD_REQUEST)
                .entity("'plan' parameter does not correspond to the plan to update")
                .build();
        }

        // Force ID
        updatePlanEntity.setId(plan);

        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        PlanEntity planEntity = planService.findById(executionContext, plan);
        if (planDoesNotBelongToApi(planEntity)) {
            return Response.status(Response.Status.BAD_REQUEST).entity("'plan' parameter does not correspond to the current API").build();
        }

        if (!canReadFullPlan(planEntity.getReferenceId())) {
            keepFieldsLeftOutOfSummary(updatePlanEntity, planEntity);
        }

        planEntity = planService.update(executionContext, updatePlanEntity);
        return Response.ok(filterSensitiveData(planEntity)).build();
    }

    @GET
    @Path("/{plan}")
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(summary = "Get a plan", description = "User must have the READ permission to use this service." + PLAN_SUMMARY_NOTE)
    @ApiResponse(
        responseCode = "200",
        description = "Plan information",
        content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = PlanEntity.class))
    )
    @ApiResponse(responseCode = "400", description = UNSUPPORTED_DEFINITION_VERSION)
    @ApiResponse(responseCode = "500", description = "Internal server error")
    public Response getApiPlan(@PathParam("plan") String plan) {
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        assertLegacyApiSupported(executionContext, api);
        if (
            isPublicAndExposedInPortal(executionContext, apiService.findById(executionContext, api)) ||
            hasPermission(GraviteeContext.getExecutionContext(), API_PLAN, api, READ)
        ) {
            PlanEntity planEntity = planService.findById(executionContext, plan);
            if (planDoesNotBelongToApi(planEntity)) {
                return Response.status(Response.Status.BAD_REQUEST)
                    .entity("'plan' parameter does not correspond to the current API")
                    .build();
            }

            return Response.ok(filterSensitiveData(planEntity)).build();
        }
        throw new ForbiddenAccessException();
    }

    @DELETE
    @Path("/{plan}")
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(summary = "Delete a plan", description = "User must have the MANAGE_PLANS permission to use this service")
    @ApiResponse(responseCode = "204", description = "Plan successfully deleted")
    @ApiResponse(responseCode = "400", description = UNSUPPORTED_DEFINITION_VERSION)
    @ApiResponse(responseCode = "500", description = "Internal server error")
    @Permissions({ @Permission(value = API_PLAN, acls = DELETE) })
    public Response deleteApiPlan(@PathParam("plan") String plan) {
        assertLegacyApiSupported(GraviteeContext.getExecutionContext(), api);
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        PlanEntity planEntity = planService.findById(executionContext, plan);
        if (planDoesNotBelongToApi(planEntity)) {
            return Response.status(Response.Status.BAD_REQUEST).entity("'plan' parameter does not correspond to the current API").build();
        }

        planService.delete(executionContext, plan);

        return Response.noContent().build();
    }

    @POST
    @Path("/{plan}/_close")
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(
        summary = "Close  a plan",
        description = "User must have the MANAGE_PLANS permission to use this service." + PLAN_SUMMARY_NOTE
    )
    @ApiResponse(
        responseCode = "200",
        description = "Plan successfully closed",
        content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = PlanEntity.class))
    )
    @ApiResponse(responseCode = "400", description = UNSUPPORTED_DEFINITION_VERSION)
    @ApiResponse(responseCode = "500", description = "Internal server error")
    @Permissions({ @Permission(value = API_PLAN, acls = UPDATE) })
    public Response closeApiPlan(@PathParam("plan") String plan) {
        assertLegacyApiSupported(GraviteeContext.getExecutionContext(), api);
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        PlanEntity planEntity = planService.findById(executionContext, plan);
        if (planDoesNotBelongToApi(planEntity)) {
            return Response.status(Response.Status.BAD_REQUEST).entity("'plan' parameter does not correspond to the current API").build();
        }

        PlanEntity closedPlan = planService.close(executionContext, plan);

        return Response.ok(filterSensitiveData(closedPlan)).build();
    }

    @POST
    @Path("/{plan}/_publish")
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(
        summary = "Publicly publish plan",
        description = "User must have the MANAGE_PLANS permission to use this service." + PLAN_SUMMARY_NOTE
    )
    @ApiResponse(
        responseCode = "204",
        description = "Plan successfully published",
        content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = PlanEntity.class))
    )
    @ApiResponse(responseCode = "400", description = UNSUPPORTED_DEFINITION_VERSION)
    @ApiResponse(responseCode = "500", description = "Internal server error")
    @Permissions({ @Permission(value = API_PLAN, acls = UPDATE) })
    public Response publishApiPlan(@PathParam("plan") String plan) {
        assertLegacyApiSupported(GraviteeContext.getExecutionContext(), api);
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        PlanEntity planEntity = planService.findById(executionContext, plan);
        if (planDoesNotBelongToApi(planEntity)) {
            return Response.status(Response.Status.BAD_REQUEST).entity("'plan' parameter does not correspond to the current API").build();
        }

        return Response.ok(filterSensitiveData(planService.publish(executionContext, plan))).build();
    }

    @POST
    @Deprecated
    @Path("/{plan}/_depreciate")
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(
        summary = "Deprecated, use '_deprecate' instead. Deprecate a plan",
        deprecated = true,
        description = "User must have the API_PLAN[UPDATE] permission to use this service." + PLAN_SUMMARY_NOTE
    )
    @ApiResponse(
        responseCode = "204",
        description = "Plan successfully deprecated",
        content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = PlanEntity.class))
    )
    @ApiResponse(responseCode = "400", description = UNSUPPORTED_DEFINITION_VERSION)
    @ApiResponse(responseCode = "500", description = "Internal server error")
    @Permissions({ @Permission(value = API_PLAN, acls = UPDATE) })
    public Response depreciateApiPlan(@PathParam("plan") String plan) {
        return this.deprecateApiPlan(plan);
    }

    @POST
    @Path("/{plan}/_deprecate")
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(
        summary = "Deprecate a plan",
        description = "User must have the API_PLAN[UPDATE] permission to use this service." + PLAN_SUMMARY_NOTE
    )
    @ApiResponse(
        responseCode = "204",
        description = "Plan successfully deprecated",
        content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = PlanEntity.class))
    )
    @ApiResponse(responseCode = "400", description = UNSUPPORTED_DEFINITION_VERSION)
    @ApiResponse(responseCode = "500", description = "Internal server error")
    @Permissions({ @Permission(value = API_PLAN, acls = UPDATE) })
    public Response deprecateApiPlan(@PathParam("plan") String plan) {
        assertLegacyApiSupported(GraviteeContext.getExecutionContext(), api);
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        PlanEntity planEntity = planService.findById(executionContext, plan);
        if (planDoesNotBelongToApi(planEntity)) {
            return Response.status(Response.Status.BAD_REQUEST).entity("'plan' parameter does not correspond to the current API").build();
        }

        return Response.ok(filterSensitiveData(planService.deprecate(executionContext, plan))).build();
    }

    private boolean planDoesNotBelongToApi(PlanEntity planEntity) {
        return (
            !GenericPlanEntity.ReferenceType.API.equals(planEntity.getReferenceType()) || !Objects.equals(api, planEntity.getReferenceId())
        );
    }

    private boolean canReadFullPlan(String apiId) {
        return (
            hasPermission(GraviteeContext.getExecutionContext(), API_GATEWAY_DEFINITION, apiId, RolePermissionAction.READ) &&
            hasPermission(GraviteeContext.getExecutionContext(), API_PLAN, apiId, RolePermissionAction.READ)
        );
    }

    private static void keepFieldsLeftOutOfSummary(UpdatePlanEntity updatePlanEntity, PlanEntity storedPlan) {
        updatePlanEntity.setSecurityDefinition(storedPlan.getSecurityDefinition());
        updatePlanEntity.setFlows(storedPlan.getFlows());
        updatePlanEntity.setTags(storedPlan.getTags());
        updatePlanEntity.setSelectionRule(storedPlan.getSelectionRule());
        updatePlanEntity.setExcludedGroups(storedPlan.getExcludedGroups());
    }

    private PlanEntity filterSensitiveData(PlanEntity entity) {
        if (canReadFullPlan(entity.getReferenceId())) {
            // Return complete information if user has permission.
            return entity;
        }

        PlanEntity filtered = new PlanEntity();

        filtered.setId(entity.getId());
        filtered.setCharacteristics(entity.getCharacteristics());
        filtered.setName(entity.getName());
        filtered.setDescription(entity.getDescription());
        filtered.setOrder(entity.getOrder());
        filtered.setSecurity(entity.getSecurity());
        filtered.setType(entity.getType());
        filtered.setValidation(entity.getValidation());
        filtered.setStatus(entity.getStatus());
        filtered.setApi(entity.getApi());
        filtered.setCommentRequired(entity.isCommentRequired());
        filtered.setCommentMessage(entity.getCommentMessage());
        filtered.setGeneralConditions(entity.getGeneralConditions());

        return filtered;
    }

    private boolean isPublicAndExposedInPortal(ExecutionContext executionContext, ApiEntity apiEntity) {
        return (
            Visibility.PUBLIC.equals(apiEntity.getVisibility()) && accessControlService.canConsumeApiFromPortal(executionContext, apiEntity)
        );
    }
}
