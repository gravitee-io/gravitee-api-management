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
package io.gravitee.apim.core.notification.domain_service;

import io.gravitee.apim.core.notification.model.Recipient;
import io.gravitee.apim.core.notification.model.hook.ApiHookContext;
import io.gravitee.apim.core.notification.model.hook.ApiProductHookContext;
import io.gravitee.apim.core.notification.model.hook.ApplicationHookContext;
import io.gravitee.apim.core.notification.model.hook.portal.PortalHookContext;
import java.util.List;

public interface TriggerNotificationDomainService {
    void triggerApiNotification(String organizationId, String environmentId, final ApiHookContext context);

    void triggerApiSubscriptionNotification(String organizationId, String environmentId, String referenceId, ApiHookContext context);

    /**
     * Notifies the API as {@link #triggerApiNotification} does, and its primary owner too, on the portal and by email, whatever
     * the notification settings of the API.
     */
    void triggerApiNotificationToPrimaryOwner(String organizationId, String environmentId, ApiHookContext context);

    void triggerApiProductNotification(String organizationId, String environmentId, ApiProductHookContext context);

    void triggerApplicationNotification(String organizationId, String environmentId, final ApplicationHookContext context);

    void triggerApplicationNotification(
        String organizationId,
        String environmentId,
        final ApplicationHookContext context,
        List<Recipient> additionalRecipients
    );

    void triggerPortalNotification(String organizationId, String environmentId, final PortalHookContext context);

    /** Also sends the notification to these recipients, on top of the ones configured for the hook. */
    void triggerPortalNotification(String organizationId, String environmentId, PortalHookContext context, List<Recipient> recipients);
}
