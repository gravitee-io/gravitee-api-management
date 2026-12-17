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

import fixtures.core.model.ClientCertificateFixtures;
import inmemory.ClientCertificateCrudServiceInMemory;
import inmemory.EnvironmentCrudServiceInMemory;
import inmemory.TriggerNotificationDomainServiceInMemory;
import io.gravitee.apim.core.application_certificate.model.ClientCertificate;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus;
import io.gravitee.apim.core.environment.model.Environment;
import io.gravitee.apim.core.notification.model.hook.ApplicationHookContext;
import io.gravitee.apim.core.notification.model.hook.CertificateExpiryApplicationHookContext;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class NotifyExpiringClientCertificatesUseCaseTest {

    private static final Instant NOW = Instant.parse("2026-12-01T00:00:00Z");
    private static final String APPLICATION_ID = "app-1";
    private static final String ENVIRONMENT_ID = "env-1";
    private static final String ORGANIZATION_ID = "org-1";

    private final ClientCertificateCrudServiceInMemory clientCertificateCrudService = new ClientCertificateCrudServiceInMemory();
    private final EnvironmentCrudServiceInMemory environmentCrudService = new EnvironmentCrudServiceInMemory();
    private final TriggerNotificationDomainServiceInMemory triggerNotificationDomainService =
        new TriggerNotificationDomainServiceInMemory();

    private final NotifyExpiringClientCertificatesUseCase cut = new NotifyExpiringClientCertificatesUseCase(
        clientCertificateCrudService,
        environmentCrudService,
        triggerNotificationDomainService
    );

    @BeforeEach
    void setUp() {
        environmentCrudService.reset();
        environmentCrudService.initWith(List.of(Environment.builder().id(ENVIRONMENT_ID).organizationId(ORGANIZATION_ID).build()));
        triggerNotificationDomainService.reset();
    }

    @Test
    void should_notify_an_active_certificate_that_expires_inside_the_lead_window() {
        clientCertificateCrudService.initWith(
            List.of(
                certificate("cert-1", ClientCertificateStatus.ACTIVE, Date.from(NOW.plus(30, ChronoUnit.DAYS).plus(Duration.ofHours(2))))
            )
        );

        var output = cut.execute(input());

        assertThat(output.notified()).isEqualTo(1);
        assertThat(triggerNotificationDomainService.getApplicationNotifications())
            .singleElement()
            .extracting(notification -> notification.context())
            .isEqualTo(new CertificateExpiryApplicationHookContext(APPLICATION_ID, "cert-1"));
    }

    @Test
    void should_use_the_earlier_of_the_certificate_end_and_its_not_after_date() {
        var endsAt = Date.from(NOW.plus(30, ChronoUnit.DAYS).plus(Duration.ofHours(1)));
        var notAfter = Date.from(NOW.plus(400, ChronoUnit.DAYS));
        clientCertificateCrudService.initWith(
            List.of(certificate("cert-early", ClientCertificateStatus.ACTIVE_WITH_END, endsAt, notAfter))
        );

        var output = cut.execute(input());

        assertThat(output.notified()).isEqualTo(1);
        assertThat(triggerNotificationDomainService.getApplicationNotifications())
            .extracting(notification -> notification.context())
            .containsExactly(new CertificateExpiryApplicationHookContext(APPLICATION_ID, "cert-early"));
    }

    @Test
    void should_not_notify_a_certificate_outside_the_window_or_a_revoked_certificate() {
        clientCertificateCrudService.initWith(
            List.of(
                certificate("later", ClientCertificateStatus.ACTIVE, Date.from(NOW.plus(10, ChronoUnit.DAYS))),
                certificate("revoked", ClientCertificateStatus.REVOKED, Date.from(NOW.plus(30, ChronoUnit.DAYS)))
            )
        );

        var output = cut.execute(input());

        assertThat(output.notified()).isZero();
        assertThat(triggerNotificationDomainService.getApplicationNotifications()).isEmpty();
    }

    @Test
    void should_notify_each_lead_day_once_even_when_the_job_runs_again() {
        clientCertificateCrudService.initWith(
            List.of(
                certificate("cert-1", ClientCertificateStatus.ACTIVE, Date.from(NOW.plus(30, ChronoUnit.DAYS).plus(Duration.ofHours(2))))
            )
        );

        assertThat(cut.execute(input()).notified()).isEqualTo(1);
        assertThat(cut.execute(input()).notified()).isZero();
        assertThat(triggerNotificationDomainService.getApplicationNotifications()).hasSize(1);
        assertThat(clientCertificateCrudService.storage())
            .singleElement()
            .extracting(ClientCertificate::daysToExpirationOnLastNotification)
            .isEqualTo(30);
    }

    @Test
    void should_notify_a_shorter_lead_day_after_a_longer_one_was_already_sent() {
        clientCertificateCrudService.initWith(
            List.of(
                certificate(
                    "cert-1",
                    ClientCertificateStatus.ACTIVE,
                    Date.from(NOW.plus(45, ChronoUnit.DAYS).plus(Duration.ofHours(2)))
                ).withDaysToExpirationOnLastNotification(90)
            )
        );

        var output = cut.execute(input());

        assertThat(output.notified()).isEqualTo(1);
        assertThat(clientCertificateCrudService.storage())
            .singleElement()
            .extracting(ClientCertificate::daysToExpirationOnLastNotification)
            .isEqualTo(45);
    }

    @Test
    void should_release_the_lead_day_when_notification_fails() {
        var failingNotifications = new TriggerNotificationDomainServiceInMemory() {
            @Override
            public void triggerApplicationNotification(String organizationId, String environmentId, ApplicationHookContext hookContext) {
                assertThat(clientCertificateCrudService.storage())
                    .singleElement()
                    .extracting(ClientCertificate::daysToExpirationOnLastNotification)
                    .isEqualTo(30);
                throw new RuntimeException("notifier unavailable");
            }
        };
        var useCase = new NotifyExpiringClientCertificatesUseCase(
            clientCertificateCrudService,
            environmentCrudService,
            failingNotifications
        );
        clientCertificateCrudService.initWith(
            List.of(
                certificate("cert-1", ClientCertificateStatus.ACTIVE, Date.from(NOW.plus(30, ChronoUnit.DAYS).plus(Duration.ofHours(2))))
            )
        );

        assertThat(useCase.execute(input()).notified()).isZero();
        assertThat(clientCertificateCrudService.storage())
            .singleElement()
            .extracting(ClientCertificate::daysToExpirationOnLastNotification)
            .isNull();
    }

    @Test
    void should_restore_the_previous_lead_day_when_notification_fails() {
        var failingNotifications = new TriggerNotificationDomainServiceInMemory() {
            @Override
            public void triggerApplicationNotification(String organizationId, String environmentId, ApplicationHookContext hookContext) {
                throw new RuntimeException("notifier unavailable");
            }
        };
        var useCase = new NotifyExpiringClientCertificatesUseCase(
            clientCertificateCrudService,
            environmentCrudService,
            failingNotifications
        );
        clientCertificateCrudService.initWith(
            List.of(
                certificate(
                    "cert-1",
                    ClientCertificateStatus.ACTIVE,
                    Date.from(NOW.plus(45, ChronoUnit.DAYS).plus(Duration.ofHours(2)))
                ).withDaysToExpirationOnLastNotification(90)
            )
        );

        assertThat(useCase.execute(input()).notified()).isZero();
        assertThat(clientCertificateCrudService.storage())
            .singleElement()
            .extracting(ClientCertificate::daysToExpirationOnLastNotification)
            .isEqualTo(90);
    }

    @Test
    void should_not_notify_when_another_node_already_claimed_the_lead_day() {
        var losingClaim = new ClientCertificateCrudServiceInMemory() {
            @Override
            public boolean claimDaysToExpirationOnLastNotification(String clientCertificateId, int days) {
                return false;
            }
        };
        losingClaim.initWith(
            List.of(
                certificate("cert-1", ClientCertificateStatus.ACTIVE, Date.from(NOW.plus(30, ChronoUnit.DAYS).plus(Duration.ofHours(2))))
            )
        );
        var useCase = new NotifyExpiringClientCertificatesUseCase(losingClaim, environmentCrudService, triggerNotificationDomainService);

        assertThat(useCase.execute(input()).notified()).isZero();
        assertThat(triggerNotificationDomainService.getApplicationNotifications()).isEmpty();
        assertThat(losingClaim.storage()).singleElement().extracting(ClientCertificate::daysToExpirationOnLastNotification).isNull();
    }

    @Test
    void should_notify_the_next_certificate_when_claiming_one_fails() {
        var certificates = new ClientCertificateCrudServiceInMemory() {
            @Override
            public boolean claimDaysToExpirationOnLastNotification(String clientCertificateId, int days) {
                if ("cert-fail".equals(clientCertificateId)) {
                    throw new RuntimeException("claim failed");
                }
                return super.claimDaysToExpirationOnLastNotification(clientCertificateId, days);
            }
        };
        var expiry = Date.from(NOW.plus(30, ChronoUnit.DAYS).plus(Duration.ofHours(2)));
        certificates.initWith(
            List.of(
                certificate("cert-fail", ClientCertificateStatus.ACTIVE, expiry),
                certificate("cert-ok", ClientCertificateStatus.ACTIVE, expiry)
            )
        );
        var useCase = new NotifyExpiringClientCertificatesUseCase(certificates, environmentCrudService, triggerNotificationDomainService);

        assertThat(useCase.execute(input()).notified()).isEqualTo(1);
        assertThat(triggerNotificationDomainService.getApplicationNotifications())
            .extracting(notification -> notification.context())
            .containsExactly(new CertificateExpiryApplicationHookContext(APPLICATION_ID, "cert-ok"));
    }

    @Test
    void should_notify_the_next_certificate_when_releasing_a_failed_send_throws() {
        var certificates = new ClientCertificateCrudServiceInMemory() {
            @Override
            public void restoreDaysToExpirationOnLastNotification(String clientCertificateId, int claimedDays, Integer previousDays) {
                if ("cert-fail".equals(clientCertificateId)) {
                    throw new RuntimeException("restore failed");
                }
                super.restoreDaysToExpirationOnLastNotification(clientCertificateId, claimedDays, previousDays);
            }
        };
        var notifications = new TriggerNotificationDomainServiceInMemory() {
            @Override
            public void triggerApplicationNotification(String organizationId, String environmentId, ApplicationHookContext hookContext) {
                if (
                    hookContext instanceof CertificateExpiryApplicationHookContext expiry &&
                    "cert-fail".equals(expiry.getClientCertificateId())
                ) {
                    throw new RuntimeException("notifier unavailable");
                }
                super.triggerApplicationNotification(organizationId, environmentId, hookContext);
            }
        };
        var expiry = Date.from(NOW.plus(30, ChronoUnit.DAYS).plus(Duration.ofHours(2)));
        certificates.initWith(
            List.of(
                certificate("cert-fail", ClientCertificateStatus.ACTIVE, expiry),
                certificate("cert-ok", ClientCertificateStatus.ACTIVE, expiry)
            )
        );
        var useCase = new NotifyExpiringClientCertificatesUseCase(certificates, environmentCrudService, notifications);

        assertThat(useCase.execute(input()).notified()).isEqualTo(1);
        assertThat(notifications.getApplicationNotifications())
            .extracting(notification -> notification.context())
            .containsExactly(new CertificateExpiryApplicationHookContext(APPLICATION_ID, "cert-ok"));
    }

    private static NotifyExpiringClientCertificatesUseCase.Input input() {
        return new NotifyExpiringClientCertificatesUseCase.Input(List.of(90, 45, 30), Duration.ofDays(1), NOW);
    }

    private static final String PEM = "-----BEGIN CERTIFICATE-----\nMIIBreal\n-----END CERTIFICATE-----\n";

    private static ClientCertificate certificate(String id, ClientCertificateStatus status, Date expiry) {
        return certificate(id, status, null, expiry);
    }

    private static ClientCertificate certificate(String id, ClientCertificateStatus status, Date endsAt, Date notAfter) {
        return ClientCertificateFixtures.stored(id, APPLICATION_ID, "client", endsAt, PEM, notAfter, ENVIRONMENT_ID, status);
    }
}
