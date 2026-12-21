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
package io.gravitee.repository.mongodb.management.internal.federatedsubscriptionstatus;

import io.gravitee.repository.mongodb.management.internal.model.FederatedSubscriptionStatusMongo;
import java.util.Collection;
import java.util.List;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

/**
 * @author GraviteeSource Team
 */
@Repository
public interface FederatedSubscriptionStatusMongoRepository extends MongoRepository<FederatedSubscriptionStatusMongo, String> {
    long countByIntegrationIdAndConsecutiveReadFailuresGreaterThanEqual(String integrationId, int failures);

    boolean existsByOrganizationIdAndCommonNameAndStatusNot(String organizationId, String commonName, String status);

    List<FederatedSubscriptionStatusMongo> findAllByIntegrationIdAndClosedByProviderNotNullAndDeletionStateNot(
        String integrationId,
        String deletionState
    );

    List<FederatedSubscriptionStatusMongo> findAllByIntegrationIdAndDeletionStateIn(
        String integrationId,
        Collection<String> deletionStates
    );
}
