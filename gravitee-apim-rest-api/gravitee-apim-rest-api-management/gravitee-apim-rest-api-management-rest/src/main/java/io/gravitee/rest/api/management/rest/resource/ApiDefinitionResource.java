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

import com.fasterxml.jackson.databind.JsonNode;
import io.gravitee.apim.infra.json.jackson.PlanGatewayDetailsPayloadMask;
import io.gravitee.common.http.MediaType;
import io.gravitee.rest.api.model.*;
import io.gravitee.rest.api.model.api.ApiEntity;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.rest.annotation.Permission;
import io.gravitee.rest.api.rest.annotation.Permissions;
import io.gravitee.rest.api.service.*;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.ForbiddenAccessException;
import io.gravitee.rest.api.service.exceptions.JsonPatchTestFailedException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.Response;
import java.util.*;

/**
 * @author GraviteeSource Team
 */
@Tag(name = "API Definition")
public class ApiDefinitionResource extends AbstractResource {

    private static final String EXPORT_VERSION = "default";

    @Inject
    private ApiExportService apiExportService;

    @Inject
    private ApiDuplicatorService apiDuplicatorService;

    @Inject
    private JsonPatchService jsonPatchService;

    @SuppressWarnings("UnresolvedRestParam")
    @PathParam("api")
    @Parameter(name = "api", hidden = true)
    private String api;

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(
        summary = "Export the API definition in JSON format",
        description = "User must have the API_DEFINITION[READ] permission and at least one management (create, update, or delete) permission on the API to use this service." +
            ApiResource.EXPORTED_PLANS_NOTE
    )
    @ApiResponse(
        responseCode = "200",
        description = "API definition",
        content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = JsonNode.class))
    )
    @ApiResponse(responseCode = "500", description = "Internal server error")
    @Permissions({ @Permission(value = RolePermission.API_DEFINITION, acls = RolePermissionAction.READ) })
    public Response getApiDefinition() {
        requireCanManageApi(api);
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        final String apiDefinition = canUpdateApiDefinition(executionContext, api)
            ? apiExportService.exportAsJson(executionContext, api, EXPORT_VERSION)
            : apiExportService.exportAsMaskedJson(executionContext, api, EXPORT_VERSION);
        return Response.ok(withReadablePlans(executionContext, apiDefinition)).build();
    }

    @PATCH
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(
        summary = "Update the API with json patches",
        description = "User must have the API_DEFINITION[UPDATE] permission to use this service." +
            ApiResource.IMPORTED_PLANS_NOTE +
            ApiResource.EXPORTED_PLANS_NOTE
    )
    @ApiResponse(
        responseCode = "200",
        description = "API successfully updated with json patches",
        content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = JsonNode.class))
    )
    @ApiResponse(responseCode = "500", description = "Internal server error")
    @Permissions({ @Permission(value = RolePermission.API_DEFINITION, acls = RolePermissionAction.UPDATE) })
    public Response patch(
        @RequestBody(required = true) @Valid @NotNull final Collection<JsonPatch> patches,
        @QueryParam("dryRun") @DefaultValue("false") boolean dryRun
    ) {
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        final ApiEntity apiEntity = getApi(executionContext);
        // Patched as the caller reads it: a test on a detail it cannot read fails, and the update ignores the plans it sends back
        String apiDefinition = withReadablePlans(
            executionContext,
            apiExportService.exportAsJson(executionContext, apiEntity.getId(), EXPORT_VERSION)
        );
        try {
            String apiDefinitionModified = jsonPatchService.execute(apiDefinition, patches);
            if (dryRun) {
                return Response.ok(apiDefinitionModified).build();
            }
            ApiEntity updatedApi = apiDuplicatorService.updateWithImportedDefinition(executionContext, apiDefinitionModified);
            final String apiDefinitionUpdated = withReadablePlans(
                executionContext,
                apiExportService.exportAsJson(executionContext, api, EXPORT_VERSION)
            );
            return Response.ok(apiDefinitionUpdated)
                .tag(Long.toString(updatedApi.getUpdatedAt().getTime()))
                .lastModified(updatedApi.getUpdatedAt())
                .build();
        } catch (JsonPatchTestFailedException e) {
            return Response.noContent()
                .tag(Long.toString(apiEntity.getUpdatedAt().getTime()))
                .lastModified(apiEntity.getUpdatedAt())
                .build();
        }
    }

    /**
     * The API definition as the caller reads it: without the plan gateway read permissions, the plans come without their gateway
     * details.
     */
    private String withReadablePlans(final ExecutionContext executionContext, String apiDefinition) {
        return canReadFullPlan(executionContext, api) ? apiDefinition : PlanGatewayDetailsPayloadMask.mask(apiDefinition);
    }

    private ApiEntity getApi(final ExecutionContext executionContext) {
        ApiEntity apiEntity = apiService.findById(executionContext, api);

        if (!canManageApi(apiEntity)) {
            throw new ForbiddenAccessException();
        }
        return apiEntity;
    }
}
