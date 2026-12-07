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
package io.gravitee.gamma.module.platform.rest.resource.custom_plugin;

import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.plugin.model.CustomPlugin;
import io.gravitee.gamma.module.platform.core.custom_plugin.use_case.InstallCustomPluginUseCase;
import io.gravitee.gamma.module.platform.core.custom_plugin.use_case.ListCustomPluginsUseCase;
import io.gravitee.gamma.module.platform.rest.resource.dto.custom_plugin.CustomPluginDtos.CustomPluginDetail;
import io.gravitee.gamma.module.platform.rest.resource.dto.custom_plugin.CustomPluginDtos.CustomPluginSummary;
import io.gravitee.gamma.module.platform.rest.resource.dto.custom_plugin.CustomPluginDtos.CustomPluginsResponse;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.rest.annotation.Permission;
import io.gravitee.rest.api.rest.annotation.Permissions;
import io.gravitee.rest.api.service.common.UuidString;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.container.ResourceContext;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Locale;
import org.glassfish.jersey.media.multipart.FormDataParam;

/**
 * Plugins an organization declares from their archive. The archive is only read for its metadata: the Management API
 * never loads a custom plugin's code.
 */
@Produces(MediaType.APPLICATION_JSON)
public class CustomPluginsResource {

    @Context
    private ResourceContext resourceContext;

    @Context
    private SecurityContext securityContext;

    @Inject
    private ListCustomPluginsUseCase listCustomPluginsUseCase;

    @Inject
    private InstallCustomPluginUseCase installCustomPluginUseCase;

    @GET
    @Permissions({ @Permission(value = RolePermission.ORGANIZATION_POLICIES, acls = { RolePermissionAction.READ }) })
    public CustomPluginsResponse list(@PathParam("orgId") String orgId, @QueryParam("type") String type) {
        var output = listCustomPluginsUseCase.execute(new ListCustomPluginsUseCase.Input(orgId, parseType(type)));
        return new CustomPluginsResponse(output.customPlugins().stream().map(CustomPluginSummary::of).toList());
    }

    /** Declares the plugin, or replaces the custom plugin of the same type and plugin id with the uploaded version. */
    @POST
    @Consumes(MediaType.MULTIPART_FORM_DATA)
    @Permissions(
        { @Permission(value = RolePermission.ORGANIZATION_POLICIES, acls = { RolePermissionAction.CREATE, RolePermissionAction.UPDATE }) }
    )
    public Response install(@PathParam("orgId") String orgId, @FormDataParam("file") InputStream file) {
        if (file == null) {
            throw new ValidationDomainException("A plugin archive must be uploaded in the 'file' form field");
        }
        var output = installCustomPluginUseCase.execute(
            new InstallCustomPluginUseCase.Input(UuidString.generateRandom(), orgId, securityContext.getUserPrincipal().getName(), file)
        );
        var body = CustomPluginDetail.of(output.customPlugin());
        return output.created() ? Response.status(Response.Status.CREATED).entity(body).build() : Response.ok(body).build();
    }

    @Path("{customPluginId}")
    public CustomPluginResource customPlugin() {
        return resourceContext.getResource(CustomPluginResource.class);
    }

    private static CustomPlugin.Type parseType(String type) {
        if (type == null || type.isBlank()) {
            return null;
        }
        try {
            return CustomPlugin.Type.valueOf(type.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new ValidationDomainException(
                "Unknown custom plugin type '" + type + "', expected one of " + Arrays.toString(CustomPlugin.Type.values())
            );
        }
    }
}
