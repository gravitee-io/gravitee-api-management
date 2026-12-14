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
package io.gravitee.apim.core.federated_subscription_status.use_case;

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.federated_subscription_status.crud_service.FederatedSubscriptionStatusCrudService;
import io.gravitee.apim.core.federated_subscription_status.domain_service.ClosedByProviderAccessDomainService;
import io.gravitee.apim.core.federated_subscription_status.domain_service.ClosedByProviderAccessDomainService.Deletion;
import io.gravitee.apim.core.federated_subscription_status.domain_service.LeftoverAccessDomainService;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus.DeletionKind;
import io.gravitee.apim.core.integration.crud_service.IntegrationCrudService;
import io.gravitee.apim.core.subscription.crud_service.SubscriptionCrudService;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.rest.api.service.exceptions.SubscriptionNotFoundException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;

/**
 * Lists to an integration's agent what to delete, and records it as listed: the released accesses, then what failed approvals
 * left and the orphan mTLS registrations. Called once the agent holds the watched list without the released accesses, so that it
 * no longer reads what it deletes.
 */
@UseCase
@RequiredArgsConstructor
public class ListAccessDeletionsUseCase {

    /** The most deletions one reply lists: the agent queues at most as many outcomes. */
    static final int MAX_DELETIONS = 1_000;

    private final FederatedSubscriptionStatusCrudService statusCrudService;
    private final SubscriptionCrudService subscriptionCrudService;
    private final IntegrationCrudService integrationCrudService;
    private final LeftoverAccessDomainService leftoverAccessDomainService;

    public Output execute(Input input) {
        var now = TimeProvider.instantNow();
        var deletions = new ArrayList<Deletion>();
        for (var status : statusCrudService.findClosedByProviderNotDeleted(input.integrationId())) {
            if (deletions.size() >= MAX_DELETIONS) {
                return new Output(deletions);
            }
            closedSubscriptionOf(status, now).ifPresent(subscription -> {
                var listed = statusCrudService.update(status.deletionListed(Date.from(now)));
                deletions.add(ClosedByProviderAccessDomainService.deletionOf(subscription, listed));
            });
        }
        var integration = integrationCrudService.findApiIntegrationById(input.integrationId());
        if (integration.isEmpty()) {
            return new Output(deletions);
        }
        for (var due : leftoverAccessDomainService.dueDeletions(integration.get(), now)) {
            if (deletions.size() >= MAX_DELETIONS) {
                break;
            }
            var listed = due.status().deletionListed(Date.from(now));
            listed = due.stored() ? statusCrudService.update(listed) : statusCrudService.create(listed);
            LeftoverAccessDomainService.deletionOf(due.subscription(), listed).ifPresent(deletions::add);
        }
        return new Output(deletions);
    }

    /** A released access asked for deletion; a registration asked on a closed subscription is one of the leftovers. */
    private Optional<SubscriptionEntity> closedSubscriptionOf(FederatedSubscriptionStatus status, Instant now) {
        if (!status.deletionDue(now) || status.releasedAt() == null || status.deletionKind() == DeletionKind.REGISTRATION) {
            return Optional.empty();
        }
        // Re-read: only a closed subscription is ever deleted in the provider, never an accepted or paused one.
        try {
            return Optional.of(subscriptionCrudService.get(status.subscriptionId())).filter(
                subscription -> subscription.getStatus() == SubscriptionEntity.Status.CLOSED
            );
        } catch (SubscriptionNotFoundException e) {
            return Optional.empty();
        }
    }

    public record Input(String integrationId) {}

    public record Output(List<Deletion> deletions) {}
}
