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
import io.gravitee.apim.core.api_key.domain_service.GenerateApiKeyDomainService;
import io.gravitee.apim.core.application.crud_service.ApplicationCrudService;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.ApiAuditLogEntity;
import io.gravitee.apim.core.audit.model.ApiProductAuditLogEntity;
import io.gravitee.apim.core.audit.model.ApplicationAuditLogEntity;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.audit.model.AuditProperties;
import io.gravitee.apim.core.audit.model.event.SubscriptionAuditEvent;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.integration.crud_service.IntegrationCrudService;
import io.gravitee.apim.core.integration.exception.IntegrationAgentRefusedException;
import io.gravitee.apim.core.integration.exception.IntegrationNotFoundException;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.apim.core.integration.model.IntegrationSubscription;
import io.gravitee.apim.core.integration.service_provider.IntegrationAgent;
import io.gravitee.apim.core.membership.domain_service.ApplicationPrimaryOwnerDomainService;
import io.gravitee.apim.core.metadata.crud_service.MetadataCrudService;
import io.gravitee.apim.core.metadata.model.Metadata;
import io.gravitee.apim.core.notification.domain_service.TriggerNotificationDomainService;
import io.gravitee.apim.core.notification.model.hook.SubscriptionAcceptedApiHookContext;
import io.gravitee.apim.core.notification.model.hook.SubscriptionAcceptedApiProductHookContext;
import io.gravitee.apim.core.notification.model.hook.SubscriptionAcceptedApplicationHookContext;
import io.gravitee.apim.core.notification.model.hook.SubscriptionRejectedApiHookContext;
import io.gravitee.apim.core.notification.model.hook.SubscriptionRejectedApplicationHookContext;
import io.gravitee.apim.core.plan.crud_service.PlanCrudService;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.subscription.crud_service.SubscriptionCrudService;
import io.gravitee.apim.core.subscription.exception.FederatedMtlsApprovalHeldException;
import io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.model.SubscriptionReferenceType;
import io.gravitee.apim.core.subscription.service_provider.FederatedSubscribeLeftoverWatch;
import io.gravitee.apim.core.user.crud_service.UserCrudService;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.definition.model.federation.FederatedApi;
import io.gravitee.definition.model.federation.SubscriptionParameter;
import io.gravitee.rest.api.model.context.OriginContext;
import io.reactivex.rxjava3.core.Notification;
import io.reactivex.rxjava3.core.Single;
import jakarta.inject.Inject;
import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;

@DomainService
@CustomLog
@RequiredArgsConstructor
public class AcceptSubscriptionDomainService {

    public static final String REJECT_BY_TECHNICAL_ERROR_MESSAGE =
        "A technical error prevented your subscription from being created. Please contact the API administrator for more information.";

    /** Size of the subscription reason column in the JDBC repository. */
    public static final int REJECT_REASON_MAX_LENGTH = 1024;
    /** What the consumer sees when the agent fails a federated mTLS subscribe. */
    public static final String MTLS_REJECTION_REASON = "Solace could not create the access";

    private final SubscriptionCrudService subscriptionCrudService;
    private final AuditDomainService auditDomainService;
    private final ApiCrudService apiCrudService;
    private final ApplicationCrudService applicationCrudService;
    private final PlanCrudService planCrudService;
    private final GenerateApiKeyDomainService generateApiKeyDomainService;
    private final IntegrationAgent integrationAgent;
    private final TriggerNotificationDomainService triggerNotificationDomainService;
    private final UserCrudService userCrudService;
    private final ApplicationPrimaryOwnerDomainService applicationPrimaryOwnerDomainService;
    private final MetadataCrudService metadataCrudService;
    private final IntegrationCrudService integrationCrudService;
    private FederatedMtlsApprovalDomainService federatedMtlsApprovalDomainService = new FederatedMtlsApprovalUnsupported();
    private FederatedSubscribeLeftoverWatch federatedSubscribeLeftoverWatch = rejected -> {};
    private FederatedMtlsWithdrawalDomainService federatedMtlsWithdrawalDomainService;

    @Inject
    public void setFederatedSubscribeLeftoverWatch(FederatedSubscribeLeftoverWatch federatedSubscribeLeftoverWatch) {
        this.federatedSubscribeLeftoverWatch = federatedSubscribeLeftoverWatch;
    }

    @Inject
    public void setFederatedMtlsWithdrawalDomainService(FederatedMtlsWithdrawalDomainService federatedMtlsWithdrawalDomainService) {
        this.federatedMtlsWithdrawalDomainService = federatedMtlsWithdrawalDomainService;
    }

    /** Without it, approving a federated mTLS subscription is refused. */
    @Inject
    public void setFederatedMtlsApprovalDomainService(FederatedMtlsApprovalDomainService federatedMtlsApprovalDomainService) {
        this.federatedMtlsApprovalDomainService = federatedMtlsApprovalDomainService;
    }

    private static final class FederatedMtlsApprovalUnsupported implements FederatedMtlsApprovalDomainService {

        @Override
        public Approval prepare(SubscriptionEntity subscription, Plan plan, AuditInfo auditInfo) {
            throw new IllegalArgumentException("Only OAuth and API KEY plans are supported");
        }

        @Override
        public void finish(Approval approval, boolean sent) {
            // nothing is prepared, so nothing is in flight
        }
    }

    /**
     * Auto accept a subscription when Plan is configured with AUTO validation.
     *
     * @param subscriptionId The subscription to accept.
     * @param startingAt     The starting date of the subscription.
     * @param endingAt       The ending date of the subscription. Can be null for non expiring subscription.
     * @param reason         The optional reason of accepting the subscription.
     * @param customKey      The optional custom key to use for API Key subscription.
     * @param auditInfo      Audit information about whom accepting the subscription.
     * @return The accepted subscription.
     */
    public SubscriptionEntity autoAccept(
        String subscriptionId,
        ZonedDateTime startingAt,
        ZonedDateTime endingAt,
        String reason,
        String customKey,
        AuditInfo auditInfo
    ) {
        log.debug("Auto accepting subscription {}", subscriptionId);

        var subscription = subscriptionCrudService.get(subscriptionId);
        var plan = planCrudService.getById(subscription.getPlanId());
        return accept(subscription, plan, startingAt, endingAt, reason, customKey, auditInfo);
    }

    /** Accepts with no start or end date, reason or custom key. */
    public SubscriptionEntity accept(SubscriptionEntity subscription, Plan plan, AuditInfo auditInfo) {
        return accept(subscription, plan, null, null, null, null, auditInfo);
    }

    /**
     * Accept a subscription.
     *
     * @param subscription The subscription to accept.
     * @param plan         The subscribed plan.
     * @param startingAt   The starting date of the subscription.
     * @param endingAt     The ending date of the subscription. Can be null for non expiring subscription.
     * @param reason       The optional reason of accepting the subscription.
     * @param customKey    The optional custom key to use for API Key subscription.
     * @param auditInfo    Audit information about whom accepting the subscription.
     * @return The accepted subscription.
     */
    public SubscriptionEntity accept(
        SubscriptionEntity subscription,
        Plan plan,
        ZonedDateTime startingAt,
        ZonedDateTime endingAt,
        String reason,
        String customKey,
        AuditInfo auditInfo
    ) {
        return acceptAndReport(subscription, plan, startingAt, endingAt, reason, customKey, auditInfo).subscription();
    }

    /**
     * The subscription once processed, and the agent's full error when the agent failed a federated mTLS subscribe: the
     * subscription then holds only a short reason, and the full error is for the person who approved it.
     */
    public record Outcome(SubscriptionEntity subscription, String integrationError) {}

    /** As {@link #accept}, with the agent's full error of a failed federated mTLS subscribe. */
    public Outcome acceptAndReport(
        SubscriptionEntity subscription,
        Plan plan,
        ZonedDateTime startingAt,
        ZonedDateTime endingAt,
        String reason,
        String customKey,
        AuditInfo auditInfo
    ) {
        if (subscription == null) {
            throw new IllegalArgumentException("Subscription should not be null");
        }
        applicationPrimaryOwnerDomainService.assertNotSuspended(auditInfo.organizationId(), subscription.getApplicationId());

        if (plan.isFederated()) {
            return acceptFederated(subscription, plan, auditInfo);
        }

        var acceptedSubscription = subscription.acceptBy(
            auditInfo.actor().userId(),
            startingAt,
            endingAt,
            reason,
            subscription.getMetadata()
        );

        if (plan.isApiKey()) {
            synchronized (this) {
                generateApiKeyDomainService.generate(acceptedSubscription, auditInfo, customKey);
            }
        }
        subscriptionCrudService.update(acceptedSubscription);

        createAudit(subscription, acceptedSubscription, auditInfo);

        triggerNotifications(auditInfo.organizationId(), auditInfo.environmentId(), acceptedSubscription);

        return new Outcome(acceptedSubscription, null);
    }

    private Outcome acceptFederated(SubscriptionEntity subscription, Plan plan, AuditInfo auditInfo) {
        var api = apiCrudService.get(subscription.getApiId());
        var application = applicationCrudService.findById(subscription.getApplicationId(), api.getEnvironmentId());
        var metadata = metadataCrudService.findByApiId(subscription.getApiId());
        var integrationId = api.getOriginContext() instanceof OriginContext.Integration(Object a, String integId, Object c, Object d)
            ? integId
            : null;
        var apiDefinition = api.getApiDefinitionValue() instanceof FederatedApi federatedApi ? federatedApi : null;

        var federatedPlan = plan.getFederatedPlanDefinition();
        if (!plan.isApiKey() && !federatedPlan.isOAuth() && !federatedPlan.isMtls()) {
            throw new IllegalArgumentException("Only OAuth, API KEY and mTLS plans are supported");
        }

        var integration = integrationCrudService
            .findApiIntegrationById(integrationId)
            .orElseThrow(() -> new IntegrationNotFoundException(integrationId));
        // Refused before the subscribe chain below, which would reject the subscription instead of leaving it pending.
        integration.checkCommandsAllowed();

        SubscriptionParameter subscriptionParams;
        FederatedMtlsApprovalDomainService.Approval approval = null;
        if (plan.isApiKey()) {
            subscriptionParams = SubscriptionParameter.apiKey(federatedPlan);
        } else if (federatedPlan.isOAuth()) {
            subscriptionParams = SubscriptionParameter.oAuth(subscription.getClientId(), federatedPlan);
        } else {
            if (!integration.agentStateOrInitial().mtlsSupported()) {
                return new Outcome(
                    rejectWithoutCommand(subscription.getId(), IntegrationAgentState.MTLS_NOT_SUPPORTED_MESSAGE, null, auditInfo),
                    null
                );
            }
            try {
                approval = federatedMtlsApprovalDomainService.prepare(subscription, plan, auditInfo);
            } catch (FederatedMtlsApprovalHeldException held) {
                recordHeld(subscription.getId(), held.getReason(), auditInfo);
                throw held;
            }
            subscriptionParams = SubscriptionParameter.mtls(approval.commonName(), federatedPlan);
        }
        var mtls = approval != null;
        var sent = false;
        try {
            var providerMetadata = getProviderRelatedMetadata(metadata, integration.provider());
            Map<String, String> earlierSubscribeMarks = Map.of();
            if (mtls) {
                earlierSubscribeMarks = recordSubscribeCommandSent(subscription.getId(), approval.organizationId());
            }
            sent = true;
            var agentSubscribe = integrationAgent.subscribe(
                integrationId,
                apiDefinition,
                subscriptionParams,
                subscription,
                application,
                providerMetadata
            );
            if (mtls) {
                var answer = agentSubscribe.materialize().blockingGet();
                // An offline agent is refused before the command leaves: the CN reserved for it can end.
                sent = !(answer.getError() instanceof IntegrationAgentRefusedException);
                return acceptByMtlsIntegration(answer, sent, earlierSubscribeMarks, integrationId, subscription.getId(), auditInfo);
            }
            return agentSubscribe
                .map(integrationSubscription ->
                    new Outcome(acceptByIntegration(subscription.getId(), integrationSubscription, auditInfo), null)
                )
                .onErrorReturn(throwable ->
                    rejectByIntegration(integrationId, subscription.getId(), auditInfo, throwable.getMessage(), false, true, Map.of())
                )
                .blockingGet();
        } finally {
            if (approval != null) {
                federatedMtlsApprovalDomainService.finish(approval, sent);
                if (!sent && approval.reservationHeldBefore()) {
                    endHoldIfNoLongerPending(subscription.getId());
                }
            }
        }
    }

    /**
     * The approval took the reservation of a held approval and sent nothing: once the subscription is rejected or closed,
     * that hold has ended, and so does its reservation, put back as not sent.
     */
    private void endHoldIfNoLongerPending(String subscriptionId) {
        try {
            var current = subscriptionCrudService.get(subscriptionId);
            if (!current.isPending() && federatedMtlsWithdrawalDomainService != null) {
                federatedMtlsWithdrawalDomainService.endHold(current);
            }
        } catch (RuntimeException e) {
            log.warn("Failed to end the CN hold of subscription {}, after an approval that sent nothing", subscriptionId, e);
        }
    }

    /**
     * Recorded on the pending subscription before its subscribe command is sent, and kept if it is rejected, so what the
     * command created can be found. A subscription withdrawn or rejected meanwhile is not sent: it is read again after the
     * write, which a withdrawal checks against the approval in flight after its own write.
     *
     * @return the marks an earlier approval recorded, which this one replaces
     */
    private Map<String, String> recordSubscribeCommandSent(String subscriptionId, String organizationId) {
        var pending = subscriptionCrudService.get(subscriptionId);
        if (!pending.isPending()) {
            throw subscriptionNoLongerPending(subscriptionId);
        }
        var earlierMarks = subscribeMarks(pending);
        var sentAt = String.valueOf(TimeProvider.instantNow().toEpochMilli());
        subscriptionCrudService.update(
            FederatedSubscriptionMetadata.with(
                pending.toBuilder().metadata(FederatedSubscriptionMetadata.withoutHold(pending.getMetadata())).build(),
                Map.of(
                    FederatedSubscriptionMetadata.SUBSCRIBE_COMMAND_SENT_AT,
                    sentAt,
                    FederatedSubscriptionMetadata.SUBSCRIBE_COMMAND_ORGANIZATION_ID,
                    organizationId
                )
            )
        );
        var recorded = subscriptionCrudService.get(subscriptionId);
        if (!recorded.isPending() || !sentAt.equals(recorded.getMetadata().get(FederatedSubscriptionMetadata.SUBSCRIBE_COMMAND_SENT_AT))) {
            throw subscriptionNoLongerPending(subscriptionId);
        }
        return earlierMarks;
    }

    private static Map<String, String> subscribeMarks(SubscriptionEntity subscription) {
        var marks = new HashMap<String, String>();
        for (var key : List.of(
            FederatedSubscriptionMetadata.SUBSCRIBE_COMMAND_SENT_AT,
            FederatedSubscriptionMetadata.SUBSCRIBE_COMMAND_ORGANIZATION_ID
        )) {
            if (FederatedSubscriptionMetadata.has(subscription, key)) {
                marks.put(key, subscription.getMetadata().get(key));
            }
        }
        return marks;
    }

    private static SubscriptionEntity withSubscribeMarks(SubscriptionEntity subscription, Map<String, String> marks) {
        var withoutMarks = FederatedSubscriptionMetadata.without(
            FederatedSubscriptionMetadata.without(subscription, FederatedSubscriptionMetadata.SUBSCRIBE_COMMAND_SENT_AT),
            FederatedSubscriptionMetadata.SUBSCRIBE_COMMAND_ORGANIZATION_ID
        );
        return FederatedSubscriptionMetadata.with(withoutMarks, marks);
    }

    /** The approval waits with its reason, and is made again at each status sync until it is sent, rejected or closed. */
    private void recordHeld(String subscriptionId, String reason, AuditInfo auditInfo) {
        var pending = subscriptionCrudService.get(subscriptionId);
        if (pending.isPending()) {
            subscriptionCrudService.update(FederatedSubscriptionMetadata.held(pending, reason, userIdOf(auditInfo)));
        }
    }

    public static String userIdOf(AuditInfo auditInfo) {
        return auditInfo.actor() != null ? auditInfo.actor().userId() : null;
    }

    private static ValidationDomainException subscriptionNoLongerPending(String subscriptionId) {
        return new ValidationDomainException(
            "Approving the federated mTLS subscription is refused: it was withdrawn or rejected meanwhile",
            Map.of("subscriptionId", subscriptionId)
        );
    }

    /**
     * Only the agent's refusal rejects the subscription: a failure after its successful answer is thrown to the caller.
     */
    private Outcome acceptByMtlsIntegration(
        Notification<IntegrationSubscription> answer,
        boolean sent,
        Map<String, String> earlierSubscribeMarks,
        String integrationId,
        String subscriptionId,
        AuditInfo auditInfo
    ) {
        if (answer.isOnError()) {
            return rejectByIntegration(
                integrationId,
                subscriptionId,
                auditInfo,
                answer.getError().getMessage(),
                true,
                sent,
                earlierSubscribeMarks
            );
        }
        return new Outcome(acceptByIntegration(subscriptionId, answer.getValue(), auditInfo), null);
    }

    /** The API metadata of this provider, sent with a subscribe command. */
    public static Map<String, String> getProviderRelatedMetadata(Collection<Metadata> metadata, String provider) {
        return metadata
            .stream()
            .filter(md -> md.getKey().contains(provider))
            .collect(Collectors.toMap(Metadata::getKey, Metadata::getValue));
    }

    /**
     * Accept a subscription once the integration successfully did its job.
     *
     * @param subscriptionId          The subscription to accept.
     * @param integrationSubscription The subscription coming from Integration.
     * @param auditInfo               Audit information about whom accepting the subscription.
     */
    private SubscriptionEntity acceptByIntegration(
        String subscriptionId,
        IntegrationSubscription integrationSubscription,
        AuditInfo auditInfo
    ) {
        log.debug("Integration accepted subscription {}", subscriptionId);

        var subscription = subscriptionCrudService.get(subscriptionId);

        // The reply is merged into the stored metadata: the marks of the pending approval end with it
        var acceptedSubscription = subscription
            .toBuilder()
            .metadata(FederatedSubscriptionMetadata.withoutMarks(subscription.getMetadata()).orElse(null))
            .build()
            .acceptBy(
                auditInfo.actor().userId(),
                TimeProvider.now(),
                null,
                subscription.getReasonMessage(),
                FederatedSubscriptionMetadata.withoutMarks(integrationSubscription.metadataWithIdentity()).orElse(null)
            );

        subscriptionCrudService.update(acceptedSubscription);
        if (integrationSubscription.apiKey() != null && !integrationSubscription.apiKey().isBlank()) {
            generateApiKeyDomainService.generateForFederated(acceptedSubscription, auditInfo, integrationSubscription.apiKey());
        }

        createAudit(subscription, acceptedSubscription, auditInfo);

        triggerNotifications(auditInfo.organizationId(), auditInfo.environmentId(), acceptedSubscription);

        return acceptedSubscription;
    }

    /**
     * Reject a subscription once the integration fails to do its job.
     * The reason sent by the agent is kept as the rejection reason, or a generic one when the agent gives none. For an
     * mTLS plan the rejection reason is short and the agent's reason is the outcome's integration error.
     *
     * @param integrationId  The integration that failed to process the subscription.
     * @param subscriptionId The subscription to reject.
     * @param auditInfo      Audit information about whom accepting the subscription.
     * @param errorMessage   The reason sent by the agent.
     * @param mtls           Whether the subscription is on a federated mTLS plan.
     * @param sent           Whether the subscribe command left for the agent.
     * @param earlierSubscribeMarks The marks of an earlier approval, put back when nothing was sent.
     */
    private Outcome rejectByIntegration(
        String integrationId,
        String subscriptionId,
        AuditInfo auditInfo,
        String errorMessage,
        boolean mtls,
        boolean sent,
        Map<String, String> earlierSubscribeMarks
    ) {
        log.warn(
            "Subscription fail to be processed by Integration [integrationId={}] [subscriptionId={}]: {}",
            integrationId,
            subscriptionId,
            errorMessage
        );

        if (mtls) {
            var fullError = errorMessage == null || errorMessage.isBlank() ? REJECT_BY_TECHNICAL_ERROR_MESSAGE : errorMessage.strip();
            // The consumer of an mTLS plan gets a short reason; the agent's error goes to the audit, the API owner and the
            // approval answer.
            var rejected = rejectWithoutCommand(subscriptionId, MTLS_REJECTION_REASON, fullError, auditInfo, sent, earlierSubscribeMarks);
            return new Outcome(rejected, fullError);
        }
        return new Outcome(rejectWithoutCommand(subscriptionId, integrationRejectionReason(errorMessage), null, auditInfo), null);
    }

    private SubscriptionEntity rejectWithoutCommand(String subscriptionId, String reason, String integrationError, AuditInfo auditInfo) {
        return rejectWithoutCommand(subscriptionId, reason, integrationError, auditInfo, true, Map.of());
    }

    private SubscriptionEntity rejectWithoutCommand(
        String subscriptionId,
        String reason,
        String integrationError,
        AuditInfo auditInfo,
        boolean subscribeCommandSent,
        Map<String, String> earlierSubscribeMarks
    ) {
        var subscription = subscriptionCrudService.get(subscriptionId);

        // A subscribe refused before it left created nothing at the provider: the marks of an earlier approval, which may
        // have created the access, are put back, or none.
        var rejected = (subscribeCommandSent ? subscription : withSubscribeMarks(subscription, earlierSubscribeMarks)).rejectBy(
            "system",
            reason
        );

        subscriptionCrudService.update(rejected);

        createAudit(subscription, rejected, auditInfo, integrationError);

        triggerRejectionNotifications(auditInfo.organizationId(), auditInfo.environmentId(), rejected, integrationError);

        if (FederatedSubscriptionMetadata.has(rejected, FederatedSubscriptionMetadata.SUBSCRIBE_COMMAND_SENT_AT)) {
            federatedSubscribeLeftoverWatch.watchRejectedAfterSubscribe(rejected);
        }
        return rejected;
    }

    private static String integrationRejectionReason(String errorMessage) {
        if (errorMessage == null || errorMessage.isBlank()) {
            return REJECT_BY_TECHNICAL_ERROR_MESSAGE;
        }
        var reason = errorMessage.strip();
        return reason.length() > REJECT_REASON_MAX_LENGTH ? reason.substring(0, REJECT_REASON_MAX_LENGTH) : reason;
    }

    private void createAudit(SubscriptionEntity subscriptionEntity, SubscriptionEntity acceptedSubscriptionEntity, AuditInfo auditInfo) {
        createAudit(subscriptionEntity, acceptedSubscriptionEntity, auditInfo, null);
    }

    private void createAudit(
        SubscriptionEntity subscriptionEntity,
        SubscriptionEntity acceptedSubscriptionEntity,
        AuditInfo auditInfo,
        String integrationError
    ) {
        String referenceId = subscriptionEntity.getReferenceId();
        boolean isApiProduct = SubscriptionReferenceType.API_PRODUCT == subscriptionEntity.getReferenceType();
        // The agent's error reaches the API-side entry only; the application-side one keeps the short reason.
        Object apiSideNewValue = integrationError == null
            ? acceptedSubscriptionEntity
            : new AuditedRejection(acceptedSubscriptionEntity, integrationError);
        var createdAt = acceptedSubscriptionEntity.getProcessedAt() != null
            ? acceptedSubscriptionEntity.getProcessedAt()
            : acceptedSubscriptionEntity.getClosedAt();

        if (isApiProduct) {
            auditDomainService.createApiProductAuditLog(
                ApiProductAuditLogEntity.builder()
                    .actor(auditInfo.actor())
                    .organizationId(auditInfo.organizationId())
                    .environmentId(auditInfo.environmentId())
                    .apiProductId(referenceId)
                    .event(SubscriptionAuditEvent.SUBSCRIPTION_UPDATED)
                    .oldValue(subscriptionEntity)
                    .newValue(apiSideNewValue)
                    .createdAt(createdAt)
                    .properties(Collections.singletonMap(AuditProperties.APPLICATION, subscriptionEntity.getApplicationId()))
                    .build()
            );
        } else {
            auditDomainService.createApiAuditLog(
                ApiAuditLogEntity.builder()
                    .actor(auditInfo.actor())
                    .organizationId(auditInfo.organizationId())
                    .environmentId(auditInfo.environmentId())
                    .apiId(referenceId)
                    .event(SubscriptionAuditEvent.SUBSCRIPTION_UPDATED)
                    .oldValue(subscriptionEntity)
                    .newValue(apiSideNewValue)
                    .createdAt(createdAt)
                    .properties(Collections.singletonMap(AuditProperties.APPLICATION, subscriptionEntity.getApplicationId()))
                    .build()
            );
        }
        auditDomainService.createApplicationAuditLog(
            ApplicationAuditLogEntity.builder()
                .actor(auditInfo.actor())
                .organizationId(auditInfo.organizationId())
                .environmentId(auditInfo.environmentId())
                .applicationId(subscriptionEntity.getApplicationId())
                .event(SubscriptionAuditEvent.SUBSCRIPTION_UPDATED)
                .oldValue(subscriptionEntity)
                .newValue(acceptedSubscriptionEntity)
                .createdAt(createdAt)
                .properties(Collections.singletonMap(isApiProduct ? AuditProperties.API_PRODUCT : AuditProperties.API, referenceId))
                .build()
        );
    }

    /** The rejected subscription as its API-side audit entry records it: with the agent's error, never stored on it. */
    record AuditedRejection(@JsonUnwrapped SubscriptionEntity subscription, String integrationError) {}

    private void triggerNotifications(String organizationId, String environmentId, SubscriptionEntity acceptedSubscription) {
        var additionalRecipients = SubscriberRecipients.of(userCrudService, acceptedSubscription);

        var applicationPrimaryOwner = applicationPrimaryOwnerDomainService.getApplicationPrimaryOwner(
            organizationId,
            acceptedSubscription.getApplicationId()
        );

        String referenceId = acceptedSubscription.getReferenceId();
        var referenceType = acceptedSubscription.getReferenceType();
        if (SubscriptionReferenceType.API_PRODUCT == referenceType) {
            triggerNotificationDomainService.triggerApiProductNotification(
                organizationId,
                environmentId,
                new SubscriptionAcceptedApiProductHookContext(
                    referenceId,
                    acceptedSubscription.getApplicationId(),
                    acceptedSubscription.getPlanId(),
                    acceptedSubscription.getId(),
                    applicationPrimaryOwner.id()
                )
            );
        } else {
            triggerNotificationDomainService.triggerApiSubscriptionNotification(
                organizationId,
                environmentId,
                referenceId,
                new SubscriptionAcceptedApiHookContext(
                    referenceId,
                    acceptedSubscription.getApplicationId(),
                    acceptedSubscription.getPlanId(),
                    acceptedSubscription.getId(),
                    applicationPrimaryOwner.id()
                )
            );
        }
        triggerNotificationDomainService.triggerApplicationNotification(
            organizationId,
            environmentId,
            new SubscriptionAcceptedApplicationHookContext(
                acceptedSubscription.getApplicationId(),
                referenceType,
                referenceId,
                acceptedSubscription.getPlanId(),
                acceptedSubscription.getId(),
                applicationPrimaryOwner.id()
            ),
            additionalRecipients
        );
    }

    private void triggerRejectionNotifications(
        String organizationId,
        String environmentId,
        SubscriptionEntity rejectedSubscription,
        String integrationError
    ) {
        var additionalRecipients = SubscriberRecipients.of(userCrudService, rejectedSubscription);

        var applicationPrimaryOwner = applicationPrimaryOwnerDomainService.getApplicationPrimaryOwner(
            organizationId,
            rejectedSubscription.getApplicationId()
        );

        // only a federated plan reaches this path, and a federated plan always belongs to an API
        String referenceId = rejectedSubscription.getReferenceId();
        triggerNotificationDomainService.triggerApiSubscriptionNotification(
            organizationId,
            environmentId,
            referenceId,
            new SubscriptionRejectedApiHookContext(
                referenceId,
                rejectedSubscription.getApplicationId(),
                rejectedSubscription.getPlanId(),
                rejectedSubscription.getId(),
                applicationPrimaryOwner.id(),
                integrationError
            )
        );
        triggerNotificationDomainService.triggerApplicationNotification(
            organizationId,
            environmentId,
            new SubscriptionRejectedApplicationHookContext(
                rejectedSubscription.getApplicationId(),
                rejectedSubscription.getReferenceType(),
                referenceId,
                rejectedSubscription.getPlanId(),
                rejectedSubscription.getId(),
                applicationPrimaryOwner.id()
            ),
            additionalRecipients
        );
    }
}
