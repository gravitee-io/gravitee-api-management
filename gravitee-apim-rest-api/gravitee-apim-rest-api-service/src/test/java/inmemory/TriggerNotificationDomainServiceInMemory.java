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
package inmemory;

import io.gravitee.apim.core.notification.domain_service.TriggerNotificationDomainService;
import io.gravitee.apim.core.notification.model.Recipient;
import io.gravitee.apim.core.notification.model.hook.ApiHookContext;
import io.gravitee.apim.core.notification.model.hook.ApiProductHookContext;
import io.gravitee.apim.core.notification.model.hook.ApplicationHookContext;
import io.gravitee.apim.core.notification.model.hook.HookContext;
import io.gravitee.apim.core.notification.model.hook.portal.PortalHookContext;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class TriggerNotificationDomainServiceInMemory implements TriggerNotificationDomainService {

    public record ApplicationNotification(Recipient recipient, ApplicationHookContext context) {
        public ApplicationNotification(ApplicationHookContext context) {
            this(new Recipient("DEFAULT", "DEFAULT"), context);
        }
    }

    private final List<HookContext> hookNotifications = new ArrayList<>();
    private final List<ApplicationNotification> applicationNotifications = new ArrayList<>();
    private final List<PortalHookContext> portalNotifications = new ArrayList<>();
    private final List<PortalNotification> portalRecipients = new ArrayList<>();

    public record PortalNotification(Recipient recipient, PortalHookContext context) {}

    private final List<ApiHookContext> primaryOwnerNotifications = new ArrayList<>();
    private RuntimeException primaryOwnerNotificationFailure;

    @Override
    public void triggerApiNotification(String organizationId, String environmentId, ApiHookContext hookContext) {
        hookNotifications.add(hookContext);
    }

    @Override
    public void triggerApiSubscriptionNotification(
        String organizationId,
        String environmentId,
        String referenceId,
        ApiHookContext context
    ) {
        hookNotifications.add(context);
    }

    @Override
    public void triggerApiNotificationToPrimaryOwner(String organizationId, String environmentId, ApiHookContext context) {
        if (primaryOwnerNotificationFailure != null) {
            throw primaryOwnerNotificationFailure;
        }
        hookNotifications.add(context);
        primaryOwnerNotifications.add(context);
    }

    @Override
    public void triggerApiProductNotification(String organizationId, String environmentId, ApiProductHookContext context) {
        hookNotifications.add(context);
    }

    @Override
    public void triggerApplicationNotification(String organizationId, String environmentId, ApplicationHookContext hookContext) {
        triggerApplicationNotification(organizationId, environmentId, hookContext, Collections.emptyList());
    }

    @Override
    public void triggerApplicationNotification(
        String organizationId,
        String environmentId,
        ApplicationHookContext context,
        List<Recipient> additionalRecipients
    ) {
        applicationNotifications.add(new ApplicationNotification(context));
        additionalRecipients.forEach(recipient -> applicationNotifications.add(new ApplicationNotification(recipient, context)));
    }

    @Override
    public void triggerPortalNotification(String organizationId, String environmentId, PortalHookContext hookContext) {
        portalNotifications.add(hookContext);
    }

    @Override
    public void triggerPortalNotification(
        String organizationId,
        String environmentId,
        PortalHookContext context,
        List<Recipient> recipients
    ) {
        portalNotifications.add(context);
        recipients.forEach(recipient -> portalRecipients.add(new PortalNotification(recipient, context)));
    }

    public List<HookContext> getHookNotifications() {
        return Collections.unmodifiableList(hookNotifications);
    }

    public List<ApplicationNotification> getApplicationNotifications() {
        return Collections.unmodifiableList(applicationNotifications);
    }

    public List<PortalHookContext> getPortalNotifications() {
        return Collections.unmodifiableList(portalNotifications);
    }

    /** The portal notifications sent to recipients given by the caller. */
    public List<PortalNotification> getPortalRecipients() {
        return Collections.unmodifiableList(portalRecipients);
    }

    /** The API notifications also sent to the API's primary owner. */
    public List<ApiHookContext> getPrimaryOwnerNotifications() {
        return Collections.unmodifiableList(primaryOwnerNotifications);
    }

    /** Every later notification to an API primary owner throws this failure. */
    public void failPrimaryOwnerNotifications(RuntimeException failure) {
        primaryOwnerNotificationFailure = failure;
    }

    public void reset() {
        primaryOwnerNotificationFailure = null;
        hookNotifications.clear();
        applicationNotifications.clear();
        portalNotifications.clear();
        portalRecipients.clear();
        primaryOwnerNotifications.clear();
    }
}
