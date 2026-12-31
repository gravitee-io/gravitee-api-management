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
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.ApiAuditLogEntity;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.audit.model.AuditProperties;
import io.gravitee.apim.core.audit.model.event.SubscriptionAuditEvent;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.subscription.crud_service.SubscriptionCrudService;
import io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.model.SubscriptionReferenceType;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.rest.api.service.exceptions.SubscriptionNotFoundException;
import java.util.Map;
import java.util.Objects;
import lombok.RequiredArgsConstructor;

/**
 * Dismisses the flag of a subscription whose access the provider had already ended before the upgrade. The subscription keeps
 * its status, and APIM still never closes it itself.
 */
@UseCase
@RequiredArgsConstructor
public class DismissUpgradeFlagUseCase {

    private final SubscriptionCrudService subscriptionCrudService;
    private final ApiCrudService apiCrudService;
    private final AuditDomainService auditDomainService;

    public Output execute(Input input) {
        var subscription = subscriptionCrudService.get(input.subscriptionId());
        if (
            subscription.getReferenceType() != SubscriptionReferenceType.API ||
            !input.apiId().equals(subscription.getReferenceId()) ||
            !Objects.equals(apiCrudService.get(subscription.getReferenceId()).getEnvironmentId(), input.auditInfo().environmentId())
        ) {
            throw new SubscriptionNotFoundException(input.subscriptionId());
        }
        var reason = input.reason().trim();
        if (reason.isEmpty()) {
            throw new ValidationDomainException(
                "A reason is required to dismiss the flag.",
                Map.of("subscriptionId", subscription.getId())
            );
        }
        if (
            !(subscription.isAccepted() || subscription.isPaused()) ||
            !FederatedSubscriptionMetadata.has(subscription, FederatedSubscriptionMetadata.ENDED_BEFORE_UPGRADE) ||
            FederatedSubscriptionMetadata.has(subscription, FederatedSubscriptionMetadata.ENDED_BEFORE_UPGRADE_DISMISSED)
        ) {
            throw new ValidationDomainException(
                "This subscription has no flag to dismiss.",
                Map.of("subscriptionId", subscription.getId())
            );
        }
        var dismissed = subscriptionCrudService.update(
            FederatedSubscriptionMetadata.with(subscription, Map.of(FederatedSubscriptionMetadata.ENDED_BEFORE_UPGRADE_DISMISSED, "true"))
        );
        auditDomainService.createApiAuditLog(
            ApiAuditLogEntity.builder()
                .actor(input.auditInfo().actor())
                .organizationId(input.auditInfo().organizationId())
                .environmentId(input.auditInfo().environmentId())
                .apiId(subscription.getApiId())
                .event(SubscriptionAuditEvent.SUBSCRIPTION_UPGRADE_FLAG_DISMISSED)
                .oldValue(null)
                .newValue(new Dismissal(subscription.getId(), reason))
                .createdAt(TimeProvider.now())
                .properties(Map.of(AuditProperties.APPLICATION, subscription.getApplicationId()))
                .build()
        );
        return new Output(dismissed);
    }

    public record Input(String apiId, String subscriptionId, String reason, AuditInfo auditInfo) {}

    private record Dismissal(String subscriptionId, String reason) {}

    public record Output(SubscriptionEntity subscription) {}
}
