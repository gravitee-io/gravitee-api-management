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
package io.gravitee.apim.infra.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import fixtures.core.model.ClientCertificateFixtures;
import io.gravitee.apim.core.application_certificate.crud_service.ClientCertificateCrudService;
import io.gravitee.apim.core.application_certificate.crud_service.ClientCertificateRequestCrudService;
import io.gravitee.apim.core.application_certificate.model.CertificateSigningRequest;
import io.gravitee.apim.core.application_certificate.model.ClientCertificate;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateRequest;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateRequestStatus;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus;
import io.gravitee.apim.core.notification.model.ClientCertificateNotificationData;
import io.gravitee.apim.core.notification.model.hook.CertificateExpiryApplicationHookContext;
import io.gravitee.apim.core.notification.model.hook.CertificateUploadedApplicationHookContext;
import io.gravitee.apim.core.notification.model.hook.CsrUploadedApplicationHookContext;
import io.gravitee.apim.infra.notification.internal.TemplateDataFetcher;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ApplicationRepository;
import java.util.Date;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class TemplateDataFetcherCertificateTest {

    private static final String APPLICATION_ID = "app-1";
    private static final String CSR_PEM = "-----BEGIN CERTIFICATE REQUEST-----\nMIIBstoredcsr\n-----END CERTIFICATE REQUEST-----\n";
    private static final String CERTIFICATE_PEM = "-----BEGIN CERTIFICATE-----\nMIIBstoredcert\n-----END CERTIFICATE-----\n";
    private static final Date EXPIRES_AT = new Date(1_767_225_600_000L);

    private final ClientCertificateRequestCrudService clientCertificateRequestCrudService = mock(ClientCertificateRequestCrudService.class);
    private final ClientCertificateCrudService clientCertificateCrudService = mock(ClientCertificateCrudService.class);
    private TemplateDataFetcher templateDataFetcher;

    @BeforeEach
    void setUp() throws TechnicalException {
        var applicationRepository = mock(ApplicationRepository.class);
        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.empty());
        templateDataFetcher = new TemplateDataFetcher(
            null,
            null,
            applicationRepository,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            clientCertificateCrudService,
            clientCertificateRequestCrudService
        );
    }

    @Test
    void should_load_the_stored_csr_pem() {
        when(clientCertificateRequestCrudService.findById("req-1")).thenReturn(
            Optional.of(
                new ClientCertificateRequest(
                    "req-1",
                    APPLICATION_ID,
                    "DEFAULT",
                    new CertificateSigningRequest(CSR_PEM),
                    ClientCertificateRequestStatus.PENDING,
                    "user",
                    EXPIRES_AT,
                    null
                )
            )
        );

        var data = templateDataFetcher.fetchData("org", new CsrUploadedApplicationHookContext(APPLICATION_ID, "req-1"));

        assertThat(certificate(data).getPem()).isEqualTo(CSR_PEM);
        assertThat(certificate(data).getExpiresAt()).isNull();
    }

    @Test
    void should_load_the_stored_certificate_pem_and_expiry() {
        when(clientCertificateCrudService.findById("cert-1")).thenReturn(storedCertificate());

        var data = templateDataFetcher.fetchData("org", new CertificateUploadedApplicationHookContext(APPLICATION_ID, "cert-1"));

        assertThat(certificate(data).getName()).isEqualTo("client");
        assertThat(certificate(data).getPem()).isEqualTo(CERTIFICATE_PEM);
        assertThat(certificate(data).getExpiresAt()).isEqualTo(EXPIRES_AT);
    }

    @Test
    void should_load_the_expiry_without_the_pem() {
        when(clientCertificateCrudService.findById("cert-1")).thenReturn(storedCertificate());

        var data = templateDataFetcher.fetchData("org", new CertificateExpiryApplicationHookContext(APPLICATION_ID, "cert-1"));

        assertThat(certificate(data).getName()).isEqualTo("client");
        assertThat(certificate(data).getExpiresAt()).isEqualTo(EXPIRES_AT);
        assertThat(certificate(data).getPem()).isNull();
    }

    private static ClientCertificateNotificationData certificate(java.util.Map<String, Object> data) {
        return (ClientCertificateNotificationData) data.get("clientCertificate");
    }

    private static ClientCertificate storedCertificate() {
        return ClientCertificateFixtures.stored(
            "cert-1",
            APPLICATION_ID,
            "client",
            null,
            CERTIFICATE_PEM,
            EXPIRES_AT,
            "DEFAULT",
            ClientCertificateStatus.ACTIVE
        );
    }
}
