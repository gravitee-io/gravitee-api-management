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
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.query_service.SolaceNotFoundQueryService;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.FederatedSubscriptionStatusRepository;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

/** Not found while the last status read is not found, read failures since included. */
@Service
public class SolaceNotFoundQueryServiceImpl implements SolaceNotFoundQueryService {

    private final FederatedSubscriptionStatusRepository repository;

    public SolaceNotFoundQueryServiceImpl(@Lazy FederatedSubscriptionStatusRepository repository) {
        this.repository = repository;
    }

    @Override
    public boolean isNotFound(SubscriptionEntity subscription) {
        try {
            return repository
                .findById(subscription.getId())
                .filter(status -> FederatedSubscriptionStatus.Status.NOT_FOUND.name().equals(status.getStatus()))
                .isPresent();
        } catch (TechnicalException e) {
            throw new TechnicalDomainException(
                "An error occurred while finding the provider status of subscription " + subscription.getId(),
                e
            );
        }
    }
}
