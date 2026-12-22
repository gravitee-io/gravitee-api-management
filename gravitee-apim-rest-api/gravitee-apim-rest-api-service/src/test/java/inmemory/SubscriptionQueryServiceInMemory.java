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

import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.query_service.SubscriptionQueryService;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public class SubscriptionQueryServiceInMemory implements SubscriptionQueryService, InMemoryAlternative<SubscriptionEntity> {

    private final ArrayList<SubscriptionEntity> storage;

    public SubscriptionQueryServiceInMemory() {
        storage = new ArrayList<>();
    }

    public SubscriptionQueryServiceInMemory(SubscriptionCrudServiceInMemory subscriptionCrudServiceInMemory) {
        storage = subscriptionCrudServiceInMemory.storage;
    }

    @Override
    public List<SubscriptionEntity> findExpiredSubscriptions() {
        return storage
            .stream()
            .filter(
                subscription ->
                    subscription.getStatus().equals(SubscriptionEntity.Status.ACCEPTED) &&
                    subscription.getEndingAt().isBefore(ZonedDateTime.now())
            )
            .toList();
    }

    @Override
    public List<SubscriptionEntity> findSubscriptionsByPlan(String planId) {
        return storage
            .stream()
            .filter(subscription -> subscription.getPlanId().equals(planId))
            .toList();
    }

    @Override
    public List<SubscriptionEntity> findActiveSubscriptionsByPlan(String planId) {
        return storage
            .stream()
            .filter(
                subscription ->
                    List.of(
                        SubscriptionEntity.Status.ACCEPTED,
                        SubscriptionEntity.Status.PENDING,
                        SubscriptionEntity.Status.PAUSED
                    ).contains(subscription.getStatus()) &&
                    subscription.getPlanId().equals(planId)
            )
            .toList();
    }

    @Override
    public List<SubscriptionEntity> findAcceptedByApplicationIds(Set<String> applicationIds) {
        return storage
            .stream()
            .filter(s -> applicationIds.contains(s.getApplicationId()))
            .filter(s -> s.getStatus() == SubscriptionEntity.Status.ACCEPTED)
            .toList();
    }

    @Override
    public List<SubscriptionEntity> findActiveByApplicationIdAndApiId(String applicationId, String apiId) {
        return storage
            .stream()
            .filter(
                subscription ->
                    List.of(
                        SubscriptionEntity.Status.ACCEPTED,
                        SubscriptionEntity.Status.PENDING,
                        SubscriptionEntity.Status.PAUSED
                    ).contains(subscription.getStatus()) &&
                    apiId.equals(subscription.getApiId()) &&
                    applicationId.equals(subscription.getApplicationId())
            )
            .toList();
    }

    @Override
    public Optional<SubscriptionEntity> findByIdAndApiId(String subscriptionId, String apiId) {
        return storage
            .stream()
            .filter(subscription -> subscription.getId().equals(subscriptionId) && apiId.equals(subscription.getApiId()))
            .findFirst();
    }

    @Override
    public void initWith(List<SubscriptionEntity> items) {
        storage.clear();
        storage.addAll(items);
    }

    @Override
    public void reset() {
        storage.clear();
    }

    @Override
    public List<SubscriptionEntity> storage() {
        return Collections.unmodifiableList(storage);
    }
}
