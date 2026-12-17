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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import inmemory.ApplicationCrudServiceInMemory;
import inmemory.ClientCertificateCrudServiceInMemory;
import inmemory.ClientCertificateRequestCrudServiceInMemory;
import inmemory.TriggerNotificationDomainServiceInMemory;
import io.gravitee.apim.core.application_certificate.domain_service.ClientCertificateDomainService;
import io.gravitee.apim.core.application_certificate.domain_service.ClientCertificateValidationDomainService;
import io.gravitee.apim.core.application_certificate.domain_service.ClientCertificateValidationDomainService.CertificateInfo;
import io.gravitee.apim.core.application_certificate.domain_service.MtlsSubscriptionSyncDomainService;
import io.gravitee.apim.core.application_certificate.exception.ClientCertificateNotAllowedException;
import io.gravitee.apim.core.application_certificate.model.CertificateSigningRequest;
import io.gravitee.apim.core.application_certificate.model.ClientCertificate;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateRequest;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateRequestStatus;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus;
import io.gravitee.apim.core.notification.model.hook.ApplicationHookContext;
import io.gravitee.apim.core.notification.model.hook.CertificateUploadedApplicationHookContext;
import io.gravitee.definition.model.Origin;
import io.gravitee.rest.api.model.BaseApplicationEntity;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.ApplicationNotFoundException;
import io.gravitee.rest.api.service.exceptions.ClientCertificateAlreadyUsedException;
import io.gravitee.rest.api.service.exceptions.ClientCertificateEmptyException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class CreateClientCertificateUseCaseTest {

    private static final String APP_ID = "c3b7f1e2-5a0d-4d8e-9f61-2b7e4a9c0d13";
    private static final String CSR_PEM = "-----BEGIN CERTIFICATE REQUEST-----\nMIIB\n-----END CERTIFICATE REQUEST-----\n";
    private static final Date SUBMITTED_AT = new Date(1764670530000L);
    private static final String ENVIRONMENT_ID = "DEFAULT";

    @Mock
    private ClientCertificateDomainService clientCertificateDomainService;

    @Mock
    private ClientCertificateValidationDomainService clientCertificateValidationDomainService;

    private final ClientCertificateRequestCrudServiceInMemory clientCertificateRequestCrudService =
        new ClientCertificateRequestCrudServiceInMemory();

    @Mock
    private MtlsSubscriptionSyncDomainService mtlsSubscriptionSyncDomainService;

    private final ClientCertificateCrudServiceInMemory clientCertificateCrudService = new ClientCertificateCrudServiceInMemory();

    private final ApplicationCrudServiceInMemory applicationCrudService = new ApplicationCrudServiceInMemory();

    private final TriggerNotificationDomainServiceInMemory triggerNotificationDomainService =
        new TriggerNotificationDomainServiceInMemory();

    private CreateClientCertificateUseCase createClientCertificateUseCase;

    @BeforeEach
    void setUp() {
        GraviteeContext.setCurrentEnvironment(ENVIRONMENT_ID);
        GraviteeContext.setCurrentOrganization("DEFAULT");
        applicationCrudService.initWith(List.of(anApplication(APP_ID, ENVIRONMENT_ID)));
        triggerNotificationDomainService.reset();
        createClientCertificateUseCase = new CreateClientCertificateUseCase(
            clientCertificateDomainService,
            clientCertificateValidationDomainService,
            clientCertificateRequestCrudService,
            applicationCrudService,
            clientCertificateCrudService,
            mtlsSubscriptionSyncDomainService,
            triggerNotificationDomainService
        );
    }

    @AfterEach
    void tearDown() {
        clientCertificateRequestCrudService.reset();
        applicationCrudService.reset();
        clientCertificateCrudService.reset();
        GraviteeContext.cleanContext();
    }

    @Test
    void should_create_client_certificate() {
        var expiration = Date.from(Instant.now().plus(365, ChronoUnit.DAYS));
        givenAValidCertificate(expiration);
        when(clientCertificateDomainService.create(eq(APP_ID), any(ClientCertificate.class), isNull())).thenReturn(created(expiration));

        var result = createClientCertificateUseCase.execute(
            new CreateClientCertificateUseCase.Input(
                APP_ID,
                new ClientCertificate("Test Certificate", "pem-content", new Date(), Date.from(Instant.now().plus(1, ChronoUnit.DAYS)))
            )
        );

        assertThat(result.clientCertificate()).isNotNull();
        assertThat(result.clientCertificate().id()).isEqualTo("generated-id");
        assertThat(result.clientCertificate().applicationId()).isEqualTo(APP_ID);
        assertThat(result.clientCertificate().name()).isEqualTo("Test Certificate");
        assertThat(result.clientCertificate().fingerprint()).isEqualTo("sha256-fingerprint");
        assertThat(result.clientCertificate().subject()).isEqualTo("CN=unit-tests");
        assertThat(result.clientCertificate().issuer()).isEqualTo("CN=unit-tests-issuer");
        assertThat(result.clientCertificate().certificateExpiration()).isEqualTo(expiration);
        verify(clientCertificateDomainService).create(eq(APP_ID), any(ClientCertificate.class), isNull());
        assertThat(triggerNotificationDomainService.getApplicationNotifications())
            .singleElement()
            .extracting(notification -> notification.context())
            .isEqualTo(new CertificateUploadedApplicationHookContext(APP_ID, "generated-id"));
    }

    @Test
    void should_return_the_certificate_when_notification_fails() {
        var expiration = Date.from(Instant.now().plus(365, ChronoUnit.DAYS));
        givenAValidCertificate(expiration);
        when(clientCertificateDomainService.create(eq(APP_ID), any(ClientCertificate.class), isNull())).thenReturn(created(expiration));
        var failingNotifications = new TriggerNotificationDomainServiceInMemory() {
            @Override
            public void triggerApplicationNotification(String organizationId, String environmentId, ApplicationHookContext context) {
                throw new RuntimeException("notification failed");
            }
        };
        var useCase = new CreateClientCertificateUseCase(
            clientCertificateDomainService,
            clientCertificateValidationDomainService,
            clientCertificateRequestCrudService,
            applicationCrudService,
            clientCertificateCrudService,
            mtlsSubscriptionSyncDomainService,
            failingNotifications
        );

        var result = useCase.execute(
            new CreateClientCertificateUseCase.Input(
                APP_ID,
                new ClientCertificate("Test Certificate", "pem-content", new Date(), Date.from(Instant.now().plus(1, ChronoUnit.DAYS)))
            )
        );

        assertThat(result.clientCertificate().id()).isEqualTo("generated-id");
    }

    @Test
    void should_pass_the_end_date_of_the_current_certificate() {
        var expiration = Date.from(Instant.now().plus(365, ChronoUnit.DAYS));
        var currentCertificateEndsAt = Date.from(Instant.now().plus(30, ChronoUnit.DAYS));
        givenAValidCertificate(expiration);
        when(clientCertificateDomainService.create(eq(APP_ID), any(ClientCertificate.class), eq(currentCertificateEndsAt))).thenReturn(
            created(expiration)
        );

        var result = createClientCertificateUseCase.execute(
            new CreateClientCertificateUseCase.Input(
                APP_ID,
                new ClientCertificate("Test Certificate", "pem-content", null, null),
                currentCertificateEndsAt,
                false
            )
        );

        assertThat(result.clientCertificate().id()).isEqualTo("generated-id");
        verify(clientCertificateDomainService).create(eq(APP_ID), any(ClientCertificate.class), eq(currentCertificateEndsAt));
    }

    @Test
    void should_throw_when_certificate_is_invalid() {
        when(clientCertificateValidationDomainService.validateForCreation(any(ClientCertificate.class), any())).thenThrow(
            new ClientCertificateEmptyException()
        );
        clientCertificateRequestCrudService.initWith(List.of(request(ClientCertificateRequestStatus.PENDING, null)));

        assertThatThrownBy(() ->
            createClientCertificateUseCase.execute(
                new CreateClientCertificateUseCase.Input(APP_ID, new ClientCertificate("Bad Cert", "not-a-pem", null, null))
            )
        ).isInstanceOf(ClientCertificateEmptyException.class);
        assertThat(clientCertificateRequestCrudService.storage())
            .singleElement()
            .satisfies(stored -> assertThat(stored.getStatus()).isEqualTo(ClientCertificateRequestStatus.PENDING));
        assertThat(triggerNotificationDomainService.getApplicationNotifications()).isEmpty();
    }

    @Nested
    class Application {

        @Test
        void should_refuse_an_application_of_another_environment() {
            applicationCrudService.initWith(List.of(anApplication(APP_ID, "OTHER")));
            clientCertificateRequestCrudService.initWith(List.of(request(ClientCertificateRequestStatus.PENDING, null)));

            assertThatThrownBy(() ->
                createClientCertificateUseCase.execute(
                    new CreateClientCertificateUseCase.Input(
                        APP_ID,
                        new ClientCertificate("Cross env", "pem-content", null, null),
                        Date.from(Instant.now().plus(30, ChronoUnit.DAYS)),
                        false
                    )
                )
            ).isInstanceOf(ApplicationNotFoundException.class);
            verifyNoInteractions(clientCertificateDomainService, clientCertificateValidationDomainService);
            assertThat(clientCertificateRequestCrudService.storage())
                .singleElement()
                .satisfies(stored -> assertThat(stored.getStatus()).isEqualTo(ClientCertificateRequestStatus.PENDING));
        }

        @Test
        void should_refuse_an_archived_application() {
            applicationCrudService.initWith(
                List.of(
                    BaseApplicationEntity.builder().id(APP_ID).name("Signed app").environmentId(ENVIRONMENT_ID).status("ARCHIVED").build()
                )
            );

            assertThatThrownBy(() ->
                createClientCertificateUseCase.execute(
                    new CreateClientCertificateUseCase.Input(APP_ID, new ClientCertificate("Archived", "pem-content", null, null))
                )
            )
                .isInstanceOf(ClientCertificateNotAllowedException.class)
                .hasMessage("Application " + APP_ID + " is archived: a certificate cannot be added to it.");
            verifyNoInteractions(clientCertificateDomainService, clientCertificateValidationDomainService);
        }

        @Test
        void should_refuse_an_application_without_a_current_environment() {
            GraviteeContext.setCurrentEnvironment(null);

            assertThatThrownBy(() ->
                createClientCertificateUseCase.execute(
                    new CreateClientCertificateUseCase.Input(APP_ID, new ClientCertificate("No env", "pem-content", null, null))
                )
            ).isInstanceOf(ApplicationNotFoundException.class);
            verifyNoInteractions(clientCertificateDomainService, clientCertificateValidationDomainService);
        }

        @Test
        void should_refuse_an_application_managed_by_kubernetes_when_asked_to() {
            givenAnApplicationManagedByKubernetes();

            assertThatThrownBy(() ->
                createClientCertificateUseCase.execute(
                    new CreateClientCertificateUseCase.Input(APP_ID, new ClientCertificate("GKO", "pem-content", null, null), null, true)
                )
            )
                .isInstanceOf(ClientCertificateNotAllowedException.class)
                .hasMessage("Application " + APP_ID + " is managed by Kubernetes: a certificate cannot be added to it.");
            verifyNoInteractions(clientCertificateDomainService, clientCertificateValidationDomainService);
        }

        @Test
        void should_accept_an_application_managed_by_kubernetes_by_default() {
            var expiration = Date.from(Instant.now().plus(365, ChronoUnit.DAYS));
            givenAnApplicationManagedByKubernetes();
            givenAValidCertificate(expiration);
            when(clientCertificateDomainService.create(eq(APP_ID), any(), isNull())).thenReturn(created(expiration));

            var result = createClientCertificateUseCase.execute(
                new CreateClientCertificateUseCase.Input(APP_ID, new ClientCertificate("GKO", "pem-content", null, null))
            );

            assertThat(result.clientCertificate().id()).isEqualTo("generated-id");
        }

        private void givenAnApplicationManagedByKubernetes() {
            applicationCrudService.initWith(
                List.of(
                    BaseApplicationEntity.builder()
                        .id(APP_ID)
                        .name("Signed app")
                        .environmentId(ENVIRONMENT_ID)
                        .status("ACTIVE")
                        .origin(Origin.KUBERNETES)
                        .build()
                )
            );
        }

        @Test
        void should_refuse_an_unknown_application() {
            applicationCrudService.reset();

            assertThatThrownBy(() ->
                createClientCertificateUseCase.execute(
                    new CreateClientCertificateUseCase.Input(APP_ID, new ClientCertificate("Unknown", "pem-content", null, null))
                )
            ).isInstanceOf(ApplicationNotFoundException.class);
            verifyNoInteractions(clientCertificateDomainService, clientCertificateValidationDomainService);
        }
    }

    @Nested
    class PendingRequest {

        @BeforeEach
        void setUp() {
            var expiration = Date.from(Instant.now().plus(365, ChronoUnit.DAYS));
            givenAValidCertificate(expiration);
            lenient()
                .when(clientCertificateDomainService.create(eq(APP_ID), any(ClientCertificate.class), any()))
                .thenReturn(created(expiration));
        }

        @Test
        void should_mark_the_pending_request_issued() {
            clientCertificateRequestCrudService.initWith(List.of(request(ClientCertificateRequestStatus.PENDING, null)));

            createClientCertificateUseCase.execute(
                new CreateClientCertificateUseCase.Input(APP_ID, new ClientCertificate("Issued", "pem-content", null, null))
            );

            assertThat(clientCertificateRequestCrudService.storage())
                .singleElement()
                .satisfies(stored -> {
                    assertThat(stored.getStatus()).isEqualTo(ClientCertificateRequestStatus.ISSUED);
                    assertThat(stored.getUpdatedAt()).isNotNull();
                    assertThat(stored.getCsr().pem()).isEqualTo(CSR_PEM);
                });
        }

        @Test
        void should_leave_an_issued_request_unchanged() {
            var issuedAt = new Date(1764670600000L);
            var issued = request(ClientCertificateRequestStatus.ISSUED, issuedAt);
            clientCertificateRequestCrudService.initWith(List.of(issued));

            createClientCertificateUseCase.execute(
                new CreateClientCertificateUseCase.Input(APP_ID, new ClientCertificate("Second", "pem-content", null, null))
            );

            assertThat(clientCertificateRequestCrudService.storage())
                .singleElement()
                .satisfies(stored -> {
                    assertThat(stored.getStatus()).isEqualTo(ClientCertificateRequestStatus.ISSUED);
                    assertThat(stored.getUpdatedAt()).isEqualTo(issuedAt);
                });
        }

        @Test
        void should_create_the_certificate_when_the_application_has_no_request() {
            var result = createClientCertificateUseCase.execute(
                new CreateClientCertificateUseCase.Input(APP_ID, new ClientCertificate("No request", "pem-content", null, null))
            );

            assertThat(result.clientCertificate().id()).isEqualTo("generated-id");
            assertThat(clientCertificateRequestCrudService.storage()).isEmpty();
        }

        @Test
        void should_leave_the_request_of_another_application_pending() {
            var other = new ClientCertificateRequest(
                "9a1f0c55-3e2b-4d7a-8c6f-1b2a3c4d5e6f",
                "7d2c9e41-0b6a-4f3e-a5d8-6c1b0e9f2a74",
                "DEFAULT",
                new CertificateSigningRequest(CSR_PEM),
                ClientCertificateRequestStatus.PENDING,
                "addb3147-47c7-4d84-992d-6cd7d6b7e9f0",
                SUBMITTED_AT,
                null
            );
            clientCertificateRequestCrudService.initWith(List.of(other));

            createClientCertificateUseCase.execute(
                new CreateClientCertificateUseCase.Input(APP_ID, new ClientCertificate("Issued", "pem-content", null, null))
            );

            assertThat(clientCertificateRequestCrudService.storage())
                .singleElement()
                .satisfies(stored -> assertThat(stored.getStatus()).isEqualTo(ClientCertificateRequestStatus.PENDING));
        }
    }

    /** The certificate is stored, then the subscription sync or the update of the request fails. */
    @Nested
    class PostedAgainAfterAFailure {

        private final CreateClientCertificateUseCase.Input input = new CreateClientCertificateUseCase.Input(
            APP_ID,
            new ClientCertificate("Issued", "pem-content", null, null),
            Date.from(Instant.now().plus(30, ChronoUnit.DAYS)),
            true
        );

        @BeforeEach
        void setUp() {
            lenient()
                .when(clientCertificateValidationDomainService.validateForCreation(any(), any()))
                .thenThrow(new ClientCertificateAlreadyUsedException("sha256-fingerprint"));
            lenient()
                .when(clientCertificateValidationDomainService.validate("pem-content"))
                .thenReturn(new CertificateInfo(new Date(), "CN=unit-tests", "CN=unit-tests-issuer", "sha256-fingerprint"));
            clientCertificateRequestCrudService.initWith(List.of(request(ClientCertificateRequestStatus.PENDING, null)));
        }

        @Test
        void should_sync_subscriptions_issue_the_request_and_return_the_stored_certificate() {
            var stored = created(new Date());
            clientCertificateCrudService.initWith(List.of(stored));

            var result = createClientCertificateUseCase.execute(input);

            assertThat(result.clientCertificate()).isEqualTo(stored);
            assertThat(clientCertificateCrudService.storage()).containsExactly(stored);
            verify(mtlsSubscriptionSyncDomainService).updateActiveMTLSSubscriptions(APP_ID);
            verifyNoInteractions(clientCertificateDomainService);
            assertRequestStatus(ClientCertificateRequestStatus.ISSUED);
        }

        @Test
        void should_keep_the_request_pending_while_the_sync_still_fails() {
            clientCertificateCrudService.initWith(List.of(created(new Date())));
            doThrow(new RuntimeException("sync error")).when(mtlsSubscriptionSyncDomainService).updateActiveMTLSSubscriptions(APP_ID);

            assertThatThrownBy(() -> createClientCertificateUseCase.execute(input)).hasMessage("sync error");

            assertRequestStatus(ClientCertificateRequestStatus.PENDING);
        }

        @Test
        void should_complete_after_the_request_update_failed() {
            var expiration = Date.from(Instant.now().plus(365, ChronoUnit.DAYS));
            var requests = new ClientCertificateRequestCrudServiceInMemory() {
                private boolean failing = true;

                @Override
                public ClientCertificateRequest update(ClientCertificateRequest toUpdate) {
                    if (failing) {
                        failing = false;
                        // The fake hands out its stored instance, already marked: a failed update leaves the row PENDING.
                        initWith(List.of(request(ClientCertificateRequestStatus.PENDING, null)));
                        throw new RuntimeException("request update error");
                    }
                    return super.update(toUpdate);
                }
            };
            requests.initWith(List.of(request(ClientCertificateRequestStatus.PENDING, null)));
            var useCase = new CreateClientCertificateUseCase(
                clientCertificateDomainService,
                clientCertificateValidationDomainService,
                requests,
                applicationCrudService,
                clientCertificateCrudService,
                mtlsSubscriptionSyncDomainService,
                triggerNotificationDomainService
            );
            doReturn(new CertificateInfo(expiration, "CN=unit-tests", "CN=unit-tests-issuer", "sha256-fingerprint"))
                .doThrow(new ClientCertificateAlreadyUsedException("sha256-fingerprint"))
                .when(clientCertificateValidationDomainService)
                .validateForCreation(any(), any());
            when(clientCertificateDomainService.create(eq(APP_ID), any(), any())).thenAnswer(invocation ->
                clientCertificateCrudService.create(APP_ID, invocation.getArgument(1))
            );

            assertThatThrownBy(() -> useCase.execute(input)).hasMessage("request update error");
            var result = useCase.execute(input);

            assertThat(clientCertificateCrudService.storage()).containsExactly(result.clientCertificate());
            assertThat(requests.storage())
                .singleElement()
                .satisfies(stored -> assertThat(stored.getStatus()).isEqualTo(ClientCertificateRequestStatus.ISSUED));
            assertThat(triggerNotificationDomainService.getApplicationNotifications()).hasSize(1);
        }

        @Test
        void should_refuse_the_certificate_again_once_the_request_is_issued() {
            clientCertificateCrudService.initWith(List.of(created(new Date())));
            clientCertificateRequestCrudService.initWith(List.of(request(ClientCertificateRequestStatus.ISSUED, new Date())));

            assertRefused();
        }

        @Test
        void should_refuse_a_certificate_stored_before_the_request_was_submitted() {
            var c = created(new Date());
            clientCertificateCrudService.initWith(
                List.of(
                    new ClientCertificate(
                        c.id(),
                        c.crossId(),
                        c.applicationId(),
                        c.name(),
                        c.startsAt(),
                        c.endsAt(),
                        Date.from(SUBMITTED_AT.toInstant().minusSeconds(1)),
                        c.updatedAt(),
                        c.certificate(),
                        c.certificateExpiration(),
                        c.subject(),
                        c.issuer(),
                        c.fingerprint(),
                        c.environmentId(),
                        c.status()
                    )
                )
            );

            assertRefused();
            assertRequestStatus(ClientCertificateRequestStatus.PENDING);
        }

        @Test
        void should_refuse_a_certificate_used_by_another_application() {
            assertRefused();
            assertRequestStatus(ClientCertificateRequestStatus.PENDING);
        }

        private void assertRefused() {
            assertThatThrownBy(() -> createClientCertificateUseCase.execute(input)).isInstanceOf(
                ClientCertificateAlreadyUsedException.class
            );
            verify(mtlsSubscriptionSyncDomainService, never()).updateActiveMTLSSubscriptions(any());
        }

        private void assertRequestStatus(ClientCertificateRequestStatus status) {
            assertThat(clientCertificateRequestCrudService.storage())
                .singleElement()
                .satisfies(stored -> assertThat(stored.getStatus()).isEqualTo(status));
        }
    }

    private static BaseApplicationEntity anApplication(String id, String environmentId) {
        return BaseApplicationEntity.builder().id(id).name("Signed app").environmentId(environmentId).status("ACTIVE").build();
    }

    private void givenAValidCertificate(Date expiration) {
        lenient()
            .when(clientCertificateValidationDomainService.validateForCreation(any(ClientCertificate.class), any()))
            .thenReturn(new CertificateInfo(expiration, "CN=unit-tests", "CN=unit-tests-issuer", "sha256-fingerprint"));
    }

    private static ClientCertificate created(Date expiration) {
        return new ClientCertificate(
            "generated-id",
            "cross-id",
            APP_ID,
            "Test Certificate",
            new Date(),
            Date.from(Instant.now().plus(1, ChronoUnit.DAYS)),
            new Date(),
            new Date(),
            "pem-content",
            expiration,
            "CN=unit-tests",
            "CN=unit-tests-issuer",
            "sha256-fingerprint",
            "env-id",
            ClientCertificateStatus.ACTIVE
        );
    }

    private static ClientCertificateRequest request(ClientCertificateRequestStatus status, Date updatedAt) {
        return new ClientCertificateRequest(
            "0b44df92-f7c2-4c26-968c-b5d9a97dffe4",
            APP_ID,
            "DEFAULT",
            new CertificateSigningRequest(CSR_PEM),
            status,
            "addb3147-47c7-4d84-992d-6cd7d6b7e9f0",
            SUBMITTED_AT,
            updatedAt
        );
    }
}
