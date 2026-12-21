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
package io.gravitee.apim.core.federated_subscription_status.crud_service;

import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface FederatedSubscriptionStatusCrudService {
    Optional<FederatedSubscriptionStatus> findBySubscriptionId(String subscriptionId);

    FederatedSubscriptionStatus create(FederatedSubscriptionStatus status);

    FederatedSubscriptionStatus update(FederatedSubscriptionStatus status);

    List<FederatedSubscriptionStatus> findBySubscriptionIds(Collection<String> subscriptionIds);

    /** The accesses of the integration closed by the provider whose deletion is not done: watched, or released. */
    List<FederatedSubscriptionStatus> findClosedByProviderNotDeleted(String integrationId);

    /** The accesses of the integration whose deletion is asked or listed, and not done yet. */
    List<FederatedSubscriptionStatus> findDeletionsLeft(String integrationId);

    void delete(String subscriptionId);

    /** Whether one access of the integration had {@link FederatedSubscriptionStatus#READ_FAILURES_FOR_SYNC_ERROR} failed reads in a row. */
    boolean hasStatusSyncError(String integrationId);
}
