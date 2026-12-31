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
package io.gravitee.apim.core.federated_subscription_status.domain_service;

import static io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata.HELD_NOTICE_SENT_AT;
import static io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata.HELD_REASON;

import io.gravitee.apim.core.DomainService;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.notification.model.hook.FederatedMtlsApprovalHeldApiHookContext;
import io.gravitee.apim.core.notification.model.hook.FederatedMtlsApprovalHeldApplicationHookContext;
import io.gravitee.apim.core.subscription.crud_service.SubscriptionCrudService;
import io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata;
import io.gravitee.common.utils.TimeProvider;
import java.util.Map;
import lombok.RequiredArgsConstructor;

/**
 * Tells the API owner and the application owner, once, that a federated mTLS approval is still held after the notice
 * delay.
 */
@DomainService
@RequiredArgsConstructor
public class HeldApprovalNoticeDomainService {

    /** The reason told to the application owner: the detailed reason is about the API provider's setup. */
    public static final String APPLICATION_OWNER_HOLD_REASON = "it waits for the API provider";

    private final SubscriptionCrudService subscriptionCrudService;
    private final FederatedAccessProperties federatedAccessProperties;
    private final FederatedOwnersNoticeDomainService federatedOwnersNoticeDomainService;

    public void noticeIfHeldForLong(String organizationId, Api api, String subscriptionId) {
        var current = subscriptionCrudService.get(subscriptionId);
        var heldSince = FederatedSubscriptionMetadata.heldSince(current.getMetadata());
        if (!current.isPending() || heldSince.isEmpty() || FederatedSubscriptionMetadata.has(current, HELD_NOTICE_SENT_AT)) {
            return;
        }
        var now = TimeProvider.instantNow();
        if (now.isBefore(heldSince.get().plus(federatedAccessProperties.heldApprovalNotice()))) {
            return;
        }
        // Marked before sending, so a notice that fails is not sent again at each sync
        subscriptionCrudService.update(
            FederatedSubscriptionMetadata.with(current, Map.of(HELD_NOTICE_SENT_AT, String.valueOf(now.toEpochMilli())))
        );
        federatedOwnersNoticeDomainService.tell(
            organizationId,
            api,
            new FederatedMtlsApprovalHeldApiHookContext(
                api.getId(),
                current.getApplicationId(),
                current.getPlanId(),
                current.getId(),
                current.getMetadata().get(HELD_REASON)
            ),
            new FederatedMtlsApprovalHeldApplicationHookContext(
                current.getApplicationId(),
                api.getId(),
                current.getPlanId(),
                current.getId(),
                APPLICATION_OWNER_HOLD_REASON
            )
        );
    }
}
