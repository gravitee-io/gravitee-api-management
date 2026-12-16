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
package io.gravitee.apim.rest.api.automation.resource;

import static io.gravitee.rest.api.model.permissions.RolePermissionAction.CREATE;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.UPDATE;

import io.gravitee.apim.core.theme.crud_service.ThemeCrudService;
import io.gravitee.apim.core.theme.domain_service.ValidateThemeDomainService;
import io.gravitee.apim.core.theme.model.Theme;
import io.gravitee.apim.core.theme.use_case.CreateOrUpdatePortalThemeUseCase;
import io.gravitee.apim.core.theme.use_case.ValidatePortalThemeUseCase;
import io.gravitee.apim.rest.api.automation.mapper.PortalThemeMapper;
import io.gravitee.apim.rest.api.automation.model.PortalThemeSpec;
import io.gravitee.common.http.MediaType;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.rest.annotation.Permission;
import io.gravitee.rest.api.rest.annotation.Permissions;
import io.gravitee.rest.api.service.common.HRIDToUUID;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.container.ResourceContext;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.Response;

public class PortalThemesResource extends AbstractResource {

    @Context
    private ResourceContext resourceContext;

    @Inject
    private CreateOrUpdatePortalThemeUseCase createOrUpdatePortalThemeUseCase;

    @Inject
    private ValidatePortalThemeUseCase validatePortalThemeUseCase;

    @Inject
    private ThemeCrudService themeCrudService;

    @Path("/{hrid}")
    public PortalThemeResource getPortalThemeResource() {
        return resourceContext.getResource(PortalThemeResource.class);
    }

    @PUT
    @Produces(MediaType.APPLICATION_JSON)
    @Consumes(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.ENVIRONMENT_THEME, acls = { CREATE, UPDATE }) })
    public Response createOrUpdate(@Valid @NotNull PortalThemeSpec spec, @QueryParam("dryRun") boolean dryRun) {
        var auditInfo = getAuditInfo();
        requireCreateOrUpdate(
            RolePermission.ENVIRONMENT_THEME,
            RolePermission.ENVIRONMENT_THEME,
            themeCrudService
                .findByIdAndEnvironmentId(HRIDToUUID.portalTheme().context(auditInfo).hrid(spec.getHrid()).id(), auditInfo.environmentId())
                .map(Theme::getId)
                .orElse(null)
        );
        requireRead(RolePermission.ENVIRONMENT_THEME, auditInfo.environmentId());
        var input = new ValidateThemeDomainService.Input(
            auditInfo,
            spec.getHrid(),
            spec.getName(),
            PortalThemeMapper.INSTANCE.toCoreDefinition(spec.getDefinition()),
            spec.getLogo(),
            spec.getOptionalLogo(),
            spec.getFavicon(),
            spec.getBackgroundImage()
        );
        var output = dryRun ? validatePortalThemeUseCase.execute(input) : createOrUpdatePortalThemeUseCase.execute(input);
        var state = PortalThemeMapper.INSTANCE.toPortalThemeState(output.theme(), spec.getHrid(), auditInfo, output.errors());
        // The dry run's theme is built from the request, never saved.
        return dryRun ? Response.ok(state).build() : storedState(state);
    }
}
