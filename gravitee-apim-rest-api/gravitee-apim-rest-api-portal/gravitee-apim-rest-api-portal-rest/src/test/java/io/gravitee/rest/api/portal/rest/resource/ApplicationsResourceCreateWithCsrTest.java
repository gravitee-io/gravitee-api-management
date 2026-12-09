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

import static fixtures.core.model.CertificateSigningRequestFixtures.aCertificate;
import static fixtures.core.model.CertificateSigningRequestFixtures.aCsrLongerThan16384Characters;
import static fixtures.core.model.CertificateSigningRequestFixtures.aPrivateKey;
import static fixtures.core.model.CertificateSigningRequestFixtures.anRsaCsr;
import static fixtures.core.model.CertificateSigningRequestFixtures.base64Der;
import static jakarta.ws.rs.client.Entity.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import inmemory.ApplicationCrudServiceInMemory;
import inmemory.ClientCertificateRequestCrudServiceInMemory;
import inmemory.ParametersQueryServiceInMemory;
import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.definition.model.Origin;
import io.gravitee.repository.management.model.Parameter;
import io.gravitee.repository.management.model.ParameterReferenceType;
import io.gravitee.rest.api.model.ApplicationEntity;
import io.gravitee.rest.api.model.BaseApplicationEntity;
import io.gravitee.rest.api.model.NewApplicationEntity;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.portal.rest.model.Application;
import io.gravitee.rest.api.portal.rest.model.ApplicationInput;
import io.gravitee.rest.api.portal.rest.model.ApplicationSettings;
import io.gravitee.rest.api.portal.rest.model.ErrorResponse;
import io.gravitee.rest.api.portal.rest.model.SimpleApplicationSettings;
import io.gravitee.rest.api.portal.rest.model.TlsClientSettings;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Creating an application with a certificate signing request ({@code settings.tls.csr}).
 */
class ApplicationsResourceCreateWithCsrTest extends AbstractResourceTest {

    private static final String APPLICATION_ID = "9c1f4b6e-3d2a-4e8f-b7c5-1a0d9e8f7b6c";

    @Autowired
    private ParametersQueryServiceInMemory parametersQueryService;

    @Autowired
    private ApplicationCrudServiceInMemory applicationCrudService;

    @Autowired
    private ClientCertificateRequestCrudServiceInMemory clientCertificateRequestCrudService;

    @Override
    protected String contextPath() {
        return "applications";
    }

    @BeforeEach
    void init() {
        resetAllMocks();
        when(permissionService.hasPermission(any(), any(), any(), any())).thenReturn(true);
        enableCsrUpload(true);

        // applicationService is a mock: the application it "creates" is the one the in-memory store knows.
        ApplicationEntity created = mock(ApplicationEntity.class);
        doReturn(APPLICATION_ID).when(created).getId();
        doReturn(created).when(applicationService).create(eq(GraviteeContext.getExecutionContext()), any(), any());
        doReturn(new Application().id(APPLICATION_ID))
            .when(applicationMapper)
            .convert(eq(GraviteeContext.getExecutionContext()), eq(created), any());
        applicationCrudService.initWith(
            List.of(
                BaseApplicationEntity.builder()
                    .id(APPLICATION_ID)
                    .environmentId("DEFAULT")
                    .name("Payments")
                    .origin(Origin.MANAGEMENT)
                    .build()
            )
        );
    }

    @AfterEach
    void tearDown() {
        parametersQueryService.reset();
        applicationCrudService.reset();
        clientCertificateRequestCrudService.reset();
    }

    @Nested
    class Created {

        @Test
        void should_create_the_application_without_a_certificate_and_store_its_pem_request() {
            var csr = anRsaCsr();

            var response = target().request().post(json(anApplicationInput(new TlsClientSettings().csr(csr))));

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.CREATED_201);
            assertThat(createdApplication().getSettings().getTls().getClientCertificate()).isNull();
            verify(applicationService, never()).archive(any(), any());
            assertThat(clientCertificateRequestCrudService.storage())
                .singleElement()
                .satisfies(stored -> {
                    assertThat(stored.getApplicationId()).isEqualTo(APPLICATION_ID);
                    assertThat(stored.getCsr().pem()).isEqualTo(csr);
                    assertThat(stored.getCreatedBy()).isEqualTo(USER_NAME);
                });
        }

        @Test
        void should_store_a_der_request_as_pem() {
            var pem = anRsaCsr();

            var response = target().request().post(json(anApplicationInput(new TlsClientSettings().csr(base64Der(pem)))));

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.CREATED_201);
            assertThat(clientCertificateRequestCrudService.storage())
                .extracting(stored -> stored.getCsr().pem())
                .containsExactly(pem.replace("\r\n", "\n"));
        }

        @Test
        void should_create_an_application_with_a_certificate_as_before_and_store_no_request() {
            var certificate = aCertificate();

            var response = target().request().post(json(anApplicationInput(new TlsClientSettings().clientCertificate(certificate))));

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.CREATED_201);
            assertThat(createdApplication().getSettings().getTls().getClientCertificate()).isEqualTo(certificate);
            assertThat(clientCertificateRequestCrudService.storage()).isEmpty();
        }

        @Test
        void should_create_an_application_with_a_certificate_even_when_csr_upload_is_disabled() {
            enableCsrUpload(false);

            var response = target().request().post(json(anApplicationInput(new TlsClientSettings().clientCertificate(aCertificate()))));

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.CREATED_201);
            assertThat(clientCertificateRequestCrudService.storage()).isEmpty();
        }
    }

    @Nested
    class Refused {

        @ParameterizedTest(name = "{0}")
        @MethodSource("io.gravitee.rest.api.portal.rest.resource.ApplicationsResourceCreateWithCsrTest#notRequests")
        void should_answer_400_and_create_nothing(String caseName, String csr) {
            var response = target().request().post(json(anApplicationInput(new TlsClientSettings().csr(csr))));

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.BAD_REQUEST_400);
            assertThat(response.readEntity(ErrorResponse.class).getErrors())
                .singleElement()
                .satisfies(error -> {
                    assertThat(error.getCode()).isEqualTo("errors.clientCertificateRequest.invalid");
                    assertThat(error.getMessage()).contains("not a valid certificate signing request");
                });
            verify(applicationService, never()).create(any(), any(), any());
            assertThat(clientCertificateRequestCrudService.storage()).isEmpty();
        }

        /** The contract's maxLength refuses it before the use case runs; either way, nothing is created. */
        @Test
        void should_answer_400_to_a_request_longer_than_16384_characters_and_create_nothing() {
            var response = target().request().post(json(anApplicationInput(new TlsClientSettings().csr(aCsrLongerThan16384Characters()))));

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.BAD_REQUEST_400);
            verify(applicationService, never()).create(any(), any(), any());
            assertThat(clientCertificateRequestCrudService.storage()).isEmpty();
        }

        @Test
        void should_answer_403_and_create_nothing_when_csr_upload_is_disabled() {
            enableCsrUpload(false);

            var response = target().request().post(json(anApplicationInput(new TlsClientSettings().csr(anRsaCsr()))));

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.FORBIDDEN_403);
            verify(applicationService, never()).create(any(), any(), any());
            assertThat(clientCertificateRequestCrudService.storage()).isEmpty();
        }
    }

    /**
     * The request passed its check, but storing it fails once the application exists. Here the store does not know the
     * new application, which makes the store use case fail the way a technical error would.
     */
    @Nested
    class StoreFailure {

        @BeforeEach
        void forgetTheCreatedApplication() {
            applicationCrudService.reset();
        }

        @Test
        void should_archive_the_new_application_and_answer_the_error() {
            var response = target().request().post(json(anApplicationInput(new TlsClientSettings().csr(anRsaCsr()))));

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.NOT_FOUND_404);
            verify(applicationService).create(eq(GraviteeContext.getExecutionContext()), any(), any());
            verify(applicationService).archive(GraviteeContext.getExecutionContext(), APPLICATION_ID);
            assertThat(clientCertificateRequestCrudService.storage()).isEmpty();
        }

        @Test
        void should_tell_the_caller_the_application_exists_when_archiving_fails_too() {
            doThrow(new TechnicalManagementException("archive failed"))
                .when(applicationService)
                .archive(GraviteeContext.getExecutionContext(), APPLICATION_ID);

            var response = target().request().post(json(anApplicationInput(new TlsClientSettings().csr(anRsaCsr()))));

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.INTERNAL_SERVER_ERROR_500);
            assertThat(response.readEntity(ErrorResponse.class).getErrors())
                .singleElement()
                .satisfies(error -> {
                    assertThat(error.getCode()).isEqualTo("errors.application.createdWithoutCertificateRequest");
                    assertThat(error.getParameters()).containsEntry("applicationId", APPLICATION_ID);
                });
            verify(applicationService).archive(GraviteeContext.getExecutionContext(), APPLICATION_ID);
            assertThat(clientCertificateRequestCrudService.storage()).isEmpty();
        }
    }

    static Stream<Arguments> notRequests() {
        return Stream.of(
            Arguments.of("a text file", "Payments application, please sign"),
            Arguments.of("a PEM certificate", aCertificate()),
            Arguments.of("a PEM private key", aPrivateKey()),
            Arguments.of("a DER certificate", base64Der(aCertificate())),
            Arguments.of("a blank value", " ")
        );
    }

    private NewApplicationEntity createdApplication() {
        var captor = ArgumentCaptor.forClass(NewApplicationEntity.class);
        verify(applicationService).create(eq(GraviteeContext.getExecutionContext()), captor.capture(), any());
        return captor.getValue();
    }

    private static ApplicationInput anApplicationInput(TlsClientSettings tls) {
        return new ApplicationInput()
            .name("Payments")
            .description("Payments over mTLS")
            .settings(new ApplicationSettings().app(new SimpleApplicationSettings().type("web")).tls(tls));
    }

    private void enableCsrUpload(boolean enabled) {
        parametersQueryService.initWith(
            List.of(
                Parameter.builder()
                    .key(Key.PORTAL_NEXT_CSR_UPLOAD_ENABLED.key())
                    .value(String.valueOf(enabled))
                    .referenceType(ParameterReferenceType.ENVIRONMENT)
                    .referenceId("DEFAULT")
                    .build()
            )
        );
    }
}
