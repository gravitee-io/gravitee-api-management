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
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.READ;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.UPDATE;

import io.gravitee.apim.core.portal.model.PortalId;
import io.gravitee.apim.core.portal_page.model.PortalNavigationItemId;
import io.gravitee.apim.core.portal_page.query_service.PortalNavigationItemsQueryService;
import io.gravitee.apim.core.portal_page.use_case.CreateOrUpdatePortalLinkUseCase;
import io.gravitee.apim.core.portal_page.use_case.ValidatePortalLinkUseCase;
import io.gravitee.apim.core.validation.Validator;
import io.gravitee.apim.rest.api.automation.mapper.PortalLinkMapper;
import io.gravitee.apim.rest.api.automation.model.PortalLinkSpec;
import io.gravitee.common.http.MediaType;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.rest.annotation.Permission;
import io.gravitee.rest.api.rest.annotation.Permissions;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.common.HRIDToUUID;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.container.ResourceContext;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.Response;

/**
 * @author GraviteeSource Team
 */
public class PortalLinksResource extends AbstractResource {

    @Context
    private ResourceContext resourceContext;

    @Inject
    private CreateOrUpdatePortalLinkUseCase createOrUpdatePortalLinkUseCase;

    @Inject
    private ValidatePortalLinkUseCase validatePortalLinkUseCase;

    @Inject
    private PortalNavigationItemsQueryService portalNavigationItemsQueryService;

    @Path("/{linkHrid}")
    public PortalLinkResource getPortalLinkResource() {
        return resourceContext.getResource(PortalLinkResource.class);
    }

    @PUT
    @Produces(MediaType.APPLICATION_JSON)
    @Consumes(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.ENVIRONMENT_PORTAL, acls = { CREATE, UPDATE }) })
    public Response createOrUpdate(
        @PathParam("hrid") String portalHrid,
        @Valid @NotNull PortalLinkSpec spec,
        @QueryParam("dryRun") boolean dryRun
    ) {
        var auditInfo = getAuditInfo();
        var portalId = PortalId.of(HRIDToUUID.portal().context(auditInfo).hrid(portalHrid).id());
        var linkId = PortalNavigationItemId.forPortalLink(auditInfo, portalId.toString(), spec.getHrid());
        requireCreateOrUpdate(
            RolePermission.ENVIRONMENT_PORTAL,
            RolePermission.ENVIRONMENT_PORTAL,
            portalNavigationItemsQueryService.findByIdAndEnvironmentId(auditInfo.environmentId(), linkId) == null ? null : linkId.toString()
        );

        var input = new CreateOrUpdatePortalLinkUseCase.Input(
            auditInfo,
            portalId,
            spec.getHrid(),
            spec.getName(),
            spec.getHref(),
            spec.getLocation(),
            spec.getOrder(),
            PortalLinkMapper.INSTANCE.toDomainVisibility(spec.getVisibility())
        );
        var output = dryRun ? validatePortalLinkUseCase.execute(input) : createOrUpdatePortalLinkUseCase.execute(input);

        // A dry run never has a link() (ValidatePortalLinkUseCase never persists), and a failed real apply
        // has none either, so both fall back to echoing the submitted spec; a successful apply reports
        // what was actually persisted, not what was submitted, as a GET reads it. The persisted link may hold
        // what the request did not send, such as the visibility APIM resolved: only a caller who can read
        // portals sees it.
        var canRead = hasPermission(
            GraviteeContext.getExecutionContext(),
            RolePermission.ENVIRONMENT_PORTAL,
            auditInfo.environmentId(),
            READ
        );
        if (output.link() != null && canRead) {
            return storedState(PortalLinkMapper.INSTANCE.toPortalLinkState(output.link(), spec.getHrid(), output.errors(), portalHrid));
        }
        var state = PortalLinkMapper.INSTANCE.toPortalLinkState(spec, linkId.toString(), output.errors(), auditInfo, portalHrid);

        // A dry run is a preview: severe findings are its payload, so it always answers 200.
        // A real apply that produced severe errors persisted nothing — it must not report success.
        var applyFailed = !dryRun && output.errors().stream().anyMatch(Validator.Error::isSevere);

        return Response.status(applyFailed ? Response.Status.BAD_REQUEST : Response.Status.OK).entity(state).build();
    }
}
