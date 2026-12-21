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
package io.gravitee.apim.infra.crud_service.federated_subscription_status;

import static io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus.READ_FAILURES_FOR_SYNC_ERROR;

import io.gravitee.apim.core.exception.TechnicalDomainException;
import io.gravitee.apim.core.federated_subscription_status.crud_service.FederatedSubscriptionStatusCrudService;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import io.gravitee.apim.infra.adapter.FederatedSubscriptionStatusAdapter;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.FederatedSubscriptionStatusRepository;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

@Component
public class FederatedSubscriptionStatusCrudServiceImpl implements FederatedSubscriptionStatusCrudService {

    /** Ids per query: a JDBC IN clause takes one parameter per id, and databases cap the parameters of a statement. */
    static final int IDS_PER_QUERY = 500;

    private final FederatedSubscriptionStatusRepository repository;

    public FederatedSubscriptionStatusCrudServiceImpl(@Lazy FederatedSubscriptionStatusRepository repository) {
        this.repository = repository;
    }

    @Override
    public Optional<FederatedSubscriptionStatus> findBySubscriptionId(String subscriptionId) {
        try {
            return repository.findById(subscriptionId).map(FederatedSubscriptionStatusAdapter.INSTANCE::toDomain);
        } catch (TechnicalException e) {
            throw new TechnicalDomainException("An error occurred while finding the provider status of subscription " + subscriptionId, e);
        }
    }

    @Override
    public FederatedSubscriptionStatus create(FederatedSubscriptionStatus status) {
        try {
            return FederatedSubscriptionStatusAdapter.INSTANCE.toDomain(
                repository.create(FederatedSubscriptionStatusAdapter.INSTANCE.toRepo(status))
            );
        } catch (TechnicalException e) {
            throw new TechnicalDomainException(
                "An error occurred while creating the provider status of subscription " + status.subscriptionId(),
                e
            );
        }
    }

    @Override
    public FederatedSubscriptionStatus update(FederatedSubscriptionStatus status) {
        try {
            return FederatedSubscriptionStatusAdapter.INSTANCE.toDomain(
                repository.update(FederatedSubscriptionStatusAdapter.INSTANCE.toRepo(status))
            );
        } catch (TechnicalException e) {
            throw new TechnicalDomainException(
                "An error occurred while updating the provider status of subscription " + status.subscriptionId(),
                e
            );
        }
    }

    @Override
    public List<FederatedSubscriptionStatus> findBySubscriptionIds(Collection<String> subscriptionIds) {
        // Distinct, so that no status is found twice across batches
        var ids = List.copyOf(new LinkedHashSet<>(subscriptionIds));
        var statuses = new ArrayList<FederatedSubscriptionStatus>();
        try {
            for (int from = 0; from < ids.size(); from += IDS_PER_QUERY) {
                repository
                    .findAllByIds(ids.subList(from, Math.min(from + IDS_PER_QUERY, ids.size())))
                    .stream()
                    .map(FederatedSubscriptionStatusAdapter.INSTANCE::toDomain)
                    .forEach(statuses::add);
            }
            return statuses;
        } catch (TechnicalException e) {
            throw new TechnicalDomainException(
                "An error occurred while finding the provider statuses of " + ids.size() + " subscriptions",
                e
            );
        }
    }

    @Override
    public List<FederatedSubscriptionStatus> findClosedByProviderNotDeleted(String integrationId) {
        try {
            return repository
                .findAllByIntegrationIdAndClosedByProviderNotNullAndDeletionStateNot(
                    integrationId,
                    FederatedSubscriptionStatus.DeletionState.DONE.name()
                )
                .stream()
                .map(FederatedSubscriptionStatusAdapter.INSTANCE::toDomain)
                .toList();
        } catch (TechnicalException e) {
            throw new TechnicalDomainException(
                "An error occurred while finding the accesses closed by the provider of integration " + integrationId,
                e
            );
        }
    }

    @Override
    public List<FederatedSubscriptionStatus> findDeletionsLeft(String integrationId) {
        try {
            return repository
                .findAllByIntegrationIdAndDeletionStateIn(
                    integrationId,
                    List.of(
                        FederatedSubscriptionStatus.DeletionState.PENDING.name(),
                        FederatedSubscriptionStatus.DeletionState.LISTED.name()
                    )
                )
                .stream()
                .map(FederatedSubscriptionStatusAdapter.INSTANCE::toDomain)
                .toList();
        } catch (TechnicalException e) {
            throw new TechnicalDomainException("An error occurred while finding the deletions left of integration " + integrationId, e);
        }
    }

    @Override
    public void delete(String subscriptionId) {
        try {
            repository.delete(subscriptionId);
        } catch (TechnicalException e) {
            throw new TechnicalDomainException("An error occurred while deleting the provider status of subscription " + subscriptionId, e);
        }
    }

    @Override
    public boolean hasStatusSyncError(String integrationId) {
        try {
            return repository.countByIntegrationIdAndConsecutiveReadFailuresAtLeast(integrationId, READ_FAILURES_FOR_SYNC_ERROR) > 0;
        } catch (TechnicalException e) {
            throw new TechnicalDomainException(
                "An error occurred while counting the failing status reads of integration " + integrationId,
                e
            );
        }
    }
}
