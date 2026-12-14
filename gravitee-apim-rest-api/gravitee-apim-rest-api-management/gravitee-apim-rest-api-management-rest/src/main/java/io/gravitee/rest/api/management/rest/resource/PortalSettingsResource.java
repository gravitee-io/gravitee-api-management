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

import static io.gravitee.rest.api.model.permissions.RolePermissionAction.*;

import io.gravitee.common.http.MediaType;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.settings.PortalSettingsEntity;
import io.gravitee.rest.api.rest.annotation.Permission;
import io.gravitee.rest.api.rest.annotation.Permissions;
import io.gravitee.rest.api.service.ConfigService;
import io.gravitee.rest.api.service.EnvironmentService;
import io.gravitee.rest.api.service.PermissionService;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.ForbiddenAccessException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.container.ResourceContext;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.Response;

/**
 * Defines the REST resources to manage Portal.
 *
 * @author Nicolas GERAUD (nicolas.geraud at graviteesource.com)
 * @author GraviteeSource Team
 */
@Tag(name = "Settings")
public class PortalSettingsResource {

    @Inject
    private ConfigService configService;

    @Inject
    private EnvironmentService environmentService;

    @Inject
    private PermissionService permissionService;

    @Context
    private ResourceContext resourceContext;

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(summary = "Get the portal settings")
    @ApiResponse(
        responseCode = "200",
        description = "Portal configuration",
        content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = PortalSettingsEntity.class))
    )
    @ApiResponse(responseCode = "500", description = "Internal server error")
    @Permissions({ @Permission(value = RolePermission.ENVIRONMENT_SETTINGS, acls = READ) })
    public PortalSettingsEntity getPortalSettings() {
        return configService.getPortalSettings(GraviteeContext.getExecutionContext());
    }

    @POST
    @Produces(MediaType.APPLICATION_JSON)
    @Consumes(MediaType.APPLICATION_JSON)
    @Operation(summary = "Save the portal settings")
    @ApiResponse(
        responseCode = "200",
        description = "Updated portal settings",
        content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = PortalSettingsEntity.class))
    )
    @ApiResponse(responseCode = "500", description = "Internal server error")
    @ApiResponse(responseCode = "400", description = "Invalid portal settings or Next access is disabled")
    @ApiResponse(responseCode = "403", description = "Changing the root preference requires environment settings update permission")
    @Permissions({ @Permission(value = RolePermission.ENVIRONMENT_SETTINGS, acls = { CREATE, UPDATE, DELETE }) })
    public Response savePortalSettings(
        @Parameter(name = "config", required = true) @Valid @NotNull PortalSettingsEntity portalSettingsEntity
    ) {
        // check that environment exists
        environmentService.findById(GraviteeContext.getCurrentEnvironment());

        var context = GraviteeContext.getExecutionContext();
        var preference = portalSettingsEntity.getPortalNextDefaultAtRoot();
        if (
            preference != null &&
            !permissionService.hasPermission(context, RolePermission.ENVIRONMENT_SETTINGS, context.getEnvironmentId(), UPDATE)
        ) {
            if (
                !permissionService.hasPermission(context, RolePermission.ENVIRONMENT_SETTINGS, context.getEnvironmentId(), READ) ||
                !preference.equals(configService.getPortalNextDefaultAtRoot(context))
            ) {
                throw new ForbiddenAccessException();
            }
            // A client echoing the full settings cannot overwrite a concurrent preference change.
            portalSettingsEntity.setPortalNextDefaultAtRoot(null);
        }
        configService.save(context, portalSettingsEntity);
        if (
            portalSettingsEntity.getPortalNextDefaultAtRoot() == null &&
            permissionService.hasPermission(context, RolePermission.ENVIRONMENT_SETTINGS, context.getEnvironmentId(), READ)
        ) {
            portalSettingsEntity.setPortalNextDefaultAtRoot(configService.getPortalNextDefaultAtRoot(context));
        }
        return Response.ok().entity(portalSettingsEntity).build();
    }

    @POST
    @Path("portal-next/default-at-root/reset")
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(summary = "Remove the environment preference for the portal UI at the main URL")
    @ApiResponse(
        responseCode = "200",
        description = "Updated portal settings",
        content = @Content(mediaType = "application/json", schema = @Schema(implementation = PortalSettingsEntity.class))
    )
    @ApiResponse(responseCode = "403", description = "Reset requires both READ and UPDATE permissions on environment settings")
    @ApiResponse(responseCode = "404", description = "Environment not found")
    @Permissions({ @Permission(value = RolePermission.ENVIRONMENT_SETTINGS, acls = UPDATE) })
    public PortalSettingsEntity resetPortalNextDefaultAtRoot() {
        var context = GraviteeContext.getExecutionContext();
        // UPDATE guards the mutation. The response also contains the full settings, so check READ before deleting.
        if (!permissionService.hasPermission(context, RolePermission.ENVIRONMENT_SETTINGS, context.getEnvironmentId(), READ)) {
            throw new ForbiddenAccessException();
        }
        environmentService.findById(context.getEnvironmentId());
        return configService.resetPortalNextDefaultAtRoot(context);
    }

    @POST
    @Path("email/branded-senders/reset")
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(
        summary = "Reset the environment branded senders, deleting the environment override so the value falls back through the cascade (organization, or system configuration if set)"
    )
    @ApiResponse(
        responseCode = "200",
        description = "Updated portal settings",
        content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = PortalSettingsEntity.class))
    )
    @ApiResponse(responseCode = "500", description = "Internal server error")
    @Permissions({ @Permission(value = RolePermission.ENVIRONMENT_SETTINGS, acls = UPDATE) })
    public Response resetPortalBrandedSenders() {
        // Fail fast with 404 (findById throws) when the current environment does not exist, before resetting anything.
        environmentService.findById(GraviteeContext.getCurrentEnvironment());

        PortalSettingsEntity portalSettingsEntity = configService.resetPortalBrandedSenders(GraviteeContext.getExecutionContext());
        return Response.ok().entity(portalSettingsEntity).build();
    }
}
