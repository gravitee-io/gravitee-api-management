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

import io.gravitee.apim.core.cn_reservation.domain_service.CnReservationDomainService;
import io.gravitee.apim.core.cn_reservation.model.CnReservation;
import io.gravitee.apim.core.cn_reservation.query_service.CnApprovalInFlightQueryService;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.plan.crud_service.PlanCrudService;
import io.gravitee.apim.core.subscription.crud_service.SubscriptionCrudService;
import io.gravitee.apim.core.subscription.domain_service.FederatedMtlsWithdrawalDomainService;
import io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.query_service.SubscriptionQueryService;
import io.gravitee.apim.core.subscription.service_provider.FederatedSubscribeLeftoverWatch;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.rest.api.model.v4.plan.PlanSecurityType;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class FederatedMtlsWithdrawalDomainServiceImpl implements FederatedMtlsWithdrawalDomainService {

    static final String APPROVAL_IN_FLIGHT =
        "Withdrawing or rejecting the federated mTLS subscription is refused: an approval sending its CN is in flight, retry once the agent has answered";

    private final CnReservationDomainService cnReservationDomainService;
    private final CnApprovalInFlightQueryService cnApprovalInFlightQueryService;
    private final PlanCrudService planCrudService;
    private final SubscriptionCrudService subscriptionCrudService;
    private final SubscriptionQueryService subscriptionQueryService;
    private final FederatedSubscribeLeftoverWatch federatedSubscribeLeftoverWatch;

    @Override
    public void checkWithdrawalAllowed(SubscriptionEntity pending) {
        var commonName = pending.getFederatedMtlsCommonName();
        if (commonName == null) {
            return;
        }
        organizationOf(pending)
            .filter(organizationId -> cnApprovalInFlightQueryService.isInFlight(organizationId, commonName))
            .ifPresent(organizationId -> {
                throw new ValidationDomainException(APPROVAL_IN_FLIGHT, Map.of("subscriptionId", pending.getId()));
            });
    }

    @Override
    public SubscriptionEntity afterWithdrawal(SubscriptionEntity rejected) {
        var commonName = rejected.getFederatedMtlsCommonName();
        if (commonName == null) {
            return rejected;
        }
        var organizationId = organizationOf(rejected);
        var stored = rejected;
        // An approval that read the subscription as pending before it was rejected may have sent its command since.
        if (
            !FederatedSubscriptionMetadata.has(stored, FederatedSubscriptionMetadata.SUBSCRIBE_COMMAND_SENT_AT) &&
            organizationId.isPresent() &&
            cnApprovalInFlightQueryService.isInFlight(organizationId.get(), commonName)
        ) {
            stored = markSubscribeCommandMaybeSent(rejected.getId(), organizationId.get());
            if (stored.getStatus() != SubscriptionEntity.Status.REJECTED) {
                // The approval won: the subscription is accepted with the access it created.
                return stored;
            }
        }
        if (FederatedSubscriptionMetadata.has(stored, FederatedSubscriptionMetadata.SUBSCRIBE_COMMAND_SENT_AT)) {
            federatedSubscribeLeftoverWatch.watchRejectedAfterSubscribe(stored);
            return stored;
        }
        organizationId
            .filter(organization -> !hasOtherPendingSubscriptionWithCommonName(rejected, organization))
            .ifPresent(organization -> cnReservationDomainService.endHeld(organization, rejected.getApplicationId(), commonName));
        return stored;
    }

    private SubscriptionEntity markSubscribeCommandMaybeSent(String subscriptionId, String organizationId) {
        var current = subscriptionCrudService.get(subscriptionId);
        if (current.getStatus() != SubscriptionEntity.Status.REJECTED) {
            return current;
        }
        return subscriptionCrudService.update(
            FederatedSubscriptionMetadata.with(
                current,
                Map.of(
                    FederatedSubscriptionMetadata.SUBSCRIBE_COMMAND_SENT_AT,
                    String.valueOf(TimeProvider.instantNow().toEpochMilli()),
                    FederatedSubscriptionMetadata.SUBSCRIBE_COMMAND_ORGANIZATION_ID,
                    organizationId
                )
            )
        );
    }

    /** The reservation of a held approval is shared by the application's pending subscriptions with that CN there. */
    private boolean hasOtherPendingSubscriptionWithCommonName(SubscriptionEntity rejected, String organizationId) {
        return subscriptionQueryService
            .findActiveByApplicationIdAndPlanSecurityTypes(rejected.getApplicationId(), List.of(PlanSecurityType.MTLS.name()))
            .stream()
            .filter(other -> !other.getId().equals(rejected.getId()))
            .filter(SubscriptionEntity::isPending)
            .filter(other -> CnReservation.collide(rejected.getFederatedMtlsCommonName(), other.getFederatedMtlsCommonName()))
            .anyMatch(other -> organizationOf(other).filter(organizationId::equals).isPresent());
    }

    private Optional<String> organizationOf(SubscriptionEntity subscription) {
        return planCrudService
            .findById(subscription.getPlanId())
            .filter(plan -> plan.isFederated() && plan.getFederatedPlanDefinition().isMtls())
            .flatMap(cnReservationDomainService::organizationOf);
    }
}
