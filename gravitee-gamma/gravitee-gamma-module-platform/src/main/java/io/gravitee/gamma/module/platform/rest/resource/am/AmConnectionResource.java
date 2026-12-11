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
package io.gravitee.gamma.module.platform.rest.resource.am;

import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.gamma.module.platform.core.am.use_case.connection.GetAmConnectionUseCase;
import io.gravitee.gamma.module.platform.core.am.use_case.connection.SaveAmConnectionUseCase;
import io.gravitee.gamma.module.platform.core.am.use_case.connection.TestAmConnectionUseCase;
import io.gravitee.gamma.module.platform.rest.resource.dto.am.AmDtos.AmConnectionRequest;
import io.gravitee.gamma.module.platform.rest.resource.dto.am.AmDtos.AmConnectionResponse;
import io.gravitee.gamma.module.platform.rest.resource.dto.am.AmDtos.AmConnectionTestResultResponse;
import io.gravitee.gamma.module.platform.rest.resource.mapper.am.AmDtoMapper;
import io.gravitee.rest.api.idp.api.authentication.UserDetails;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.rest.annotation.Permission;
import io.gravitee.rest.api.rest.annotation.Permissions;
import io.gravitee.rest.api.service.common.GraviteeContext;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;

@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class AmConnectionResource {

    @Inject
    private GetAmConnectionUseCase getAmConnectionUseCase;

    @Inject
    private SaveAmConnectionUseCase saveAmConnectionUseCase;

    @Inject
    private TestAmConnectionUseCase testAmConnectionUseCase;

    @GET
    @Permissions({ @Permission(value = RolePermission.ENVIRONMENT_AM_CONFIGURATION, acls = { RolePermissionAction.READ }) })
    public AmConnectionResponse get(@PathParam("orgId") String orgId) {
        var output = getAmConnectionUseCase.execute(new GetAmConnectionUseCase.Input(orgId));
        return new AmConnectionResponse(
            output.baseUrl(),
            output.hasAccessToken(),
            output.amOrganizationId(),
            output.environmentId(),
            output.defaultDomainId(),
            output.defaultDomainHrid(),
            output.gatewayUrl()
        );
    }

    @PUT
    @Permissions(
        {
            @Permission(
                value = RolePermission.ENVIRONMENT_AM_CONFIGURATION,
                acls = { RolePermissionAction.CREATE, RolePermissionAction.UPDATE }
            ),
        }
    )
    public AmConnectionResponse save(@PathParam("orgId") String orgId, @Valid @NotNull AmConnectionRequest req) {
        var output = saveAmConnectionUseCase.execute(
            new SaveAmConnectionUseCase.Input(
                orgId,
                req.baseUrl(),
                req.serviceAccountAccessToken(),
                req.amOrganizationId(),
                req.environmentId(),
                req.defaultDomainId(),
                req.defaultDomainHrid(),
                req.gatewayUrl(),
                currentAuditInfo()
            )
        );
        return new AmConnectionResponse(
            output.baseUrl(),
            output.hasAccessToken(),
            output.amOrganizationId(),
            output.environmentId(),
            output.defaultDomainId(),
            output.defaultDomainHrid(),
            output.gatewayUrl()
        );
    }

    @POST
    @Path("/_test")
    @Permissions(
        {
            @Permission(
                value = RolePermission.ENVIRONMENT_AM_CONFIGURATION,
                acls = { RolePermissionAction.CREATE, RolePermissionAction.UPDATE }
            ),
        }
    )
    public AmConnectionTestResultResponse test(@PathParam("orgId") String orgId, AmConnectionRequest req) {
        String inboundBaseUrl = req == null ? null : req.baseUrl();
        String inboundToken = req == null ? null : req.serviceAccountAccessToken();
        String inboundAmOrganizationId = req == null ? null : req.amOrganizationId();
        return AmDtoMapper.toDto(
            testAmConnectionUseCase
                .execute(new TestAmConnectionUseCase.Input(orgId, inboundBaseUrl, inboundToken, inboundAmOrganizationId))
                .result()
        );
    }

    private static AuditInfo currentAuditInfo() {
        var ctx = GraviteeContext.getExecutionContext();
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        var actor = authentication != null && authentication.getPrincipal() instanceof UserDetails user
            ? AuditActor.builder().userId(user.getUsername()).userSource(user.getSource()).userSourceId(user.getSourceId()).build()
            : AuditActor.builder().build();
        return AuditInfo.builder().organizationId(ctx.getOrganizationId()).environmentId(ctx.getEnvironmentId()).actor(actor).build();
    }
}
