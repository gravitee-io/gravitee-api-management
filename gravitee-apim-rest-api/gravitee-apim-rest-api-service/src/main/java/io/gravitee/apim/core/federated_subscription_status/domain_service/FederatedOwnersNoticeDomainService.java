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

import io.gravitee.apim.core.DomainService;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.membership.domain_service.ApiPrimaryOwnerDomainService;
import io.gravitee.apim.core.membership.domain_service.ApplicationPrimaryOwnerDomainService;
import io.gravitee.apim.core.membership.exception.ApiPrimaryOwnerNotFoundException;
import io.gravitee.apim.core.membership.model.PrimaryOwnerEntity;
import io.gravitee.apim.core.notification.domain_service.TriggerNotificationDomainService;
import io.gravitee.apim.core.notification.model.Recipient;
import io.gravitee.apim.core.notification.model.hook.ApiHookContext;
import io.gravitee.apim.core.notification.model.hook.ApplicationHookContext;
import java.util.ArrayList;
import java.util.List;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;

/** Tells the API owner and the application owner about a federated subscription. A notice that fails is only logged. */
@DomainService
@CustomLog
@RequiredArgsConstructor
public class FederatedOwnersNoticeDomainService {

    private final TriggerNotificationDomainService triggerNotificationDomainService;
    private final ApiPrimaryOwnerDomainService apiPrimaryOwnerDomainService;
    private final ApplicationPrimaryOwnerDomainService applicationPrimaryOwnerDomainService;

    public void tell(String organizationId, Api api, ApiHookContext apiNotice, ApplicationHookContext applicationNotice) {
        var apiOwnerTold = tellApiOwner(organizationId, api, apiNotice);
        tellApplicationOwner(organizationId, api, applicationNotice, apiOwnerTold);
    }

    private boolean tellApiOwner(String organizationId, Api api, ApiHookContext notice) {
        try {
            triggerNotificationDomainService.triggerApiNotificationToPrimaryOwner(organizationId, api.getEnvironmentId(), notice);
            return true;
        } catch (RuntimeException e) {
            log.warn("Failed to send the notice {} to the owner of API {}", notice.getHook(), api.getId(), e);
            return false;
        }
    }

    private void tellApplicationOwner(String organizationId, Api api, ApplicationHookContext notice, boolean apiOwnerTold) {
        try {
            var applicationOwner = applicationPrimaryOwnerDomainService.getApplicationPrimaryOwner(
                organizationId,
                notice.getApplicationId()
            );
            triggerNotificationDomainService.triggerApplicationNotification(
                organizationId,
                api.getEnvironmentId(),
                notice,
                applicationOwnerRecipients(organizationId, api, applicationOwner, apiOwnerTold)
            );
        } catch (RuntimeException e) {
            log.warn("Failed to send the notice {} to the owner of application {}", notice.getHook(), notice.getApplicationId(), e);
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
