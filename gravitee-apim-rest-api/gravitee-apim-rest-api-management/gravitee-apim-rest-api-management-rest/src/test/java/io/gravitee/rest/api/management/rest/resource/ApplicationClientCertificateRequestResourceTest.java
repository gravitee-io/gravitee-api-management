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
import io.gravitee.rest.api.service.common.ExecutionContext;
import jakarta.ws.rs.core.Response;
import java.util.Date;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

public class ApplicationClientCertificateRequestResourceTest extends AbstractResourceTest {

    private static final String APPLICATION_ID = "my-application";
    private static final String CSR = "-----BEGIN CERTIFICATE REQUEST-----\nMIIB\n-----END CERTIFICATE REQUEST-----\n";

    @Override
    protected String contextPath() {
        return "applications/" + APPLICATION_ID + "/certificate-request";
    }

    @BeforeEach
    @Override
    public void setUp() throws Exception {
        super.setUp();
        reset(getClientCertificateRequestUseCase);
    }

    @Test
    public void should_return_the_certificate_request_and_its_subject() {
        var stored = new ClientCertificateRequest(
            "request-1",
            APPLICATION_ID,
            "DEFAULT",
            new CertificateSigningRequest(CSR),
            ClientCertificateRequestStatus.PENDING,
            USER_NAME,
            new Date(1765198660000L),
            null
        );
        when(getClientCertificateRequestUseCase.execute(any(GetClientCertificateRequestUseCase.Input.class))).thenReturn(
            new GetClientCertificateRequestUseCase.Output(stored, "CN=payments.example.test,O=Example,C=CH")
        );

        final Response response = envTarget().request().get();

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
        Map<String, Object> body = response.readEntity(Map.class);
        assertThat(body.get("id")).isEqualTo("request-1");
        assertThat(body.get("csr")).isEqualTo(CSR);
        assertThat(body.get("subject")).isEqualTo("CN=payments.example.test,O=Example,C=CH");
        assertThat(body.get("status")).isEqualTo("PENDING");
        assertThat(body.get("createdAt")).isEqualTo(stored.getCreatedAt().getTime());

        var input = ArgumentCaptor.forClass(GetClientCertificateRequestUseCase.Input.class);
        verify(getClientCertificateRequestUseCase).execute(input.capture());
        assertThat(input.getValue().applicationId()).isEqualTo(APPLICATION_ID);
        assertThat(input.getValue().environmentId()).isEqualTo("DEFAULT");
    }

    @Test
    public void should_return_404_when_the_application_has_no_request() {
        when(getClientCertificateRequestUseCase.execute(any(GetClientCertificateRequestUseCase.Input.class))).thenThrow(
            new DbEntityNotFoundException(ClientCertificateRequest.class, APPLICATION_ID)
        );

        final Response response = envTarget().request().get();

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.NOT_FOUND_404);
    }

    @Test
    public void should_return_403_without_the_application_definition_read_permission() {
        when(
            permissionService.hasPermission(
                any(ExecutionContext.class),
                any(RolePermission.class),
                any(String.class),
                any(RolePermissionAction[].class)
            )
        ).thenReturn(false);

        final Response response = envTarget().request().get();

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.FORBIDDEN_403);
    }
}
