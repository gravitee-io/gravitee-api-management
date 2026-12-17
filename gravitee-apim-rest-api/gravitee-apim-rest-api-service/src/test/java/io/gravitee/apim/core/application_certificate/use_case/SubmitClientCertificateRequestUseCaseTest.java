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

import static fixtures.core.model.CertificateSigningRequestFixtures.aCertificate;
import static fixtures.core.model.CertificateSigningRequestFixtures.aCsrLongerThan4000Characters;
import static fixtures.core.model.CertificateSigningRequestFixtures.aPrivateKey;
import static fixtures.core.model.CertificateSigningRequestFixtures.anEcCsr;
import static fixtures.core.model.CertificateSigningRequestFixtures.anRsaCsr;
import static fixtures.core.model.CertificateSigningRequestFixtures.base64Der;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import inmemory.ApplicationCrudServiceInMemory;
import inmemory.ClientCertificateRequestCrudServiceInMemory;
import inmemory.ParametersQueryServiceInMemory;
import inmemory.TriggerNotificationDomainServiceInMemory;
import io.gravitee.apim.core.application_certificate.exception.ClientCertificateRequestNotAllowedException;
import io.gravitee.apim.core.application_certificate.exception.InvalidCertificateSigningRequestException;
import io.gravitee.apim.core.application_certificate.model.CertificateSigningRequest;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateRequest;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateRequestStatus;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.notification.model.hook.ApplicationHookContext;
import io.gravitee.apim.core.notification.model.hook.CsrUploadedApplicationHookContext;
import io.gravitee.apim.core.parameters.domain_service.ParameterGuards;
import io.gravitee.apim.infra.domain_service.application_certificates.CertificateSigningRequestValidationDomainServiceImpl;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.definition.model.Origin;
import io.gravitee.repository.management.model.Parameter;
import io.gravitee.repository.management.model.ParameterReferenceType;
import io.gravitee.rest.api.model.BaseApplicationEntity;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.service.common.UuidString;
import io.gravitee.rest.api.service.exceptions.ApplicationNotFoundException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class SubmitClientCertificateRequestUseCaseTest {

    private static final String ORGANIZATION_ID = "DEFAULT";
    private static final String ENVIRONMENT_ID = "DEFAULT";
    private static final String APPLICATION_ID = "5f0e6b55-8a7b-4f5e-9d39-0c2d2f8b6a11";
    private static final String USER_ID = "addb3147-47c7-4d84-992d-6cd7d6b7e9f0";
    private static final Instant NOW = Instant.parse("2026-12-02T10:15:30Z");
    private static final AuditInfo AUDIT_INFO = AuditInfo.builder()
        .organizationId(ORGANIZATION_ID)
        .environmentId(ENVIRONMENT_ID)
        .actor(AuditActor.builder().userId(USER_ID).build())
        .build();

    private final ParametersQueryServiceInMemory parametersQueryService = new ParametersQueryServiceInMemory();
    private final ApplicationCrudServiceInMemory applicationCrudService = new ApplicationCrudServiceInMemory();
    private final ClientCertificateRequestCrudServiceInMemory clientCertificateRequestCrudService =
        new ClientCertificateRequestCrudServiceInMemory();
    private final TriggerNotificationDomainServiceInMemory triggerNotificationDomainService =
        new TriggerNotificationDomainServiceInMemory();

    private final SubmitClientCertificateRequestUseCase cut = new SubmitClientCertificateRequestUseCase(
        new ParameterGuards(parametersQueryService),
        applicationCrudService,
        new CertificateSigningRequestValidationDomainServiceImpl(),
        clientCertificateRequestCrudService,
        triggerNotificationDomainService
    );

    @BeforeEach
    void setUp() {
        TimeProvider.overrideClock(Clock.fixed(NOW, ZoneOffset.UTC));
        UuidString.overrideGenerator(seed -> "request-id");
        enableCsrUpload(true);
        applicationCrudService.initWith(List.of(anApplication(Origin.MANAGEMENT)));
        triggerNotificationDomainService.reset();
    }

    @AfterEach
    void tearDown() {
        TimeProvider.overrideClock(Clock.systemDefaultZone());
        UuidString.reset();
    }

    @Nested
    class Stored {

        @Test
        void should_store_a_pending_request_and_return_it() {
            var csr = anRsaCsr();

            var output = cut.execute(new SubmitClientCertificateRequestUseCase.Input(APPLICATION_ID, csr, AUDIT_INFO));

            var expected = new ClientCertificateRequest(
                "request-id",
                APPLICATION_ID,
                ENVIRONMENT_ID,
                new CertificateSigningRequest(csr),
                ClientCertificateRequestStatus.PENDING,
                USER_ID,
                Date.from(NOW),
                null
            );
            assertThat(output.clientCertificateRequest()).isEqualTo(expected);
            assertThat(clientCertificateRequestCrudService.storage()).containsExactly(expected);
            assertThat(triggerNotificationDomainService.getApplicationNotifications())
                .singleElement()
                .extracting(notification -> notification.context())
                .isEqualTo(new CsrUploadedApplicationHookContext(APPLICATION_ID, "request-id"));
        }

        @Test
        void should_keep_the_stored_request_when_notification_fails() {
            var failingNotifications = new TriggerNotificationDomainServiceInMemory() {
                @Override
                public void triggerApplicationNotification(String organizationId, String environmentId, ApplicationHookContext context) {
                    throw new RuntimeException("notification failed");
                }
            };
            var useCase = new SubmitClientCertificateRequestUseCase(
                new ParameterGuards(parametersQueryService),
                applicationCrudService,
                new CertificateSigningRequestValidationDomainServiceImpl(),
                clientCertificateRequestCrudService,
                failingNotifications
            );

            var output = useCase.execute(new SubmitClientCertificateRequestUseCase.Input(APPLICATION_ID, anRsaCsr(), AUDIT_INFO));

            assertThat(output.clientCertificateRequest().getId()).isEqualTo("request-id");
            assertThat(clientCertificateRequestCrudService.storage()).hasSize(1);
        }

        @Test
        void should_keep_a_csr_longer_than_4000_characters_unchanged() {
            var csr = aCsrLongerThan4000Characters();
            assertThat(csr.length()).isGreaterThan(4000);

            var output = cut.execute(new SubmitClientCertificateRequestUseCase.Input(APPLICATION_ID, csr, AUDIT_INFO));

            assertThat(output.clientCertificateRequest().getCsr().pem()).isEqualTo(csr);
            assertThat(clientCertificateRequestCrudService.storage())
                .extracting(stored -> stored.getCsr().pem())
                .containsExactly(csr);
        }

        @Test
        void should_store_a_der_request_as_pem() {
            var pem = anRsaCsr();

            var output = cut.execute(new SubmitClientCertificateRequestUseCase.Input(APPLICATION_ID, base64Der(pem), AUDIT_INFO));

            assertThat(output.clientCertificateRequest().getCsr().pem()).isEqualTo(pem.replace("\r\n", "\n"));
            assertThat(clientCertificateRequestCrudService.storage())
                .extracting(stored -> stored.getCsr().pem())
                .containsExactly(pem.replace("\r\n", "\n"));
        }

        @Test
        void should_replace_the_previous_request_of_the_application() {
            clientCertificateRequestCrudService.initWith(List.of(aPreviousRequest()));
            var csr = anEcCsr();

            var output = cut.execute(new SubmitClientCertificateRequestUseCase.Input(APPLICATION_ID, csr, AUDIT_INFO));

            assertThat(output.clientCertificateRequest().getCsr().pem()).isEqualTo(csr);
            assertThat(clientCertificateRequestCrudService.storage())
                .singleElement()
                .satisfies(stored -> {
                    assertThat(stored.getId()).isEqualTo("request-id");
                    assertThat(stored.getCsr().pem()).isEqualTo(csr);
                    assertThat(stored.getStatus()).isEqualTo(ClientCertificateRequestStatus.PENDING);
                });
        }

        @Test
        void should_keep_the_requests_of_other_applications() {
            var other = aRequest("other-request", "other-application");
            clientCertificateRequestCrudService.initWith(List.of(other));

            cut.execute(new SubmitClientCertificateRequestUseCase.Input(APPLICATION_ID, anRsaCsr(), AUDIT_INFO));

            assertThat(clientCertificateRequestCrudService.storage()).hasSize(2).contains(other);
        }
    }

    @Nested
    class Refused {

        @Test
        void should_refuse_when_csr_upload_is_disabled_and_keep_the_previous_request() {
            enableCsrUpload(false);
            clientCertificateRequestCrudService.initWith(List.of(aPreviousRequest()));

            assertThatThrownBy(() -> cut.execute(new SubmitClientCertificateRequestUseCase.Input(APPLICATION_ID, anRsaCsr(), AUDIT_INFO)))
                .isInstanceOf(ClientCertificateRequestNotAllowedException.class)
                .hasMessage("Certificate signing requests are not enabled on this environment.");
            assertThat(clientCertificateRequestCrudService.storage()).containsExactly(aPreviousRequest());
        }

        @Test
        void should_refuse_an_application_managed_by_kubernetes() {
            applicationCrudService.initWith(List.of(anApplication(Origin.KUBERNETES)));
            clientCertificateRequestCrudService.initWith(List.of(aPreviousRequest()));

            assertThatThrownBy(() -> cut.execute(new SubmitClientCertificateRequestUseCase.Input(APPLICATION_ID, anRsaCsr(), AUDIT_INFO)))
                .isInstanceOf(ClientCertificateRequestNotAllowedException.class)
                .hasMessageContaining("managed by Kubernetes");
            assertThat(clientCertificateRequestCrudService.storage()).containsExactly(aPreviousRequest());
        }

        @Test
        void should_refuse_an_archived_application_and_keep_the_previous_request() {
            applicationCrudService.initWith(List.of(anApplication(Origin.MANAGEMENT, "ARCHIVED")));
            clientCertificateRequestCrudService.initWith(List.of(aPreviousRequest()));

            assertThatThrownBy(() -> cut.execute(new SubmitClientCertificateRequestUseCase.Input(APPLICATION_ID, anRsaCsr(), AUDIT_INFO)))
                .isInstanceOf(ClientCertificateRequestNotAllowedException.class)
                .hasMessage("Application " + APPLICATION_ID + " is archived: a certificate signing request cannot be submitted on it.");
            assertThat(clientCertificateRequestCrudService.storage()).containsExactly(aPreviousRequest());
        }

        @Test
        void should_refuse_an_unknown_application() {
            assertThatThrownBy(() ->
                cut.execute(new SubmitClientCertificateRequestUseCase.Input("unknown", anRsaCsr(), AUDIT_INFO))
            ).isInstanceOf(ApplicationNotFoundException.class);
            assertThat(clientCertificateRequestCrudService.storage()).isEmpty();
        }

        @Test
        void should_refuse_a_certificate_and_keep_the_previous_request() {
            clientCertificateRequestCrudService.initWith(List.of(aPreviousRequest()));

            assertThatThrownBy(() ->
                cut.execute(new SubmitClientCertificateRequestUseCase.Input(APPLICATION_ID, aCertificate(), AUDIT_INFO))
            ).isInstanceOf(InvalidCertificateSigningRequestException.class);
            assertThat(clientCertificateRequestCrudService.storage()).containsExactly(aPreviousRequest());
            assertThat(triggerNotificationDomainService.getApplicationNotifications()).isEmpty();
        }

        @Test
        void should_refuse_a_der_certificate_and_keep_the_previous_request() {
            clientCertificateRequestCrudService.initWith(List.of(aPreviousRequest()));

            assertThatThrownBy(() ->
                cut.execute(new SubmitClientCertificateRequestUseCase.Input(APPLICATION_ID, base64Der(aCertificate()), AUDIT_INFO))
            ).isInstanceOf(InvalidCertificateSigningRequestException.class);
            assertThat(clientCertificateRequestCrudService.storage()).containsExactly(aPreviousRequest());
        }

        @Test
        void should_refuse_a_private_key_and_store_nothing() {
            assertThatThrownBy(() ->
                cut.execute(new SubmitClientCertificateRequestUseCase.Input(APPLICATION_ID, aPrivateKey(), AUDIT_INFO))
            ).isInstanceOf(InvalidCertificateSigningRequestException.class);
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
                    .referenceId(ENVIRONMENT_ID)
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
            .environmentId(ENVIRONMENT_ID)
            .name("Payments")
            .origin(origin)
            .status(status)
            .build();
    }

    private static ClientCertificateRequest aPreviousRequest() {
        return aRequest("previous-request", APPLICATION_ID);
    }

    private static ClientCertificateRequest aRequest(String id, String applicationId) {
        return new ClientCertificateRequest(
            id,
            applicationId,
            ENVIRONMENT_ID,
            new CertificateSigningRequest("-----BEGIN CERTIFICATE REQUEST-----\nprevious\n-----END CERTIFICATE REQUEST-----\n"),
            ClientCertificateRequestStatus.PENDING,
            USER_ID,
            Date.from(Instant.parse("2026-12-01T08:00:00Z")),
            null
        );
    }
}
