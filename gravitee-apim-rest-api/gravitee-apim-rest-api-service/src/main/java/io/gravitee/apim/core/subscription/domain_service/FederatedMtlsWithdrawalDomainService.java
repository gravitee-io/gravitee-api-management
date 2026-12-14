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

import io.gravitee.apim.core.subscription.exception.FederatedWithdrawalRefusedException;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import java.util.Optional;

/**
 * The withdrawal, or the reject, of a pending federated mTLS subscription: no command is sent to the agent.
 */
public interface FederatedMtlsWithdrawalDomainService {
    String REFUSED = "Withdrawing or rejecting the federated mTLS subscription is refused: ";

    /** Why the withdrawal of this pending subscription is refused now, if it is: an approval sending its CN is in flight. */
    Optional<String> withdrawalRefusal(SubscriptionEntity pending);

    /**
     * @throws FederatedWithdrawalRefusedException while an approval sending its CN is in flight
     */
    default void checkWithdrawalAllowed(SubscriptionEntity pending) {
        withdrawalRefusal(pending).ifPresent(reason -> {
            throw new FederatedWithdrawalRefusedException(pending.getId(), REFUSED + reason);
        });
    }

    /**
     * Once the subscription is stored as rejected: marks it as possibly subscribed when an approval became in flight
     * meanwhile, hands a subscription whose subscribe command was sent to the leftover watch, and otherwise ends the
     * reservation of a held approval.
     *
     * @return the rejected subscription as stored
     */
    SubscriptionEntity afterWithdrawal(SubscriptionEntity rejected);

    /**
     * Ends the reservation of a held approval whose hold ends without a send, unless another pending subscription of the
     * application shares its CN. A reservation already sent is left as it is.
     */
    void endHold(SubscriptionEntity subscription);
}
