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
import static fixtures.core.model.CertificateSigningRequestFixtures.aCsrLongerThan4000Characters;
import static fixtures.core.model.CertificateSigningRequestFixtures.aPrivateKey;
import static fixtures.core.model.CertificateSigningRequestFixtures.anEcCsr;
import static fixtures.core.model.CertificateSigningRequestFixtures.anRsaCsr;
import static fixtures.core.model.CertificateSigningRequestFixtures.base64Der;
import static jakarta.ws.rs.client.Entity.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import inmemory.ApplicationCrudServiceInMemory;
import inmemory.ClientCertificateRequestCrudServiceInMemory;
import inmemory.ParametersQueryServiceInMemory;
import io.gravitee.apim.core.application_certificate.model.CertificateSigningRequest;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateRequest;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateRequestStatus;
import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.definition.model.Origin;
import io.gravitee.repository.management.model.Parameter;
import io.gravitee.repository.management.model.ParameterReferenceType;
import io.gravitee.rest.api.model.BaseApplicationEntity;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.portal.rest.model.PortalClientCertificateRequest;
import io.gravitee.rest.api.portal.rest.model.PortalClientCertificateRequestStatus;
import io.gravitee.rest.api.portal.rest.model.SubmitClientCertificateRequestInput;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;

class PortalApplicationClientCertificateRequestResourceTest extends AbstractResourceTest {

    private static final String APPLICATION_ID = "5f0e6b55-8a7b-4f5e-9d39-0c2d2f8b6a11";

    @Autowired
    private ParametersQueryServiceInMemory parametersQueryService;

    @Autowired
    private ApplicationCrudServiceInMemory applicationCrudService;

    @Autowired
    private ClientCertificateRequestCrudServiceInMemory clientCertificateRequestCrudService;

    @Override
    protected String contextPath() {
        return "applications/" + APPLICATION_ID + "/certificate-request";
    }

    @BeforeEach
    void init() {
        resetAllMocks();
        when(
            permissionService.hasPermission(
                any(),
                eq(RolePermission.APPLICATION_DEFINITION),
                eq(APPLICATION_ID),
                eq(RolePermissionAction.UPDATE)
            )
        ).thenReturn(true);
        enableCsrUpload(true);
        applicationCrudService.initWith(List.of(anApplication(Origin.MANAGEMENT)));
    }

    @AfterEach
    void tearDown() {
        parametersQueryService.reset();
        applicationCrudService.reset();
        clientCertificateRequestCrudService.reset();
    }

    @Nested
    class Stored {

        @Test
        void should_answer_201_with_the_stored_pending_request() {
            var csr = anRsaCsr();

            var response = target().request().post(json(new SubmitClientCertificateRequestInput().csr(csr)));

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.CREATED_201);
            assertThat(response.getLocation().getPath()).endsWith("/applications/" + APPLICATION_ID + "/certificate-request");
            var body = response.readEntity(PortalClientCertificateRequest.class);
            assertThat(body.getId()).isNotBlank();
            assertThat(body.getCsr()).isEqualTo(csr);
            assertThat(body.getStatus()).isEqualTo(PortalClientCertificateRequestStatus.PENDING);
            assertThat(body.getCreatedAt()).isNotNull();
            assertThat(clientCertificateRequestCrudService.storage())
                .singleElement()
                .satisfies(stored -> {
                    assertThat(stored.getId()).isEqualTo(body.getId());
                    assertThat(stored.getApplicationId()).isEqualTo(APPLICATION_ID);
                    assertThat(stored.getCreatedBy()).isEqualTo(USER_NAME);
                });
        }

        @Test
        void should_return_a_csr_longer_than_4000_characters_unchanged() {
            var csr = aCsrLongerThan4000Characters();

            var response = target().request().post(json(new SubmitClientCertificateRequestInput().csr(csr)));

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.CREATED_201);
            assertThat(response.readEntity(PortalClientCertificateRequest.class).getCsr()).hasSizeGreaterThan(4000).isEqualTo(csr);
        }

        @Test
        void should_return_the_new_csr_on_a_second_submission_and_keep_only_that_one() {
            target().request().post(json(new SubmitClientCertificateRequestInput().csr(anRsaCsr())));
            var second = anEcCsr();

            var response = target().request().post(json(new SubmitClientCertificateRequestInput().csr(second)));

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.CREATED_201);
            assertThat(response.readEntity(PortalClientCertificateRequest.class).getCsr()).isEqualTo(second);
            assertThat(clientCertificateRequestCrudService.storage())
                .extracting(stored -> stored.getCsr().pem())
                .containsExactly(second);
        }
    }

    @Nested
    class Der {

        @Test
        void should_answer_201_with_a_der_request_returned_as_pem() {
            var pem = anRsaCsr();

            var response = target().request().post(json(new SubmitClientCertificateRequestInput().csr(base64Der(pem))));

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.CREATED_201);
            var body = response.readEntity(PortalClientCertificateRequest.class);
            assertThat(body.getCsr()).startsWith("-----BEGIN CERTIFICATE REQUEST-----\n").isEqualTo(pem.replace("\r\n", "\n"));
            assertThat(clientCertificateRequestCrudService.storage())
                .extracting(stored -> stored.getCsr().pem())
                .containsExactly(body.getCsr());
        }

        @Test
        void should_answer_400_to_a_der_certificate_and_store_nothing() {
            var response = target().request().post(json(new SubmitClientCertificateRequestInput().csr(base64Der(aCertificate()))));

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.BAD_REQUEST_400);
            assertThat(clientCertificateRequestCrudService.storage()).isEmpty();
        }
    }

    @Nested
    class Read {

        @BeforeEach
        void allowRead() {
            when(
                permissionService.hasPermission(
                    any(),
                    eq(RolePermission.APPLICATION_DEFINITION),
                    eq(APPLICATION_ID),
                    eq(RolePermissionAction.READ)
                )
            ).thenReturn(true);
        }

        @Test
        void should_answer_200_with_the_request_and_its_subject() {
            var csr = anRsaCsr();
            var stored = new ClientCertificateRequest(
                "0b44df92-f7c2-4c26-968c-b5d9a97dffe4",
                APPLICATION_ID,
                "DEFAULT",
                new CertificateSigningRequest(csr),
                ClientCertificateRequestStatus.PENDING,
                USER_NAME,
                new Date(1765198660000L),
                null
            );
            clientCertificateRequestCrudService.initWith(List.of(stored));

            var response = target().request().get();

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
            var body = response.readEntity(PortalClientCertificateRequest.class);
            assertThat(body.getId()).isEqualTo(stored.getId());
            assertThat(body.getCsr()).isEqualTo(csr);
            assertThat(body.getStatus()).isEqualTo(PortalClientCertificateRequestStatus.PENDING);
            assertThat(body.getSubject()).isEqualTo("CN=payments.example.test,O=Example,C=CH");
            assertThat(body.getCreatedAt()).isNotNull();
        }

        @Test
        void should_answer_200_even_when_csr_upload_is_disabled() {
            clientCertificateRequestCrudService.initWith(List.of(aPreviousRequest()));
            enableCsrUpload(false);

            var response = target().request().get();

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
        }

        @Test
        void should_answer_404_when_the_application_has_no_request() {
            var response = target().request().get();

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.NOT_FOUND_404);
        }

        @Test
        void should_answer_403_without_the_application_definition_read_permission() {
            clientCertificateRequestCrudService.initWith(List.of(aPreviousRequest()));
            when(
                permissionService.hasPermission(
                    any(),
                    eq(RolePermission.APPLICATION_DEFINITION),
                    eq(APPLICATION_ID),
                    eq(RolePermissionAction.READ)
                )
            ).thenReturn(false);

            var response = target().request().get();

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.FORBIDDEN_403);
        }
    }

    @Nested
    class Refused {

        @ParameterizedTest(name = "{0}")
        @MethodSource("notCsrs")
        void should_answer_400_and_store_nothing(String caseName, Object body) {
            var response = target().request().post(json(body));

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.BAD_REQUEST_400);
            assertThat(clientCertificateRequestCrudService.storage()).isEmpty();
        }

        static Stream<Arguments> notCsrs() {
            return Stream.of(
                Arguments.of("a certificate", new SubmitClientCertificateRequestInput().csr(aCertificate())),
                Arguments.of("a private key", new SubmitClientCertificateRequestInput().csr(aPrivateKey())),
                Arguments.of("random text", new SubmitClientCertificateRequestInput().csr("Please sign my application")),
                Arguments.of(
                    "a valid CSR longer than 16384 characters",
                    new SubmitClientCertificateRequestInput().csr(aCsrLongerThan16384Characters())
                ),
                Arguments.of("no csr", Map.of())
            );
        }

        @Test
        void should_keep_the_previous_request_when_the_new_one_is_invalid() {
            var previous = aPreviousRequest();
            clientCertificateRequestCrudService.initWith(List.of(previous));

            var response = target().request().post(json(new SubmitClientCertificateRequestInput().csr(aCertificate())));

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.BAD_REQUEST_400);
            assertThat(clientCertificateRequestCrudService.storage()).containsExactly(previous);
        }

        @Test
        void should_answer_403_when_csr_upload_is_disabled() {
            enableCsrUpload(false);

            var response = target().request().post(json(new SubmitClientCertificateRequestInput().csr(anRsaCsr())));

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.FORBIDDEN_403);
            assertThat(clientCertificateRequestCrudService.storage()).isEmpty();
        }

        @Test
        void should_answer_403_on_an_application_managed_by_kubernetes() {
            applicationCrudService.initWith(List.of(anApplication(Origin.KUBERNETES)));

            var response = target().request().post(json(new SubmitClientCertificateRequestInput().csr(anRsaCsr())));

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.FORBIDDEN_403);
            assertThat(clientCertificateRequestCrudService.storage()).isEmpty();
        }

        @Test
        void should_answer_403_on_an_archived_application() {
            applicationCrudService.initWith(List.of(anApplication(Origin.MANAGEMENT, "ARCHIVED")));

            var response = target().request().post(json(new SubmitClientCertificateRequestInput().csr(anRsaCsr())));

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.FORBIDDEN_403);
            assertThat(clientCertificateRequestCrudService.storage()).isEmpty();
        }

        @Test
        void should_answer_403_without_the_application_definition_update_permission() {
            when(permissionService.hasPermission(any(), any(), any(), any())).thenReturn(false);

            var response = target().request().post(json(new SubmitClientCertificateRequestInput().csr(anRsaCsr())));

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.FORBIDDEN_403);
            assertThat(clientCertificateRequestCrudService.storage()).isEmpty();
        }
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

    private static BaseApplicationEntity anApplication(Origin origin) {
        return anApplication(origin, "ACTIVE");
    }

    private static BaseApplicationEntity anApplication(Origin origin, String status) {
        return BaseApplicationEntity.builder()
            .id(APPLICATION_ID)
            .environmentId("DEFAULT")
            .name("Payments")
            .origin(origin)
            .status(status)
            .build();
    }

    private static ClientCertificateRequest aPreviousRequest() {
        return new ClientCertificateRequest(
            "0b44df92-f7c2-4c26-968c-b5d9a97dffe4",
            APPLICATION_ID,
            "DEFAULT",
            new CertificateSigningRequest(anRsaCsr()),
            ClientCertificateRequestStatus.PENDING,
            "addb3147-47c7-4d84-992d-6cd7d6b7e9f0",
            new Date(1764633600000L),
            null
        );
    }
}
