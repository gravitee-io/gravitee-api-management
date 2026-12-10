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

import io.gravitee.apim.core.application_certificate.use_case.GetClientCertificateRequestUseCase;
import io.gravitee.common.http.MediaType;
import io.gravitee.rest.api.management.rest.mapper.ClientCertificateMapper;
import io.gravitee.rest.api.model.clientcertificate.ClientCertificateRequest;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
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
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;

/**
 * The certificate signing request of an application, read by the customer's signing service. The issued certificate
 * is posted back with {@code POST /applications/{application}/certificates}.
 */
@Tag(name = "Application Client Certificates")
public class ApplicationClientCertificateRequestResource extends AbstractResource {

    @Inject
    private GetClientCertificateRequestUseCase getClientCertificateRequestUseCase;

    @SuppressWarnings("UnresolvedRestParam")
    @PathParam("application")
    @Parameter(name = "application", hidden = true)
    private String application;

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(
        summary = "Get the certificate signing request of an application",
        description = "Returns the application's certificate signing request (CSR) in PEM format, with its status. Only the latest submission is kept. User must have the APPLICATION_DEFINITION[READ] permission on the application, or the ENVIRONMENT_CLIENT_CERTIFICATE[READ] permission (for a signing service), to use this service"
    )
    @ApiResponse(
        responseCode = "200",
        description = "The certificate signing request",
        content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = ClientCertificateRequest.class))
    )
    @ApiResponse(responseCode = "403", description = "Missing permission")
    @ApiResponse(
        responseCode = "404",
        description = "The application does not exist in this environment, or has no certificate signing request"
    )
    @ApiResponse(responseCode = "500", description = "Internal server error")
    @Permissions(
        {
            @Permission(value = RolePermission.APPLICATION_DEFINITION, acls = RolePermissionAction.READ),
            @Permission(value = RolePermission.ENVIRONMENT_CLIENT_CERTIFICATE, acls = RolePermissionAction.READ),
        }
    )
    public ClientCertificateRequest getApplicationClientCertificateRequest() {
        var output = getClientCertificateRequestUseCase.execute(
            new GetClientCertificateRequestUseCase.Input(application, GraviteeContext.getCurrentEnvironment())
        );
        return ClientCertificateMapper.INSTANCE.toDto(output.clientCertificateRequest(), output.subject());
    }
}
