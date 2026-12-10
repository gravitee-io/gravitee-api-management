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

import io.gravitee.apim.core.application_certificate.domain_service.ClientCertificateValidationDomainService.CertificateInfo;
import io.gravitee.apim.core.application_certificate.model.ClientCertificate;
import io.gravitee.apim.core.application_certificate.use_case.CreateClientCertificateUseCase;
import io.gravitee.apim.core.application_certificate.use_case.GetClientCertificatesUseCase;
import io.gravitee.apim.core.application_certificate.use_case.ValidateClientCertificateUseCase;
import io.gravitee.common.data.domain.Page;
import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.rest.api.model.clientcertificate.CreateClientCertificate;
import io.gravitee.rest.api.model.clientcertificate.ValidateCertificateRequest;
import io.gravitee.rest.api.model.clientcertificate.ValidateCertificateResponse;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.exceptions.ClientCertificateInvalidException;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.Response;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

public class ApplicationClientCertificatesResourceTest extends AbstractResourceTest {

    private static final String APPLICATION_ID = "my-application";

    @Override
    protected String contextPath() {
        return "applications/" + APPLICATION_ID + "/certificates";
    }

    @BeforeEach
    public void resetValidateMock() {
        reset(validateClientCertificateUseCase, createClientCertificateUseCase);
    }

    @Test
    public void should_list_client_certificates() {
        ClientCertificate cert1 = createClientCertificate("cert-1", "Certificate 1");
        ClientCertificate cert2 = createClientCertificate("cert-2", "Certificate 2");
        Page<ClientCertificate> page = new Page<>(List.of(cert1, cert2), 1, 2, 2);

        when(getClientCertificatesUseCase.execute(any(GetClientCertificatesUseCase.Input.class))).thenReturn(
            new GetClientCertificatesUseCase.Output(page)
        );

        final Response response = envTarget().request().get();

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
        verify(getClientCertificatesUseCase).execute(any(GetClientCertificatesUseCase.Input.class));
    }

    @Test
    public void should_create_client_certificate() {
        CreateClientCertificate createRequest = new CreateClientCertificate(
            "My Certificate",
            new Date(),
            null,
            "-----BEGIN CERTIFICATE-----\nMIIBkTCB+wIJAKHBfpE...\n-----END CERTIFICATE-----"
        );

        ClientCertificate created = createClientCertificate("new-cert-id", "My Certificate");

        when(createClientCertificateUseCase.execute(any(CreateClientCertificateUseCase.Input.class))).thenReturn(
            new CreateClientCertificateUseCase.Output(created)
        );

        final Response response = envTarget().request().post(Entity.json(createRequest));

        SoftAssertions.assertSoftly(soft -> {
            soft.assertThat(response.getStatus()).isEqualTo(HttpStatusCode.CREATED_201);
            soft.assertThat(response.getHeaderString("Location")).contains("new-cert-id");
        });
        verify(createClientCertificateUseCase).execute(any(CreateClientCertificateUseCase.Input.class));
    }

    @Test
    public void should_pass_the_end_date_of_the_current_certificate() {
        when(createClientCertificateUseCase.execute(any(CreateClientCertificateUseCase.Input.class))).thenReturn(
            new CreateClientCertificateUseCase.Output(createClientCertificate("new-cert-id", "Issued by the signing service"))
        );

        final Response response = envTarget()
            .request()
            .post(
                Entity.json(
                    """
                    {
                      "name": "Issued by the signing service",
                      "startsAt": 1767225600000,
                      "endsAt": 1798761600000,
                      "certificate": "-----BEGIN CERTIFICATE-----\\nMIIBkTCB+wIJAKHBfpE...\\n-----END CERTIFICATE-----",
                      "currentCertificateEndsAt": 1768435200000
                    }
                    """
                )
            );

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.CREATED_201);
        var captor = ArgumentCaptor.forClass(CreateClientCertificateUseCase.Input.class);
        verify(createClientCertificateUseCase).execute(captor.capture());
        assertThat(captor.getValue().applicationId()).isEqualTo(APPLICATION_ID);
        assertThat(captor.getValue().currentCertificateEndsAt()).isEqualTo(new Date(1768435200000L));
        assertThat(captor.getValue().toCreate().name()).isEqualTo("Issued by the signing service");
        assertThat(captor.getValue().toCreate().startsAt()).isEqualTo(new Date(1767225600000L));
        assertThat(captor.getValue().toCreate().endsAt()).isEqualTo(new Date(1798761600000L));
    }

    @Test
    public void should_leave_the_current_certificate_unchanged_without_its_end_date() {
        when(createClientCertificateUseCase.execute(any(CreateClientCertificateUseCase.Input.class))).thenReturn(
            new CreateClientCertificateUseCase.Output(createClientCertificate("new-cert-id", "My Certificate"))
        );

        final Response response = envTarget()
            .request()
            .post(
                Entity.json(
                    new CreateClientCertificate(
                        "My Certificate",
                        null,
                        null,
                        "-----BEGIN CERTIFICATE-----\nMIIBkTCB+wIJAKHBfpE...\n-----END CERTIFICATE-----"
                    )
                )
            );

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.CREATED_201);
        var captor = ArgumentCaptor.forClass(CreateClientCertificateUseCase.Input.class);
        verify(createClientCertificateUseCase).execute(captor.capture());
        assertThat(captor.getValue().currentCertificateEndsAt()).isNull();
    }

    @Test
    public void should_let_a_signing_service_with_the_environment_permission_only_post_a_certificate() {
        givenACreatedCertificate();
        grantOnly(RolePermission.ENVIRONMENT_CLIENT_CERTIFICATE, RolePermissionAction.CREATE, "DEFAULT");

        assertThat(envTarget().request().post(Entity.json(aCertificate())).getStatus()).isEqualTo(HttpStatusCode.CREATED_201);
    }

    @Test
    public void should_let_an_application_member_with_the_definition_permission_only_post_a_certificate() {
        givenACreatedCertificate();
        grantOnly(RolePermission.APPLICATION_DEFINITION, RolePermissionAction.CREATE, APPLICATION_ID);

        assertThat(envTarget().request().post(Entity.json(aCertificate())).getStatus()).isEqualTo(HttpStatusCode.CREATED_201);
    }

    @Test
    public void should_refuse_a_certificate_from_a_role_that_can_only_read_csrs() {
        givenACreatedCertificate();
        grantOnly(RolePermission.ENVIRONMENT_CLIENT_CERTIFICATE, RolePermissionAction.READ, "DEFAULT");

        assertThat(envTarget().request().post(Entity.json(aCertificate())).getStatus()).isEqualTo(HttpStatusCode.FORBIDDEN_403);
        verify(createClientCertificateUseCase, never()).execute(any());
    }

    @Test
    public void should_not_list_certificates_with_the_environment_permission_only() {
        grantOnly(RolePermission.ENVIRONMENT_CLIENT_CERTIFICATE, RolePermissionAction.READ, "DEFAULT");

        assertThat(envTarget().request().get().getStatus()).isEqualTo(HttpStatusCode.FORBIDDEN_403);
    }

    private void givenACreatedCertificate() {
        when(createClientCertificateUseCase.execute(any(CreateClientCertificateUseCase.Input.class))).thenReturn(
            new CreateClientCertificateUseCase.Output(createClientCertificate("new-cert-id", "My Certificate"))
        );
    }

    private static CreateClientCertificate aCertificate() {
        return new CreateClientCertificate(
            "My Certificate",
            null,
            null,
            "-----BEGIN CERTIFICATE-----\nMIIBkTCB+wIJAKHBfpE...\n-----END CERTIFICATE-----"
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
    public void should_not_create_client_certificate_without_name() {
        CreateClientCertificate createRequest = new CreateClientCertificate(
            null,
            null,
            null,
            "-----BEGIN CERTIFICATE-----\nMIIBkTCB+wIJAKHBfpE...\n-----END CERTIFICATE-----"
        );

        final Response response = envTarget().request().post(Entity.json(createRequest));

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.BAD_REQUEST_400);
    }

    @Test
    public void should_not_create_client_certificate_without_certificate() {
        CreateClientCertificate createRequest = new CreateClientCertificate("My Certificate", null, null, null);

        final Response response = envTarget().request().post(Entity.json(createRequest));

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.BAD_REQUEST_400);
    }

    @Test
    public void should_validate_certificate_and_return_metadata() {
        var expiration = new Date();
        var certificateInfo = new CertificateInfo(expiration, "CN=unit-tests", "CN=unit-tests", "sha256-fingerprint");
        when(validateClientCertificateUseCase.execute(any(ValidateClientCertificateUseCase.Input.class))).thenReturn(
            new ValidateClientCertificateUseCase.Output(certificateInfo)
        );

        var request = new ValidateCertificateRequest("-----BEGIN CERTIFICATE-----\nMIIBkTCB+wIJAKHBfpE...\n-----END CERTIFICATE-----");
        final Response response = envTarget("/_validate").request().post(Entity.json(request));

        SoftAssertions.assertSoftly(soft -> {
            soft.assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
            var body = response.readEntity(ValidateCertificateResponse.class);
            soft.assertThat(body.certificateExpiration()).isEqualTo(expiration);
            soft.assertThat(body.subject()).isEqualTo("CN=unit-tests");
            soft.assertThat(body.issuer()).isEqualTo("CN=unit-tests");
        });
        verify(validateClientCertificateUseCase).execute(any(ValidateClientCertificateUseCase.Input.class));
    }

    @Test
    public void should_return_400_when_certificate_is_invalid() {
        when(validateClientCertificateUseCase.execute(any(ValidateClientCertificateUseCase.Input.class))).thenThrow(
            new ClientCertificateInvalidException()
        );

        var request = new ValidateCertificateRequest("not-a-valid-pem");
        final Response response = envTarget("/_validate").request().post(Entity.json(request));

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.BAD_REQUEST_400);
    }

    @Test
    public void should_return_400_when_certificate_is_null() {
        var request = new ValidateCertificateRequest(null);
        final Response response = envTarget("/_validate").request().post(Entity.json(request));

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.BAD_REQUEST_400);
    }

    private ClientCertificate createClientCertificate(String id, String name) {
        return new ClientCertificate(
            id,
            null,
            APPLICATION_ID,
            name,
            null,
            null,
            new Date(),
            new Date(),
            "-----BEGIN CERTIFICATE-----\nMIIBkTCB+wIJAKHBfpE...\n-----END CERTIFICATE-----",
            null,
            null,
            null,
            null,
            null,
            null
        );
    }
}
