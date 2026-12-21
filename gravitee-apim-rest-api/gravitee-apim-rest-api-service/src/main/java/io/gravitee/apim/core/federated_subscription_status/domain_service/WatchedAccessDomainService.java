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

import static io.gravitee.apim.core.integration.model.IntegrationSubscription.METADATA_ACCESS_REQUEST_ID;
import static io.gravitee.apim.core.integration.model.IntegrationSubscription.METADATA_IDENTITY_CONFIRMED;
import static io.gravitee.apim.core.integration.model.IntegrationSubscription.METADATA_REGISTRATION_ID;

import io.gravitee.apim.core.DomainService;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.api.model.ApiFieldFilter;
import io.gravitee.apim.core.api.model.ApiSearchCriteria;
import io.gravitee.apim.core.api.query_service.ApiQueryService;
import io.gravitee.apim.core.federated_subscription_status.crud_service.FederatedSubscriptionStatusCrudService;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import io.gravitee.apim.core.integration.model.Integration;
import io.gravitee.apim.core.integration.model.WatchedEntry;
import io.gravitee.apim.core.subscription.crud_service.SubscriptionCrudService;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.model.SubscriptionReferenceType;
import io.gravitee.apim.core.subscription.query_service.SubscriptionQueryService;
import io.gravitee.rest.api.service.exceptions.SubscriptionNotFoundException;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;

/**
 * The accesses an integration's agent reads at each status sync: the accepted and paused subscriptions of the integration's APIs
 * whose identity the provider confirmed, the subscriptions the provider closed whose access is not released, and the failed
 * approvals still watched.
 */
@DomainService
@RequiredArgsConstructor
public class WatchedAccessDomainService {

    private final ApiQueryService apiQueryService;
    private final SubscriptionQueryService subscriptionQueryService;
    private final SubscriptionCrudService subscriptionCrudService;
    private final FederatedSubscriptionStatusCrudService statusCrudService;

    /** Empty while the integration is held, so that the agent reads nothing. Ordered by subscription id. */
    public List<WatchedEntry> watchedList(Integration.ApiIntegration integration) {
        var state = integration.agentStateOrInitial();
        if (state.held()) {
            return List.of();
        }
        var active = subscriptionsOf(integration)
            .stream()
            .map(subscription ->
                LeftoverAccessDomainService.isFailedApproval(subscription)
                    ? Optional.of(LeftoverAccessDomainService.watchedEntryOf(subscription))
                    : watchedEntryOf(subscription)
            )
            .flatMap(Optional::stream);
        return Stream.concat(active, closedByProvider(integration).stream())
            .sorted(Comparator.comparing(WatchedEntry::subscriptionId))
            .toList();
    }

    /** Every subscription of the integration's APIs, whatever its status. */
    public List<SubscriptionEntity> subscriptionsOf(Integration.ApiIntegration integration) {
        // ponytail: reads them all at each status report; a query by status and plan type if integrations grow large
        return apiIdsOf(integration)
            .stream()
            .flatMap(apiId -> subscriptionQueryService.findAllByReferenceIdAndReferenceType(apiId, SubscriptionReferenceType.API).stream())
            .toList();
    }

    /** The ids of the integration's existing APIs. */
    public Set<String> apiIdsOf(Integration.ApiIntegration integration) {
        var criteria = ApiSearchCriteria.builder().integrationId(integration.id()).environmentId(integration.environmentId()).build();
        try (
            var apis = apiQueryService.search(
                criteria,
                null,
                ApiFieldFilter.builder().definitionExcluded(true).pictureExcluded(true).build()
            )
        ) {
            return apis.map(Api::getId).collect(Collectors.toCollection(LinkedHashSet::new));
        }
    }

    private List<WatchedEntry> closedByProvider(Integration.ApiIntegration integration) {
        return statusCrudService
            .findClosedByProviderNotDeleted(integration.id())
            .stream()
            .filter(FederatedSubscriptionStatus::closedByProviderAndWatched)
            .flatMap(status -> find(status.subscriptionId()).stream())
            .filter(subscription -> subscription.getStatus() == SubscriptionEntity.Status.CLOSED)
            .map(WatchedAccessDomainService::recordedEntryOf)
            .flatMap(Optional::stream)
            .toList();
    }

    private Optional<SubscriptionEntity> find(String subscriptionId) {
        try {
            return Optional.of(subscriptionCrudService.get(subscriptionId));
        } catch (SubscriptionNotFoundException e) {
            return Optional.empty();
        }
    }

    /**
     * The entry of an accepted or paused subscription with a confirmed identity. The access request defaults to the subscription
     * id, the id the provider gives an access request created without one.
     */
    public static Optional<WatchedEntry> watchedEntryOf(SubscriptionEntity subscription) {
        if (!(subscription.isAccepted() || subscription.isPaused())) {
            return Optional.empty();
        }
        return recordedEntryOf(subscription);
    }

    /** The entry of the access recorded on a subscription whose identity the provider confirmed, whatever its status. */
    public static Optional<WatchedEntry> recordedEntryOf(SubscriptionEntity subscription) {
        Map<String, String> metadata = subscription.getMetadata();
        if (metadata == null) {
            return Optional.empty();
        }
        var registrationId = metadata.get(METADATA_REGISTRATION_ID);
        if (!"true".equals(metadata.get(METADATA_IDENTITY_CONFIRMED)) || registrationId == null || registrationId.isBlank()) {
            return Optional.empty();
        }
        var accessRequestId = metadata.get(METADATA_ACCESS_REQUEST_ID);
        return Optional.of(
            new WatchedEntry(
                subscription.getId(),
                registrationId,
                accessRequestId != null && !accessRequestId.isBlank() ? accessRequestId : subscription.getId(),
                true,
                false
            )
        );
    }

    /** Whether a status the agent read is for the access recorded on the subscription. */
    public static boolean readsRecordedAccess(WatchedEntry recorded, String registrationId, String accessRequestId) {
        return Objects.equals(recorded.registrationId(), registrationId) && Objects.equals(recorded.accessRequestId(), accessRequestId);
    }
}
