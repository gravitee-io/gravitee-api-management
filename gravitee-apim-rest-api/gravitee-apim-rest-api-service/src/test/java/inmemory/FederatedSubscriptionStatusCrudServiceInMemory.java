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
package inmemory;

import static io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus.READ_FAILURES_FOR_SYNC_ERROR;

import io.gravitee.apim.core.federated_subscription_status.crud_service.FederatedSubscriptionStatusCrudService;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

public class FederatedSubscriptionStatusCrudServiceInMemory
    implements FederatedSubscriptionStatusCrudService, InMemoryAlternative<FederatedSubscriptionStatus> {

    private final List<FederatedSubscriptionStatus> storage = new ArrayList<>();
    private boolean failReads;

    public void failReads() {
        failReads = true;
    }

    @Override
    public Optional<FederatedSubscriptionStatus> findBySubscriptionId(String subscriptionId) {
        return storage
            .stream()
            .filter(status -> status.subscriptionId().equals(subscriptionId))
            .findFirst();
    }

    @Override
    public FederatedSubscriptionStatus create(FederatedSubscriptionStatus status) {
        if (findBySubscriptionId(status.subscriptionId()).isPresent()) {
            throw new IllegalStateException("A provider status already exists for subscription " + status.subscriptionId());
        }
        storage.add(status);
        return status;
    }

    @Override
    public FederatedSubscriptionStatus update(FederatedSubscriptionStatus status) {
        var index = findIndex(storage, stored -> stored.subscriptionId().equals(status.subscriptionId())).orElseThrow(() ->
            new IllegalStateException("No provider status for subscription " + status.subscriptionId())
        );
        storage.set(index, status);
        return status;
    }

    @Override
    public List<FederatedSubscriptionStatus> findBySubscriptionIds(Collection<String> subscriptionIds) {
        if (failReads) {
            throw new IllegalStateException("Provider statuses unavailable");
        }
        return storage
            .stream()
            .filter(status -> subscriptionIds.contains(status.subscriptionId()))
            .toList();
    }

    @Override
    public List<FederatedSubscriptionStatus> findClosedByProviderNotDeleted(String integrationId) {
        return storage
            .stream()
            .filter(status -> status.integrationId().equals(integrationId))
            .filter(status -> status.closedByProvider() != null && status.deletionState() != FederatedSubscriptionStatus.DeletionState.DONE)
            .toList();
    }

    @Override
    public List<FederatedSubscriptionStatus> findDeletionsLeft(String integrationId) {
        return storage
            .stream()
            .filter(status -> status.integrationId().equals(integrationId))
            .filter(
                status ->
                    status.deletionState() == FederatedSubscriptionStatus.DeletionState.PENDING ||
                    status.deletionState() == FederatedSubscriptionStatus.DeletionState.LISTED
            )
            .toList();
    }

    @Override
    public void delete(String subscriptionId) {
        storage.removeIf(status -> status.subscriptionId().equals(subscriptionId));
    }

    @Override
    public boolean hasStatusSyncError(String integrationId) {
        return storage
            .stream()
            .anyMatch(
                status -> status.integrationId().equals(integrationId) && status.consecutiveReadFailures() >= READ_FAILURES_FOR_SYNC_ERROR
            );
    }

    @Override
    public void initWith(List<FederatedSubscriptionStatus> items) {
        reset();
        storage.addAll(items);
    }

    @Override
    public void reset() {
        failReads = false;
        storage.clear();
    }

    @Override
    public List<FederatedSubscriptionStatus> storage() {
        return Collections.unmodifiableList(storage);
    }
}
