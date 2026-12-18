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
import io.gravitee.apim.core.application_certificate.domain_service.CnReservationChecker;
import io.gravitee.apim.core.application_certificate.domain_service.FederatedMtlsCertificateRulesDomainService;
import io.gravitee.apim.core.application_certificate.model.ClientCertificate;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus;
import io.gravitee.apim.core.application_certificate.model.FederatedMtlsCertificateFlag;
import io.gravitee.apim.core.application_certificate.model.FederatedMtlsCertificateRules;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.plan.crud_service.PlanCrudService;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.query_service.SubscriptionQueryService;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.rest.api.model.v4.plan.PlanSecurityType;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@CustomLog
@RequiredArgsConstructor
@Service
public class FederatedMtlsCertificateRulesDomainServiceImpl implements FederatedMtlsCertificateRulesDomainService {

    private static final Set<String> FLAGGED_STATUSES = Set.of("PENDING", "ACCEPTED", "PAUSED");

    private final PlanCrudService planCrudService;
    private final SubscriptionQueryService subscriptionQueryService;
    private final ClientCertificateCrudService clientCertificateCrudService;
    private final CnReservationChecker cnReservationChecker;

    @Override
    public Optional<String> checkSubscribe(String planId, String applicationId) {
        if (!isFederatedMtls(planCrudService.getById(planId))) {
            return Optional.empty();
        }
        var certificates = liveCertificates(applicationId);
        var now = TimeProvider.instantNow();
        var violations = new ArrayList<>(FederatedMtlsCertificateRules.subscribeViolations(certificates, now));
        var commonName = FederatedMtlsCertificateRules.sharedCommonName(certificates, now);
        if (violations.isEmpty()) {
            commonName.flatMap(cn -> reservationViolation(applicationId, cn)).ifPresent(violations::add);
        }
        if (!violations.isEmpty()) {
            var message = "Subscribing to a federated mTLS plan is refused: " + String.join("; ", violations);
            throw new ValidationDomainException(message, Map.of("applicationId", applicationId, "planId", planId));
        }
        return commonName;
    }

    @Override
    public Optional<FederatedMtlsCertificateFlag> certificateFlag(String planId, String applicationId) {
        // A read: a subscription whose plan is gone shows no flag rather than failing
        if (!planCrudService.findById(planId).map(this::isFederatedMtls).orElse(false)) {
            return Optional.empty();
        }
        return FederatedMtlsCertificateRules.certificateFlag(
            recordedCommonName(applicationId),
            allCertificates(applicationId),
            TimeProvider.instantNow()
        );
    }

    @Override
    public Optional<FederatedMtlsCertificateFlag> subscriptionCertificateFlag(
        String subscriptionId,
        String status,
        String planId,
        String applicationId
    ) {
        if (status == null || !FLAGGED_STATUSES.contains(status)) {
            return Optional.empty();
        }
        try {
            return certificateFlag(planId, applicationId);
        } catch (RuntimeException e) {
            log.warn("Unable to compute the certificate flag of subscription {}: {}", subscriptionId, e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    @Override
    public boolean hasValidCertificate(String applicationId) {
        return FederatedMtlsCertificateRules.certificateFlag(
            recordedCommonName(applicationId),
            allCertificates(applicationId),
            TimeProvider.instantNow()
        )
            .map(flag -> flag.type() != FederatedMtlsCertificateFlag.Type.NO_VALID_CERTIFICATE)
            .orElse(true);
    }

    /**
     * The CN recorded on the application's federated mTLS subscriptions, {@code null} when none records one yet.
     */
    private String recordedCommonName(String applicationId) {
        return recordedCommonName(federatedMtlsSubscriptions(applicationId)).orElse(null);
    }

    private static Optional<String> recordedCommonName(List<SubscriptionEntity> subscriptions) {
        return subscriptions.stream().map(SubscriptionEntity::getFederatedMtlsCommonName).filter(Objects::nonNull).findFirst();
    }

    private List<ClientCertificate> allCertificates(String applicationId) {
        return clientCertificateCrudService.findByApplicationIdAndStatuses(applicationId, ClientCertificateStatus.values());
    }

    @Override
    public List<String> writeViolations(
        String applicationId,
        Collection<ClientCertificate> before,
        Collection<ClientCertificate> after,
        Collection<ClientCertificate> created,
        Collection<ClientCertificate> redated
    ) {
        var subscriptions = federatedMtlsSubscriptions(applicationId);
        if (subscriptions.isEmpty()) {
            return List.of();
        }
        var applicationCommonName = applicationCommonName(applicationId, subscriptions);
        var violations = new ArrayList<>(
            FederatedMtlsCertificateRules.writeViolations(applicationCommonName, before, after, created, redated, TimeProvider.instantNow())
        );
        // A reservation never refuses the application its own CN; any other CN is already refused when the
        // application's CN is known.
        Stream.concat(created.stream(), redated.stream())
            .map(certificate -> FederatedMtlsCertificateRules.commonName(certificate.subject()))
            .flatMap(Optional::stream)
            .filter(cn -> !FederatedMtlsCertificateRules.sameCommonName(cn, applicationCommonName))
            .distinct()
            .map(cn -> reservationViolation(applicationId, cn))
            .flatMap(Optional::stream)
            .forEach(violations::add);
        return violations;
    }

    /**
     * The CN recorded on the application's federated mTLS subscriptions when they were created. A subscription
     * without one falls back to the CN shared by the active and scheduled certificates.
     */
    private String applicationCommonName(String applicationId, List<SubscriptionEntity> subscriptions) {
        return recordedCommonName(subscriptions)
            .or(() -> FederatedMtlsCertificateRules.sharedCommonName(liveCertificates(applicationId), TimeProvider.instantNow()))
            .orElse(null);
    }

    private Optional<String> reservationViolation(String applicationId, String commonName) {
        if (!cnReservationChecker.isReservedByAnotherApplication(applicationId, commonName)) {
            return Optional.empty();
        }
        return Optional.of(
            String.format(
                "the CN '%s' is reserved by another application in the Solace organization; an environment admin can release it",
                commonName
            )
        );
    }

    private List<ClientCertificate> liveCertificates(String applicationId) {
        return clientCertificateCrudService.findByApplicationIdAndStatuses(
            applicationId,
            ClientCertificateStatus.ACTIVE,
            ClientCertificateStatus.ACTIVE_WITH_END,
            ClientCertificateStatus.SCHEDULED
        );
    }

    private List<SubscriptionEntity> federatedMtlsSubscriptions(String applicationId) {
        var subscriptions = subscriptionQueryService.findActiveByApplicationIdAndPlanSecurityTypes(
            applicationId,
            List.of(PlanSecurityType.MTLS.name())
        );
        if (subscriptions.isEmpty()) {
            return List.of();
        }
        var federatedMtlsPlanIds = planCrudService
            .findByIds(subscriptions.stream().map(SubscriptionEntity::getPlanId).distinct().toList())
            .stream()
            .filter(this::isFederatedMtls)
            .map(Plan::getId)
            .toList();
        return subscriptions
            .stream()
            .filter(subscription -> federatedMtlsPlanIds.contains(subscription.getPlanId()))
            .toList();
    }

    private boolean isFederatedMtls(Plan plan) {
        return plan.isFederated() && plan.getFederatedPlanDefinition().isMtls();
    }
}
