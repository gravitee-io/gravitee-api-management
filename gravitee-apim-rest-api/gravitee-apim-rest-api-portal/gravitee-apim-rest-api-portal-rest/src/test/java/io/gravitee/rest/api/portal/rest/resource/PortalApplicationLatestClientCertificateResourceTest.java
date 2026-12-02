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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.gravitee.apim.core.application_certificate.exception.ClientCertificateDownloadNotAllowedException;
import io.gravitee.apim.core.application_certificate.exception.LatestClientCertificateNotFoundException;
import io.gravitee.apim.core.application_certificate.model.ClientCertificate;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus;
import io.gravitee.apim.core.application_certificate.use_case.GetClientCertificateUseCase;
import io.gravitee.apim.core.application_certificate.use_case.GetLatestClientCertificateUseCase;
import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.rest.api.portal.rest.model.PortalClientCertificateDownload;
import jakarta.ws.rs.core.Response;
import java.util.Date;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

public class PortalApplicationLatestClientCertificateResourceTest extends AbstractResourceTest {

    private static final String APPLICATION_ID = "5a0e3c1d-7b2f-4e8a-9c6d-1f2e3a4b5c6d";
    private static final String CERT_ID = "9b8c7d6e-5f4a-4b3c-8d2e-1f0a9b8c7d6e";
    private static final String PEM = "-----BEGIN CERTIFICATE-----\nMIIBdummy\n-----END CERTIFICATE-----";

    @Override
    protected String contextPath() {
        return "applications/" + APPLICATION_ID + "/certificates/_latest";
    }

    @BeforeEach
    public void init() {
        resetAllMocks();
        when(permissionService.hasPermission(any(), any(), any(), any())).thenReturn(true);
    }

    @Test
    public void should_return_the_latest_certificate_with_its_pem() {
        when(getLatestClientCertificateUseCase.execute(any(GetLatestClientCertificateUseCase.Input.class))).thenReturn(
            new GetLatestClientCertificateUseCase.Output(certificate())
        );

        final Response response = target().request().get();

        SoftAssertions.assertSoftly(soft -> {
            soft.assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
            var result = response.readEntity(PortalClientCertificateDownload.class);
            soft.assertThat(result.getId()).isEqualTo(CERT_ID);
            soft.assertThat(result.getName()).isEqualTo("Production certificate");
            soft.assertThat(result.getCertificate()).isEqualTo(PEM);
        });
        var input = ArgumentCaptor.forClass(GetLatestClientCertificateUseCase.Input.class);
        verify(getLatestClientCertificateUseCase).execute(input.capture());
        assertThat(input.getValue().applicationId()).isEqualTo(APPLICATION_ID);
        assertThat(input.getValue().auditInfo().environmentId()).isEqualTo("DEFAULT");
        assertThat(input.getValue().auditInfo().organizationId()).isEqualTo("DEFAULT");
        verify(getClientCertificateUseCase, never()).execute(any(GetClientCertificateUseCase.Input.class));
    }

    @Test
    public void should_return_403_when_certificate_download_is_disabled() {
        when(getLatestClientCertificateUseCase.execute(any(GetLatestClientCertificateUseCase.Input.class))).thenThrow(
            new ClientCertificateDownloadNotAllowedException()
        );

        final Response response = target().request().get();

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.FORBIDDEN_403);
    }

    @Test
    public void should_return_404_when_the_application_has_no_certificate_to_download() {
        when(getLatestClientCertificateUseCase.execute(any(GetLatestClientCertificateUseCase.Input.class))).thenThrow(
            new LatestClientCertificateNotFoundException(APPLICATION_ID)
        );

        final Response response = target().request().get();

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.NOT_FOUND_404);
    }

    @Test
    public void should_return_403_without_application_permission() {
        when(permissionService.hasPermission(any(), any(), any(), any())).thenReturn(false);

        final Response response = target().request().get();

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.FORBIDDEN_403);
        verifyNoInteractions(getLatestClientCertificateUseCase);
    }

    private static ClientCertificate certificate() {
        var createdAt = new Date();
        return new ClientCertificate(
            CERT_ID,
            "3c2b1a09-8f7e-4d6c-b5a4-938271605f4e",
            APPLICATION_ID,
            "Production certificate",
            null,
            null,
            createdAt,
            createdAt,
            PEM,
            new Date(createdAt.getTime() + 86_400_000L * 365),
            "CN=client",
            "CN=issuer",
            "fingerprint",
            "DEFAULT",
            ClientCertificateStatus.ACTIVE
        );
    }
}
