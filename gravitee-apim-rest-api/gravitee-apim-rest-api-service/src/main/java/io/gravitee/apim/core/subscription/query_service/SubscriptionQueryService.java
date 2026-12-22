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
package io.gravitee.apim.core.subscription.query_service;

import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface SubscriptionQueryService {
    List<SubscriptionEntity> findExpiredSubscriptions();

    List<SubscriptionEntity> findSubscriptionsByPlan(String planId);

    List<SubscriptionEntity> findActiveSubscriptionsByPlan(String planId);

    List<SubscriptionEntity> findActiveByApplicationIdAndApiId(String applicationId, String apiId);

    Optional<SubscriptionEntity> findByIdAndApiId(String subscriptionId, String apiId);

    /** Accepted subscriptions of the applications, whatever they subscribe to and whatever their environment. */
    List<SubscriptionEntity> findAcceptedByApplicationIds(Set<String> applicationIds);
}
