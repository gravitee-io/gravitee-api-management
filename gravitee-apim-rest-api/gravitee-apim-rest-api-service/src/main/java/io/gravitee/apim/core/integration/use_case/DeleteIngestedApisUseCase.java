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
package io.gravitee.apim.core.integration.use_case;

import static io.gravitee.apim.core.api.domain_service.ApiIndexerDomainService.oneShotIndexation;

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.api.crud_service.ApiCrudService;
import io.gravitee.apim.core.api.domain_service.ApiIndexerDomainService;
import io.gravitee.apim.core.api.domain_service.ApiMetadataDomainService;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.api.model.ApiFieldFilter;
import io.gravitee.apim.core.api.model.ApiSearchCriteria;
import io.gravitee.apim.core.api.query_service.ApiQueryService;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.ApiAuditLogEntity;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.audit.model.event.ApiAuditEvent;
import io.gravitee.apim.core.documentation.domain_service.DeleteApiDocumentationDomainService;
import io.gravitee.apim.core.documentation.query_service.PageQueryService;
import io.gravitee.apim.core.membership.domain_service.DeleteMembershipDomainService;
import io.gravitee.apim.core.plan.domain_service.DeletePlanDomainService;
import io.gravitee.apim.core.plan.query_service.PlanQueryService;
import io.gravitee.apim.core.subscription.domain_service.DeleteSubscriptionDomainService;
import io.gravitee.apim.core.subscription.domain_service.FederatedSubscriptionsClosureDomainService;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.query_service.SubscriptionQueryService;
import io.gravitee.apim.core.subscription_form.domain_service.RemoveApiFromSubscriptionFormDomainService;
import io.gravitee.common.utils.TimeProvider;
import io.reactivex.rxjava3.core.Flowable;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import lombok.Builder;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;

@CustomLog
@UseCase
@RequiredArgsConstructor
public class DeleteIngestedApisUseCase {

    private final ApiQueryService apiQueryService;
    private final PlanQueryService planQueryService;
    private final SubscriptionQueryService subscriptionQueryService;
    private final FederatedSubscriptionsClosureDomainService federatedSubscriptionsClosureDomainService;
    private final DeleteSubscriptionDomainService deleteSubscriptionDomainService;
    private final DeletePlanDomainService deletePlanDomainService;
    private final PageQueryService pageQueryService;
    private final DeleteApiDocumentationDomainService deleteApiDocumentationDomainService;
    private final AuditDomainService auditDomainService;
    private final ApiMetadataDomainService apiMetadataDomainService;
    private final DeleteMembershipDomainService deleteMembershipDomainService;
    private final ApiCrudService apiCrudService;
    private final ApiIndexerDomainService apiIndexerDomainService;
    private final RemoveApiFromSubscriptionFormDomainService removeApiFromSubscriptionFormDomainService;

    public Output execute(Input input) {
        var skippedCounter = new AtomicInteger();
        var errorCounter = new AtomicInteger();
        var deletedCounter = new AtomicInteger();

        var apisToDelete = apiQueryService
            .search(
                ApiSearchCriteria.builder().integrationId(input.integrationId).build(),
                null,
                ApiFieldFilter.builder().pictureExcluded(true).definitionExcluded(true).build()
            )
            .toList();
        var leftoversByApi = closeSubscriptionsAndReadLeftoversOf(
            apisToDelete
                .stream()
                .filter(api -> api.getApiLifecycleState() != Api.ApiLifecycleState.PUBLISHED)
                .toList(),
            input
        );

        Flowable.fromIterable(apisToDelete)
            .subscribe(
                api -> {
                    if (api.getApiLifecycleState().equals(Api.ApiLifecycleState.PUBLISHED)) {
                        skippedCounter.incrementAndGet();
                    } else {
                        delete(api, input.auditInfo);
                        federatedSubscriptionsClosureDomainService.endWatchedLeftovers(
                            leftoversByApi.getOrDefault(api.getId(), List.of()),
                            input.auditInfo
                        );
                        deletedCounter.incrementAndGet();
                    }
                },
                exception -> {
                    log.error("Error to delete ingested APi", exception);
                    errorCounter.incrementAndGet();
                }
            )
            .dispose();

        return new Output(deletedCounter.get(), skippedCounter.get(), errorCounter.get());
    }

    /**
     * Refused as a whole, nothing closed or deleted, when a federated close cannot be confirmed or a subscription's access
     * may remain in the provider without the caller's acknowledgement. Returns the leftovers by API.
     */
    private Map<String, List<SubscriptionEntity>> closeSubscriptionsAndReadLeftoversOf(List<Api> apis, Input input) {
        var plans = apis
            .stream()
            .flatMap(api -> planQueryService.findAllByApiId(api.getId()).stream())
            .toList();
        var subscriptionIds = plans
            .stream()
            .flatMap(plan -> subscriptionQueryService.findSubscriptionsByPlan(plan.getId()).stream())
            .map(SubscriptionEntity::getId)
            .toList();
        federatedSubscriptionsClosureDomainService.checkLeftoversAcknowledged(subscriptionIds, input.acknowledged);
        var activeSubscriptionIds = plans
            .stream()
            .flatMap(plan -> subscriptionQueryService.findActiveSubscriptionsByPlan(plan.getId()).stream())
            .map(SubscriptionEntity::getId)
            .toList();
        if (input.closeInGraviteeOnly) {
            federatedSubscriptionsClosureDomainService.closeAllOrInGraviteeOnly(activeSubscriptionIds, input.acknowledged, input.auditInfo);
        } else {
            federatedSubscriptionsClosureDomainService.closeAll(activeSubscriptionIds, input.auditInfo);
        }
        return federatedSubscriptionsClosureDomainService
            .leftovers(subscriptionIds)
            .stream()
            .collect(Collectors.groupingBy(SubscriptionEntity::referenceIdOrApiId));
    }

    @Builder
    public record Input(String integrationId, AuditInfo auditInfo, boolean closeInGraviteeOnly, boolean acknowledged) {}

    public record Output(int deleted, int skipped, int errors) {}

    private void delete(Api api, AuditInfo auditInfo) {
        var apiId = api.getId();

        planQueryService
            .findAllByApiId(apiId)
            .forEach(plan -> {
                subscriptionQueryService
                    .findSubscriptionsByPlan(plan.getId())
                    .forEach(subscription -> deleteSubscriptionDomainService.delete(subscription, auditInfo));

                //Delete plans
                deletePlanDomainService.delete(plan, auditInfo);
            });

        //Delete pages
        pageQueryService.searchByApiId(apiId).forEach(page -> deleteApiDocumentationDomainService.delete(api, page.getId(), auditInfo));

        //Delete API Index
        apiIndexerDomainService.delete(oneShotIndexation(auditInfo), api);

        //Delete membership
        deleteMembershipDomainService.deleteApiMemberships(apiId, auditInfo);

        //Delete metadata
        apiMetadataDomainService.deleteApiMetadata(apiId, auditInfo);

        //Remove from the subscription form dedicated to it
        removeApiFromSubscriptionFormDomainService.removeApi(api.getEnvironmentId(), apiId);

        //Delete API
        apiCrudService.delete(api.getId());

        //Audit
        createAuditLog(auditInfo, api);
    }

    private void createAuditLog(AuditInfo auditInfo, Api api) {
        auditDomainService.createApiAuditLog(
            ApiAuditLogEntity.builder()
                .organizationId(auditInfo.organizationId())
                .environmentId(auditInfo.environmentId())
                .apiId(api.getId())
                .event(ApiAuditEvent.API_DELETED)
                .actor(auditInfo.actor())
                .oldValue(api)
                .createdAt(TimeProvider.now())
                .properties(Collections.emptyMap())
                .build()
        );
    }
}
