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
import io.gravitee.apim.core.plan.crud_service.PlanCrudService;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.query_service.SubscriptionQueryService;
import io.gravitee.rest.api.model.v4.plan.PlanSecurityType;
import java.util.List;
import java.util.Optional;

final class PendingFederatedMtlsSubscriptions {

    private PendingFederatedMtlsSubscriptions() {}

    /**
     * Whether another pending subscription of the application, on a federated mTLS plan of the organization, has the CN:
     * the reservation of a held approval is shared by all of them.
     */
    static boolean hasOtherWithCommonName(
        SubscriptionQueryService subscriptionQueryService,
        PlanCrudService planCrudService,
        CnReservationDomainService cnReservationDomainService,
        SubscriptionEntity subscription,
        String commonName,
        String organizationId
    ) {
        return subscriptionQueryService
            .findActiveByApplicationIdAndPlanSecurityTypes(subscription.getApplicationId(), List.of(PlanSecurityType.MTLS.name()))
            .stream()
            .filter(other -> !other.getId().equals(subscription.getId()))
            .filter(SubscriptionEntity::isPending)
            .filter(other -> CnReservation.collide(commonName, other.getFederatedMtlsCommonName()))
            .anyMatch(other ->
                federatedMtlsOrganizationOf(planCrudService, cnReservationDomainService, other.getPlanId())
                    .filter(organizationId::equals)
                    .isPresent()
            );
    }

    /** The Solace organization of the plan when it is a federated mTLS plan. */
    static Optional<String> federatedMtlsOrganizationOf(
        PlanCrudService planCrudService,
        CnReservationDomainService cnReservationDomainService,
        String planId
    ) {
        return planCrudService
            .findById(planId)
            .filter(plan -> plan.isFederated() && plan.getFederatedPlanDefinition().isMtls())
            .flatMap(cnReservationDomainService::organizationOf);
    }
}
