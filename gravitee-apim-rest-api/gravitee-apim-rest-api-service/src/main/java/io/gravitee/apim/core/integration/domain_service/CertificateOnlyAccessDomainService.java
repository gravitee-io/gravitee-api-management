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
package io.gravitee.apim.core.integration.domain_service;

import io.gravitee.apim.core.DomainService;
import io.gravitee.apim.core.api.crud_service.ApiCrudService;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.integration.crud_service.IntegrationCrudService;
import io.gravitee.apim.core.integration.model.CertificateOnlyAccess;
import io.gravitee.apim.core.integration.model.Integration;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.apim.core.plan.crud_service.PlanCrudService;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.subscription.domain_service.FederatedMtlsApprovalRule;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.rest.api.model.context.OriginContext;
import io.gravitee.rest.api.model.v4.plan.GenericPlanEntity;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;

/**
 * Certificate-only access of the provider product behind a federated mTLS plan. A product that is not confirmed keeps its
 * mTLS plan from new subscriptions and holds the approvals and recreations on it; OAuth2 plans are not concerned.
 */
@DomainService
@RequiredArgsConstructor
public class CertificateOnlyAccessDomainService implements FederatedMtlsApprovalRule {

    private final PlanCrudService planCrudService;
    private final ApiCrudService apiCrudService;
    private final IntegrationCrudService integrationCrudService;

    /** Empty when the plan is not a federated mTLS plan. */
    public Optional<CertificateOnlyAccess> of(Plan plan) {
        if (!isFederatedMtls(plan)) {
            return Optional.empty();
        }
        var api = apiOf(plan);
        var product = api.map(Api::getName).orElse(plan.getName());
        // The provider product of an ingested plan is its stable id; a plan ingested without one stays held.
        var productId = Optional.ofNullable(plan.getFederatedPlanDefinition().getStableId()).filter(id -> !id.isBlank());
        return Optional.of(agentStateOf(api).certificateOnlyAccess(product, productId.orElse(null)));
    }

    /** As {@link #of(Plan)}; empty when the plan does not exist. */
    public Optional<CertificateOnlyAccess> of(String planId) {
        return planCrudService.findById(planId).flatMap(this::of);
    }

    /** The brokers behind a federated mTLS plan that resolve in Solace Cloud; empty when the plan is not one or does not exist. */
    public Optional<List<IntegrationAgentState.Broker>> resolvedBrokers(String planId) {
        return planCrudService
            .findById(planId)
            .filter(CertificateOnlyAccessDomainService::isFederatedMtls)
            .map(plan -> agentStateOf(apiOf(plan)).resolvedBrokersOf(plan.getFederatedPlanDefinition().getStableId()));
    }

    /** Why new subscriptions, approvals and recreations are held on this plan, empty when they are not. */
    public Optional<String> holdReason(Plan plan) {
        return of(plan)
            .filter(access -> !access.confirmed())
            .map(CertificateOnlyAccess::holdReason);
    }

    /** As {@link #holdReason(Plan)}; empty when the plan does not exist. */
    public Optional<String> holdReason(String planId) {
        return planCrudService.findById(planId).flatMap(this::holdReason);
    }

    /** The mark of a federated mTLS plan whose product has a broker Gravitee does not check, empty otherwise. */
    public Optional<String> notCheckedOnAllBrokers(String planId) {
        return planCrudService
            .findById(planId)
            .flatMap(this::of)
            .filter(access -> !access.allBrokersChecked())
            .map(access -> CertificateOnlyAccess.NOT_CHECKED_ON_ALL_BROKERS_MESSAGE);
    }

    @Override
    public Optional<String> holdReason(SubscriptionEntity subscription, Plan plan) {
        return holdReason(plan);
    }

    /** The provider products of the API's federated mTLS plans that are not closed: only such a plan is held. */
    public Set<String> openFederatedMtlsProductsOf(Api api) {
        return planCrudService
            .findByApiId(api.getId())
            .stream()
            .filter(plan -> isFederatedMtls(plan) && !plan.isClosed())
            .map(plan -> plan.getFederatedPlanDefinition().getStableId())
            .filter(stableId -> stableId != null && !stableId.isBlank())
            .collect(Collectors.toSet());
    }

    /** An ingested federated plan records its API as its reference only. */
    private Optional<Api> apiOf(Plan plan) {
        return Optional.ofNullable(plan.getReferenceType() == GenericPlanEntity.ReferenceType.API ? plan.getReferenceId() : null).flatMap(
            apiCrudService::findById
        );
    }

    private IntegrationAgentState agentStateOf(Optional<Api> api) {
        return api
            .map(found -> found.getOriginContext() instanceof OriginContext.Integration integration ? integration.integrationId() : null)
            .flatMap(integrationCrudService::findApiIntegrationById)
            .map(Integration.ApiIntegration::agentStateOrInitial)
            .orElse(IntegrationAgentState.initial());
    }

    private static boolean isFederatedMtls(Plan plan) {
        return plan.isFederated() && plan.getFederatedPlanDefinition() != null && plan.getFederatedPlanDefinition().isMtls();
    }
}
