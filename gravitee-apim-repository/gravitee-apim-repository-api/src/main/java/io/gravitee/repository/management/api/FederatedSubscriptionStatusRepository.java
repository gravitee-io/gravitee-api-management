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
package io.gravitee.repository.management.api;

import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.model.FederatedSubscriptionStatus;
import java.util.Collection;
import java.util.List;

/**
 * The provider access state of federated subscriptions, keyed by subscription id.
 *
 * @author GraviteeSource Team
 */
public interface FederatedSubscriptionStatusRepository extends CrudRepository<FederatedSubscriptionStatus, String> {
    /** How many accesses of the integration had at least {@code failures} failed reads in a row. */
    long countByIntegrationIdAndConsecutiveReadFailuresAtLeast(String integrationId, int failures) throws TechnicalException;

    /** Whether an access of the provider organization with this lower-case common name was last read in another status. */
    boolean existsByOrganizationIdAndCommonNameAndStatusNot(String organizationId, String commonName, String status)
        throws TechnicalException;

    List<FederatedSubscriptionStatus> findAllByIds(Collection<String> ids) throws TechnicalException;

    /** The accesses of the integration closed by the provider whose deletion is not in this state. */
    List<FederatedSubscriptionStatus> findAllByIntegrationIdAndClosedByProviderNotNullAndDeletionStateNot(
        String integrationId,
        String deletionState
    ) throws TechnicalException;

    /** The accesses of the integration whose deletion is in one of these states. */
    List<FederatedSubscriptionStatus> findAllByIntegrationIdAndDeletionStateIn(String integrationId, Collection<String> deletionStates)
        throws TechnicalException;

    void deleteByEnvironmentId(String environmentId) throws TechnicalException;
}
