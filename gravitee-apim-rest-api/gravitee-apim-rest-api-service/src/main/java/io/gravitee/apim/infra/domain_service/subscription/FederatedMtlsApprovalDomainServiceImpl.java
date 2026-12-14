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
package io.gravitee.apim.infra.domain_service.subscription;

import io.gravitee.apim.core.application_certificate.domain_service.FederatedMtlsCertificateRulesDomainService;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.cn_reservation.crud_service.CnReservationCrudService;
import io.gravitee.apim.core.cn_reservation.domain_service.CnReservationDomainService;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.federated_subscription_status.domain_service.FederatedAccessProperties;
import io.gravitee.apim.core.plan.crud_service.PlanCrudService;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.subscription.crud_service.SubscriptionCrudService;
import io.gravitee.apim.core.subscription.domain_service.FederatedMtlsApprovalDomainService;
import io.gravitee.apim.core.subscription.domain_service.FederatedMtlsApprovalRule;
import io.gravitee.apim.core.subscription.exception.FederatedMtlsApprovalHeldException;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.query_service.SubscriptionQueryService;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.rest.api.model.v4.plan.PlanSecurityType;
import java.time.Duration;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.CustomLog;
import org.springframework.stereotype.Service;

@CustomLog
@Service
public class FederatedMtlsApprovalDomainServiceImpl implements FederatedMtlsApprovalDomainService {

    static final String REFUSED = "Approving the federated mTLS subscription is refused: ";
    static final String HELD = "Approving the federated mTLS subscription is held: ";

    /**
     * How long an approval stays in flight at most: longer than the subscribe command's reply timeout, so the record only
     * outlives the approval when the node dies before clearing it.
     */
    static final Duration APPROVAL_IN_FLIGHT_BOUND = FederatedAccessProperties.SUBSCRIBE_REPLY_BOUND;

    private final FederatedMtlsCertificateRulesDomainService certificateRulesDomainService;
    private final CnReservationDomainService cnReservationDomainService;
    private final CnReservationCrudService cnReservationCrudService;
    private final SubscriptionQueryService subscriptionQueryService;
    private final SubscriptionCrudService subscriptionCrudService;
    private final PlanCrudService planCrudService;
    private final List<FederatedMtlsApprovalRule> approvalRules;

    public FederatedMtlsApprovalDomainServiceImpl(
        FederatedMtlsCertificateRulesDomainService certificateRulesDomainService,
        CnReservationDomainService cnReservationDomainService,
        CnReservationCrudService cnReservationCrudService,
        SubscriptionQueryService subscriptionQueryService,
        SubscriptionCrudService subscriptionCrudService,
        PlanCrudService planCrudService,
        List<FederatedMtlsApprovalRule> approvalRules
    ) {
        this.certificateRulesDomainService = certificateRulesDomainService;
        this.cnReservationDomainService = cnReservationDomainService;
        this.cnReservationCrudService = cnReservationCrudService;
        this.subscriptionQueryService = subscriptionQueryService;
        this.subscriptionCrudService = subscriptionCrudService;
        this.planCrudService = planCrudService;
        this.approvalRules = approvalRules;
    }

    @Override
    public Approval prepare(SubscriptionEntity subscription, Plan plan, AuditInfo auditInfo) {
        var applicationId = subscription.getApplicationId();
        var recordedCommonName = subscription.getFederatedMtlsCommonName();
        var commonName = certificateRulesDomainService.checkSubscribe(plan.getId(), applicationId, auditInfo).orElse(null);
        if (recordedCommonName == null) {
            throw refused(subscription, "no CN was recorded when the application subscribed: it must subscribe again");
        }
        if (!recordedCommonName.equals(commonName)) {
            throw refused(
                subscription,
                String.format(
                    "the application's certificates have the CN '%s', not the CN '%s' recorded when it subscribed",
                    commonName,
                    recordedCommonName
                )
            );
        }
        if (!certificateRulesDomainService.hasValidCertificate(applicationId)) {
            throw refused(
                subscription,
                String.format("no certificate of the application is within its validity: add one with the CN '%s'", commonName)
            );
        }

        var organizationId = cnReservationDomainService
            .organizationOf(plan)
            .orElseThrow(() -> refused(subscription, "no Solace organization is recorded for the integration"));
        otherRegistrationCommonName(subscription, organizationId, commonName).ifPresent(registrationCommonName -> {
            throw refused(
                subscription,
                String.format(
                    "the application's registration in this Solace organization still holds the CN '%s'; that CN frees once the registration is removed after the application's last mTLS close",
                    registrationCommonName
                )
            );
        });

        for (var rule : approvalRules) {
            var holdReason = rule.holdReason(subscription, plan);
            if (holdReason.isPresent()) {
                // Every other check passed: the CN stays reserved for the application while the approval waits.
                cnReservationDomainService.reserveHeld(organizationId, applicationId, subscription.getEnvironmentId(), commonName);
                // A reject that ran before the reservation existed could not end it.
                if (!subscriptionCrudService.get(subscription.getId()).isPending()) {
                    if (
                        !PendingFederatedMtlsSubscriptions.hasOtherWithCommonName(
                            subscriptionQueryService,
                            planCrudService,
                            cnReservationDomainService,
                            subscription,
                            commonName,
                            organizationId
                        )
                    ) {
                        cnReservationDomainService.endHeld(organizationId, applicationId, commonName);
                    }
                    throw refused(subscription, "it was withdrawn or rejected meanwhile");
                }
                throw new FederatedMtlsApprovalHeldException(HELD, holdReason.get(), subscription.getId());
            }
        }

        var reserved = cnReservationDomainService.reserve(organizationId, applicationId, subscription.getEnvironmentId(), commonName);
        var reservation = reserved.reservation();
        var now = TimeProvider.instantNow();
        var inFlightUntil = Date.from(now.plus(APPROVAL_IN_FLIGHT_BOUND));
        // Updating the reservation makes a "Release CN" that read it before fail; one that ran meanwhile removed it.
        if (!cnReservationCrudService.markApprovalInFlight(reservation.id(), inFlightUntil, Date.from(now))) {
            throw refused(subscription, String.format("the reservation of the CN '%s' was released meanwhile: approve again", commonName));
        }
        return new Approval(
            organizationId,
            commonName,
            reservation.id(),
            inFlightUntil,
            reserved.created(),
            Date.from(now),
            reserved.heldBefore()
        );
    }

    @Override
    public void finish(Approval approval, boolean sent) {
        if (!sent && approval.reservationCreated()) {
            endCreatedReservation(approval);
        }
        if (!sent && approval.reservationHeldBefore()) {
            putBackHeldReservation(approval);
        }
        try {
            cnReservationCrudService.clearApprovalInFlight(approval.reservationId());
        } catch (RuntimeException e) {
            log.warn(
                "Failed to clear the approval in flight on CN reservation {}; it ends at {}",
                approval.reservationId(),
                approval.approvalInFlightUntil(),
                e
            );
        }
    }

    private void endCreatedReservation(Approval approval) {
        try {
            // Unchanged since this approval wrote it: no other approval took it meanwhile.
            cnReservationCrudService.deleteIfUnchanged(approval.reservationId(), approval.reservationUpdatedAt());
        } catch (RuntimeException e) {
            log.warn("Failed to end CN reservation {}, created by an approval that sent nothing", approval.reservationId(), e);
        }
    }

    private void putBackHeldReservation(Approval approval) {
        try {
            // Back to a held reservation, which ends with its hold; unchanged: no other approval took it meanwhile.
            cnReservationCrudService.markUnsentIfUnchanged(
                approval.reservationId(),
                approval.reservationUpdatedAt(),
                Date.from(TimeProvider.instantNow())
            );
        } catch (RuntimeException e) {
            log.warn("Failed to mark CN reservation {} as not sent, after an approval that sent nothing", approval.reservationId(), e);
        }
    }

    /**
     * The CN Gravitee recorded for the application's registration in the organization: the one of its other pending,
     * accepted or paused federated mTLS subscriptions on plans of that organization, this one included.
     */
    private Optional<String> otherRegistrationCommonName(SubscriptionEntity subscription, String organizationId, String commonName) {
        return subscriptionQueryService
            .findActiveByApplicationIdAndPlanSecurityTypes(subscription.getApplicationId(), List.of(PlanSecurityType.MTLS.name()))
            .stream()
            .filter(other -> !other.getId().equals(subscription.getId()))
            .filter(other -> other.getFederatedMtlsCommonName() != null && !other.getFederatedMtlsCommonName().equals(commonName))
            .filter(other -> isFederatedMtlsPlanOf(other.getPlanId(), organizationId))
            .map(SubscriptionEntity::getFederatedMtlsCommonName)
            .findFirst();
    }

    private boolean isFederatedMtlsPlanOf(String planId, String organizationId) {
        return PendingFederatedMtlsSubscriptions.federatedMtlsOrganizationOf(planCrudService, cnReservationDomainService, planId)
            .filter(organizationId::equals)
            .isPresent();
    }

    private static ValidationDomainException refused(SubscriptionEntity subscription, String reason) {
        return new ValidationDomainException(REFUSED + reason, Map.of("subscriptionId", subscription.getId()));
    }
}
