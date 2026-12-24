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
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.federated_subscription_status.domain_service.ClosedByProviderAccessDomainService;
import io.gravitee.apim.core.integration.crud_service.IntegrationCrudService;
import io.gravitee.apim.core.integration.exception.IntegrationAgentRefusedException;
import io.gravitee.apim.core.integration.service_provider.IntegrationAgent;
import io.gravitee.apim.core.subscription.crud_service.SubscriptionCrudService;
import io.gravitee.apim.core.subscription.exception.FederatedCloseRefusedException;
import io.gravitee.apim.core.subscription.exception.FederatedWithdrawalRefusedException;
import io.gravitee.apim.core.subscription.model.DeletionWarning;
import io.gravitee.apim.core.subscription.model.FederatedAccessRequest;
import io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.service_provider.FederatedSubscribeLeftoverWatch;
import io.gravitee.definition.model.federation.FederatedApi;
import io.gravitee.rest.api.model.context.OriginContext;
import io.reactivex.rxjava3.core.Single;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;

/**
 * Closes the subscriptions of an action that ends many at once (archiving an application, deleting federated APIs), so
 * that a federated access is never left in the provider unnoticed.
 */
@CustomLog
@DomainService
@RequiredArgsConstructor
public class FederatedSubscriptionsClosureDomainService {

    private static final String SUBSCRIPTIONS_PARAMETER = "subscriptions";
    private static final String PENDING_REFUSED = "A pending subscription cannot be rejected";

    /** Tells the callers that the same call with the acknowledgement goes through. */
    public static final String ACKNOWLEDGEMENT_REQUIRED = "subscription.acknowledgementRequired";

    static final String LEFTOVERS_WARNING =
        "Access at the provider may remain for subscriptions closed in Gravitee only, closed with an old agent, " +
        "closed by the provider and not released, " +
        "whose deletion in the provider is not done yet, " +
        "or rejected after their subscribe was sent: " +
        "remove it there, then acknowledge";

    private final SubscriptionCrudService subscriptionCrudService;
    private final ApiCrudService apiCrudService;
    private final IntegrationCrudService integrationCrudService;
    private final IntegrationAgent integrationAgent;
    private final CloseSubscriptionDomainService closeSubscriptionDomainService;
    private final FederatedSubscribeLeftoverWatch federatedSubscribeLeftoverWatch;
    private final ClosedByProviderAccessDomainService closedByProviderAccessDomainService;

    /** Why the provider cannot confirm the close of this subscription now, if it cannot. */
    public Optional<String> closeBlocker(SubscriptionEntity subscription, String integrationId) {
        return closeBlocker(subscription, integrationId, agentStatus(integrationId));
    }

    private IntegrationAgent.Status agentStatus(String integrationId) {
        // An unknown reading is not a blocker: the close command's own time-out decides.
        return integrationAgent
            .getAgentStatusFor(integrationId)
            .timeout(IntegrationAgent.STATUS_READ_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS, Single.just(IntegrationAgent.Status.CONNECTED))
            .blockingGet();
    }

    private Optional<String> closeBlocker(SubscriptionEntity subscription, String integrationId, IntegrationAgent.Status status) {
        if (status != IntegrationAgent.Status.CONNECTED) {
            return Optional.of("the agent is not connected");
        }
        try {
            integrationCrudService
                .findApiIntegrationById(integrationId)
                .ifPresent(integration -> {
                    if (subscription.getFederatedMtlsCommonName() != null) {
                        integration.checkFederatedMtlsCloseAllowed();
                    } else {
                        integration.checkFederatedCloseAllowed();
                    }
                });
            return Optional.empty();
        } catch (IntegrationAgentRefusedException e) {
            return Optional.of(e.getMessage());
        }
    }

    /** The integration a federated API was ingested from, if it was. */
    public static Optional<String> integrationIdOf(Api api) {
        if (
            api != null &&
            api.getApiDefinitionValue() instanceof FederatedApi &&
            api.getOriginContext() instanceof
                OriginContext.Integration(Object ignored, String integrationId, Object ignored1, Object ignored2)
        ) {
            return Optional.of(integrationId);
        }
        return Optional.empty();
    }

    /**
     * Closes the subscriptions one by one. Refused as a whole, nothing closed, while the provider cannot confirm the close
     * of one of the federated ones or a pending one cannot be rejected; a close refused midway keeps the closes done and
     * reports the rest, and running the action again resumes, the closed ones being skipped. Answers the deletion warning
     * of all the closes done.
     */
    public DeletionWarning closeAll(Collection<String> subscriptionIds, AuditInfo auditInfo) {
        return closeAll(subscriptionIds, auditInfo, new Reads());
    }

    private DeletionWarning closeAll(Collection<String> subscriptionIds, AuditInfo auditInfo, Reads reads) {
        var subscriptions = subscriptionIds.stream().map(subscriptionCrudService::get).toList();
        refuseWhenBlocked(subscriptions, PENDING_REFUSED, this::pendingRefusal);
        refuseWhenBlocked(
            subscriptions,
            FederatedCloseRefusedException.MESSAGE,
            subscription -> bulkCloseBlocker(subscription, reads),
            FederatedCloseRefusedException::new
        );
        var warning = DeletionWarning.NONE;
        for (int i = 0; i < subscriptions.size(); i++) {
            try {
                // Read again: an earlier close may run long, and the subscription may change meanwhile.
                warning = warning.and(
                    closeSubscriptionDomainService.closeWithWarning(subscriptions.get(i).getId(), auditInfo).deletionWarning()
                );
            } catch (FederatedCloseRefusedException e) {
                throw notClosed(subscriptions, i, e, FederatedCloseRefusedException::new);
            } catch (FederatedWithdrawalRefusedException e) {
                throw notClosed(subscriptions, i, e, ValidationDomainException::new);
            }
        }
        return warning;
    }

    private static ValidationDomainException notClosed(
        List<SubscriptionEntity> subscriptions,
        int from,
        ValidationDomainException refusal,
        BiFunction<String, Map<String, String>, ValidationDomainException> refused
    ) {
        var notClosed = subscriptions.subList(from, subscriptions.size()).stream().map(SubscriptionEntity::getId).toList();
        return refused.apply(
            refusal.getMessage() + ". Not closed: " + notClosed,
            Map.of(SUBSCRIPTIONS_PARAMETER, String.join(",", notClosed))
        );
    }

    /**
     * Closes in Gravitee only the federated subscriptions whose close the provider cannot confirm, once the caller
     * acknowledged that their access may remain; the others are closed as {@link #closeAll} does. Without the
     * acknowledgement nothing is closed and the refusal lists the access requests that may remain. Refused as a whole,
     * nothing closed, while a pending one cannot be rejected.
     */
    public DeletionWarning closeAllOrInGraviteeOnly(Collection<String> subscriptionIds, boolean acknowledged, AuditInfo auditInfo) {
        var reads = new Reads();
        var subscriptions = subscriptionIds.stream().map(subscriptionCrudService::get).toList();
        refuseWhenBlocked(subscriptions, PENDING_REFUSED, this::pendingRefusal);
        var unconfirmable = subscriptions
            .stream()
            .filter(subscription -> bulkCloseBlocker(subscription, reads).isPresent())
            .toList();
        if (!unconfirmable.isEmpty() && !acknowledged) {
            throw new ValidationDomainException(
                CloseSubscriptionDomainService.CLOSED_IN_GRAVITEE_ONLY_WARNING +
                    ". Access requests: " +
                    describe(unconfirmable.stream().map(FederatedAccessRequest::of).toList()),
                Map.of(SUBSCRIPTIONS_PARAMETER, unconfirmable.stream().map(SubscriptionEntity::getId).collect(Collectors.joining(","))),
                ACKNOWLEDGEMENT_REQUIRED
            );
        }
        unconfirmable.forEach(subscription -> {
            var closed = closeSubscriptionDomainService.closeInGraviteeOnly(
                subscription,
                List.of(FederatedAccessRequest.of(subscription)),
                auditInfo
            );
            federatedSubscribeLeftoverWatch.watchClosedInGraviteeOnly(closed);
        });
        return closeAll(subscriptionIds, auditInfo, reads).and(DeletionWarning.toRemove(unconfirmable));
    }

    /**
     * Refuses an action that deletes subscriptions whose access may remain in the provider (closed in Gravitee only, closed
     * by the provider and not released, with a deletion in the provider not done yet, or rejected or pending after their
     * subscribe was sent) unless the caller acknowledged it: the refusal lists their access requests.
     */
    public void checkLeftoversAcknowledged(Collection<String> subscriptionIds, boolean acknowledged) {
        if (acknowledged) {
            return;
        }
        var leftovers = leftovers(subscriptionIds);
        if (!leftovers.isEmpty()) {
            throw new ValidationDomainException(
                LEFTOVERS_WARNING + ". Access requests: " + describe(leftovers.stream().map(FederatedAccessRequest::of).toList()),
                Map.of(SUBSCRIPTIONS_PARAMETER, leftovers.stream().map(SubscriptionEntity::getId).collect(Collectors.joining(","))),
                ACKNOWLEDGEMENT_REQUIRED
            );
        }
    }

    /**
     * Once their API is deleted, with the acknowledgement: the leftovers are audited and no longer watched. The API being
     * already deleted, a leftover that fails is logged and the others still end.
     */
    public void endWatchedLeftovers(Collection<SubscriptionEntity> leftovers, AuditInfo auditInfo) {
        leftovers.forEach(leftover -> {
            try {
                closeSubscriptionDomainService.auditLeftoverAcknowledged(leftover, FederatedAccessRequest.of(leftover), auditInfo);
                federatedSubscribeLeftoverWatch.endWatch(leftover);
            } catch (RuntimeException e) {
                log.warn("Failed to end the watch of the leftover access of subscription {}", leftover.getId(), e);
            }
        });
    }

    /** Releases the accesses the provider closed among these subscriptions, so that the agent deletes them. */
    public DeletionWarning releaseClosedByProvider(Collection<String> subscriptionIds, AuditInfo auditInfo) {
        // Only the subscriptions with a watched access are read: a plan or an application can have many others.
        var watched = closedByProviderAccessDomainService.watched(subscriptionIds);
        if (watched.isEmpty()) {
            return DeletionWarning.NONE;
        }
        return closedByProviderAccessDomainService.releaseAll(watched.stream().map(subscriptionCrudService::get).toList(), auditInfo);
    }

    /** The subscriptions whose access may remain in the provider, read before they are deleted. */
    public List<SubscriptionEntity> leftovers(Collection<String> subscriptionIds) {
        var subscriptions = subscriptionIds.stream().map(subscriptionCrudService::get).toList();
        var closedByProvider = closedByProviderAccessDomainService.notDeleted(subscriptions);
        return subscriptions
            .stream()
            .filter(subscription -> isLeftover(subscription) || closedByProvider.contains(subscription.getId()))
            .toList();
    }

    private static boolean isLeftover(SubscriptionEntity subscription) {
        return (
            FederatedSubscriptionMetadata.closedWithAccessLeft(subscription) ||
            // A pending one is rejected by the action that deletes it.
            ((subscription.getStatus() == SubscriptionEntity.Status.REJECTED ||
                    subscription.getStatus() == SubscriptionEntity.Status.PENDING) &&
                FederatedSubscriptionMetadata.has(subscription, FederatedSubscriptionMetadata.SUBSCRIBE_COMMAND_SENT_AT))
        );
    }

    private static String describe(List<FederatedAccessRequest> accessRequests) {
        return accessRequests
            .stream()
            .map(accessRequest ->
                accessRequest.identityConfirmed()
                    ? accessRequest.subscriptionId() +
                    " (registration " +
                    accessRequest.registrationId() +
                    ", access request " +
                    accessRequest.accessRequestId() +
                    ")"
                    : accessRequest.subscriptionId() + " (search the provider for this subscription id)"
            )
            .collect(Collectors.joining(", "));
    }

    private static void refuseWhenBlocked(
        List<SubscriptionEntity> subscriptions,
        String refusal,
        Function<SubscriptionEntity, Optional<String>> blocker
    ) {
        refuseWhenBlocked(subscriptions, refusal, blocker, ValidationDomainException::new);
    }

    private static void refuseWhenBlocked(
        List<SubscriptionEntity> subscriptions,
        String refusal,
        Function<SubscriptionEntity, Optional<String>> blocker,
        BiFunction<String, Map<String, String>, ValidationDomainException> refused
    ) {
        var blocked = new ArrayList<String>();
        String reason = null;
        for (var subscription : subscriptions) {
            var blocking = blocker.apply(subscription);
            if (blocking.isPresent()) {
                blocked.add(subscription.getId());
                reason = reason == null ? blocking.get() : reason;
            }
        }
        if (!blocked.isEmpty()) {
            throw refused.apply(
                refusal + ". Reason: " + reason + ". Nothing was closed; subscriptions involved: " + blocked,
                Map.of(SUBSCRIPTIONS_PARAMETER, String.join(",", blocked))
            );
        }
    }

    private Optional<String> pendingRefusal(SubscriptionEntity subscription) {
        return subscription.getStatus() == SubscriptionEntity.Status.PENDING
            ? closeSubscriptionDomainService.pendingCloseRefusal(subscription)
            : Optional.empty();
    }

    private Optional<String> bulkCloseBlocker(SubscriptionEntity subscription, Reads reads) {
        return federatedIntegrationIdOf(subscription, reads).flatMap(integrationId ->
            closeBlocker(subscription, integrationId, reads.statuses.computeIfAbsent(integrationId, this::agentStatus)).or(() ->
                closeSubscriptionDomainService.notFoundRefusal(subscription)
            )
        );
    }

    private Optional<String> federatedIntegrationIdOf(SubscriptionEntity subscription, Reads reads) {
        if (
            subscription.getStatus() != SubscriptionEntity.Status.ACCEPTED && subscription.getStatus() != SubscriptionEntity.Status.PAUSED
        ) {
            return Optional.empty();
        }
        var apiId = subscription.referenceIdOrApiId();
        return apiId == null
            ? Optional.empty()
            : reads.apis
                .computeIfAbsent(apiId, apiCrudService::findById)
                .flatMap(FederatedSubscriptionsClosureDomainService::integrationIdOf);
    }

    /** The APIs and agent statuses read once for the whole action. */
    private record Reads(Map<String, Optional<Api>> apis, Map<String, IntegrationAgent.Status> statuses) {
        Reads() {
            this(new HashMap<>(), new HashMap<>());
        }
    }
}
