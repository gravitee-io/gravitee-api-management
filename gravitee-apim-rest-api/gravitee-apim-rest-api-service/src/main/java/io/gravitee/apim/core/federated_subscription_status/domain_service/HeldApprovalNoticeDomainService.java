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
import io.gravitee.apim.core.membership.domain_service.ApiPrimaryOwnerDomainService;
import io.gravitee.apim.core.membership.domain_service.ApplicationPrimaryOwnerDomainService;
import io.gravitee.apim.core.membership.exception.ApiPrimaryOwnerNotFoundException;
import io.gravitee.apim.core.membership.model.PrimaryOwnerEntity;
import io.gravitee.apim.core.notification.domain_service.TriggerNotificationDomainService;
import io.gravitee.apim.core.notification.model.Recipient;
import io.gravitee.apim.core.notification.model.hook.FederatedMtlsApprovalHeldApiHookContext;
import io.gravitee.apim.core.notification.model.hook.FederatedMtlsApprovalHeldApplicationHookContext;
import io.gravitee.apim.core.subscription.crud_service.SubscriptionCrudService;
import io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.common.utils.TimeProvider;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;

/**
 * Tells the API owner and the application owner, once, that a federated mTLS approval is still held after the notice
 * delay.
 */
@DomainService
@CustomLog
@RequiredArgsConstructor
public class HeldApprovalNoticeDomainService {

    /** The reason told to the application owner: the detailed reason is about the API provider's setup. */
    public static final String APPLICATION_OWNER_HOLD_REASON = "it waits for the API provider";

    private final SubscriptionCrudService subscriptionCrudService;
    private final FederatedAccessProperties federatedAccessProperties;
    private final TriggerNotificationDomainService triggerNotificationDomainService;
    private final ApiPrimaryOwnerDomainService apiPrimaryOwnerDomainService;
    private final ApplicationPrimaryOwnerDomainService applicationPrimaryOwnerDomainService;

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
        var apiOwnerTold = tellApiOwner(organizationId, api, current);
        tellApplicationOwner(organizationId, api, current, apiOwnerTold);
    }

    private boolean tellApiOwner(String organizationId, Api api, SubscriptionEntity held) {
        try {
            triggerNotificationDomainService.triggerApiNotificationToPrimaryOwner(
                organizationId,
                api.getEnvironmentId(),
                new FederatedMtlsApprovalHeldApiHookContext(
                    api.getId(),
                    held.getApplicationId(),
                    held.getPlanId(),
                    held.getId(),
                    held.getMetadata().get(HELD_REASON)
                )
            );
            return true;
        } catch (RuntimeException e) {
            log.warn("Failed to tell the API owner that the federated mTLS approval of subscription {} is held", held.getId(), e);
            return false;
        }
    }

    private void tellApplicationOwner(String organizationId, Api api, SubscriptionEntity held, boolean apiOwnerTold) {
        try {
            var applicationOwner = applicationPrimaryOwnerDomainService.getApplicationPrimaryOwner(organizationId, held.getApplicationId());
            triggerNotificationDomainService.triggerApplicationNotification(
                organizationId,
                api.getEnvironmentId(),
                new FederatedMtlsApprovalHeldApplicationHookContext(
                    held.getApplicationId(),
                    api.getId(),
                    held.getPlanId(),
                    held.getId(),
                    APPLICATION_OWNER_HOLD_REASON
                ),
                applicationOwnerRecipients(organizationId, api, applicationOwner, apiOwnerTold)
            );
        } catch (RuntimeException e) {
            log.warn("Failed to tell the application owner that the federated mTLS approval of subscription {} is held", held.getId(), e);
        }
    }

    /**
     * Email and portal notice, like the API owner. Once per person: an application owner already told as the API owner, at
     * the same address, is not told again. A group owner gets the email only: a portal notice goes to a user.
     */
    private List<Recipient> applicationOwnerRecipients(
        String organizationId,
        Api api,
        PrimaryOwnerEntity applicationOwner,
        boolean apiOwnerTold
    ) {
        var email = applicationOwner.email();
        if (apiOwnerTold && email != null && email.equalsIgnoreCase(apiOwnerEmail(organizationId, api))) {
            return List.of();
        }
        var recipients = new ArrayList<Recipient>();
        if (email != null && !email.isBlank()) {
            recipients.add(Recipient.email(email));
        }
        if (applicationOwner.type() == PrimaryOwnerEntity.Type.USER) {
            recipients.add(Recipient.portalUser(applicationOwner.id()));
        }
        return recipients;
    }

    private String apiOwnerEmail(String organizationId, Api api) {
        try {
            return apiPrimaryOwnerDomainService.getApiPrimaryOwner(organizationId, api.getId()).email();
        } catch (ApiPrimaryOwnerNotFoundException e) {
            return null;
        }
    }
}
