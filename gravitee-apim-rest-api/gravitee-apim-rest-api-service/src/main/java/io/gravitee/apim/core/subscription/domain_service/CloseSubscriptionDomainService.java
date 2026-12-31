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

import com.fasterxml.jackson.annotation.JsonUnwrapped;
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
import io.gravitee.apim.core.federated_subscription_status.crud_service.FederatedSubscriptionStatusCrudService;
import io.gravitee.apim.core.federated_subscription_status.domain_service.DeletionWarningDomainService;
import io.gravitee.apim.core.integration.exception.IntegrationAgentRefusedException;
import io.gravitee.apim.core.integration.service_provider.IntegrationAgent;
import io.gravitee.apim.core.notification.domain_service.TriggerNotificationDomainService;
import io.gravitee.apim.core.notification.model.hook.SubscriptionClosedApiHookContext;
import io.gravitee.apim.core.notification.model.hook.SubscriptionClosedApiProductHookContext;
import io.gravitee.apim.core.notification.model.hook.SubscriptionClosedApplicationHookContext;
import io.gravitee.apim.core.subscription.crud_service.SubscriptionCrudService;
import io.gravitee.apim.core.subscription.exception.FederatedCloseRefusedException;
import io.gravitee.apim.core.subscription.model.DeletionWarning;
import io.gravitee.apim.core.subscription.model.FederatedAccessRequest;
import io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.model.SubscriptionReferenceType;
import io.gravitee.apim.core.subscription.query_service.SolaceNotFoundQueryService;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.definition.model.federation.FederatedApi;
import io.gravitee.rest.api.model.context.OriginContext;
import io.gravitee.rest.api.service.common.ExecutionContext;
import jakarta.inject.Inject;
import java.time.ZonedDateTime;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import lombok.CustomLog;

@CustomLog
@DomainService
public class CloseSubscriptionDomainService {

    public static final String CLOSED_IN_GRAVITEE_ONLY_WARNING = "Access at the provider may remain: remove it there";
    static final int MAX_REASON_LENGTH = 500;
    private static final Pattern CONTROL_CHARACTERS = Pattern.compile("\\p{Cntrl}");
    static final String NOT_FOUND_REASON =
        "Solace reports this access as not found: recreate it in Solace, or close the subscription in Gravitee only";

    private final SubscriptionCrudService subscriptionCrudService;
    private final RejectSubscriptionDomainService rejectSubscriptionDomainService;
    private final TriggerNotificationDomainService triggerNotificationDomainService;
    private final AuditDomainService auditDomainService;
    private final ApplicationCrudService applicationCrudService;
    private final RevokeApiKeyDomainService revokeApiKeyDomainService;
    private final ApiCrudService apiCrudService;
    private final IntegrationAgent integrationAgent;
    // Until a read of the provider feeds it, every access counts as found.
    private SolaceNotFoundQueryService solaceNotFoundQueryService = subscription -> false;
    // Null until wired: nothing then stores the provider status of an access.
    private FederatedSubscriptionStatusCrudService federatedSubscriptionStatusCrudService;
    // Null until wired: a close then warns on nothing.
    private DeletionWarningDomainService deletionWarningDomainService;

    public static final String METADATA_CLOSED_WITH_OLD_AGENT = FederatedSubscriptionMetadata.CLOSED_WITH_OLD_AGENT;
    public static final String METADATA_CLOSED_WITH_OLD_AGENT_CLIENT_ID = FederatedSubscriptionMetadata.CLOSED_WITH_OLD_AGENT_CLIENT_ID;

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

    /** Why a close of this subscription is refused before anything is sent, when the provider reported its access missing. */
    public Optional<String> notFoundRefusal(SubscriptionEntity subscription) {
        return solaceNotFoundQueryService.isNotFound(subscription) ? Optional.of(NOT_FOUND_REASON) : Optional.empty();
    }

    /** Why the close, a reject, of this pending subscription is refused now, if it is. */
    public Optional<String> pendingCloseRefusal(SubscriptionEntity pending) {
        return rejectSubscriptionDomainService.rejectRefusal(pending);
    }

    @Inject
    public void setSolaceNotFoundQueryService(SolaceNotFoundQueryService solaceNotFoundQueryService) {
        this.solaceNotFoundQueryService = solaceNotFoundQueryService;
    }

    @Inject
    public void setFederatedSubscriptionStatusCrudService(FederatedSubscriptionStatusCrudService federatedSubscriptionStatusCrudService) {
        this.federatedSubscriptionStatusCrudService = federatedSubscriptionStatusCrudService;
    }

    @Inject
    public void setDeletionWarningDomainService(DeletionWarningDomainService deletionWarningDomainService) {
        this.deletionWarningDomainService = deletionWarningDomainService;
    }

    /** A closed subscription, with the broker username deletion warning of its close. */
    public record Closed(SubscriptionEntity subscription, DeletionWarning deletionWarning) {}

    public SubscriptionEntity closeSubscription(String subscriptionId, AuditInfo auditInfo) {
        return closeWithWarning(subscriptionId, auditInfo).subscription();
    }

    public Closed closeWithWarning(String subscriptionId, AuditInfo auditInfo) {
        return closeWithWarning(subscriptionCrudService.get(subscriptionId), auditInfo);
    }

    public Closed closeWithWarning(SubscriptionEntity subscription, AuditInfo auditInfo) {
        return closeWithWarning(subscription, findSubscribedApi(subscription), auditInfo);
    }

    public SubscriptionEntity closeSubscription(String subscriptionId, Api api, AuditInfo auditInfo) {
        var subscription = subscriptionCrudService.get(subscriptionId);
        return closeSubscription(subscription, api, auditInfo);
    }

    public SubscriptionEntity closeSubscription(SubscriptionEntity subscription, AuditInfo auditInfo) {
        return closeWithWarning(subscription, auditInfo).subscription();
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
        return closeWithWarning(subscription, api, auditInfo).subscription();
    }

    private Closed closeWithWarning(SubscriptionEntity subscription, Api api, AuditInfo auditInfo) {
        log.debug("Close subscription {}", subscription.getId());

        return switch (subscription.getStatus()) {
            case ACCEPTED, PAUSED -> closeAcceptedOrPausedSubscription(subscription, api, auditInfo);
            case PENDING -> new Closed(rejectSubscription(subscription, auditInfo), DeletionWarning.NONE);
            case CLOSED, REJECTED -> new Closed(subscription, DeletionWarning.NONE);
        };
    }

    private Closed closeAcceptedOrPausedSubscription(SubscriptionEntity subscriptionEntity, Api api, AuditInfo auditInfo) {
        boolean isApiProduct = SubscriptionReferenceType.API_PRODUCT.equals(subscriptionEntity.getReferenceType());

        // Handle federated API unsubscribe (only for API subscriptions)
        if (!isApiProduct && api != null) {
            var definition = api.getApiDefinitionValue();
            if (
                definition instanceof FederatedApi federatedApi &&
                api.getOriginContext() instanceof
                    OriginContext.Integration(Object ignored, String integrationId, Object ignored1, Object ignored2)
            ) {
                return closeConfirmedByIntegration(subscriptionEntity, integrationId, federatedApi, auditInfo);
            }
        }

        return new Closed(storeClose(subscriptionEntity, subscriptionEntity.close(), auditInfo), DeletionWarning.NONE);
    }

    /**
     * The subscription is closed only once the agent confirmed that the provider removed its access. The close request is
     * recorded before the command is sent, and stays recorded unless the command was refused before being sent: an error
     * reply does not tell whether the provider removed the access.
     */
    private Closed closeConfirmedByIntegration(
        SubscriptionEntity subscriptionEntity,
        String integrationId,
        FederatedApi federatedApi,
        AuditInfo auditInfo
    ) {
        // A later read would complete a recorded close of an access already reported missing: refused before recording it.
        if (solaceNotFoundQueryService.isNotFound(subscriptionEntity)) {
            createAudit(
                subscriptionEntity,
                new AuditedCloseRefusal(subscriptionEntity, NOT_FOUND_REASON, null),
                auditInfo,
                SubscriptionAuditEvent.SUBSCRIPTION_CLOSE_REFUSED
            );
            throw new FederatedCloseRefusedException(subscriptionEntity.getId(), NOT_FOUND_REASON);
        }
        var warning = deletionWarningDomainService == null ? DeletionWarning.NONE : deletionWarningDomainService.of(subscriptionEntity);
        var requested = subscriptionCrudService.update(
            FederatedSubscriptionMetadata.with(
                subscriptionEntity,
                Map.of(FederatedSubscriptionMetadata.CLOSE_REQUESTED_AT, String.valueOf(TimeProvider.instantNow().toEpochMilli()))
            )
        );
        try {
            integrationAgent.unsubscribe(integrationId, federatedApi, requested).blockingAwait();
        } catch (RuntimeException e) {
            throw refuseClose(requested, subscriptionEntity, integrationId, e, warning, auditInfo);
        }
        var closed = FederatedSubscriptionMetadata.without(requested, FederatedSubscriptionMetadata.CLOSE_REQUESTED_AT).close();
        if (integrationAgent.closesWithOldAgent(integrationId)) {
            closed = labelClosedWithOldAgent(closed);
        }
        var closedEntity = accessRemoved(
            storeClose(subscriptionEntity, closed, auditInfo, SubscriptionAuditEvent.SUBSCRIPTION_CLOSED, warning)
        );
        return new Closed(closedEntity, warning);
    }

    private FederatedCloseRefusedException refuseClose(
        SubscriptionEntity requested,
        SubscriptionEntity beforeRequest,
        String integrationId,
        RuntimeException failure,
        DeletionWarning warning,
        AuditInfo auditInfo
    ) {
        var reason = refusalReason(failure.getMessage());
        log.warn("The agent of integration {} did not confirm the close of subscription {}: {}", integrationId, requested.getId(), reason);
        var stored = requested;
        // A refusal before sending puts back the request of an earlier attempt that was sent, or none: after a send, the
        // provider may still remove the access.
        if (failure instanceof IntegrationAgentRefusedException) {
            var earlierRequest = FederatedSubscriptionMetadata.has(beforeRequest, FederatedSubscriptionMetadata.CLOSE_REQUESTED_AT)
                ? beforeRequest.getMetadata().get(FederatedSubscriptionMetadata.CLOSE_REQUESTED_AT)
                : null;
            stored = subscriptionCrudService.update(
                earlierRequest == null
                    ? FederatedSubscriptionMetadata.without(requested, FederatedSubscriptionMetadata.CLOSE_REQUESTED_AT)
                    : FederatedSubscriptionMetadata.with(
                        requested,
                        Map.of(FederatedSubscriptionMetadata.CLOSE_REQUESTED_AT, earlierRequest)
                    )
            );
        }
        createAudit(
            requested,
            new AuditedCloseRefusal(stored, reason, warning.present() ? warning : null),
            auditInfo,
            SubscriptionAuditEvent.SUBSCRIPTION_CLOSE_REFUSED
        );
        return new FederatedCloseRefusedException(requested.getId(), reason);
    }

    /** The provider's reason as callers and audits get it: one line, at most {@value #MAX_REASON_LENGTH} characters. */
    static String refusalReason(String message) {
        var reason = message == null ? "" : CONTROL_CHARACTERS.matcher(message).replaceAll(" ").strip();
        if (reason.isEmpty()) {
            return "no reason given";
        }
        return reason.length() > MAX_REASON_LENGTH ? reason.substring(0, MAX_REASON_LENGTH) : reason;
    }

    /**
     * Completes a close whose request is recorded, once the provider was read without the access: the agent removed it
     * before its answer was lost. Any other subscription is returned as is.
     */
    public SubscriptionEntity completeRequestedClose(String subscriptionId, AuditInfo auditInfo) {
        var subscription = subscriptionCrudService.get(subscriptionId);
        if (
            !FederatedSubscriptionMetadata.has(subscription, FederatedSubscriptionMetadata.CLOSE_REQUESTED_AT) ||
            (subscription.getStatus() != SubscriptionEntity.Status.ACCEPTED && subscription.getStatus() != SubscriptionEntity.Status.PAUSED)
        ) {
            return subscription;
        }
        return accessRemoved(
            storeClose(
                subscription,
                FederatedSubscriptionMetadata.without(subscription, FederatedSubscriptionMetadata.CLOSE_REQUESTED_AT).close(),
                auditInfo
            )
        );
    }

    /** A subscription closed in Gravitee only is no longer watched: its failed reads stop counting. */
    private void unwatched(SubscriptionEntity closed) {
        if (federatedSubscriptionStatusCrudService != null) {
            federatedSubscriptionStatusCrudService
                .findBySubscriptionId(closed.getId())
                .ifPresent(status -> federatedSubscriptionStatusCrudService.update(status.unwatched(Date.from(TimeProvider.instantNow()))));
        }
    }

    /** The provider removed the access: its last read status no longer holds anything, such as its common name, in the provider. */
    private SubscriptionEntity accessRemoved(SubscriptionEntity closed) {
        if (federatedSubscriptionStatusCrudService != null) {
            federatedSubscriptionStatusCrudService.delete(closed.getId());
        }
        return closed;
    }

    /**
     * Closes an accepted or paused federated subscription whose access the provider reports rejected or revoked: nothing is sent
     * to the agent, a recorded close request is dropped, and the close is audited apart from a user's close. Any other
     * subscription is returned as is.
     */
    public SubscriptionEntity closeByProvider(String subscriptionId, String reason, AuditInfo auditInfo) {
        var subscription = subscriptionCrudService.get(subscriptionId);
        if (
            subscription.getStatus() != SubscriptionEntity.Status.ACCEPTED && subscription.getStatus() != SubscriptionEntity.Status.PAUSED
        ) {
            return subscription;
        }
        var closed = FederatedSubscriptionMetadata.without(subscription, FederatedSubscriptionMetadata.CLOSE_REQUESTED_AT)
            .close()
            .toBuilder()
            .reasonMessage(reason)
            .build();
        return storeClose(subscription, closed, auditInfo, SubscriptionAuditEvent.SUBSCRIPTION_CLOSED_BY_PROVIDER);
    }

    /**
     * Closes an accepted or paused federated subscription without the provider: labelled, so what it created there can be
     * found and removed, and audited with the acknowledgement and the access requests to remove.
     */
    public SubscriptionEntity closeInGraviteeOnly(
        SubscriptionEntity subscription,
        List<FederatedAccessRequest> accessRequests,
        AuditInfo auditInfo
    ) {
        var closed = subscriptionCrudService.update(
            FederatedSubscriptionMetadata.with(
                FederatedSubscriptionMetadata.without(subscription, FederatedSubscriptionMetadata.CLOSE_REQUESTED_AT),
                Map.of(FederatedSubscriptionMetadata.CLOSED_IN_GRAVITEE_ONLY, "true")
            ).close()
        );
        triggerNotifications(closed, auditInfo);
        createAudit(
            subscription,
            new AuditedCloseInGraviteeOnly(closed, true, accessRequests),
            closed.getUpdatedAt(),
            auditInfo,
            SubscriptionAuditEvent.SUBSCRIPTION_CLOSED_IN_GRAVITEE_ONLY
        );
        revokeApiKeys(subscription, auditInfo);
        unwatched(closed);
        return closed;
    }

    /** Audits that the caller acknowledged the access of this subscription may remain in the provider when deleting it. */
    public void auditLeftoverAcknowledged(SubscriptionEntity leftover, FederatedAccessRequest accessRequest, AuditInfo auditInfo) {
        createAudit(
            leftover,
            new AuditedCloseInGraviteeOnly(leftover, true, List.of(accessRequest)),
            TimeProvider.now(),
            auditInfo,
            SubscriptionAuditEvent.SUBSCRIPTION_LEFTOVER_ACKNOWLEDGED
        );
    }

    /** The audited value of a close in Gravitee only, or of an acknowledged leftover. */
    record AuditedCloseInGraviteeOnly(
        @JsonUnwrapped SubscriptionEntity subscription,
        boolean acknowledged,
        List<FederatedAccessRequest> accessRequests
    ) {}

    private SubscriptionEntity storeClose(SubscriptionEntity subscriptionEntity, SubscriptionEntity closed, AuditInfo auditInfo) {
        return storeClose(subscriptionEntity, closed, auditInfo, SubscriptionAuditEvent.SUBSCRIPTION_CLOSED);
    }

    private SubscriptionEntity storeClose(
        SubscriptionEntity subscriptionEntity,
        SubscriptionEntity closed,
        AuditInfo auditInfo,
        SubscriptionAuditEvent event
    ) {
        return storeClose(subscriptionEntity, closed, auditInfo, event, DeletionWarning.NONE);
    }

    private SubscriptionEntity storeClose(
        SubscriptionEntity subscriptionEntity,
        SubscriptionEntity closed,
        AuditInfo auditInfo,
        SubscriptionAuditEvent event,
        DeletionWarning warning
    ) {
        var closedSubscriptionEntity = subscriptionCrudService.update(FederatedSubscriptionMetadata.withoutExpiredCloseRefusal(closed));

        triggerNotifications(closedSubscriptionEntity, auditInfo);

        if (warning.present()) {
            createAudit(
                subscriptionEntity,
                new AuditedClose(closedSubscriptionEntity, warning),
                closedSubscriptionEntity.getUpdatedAt(),
                auditInfo,
                event
            );
        } else {
            createAudit(subscriptionEntity, closedSubscriptionEntity, auditInfo, event);
        }

        revokeApiKeys(subscriptionEntity, auditInfo);

        return closedSubscriptionEntity;
    }

    /** The audited value of a close that may delete the broker username on Message VPNs. */
    record AuditedClose(@JsonUnwrapped SubscriptionEntity subscription, DeletionWarning deletionWarning) {}

    /**
     * The audited value of a refused close: the subscription as stored, why the agent did not confirm, and the warning of
     * the attempt when a request was made and the close may delete the broker username.
     */
    record AuditedCloseRefusal(@JsonUnwrapped SubscriptionEntity subscription, String closeRefusal, DeletionWarning deletionWarning) {}

    /**
     * The close may have missed an access request created under an earlier client id: kept so it can be searched for once
     * the agent reports recorded identities.
     */
    private static SubscriptionEntity labelClosedWithOldAgent(SubscriptionEntity closed) {
        var label = new HashMap<String, String>();
        label.put(METADATA_CLOSED_WITH_OLD_AGENT, "true");
        if (closed.getClientId() != null) {
            label.put(METADATA_CLOSED_WITH_OLD_AGENT_CLIENT_ID, closed.getClientId());
        }
        return FederatedSubscriptionMetadata.with(closed, label);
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
        createAudit(subscriptionEntity, updatedSubscription, updatedSubscription.getUpdatedAt(), auditInfo, event);
    }

    private void createAudit(
        SubscriptionEntity subscriptionEntity,
        AuditedCloseRefusal refusal,
        AuditInfo auditInfo,
        SubscriptionAuditEvent event
    ) {
        createAudit(subscriptionEntity, refusal, TimeProvider.now(), auditInfo, event);
    }

    private void createAudit(
        SubscriptionEntity subscriptionEntity,
        Object updatedSubscription,
        ZonedDateTime createdAt,
        AuditInfo auditInfo,
        SubscriptionAuditEvent event
    ) {
        String referenceId = subscriptionEntity.referenceIdOrApiId();
        boolean isApiProduct = SubscriptionReferenceType.API_PRODUCT == subscriptionEntity.getReferenceType();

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
