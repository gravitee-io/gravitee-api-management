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
package io.gravitee.rest.api.management.v2.rest.resource.application;

import io.gravitee.apim.core.application_certificate.use_case.CreateClientCertificateUseCase;
import io.gravitee.apim.core.application_certificate.use_case.GetClientCertificateRequestUseCase;
import io.gravitee.common.http.MediaType;
import io.gravitee.rest.api.management.v2.rest.mapper.ApplicationCertificateMapper;
import io.gravitee.rest.api.management.v2.rest.mapper.DateMapper;
import io.gravitee.rest.api.management.v2.rest.model.ApplicationCertificateRequest;
import io.gravitee.rest.api.management.v2.rest.model.CreateApplicationCertificate;
import io.gravitee.rest.api.management.v2.rest.resource.AbstractResource;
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
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Response;

/**
 * The certificate signing request of an application and its certificates, for a signing service: it reads the request
 * and posts the certificate it issued. The environment's CLIENT_CERTIFICATE permission lets it do so on every
 * application of the environment without being a member of each.
 */
public class ApplicationResource extends AbstractResource {

    @PathParam("applicationId")
    private String applicationId;

    @Inject
    private GetClientCertificateRequestUseCase getClientCertificateRequestUseCase;

    @Inject
    private CreateClientCertificateUseCase createClientCertificateUseCase;

    @GET
    @Path("/certificate-request")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions(
        {
            @Permission(value = RolePermission.APPLICATION_DEFINITION, acls = RolePermissionAction.READ),
            @Permission(value = RolePermission.ENVIRONMENT_CLIENT_CERTIFICATE, acls = RolePermissionAction.READ),
        }
    )
    public ApplicationCertificateRequest getApplicationCertificateRequest() {
        var output = getClientCertificateRequestUseCase.execute(
            new GetClientCertificateRequestUseCase.Input(applicationId, GraviteeContext.getCurrentEnvironment())
        );
        return ApplicationCertificateMapper.INSTANCE.map(output.clientCertificateRequest(), output.subject());
    }

    @POST
    @Path("/certificates")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions(
        {
            @Permission(value = RolePermission.APPLICATION_DEFINITION, acls = RolePermissionAction.CREATE),
            @Permission(value = RolePermission.ENVIRONMENT_CLIENT_CERTIFICATE, acls = RolePermissionAction.CREATE),
        }
    )
    public Response createApplicationCertificate(@Valid @NotNull final CreateApplicationCertificate certificate) {
        var created = createClientCertificateUseCase
            .execute(
                new CreateClientCertificateUseCase.Input(
                    applicationId,
                    ApplicationCertificateMapper.INSTANCE.toDomain(certificate),
                    DateMapper.INSTANCE.map(certificate.getCurrentCertificateEndsAt()),
                    true
                )
            )
            .clientCertificate();
        // No Location header: this API does not serve a single certificate.
        return Response.status(Response.Status.CREATED).entity(ApplicationCertificateMapper.INSTANCE.map(created)).build();
    }
}
