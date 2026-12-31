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
package io.gravitee.apim.core.integration.domain_service;

import io.gravitee.apim.core.DomainService;
import io.gravitee.apim.core.application.crud_service.ApplicationCrudService;
import io.gravitee.apim.core.cn_reservation.crud_service.CnReservationCrudService;
import io.gravitee.apim.core.cn_reservation.model.CnReservation;
import io.gravitee.apim.core.federated_subscription_status.crud_service.FederatedSubscriptionStatusCrudService;
import io.gravitee.apim.core.federated_subscription_status.domain_service.FederatedAccessProperties;
import io.gravitee.apim.core.federated_subscription_status.domain_service.LeftoverAccessDomainService;
import io.gravitee.apim.core.federated_subscription_status.domain_service.WatchedAccessDomainService;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus.DeletionKind;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus.Status;
import io.gravitee.apim.core.integration.model.Integration;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.apim.core.integration.model.IntegrationHealth;
import io.gravitee.apim.core.integration.model.IntegrationHealth.AccessLeftToRemove;
import io.gravitee.apim.core.integration.model.IntegrationHealth.AccessToRemoveByHand;
import io.gravitee.apim.core.integration.model.IntegrationHealth.PlanNotFound;
import io.gravitee.apim.core.integration.model.IntegrationHealth.ReservedCn;
import io.gravitee.apim.core.integration.model.IntegrationHealth.Stuck;
import io.gravitee.apim.core.integration.model.IntegrationHealth.UnavailableFact;
import io.gravitee.apim.core.integration.model.WatchedEntry;
import io.gravitee.apim.core.plan.crud_service.PlanCrudService;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.query_service.SubscriptionQueryService;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.rest.api.model.BaseApplicationEntity;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;

/**
 * Counts what is stuck on the federated mTLS subscriptions of an integration, from what the status sync stored, and lists
 * what is left to follow up.
 */
@CustomLog
@DomainService
@RequiredArgsConstructor
public class IntegrationHealthDomainService {

    static final Duration STUCK_AFTER = Duration.ofHours(1);
    /** A subscription Not found in Solace waits for an environment admin's "Close in Gravitee only". */
    static final Duration NOT_FOUND_STUCK_AFTER = Duration.ofHours(24);
    static final int IDS_PER_QUERY = 500;

    private final WatchedAccessDomainService watchedAccessDomainService;
    private final SubscriptionQueryService subscriptionQueryService;
    private final FederatedSubscriptionStatusCrudService statusCrudService;
    private final FederatedAccessProperties federatedAccessProperties;
    private final PlanCrudService planCrudService;
    private final CnReservationCrudService cnReservationCrudService;
    private final ApplicationCrudService applicationCrudService;
    private final LeftoverAccessDomainService leftoverAccessDomainService;

    /**
     * Only the integration's existing APIs are read, so the subscriptions of deleted APIs are not counted. Closed subscriptions
     * are read from the accesses the provider closed that are not deleted yet, and from those closed without the provider
     * confirming it.
     *
     * @param canReadApplication whether the caller may read the application of this id
     */
    public IntegrationHealth healthOf(Integration.ApiIntegration integration, Predicate<String> canReadApplication) {
        var apiIds = watchedAccessDomainService.apiIdsOf(integration);
        var active = subscriptionQueryService.findActiveByApiIds(apiIds);
        var subscriptions = active
            .stream()
            .filter(subscription -> subscription.getFederatedMtlsCommonName() != null)
            .toList();
        var statuses = statusCrudService
            .findBySubscriptionIds(active.stream().map(SubscriptionEntity::getId).toList())
            .stream()
            .collect(Collectors.toMap(FederatedSubscriptionStatus::subscriptionId, Function.identity()));

        var error = new ArrayList<Instant>();
        var unknown = new ArrayList<Instant>();
        var notFound = new ArrayList<Instant>();
        var approved = new ArrayList<Instant>();
        var held = new ArrayList<Instant>();
        var expiredStillLive = new ArrayList<Instant>();
        for (var subscription : subscriptions) {
            held.add(heldSince(subscription));
            if (subscription.isPending()) {
                continue;
            }
            if (subscription.getStatus() == SubscriptionEntity.Status.ACCEPTED) {
                expiredStillLive.add(FederatedSubscriptionMetadata.expiredCloseRefusedSince(subscription));
            }
            var status = statuses.get(subscription.getId());
            if (status == null || status.unknown()) {
                unknown.add(unknownSince(subscription, status));
            } else {
                switch (status.status()) {
                    case ERROR -> error.add(instant(status.statusSince()));
                    case NOT_FOUND -> notFound.add(instant(status.statusSince()));
                    case APPROVED -> approved.add(instant(status.statusSince()));
                    default -> {
                        // Live or on its way out: nothing stuck
                    }
                }
            }
        }
        var closedByProvider = statusCrudService
            .findClosedByProviderNotDeleted(integration.id())
            .stream()
            .filter(status -> apiIds.contains(status.apiId()) && status.commonName() != null)
            .filter(status -> status.deletionKind() != DeletionKind.REGISTRATION);
        var closedWithAccessLeft = watchedAccessDomainService
            .subscriptionsOf(integration)
            .stream()
            .filter(FederatedSubscriptionMetadata::closedAndWatched)
            .toList();
        var closedStatuses = statusCrudService.findBySubscriptionIds(closedWithAccessLeft.stream().map(SubscriptionEntity::getId).toList());
        var liveOnClosed = Stream.concat(closedByProvider, closedStatuses.stream())
            .map(status -> instant(status.liveAccessOnClosedSince()))
            .toList();

        var now = TimeProvider.instantNow();
        var state = integration.agentStateOrInitial();
        var unavailable = new ArrayList<UnavailableFact>();
        var plansNotFound = orUnavailable(UnavailableFact.PLANS_NOT_FOUND, unavailable, integration, () -> plansNotFound(active));
        var accessesLeftToRemove = orUnavailable(UnavailableFact.ACCESSES_LEFT_TO_REMOVE, unavailable, integration, () ->
            accessesLeftToRemove(leftoverAccessDomainService.deletionsLeft(integration))
        );
        var reservations = orUnavailable(UnavailableFact.RESERVED_CNS, unavailable, integration, () ->
            reservations(integration, canReadApplication)
        );
        var unreadAccessRequests = orUnavailable(UnavailableFact.UNREAD_ACCESS_REQUESTS, unavailable, integration, () ->
            unreadAccessRequests(integration)
        );
        return new IntegrationHealth(
            subscriptions.size(),
            stuck(error, STUCK_AFTER, now),
            stuck(unknown, STUCK_AFTER, now),
            stuck(notFound, NOT_FOUND_STUCK_AFTER, now),
            stuck(approved, federatedAccessProperties.approvalWaitBound().plus(STUCK_AFTER), now),
            stuck(held, STUCK_AFTER, now),
            stuck(liveOnClosed, STUCK_AFTER, now),
            stuck(expiredStillLive, STUCK_AFTER, now),
            oldestSuccessfulRead(state, active, statuses),
            state.heldSince(),
            oldest(Stream.concat(Stream.of(state.couldNotSyncSince()), statusSyncErrorSince(statuses.values()))),
            plansNotFound,
            accessesLeftToRemove,
            accessesToRemoveByHand(closedWithAccessLeft, closedStatuses),
            reservations != null ? reservations.here() : null,
            reservations != null ? reservations.elsewhere() : null,
            unreadAccessRequests,
            unavailable
        );
    }

    /** One fact that cannot be read is named and left out, so the others are still given. */
    private static <T> T orUnavailable(
        UnavailableFact fact,
        List<UnavailableFact> unavailable,
        Integration.ApiIntegration integration,
        Supplier<T> read
    ) {
        try {
            return read.get();
        } catch (RuntimeException e) {
            log.warn("Unable to read {} for the health of integration {}", fact, integration.id(), e);
            unavailable.add(fact);
            return null;
        }
    }

    /** Whatever the time since the last read failed, as the next sync may already read it. */
    private Stuck unreadAccessRequests(Integration.ApiIntegration integration) {
        var watched = watchedAccessDomainService.watchedList(integration).stream().map(WatchedEntry::subscriptionId).toList();
        var unread = statusCrudService
            .findBySubscriptionIds(watched)
            .stream()
            .map(status -> instant(status.unreadableSince()))
            .filter(Objects::nonNull)
            .toList();
        return unread.isEmpty() ? Stuck.NONE : new Stuck(unread.size(), oldest(unread.stream()));
    }

    private record Reservations(List<ReservedCn> here, int elsewhere) {}

    private Reservations reservations(Integration.ApiIntegration integration, Predicate<String> canReadApplication) {
        var organizationId = integration.agentStateOrInitial().recordedOrganizationId();
        // Before an organization is recorded, no reservation belongs to this integration
        var all = organizationId == null ? List.<CnReservation>of() : cnReservationCrudService.findByOrganizationId(organizationId);
        // Reservations of other environments are only counted
        var here = all
            .stream()
            .filter(reservation -> integration.environmentId().equals(reservation.environmentId()))
            .toList();
        return new Reservations(reservedCns(here, integration.environmentId(), canReadApplication), all.size() - here.size());
    }

    private static Instant oldestSuccessfulRead(
        IntegrationAgentState state,
        List<SubscriptionEntity> subscriptions,
        Map<String, FederatedSubscriptionStatus> statuses
    ) {
        if (state.held()) {
            return null;
        }
        return oldest(
            subscriptions
                .stream()
                .filter(subscription -> subscription.isAccepted() || subscription.isPaused())
                .map(subscription -> statuses.get(subscription.getId()))
                .filter(Objects::nonNull)
                .map(status -> instant(status.lastReadAt()))
        );
    }

    private static Instant oldest(Stream<Instant> instants) {
        return instants.filter(Objects::nonNull).min(Comparator.naturalOrder()).orElse(null);
    }

    /** Since the first read that still fails, among those that failed enough times to raise a status sync error. */
    private static Stream<Instant> statusSyncErrorSince(Collection<FederatedSubscriptionStatus> statuses) {
        return statuses
            .stream()
            .filter(status -> status.consecutiveReadFailures() >= FederatedSubscriptionStatus.READ_FAILURES_FOR_SYNC_ERROR)
            .map(status -> instant(status.unreadableSince()));
    }

    private List<PlanNotFound> plansNotFound(List<SubscriptionEntity> subscriptions) {
        var planIds = subscriptions.stream().map(SubscriptionEntity::getPlanId).filter(Objects::nonNull).distinct().toList();
        if (planIds.isEmpty()) {
            return List.of();
        }
        var plans = new ArrayList<Plan>();
        for (int from = 0; from < planIds.size(); from += IDS_PER_QUERY) {
            plans.addAll(planCrudService.findByIds(planIds.subList(from, Math.min(from + IDS_PER_QUERY, planIds.size()))));
        }
        return plans
            .stream()
            .filter(plan -> plan.getFederatedPlanDefinition() != null && plan.getFederatedPlanDefinition().isNotFoundAtProvider())
            .sorted(Comparator.comparing(Plan::getId))
            .map(plan ->
                new PlanNotFound(
                    plan.getReferenceId(),
                    plan.getId(),
                    plan.getName(),
                    instant(plan.getFederatedPlanDefinition().getNotFoundSince()),
                    subscriptions
                        .stream()
                        .filter(subscription -> plan.getId().equals(subscription.getPlanId()))
                        .map(SubscriptionEntity::getId)
                        .sorted()
                        .toList()
                )
            )
            .toList();
    }

    private static List<AccessLeftToRemove> accessesLeftToRemove(Collection<FederatedSubscriptionStatus> statuses) {
        return statuses
            .stream()
            .sorted(Comparator.comparing(FederatedSubscriptionStatus::subscriptionId))
            .map(status ->
                new AccessLeftToRemove(
                    status.subscriptionId(),
                    status.deletionKind(),
                    status.deletionState(),
                    status.deletionLastOutcome(),
                    instant(status.deletionListedAt())
                )
            )
            .toList();
    }

    /** Every one not confirmed gone, read or not, except those the provider reports rejected or revoked: nothing is left to remove. */
    private static List<AccessToRemoveByHand> accessesToRemoveByHand(
        List<SubscriptionEntity> closedWithAccessLeft,
        Collection<FederatedSubscriptionStatus> statuses
    ) {
        var statusById = statuses.stream().collect(Collectors.toMap(FederatedSubscriptionStatus::subscriptionId, Function.identity()));
        return closedWithAccessLeft
            .stream()
            .flatMap(subscription -> WatchedAccessDomainService.watchedEntryOf(subscription).stream())
            .sorted(Comparator.comparing(WatchedEntry::subscriptionId))
            .map(entry -> {
                var status = statusById.get(entry.subscriptionId());
                return new AccessToRemoveByHand(
                    entry.subscriptionId(),
                    entry.accessRequestId(),
                    status != null ? status.status() : null,
                    status != null ? instant(status.lastReadAt()) : null,
                    entry.identityConfirmed()
                );
            })
            .filter(access -> access.lastKnownStatus() != Status.REJECTED && access.lastKnownStatus() != Status.REVOKED)
            .toList();
    }

    /** The holder is named only to a caller who may read its application, with all names read in one call. */
    private List<ReservedCn> reservedCns(List<CnReservation> reservations, String environmentId, Predicate<String> canReadApplication) {
        var readable = reservations
            .stream()
            .map(CnReservation::applicationId)
            .filter(Objects::nonNull)
            .distinct()
            .filter(canReadApplication)
            .toList();
        var names = readable.isEmpty()
            ? Map.<String, String>of()
            : applicationCrudService
                .findByIds(readable, environmentId)
                .stream()
                .collect(Collectors.toMap(BaseApplicationEntity::getId, BaseApplicationEntity::getName));
        return reservations
            .stream()
            .sorted(Comparator.comparing(CnReservation::commonName))
            .map(reservation ->
                readable.contains(reservation.applicationId())
                    ? new ReservedCn(reservation.commonName(), reservation.applicationId(), names.get(reservation.applicationId()))
                    : new ReservedCn(reservation.commonName(), null, null)
            )
            .toList();
    }

    private static Stuck stuck(List<Instant> since, Duration after, Instant now) {
        var stuck = since
            .stream()
            .filter(Objects::nonNull)
            .filter(entered -> entered.plus(after).isBefore(now))
            .toList();
        return stuck.isEmpty() ? Stuck.NONE : new Stuck(stuck.size(), stuck.stream().min(Comparator.naturalOrder()).orElseThrow());
    }

    /** Since the last read failed, or since the acceptance when nothing was read. */
    private static Instant unknownSince(SubscriptionEntity subscription, FederatedSubscriptionStatus status) {
        if (status != null && status.unreadableSince() != null) {
            return status.unreadableSince().toInstant();
        }
        return subscription.getProcessedAt() != null ? subscription.getProcessedAt().toInstant() : null;
    }

    private static Instant heldSince(SubscriptionEntity subscription) {
        return FederatedSubscriptionMetadata.heldSince(subscription.getMetadata()).orElse(null);
    }

    private static Instant instant(Date date) {
        return date != null ? date.toInstant() : null;
    }
}
