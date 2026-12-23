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
package io.gravitee.apim.infra.notification;

import io.gravitee.apim.core.membership.model.PrimaryOwnerEntity;
import io.gravitee.apim.core.notification.domain_service.TriggerNotificationDomainService;
import io.gravitee.apim.core.notification.model.ApiNotificationTemplateData;
import io.gravitee.apim.core.notification.model.Recipient;
import io.gravitee.apim.core.notification.model.hook.ApiHookContext;
import io.gravitee.apim.core.notification.model.hook.ApiProductHookContext;
import io.gravitee.apim.core.notification.model.hook.ApplicationHookContext;
import io.gravitee.apim.core.notification.model.hook.portal.PortalHookContext;
import io.gravitee.apim.infra.notification.internal.TemplateDataFetcher;
import io.gravitee.rest.api.service.NotifierService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.notification.ApplicationHook;
import io.gravitee.rest.api.service.notification.NotificationParamsBuilder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Implementation of the TriggerNotificationDomainService interface using APIM "legacy" notification system.
 */
@Service
@CustomLog
@RequiredArgsConstructor
public class TriggerNotificationDomainServiceFacadeImpl implements TriggerNotificationDomainService {

    private final NotifierService notifierService;
    private final TemplateDataFetcher templateDataFetcher;

    @Override
    public void triggerApiNotification(String organizationId, String environmentId, ApiHookContext context) {
        triggerApiHookNotification(organizationId, environmentId, context.getReferenceId(), context);
    }

    @Override
    public void triggerApiSubscriptionNotification(
        String organizationId,
        String environmentId,
        String referenceId,
        ApiHookContext context
    ) {
        triggerApiHookNotification(organizationId, environmentId, referenceId, context);
    }

    private void triggerApiHookNotification(
        String organizationId,
        String environmentId,
        String notifierReferenceId,
        ApiHookContext context
    ) {
        var executionContext = new ExecutionContext(organizationId, environmentId);
        var notificationParameters = templateDataFetcher.fetchData(organizationId, context);
        notifierService.trigger(executionContext, context.getHook(), notifierReferenceId, notificationParameters);
    }

    @Override
    public void triggerApiNotificationToPrimaryOwner(String organizationId, String environmentId, ApiHookContext context) {
        var notificationParameters = templateDataFetcher.fetchData(organizationId, context);
        notifierService.trigger(
            new ExecutionContext(organizationId, environmentId),
            context.getHook(),
            context.getReferenceId(),
            notificationParameters,
            primaryOwnerRecipients(notificationParameters)
        );
    }

    /** A group primary owner gets the email only: a portal notification goes to a user. */
    static List<Recipient> primaryOwnerRecipients(Map<String, Object> notificationParameters) {
        if (!(notificationParameters.get("api") instanceof ApiNotificationTemplateData api) || api.getPrimaryOwner() == null) {
            return List.of();
        }
        var owner = api.getPrimaryOwner();
        var recipients = new ArrayList<Recipient>();
        if (owner.getEmail() != null) {
            recipients.add(Recipient.email(owner.getEmail()));
        }
        if (PrimaryOwnerEntity.Type.USER.name().equals(owner.getType())) {
            recipients.add(Recipient.portalUser(owner.getId()));
        }
        return recipients;
    }

    @Override
    public void triggerApiProductNotification(String organizationId, String environmentId, ApiProductHookContext context) {
        var executionContext = new ExecutionContext(organizationId, environmentId);
        var notificationParameters = templateDataFetcher.fetchData(organizationId, context);
        notifierService.trigger(executionContext, context.getHook(), context.getApiProductId(), notificationParameters);
    }

    @Override
    public void triggerApplicationNotification(String organizationId, String environmentId, ApplicationHookContext context) {
        triggerApplicationNotification(organizationId, environmentId, context, Collections.emptyList());
    }

    @Override
    public void triggerApplicationNotification(
        String organizationId,
        String environmentId,
        ApplicationHookContext context,
        List<Recipient> additionalRecipients
    ) {
        var notificationParameters = templateDataFetcher.fetchData(organizationId, context);
        if (
            context.getHook() instanceof ApplicationHook applicationHook && missingCertificateData(applicationHook, notificationParameters)
        ) {
            log.warn(
                "Skipping application notification {} for {} because the certificate data is missing",
                context.getHook().name(),
                context.getApplicationId()
            );
            return;
        }
        notifierService.trigger(
            new ExecutionContext(organizationId, environmentId),
            context.getHook(),
            context.getApplicationId(),
            notificationParameters,
            additionalRecipients
        );
    }

    @Override
    public void triggerPortalNotification(String organizationId, String environmentId, PortalHookContext context) {
        var notificationParameters = templateDataFetcher.fetchData(organizationId, context);
        notifierService.trigger(new ExecutionContext(organizationId, environmentId), context.getHook(), notificationParameters);
    }

    @Override
    public void triggerPortalNotification(
        String organizationId,
        String environmentId,
        PortalHookContext context,
        List<Recipient> recipients
    ) {
        var notificationParameters = templateDataFetcher.fetchData(organizationId, context);
        notifierService.trigger(new ExecutionContext(organizationId, environmentId), context.getHook(), notificationParameters, recipients);
    }

    private static boolean missingCertificateData(ApplicationHook hook, Map<String, Object> notificationParameters) {
        return switch (hook) {
            case CSR_UPLOAD, CERTIFICATE_UPLOADED, CERTIFICATE_EXPIRY -> !notificationParameters.containsKey(
                NotificationParamsBuilder.PARAM_CLIENT_CERTIFICATE
            );
            default -> false;
        };
    }
}
