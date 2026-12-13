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
package io.gravitee.apim.infra.domain_service.application_certificates;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import inmemory.ClientCertificateCrudServiceInMemory;
import io.gravitee.apim.core.application_certificate.crud_service.ClientCertificateCrudService;
import io.gravitee.apim.core.application_certificate.domain_service.FederatedMtlsCertificateRulesDomainService;
import io.gravitee.apim.core.application_certificate.domain_service.MtlsSubscriptionSyncDomainService;
import io.gravitee.apim.core.application_certificate.exception.InvalidGracePeriodException;
import io.gravitee.apim.core.application_certificate.model.ClientCertificate;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.rest.api.service.exceptions.ClientCertificateLastRemovalException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ClientCertificateDomainServiceImplTest {

    private static final String APPLICATION_ID = "app-id";
    private static final String ENVIRONMENT_ID = "env-id";

    private final ClientCertificateCrudServiceInMemory clientCertificateCrudService = new ClientCertificateCrudServiceInMemory();

    @Mock
    private MtlsSubscriptionSyncDomainService mtlsSubscriptionSyncDomainService;

    @Mock
    private FederatedMtlsCertificateRulesDomainService federatedMtlsCertificateRulesDomainService;

    private ClientCertificateDomainServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new ClientCertificateDomainServiceImpl(
            clientCertificateCrudService,
            mtlsSubscriptionSyncDomainService,
            federatedMtlsCertificateRulesDomainService
        );
    }

    @AfterEach
    void tearDown() {
        clientCertificateCrudService.reset();
    }

    @Test
    void should_create_certificate_and_sync_subscriptions() {
        var toCreate = new ClientCertificate(
            null,
            null,
            null,
            "Test Certificate",
            new Date(),
            Date.from(Instant.now().plus(365, ChronoUnit.DAYS)),
            null,
            null,
            "PEM_CONTENT",
            Date.from(Instant.now().plus(365, ChronoUnit.DAYS)),
            "CN=Test",
            "CN=Issuer",
            "fingerprint",
            ENVIRONMENT_ID,
            null
        );

        var result = service.create(APPLICATION_ID, toCreate, null);

        assertThat(result).isNotNull();
        assertThat(result.id()).isNotNull();
        assertThat(result.applicationId()).isEqualTo(APPLICATION_ID);
        assertThat(result.name()).isEqualTo("Test Certificate");
        assertThat(clientCertificateCrudService.storage()).hasSize(1);
        verify(mtlsSubscriptionSyncDomainService).updateActiveMTLSSubscriptions(APPLICATION_ID);
        verify(federatedMtlsCertificateRulesDomainService).recordCertificates(APPLICATION_ID, List.of(result));
    }

    @Test
    void should_update_certificate_and_sync_subscriptions() {
        var certId = "cert-id";
        var existing = buildClientCertificate(certId, "Original Name", ClientCertificateStatus.ACTIVE);
        clientCertificateCrudService.initWith(List.of(existing));

        var updateRequest = new ClientCertificate("Updated Name", new Date(), Date.from(Instant.now().plus(365, ChronoUnit.DAYS)));

        var result = service.update(certId, updateRequest);

        assertThat(result).isNotNull();
        assertThat(result.id()).isEqualTo(certId);
        assertThat(result.name()).isEqualTo("Updated Name");
        verify(mtlsSubscriptionSyncDomainService).updateActiveMTLSSubscriptions(APPLICATION_ID);
    }

    @Test
    void should_delete_certificate_and_sync_subscriptions() {
        var certId = "cert-id";
        var existing = buildClientCertificate(certId, "Test Certificate", ClientCertificateStatus.ACTIVE);
        clientCertificateCrudService.initWith(List.of(existing));

        service.delete(APPLICATION_ID, certId);

        assertThat(clientCertificateCrudService.storage()).isEmpty();
        verify(mtlsSubscriptionSyncDomainService).validateCertificateRemoval(APPLICATION_ID, certId);
        verify(mtlsSubscriptionSyncDomainService).updateActiveMTLSSubscriptions(APPLICATION_ID);
    }

    @Test
    void should_not_delete_when_validation_fails() {
        var certId = "cert-id";
        var existing = buildClientCertificate(certId, "Test Certificate", ClientCertificateStatus.ACTIVE);
        clientCertificateCrudService.initWith(List.of(existing));

        doThrow(new ClientCertificateLastRemovalException(APPLICATION_ID))
            .when(mtlsSubscriptionSyncDomainService)
            .validateCertificateRemoval(APPLICATION_ID, certId);

        assertThatThrownBy(() -> service.delete(APPLICATION_ID, certId)).isInstanceOf(ClientCertificateLastRemovalException.class);

        assertThat(clientCertificateCrudService.storage()).hasSize(1);
        verify(mtlsSubscriptionSyncDomainService, never()).updateActiveMTLSSubscriptions(anyString());
    }

    @Test
    void should_refuse_a_create_breaking_the_federated_mtls_rules() {
        when(federatedMtlsCertificateRulesDomainService.writeViolations(eq(APPLICATION_ID), any(), any(), any(), any())).thenReturn(
            List.of("certificate 'next' has the CN 'consumer-beta', but the application's CN is 'consumer_alpha'")
        );
        var toCreate = buildClientCertificate(null, "next", null);

        assertThatThrownBy(() -> service.create(APPLICATION_ID, toCreate, null))
            .isInstanceOf(ValidationDomainException.class)
            .hasMessageContaining("consumer-beta")
            .hasMessageContaining("consumer_alpha");
        assertThat(clientCertificateCrudService.storage()).isEmpty();
        verify(federatedMtlsCertificateRulesDomainService).writeViolations(
            eq(APPLICATION_ID),
            any(),
            any(),
            eq(List.of(toCreate)),
            eq(List.of())
        );
        verify(mtlsSubscriptionSyncDomainService, never()).updateActiveMTLSSubscriptions(anyString());
    }

    @Test
    void should_remove_a_created_certificate_when_a_subscription_with_another_cn_was_stored_meanwhile() {
        // The first check passes; the check after the write sees the subscription stored in between.
        when(federatedMtlsCertificateRulesDomainService.writeViolations(eq(APPLICATION_ID), any(), any(), any(), any()))
            .thenReturn(List.of())
            .thenReturn(
                List.of(
                    "certificate 'next' has the CN 'consumer-beta', but a federated mTLS subscription with the CN 'consumer_alpha' was stored meanwhile"
                )
            );
        var toCreate = buildClientCertificate(null, "next", null);

        assertThatThrownBy(() -> service.create(APPLICATION_ID, toCreate, null))
            .isInstanceOf(ValidationDomainException.class)
            .hasMessageContaining("stored meanwhile");
        assertThat(clientCertificateCrudService.storage()).isEmpty();
        verify(federatedMtlsCertificateRulesDomainService, never()).recordCertificates(any(), any());
        verify(mtlsSubscriptionSyncDomainService, never()).updateActiveMTLSSubscriptions(anyString());
    }

    @Test
    void should_restore_the_end_date_of_the_current_certificate_when_a_subscription_with_another_cn_was_stored_meanwhile() {
        var current = buildClientCertificate("current-id", "Current", ClientCertificateStatus.ACTIVE);
        clientCertificateCrudService.initWith(List.of(current));
        // The first check passes; the check after the write sees the subscription stored in between.
        when(federatedMtlsCertificateRulesDomainService.writeViolations(eq(APPLICATION_ID), any(), any(), any(), any()))
            .thenReturn(List.of())
            .thenReturn(List.of("certificate 'next' has the CN 'consumer-beta', but a federated mTLS subscription was stored meanwhile"));
        var toCreate = buildClientCertificate(null, "next", null);
        var currentCertificateEndsAt = Date.from(Instant.now().plus(30, ChronoUnit.DAYS));

        assertThatThrownBy(() -> service.create(APPLICATION_ID, toCreate, currentCertificateEndsAt)).isInstanceOf(
            ValidationDomainException.class
        );

        assertThat(clientCertificateCrudService.storage())
            .singleElement()
            .satisfies(stored -> {
                assertThat(stored.id()).isEqualTo("current-id");
                assertThat(stored.endsAt()).isEqualTo(current.endsAt());
            });
    }

    @Test
    void should_restore_the_dates_of_a_certificate_when_a_subscription_with_another_cn_was_stored_meanwhile() {
        var existing = buildClientCertificate("cert-id", "Original Name", ClientCertificateStatus.ACTIVE);
        clientCertificateCrudService.initWith(List.of(existing));
        // The first check passes; the check after the write sees the subscription stored in between.
        when(federatedMtlsCertificateRulesDomainService.writeViolations(eq(APPLICATION_ID), any(), any(), any(), any()))
            .thenReturn(List.of())
            .thenReturn(
                List.of("certificate 'Updated Name' has the CN 'consumer-beta', but a federated mTLS subscription was stored meanwhile")
            );
        var updateRequest = new ClientCertificate("Updated Name", new Date(0), new Date(1000));

        assertThatThrownBy(() -> service.update("cert-id", updateRequest)).isInstanceOf(ValidationDomainException.class);

        assertThat(clientCertificateCrudService.storage())
            .singleElement()
            .satisfies(stored -> {
                assertThat(stored.name()).isEqualTo("Original Name");
                assertThat(stored.startsAt()).isEqualTo(existing.startsAt());
                assertThat(stored.endsAt()).isEqualTo(existing.endsAt());
            });
        verify(mtlsSubscriptionSyncDomainService, never()).updateActiveMTLSSubscriptions(anyString());
    }

    @Test
    void should_judge_a_date_edit_on_the_stored_certificate_with_its_new_dates() {
        var stored = buildClientCertificate("cert-id", "current", ClientCertificateStatus.ACTIVE_WITH_END);
        clientCertificateCrudService.initWith(List.of(stored));
        when(federatedMtlsCertificateRulesDomainService.writeViolations(eq(APPLICATION_ID), any(), any(), any(), any())).thenReturn(
            List.of("certificate 'current' has the CN 'consumer-beta', but the application's CN is 'consumer_alpha'")
        );

        assertThatThrownBy(() -> service.update("cert-id", new ClientCertificate("current", null, null))).isInstanceOf(
            ValidationDomainException.class
        );

        ArgumentCaptor<Collection<ClientCertificate>> redated = ArgumentCaptor.forClass(Collection.class);
        verify(federatedMtlsCertificateRulesDomainService).writeViolations(
            eq(APPLICATION_ID),
            any(),
            any(),
            eq(List.of()),
            redated.capture()
        );
        assertThat(redated.getValue())
            .singleElement()
            .satisfies(certificate -> {
                assertThat(certificate.subject()).isEqualTo(stored.subject());
                assertThat(certificate.endsAt()).isNull();
            });
        assertThat(clientCertificateCrudService.storage().getFirst().endsAt()).isEqualTo(stored.endsAt());
        verify(mtlsSubscriptionSyncDomainService, never()).updateActiveMTLSSubscriptions(anyString());
    }

    @Test
    void should_judge_a_date_edit_ending_the_last_active_certificate_without_its_stored_copy() {
        var stored = buildClientCertificate("cert-id", "current", ClientCertificateStatus.ACTIVE_WITH_END);
        clientCertificateCrudService.initWith(List.of(stored));
        var endedYesterday = Date.from(Instant.now().minus(1, ChronoUnit.DAYS));
        when(federatedMtlsCertificateRulesDomainService.writeViolations(eq(APPLICATION_ID), any(), any(), any(), any())).thenReturn(
            List.of("the last active certificate cannot be removed while the application has federated mTLS subscriptions")
        );

        assertThatThrownBy(() -> service.update("cert-id", new ClientCertificate("current", null, endedYesterday))).isInstanceOf(
            ValidationDomainException.class
        );

        ArgumentCaptor<Collection<ClientCertificate>> after = ArgumentCaptor.forClass(Collection.class);
        verify(federatedMtlsCertificateRulesDomainService).writeViolations(eq(APPLICATION_ID), any(), after.capture(), any(), any());
        assertThat(after.getValue())
            .singleElement()
            .satisfies(certificate -> assertThat(certificate.endsAt()).isEqualTo(endedYesterday));
    }

    @Test
    void should_not_sync_subscriptions_when_create_fails() {
        var crudService = mock(ClientCertificateCrudService.class);
        when(crudService.create(anyString(), any())).thenThrow(new RuntimeException("DB error"));
        var failingService = new ClientCertificateDomainServiceImpl(
            crudService,
            mtlsSubscriptionSyncDomainService,
            federatedMtlsCertificateRulesDomainService
        );

        var toCreate = buildClientCertificate(null, "Test Certificate", null);
        assertThatThrownBy(() -> failingService.create(APPLICATION_ID, toCreate, null)).isInstanceOf(RuntimeException.class);

        verify(mtlsSubscriptionSyncDomainService, never()).updateActiveMTLSSubscriptions(anyString());
    }

    @Test
    void should_not_sync_subscriptions_when_update_fails() {
        var crudService = mock(ClientCertificateCrudService.class);
        when(crudService.update(anyString(), any())).thenThrow(new RuntimeException("DB error"));
        when(crudService.findById("cert-id")).thenReturn(
            buildClientCertificate("cert-id", "Old Name", ClientCertificateStatus.ACTIVE_WITH_END)
        );
        var failingService = new ClientCertificateDomainServiceImpl(
            crudService,
            mtlsSubscriptionSyncDomainService,
            federatedMtlsCertificateRulesDomainService
        );

        var updateRequest = new ClientCertificate("Updated Name", new Date(), Date.from(Instant.now().plus(365, ChronoUnit.DAYS)));
        assertThatThrownBy(() -> failingService.update("cert-id", updateRequest)).isInstanceOf(RuntimeException.class);

        verify(mtlsSubscriptionSyncDomainService, never()).updateActiveMTLSSubscriptions(anyString());
    }

    @Test
    void should_not_sync_subscriptions_when_crud_delete_fails() {
        var crudService = mock(ClientCertificateCrudService.class);
        doThrow(new RuntimeException("DB error")).when(crudService).delete(anyString());
        var failingService = new ClientCertificateDomainServiceImpl(
            crudService,
            mtlsSubscriptionSyncDomainService,
            federatedMtlsCertificateRulesDomainService
        );

        assertThatThrownBy(() -> failingService.delete(APPLICATION_ID, "cert-id")).isInstanceOf(RuntimeException.class);

        verify(mtlsSubscriptionSyncDomainService).validateCertificateRemoval(APPLICATION_ID, "cert-id");
        verify(mtlsSubscriptionSyncDomainService, never()).updateActiveMTLSSubscriptions(anyString());
    }

    @Nested
    class CreateWithGracePeriod {

        private final Date graceEnd = Date.from(Instant.now().plus(30, ChronoUnit.DAYS));

        @Test
        void should_end_every_active_certificate_on_the_given_date() {
            var older = certificateCreatedAt("older-id", Instant.now().minus(60, ChronoUnit.DAYS), null, ClientCertificateStatus.ACTIVE);
            var endingLater = certificateCreatedAt(
                "ending-later-id",
                Instant.now().minus(40, ChronoUnit.DAYS),
                Date.from(Instant.now().plus(60, ChronoUnit.DAYS)),
                ClientCertificateStatus.ACTIVE_WITH_END
            );
            var endingEarlier = certificateCreatedAt(
                "ending-earlier-id",
                Instant.now().minus(30, ChronoUnit.DAYS),
                Date.from(Instant.now().plus(5, ChronoUnit.DAYS)),
                ClientCertificateStatus.ACTIVE_WITH_END
            );
            var current = currentCertificate();
            clientCertificateCrudService.initWith(List.of(older, endingLater, endingEarlier, current));

            var created = service.create(APPLICATION_ID, buildClientCertificate(null, "New Certificate", null), graceEnd);

            assertThat(clientCertificateCrudService.storage()).hasSize(5);
            assertThat(List.of(older, endingLater, current)).allSatisfy(before ->
                assertThat(clientCertificateCrudService.findById(before.id())).satisfies(stored -> {
                    assertThat(stored.endsAt()).isEqualTo(graceEnd);
                    assertThat(stored.status()).isEqualTo(ClientCertificateStatus.ACTIVE_WITH_END);
                    assertThat(stored.name()).isEqualTo(before.name());
                    assertThat(stored.startsAt()).isEqualTo(before.startsAt());
                })
            );
            assertThat(clientCertificateCrudService.findById("ending-earlier-id")).isEqualTo(endingEarlier);
            assertThat(clientCertificateCrudService.findById(created.id()).endsAt()).isNotEqualTo(graceEnd);
            verify(mtlsSubscriptionSyncDomainService, times(1)).updateActiveMTLSSubscriptions(APPLICATION_ID);
        }

        @Test
        void should_leave_scheduled_and_revoked_certificates_unchanged() {
            var scheduled = certificateCreatedAt("scheduled-id", Instant.now(), null, ClientCertificateStatus.SCHEDULED);
            var revoked = certificateCreatedAt("revoked-id", Instant.now(), null, ClientCertificateStatus.REVOKED);
            clientCertificateCrudService.initWith(List.of(currentCertificate(), scheduled, revoked));

            service.create(APPLICATION_ID, buildClientCertificate(null, "New Certificate", null), graceEnd);

            assertThat(clientCertificateCrudService.findById("scheduled-id")).isEqualTo(scheduled);
            assertThat(clientCertificateCrudService.findById("revoked-id")).isEqualTo(revoked);
        }

        @Test
        void should_leave_the_current_certificate_unchanged_without_an_end_date() {
            var current = currentCertificate();
            clientCertificateCrudService.initWith(List.of(current));

            service.create(APPLICATION_ID, buildClientCertificate(null, "New Certificate", null), null);

            assertThat(clientCertificateCrudService.storage()).hasSize(2);
            assertThat(clientCertificateCrudService.findById("current-id")).isEqualTo(current);
            verify(mtlsSubscriptionSyncDomainService, times(1)).updateActiveMTLSSubscriptions(APPLICATION_ID);
        }

        @Test
        void should_only_create_when_the_application_has_no_active_certificate() {
            var revoked = certificateCreatedAt(
                "revoked-id",
                Instant.now().minus(60, ChronoUnit.DAYS),
                Date.from(Instant.now().minus(1, ChronoUnit.DAYS)),
                ClientCertificateStatus.REVOKED
            );
            clientCertificateCrudService.initWith(List.of(revoked));

            service.create(APPLICATION_ID, buildClientCertificate(null, "First Certificate", null), graceEnd);

            assertThat(clientCertificateCrudService.storage()).hasSize(2);
            assertThat(clientCertificateCrudService.findById("revoked-id")).isEqualTo(revoked);
            verify(mtlsSubscriptionSyncDomainService, times(1)).updateActiveMTLSSubscriptions(APPLICATION_ID);
        }

        @Test
        void should_ignore_a_past_end_date_when_the_application_has_no_active_certificate() {
            var created = service.create(
                APPLICATION_ID,
                buildClientCertificate(null, "First Certificate", null),
                Date.from(Instant.now().minus(1, ChronoUnit.HOURS))
            );

            assertThat(clientCertificateCrudService.storage())
                .singleElement()
                .satisfies(stored -> assertThat(stored.id()).isEqualTo(created.id()));
            verify(mtlsSubscriptionSyncDomainService, times(1)).updateActiveMTLSSubscriptions(APPLICATION_ID);
        }

        @Test
        void should_end_the_current_certificate_before_creating_the_new_one() {
            var crudService = mock(ClientCertificateCrudService.class);
            var current = currentCertificate();
            givenActiveCertificates(crudService, current);
            var serviceWithMock = new ClientCertificateDomainServiceImpl(
                crudService,
                mtlsSubscriptionSyncDomainService,
                federatedMtlsCertificateRulesDomainService
            );

            serviceWithMock.create(APPLICATION_ID, buildClientCertificate(null, "New Certificate", null), graceEnd);

            var order = inOrder(crudService, mtlsSubscriptionSyncDomainService);
            order.verify(crudService).update(eq("current-id"), any());
            order.verify(crudService).create(eq(APPLICATION_ID), any());
            order.verify(mtlsSubscriptionSyncDomainService).updateActiveMTLSSubscriptions(APPLICATION_ID);
        }

        @Test
        void should_complete_when_posted_again_after_the_creation_failed() {
            var current = currentCertificate();
            clientCertificateCrudService.initWith(List.of(current));
            var crudService = mock(ClientCertificateCrudService.class, delegatesTo(clientCertificateCrudService));
            doThrow(new RuntimeException("DB error"))
                .doAnswer(invocation -> clientCertificateCrudService.create(invocation.getArgument(0), invocation.getArgument(1)))
                .when(crudService)
                .create(anyString(), any());
            var failingOnce = new ClientCertificateDomainServiceImpl(
                crudService,
                mtlsSubscriptionSyncDomainService,
                federatedMtlsCertificateRulesDomainService
            );
            var replacement = buildClientCertificate(null, "New Certificate", null);

            assertThatThrownBy(() -> failingOnce.create(APPLICATION_ID, replacement, graceEnd)).hasMessage("DB error");
            assertThat(clientCertificateCrudService.storage()).hasSize(1);
            verify(mtlsSubscriptionSyncDomainService, never()).updateActiveMTLSSubscriptions(anyString());

            failingOnce.create(APPLICATION_ID, replacement, graceEnd);

            assertThat(clientCertificateCrudService.storage()).hasSize(2);
            assertThat(clientCertificateCrudService.findById("current-id").endsAt()).isEqualTo(graceEnd);
            verify(mtlsSubscriptionSyncDomainService, times(1)).updateActiveMTLSSubscriptions(APPLICATION_ID);
        }

        @Test
        void should_keep_an_earlier_end_date_of_the_current_certificate() {
            var setByAnAdministrator = Date.from(Instant.now().plus(10, ChronoUnit.DAYS));
            var current = certificateCreatedAt(
                "current-id",
                Instant.now().minus(10, ChronoUnit.DAYS),
                setByAnAdministrator,
                ClientCertificateStatus.ACTIVE_WITH_END
            );
            clientCertificateCrudService.initWith(List.of(current));

            service.create(APPLICATION_ID, buildClientCertificate(null, "New Certificate", null), graceEnd);

            assertThat(clientCertificateCrudService.storage()).hasSize(2);
            assertThat(clientCertificateCrudService.findById("current-id")).isEqualTo(current);
        }

        @Test
        void should_bring_a_later_end_date_of_the_current_certificate_forward() {
            var current = certificateCreatedAt(
                "current-id",
                Instant.now().minus(10, ChronoUnit.DAYS),
                Date.from(Instant.now().plus(60, ChronoUnit.DAYS)),
                ClientCertificateStatus.ACTIVE_WITH_END
            );
            clientCertificateCrudService.initWith(List.of(current));

            service.create(APPLICATION_ID, buildClientCertificate(null, "New Certificate", null), graceEnd);

            assertThat(clientCertificateCrudService.findById("current-id").endsAt()).isEqualTo(graceEnd);
        }

        @Test
        void should_refuse_an_end_date_in_the_past() {
            var current = givenTheCurrentCertificate(Date.from(Instant.now().plus(365, ChronoUnit.DAYS)));

            assertThatThrownBy(() ->
                service.create(
                    APPLICATION_ID,
                    buildClientCertificate(null, "New Certificate", null),
                    Date.from(Instant.now().minus(1, ChronoUnit.HOURS))
                )
            )
                .isInstanceOf(InvalidGracePeriodException.class)
                .hasMessage("The end date of the current certificate must not be in the past.");
            assertNothingWritten(current);
        }

        @Test
        void should_refuse_an_end_date_before_the_new_certificate_starts() {
            var current = givenTheCurrentCertificate(Date.from(Instant.now().plus(365, ChronoUnit.DAYS)));
            var startingLater = new ClientCertificate(
                "New Certificate",
                "PEM_CONTENT",
                Date.from(Instant.now().plus(40, ChronoUnit.DAYS)),
                null
            );

            assertThatThrownBy(() -> service.create(APPLICATION_ID, startingLater, graceEnd))
                .isInstanceOf(InvalidGracePeriodException.class)
                .hasMessage("The end date of the current certificate must not be before the new certificate starts.");
            assertNothingWritten(current);
        }

        @Test
        void should_refuse_an_end_date_after_the_current_certificate_expires() {
            var current = givenTheCurrentCertificate(Date.from(Instant.now().plus(20, ChronoUnit.DAYS)));

            assertThatThrownBy(() -> service.create(APPLICATION_ID, buildClientCertificate(null, "New Certificate", null), graceEnd))
                .isInstanceOf(InvalidGracePeriodException.class)
                .hasMessage("The end date of the current certificate must not be after the current certificate expires.");
            assertNothingWritten(current);
        }

        @Test
        void should_accept_an_end_date_on_the_day_the_current_certificate_expires() {
            givenTheCurrentCertificate(graceEnd);

            service.create(APPLICATION_ID, buildClientCertificate(null, "New Certificate", null), graceEnd);

            assertThat(clientCertificateCrudService.findById("current-id").endsAt()).isEqualTo(graceEnd);
        }

        @Test
        void should_not_be_blocked_by_an_older_certificate_that_expires_sooner() {
            var older = expiringOn(
                certificateCreatedAt("older-id", Instant.now().minus(60, ChronoUnit.DAYS), null, ClientCertificateStatus.ACTIVE),
                Date.from(Instant.now().plus(2, ChronoUnit.DAYS))
            );
            clientCertificateCrudService.initWith(List.of(older, currentCertificate()));

            service.create(APPLICATION_ID, buildClientCertificate(null, "New Certificate", null), graceEnd);

            assertThat(clientCertificateCrudService.findById("older-id").endsAt()).isEqualTo(graceEnd);
            assertThat(clientCertificateCrudService.findById("current-id").endsAt()).isEqualTo(graceEnd);
        }

        @Test
        void should_not_be_blocked_by_a_current_certificate_that_has_already_expired() {
            givenTheCurrentCertificate(Date.from(Instant.now().minus(1, ChronoUnit.DAYS)));

            service.create(APPLICATION_ID, buildClientCertificate(null, "New Certificate", null), graceEnd);

            assertThat(clientCertificateCrudService.storage()).hasSize(2);
            assertThat(clientCertificateCrudService.findById("current-id").endsAt()).isEqualTo(graceEnd);
        }

        private void givenActiveCertificates(ClientCertificateCrudService crudService, ClientCertificate... certificates) {
            when(
                crudService.findByApplicationIdAndStatuses(
                    APPLICATION_ID,
                    ClientCertificateStatus.ACTIVE,
                    ClientCertificateStatus.ACTIVE_WITH_END
                )
            ).thenReturn(List.of(certificates));
            // The federated mTLS rules read the current certificates, scheduled ones included
            when(
                crudService.findByApplicationIdAndStatuses(
                    APPLICATION_ID,
                    ClientCertificateStatus.ACTIVE,
                    ClientCertificateStatus.ACTIVE_WITH_END,
                    ClientCertificateStatus.SCHEDULED
                )
            ).thenReturn(List.of(certificates));
            when(crudService.create(eq(APPLICATION_ID), any())).thenAnswer(invocation -> invocation.getArgument(1));
        }

        private ClientCertificate currentCertificate() {
            return certificateCreatedAt("current-id", Instant.now().minus(10, ChronoUnit.DAYS), null, ClientCertificateStatus.ACTIVE);
        }

        private ClientCertificate givenTheCurrentCertificate(Date certificateExpiration) {
            var current = expiringOn(currentCertificate(), certificateExpiration);
            clientCertificateCrudService.initWith(List.of(current));
            return current;
        }

        private ClientCertificate expiringOn(ClientCertificate c, Date certificateExpiration) {
            return new ClientCertificate(
                c.id(),
                c.crossId(),
                c.applicationId(),
                c.name(),
                c.startsAt(),
                c.endsAt(),
                c.createdAt(),
                c.updatedAt(),
                c.certificate(),
                certificateExpiration,
                c.subject(),
                c.issuer(),
                c.fingerprint(),
                c.environmentId(),
                c.status()
            );
        }

        private void assertNothingWritten(ClientCertificate current) {
            assertThat(clientCertificateCrudService.storage()).containsExactly(current);
            verify(mtlsSubscriptionSyncDomainService, never()).updateActiveMTLSSubscriptions(anyString());
        }
    }

    private ClientCertificate certificateCreatedAt(String id, Instant createdAt, Date endsAt, ClientCertificateStatus status) {
        return new ClientCertificate(
            id,
            "cross-id-" + id,
            APPLICATION_ID,
            "Certificate " + id,
            Date.from(createdAt),
            endsAt,
            Date.from(createdAt),
            Date.from(createdAt),
            "PEM_CONTENT",
            Date.from(Instant.now().plus(365, ChronoUnit.DAYS)),
            "CN=Test",
            "CN=Issuer",
            "fingerprint-" + id,
            ENVIRONMENT_ID,
            status
        );
    }

    private ClientCertificate buildClientCertificate(String id, String name, ClientCertificateStatus status) {
        return new ClientCertificate(
            id,
            "cross-id-" + id,
            APPLICATION_ID,
            name,
            new Date(),
            Date.from(Instant.now().plus(365, ChronoUnit.DAYS)),
            new Date(),
            new Date(),
            "PEM_CONTENT",
            Date.from(Instant.now().plus(365, ChronoUnit.DAYS)),
            "CN=Test",
            "CN=Issuer",
            "fingerprint-" + id,
            ENVIRONMENT_ID,
            status
        );
    }
}
