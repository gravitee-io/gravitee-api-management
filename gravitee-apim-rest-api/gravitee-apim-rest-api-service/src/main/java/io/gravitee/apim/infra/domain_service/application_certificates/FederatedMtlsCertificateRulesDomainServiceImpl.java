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
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@RequiredArgsConstructor
@Service
public class FederatedMtlsCertificateRulesDomainServiceImpl implements FederatedMtlsCertificateRulesDomainService {

    private final PlanCrudService planCrudService;
    private final SubscriptionQueryService subscriptionQueryService;
    private final ClientCertificateCrudService clientCertificateCrudService;
    private final CnReservationChecker cnReservationChecker;

    @Override
    public void checkSubscribe(String planId, String applicationId) {
        if (!isFederatedMtls(planCrudService.getById(planId))) {
            return;
        }
        var certificates = clientCertificateCrudService.findByApplicationIdAndStatuses(
            applicationId,
            ClientCertificateStatus.ACTIVE,
            ClientCertificateStatus.ACTIVE_WITH_END,
            ClientCertificateStatus.SCHEDULED
        );
        var violations = new ArrayList<>(FederatedMtlsCertificateRules.subscribeViolations(certificates, TimeProvider.instantNow()));
        if (violations.isEmpty()) {
            violations.addAll(reservationViolations(applicationId, certificates));
        }
        if (!violations.isEmpty()) {
            var message = "Subscribing to a federated mTLS plan is refused: " + String.join("; ", violations);
            throw new ValidationDomainException(message, Map.of("applicationId", applicationId, "planId", planId));
        }
    }

    @Override
    public Optional<FederatedMtlsCertificateFlag> certificateFlag(String planId, String applicationId) {
        // A read: a subscription whose plan is gone shows no flag rather than failing
        if (!planCrudService.findById(planId).map(this::isFederatedMtls).orElse(false)) {
            return Optional.empty();
        }
        return FederatedMtlsCertificateRules.certificateFlag(allCertificates(applicationId), TimeProvider.instantNow());
    }

    @Override
    public boolean hasValidCertificate(String applicationId) {
        return FederatedMtlsCertificateRules.certificateFlag(allCertificates(applicationId), TimeProvider.instantNow())
            .map(flag -> flag.type() != FederatedMtlsCertificateFlag.Type.NO_VALID_CERTIFICATE)
            .orElse(true);
    }

    private List<ClientCertificate> allCertificates(String applicationId) {
        return clientCertificateCrudService.findByApplicationIdAndStatuses(applicationId, ClientCertificateStatus.values());
    }

    @Override
    public List<String> writeViolations(
        String applicationId,
        Collection<ClientCertificate> before,
        Collection<ClientCertificate> after,
        Collection<ClientCertificate> written
    ) {
        if (!hasFederatedMtlsSubscription(applicationId)) {
            return List.of();
        }
        var violations = new ArrayList<>(FederatedMtlsCertificateRules.writeViolations(before, after, written, TimeProvider.instantNow()));
        violations.addAll(reservationViolations(applicationId, written));
        return violations;
    }

    private List<String> reservationViolations(String applicationId, Collection<ClientCertificate> certificates) {
        return certificates
            .stream()
            .map(certificate -> FederatedMtlsCertificateRules.commonName(certificate.subject()))
            .flatMap(Optional::stream)
            .distinct()
            .filter(commonName -> cnReservationChecker.isReservedByAnotherApplication(applicationId, commonName))
            .map(commonName ->
                String.format(
                    "the CN '%s' is reserved by another application in the Solace organization; an environment admin can release it",
                    commonName
                )
            )
            .toList();
    }

    private boolean hasFederatedMtlsSubscription(String applicationId) {
        var planIds = subscriptionQueryService
            .findActiveByApplicationIdAndPlanSecurityTypes(applicationId, List.of(PlanSecurityType.MTLS.name()))
            .stream()
            .map(SubscriptionEntity::getPlanId)
            .distinct()
            .toList();
        return !planIds.isEmpty() && planCrudService.findByIds(planIds).stream().anyMatch(this::isFederatedMtls);
    }

    private boolean isFederatedMtls(Plan plan) {
        return plan.isFederated() && plan.getFederatedPlanDefinition().isMtls();
    }
}
