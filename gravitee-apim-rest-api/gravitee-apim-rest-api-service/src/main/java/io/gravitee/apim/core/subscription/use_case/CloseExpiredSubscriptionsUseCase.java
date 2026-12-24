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
package io.gravitee.apim.core.subscription.use_case;

import static io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata.EXPIRED_CLOSE_REFUSAL;
import static io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata.EXPIRED_CLOSE_REFUSED_SINCE;

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.api.crud_service.ApiCrudService;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.api_product.crud_service.ApiProductCrudService;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.environment.crud_service.EnvironmentCrudService;
import io.gravitee.apim.core.federated_subscription_status.domain_service.FederatedOwnersNoticeDomainService;
import io.gravitee.apim.core.notification.model.hook.FederatedExpiryCloseRefusedApiHookContext;
import io.gravitee.apim.core.notification.model.hook.FederatedExpiryCloseRefusedApplicationHookContext;
import io.gravitee.apim.core.subscription.crud_service.SubscriptionCrudService;
import io.gravitee.apim.core.subscription.domain_service.CloseSubscriptionDomainService;
import io.gravitee.apim.core.subscription.exception.FederatedCloseRefusedException;
import io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.model.SubscriptionReferenceType;
import io.gravitee.apim.core.subscription.query_service.SubscriptionQueryService;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.rest.api.model.context.OriginContext;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import lombok.CustomLog;

@UseCase
@CustomLog
public class CloseExpiredSubscriptionsUseCase {

    /** The reason told to the application owner: the detailed reason is about the API provider's setup. */
    public static final String APPLICATION_OWNER_REFUSAL_REASON = "the API provider did not confirm the close";

    private final SubscriptionQueryService subscriptionQueryService;
    private final SubscriptionCrudService subscriptionCrudService;
    private final EnvironmentCrudService environmentCrudService;
    private final ApiCrudService apiCrudService;
    private final ApiProductCrudService apiProductCrudService;
    private final CloseSubscriptionDomainService closeSubscriptionDomainService;
    private final FederatedOwnersNoticeDomainService federatedOwnersNoticeDomainService;
    private final Set<String> closing = ConcurrentHashMap.newKeySet();

    public CloseExpiredSubscriptionsUseCase(
        SubscriptionQueryService subscriptionQueryService,
        SubscriptionCrudService subscriptionCrudService,
        EnvironmentCrudService environmentCrudService,
        ApiCrudService apiCrudService,
        ApiProductCrudService apiProductCrudService,
        CloseSubscriptionDomainService closeSubscriptionDomainService,
        FederatedOwnersNoticeDomainService federatedOwnersNoticeDomainService
    ) {
        this.subscriptionQueryService = subscriptionQueryService;
        this.subscriptionCrudService = subscriptionCrudService;
        this.environmentCrudService = environmentCrudService;
        this.apiCrudService = apiCrudService;
        this.apiProductCrudService = apiProductCrudService;
        this.closeSubscriptionDomainService = closeSubscriptionDomainService;
        this.federatedOwnersNoticeDomainService = federatedOwnersNoticeDomainService;
    }

    public Output execute(Input input) {
        var expiredSubscriptions = subscriptionQueryService.findExpiredSubscriptions();
        var apis = findApis(expiredSubscriptions);
        if (input.integrationId() != null) {
            expiredSubscriptions = expiredSubscriptions
                .stream()
                .filter(subscription -> isOfIntegration(apis.get(getEffectiveReferenceId(subscription)), input.integrationId()))
                .toList();
        }
        var environmentIdByApiOrProductId = buildEnvironmentIdMap(expiredSubscriptions, apis);

        var closedSubscriptions = new ArrayList<SubscriptionEntity>();
        for (var subscription : expiredSubscriptions) {
            // The scheduled job and the retry after a status report may overlap
            if (!closing.add(subscription.getId())) {
                continue;
            }
            try {
                close(
                    subscription,
                    environmentIdByApiOrProductId,
                    apis.get(getEffectiveReferenceId(subscription)),
                    input.auditActor()
                ).ifPresent(closedSubscriptions::add);
            } catch (RuntimeException e) {
                log.error("Failed to close the expired subscription {}", subscription.getId(), e);
            } finally {
                closing.remove(subscription.getId());
            }
        }

        return new Output(closedSubscriptions);
    }

    /** Empty when the provider side refused the close: the subscription stays accepted, with the reason. */
    private Optional<SubscriptionEntity> close(
        SubscriptionEntity subscription,
        Map<String, String> environmentIdByApiOrProductId,
        Api api,
        AuditActor auditActor
    ) {
        if (isStillNotFound(subscription)) {
            return Optional.empty();
        }
        var environment = environmentCrudService.get(resolveEnvironmentId(subscription, environmentIdByApiOrProductId));
        var auditInfo = AuditInfo.builder()
            .organizationId(environment.getOrganizationId())
            .environmentId(environment.getId())
            .actor(auditActor)
            .build();
        try {
            return Optional.of(closeSubscriptionDomainService.closeSubscription(subscription.getId(), auditInfo));
        } catch (FederatedCloseRefusedException e) {
            recordRefusal(subscription.getId(), e.getReason(), environment.getOrganizationId(), api);
            return Optional.empty();
        }
    }

    /** Nothing is sent for an access the provider reports missing: one refusal is recorded, not one at each run. */
    private boolean isStillNotFound(SubscriptionEntity subscription) {
        return (
            FederatedSubscriptionMetadata.expiredCloseRefusedSince(subscription) != null &&
            closeSubscriptionDomainService
                .notFoundRefusal(subscription)
                .filter(reason -> reason.equals(subscription.getMetadata().get(EXPIRED_CLOSE_REFUSAL)))
                .isPresent()
        );
    }

    /** Both owners are told at the first refusal only. */
    private void recordRefusal(String subscriptionId, String reason, String organizationId, Api api) {
        var current = subscriptionCrudService.get(subscriptionId);
        if (current.getStatus() != SubscriptionEntity.Status.ACCEPTED) {
            return;
        }
        var marks = new HashMap<String, String>();
        marks.put(EXPIRED_CLOSE_REFUSAL, reason);
        var firstRefusal = FederatedSubscriptionMetadata.expiredCloseRefusedSince(current) == null;
        if (firstRefusal) {
            marks.put(EXPIRED_CLOSE_REFUSED_SINCE, String.valueOf(TimeProvider.instantNow().toEpochMilli()));
        }
        // Marked before sending, so a notice that fails is not sent again at each run
        subscriptionCrudService.update(FederatedSubscriptionMetadata.with(current, marks));
        if (firstRefusal) {
            tellOwners(current, reason, organizationId, api);
        }
    }

    private void tellOwners(SubscriptionEntity subscription, String reason, String organizationId, Api api) {
        federatedOwnersNoticeDomainService.tell(
            organizationId,
            api,
            new FederatedExpiryCloseRefusedApiHookContext(
                api.getId(),
                subscription.getApplicationId(),
                subscription.getPlanId(),
                subscription.getId(),
                reason
            ),
            new FederatedExpiryCloseRefusedApplicationHookContext(
                subscription.getApplicationId(),
                api.getId(),
                subscription.getPlanId(),
                subscription.getId(),
                APPLICATION_OWNER_REFUSAL_REASON
            )
        );
    }

    private static boolean isOfIntegration(Api api, String integrationId) {
        return (
            api != null &&
            api.getOriginContext() instanceof OriginContext.Integration integration &&
            integrationId.equals(integration.integrationId())
        );
    }

    private Map<String, Api> findApis(List<SubscriptionEntity> subscriptions) {
        var apiIds = subscriptions
            .stream()
            .filter(subscription -> subscription.getReferenceType() != SubscriptionReferenceType.API_PRODUCT)
            .map(this::getEffectiveReferenceId)
            .filter(Objects::nonNull)
            .distinct()
            .toList();
        var apis = new HashMap<String, Api>();
        if (!apiIds.isEmpty()) {
            apiCrudService.findByIds(apiIds).forEach(api -> apis.put(api.getId(), api));
        }
        return apis;
    }

    private Map<String, String> buildEnvironmentIdMap(List<SubscriptionEntity> subscriptions, Map<String, Api> apis) {
        Set<String> apiProductIds = new HashSet<>();
        for (var subscription : subscriptions) {
            var referenceId = getEffectiveReferenceId(subscription);
            if (referenceId != null && subscription.getReferenceType() == SubscriptionReferenceType.API_PRODUCT) {
                apiProductIds.add(referenceId);
            }
        }

        var environmentIdByApiOrProductId = new HashMap<String, String>();
        apis.forEach((id, api) -> environmentIdByApiOrProductId.put(id, api.getEnvironmentId()));
        if (!apiProductIds.isEmpty()) {
            apiProductCrudService
                .findByIds(apiProductIds)
                .forEach(apiProduct -> environmentIdByApiOrProductId.put(apiProduct.getId(), apiProduct.getEnvironmentId()));
        }
        return environmentIdByApiOrProductId;
    }

    private String getEffectiveReferenceId(SubscriptionEntity subscription) {
        return subscription.getReferenceType() != null && subscription.getReferenceId() != null
            ? subscription.getReferenceId()
            : subscription.getApiId();
    }

    private String resolveEnvironmentId(SubscriptionEntity subscription, Map<String, String> environmentIdByApiOrProductId) {
        // Always derive environment from API/Product
        var apiOrProductId = getEffectiveReferenceId(subscription);
        var environmentId = apiOrProductId != null ? environmentIdByApiOrProductId.get(apiOrProductId) : null;
        if (environmentId == null) {
            throw new IllegalStateException(
                "Subscription %s has no resolvable referenceId/apiId to determine environment".formatted(subscription.getId())
            );
        }
        return environmentId;
    }

    /** With an integration id, only the expired subscriptions to the APIs of this integration are closed. */
    public record Input(AuditActor auditActor, String integrationId) {
        public Input(AuditActor auditActor) {
            this(auditActor, null);
        }
    }

    public record Output(List<SubscriptionEntity> closedSubscriptions) {}
}
