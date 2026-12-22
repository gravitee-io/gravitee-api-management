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
package io.gravitee.apim.infra.query_service.cn_reservation;

import io.gravitee.apim.core.cn_reservation.query_service.EventPortalCnQueryService;
import io.gravitee.apim.core.exception.TechnicalDomainException;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.FederatedSubscriptionStatusRepository;
import java.util.Locale;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

/**
 * Answered from the stored access statuses: shown while an access of the organization with that CN was last read in any status
 * other than not found. The contract carries no credential, so a registration that holds the CN without an access request is not
 * seen here.
 */
@Service
public class EventPortalCnQueryServiceImpl implements EventPortalCnQueryService {

    private final FederatedSubscriptionStatusRepository repository;

    public EventPortalCnQueryServiceImpl(@Lazy FederatedSubscriptionStatusRepository repository) {
        this.repository = repository;
    }

    @Override
    public boolean isShown(String organizationId, String commonName) {
        if (organizationId == null || commonName == null) {
            return false;
        }
        try {
            return repository.existsByOrganizationIdAndCommonNameAndStatusNot(
                organizationId,
                commonName.toLowerCase(Locale.ROOT),
                FederatedSubscriptionStatus.Status.NOT_FOUND.name()
            );
        } catch (TechnicalException e) {
            throw new TechnicalDomainException("An error occurred while finding the accesses of a CN in organization " + organizationId, e);
        }
    }
}
