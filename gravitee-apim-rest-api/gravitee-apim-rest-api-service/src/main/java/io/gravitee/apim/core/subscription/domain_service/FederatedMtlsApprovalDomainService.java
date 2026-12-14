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
package io.gravitee.apim.core.subscription.domain_service;

import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import java.util.Date;

/**
 * Everything that must hold before the subscribe command of a federated mTLS approval is sent.
 */
public interface FederatedMtlsApprovalDomainService {
    /**
     * Runs the certificate and CN checks, then the approval gate, then reserves the CN for the application and records the
     * approval in flight on that reservation, for a bounded time.
     *
     * @return the CN to send, reserved in the provider organization of the plan; pass it to {@link #finish(Approval)}
     *     once the provider answered, whatever the answer
     * @throws io.gravitee.apim.core.subscription.exception.FederatedMtlsApprovalHeldException when the gate holds the
     *     approval after every check passed: the CN stays reserved for the application, nothing is sent
     * @throws io.gravitee.apim.core.exception.ValidationDomainException when a check refuses the approval: nothing is sent
     *     and the subscription stays pending
     */
    Approval prepare(SubscriptionEntity subscription, Plan plan, AuditInfo auditInfo);

    /**
     * Ends the approval in flight. A failure leaves it to its time bound. When nothing was sent, the reservation this
     * approval created ends too, and the reservation of a held approval it took is not sent again; any other
     * reservation that existed before is left as it was.
     */
    void finish(Approval approval, boolean sent);

    /**
     * @param reservationCreated whether this approval created the reservation
     * @param reservationUpdatedAt when this approval last wrote the reservation
     * @param reservationHeldBefore whether this approval took the reservation of a held approval, not sent until then
     */
    record Approval(
        String organizationId,
        String commonName,
        String reservationId,
        Date approvalInFlightUntil,
        boolean reservationCreated,
        Date reservationUpdatedAt,
        boolean reservationHeldBefore
    ) {}
}
