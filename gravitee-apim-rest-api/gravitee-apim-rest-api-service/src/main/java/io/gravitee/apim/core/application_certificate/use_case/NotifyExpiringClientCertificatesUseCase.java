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

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.application_certificate.crud_service.ClientCertificateCrudService;
import io.gravitee.apim.core.application_certificate.model.ClientCertificate;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus;
import io.gravitee.apim.core.environment.crud_service.EnvironmentCrudService;
import io.gravitee.apim.core.notification.domain_service.TriggerNotificationDomainService;
import io.gravitee.apim.core.notification.model.hook.CertificateExpiryApplicationHookContext;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;

/**
 * Notifies applications whose active client certificates expire inside one of the configured lead windows.
 * The lead day is claimed on the certificate before the notification is sent, so only one Management API
 * node sends that day. A failed send puts the previous lead day back. A shorter lead day is still sent
 * when its own window arrives.
 */
@UseCase
@CustomLog
@RequiredArgsConstructor
public class NotifyExpiringClientCertificatesUseCase {

    private final ClientCertificateCrudService clientCertificateCrudService;
    private final EnvironmentCrudService environmentCrudService;
    private final TriggerNotificationDomainService triggerNotificationDomainService;

    public Output execute(Input input) {
        var daysBeforeExpiry = input.daysBeforeExpiry() == null ? List.<Integer>of() : input.daysBeforeExpiry();
        var candidates = clientCertificateCrudService.findByStatuses(
            ClientCertificateStatus.ACTIVE,
            ClientCertificateStatus.ACTIVE_WITH_END
        );
        int notified = 0;
        for (var certificate : candidates) {
            Integer leadDay = matchingLeadDay(certificate, input.now(), daysBeforeExpiry, input.window());
            if (leadDay == null || !claimLeadDay(certificate, leadDay)) {
                continue;
            }
            if (notifyClaimedCertificate(certificate)) {
                notified++;
            } else {
                releaseClaim(certificate, leadDay);
            }
        }
        return new Output(notified);
    }

    private boolean claimLeadDay(ClientCertificate certificate, int leadDay) {
        try {
            return clientCertificateCrudService.claimDaysToExpirationOnLastNotification(certificate.id(), leadDay);
        } catch (Exception e) {
            log.error(
                "Failed to claim certificate expiry notification for [{}] on application [{}]",
                certificate.id(),
                certificate.applicationId(),
                e
            );
            return false;
        }
    }

    private boolean notifyClaimedCertificate(ClientCertificate certificate) {
        try {
            var environment = environmentCrudService.get(certificate.environmentId());
            triggerNotificationDomainService.triggerApplicationNotification(
                environment.getOrganizationId(),
                environment.getId(),
                new CertificateExpiryApplicationHookContext(certificate.applicationId(), certificate.id())
            );
            return true;
        } catch (Exception e) {
            log.error("Failed to notify certificate expiry for [{}] on application [{}]", certificate.id(), certificate.applicationId(), e);
            return false;
        }
    }

    private void releaseClaim(ClientCertificate certificate, int claimedDays) {
        try {
            clientCertificateCrudService.restoreDaysToExpirationOnLastNotification(
                certificate.id(),
                claimedDays,
                certificate.daysToExpirationOnLastNotification()
            );
        } catch (Exception e) {
            log.error(
                "Failed to release certificate expiry notification for [{}] on application [{}]",
                certificate.id(),
                certificate.applicationId(),
                e
            );
        }
    }

    private static Integer matchingLeadDay(ClientCertificate certificate, Instant now, List<Integer> daysBeforeExpiry, Duration window) {
        Date expiry = certificate.notificationExpiry();
        if (expiry == null || window == null || window.isNegative() || window.isZero()) {
            return null;
        }
        long expiryMs = expiry.toInstant().toEpochMilli();
        long windowMs = window.toMillis();
        Integer lastNotified = certificate.daysToExpirationOnLastNotification();
        return daysBeforeExpiry
            .stream()
            .filter(days -> days != null && days > 0)
            .filter(days -> lastNotified == null || lastNotified > days)
            .sorted(Comparator.reverseOrder())
            .filter(days -> {
                long start = now.toEpochMilli() + Duration.ofDays(days).toMillis();
                return expiryMs >= start && expiryMs < start + windowMs;
            })
            .findFirst()
            .orElse(null);
    }

    public record Input(List<Integer> daysBeforeExpiry, Duration window, Instant now) {
        public Input {
            Objects.requireNonNull(now, "now must not be null");
        }
    }

    public record Output(int notified) {}
}
