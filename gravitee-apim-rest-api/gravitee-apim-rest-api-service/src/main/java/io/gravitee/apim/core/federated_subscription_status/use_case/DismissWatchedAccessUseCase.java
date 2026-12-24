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
import io.gravitee.apim.core.exception.NotAllowedDomainException;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.federated_subscription_status.domain_service.WatchedAccessDomainService;
import io.gravitee.apim.core.integration.crud_service.IntegrationCrudService;
import io.gravitee.apim.core.integration.exception.IntegrationNotFoundException;
import io.gravitee.apim.core.permission.domain_service.PermissionDomainService;
import io.gravitee.apim.core.subscription.crud_service.SubscriptionCrudService;
import io.gravitee.apim.core.subscription.domain_service.FederatedSubscriptionsClosureDomainService;
import io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.rest.api.service.exceptions.SubscriptionNotFoundException;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;

/**
 * Ends the watch on what a closed subscription may have left in the provider, when the provider never confirmed its identity.
 * What was created there remains.
 */
@UseCase
@RequiredArgsConstructor
public class DismissWatchedAccessUseCase {

    private final IntegrationCrudService integrationCrudService;
    private final SubscriptionCrudService subscriptionCrudService;
    private final ApiCrudService apiCrudService;
    private final PermissionDomainService permissionDomainService;
    private final AuditDomainService auditDomainService;

    public void execute(Input input) {
        var auditInfo = input.auditInfo();
        integrationCrudService
            .findApiIntegrationById(input.integrationId())
            .filter(found -> found.environmentId().equals(auditInfo.environmentId()))
            .orElseThrow(() -> new IntegrationNotFoundException(input.integrationId()));
        if (!permissionDomainService.isAdmin(auditInfo.organizationId(), auditInfo.environmentId(), auditInfo.actor().userId())) {
            throw new NotAllowedDomainException("Only an environment admin can dismiss a watched access.");
        }
        var subscription = subscriptionCrudService.get(input.subscriptionId());
        apiCrudService
            .findById(subscription.getApiId())
            .flatMap(FederatedSubscriptionsClosureDomainService::integrationIdOf)
            .filter(input.integrationId()::equals)
            .orElseThrow(() -> new SubscriptionNotFoundException(input.subscriptionId()));
        var entry = Optional.of(subscription)
            .filter(FederatedSubscriptionMetadata::closedAndWatched)
            .flatMap(WatchedAccessDomainService::watchedEntryOf)
            .filter(watched -> !watched.identityConfirmed())
            .orElseThrow(() ->
                new ValidationDomainException(
                    "Only the watched access of a closed subscription, with an identity the provider has not confirmed, can be dismissed.",
                    Map.of("subscriptionId", subscription.getId())
                )
            );
        subscriptionCrudService.update(
            FederatedSubscriptionMetadata.with(subscription, Map.of(FederatedSubscriptionMetadata.WATCH_DISMISSED, "true"))
        );
        auditDomainService.createApiAuditLog(
            ApiAuditLogEntity.builder()
                .actor(input.auditInfo().actor())
                .organizationId(input.auditInfo().organizationId())
                .environmentId(input.auditInfo().environmentId())
                .apiId(subscription.getApiId())
                .event(SubscriptionAuditEvent.SUBSCRIPTION_WATCH_DISMISSED)
                .oldValue(null)
                .newValue(entry)
                .createdAt(TimeProvider.now())
                .properties(Map.of(AuditProperties.APPLICATION, subscription.getApplicationId()))
                .build()
        );
    }

    public record Input(String integrationId, String subscriptionId, AuditInfo auditInfo) {}
}
