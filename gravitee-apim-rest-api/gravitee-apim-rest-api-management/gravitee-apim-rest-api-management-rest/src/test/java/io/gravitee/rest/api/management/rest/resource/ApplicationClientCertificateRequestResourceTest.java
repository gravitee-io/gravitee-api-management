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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.apim.core.application_certificate.model.CertificateSigningRequest;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateRequest;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateRequestStatus;
import io.gravitee.apim.core.application_certificate.use_case.GetClientCertificateRequestUseCase;
import io.gravitee.apim.core.exception.DbEntityNotFoundException;
import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import jakarta.ws.rs.core.Response;
import java.util.Arrays;
import java.util.Date;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

public class ApplicationClientCertificateRequestResourceTest extends AbstractResourceTest {

    private static final String APPLICATION_ID = "c3b7f1e2-5a0d-4d8e-9f61-2b7e4a9c0d13";
    private static final String CSR_PEM = "-----BEGIN CERTIFICATE REQUEST-----\nMIIB\n-----END CERTIFICATE REQUEST-----\n";

    @Override
    protected String contextPath() {
        return "applications/" + APPLICATION_ID + "/certificate-request";
    }

    @BeforeEach
    public void resetMock() {
        reset(getClientCertificateRequestUseCase);
    }

    private void givenARequest() {
        when(getClientCertificateRequestUseCase.execute(any())).thenReturn(
            new GetClientCertificateRequestUseCase.Output(
                new ClientCertificateRequest(
                    "0b44df92-f7c2-4c26-968c-b5d9a97dffe4",
                    APPLICATION_ID,
                    "DEFAULT",
                    new CertificateSigningRequest(CSR_PEM),
                    ClientCertificateRequestStatus.PENDING,
                    "addb3147-47c7-4d84-992d-6cd7d6b7e9f0",
                    new Date(1764670530000L),
                    null
                ),
                "CN=payments.example.test,O=Example,C=CH"
            )
        );
    }

    /** Only this permission, with this action, is granted (on the environment for an ENVIRONMENT permission). */
    private void grantOnly(RolePermission permission, RolePermissionAction action, String referenceId) {
        when(permissionService.hasPermission(any(), any(), any(), any(RolePermissionAction[].class))).thenAnswer(invocation -> {
            var acls = (RolePermissionAction[]) invocation.getRawArguments()[3];
            return (
                invocation.getArgument(1) == permission &&
                referenceId.equals(invocation.getArgument(2)) &&
                Arrays.asList(acls).contains(action)
            );
        });
    }

    @Test
    @SuppressWarnings("unchecked")
    public void should_return_the_csr_as_pem() {
        when(getClientCertificateRequestUseCase.execute(any())).thenReturn(
            new GetClientCertificateRequestUseCase.Output(
                new ClientCertificateRequest(
                    "0b44df92-f7c2-4c26-968c-b5d9a97dffe4",
                    APPLICATION_ID,
                    "DEFAULT",
                    new CertificateSigningRequest(CSR_PEM),
                    ClientCertificateRequestStatus.PENDING,
                    "addb3147-47c7-4d84-992d-6cd7d6b7e9f0",
                    new Date(1764670530000L),
                    null
                ),
                "CN=payments.example.test,O=Example,C=CH"
            )
        );

        final Response response = envTarget().request().get();

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
        var body = response.readEntity(Map.class);
        assertThat(body)
            .containsEntry("id", "0b44df92-f7c2-4c26-968c-b5d9a97dffe4")
            .containsEntry("applicationId", APPLICATION_ID)
            .containsEntry("csr", CSR_PEM)
            .containsEntry("status", "PENDING")
            .containsEntry("subject", "CN=payments.example.test,O=Example,C=CH")
            .containsEntry("createdAt", 1764670530000L)
            .doesNotContainKeys("createdBy", "environmentId");
        var captor = ArgumentCaptor.forClass(GetClientCertificateRequestUseCase.Input.class);
        verify(getClientCertificateRequestUseCase).execute(captor.capture());
        assertThat(captor.getValue().applicationId()).isEqualTo(APPLICATION_ID);
        assertThat(captor.getValue().environmentId()).isEqualTo("DEFAULT");
    }

    @Test
    public void should_return_the_csr_to_a_signing_service_with_the_environment_permission_only() {
        givenARequest();
        grantOnly(RolePermission.ENVIRONMENT_CLIENT_CERTIFICATE, RolePermissionAction.READ, "DEFAULT");

        assertThat(envTarget().request().get().getStatus()).isEqualTo(HttpStatusCode.OK_200);
    }

    @Test
    public void should_return_the_csr_to_an_application_member_with_the_definition_permission_only() {
        givenARequest();
        grantOnly(RolePermission.APPLICATION_DEFINITION, RolePermissionAction.READ, APPLICATION_ID);

        assertThat(envTarget().request().get().getStatus()).isEqualTo(HttpStatusCode.OK_200);
    }

    @Test
    public void should_refuse_without_either_permission() {
        givenARequest();
        grantOnly(RolePermission.ENVIRONMENT_APPLICATION, RolePermissionAction.READ, "DEFAULT");

        assertThat(envTarget().request().get().getStatus()).isEqualTo(HttpStatusCode.FORBIDDEN_403);
        verify(getClientCertificateRequestUseCase, never()).execute(any());
    }

    @Test
    public void should_return_404_when_the_application_has_no_request() {
        when(getClientCertificateRequestUseCase.execute(any())).thenThrow(
            new DbEntityNotFoundException(ClientCertificateRequest.class, APPLICATION_ID)
        );

        final Response response = envTarget().request().get();

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.NOT_FOUND_404);
    }
}
