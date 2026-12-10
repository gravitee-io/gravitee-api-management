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

import io.gravitee.apim.core.DomainService;
import io.gravitee.apim.core.api.crud_service.ApiCrudService;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.api_key.domain_service.RevokeApiKeyDomainService;
import io.gravitee.apim.core.application.crud_service.ApplicationCrudService;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.ApiAuditLogEntity;
import io.gravitee.apim.core.audit.model.ApiProductAuditLogEntity;
import io.gravitee.apim.core.audit.model.ApplicationAuditLogEntity;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.audit.model.AuditProperties;
import io.gravitee.apim.core.audit.model.event.SubscriptionAuditEvent;
import io.gravitee.apim.core.integration.service_provider.IntegrationAgent;
import io.gravitee.apim.core.notification.domain_service.TriggerNotificationDomainService;
import io.gravitee.apim.core.notification.model.hook.SubscriptionClosedApiHookContext;
import io.gravitee.apim.core.notification.model.hook.SubscriptionClosedApiProductHookContext;
import io.gravitee.apim.core.notification.model.hook.SubscriptionClosedApplicationHookContext;
import io.gravitee.apim.core.subscription.crud_service.SubscriptionCrudService;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.model.SubscriptionReferenceType;
import io.gravitee.definition.model.federation.FederatedApi;
import io.gravitee.rest.api.model.context.OriginContext;
import io.gravitee.rest.api.service.common.ExecutionContext;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import lombok.CustomLog;

@CustomLog
@DomainService
public class CloseSubscriptionDomainService {

    private final SubscriptionCrudService subscriptionCrudService;
    private final RejectSubscriptionDomainService rejectSubscriptionDomainService;
    private final TriggerNotificationDomainService triggerNotificationDomainService;
    private final AuditDomainService auditDomainService;
    private final ApplicationCrudService applicationCrudService;
    private final RevokeApiKeyDomainService revokeApiKeyDomainService;
    private final ApiCrudService apiCrudService;
    private final IntegrationAgent integrationAgent;

    public static final String METADATA_CLOSED_WITH_OLD_AGENT = "closedWithOldAgent";
    public static final String METADATA_CLOSED_WITH_OLD_AGENT_CLIENT_ID = "closedWithOldAgentClientId";

    public CloseSubscriptionDomainService(
        SubscriptionCrudService subscriptionCrudService,
        ApplicationCrudService applicationCrudService,
        AuditDomainService auditDomainService,
        TriggerNotificationDomainService triggerNotificationDomainService,
        RejectSubscriptionDomainService rejectSubscriptionDomainService,
        RevokeApiKeyDomainService revokeApiKeyDomainService,
        ApiCrudService apiCrudService,
        IntegrationAgent integrationAgent
    ) {
        this.subscriptionCrudService = subscriptionCrudService;
        this.rejectSubscriptionDomainService = rejectSubscriptionDomainService;
        this.triggerNotificationDomainService = triggerNotificationDomainService;
        this.auditDomainService = auditDomainService;
        this.applicationCrudService = applicationCrudService;
        this.revokeApiKeyDomainService = revokeApiKeyDomainService;
        this.apiCrudService = apiCrudService;
        this.integrationAgent = integrationAgent;
    }

    public SubscriptionEntity closeSubscription(String subscriptionId, AuditInfo auditInfo) {
        var subscription = subscriptionCrudService.get(subscriptionId);
        return closeSubscription(subscription, findSubscribedApi(subscription), auditInfo);
    }

    public SubscriptionEntity closeSubscription(String subscriptionId, Api api, AuditInfo auditInfo) {
        var subscription = subscriptionCrudService.get(subscriptionId);
        return closeSubscription(subscription, api, auditInfo);
    }

    public SubscriptionEntity closeSubscription(SubscriptionEntity subscription, AuditInfo auditInfo) {
        return closeSubscription(subscription, findSubscribedApi(subscription), auditInfo);
    }

    /**
     * Closes the subscription in Gravitee only: the access the provider of a federated API granted for it is left in place.
     */
    public SubscriptionEntity closeWithoutUnsubscribingFromProvider(String subscriptionId, AuditInfo auditInfo) {
        return closeSubscription(subscriptionCrudService.get(subscriptionId), null, auditInfo);
    }

    private Api findSubscribedApi(SubscriptionEntity subscription) {
        String apiId = subscription.referenceIdOrApiId();
        if (SubscriptionReferenceType.API_PRODUCT == subscription.getReferenceType() || apiId == null) {
            return null;
        }
        return apiCrudService.findById(apiId).orElse(null);
    }

    public SubscriptionEntity closeSubscription(SubscriptionEntity subscription, Api api, AuditInfo auditInfo) {
        log.debug("Close subscription {}", subscription.getId());

        return switch (subscription.getStatus()) {
            case ACCEPTED, PAUSED -> closeAcceptedOrPausedSubscription(subscription, api, auditInfo);
            case PENDING -> rejectSubscription(subscription, auditInfo);
            case CLOSED, REJECTED -> subscription;
        };
    }

    private SubscriptionEntity closeAcceptedOrPausedSubscription(SubscriptionEntity subscriptionEntity, Api api, AuditInfo auditInfo) {
        var closed = subscriptionEntity.close();
        boolean isApiProduct = SubscriptionReferenceType.API_PRODUCT.equals(subscriptionEntity.getReferenceType());

        // Handle federated API unsubscribe (only for API subscriptions)
        if (!isApiProduct && api != null) {
            var definition = api.getApiDefinitionValue();
            if (
                definition instanceof FederatedApi federatedApi &&
                api.getOriginContext() instanceof
                    OriginContext.Integration(Object ignored, String integrationId, Object ignored1, Object ignored2)
            ) {
                integrationAgent.unsubscribe(integrationId, federatedApi, subscriptionEntity).blockingAwait();
                if (integrationAgent.closesWithOldAgent(integrationId)) {
                    closed = labelClosedWithOldAgent(closed);
                }
            }
        }

        var closedSubscriptionEntity = subscriptionCrudService.update(closed);

        triggerNotifications(closedSubscriptionEntity, auditInfo);

        createAudit(subscriptionEntity, closedSubscriptionEntity, auditInfo, SubscriptionAuditEvent.SUBSCRIPTION_CLOSED);

        revokeApiKeys(subscriptionEntity, auditInfo);

        return closedSubscriptionEntity;
    }

    /**
     * The close may have missed an access request created under an earlier client id: kept so it can be searched for once
     * the agent reports recorded identities.
     */
    private static SubscriptionEntity labelClosedWithOldAgent(SubscriptionEntity closed) {
        var metadata = closed.getMetadata() != null ? new HashMap<>(closed.getMetadata()) : new HashMap<String, String>();
        metadata.put(METADATA_CLOSED_WITH_OLD_AGENT, "true");
        if (closed.getClientId() != null) {
            metadata.put(METADATA_CLOSED_WITH_OLD_AGENT_CLIENT_ID, closed.getClientId());
        }
        return closed.toBuilder().metadata(metadata).build();
    }

    private SubscriptionEntity rejectSubscription(SubscriptionEntity subscriptionEntity, AuditInfo auditInfo) {
        boolean isApiProduct = SubscriptionReferenceType.API_PRODUCT.equals(subscriptionEntity.getReferenceType());

        if (isApiProduct) {
            var rejectedSubscriptionEntity = subscriptionEntity.rejectBy(auditInfo.actor().userId(), "Subscription has been closed.");
            var updatedSubscriptionEntity = subscriptionCrudService.update(rejectedSubscriptionEntity);
            createAudit(subscriptionEntity, updatedSubscriptionEntity, auditInfo, SubscriptionAuditEvent.SUBSCRIPTION_UPDATED);
            return updatedSubscriptionEntity;
        } else {
            return rejectSubscriptionDomainService.reject(subscriptionEntity, "Subscription has been closed.", auditInfo);
        }
    }

    private void triggerNotifications(SubscriptionEntity closedSubscriptionEntity, AuditInfo auditInfo) {
        String referenceId = closedSubscriptionEntity.referenceIdOrApiId();
        var referenceType = closedSubscriptionEntity.getReferenceType();
        if (referenceId == null) {
            log.warn(
                "Subscription {} of application {} has no API reference: the API is not notified of its closing",
                closedSubscriptionEntity.getId(),
                closedSubscriptionEntity.getApplicationId()
            );
        } else if (SubscriptionReferenceType.API_PRODUCT == referenceType) {
            triggerNotificationDomainService.triggerApiProductNotification(
                auditInfo.organizationId(),
                auditInfo.environmentId(),
                new SubscriptionClosedApiProductHookContext(
                    referenceId,
                    closedSubscriptionEntity.getApplicationId(),
                    closedSubscriptionEntity.getPlanId(),
                    closedSubscriptionEntity.getId()
                )
            );
        } else {
            triggerNotificationDomainService.triggerApiSubscriptionNotification(
                auditInfo.organizationId(),
                auditInfo.environmentId(),
                referenceId,
                new SubscriptionClosedApiHookContext(
                    referenceId,
                    closedSubscriptionEntity.getApplicationId(),
                    closedSubscriptionEntity.getPlanId(),
                    closedSubscriptionEntity.getId()
                )
            );
        }
        triggerNotificationDomainService.triggerApplicationNotification(
            auditInfo.organizationId(),
            auditInfo.environmentId(),
            new SubscriptionClosedApplicationHookContext(
                closedSubscriptionEntity.getApplicationId(),
                referenceType,
                referenceId,
                closedSubscriptionEntity.getPlanId(),
                closedSubscriptionEntity.getId()
            )
        );
    }

    private void createAudit(
        SubscriptionEntity subscriptionEntity,
        SubscriptionEntity updatedSubscription,
        AuditInfo auditInfo,
        SubscriptionAuditEvent event
    ) {
        String referenceId = subscriptionEntity.referenceIdOrApiId();
        boolean isApiProduct = SubscriptionReferenceType.API_PRODUCT == subscriptionEntity.getReferenceType();
        var createdAt = updatedSubscription.getUpdatedAt();

        if (referenceId != null && isApiProduct) {
            auditDomainService.createApiProductAuditLog(
                ApiProductAuditLogEntity.builder()
                    .actor(auditInfo.actor())
                    .organizationId(auditInfo.organizationId())
                    .environmentId(auditInfo.environmentId())
                    .apiProductId(referenceId)
                    .event(event)
                    .oldValue(subscriptionEntity)
                    .newValue(updatedSubscription)
                    .createdAt(createdAt)
                    .properties(Collections.singletonMap(AuditProperties.APPLICATION, subscriptionEntity.getApplicationId()))
                    .build()
            );
        } else if (referenceId != null) {
            auditDomainService.createApiAuditLog(
                ApiAuditLogEntity.builder()
                    .actor(auditInfo.actor())
                    .organizationId(auditInfo.organizationId())
                    .environmentId(auditInfo.environmentId())
                    .apiId(referenceId)
                    .event(event)
                    .oldValue(subscriptionEntity)
                    .newValue(updatedSubscription)
                    .createdAt(createdAt)
                    .properties(Collections.singletonMap(AuditProperties.APPLICATION, subscriptionEntity.getApplicationId()))
                    .build()
            );
        }
        auditDomainService.createApplicationAuditLog(
            ApplicationAuditLogEntity.builder()
                .organizationId(auditInfo.organizationId())
                .environmentId(auditInfo.environmentId())
                .applicationId(subscriptionEntity.getApplicationId())
                .event(event)
                .oldValue(subscriptionEntity)
                .newValue(updatedSubscription)
                .actor(auditInfo.actor())
                .createdAt(createdAt)
                .properties(referenceAuditProperties(referenceId, isApiProduct))
                .build()
        );
    }

    private void revokeApiKeys(SubscriptionEntity subscriptionEntity, AuditInfo auditInfo) {
        var application = applicationCrudService.findById(
            new ExecutionContext(auditInfo.organizationId(), auditInfo.environmentId()),
            subscriptionEntity.getApplicationId()
        );
        if (!application.hasApiKeySharedMode()) {
            revokeApiKeyDomainService.revokeAllSubscriptionsApiKeys(subscriptionEntity, auditInfo);
        }
    }

    private static Map<AuditProperties, String> referenceAuditProperties(String referenceId, boolean isApiProduct) {
        if (referenceId == null) {
            return Collections.emptyMap();
        }
        return Collections.singletonMap(isApiProduct ? AuditProperties.API_PRODUCT : AuditProperties.API, referenceId);
    }
}
