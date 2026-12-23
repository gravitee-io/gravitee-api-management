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
import io.gravitee.apim.core.api.crud_service.ApiCrudService;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.federated_subscription_status.domain_service.ClosedByProviderAccessDomainService;
import io.gravitee.apim.core.subscription.crud_service.SubscriptionCrudService;
import io.gravitee.apim.core.subscription.model.DeletionWarning;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.model.SubscriptionReferenceType;
import io.gravitee.rest.api.service.exceptions.SubscriptionNotFoundException;
import java.util.Objects;
import lombok.RequiredArgsConstructor;

/**
 * Releases the access of a subscription the provider closed: it is no longer watched, and the agent is asked to delete it at its
 * next status sync.
 */
@UseCase
@RequiredArgsConstructor
public class ReleaseFederatedAccessUseCase {

    private final SubscriptionCrudService subscriptionCrudService;
    private final ApiCrudService apiCrudService;
    private final ClosedByProviderAccessDomainService closedByProviderAccessDomainService;

    public Output execute(Input input) {
        var subscription = subscriptionCrudService.get(input.subscriptionId());
        if (
            subscription.getReferenceType() != SubscriptionReferenceType.API ||
            !input.apiId().equals(subscription.getReferenceId()) ||
            !Objects.equals(apiCrudService.get(subscription.getReferenceId()).getEnvironmentId(), input.auditInfo().environmentId())
        ) {
            throw new SubscriptionNotFoundException(input.subscriptionId());
        }
        var warning = closedByProviderAccessDomainService.release(subscription, input.auditInfo());
        return new Output(subscription, warning);
    }

    public record Input(String apiId, String subscriptionId, AuditInfo auditInfo) {}

    public record Output(SubscriptionEntity subscription, DeletionWarning deletionWarning) {}
}
