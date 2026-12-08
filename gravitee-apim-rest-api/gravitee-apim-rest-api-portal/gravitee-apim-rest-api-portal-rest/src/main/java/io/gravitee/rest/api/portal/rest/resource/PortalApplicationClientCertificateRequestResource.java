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
package io.gravitee.rest.api.portal.rest.resource;

import io.gravitee.apim.core.application_certificate.use_case.GetClientCertificateRequestUseCase;
import io.gravitee.apim.core.application_certificate.use_case.SubmitClientCertificateRequestUseCase;
import io.gravitee.common.http.MediaType;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.portal.rest.mapper.PortalClientCertificateMapper;
import io.gravitee.rest.api.portal.rest.model.PortalClientCertificateRequest;
import io.gravitee.rest.api.portal.rest.model.SubmitClientCertificateRequestInput;
import io.gravitee.rest.api.rest.annotation.Permission;
import io.gravitee.rest.api.rest.annotation.Permissions;
import io.gravitee.rest.api.service.common.GraviteeContext;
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
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Response;

@Tag(name = "Application Client Certificates")
public class PortalApplicationClientCertificateRequestResource extends AbstractResource {

    @Inject
    private SubmitClientCertificateRequestUseCase submitClientCertificateRequestUseCase;

    @Inject
    private GetClientCertificateRequestUseCase getClientCertificateRequestUseCase;

    @PathParam("applicationId")
    @Parameter(name = "applicationId", hidden = true)
    private String applicationId;

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(
        summary = "Get the certificate signing request of an application",
        description = "PENDING until the signing service posts the certificate, then ISSUED. User must have the APPLICATION_DEFINITION[READ] permission to use this service"
    )
    @ApiResponse(
        responseCode = "200",
        description = "The certificate signing request of the application",
        content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = PortalClientCertificateRequest.class))
    )
    @ApiResponse(responseCode = "403", description = "Forbidden")
    @ApiResponse(responseCode = "404", description = "Application not found, or the application has no certificate signing request")
    @ApiResponse(responseCode = "500", description = "Internal server error")
    @Permissions({ @Permission(value = RolePermission.APPLICATION_DEFINITION, acls = RolePermissionAction.READ) })
    public Response getCertificateRequest() {
        var output = getClientCertificateRequestUseCase.execute(
            new GetClientCertificateRequestUseCase.Input(applicationId, GraviteeContext.getExecutionContext().getEnvironmentId())
        );
        return Response.ok(
            PortalClientCertificateMapper.INSTANCE.toDto(output.clientCertificateRequest()).subject(output.subject())
        ).build();
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(
        summary = "Submit a certificate signing request for an application",
        description = "Replaces the request the application may already have. User must have the APPLICATION_DEFINITION[UPDATE] permission to use this service"
    )
    @ApiResponse(
        responseCode = "201",
        description = "The stored certificate signing request",
        content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = PortalClientCertificateRequest.class))
    )
    @ApiResponse(responseCode = "400", description = "Not a certificate signing request, in PEM or base64-encoded DER")
    @ApiResponse(responseCode = "403", description = "Forbidden, CSR upload disabled, or application managed by Kubernetes")
    @ApiResponse(responseCode = "500", description = "Internal server error")
    @Permissions({ @Permission(value = RolePermission.APPLICATION_DEFINITION, acls = RolePermissionAction.UPDATE) })
    public Response submitCertificateRequest(@Valid @NotNull final SubmitClientCertificateRequestInput input) {
        var stored = submitClientCertificateRequestUseCase
            .execute(new SubmitClientCertificateRequestUseCase.Input(applicationId, input.getCsr(), getAuditInfo()))
            .clientCertificateRequest();
        return Response.created(uriInfo.getRequestUri()).entity(PortalClientCertificateMapper.INSTANCE.toDto(stored)).build();
    }
}
