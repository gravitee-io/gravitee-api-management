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

import static io.gravitee.apim.core.integration.model.IntegrationSubscription.METADATA_IDENTITY_CONFIRMED;
import static io.gravitee.apim.core.integration.model.IntegrationSubscription.METADATA_REGISTRATION_ID;

import io.gravitee.apim.core.DomainService;
import io.gravitee.apim.core.federated_subscription_status.crud_service.FederatedSubscriptionStatusCrudService;
import io.gravitee.apim.core.federated_subscription_status.domain_service.ClosedByProviderAccessDomainService.Deletion;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus.DeletionKind;
import io.gravitee.apim.core.integration.model.Integration;
import io.gravitee.apim.core.integration.model.MtlsRegistrationPrefix;
import io.gravitee.apim.core.integration.model.WatchedEntry;
import io.gravitee.apim.core.subscription.crud_service.SubscriptionCrudService;
import io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.query_service.SubscriptionQueryService;
import io.gravitee.rest.api.model.v4.plan.PlanSecurityType;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;

/**
 * What federated mTLS subscriptions may have left in the provider with no subscription holding it:
 * <ul>
 *     <li>the access request and the mTLS registration of a subscription rejected after its subscribe command was sent (a failed
 *     approval), watched until the subscribe can create nothing more and a read finds nothing left;</li>
 *     <li>the mTLS registration of an application once its last mTLS subscription is closed (an orphan registration).</li>
 * </ul>
 * An mTLS registration is never deleted while its application has a pending, accepted or paused mTLS subscription.
 */
@DomainService
@RequiredArgsConstructor
public class LeftoverAccessDomainService {

    private static final List<String> MTLS = List.of(PlanSecurityType.MTLS.name());
    private static final Comparator<SubscriptionEntity> LAST_CLOSED = Comparator.comparing(
        SubscriptionEntity::getClosedAt,
        Comparator.nullsFirst(Comparator.naturalOrder())
    );

    private final SubscriptionQueryService subscriptionQueryService;
    private final SubscriptionCrudService subscriptionCrudService;
    private final FederatedSubscriptionStatusCrudService statusCrudService;
    private final FederatedAccessProperties federatedAccessProperties;
    private final WatchedAccessDomainService watchedAccessDomainService;

    /** Whether the subscription is a watched failed approval: rejected after its subscribe command was sent. */
    public static boolean isFailedApproval(SubscriptionEntity subscription) {
        return (
            subscription.getStatus() == SubscriptionEntity.Status.REJECTED &&
            FederatedSubscriptionMetadata.has(subscription, FederatedSubscriptionMetadata.SUBSCRIBE_COMMAND_SENT_AT)
        );
    }

    /**
     * Read by a lookup across the organization: no identity was recorded. Its access request has the subscription id, and its
     * registration is the application's mTLS registration.
     */
    public static WatchedEntry watchedEntryOf(SubscriptionEntity failedApproval) {
        return new WatchedEntry(
            failedApproval.getId(),
            MtlsRegistrationPrefix.registrationIdOf(failedApproval.getApplicationId()),
            failedApproval.getId(),
            false,
            false
        );
    }

    /** Whether a status the agent read is for the access request of this failed approval. */
    public static boolean readsFailedApproval(SubscriptionEntity failedApproval, String accessRequestId) {
        return failedApproval.getId().equals(accessRequestId);
    }

    /** The organization the subscribe command was sent to, else the one the integration recorded. */
    public static String organizationOf(SubscriptionEntity failedApproval, String recordedOrganizationId) {
        var sentTo = failedApproval.getMetadata().get(FederatedSubscriptionMetadata.SUBSCRIBE_COMMAND_ORGANIZATION_ID);
        return sentTo != null ? sentTo : recordedOrganizationId;
    }

    /** How the application's pending, accepted or paused federated mTLS subscriptions use its mTLS registration. */
    public RegistrationUse registrationUse(String applicationId) {
        var active = subscriptionQueryService
            .findActiveByApplicationIdAndPlanSecurityTypes(applicationId, MTLS)
            .stream()
            .filter(subscription -> subscription.getFederatedMtlsCommonName() != null)
            .toList();
        if (active.isEmpty()) {
            return RegistrationUse.NONE;
        }
        var held = active
            .stream()
            .filter(subscription -> subscription.isAccepted() || subscription.isPaused())
            .anyMatch(subscription -> mtlsRegistrationOf(subscription).isPresent());
        return held ? RegistrationUse.HELD : RegistrationUse.IN_USE;
    }

    public enum RegistrationUse {
        /** No pending, accepted or paused federated mTLS subscription of the application. */
        NONE,
        /** One may use the registration: it is not deleted. */
        IN_USE,
        /** An accepted or paused one is confirmed on it: what is on it is that subscription's, not a leftover. */
        HELD,
    }

    /**
     * Whether a closed subscription confirmed on the mTLS registration of this failed approval's application may still hold an
     * access there, as far as Gravitee knows: the registration is then kept, and deleted with the orphan registrations once
     * none does. Only called when no pending, accepted or paused mTLS subscription of the application uses the registration.
     */
    public boolean registrationKeptForClosed(Integration.ApiIntegration integration, SubscriptionEntity failedApproval) {
        return confirmedMayHoldAccess(watchedAccessDomainService.subscriptionsOf(integration), failedApproval);
    }

    private boolean confirmedMayHoldAccess(Collection<SubscriptionEntity> subscriptions, SubscriptionEntity failedApproval) {
        var onRegistration = subscriptions
            .stream()
            .filter(subscription -> isOnRegistrationOf(subscription, failedApproval.getApplicationId()))
            .toList();
        if (onRegistration.isEmpty()) {
            return false;
        }
        Map<String, FederatedSubscriptionStatus> statuses = statusCrudService
            .findBySubscriptionIds(onRegistration.stream().map(SubscriptionEntity::getId).toList())
            .stream()
            .collect(Collectors.toMap(FederatedSubscriptionStatus::subscriptionId, Function.identity()));
        return onRegistration.stream().anyMatch(subscription -> mayHoldAccess(subscription, statuses.get(subscription.getId())));
    }

    /** Whether the registration of this subscription's application is still used or may still hold a closed access. */
    private boolean registrationStillNeeded(Collection<SubscriptionEntity> subscriptions, SubscriptionEntity subscription) {
        return (
            registrationUse(subscription.getApplicationId()) != RegistrationUse.NONE || confirmedMayHoldAccess(subscriptions, subscription)
        );
    }

    /** Whether the subscribe of this failed approval can create nothing more: its reply bound and the margin have passed. */
    public boolean subscribeOver(SubscriptionEntity failedApproval, Instant now) {
        return FederatedSubscriptionMetadata.instantOf(failedApproval, FederatedSubscriptionMetadata.SUBSCRIBE_COMMAND_SENT_AT)
            .plus(FederatedAccessProperties.SUBSCRIBE_REPLY_BOUND)
            .plus(federatedAccessProperties.failedApprovalMargin())
            .isBefore(now);
    }

    /**
     * Ends the watch of a failed approval: nothing it left remains. Its subscribe command mark is removed, unless it changed
     * meanwhile.
     */
    public void endWatch(SubscriptionEntity failedApproval) {
        Optional.of(subscriptionCrudService.get(failedApproval.getId()))
            .filter(LeftoverAccessDomainService::isFailedApproval)
            .flatMap(current ->
                FederatedSubscriptionMetadata.withoutUnchanged(
                    failedApproval,
                    current,
                    FederatedSubscriptionMetadata.SUBSCRIBE_COMMAND_SENT_AT
                )
            )
            .ifPresent(subscriptionCrudService::update);
    }

    /**
     * The deletion asked on this status, as listed to the agent; empty when the subscription is neither a failed approval nor a
     * closed one with an mTLS registration to delete.
     */
    public static Optional<Deletion> deletionOf(SubscriptionEntity subscription, FederatedSubscriptionStatus status) {
        if (isFailedApproval(subscription)) {
            var registrationId = MtlsRegistrationPrefix.registrationIdOf(subscription.getApplicationId());
            return Optional.of(
                status.deletionKind() == DeletionKind.REGISTRATION
                    ? new Deletion(DeletionKind.REGISTRATION, registrationId, null, status.organizationId(), subscription.getId())
                    : new Deletion(registrationId, subscription.getId(), status.organizationId(), subscription.getId())
            );
        }
        if (subscription.getStatus() == SubscriptionEntity.Status.CLOSED && status.deletionKind() == DeletionKind.REGISTRATION) {
            return mtlsRegistrationOf(subscription).map(registrationId ->
                new Deletion(DeletionKind.REGISTRATION, registrationId, null, status.organizationId(), subscription.getId())
            );
        }
        return Optional.empty();
    }

    /**
     * The deletions of leftovers to list to the integration's agent now, read from the subscriptions as they are: the failed
     * approvals' then the orphan registrations', each ordered by subscription id. Never the access of an accepted or paused
     * subscription, never the registration of an application with a pending, accepted or paused mTLS subscription, nor of one
     * a closed subscription may still hold an access on.
     */
    public List<Due> dueDeletions(Integration.ApiIntegration integration, Instant now) {
        var subscriptions = watchedAccessDomainService.subscriptionsOf(integration);
        var failedApprovals = subscriptions
            .stream()
            .filter(LeftoverAccessDomainService::isFailedApproval)
            .collect(Collectors.toMap(SubscriptionEntity::getId, Function.identity()));
        var due = new ArrayList<Due>();
        if (!failedApprovals.isEmpty()) {
            statusCrudService
                .findBySubscriptionIds(failedApprovals.keySet())
                .stream()
                .filter(status -> status.deletionDue(now))
                .sorted(Comparator.comparing(FederatedSubscriptionStatus::subscriptionId))
                .map(status -> new Due(failedApprovals.get(status.subscriptionId()), status, true))
                .filter(
                    candidate ->
                        candidate.status().deletionKind() != DeletionKind.REGISTRATION ||
                        !registrationStillNeeded(subscriptions, candidate.subscription())
                )
                .forEach(due::add);
        }
        orphanRegistrations(subscriptions, integration.id(), integration.agentStateOrInitial().recordedOrganizationId(), Date.from(now))
            .stream()
            .filter(candidate -> candidate.status().deletionDue(now))
            .forEach(due::add);
        return due;
    }

    /**
     * The deletions of the integration asked and not done, without the registration deletions no longer due: the registration
     * is used by a pending, accepted or paused mTLS subscription of its application, or a closed subscription may still hold an
     * access there. Unlike {@link #dueDeletions}, a deletion listed to the agent recently is kept.
     */
    public List<FederatedSubscriptionStatus> deletionsLeft(Integration.ApiIntegration integration) {
        var left = statusCrudService.findDeletionsLeft(integration.id());
        if (left.stream().noneMatch(status -> status.deletionKind() == DeletionKind.REGISTRATION)) {
            return left;
        }
        var subscriptions = watchedAccessDomainService.subscriptionsOf(integration);
        var byId = subscriptions.stream().collect(Collectors.toMap(SubscriptionEntity::getId, Function.identity()));
        // One registration per application: whether it is still needed is read once per application
        var keptByApplication = new HashMap<String, Boolean>();
        return left
            .stream()
            .filter(status -> {
                var subscription = byId.get(status.subscriptionId());
                return (
                    status.deletionKind() != DeletionKind.REGISTRATION ||
                    subscription == null ||
                    !keptByApplication.computeIfAbsent(subscription.getApplicationId(), applicationId ->
                        registrationStillNeeded(subscriptions, subscription)
                    )
                );
            })
            .toList();
    }

    /**
     * A deletion due, with its subscription.
     *
     * @param status the status asking the deletion
     * @param stored whether that status is stored yet
     */
    public record Due(SubscriptionEntity subscription, FederatedSubscriptionStatus status, boolean stored) {}

    /**
     * The orphan mTLS registrations among these subscriptions of an integration, one per registration: none of its subscriptions
     * is pending, accepted or paused or may still hold an access there, as far as Gravitee knows; its last closed subscription
     * asks the deletion, until done. The application must have no pending, accepted or paused mTLS subscription either.
     */
    private List<Due> orphanRegistrations(
        Collection<SubscriptionEntity> subscriptions,
        String integrationId,
        String organizationId,
        Date now
    ) {
        Map<String, List<SubscriptionEntity>> byRegistration = subscriptions
            .stream()
            .filter(subscription -> registrationOf(subscription).isPresent())
            .collect(Collectors.groupingBy(subscription -> registrationOf(subscription).orElseThrow()));
        if (byRegistration.isEmpty()) {
            return List.of();
        }
        Map<String, FederatedSubscriptionStatus> statuses = statusCrudService
            .findBySubscriptionIds(byRegistration.values().stream().flatMap(List::stream).map(SubscriptionEntity::getId).toList())
            .stream()
            .collect(Collectors.toMap(FederatedSubscriptionStatus::subscriptionId, Function.identity()));
        return byRegistration
            .values()
            .stream()
            .filter(onRegistration ->
                onRegistration.stream().noneMatch(subscription -> mayHoldAccess(subscription, statuses.get(subscription.getId())))
            )
            .map(onRegistration -> onRegistration.stream().max(LAST_CLOSED).orElseThrow())
            .sorted(Comparator.comparing(SubscriptionEntity::getId))
            .flatMap(subscription ->
                orphanStatus(subscription, statuses.get(subscription.getId()), integrationId, organizationId, now)
                    .filter(status -> registrationUse(subscription.getApplicationId()) == RegistrationUse.NONE)
                    .map(status -> new Due(subscription, status, statuses.containsKey(subscription.getId())))
                    .stream()
            )
            .toList();
    }

    private static Optional<FederatedSubscriptionStatus> orphanStatus(
        SubscriptionEntity subscription,
        FederatedSubscriptionStatus stored,
        String integrationId,
        String organizationId,
        Date now
    ) {
        if (stored == null) {
            return Optional.of(
                FederatedSubscriptionStatus.builder()
                    .subscriptionId(subscription.getId())
                    .integrationId(integrationId)
                    .environmentId(subscription.getEnvironmentId())
                    .apiId(subscription.getApiId())
                    .organizationId(organizationId)
                    .updatedAt(now)
                    .build()
                    .deletionAsked(DeletionKind.REGISTRATION, now)
            );
        }
        if (stored.deletionKind() == DeletionKind.REGISTRATION) {
            return stored.deletionState() == FederatedSubscriptionStatus.DeletionState.DONE ? Optional.empty() : Optional.of(stored);
        }
        // The organization the access was read in is the registration's; the integration's may have changed since.
        var registrationOrganizationId = stored.organizationId() != null ? stored.organizationId() : organizationId;
        return Optional.of(
            stored.toBuilder().organizationId(registrationOrganizationId).build().deletionAsked(DeletionKind.REGISTRATION, now)
        );
    }

    /**
     * Whether the subscription may still hold an access on its registration: it is not closed (a failed approval included), its
     * close was not confirmed by the provider, or the access the provider closed is still watched or its deletion not done.
     */
    private static boolean mayHoldAccess(SubscriptionEntity subscription, FederatedSubscriptionStatus status) {
        if (subscription.getStatus() != SubscriptionEntity.Status.CLOSED) {
            return true;
        }
        return (
            FederatedSubscriptionMetadata.has(subscription, FederatedSubscriptionMetadata.CLOSED_IN_GRAVITEE_ONLY) ||
            FederatedSubscriptionMetadata.has(subscription, FederatedSubscriptionMetadata.CLOSED_WITH_OLD_AGENT) ||
            FederatedSubscriptionMetadata.has(subscription, FederatedSubscriptionMetadata.CLOSE_REQUESTED_AT) ||
            accessLeftInProvider(status)
        );
    }

    /** Whether the access the provider closed is still watched, or its deletion not done. */
    private static boolean accessLeftInProvider(FederatedSubscriptionStatus status) {
        return status != null && (status.closedByProviderAndWatched() || status.deletionAskedNotDone(DeletionKind.ACCESS_REQUEST));
    }

    /** The mTLS registration a subscription is on: the one the provider confirmed, or for a failed approval its application's. */
    private static Optional<String> registrationOf(SubscriptionEntity subscription) {
        if (isFailedApproval(subscription)) {
            return Optional.of(MtlsRegistrationPrefix.registrationIdOf(subscription.getApplicationId()));
        }
        return mtlsRegistrationOf(subscription);
    }

    private static boolean isOnRegistrationOf(SubscriptionEntity subscription, String applicationId) {
        return mtlsRegistrationOf(subscription).isPresent() && applicationId.equals(subscription.getApplicationId());
    }

    /** The mTLS registration of its application the provider confirmed for the subscription, never another client. */
    private static Optional<String> mtlsRegistrationOf(SubscriptionEntity subscription) {
        var metadata = subscription.getMetadata();
        if (metadata == null || !"true".equals(metadata.get(METADATA_IDENTITY_CONFIRMED))) {
            return Optional.empty();
        }
        var registrationId = MtlsRegistrationPrefix.registrationIdOf(subscription.getApplicationId());
        return Optional.ofNullable(metadata.get(METADATA_REGISTRATION_ID)).filter(registrationId::equals);
    }
}
