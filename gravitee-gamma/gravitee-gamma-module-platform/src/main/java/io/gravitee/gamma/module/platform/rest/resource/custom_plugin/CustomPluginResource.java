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

import io.gravitee.gamma.module.platform.core.custom_plugin.use_case.DeleteCustomPluginUseCase;
import io.gravitee.gamma.module.platform.core.custom_plugin.use_case.GetCustomPluginUseCase;
import io.gravitee.gamma.module.platform.rest.resource.RequestAuditInfo;
import io.gravitee.gamma.module.platform.rest.resource.dto.custom_plugin.CustomPluginDtos.CustomPluginDetail;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.rest.annotation.Permission;
import io.gravitee.rest.api.rest.annotation.Permissions;
import jakarta.inject.Inject;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

@Produces(MediaType.APPLICATION_JSON)
public class CustomPluginResource {

    @Inject
    private GetCustomPluginUseCase getCustomPluginUseCase;

    @Inject
    private DeleteCustomPluginUseCase deleteCustomPluginUseCase;

    @GET
    @Permissions({ @Permission(value = RolePermission.ORGANIZATION_POLICIES, acls = { RolePermissionAction.READ }) })
    public CustomPluginDetail get(@PathParam("orgId") String orgId, @PathParam("customPluginId") String customPluginId) {
        return CustomPluginDetail.of(
            getCustomPluginUseCase.execute(new GetCustomPluginUseCase.Input(orgId, customPluginId)).customPlugin()
        );
    }

    /** APIs that use the plugin fail validation on their next save until it is declared again. */
    @DELETE
    @Permissions({ @Permission(value = RolePermission.ORGANIZATION_POLICIES, acls = { RolePermissionAction.DELETE }) })
    public Response delete(@PathParam("orgId") String orgId, @PathParam("customPluginId") String customPluginId) {
        deleteCustomPluginUseCase.execute(new DeleteCustomPluginUseCase.Input(RequestAuditInfo.forOrganization(orgId), customPluginId));
        return Response.noContent().build();
    }
}
