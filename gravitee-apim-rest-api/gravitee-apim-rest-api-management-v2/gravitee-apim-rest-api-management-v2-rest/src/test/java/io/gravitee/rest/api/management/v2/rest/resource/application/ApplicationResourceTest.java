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

import static fixtures.core.model.CertificateSigningRequestFixtures.anRsaCsr;
import static io.gravitee.common.http.HttpStatusCode.BAD_REQUEST_400;
import static io.gravitee.common.http.HttpStatusCode.CREATED_201;
import static io.gravitee.common.http.HttpStatusCode.FORBIDDEN_403;
import static io.gravitee.common.http.HttpStatusCode.NOT_FOUND_404;
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import inmemory.ApplicationCrudServiceInMemory;
import inmemory.ClientCertificateRequestCrudServiceInMemory;
import io.gravitee.apim.core.application_certificate.domain_service.ClientCertificateDomainService;
import io.gravitee.apim.core.application_certificate.domain_service.ClientCertificateValidationDomainService;
import io.gravitee.apim.core.application_certificate.domain_service.ClientCertificateValidationDomainService.CertificateInfo;
import io.gravitee.apim.core.application_certificate.exception.InvalidGracePeriodException;
import io.gravitee.apim.core.application_certificate.model.CertificateSigningRequest;
import io.gravitee.apim.core.application_certificate.model.ClientCertificate;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateRequest;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateRequestStatus;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus;
import io.gravitee.definition.model.Origin;
import io.gravitee.rest.api.management.v2.rest.model.ApplicationCertificate;
import io.gravitee.rest.api.management.v2.rest.model.ApplicationCertificateRequest;
import io.gravitee.rest.api.management.v2.rest.model.ApplicationCertificateRequestStatus;
import io.gravitee.rest.api.management.v2.rest.model.ApplicationCertificateStatus;
import io.gravitee.rest.api.management.v2.rest.model.CreateApplicationCertificate;
import io.gravitee.rest.api.management.v2.rest.resource.AbstractResourceTest;
import io.gravitee.rest.api.model.BaseApplicationEntity;
import io.gravitee.rest.api.model.EnvironmentEntity;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.common.GraviteeContext;
import jakarta.inject.Inject;
import jakarta.ws.rs.client.Entity;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class ApplicationResourceTest extends AbstractResourceTest {

    private static final String ENV_ID = "my-env";
    private static final String APPLICATION_ID = "c3b7f1e2-5a0d-4d8e-9f61-2b7e4a9c0d13";
    private static final String REQUEST_ID = "0b44df92-f7c2-4c26-968c-b5d9a97dffe4";
    private static final Date SUBMITTED_AT = new Date(1764670530000L);
    private static final String CERTIFICATE_PEM = "-----BEGIN CERTIFICATE-----\nMIIBkTCB+wIJAKHBfpE\n-----END CERTIFICATE-----";
    private static final OffsetDateTime GRACE_END = OffsetDateTime.of(2027, 1, 15, 0, 0, 0, 0, ZoneOffset.UTC);

    @Inject
    private ApplicationCrudServiceInMemory applicationCrudService;

    @Inject
    private ClientCertificateRequestCrudServiceInMemory clientCertificateRequestCrudService;

    @Inject
    private ClientCertificateDomainService clientCertificateDomainService;

    @Inject
    private ClientCertificateValidationDomainService clientCertificateValidationDomainService;

    @Override
    protected String contextPath() {
        return "/environments/" + ENV_ID + "/applications/" + APPLICATION_ID;
    }

    @BeforeEach
    void init() {
        super.setUp();
        GraviteeContext.cleanContext();

        EnvironmentEntity environmentEntity = new EnvironmentEntity();
        environmentEntity.setId(ENV_ID);
        environmentEntity.setOrganizationId(ORGANIZATION);
        when(environmentService.findById(ENV_ID)).thenReturn(environmentEntity);
        when(environmentService.findByOrgAndIdOrHrid(ORGANIZATION, ENV_ID)).thenReturn(environmentEntity);

        GraviteeContext.setCurrentEnvironment(ENV_ID);
        GraviteeContext.setCurrentOrganization(ORGANIZATION);
        applicationCrudService.initWith(List.of(anApplication(ENV_ID)));
    }

    @AfterEach
    public void tearDown() {
        super.tearDown();
        GraviteeContext.cleanContext();
        applicationCrudService.reset();
        clientCertificateRequestCrudService.reset();
        reset(clientCertificateDomainService, clientCertificateValidationDomainService);
    }

    @Nested
    class GetCertificateRequest {

        @Test
        void should_return_the_csr_as_pem_with_its_subject() {
            var csr = anRsaCsr();
            clientCertificateRequestCrudService.initWith(List.of(aRequest(csr, ClientCertificateRequestStatus.PENDING)));

            var response = rootTarget("certificate-request").request().get();

            assertThat(response.getStatus()).isEqualTo(OK_200);
            var body = response.readEntity(ApplicationCertificateRequest.class);
            assertThat(body.getId()).isEqualTo(REQUEST_ID);
            assertThat(body.getApplicationId()).isEqualTo(APPLICATION_ID);
            assertThat(body.getCsr()).isEqualTo(csr);
            assertThat(body.getStatus()).isEqualTo(ApplicationCertificateRequestStatus.PENDING);
            assertThat(body.getSubject()).isEqualTo("CN=payments.example.test,O=Example,C=CH");
            assertThat(body.getCreatedAt()).isEqualTo(SUBMITTED_AT.toInstant().atOffset(ZoneOffset.UTC));
        }

        @Test
        void should_return_404_when_the_application_has_no_request() {
            assertThat(rootTarget("certificate-request").request().get().getStatus()).isEqualTo(NOT_FOUND_404);
        }

        @Test
        void should_return_404_for_an_application_of_another_environment() {
            clientCertificateRequestCrudService.initWith(List.of(aRequest(anRsaCsr(), ClientCertificateRequestStatus.PENDING)));
            assertThat(rootTarget("certificate-request").request().get().getStatus()).isEqualTo(OK_200);
            applicationCrudService.initWith(List.of(anApplication("another-env")));

            assertThat(rootTarget("certificate-request").request().get().getStatus()).isEqualTo(NOT_FOUND_404);
        }

        @Test
        void should_refuse_the_environment_permission_granted_on_another_environment() {
            clientCertificateRequestCrudService.initWith(List.of(aRequest(anRsaCsr(), ClientCertificateRequestStatus.PENDING)));
            grantOnly(RolePermission.ENVIRONMENT_CLIENT_CERTIFICATE, RolePermissionAction.READ, "another-env");

            assertThat(rootTarget("certificate-request").request().get().getStatus()).isEqualTo(FORBIDDEN_403);
        }

        @Test
        void should_return_the_csr_to_a_signing_service_with_the_environment_permission_only() {
            clientCertificateRequestCrudService.initWith(List.of(aRequest(anRsaCsr(), ClientCertificateRequestStatus.PENDING)));
            grantOnly(RolePermission.ENVIRONMENT_CLIENT_CERTIFICATE, RolePermissionAction.READ, ENV_ID);

            assertThat(rootTarget("certificate-request").request().get().getStatus()).isEqualTo(OK_200);
        }

        @Test
        void should_return_the_csr_to_an_application_member_with_the_definition_permission_only() {
            clientCertificateRequestCrudService.initWith(List.of(aRequest(anRsaCsr(), ClientCertificateRequestStatus.PENDING)));
            grantOnly(RolePermission.APPLICATION_DEFINITION, RolePermissionAction.READ, APPLICATION_ID);

            assertThat(rootTarget("certificate-request").request().get().getStatus()).isEqualTo(OK_200);
        }

        @Test
        void should_refuse_without_either_permission() {
            clientCertificateRequestCrudService.initWith(List.of(aRequest(anRsaCsr(), ClientCertificateRequestStatus.PENDING)));
            grantOnly(RolePermission.ENVIRONMENT_APPLICATION, RolePermissionAction.READ, ENV_ID);

            assertThat(rootTarget("certificate-request").request().get().getStatus()).isEqualTo(FORBIDDEN_403);
        }
    }

    @Nested
    class CreateCertificate {

        @BeforeEach
        void givenAValidCertificate() {
            when(clientCertificateValidationDomainService.validateForCreation(any(), any())).thenReturn(
                new CertificateInfo(new Date(1830297600000L), "CN=payments.example.test", "CN=Example CA", "sha256-fingerprint")
            );
            when(clientCertificateDomainService.create(eq(APPLICATION_ID), any(), any())).thenAnswer(invocation -> {
                ClientCertificate toCreate = invocation.getArgument(1);
                return new ClientCertificate(
                    "5d1e7c3a-9b2f-4e6d-8a1c-3f0b2d4e6a8c",
                    "8e2f1a4b-6c3d-4b5e-9f7a-1d2c3b4a5e6f",
                    APPLICATION_ID,
                    toCreate.name(),
                    toCreate.startsAt(),
                    toCreate.endsAt(),
                    new Date(1765360800000L),
                    new Date(1765360800000L),
                    toCreate.certificate(),
                    toCreate.certificateExpiration(),
                    toCreate.subject(),
                    toCreate.issuer(),
                    toCreate.fingerprint(),
                    ENV_ID,
                    ClientCertificateStatus.ACTIVE
                );
            });
        }

        @Test
        void should_add_the_certificate_end_the_current_one_and_issue_the_request() {
            clientCertificateRequestCrudService.initWith(List.of(aRequest(anRsaCsr(), ClientCertificateRequestStatus.PENDING)));

            var response = rootTarget("certificates")
                .request()
                .post(
                    Entity.json(
                        aCertificate()
                            .startsAt(OffsetDateTime.of(2026, 12, 15, 0, 0, 0, 0, ZoneOffset.UTC))
                            .currentCertificateEndsAt(GRACE_END)
                    )
                );

            assertThat(response.getStatus()).isEqualTo(CREATED_201);
            assertThat(response.getLocation()).isNull();
            var body = response.readEntity(ApplicationCertificate.class);
            assertThat(body.getId()).isEqualTo("5d1e7c3a-9b2f-4e6d-8a1c-3f0b2d4e6a8c");
            assertThat(body.getName()).isEqualTo("Issued by the signing service");
            assertThat(body.getCertificate()).isEqualTo(CERTIFICATE_PEM);
            assertThat(body.getSubject()).isEqualTo("CN=payments.example.test");
            assertThat(body.getFingerprint()).isEqualTo("sha256-fingerprint");
            assertThat(body.getStatus()).isEqualTo(ApplicationCertificateStatus.ACTIVE);
            assertThat(body.getStartsAt()).isEqualTo(OffsetDateTime.of(2026, 12, 15, 0, 0, 0, 0, ZoneOffset.UTC));
            verify(clientCertificateDomainService).create(eq(APPLICATION_ID), any(), eq(Date.from(GRACE_END.toInstant())));
            assertThat(clientCertificateRequestCrudService.storage())
                .singleElement()
                .satisfies(stored -> assertThat(stored.getStatus()).isEqualTo(ClientCertificateRequestStatus.ISSUED));
        }

        @Test
        void should_leave_the_current_certificate_unchanged_without_its_end_date() {
            var response = rootTarget("certificates").request().post(Entity.json(aCertificate()));

            assertThat(response.getStatus()).isEqualTo(CREATED_201);
            verify(clientCertificateDomainService).create(eq(APPLICATION_ID), any(), isNull());
        }

        @Test
        void should_return_404_for_an_application_of_another_environment() {
            applicationCrudService.initWith(List.of(anApplication("another-env")));

            var response = rootTarget("certificates").request().post(Entity.json(aCertificate().currentCertificateEndsAt(GRACE_END)));

            assertThat(response.getStatus()).isEqualTo(NOT_FOUND_404);
            verifyNoInteractions(clientCertificateDomainService);
        }

        @Test
        void should_refuse_a_certificate_on_an_archived_application() {
            applicationCrudService.initWith(
                List.of(
                    BaseApplicationEntity.builder().id(APPLICATION_ID).name("Payments").environmentId(ENV_ID).status("ARCHIVED").build()
                )
            );

            var response = rootTarget("certificates").request().post(Entity.json(aCertificate()));

            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
            verifyNoInteractions(clientCertificateDomainService);
        }

        @Test
        void should_refuse_a_certificate_on_an_application_managed_by_kubernetes() {
            applicationCrudService.initWith(
                List.of(
                    BaseApplicationEntity.builder()
                        .id(APPLICATION_ID)
                        .name("Payments")
                        .environmentId(ENV_ID)
                        .status("ACTIVE")
                        .origin(Origin.KUBERNETES)
                        .build()
                )
            );

            var response = rootTarget("certificates").request().post(Entity.json(aCertificate()));

            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
            verifyNoInteractions(clientCertificateDomainService);
        }

        @Test
        void should_refuse_the_environment_permission_granted_on_another_environment() {
            grantOnly(RolePermission.ENVIRONMENT_CLIENT_CERTIFICATE, RolePermissionAction.CREATE, "another-env");

            assertThat(rootTarget("certificates").request().post(Entity.json(aCertificate())).getStatus()).isEqualTo(FORBIDDEN_403);
            verifyNoInteractions(clientCertificateDomainService);
        }

        @Test
        void should_return_400_when_the_end_date_of_the_current_certificate_is_refused() {
            when(clientCertificateDomainService.create(eq(APPLICATION_ID), any(), any())).thenThrow(
                InvalidGracePeriodException.inThePast(APPLICATION_ID)
            );

            var response = rootTarget("certificates").request().post(Entity.json(aCertificate().currentCertificateEndsAt(GRACE_END)));

            assertThat(response.getStatus()).isEqualTo(BAD_REQUEST_400);
            assertThat(response.readEntity(String.class)).contains("The end date of the current certificate must not be in the past.");
        }

        @Test
        void should_refuse_a_certificate_without_a_name() {
            var response = rootTarget("certificates")
                .request()
                .post(Entity.json(new CreateApplicationCertificate().certificate(CERTIFICATE_PEM)));

            assertThat(response.getStatus()).isEqualTo(BAD_REQUEST_400);
            verifyNoInteractions(clientCertificateDomainService);
        }

        @Test
        void should_let_a_signing_service_with_the_environment_permission_only_add_a_certificate() {
            grantOnly(RolePermission.ENVIRONMENT_CLIENT_CERTIFICATE, RolePermissionAction.CREATE, ENV_ID);

            assertThat(rootTarget("certificates").request().post(Entity.json(aCertificate())).getStatus()).isEqualTo(CREATED_201);
        }

        @Test
        void should_let_an_application_member_with_the_definition_permission_only_add_a_certificate() {
            grantOnly(RolePermission.APPLICATION_DEFINITION, RolePermissionAction.CREATE, APPLICATION_ID);

            assertThat(rootTarget("certificates").request().post(Entity.json(aCertificate())).getStatus()).isEqualTo(CREATED_201);
        }

        @Test
        void should_refuse_a_certificate_from_a_role_that_can_only_read_csrs() {
            grantOnly(RolePermission.ENVIRONMENT_CLIENT_CERTIFICATE, RolePermissionAction.READ, ENV_ID);

            assertThat(rootTarget("certificates").request().post(Entity.json(aCertificate())).getStatus()).isEqualTo(FORBIDDEN_403);
            verifyNoInteractions(clientCertificateDomainService);
        }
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

    private static CreateApplicationCertificate aCertificate() {
        return new CreateApplicationCertificate().name("Issued by the signing service").certificate(CERTIFICATE_PEM);
    }

    private static BaseApplicationEntity anApplication(String environmentId) {
        return BaseApplicationEntity.builder().id(APPLICATION_ID).name("Payments").environmentId(environmentId).status("ACTIVE").build();
    }

    private static ClientCertificateRequest aRequest(String csr, ClientCertificateRequestStatus status) {
        return new ClientCertificateRequest(
            REQUEST_ID,
            APPLICATION_ID,
            ENV_ID,
            new CertificateSigningRequest(csr),
            status,
            "addb3147-47c7-4d84-992d-6cd7d6b7e9f0",
            SUBMITTED_AT,
            null
        );
    }
}
