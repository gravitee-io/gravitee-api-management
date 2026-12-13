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

import io.gravitee.apim.core.application_certificate.crud_service.ClientCertificateCrudService;
import io.gravitee.apim.core.application_certificate.domain_service.ClientCertificateDomainService;
import io.gravitee.apim.core.application_certificate.domain_service.FederatedMtlsCertificateRulesDomainService;
import io.gravitee.apim.core.application_certificate.domain_service.MtlsSubscriptionSyncDomainService;
import io.gravitee.apim.core.application_certificate.exception.InvalidGracePeriodException;
import io.gravitee.apim.core.application_certificate.model.ClientCertificate;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.common.utils.TimeProvider;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Map;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Implementation of ClientCertificateDomainService.
 *
 * @author GraviteeSource Team
 */
@CustomLog
@RequiredArgsConstructor
@Service
public class ClientCertificateDomainServiceImpl implements ClientCertificateDomainService {

    private final ClientCertificateCrudService clientCertificateCrudService;
    private final MtlsSubscriptionSyncDomainService mtlsSubscriptionSyncDomainService;
    private final FederatedMtlsCertificateRulesDomainService federatedMtlsCertificateRulesDomainService;

    @Override
    public ClientCertificate create(String applicationId, ClientCertificate certificate, Date currentCertificateEndsAt) {
        log.debug("Creating client certificate for application [{}]", applicationId);
        var before = currentCertificates(applicationId);
        var after = new ArrayList<>(before);
        after.add(certificate);
        checkFederatedMtlsRules(applicationId, before, after, List.of(certificate), List.of());
        List<ClientCertificate> ended = currentCertificateEndsAt != null
            ? endActiveCertificates(applicationId, certificate, currentCertificateEndsAt)
            : List.of();
        var created = clientCertificateCrudService.create(applicationId, certificate);
        recheckFederatedMtlsRules(applicationId, before, after, List.of(certificate), List.of(), () -> {
            clientCertificateCrudService.delete(created.id());
            ended.forEach(original -> clientCertificateCrudService.update(original.id(), original));
        });
        federatedMtlsCertificateRulesDomainService.recordCertificates(applicationId, List.of(created));
        mtlsSubscriptionSyncDomainService.updateActiveMTLSSubscriptions(applicationId);
        return created;
    }

    private List<ClientCertificate> endActiveCertificates(String applicationId, ClientCertificate replacement, Date endsAt) {
        var activeCertificates = clientCertificateCrudService.findByApplicationIdAndStatuses(
            applicationId,
            ClientCertificateStatus.ACTIVE,
            ClientCertificateStatus.ACTIVE_WITH_END
        );
        if (activeCertificates.isEmpty()) {
            return List.of();
        }
        validateGracePeriod(applicationId, replacement, activeCertificates, endsAt);
        var ended = activeCertificates
            .stream()
            // An end date set earlier by an administrator is kept: the grace period never extends a certificate.
            .filter(active -> active.endsAt() == null || active.endsAt().after(endsAt))
            .toList();
        ended.forEach(active -> {
            log.debug("Ending client certificate [{}] of application [{}] for its replacement", active.id(), applicationId);
            clientCertificateCrudService.update(active.id(), new ClientCertificate(active.name(), active.startsAt(), endsAt));
        });
        return ended;
    }

    private static void validateGracePeriod(
        String applicationId,
        ClientCertificate replacement,
        List<ClientCertificate> activeCertificates,
        Date endsAt
    ) {
        var now = TimeProvider.instantNow();
        if (endsAt.toInstant().isBefore(now)) {
            throw InvalidGracePeriodException.inThePast(applicationId);
        }
        if (replacement.startsAt() != null && endsAt.before(replacement.startsAt())) {
            throw InvalidGracePeriodException.beforeTheNewCertificateStarts(applicationId);
        }
        // Only the most recent certificate bounds the date: an older one that expires sooner, or a certificate that has
        // already expired, must not prevent the rotation.
        activeCertificates
            .stream()
            .max(Comparator.comparing(ClientCertificate::createdAt))
            .map(ClientCertificate::certificateExpiration)
            .filter(expiration -> expiration.toInstant().isAfter(now) && endsAt.after(expiration))
            .ifPresent(expiration -> {
                throw InvalidGracePeriodException.afterTheCurrentCertificateExpires(applicationId);
            });
    }

    @Override
    public ClientCertificate update(String certificateId, ClientCertificate certificate) {
        log.debug("Updating client certificate [{}]", certificateId);
        var existing = clientCertificateCrudService.findById(certificateId);
        var redated = new ClientCertificate(
            existing.id(),
            existing.crossId(),
            existing.applicationId(),
            certificate.name(),
            certificate.startsAt(),
            certificate.endsAt(),
            existing.createdAt(),
            existing.updatedAt(),
            existing.certificate(),
            existing.certificateExpiration(),
            existing.subject(),
            existing.issuer(),
            existing.fingerprint(),
            existing.environmentId(),
            existing.status()
        );
        var before = currentCertificates(existing.applicationId());
        var after = new ArrayList<>(
            before
                .stream()
                .filter(c -> !c.id().equals(certificateId))
                .toList()
        );
        after.add(redated);
        checkFederatedMtlsRules(existing.applicationId(), before, after, List.of(), List.of(redated));
        var updated = clientCertificateCrudService.update(certificateId, certificate);
        recheckFederatedMtlsRules(existing.applicationId(), before, after, List.of(), List.of(redated), () ->
            clientCertificateCrudService.update(certificateId, existing)
        );
        mtlsSubscriptionSyncDomainService.updateActiveMTLSSubscriptions(updated.applicationId());
        return updated;
    }

    @Override
    public void delete(String applicationId, String certificateId) {
        log.debug("Deleting client certificate [{}] for application [{}]", certificateId, applicationId);
        mtlsSubscriptionSyncDomainService.validateCertificateRemoval(applicationId, certificateId);
        clientCertificateCrudService.delete(certificateId);
        mtlsSubscriptionSyncDomainService.updateActiveMTLSSubscriptions(applicationId);
    }

    private List<ClientCertificate> currentCertificates(String applicationId) {
        return clientCertificateCrudService.findByApplicationIdAndStatuses(
            applicationId,
            ClientCertificateStatus.ACTIVE,
            ClientCertificateStatus.ACTIVE_WITH_END,
            ClientCertificateStatus.SCHEDULED
        );
    }

    /**
     * Runs the same rules once the certificate is stored: a federated mTLS subscription stored between the first check and
     * the write is seen now, as the subscribe re-checks the certificates once its subscription is stored. On a violation
     * the write is undone.
     */
    private void recheckFederatedMtlsRules(
        String applicationId,
        List<ClientCertificate> before,
        List<ClientCertificate> after,
        List<ClientCertificate> created,
        List<ClientCertificate> redated,
        Runnable undo
    ) {
        try {
            checkFederatedMtlsRules(applicationId, before, after, created, redated);
        } catch (ValidationDomainException e) {
            undo.run();
            throw e;
        }
    }

    private void checkFederatedMtlsRules(
        String applicationId,
        List<ClientCertificate> before,
        List<ClientCertificate> after,
        List<ClientCertificate> created,
        List<ClientCertificate> redated
    ) {
        var violations = federatedMtlsCertificateRulesDomainService.writeViolations(applicationId, before, after, created, redated);
        if (!violations.isEmpty()) {
            throw new ValidationDomainException(
                "Certificate refused by the federated mTLS rules: " + String.join("; ", violations),
                Map.of("applicationId", applicationId)
            );
        }
    }
}
