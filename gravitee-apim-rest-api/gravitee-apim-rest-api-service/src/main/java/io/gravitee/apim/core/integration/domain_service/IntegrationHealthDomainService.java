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
import io.gravitee.apim.core.federated_subscription_status.crud_service.FederatedSubscriptionStatusCrudService;
import io.gravitee.apim.core.federated_subscription_status.domain_service.FederatedAccessProperties;
import io.gravitee.apim.core.federated_subscription_status.domain_service.WatchedAccessDomainService;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus.DeletionKind;
import io.gravitee.apim.core.integration.model.Integration;
import io.gravitee.apim.core.integration.model.IntegrationHealth;
import io.gravitee.apim.core.integration.model.IntegrationHealth.Stuck;
import io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.query_service.SubscriptionQueryService;
import io.gravitee.common.utils.TimeProvider;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;

/** Counts what is stuck on the federated mTLS subscriptions of an integration, from what the status sync stored. */
@DomainService
@RequiredArgsConstructor
public class IntegrationHealthDomainService {

    static final Duration STUCK_AFTER = Duration.ofHours(1);
    /** A subscription Not found in Solace waits for an environment admin's "Close in Gravitee only". */
    static final Duration NOT_FOUND_STUCK_AFTER = Duration.ofHours(24);

    private final WatchedAccessDomainService watchedAccessDomainService;
    private final SubscriptionQueryService subscriptionQueryService;
    private final FederatedSubscriptionStatusCrudService statusCrudService;
    private final FederatedAccessProperties federatedAccessProperties;

    /**
     * Only the integration's existing APIs are read, so the subscriptions of deleted APIs are not counted. Closed subscriptions
     * are read from the accesses the provider closed that are not deleted yet.
     */
    public IntegrationHealth healthOf(Integration.ApiIntegration integration) {
        var apiIds = watchedAccessDomainService.apiIdsOf(integration);
        var subscriptions = subscriptionQueryService
            .findActiveByApiIds(apiIds)
            .stream()
            .filter(subscription -> subscription.getFederatedMtlsCommonName() != null)
            .toList();
        var statuses = statusCrudService
            .findBySubscriptionIds(subscriptions.stream().map(SubscriptionEntity::getId).toList())
            .stream()
            .collect(Collectors.toMap(FederatedSubscriptionStatus::subscriptionId, Function.identity()));

        var error = new ArrayList<Instant>();
        var unknown = new ArrayList<Instant>();
        var notFound = new ArrayList<Instant>();
        var approved = new ArrayList<Instant>();
        var held = new ArrayList<Instant>();
        for (var subscription : subscriptions) {
            held.add(heldSince(subscription));
            if (subscription.isPending()) {
                continue;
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
        var liveOnClosed = statusCrudService
            .findClosedByProviderNotDeleted(integration.id())
            .stream()
            .filter(status -> apiIds.contains(status.apiId()) && status.commonName() != null)
            .filter(status -> status.deletionKind() != DeletionKind.REGISTRATION)
            .map(status -> instant(status.liveAccessOnClosedSince()))
            .toList();

        var now = TimeProvider.instantNow();
        return new IntegrationHealth(
            subscriptions.size(),
            stuck(error, STUCK_AFTER, now),
            stuck(unknown, STUCK_AFTER, now),
            stuck(notFound, NOT_FOUND_STUCK_AFTER, now),
            stuck(approved, federatedAccessProperties.approvalWaitBound().plus(STUCK_AFTER), now),
            stuck(held, STUCK_AFTER, now),
            stuck(liveOnClosed, STUCK_AFTER, now)
        );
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
