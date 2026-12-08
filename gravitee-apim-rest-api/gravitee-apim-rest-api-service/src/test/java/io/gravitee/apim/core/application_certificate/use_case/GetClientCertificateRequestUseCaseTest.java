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
package io.gravitee.apim.core.application_certificate.use_case;

import static fixtures.core.model.CertificateSigningRequestFixtures.anRsaCsr;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import inmemory.ApplicationCrudServiceInMemory;
import inmemory.ClientCertificateRequestCrudServiceInMemory;
import io.gravitee.apim.core.application_certificate.model.CertificateSigningRequest;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateRequest;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateRequestStatus;
import io.gravitee.apim.core.exception.DbEntityNotFoundException;
import io.gravitee.apim.infra.domain_service.application_certificates.CertificateSigningRequestValidationDomainServiceImpl;
import io.gravitee.definition.model.Origin;
import io.gravitee.rest.api.model.BaseApplicationEntity;
import io.gravitee.rest.api.service.exceptions.ApplicationNotFoundException;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class GetClientCertificateRequestUseCaseTest {

    private static final String ENVIRONMENT_ID = "DEFAULT";
    private static final String APPLICATION_ID = "5f0e6b55-8a7b-4f5e-9d39-0c2d2f8b6a11";
    private static final String OTHER_APPLICATION_ID = "9b0f3c1e-2a44-4d1b-8f6e-7c5a3e2d1b00";

    private final ApplicationCrudServiceInMemory applicationCrudService = new ApplicationCrudServiceInMemory();
    private final ClientCertificateRequestCrudServiceInMemory clientCertificateRequestCrudService =
        new ClientCertificateRequestCrudServiceInMemory();

    private final GetClientCertificateRequestUseCase cut = new GetClientCertificateRequestUseCase(
        applicationCrudService,
        clientCertificateRequestCrudService,
        new CertificateSigningRequestValidationDomainServiceImpl()
    );

    @BeforeEach
    void setUp() {
        applicationCrudService.initWith(List.of(anApplication(APPLICATION_ID), anApplication(OTHER_APPLICATION_ID)));
    }

    @AfterEach
    void tearDown() {
        applicationCrudService.reset();
        clientCertificateRequestCrudService.reset();
    }

    @Test
    void should_return_the_request_of_the_application_with_its_subject() {
        var request = aRequest(APPLICATION_ID, new CertificateSigningRequest(anRsaCsr()), ClientCertificateRequestStatus.PENDING);
        clientCertificateRequestCrudService.initWith(List.of(request));

        var output = cut.execute(new GetClientCertificateRequestUseCase.Input(APPLICATION_ID, ENVIRONMENT_ID));

        assertThat(output.clientCertificateRequest()).isEqualTo(request);
        assertThat(output.subject()).isEqualTo("CN=payments.example.test,O=Example,C=CH");
    }

    @Test
    void should_return_an_issued_request_too() {
        var request = aRequest(APPLICATION_ID, new CertificateSigningRequest(anRsaCsr()), ClientCertificateRequestStatus.ISSUED);
        clientCertificateRequestCrudService.initWith(List.of(request));

        var output = cut.execute(new GetClientCertificateRequestUseCase.Input(APPLICATION_ID, ENVIRONMENT_ID));

        assertThat(output.clientCertificateRequest().getStatus()).isEqualTo(ClientCertificateRequestStatus.ISSUED);
    }

    @Test
    void should_return_no_subject_when_the_stored_request_cannot_be_read() {
        var unreadable = new CertificateSigningRequest("-----BEGIN CERTIFICATE REQUEST-----\nbroken\n-----END CERTIFICATE REQUEST-----\n");
        clientCertificateRequestCrudService.initWith(List.of(aRequest(APPLICATION_ID, unreadable, ClientCertificateRequestStatus.PENDING)));

        var output = cut.execute(new GetClientCertificateRequestUseCase.Input(APPLICATION_ID, ENVIRONMENT_ID));

        assertThat(output.clientCertificateRequest().getCsr()).isEqualTo(unreadable);
        assertThat(output.subject()).isNull();
    }

    @Test
    void should_not_return_the_request_of_another_application() {
        clientCertificateRequestCrudService.initWith(
            List.of(aRequest(OTHER_APPLICATION_ID, new CertificateSigningRequest(anRsaCsr()), ClientCertificateRequestStatus.PENDING))
        );

        assertThatThrownBy(() -> cut.execute(new GetClientCertificateRequestUseCase.Input(APPLICATION_ID, ENVIRONMENT_ID)))
            .isInstanceOf(DbEntityNotFoundException.class)
            .hasMessage("ClientCertificateRequest with id " + APPLICATION_ID + " cannot be found");
    }

    @Test
    void should_refuse_an_unknown_application() {
        var unknownApplicationId = "0d1c2b3a-4f5e-4a6b-8c7d-9e0f1a2b3c4d";

        assertThatThrownBy(() ->
            cut.execute(new GetClientCertificateRequestUseCase.Input(unknownApplicationId, ENVIRONMENT_ID))
        ).isInstanceOf(ApplicationNotFoundException.class);
    }

    private static BaseApplicationEntity anApplication(String id) {
        return BaseApplicationEntity.builder()
            .id(id)
            .environmentId(ENVIRONMENT_ID)
            .name("Payments")
            .origin(Origin.MANAGEMENT)
            .status("ACTIVE")
            .build();
    }

    private static ClientCertificateRequest aRequest(
        String applicationId,
        CertificateSigningRequest csr,
        ClientCertificateRequestStatus status
    ) {
        return new ClientCertificateRequest(
            "0b44df92-f7c2-4c26-968c-b5d9a97dffe4",
            applicationId,
            ENVIRONMENT_ID,
            csr,
            status,
            "addb3147-47c7-4d84-992d-6cd7d6b7e9f0",
            Date.from(Instant.parse("2026-12-08T12:57:40Z")),
            null
        );
    }
}
