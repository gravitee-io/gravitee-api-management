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
package io.gravitee.apim.infra.query_service.subscription;

import io.gravitee.apim.core.exception.TechnicalDomainException;
import io.gravitee.apim.core.subscription.model.ExpiringSubscription;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.model.SubscriptionReferenceType;
import io.gravitee.apim.core.subscription.query_service.SubscriptionQueryService;
import io.gravitee.apim.infra.adapter.SubscriptionAdapter;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.SubscriptionRepository;
import io.gravitee.repository.management.api.search.SubscriptionCriteria;
import io.gravitee.repository.management.model.Subscription;
import io.gravitee.rest.api.model.SubscriptionStatus;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

@Service
public class SubscriptionQueryServiceImpl implements SubscriptionQueryService {

    private static final List<String> ACTIVE_STATUSES = List.of(
        SubscriptionStatus.ACCEPTED.name(),
        SubscriptionStatus.PENDING.name(),
        SubscriptionStatus.PAUSED.name()
    );

    /** APIs per search: a JDBC search binds each API id twice, and databases cap the parameters of a statement. */
    static final int API_IDS_PER_QUERY = 500;

    private final SubscriptionRepository subscriptionRepository;
    private final SubscriptionAdapter subscriptionAdapter;

    public SubscriptionQueryServiceImpl(@Lazy SubscriptionRepository subscriptionRepository, SubscriptionAdapter subscriptionAdapter) {
        this.subscriptionRepository = subscriptionRepository;
        this.subscriptionAdapter = subscriptionAdapter;
    }

    @Override
    public List<SubscriptionEntity> findExpiredSubscriptions() {
        SubscriptionCriteria criteria = SubscriptionCriteria.builder()
            .statuses(List.of(SubscriptionStatus.ACCEPTED.name()))
            .endingAtBefore(new Date().getTime())
            .build();

        try {
            return subscriptionRepository.searchUnordered(criteria).stream().map(subscriptionAdapter::toEntity).toList();
        } catch (TechnicalException e) {
            throw new TechnicalManagementException("An error occurs while trying to find expired subscription", e);
        }
    }

    @Override
    public List<ExpiringSubscription> findExpiringSubscriptions(
        Instant now,
        List<Integer> daysBuckets,
        long windowMs,
        List<SubscriptionStatus> statuses
    ) {
        if (daysBuckets == null || daysBuckets.isEmpty()) {
            return List.of();
        }
        long oneDayMs = Duration.ofDays(1).toMillis();
        long min = daysBuckets.stream().min(Comparator.naturalOrder()).get();
        long max = daysBuckets.stream().max(Comparator.naturalOrder()).get();
        long nowMs = now.toEpochMilli();
        long endingAfter = nowMs + min * oneDayMs;
        long endingBefore = nowMs + max * oneDayMs + windowMs;

        SubscriptionCriteria criteria = SubscriptionCriteria.builder()
            .statuses(statuses.stream().map(SubscriptionStatus::name).toList())
            .endingAtAfter(endingAfter)
            .endingAtBefore(endingBefore)
            .build();

        try {
            return subscriptionRepository.searchUnordered(criteria).stream().map(SubscriptionQueryServiceImpl::toExpiring).toList();
        } catch (TechnicalException e) {
            throw new TechnicalManagementException("An error occurs while trying to find expiring subscriptions", e);
        }
    }

    private static ExpiringSubscription toExpiring(Subscription s) {
        ZonedDateTime ending = s.getEndingAt() == null ? null : s.getEndingAt().toInstant().atZone(ZoneOffset.UTC);
        return new ExpiringSubscription(
            s.getId(),
            s.getApi(),
            s.getPlan(),
            s.getApplication(),
            s.getSubscribedBy(),
            ending,
            s.getDaysToExpirationOnLastNotification()
        );
    }

    @Override
    public List<SubscriptionEntity> findSubscriptionsByPlan(String planId) {
        SubscriptionCriteria criteria = SubscriptionCriteria.builder().plans(List.of(planId)).build();

        try {
            return subscriptionRepository.search(criteria).stream().map(subscriptionAdapter::toEntity).toList();
        } catch (TechnicalException e) {
            throw new TechnicalDomainException("An error occurs while trying to find plan's subscription", e);
        }
    }

    @Override
    public List<SubscriptionEntity> findActiveSubscriptionsByPlan(String planId) {
        SubscriptionCriteria criteria = SubscriptionCriteria.builder().plans(List.of(planId)).statuses(ACTIVE_STATUSES).build();

        try {
            return subscriptionRepository.search(criteria).stream().map(subscriptionAdapter::toEntity).toList();
        } catch (TechnicalException e) {
            throw new TechnicalDomainException("An error occurs while trying to find active plan's subscription", e);
        }
    }

    @Override
    public List<SubscriptionEntity> findActiveByApplicationIdAndApiId(String applicationId, String apiId) {
        return findActiveByApplicationIdsAndApiIds(Set.of(applicationId), Set.of(apiId));
    }

    @Override
    public List<SubscriptionEntity> findActiveByApplicationIdsAndApiIds(Set<String> applicationIds, Set<String> apiIds) {
        var criteria = SubscriptionCriteria.builder()
            .statuses(ACTIVE_STATUSES)
            // Not apis(): the repositories ignore it unless referenceTypes is set
            .referenceType(io.gravitee.repository.management.model.SubscriptionReferenceType.API)
            .referenceIds(List.copyOf(apiIds))
            .applications(List.copyOf(applicationIds))
            .build();
        try {
            return subscriptionRepository.search(criteria).stream().map(subscriptionAdapter::toEntity).toList();
        } catch (TechnicalException e) {
            throw new TechnicalDomainException("An error occurs while trying to find subscriptions", e);
        }
    }

    @Override
    public List<SubscriptionEntity> findAcceptedByApplicationIds(Set<String> applicationIds) {
        if (applicationIds.isEmpty()) {
            return List.of();
        }
        var criteria = SubscriptionCriteria.builder()
            .statuses(List.of(SubscriptionStatus.ACCEPTED.name()))
            .applications(List.copyOf(applicationIds))
            .build();
        try {
            return subscriptionRepository.search(criteria).stream().map(subscriptionAdapter::toEntity).toList();
        } catch (TechnicalException e) {
            throw new TechnicalDomainException("An error occurs while trying to find the subscriptions of applications", e);
        }
    }

    @Override
    public List<SubscriptionEntity> findActiveByApiIds(Set<String> apiIds) {
        if (apiIds.isEmpty()) {
            // No API, nothing to read
            return List.of();
        }
        var ids = List.copyOf(apiIds);
        var subscriptions = new ArrayList<SubscriptionEntity>();
        try {
            for (int from = 0; from < ids.size(); from += API_IDS_PER_QUERY) {
                var criteria = SubscriptionCriteria.builder()
                    .statuses(ACTIVE_STATUSES)
                    .referenceType(io.gravitee.repository.management.model.SubscriptionReferenceType.API)
                    .referenceIds(ids.subList(from, Math.min(from + API_IDS_PER_QUERY, ids.size())))
                    .build();
                subscriptionRepository.search(criteria).stream().map(subscriptionAdapter::toEntity).forEach(subscriptions::add);
            }
            return subscriptions;
        } catch (TechnicalException e) {
            throw new TechnicalDomainException(
                "An error occurs while trying to find the active subscriptions of " + apiIds.size() + " APIs",
                e
            );
        }
    }

    @Override
    public List<SubscriptionEntity> findActiveByApplicationIdAndPlanSecurityTypes(
        String applicationId,
        Collection<String> planSecurityTypes
    ) {
        var criteria = SubscriptionCriteria.builder()
            .statuses(ACTIVE_STATUSES)
            .applications(List.of(applicationId))
            .planSecurityTypes(planSecurityTypes)
            .build();

        try {
            return subscriptionRepository.search(criteria).stream().map(subscriptionAdapter::toEntity).toList();
        } catch (TechnicalException e) {
            throw new TechnicalDomainException("An error occurs while trying to find subscriptions by plan security types", e);
        }
    }

    @Override
    public List<SubscriptionEntity> findActiveByApplicationIdAndReferenceIdAndReferenceType(
        String applicationId,
        String referenceId,
        SubscriptionReferenceType referenceType
    ) {
        try {
            io.gravitee.repository.management.model.SubscriptionReferenceType repoReferenceType =
                io.gravitee.repository.management.model.SubscriptionReferenceType.valueOf(referenceType.name());
            var criteria = SubscriptionCriteria.builder()
                .statuses(ACTIVE_STATUSES)
                .referenceIds(List.of(referenceId))
                .referenceType(repoReferenceType)
                .applications(List.of(applicationId))
                .build();

            return subscriptionRepository.search(criteria).stream().map(subscriptionAdapter::toEntity).toList();
        } catch (TechnicalException e) {
            throw new TechnicalDomainException("An error occurs while trying to find subscriptions", e);
        }
    }

    @Override
    public List<SubscriptionEntity> findAllByReferenceIdAndReferenceType(String referenceId, SubscriptionReferenceType referenceType) {
        try {
            // Convert core enum to repository enum
            io.gravitee.repository.management.model.SubscriptionReferenceType repoReferenceType =
                io.gravitee.repository.management.model.SubscriptionReferenceType.valueOf(referenceType.name());
            return subscriptionRepository
                .findByReferenceIdAndReferenceType(referenceId, repoReferenceType)
                .stream()
                .map(subscriptionAdapter::toEntity)
                .toList();
        } catch (TechnicalException e) {
            throw new TechnicalDomainException("An error occurs while trying to find subscriptions by reference", e);
        }
    }

    @Override
    public Optional<SubscriptionEntity> findByIdAndReferenceIdAndReferenceType(
        String subscriptionId,
        String referenceId,
        SubscriptionReferenceType referenceType
    ) {
        try {
            io.gravitee.repository.management.model.SubscriptionReferenceType repoReferenceType =
                io.gravitee.repository.management.model.SubscriptionReferenceType.valueOf(referenceType.name());
            return subscriptionRepository
                .findByIdAndReferenceIdAndReferenceType(subscriptionId, referenceId, repoReferenceType)
                .map(subscriptionAdapter::toEntity);
        } catch (TechnicalException e) {
            throw new TechnicalDomainException("An error occurs while trying to find subscription by id and reference", e);
        }
    }
}
