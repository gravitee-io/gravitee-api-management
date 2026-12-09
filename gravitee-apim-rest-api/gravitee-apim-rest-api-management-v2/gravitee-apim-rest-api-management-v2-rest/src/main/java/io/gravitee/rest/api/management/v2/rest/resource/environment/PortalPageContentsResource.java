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
package io.gravitee.rest.api.management.v2.rest.resource.environment;

import static io.gravitee.rest.api.service.common.GraviteeContext.getExecutionContext;

import io.gravitee.apim.core.portal.domain_service.DefaultPortalDomainService;
import io.gravitee.apim.core.portal.model.PortalId;
import io.gravitee.apim.core.portal_page.model.NavigationItemReference;
import io.gravitee.apim.core.portal_page.model.PortalPageContentId;
import io.gravitee.apim.core.portal_page.use_case.GetPortalPageContentUseCase;
import io.gravitee.apim.core.portal_page.use_case.UpdatePortalPageContentConfigurationUseCase;
import io.gravitee.apim.core.portal_page.use_case.UpdatePortalPageContentUseCase;
import io.gravitee.common.http.MediaType;
import io.gravitee.rest.api.management.v2.rest.mapper.PortalMapper;
import io.gravitee.rest.api.management.v2.rest.mapper.PortalPageContentMapper;
import io.gravitee.rest.api.management.v2.rest.resource.AbstractResource;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.rest.annotation.Permission;
import io.gravitee.rest.api.rest.annotation.Permissions;
import io.gravitee.rest.api.service.common.GraviteeContext;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;

/**
 * @author GraviteeSource Team
 */
public class PortalPageContentsResource extends AbstractResource {

    @Inject
    private DefaultPortalDomainService defaultPortalDomainService;

    private PortalId resolvePortalId() {
        var portalId = uriInfo.getPathParameters().getFirst("portalId");
        return portalId == null
            ? defaultPortalDomainService.getDefaultOrOnlyForLegacyNavigation(GraviteeContext.getCurrentEnvironment()).getId()
            : PortalMapper.INSTANCE.toPortalId(portalId);
    }

    @Inject
    private GetPortalPageContentUseCase getPortalPageContentUseCase;

    @Inject
    private UpdatePortalPageContentUseCase updatePortalPageContentUseCase;

    @Inject
    private UpdatePortalPageContentConfigurationUseCase updatePortalPageContentConfigurationUseCase;

    @GET
    @Path("/{portalPageContentId}")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.ENVIRONMENT_DOCUMENTATION, acls = RolePermissionAction.READ) })
    public io.gravitee.rest.api.management.v2.rest.model.PortalPageContent getPortalPageContent(
        @PathParam("portalPageContentId") String portalPageContentId
    ) {
        try {
            final var executionContext = getExecutionContext();
            var result = getPortalPageContentUseCase.execute(
                new GetPortalPageContentUseCase.Input(
                    executionContext.getOrganizationId(),
                    executionContext.getEnvironmentId(),
                    PortalPageContentId.of(portalPageContentId),
                    new NavigationItemReference.PortalReference(resolvePortalId())
                )
            );

            return PortalPageContentMapper.INSTANCE.map(result.content());
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Invalid content ID format: " + portalPageContentId);
        }
    }

    @PUT
    @Path("/{portalPageContentId}")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.ENVIRONMENT_DOCUMENTATION, acls = RolePermissionAction.UPDATE) })
    public io.gravitee.rest.api.management.v2.rest.model.PortalPageContent updatePortalPageContent(
        @PathParam("portalPageContentId") String portalPageContentId,
        @Valid io.gravitee.rest.api.management.v2.rest.model.UpdatePortalPageContent updatePortalPageContent
    ) {
        final var executionContext = getExecutionContext();
        var result = updatePortalPageContentUseCase.execute(
            new UpdatePortalPageContentUseCase.Input(
                executionContext.getOrganizationId(),
                executionContext.getEnvironmentId(),
                portalPageContentId,
                PortalPageContentMapper.INSTANCE.map(updatePortalPageContent),
                new NavigationItemReference.PortalReference(resolvePortalId())
            )
        );

        return PortalPageContentMapper.INSTANCE.map(result.portalPageContent());
    }

    @PATCH
    @Path("/{portalPageContentId}/configuration")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.ENVIRONMENT_DOCUMENTATION, acls = RolePermissionAction.UPDATE) })
    public io.gravitee.rest.api.management.v2.rest.model.PortalPageContent updatePortalPageContentConfiguration(
        @PathParam("portalPageContentId") String portalPageContentId,
        @Valid @NotNull io.gravitee.rest.api.management.v2.rest.model.PortalPageOpenApiConfiguration configuration
    ) {
        final var executionContext = getExecutionContext();
        var result = updatePortalPageContentConfigurationUseCase.execute(
            new UpdatePortalPageContentConfigurationUseCase.Input(
                executionContext.getOrganizationId(),
                executionContext.getEnvironmentId(),
                portalPageContentId,
                PortalPageContentMapper.INSTANCE.mapToConfiguration(configuration),
                new NavigationItemReference.PortalReference(resolvePortalId())
            )
        );

        return PortalPageContentMapper.INSTANCE.map(result.portalPageContent());
    }
}
