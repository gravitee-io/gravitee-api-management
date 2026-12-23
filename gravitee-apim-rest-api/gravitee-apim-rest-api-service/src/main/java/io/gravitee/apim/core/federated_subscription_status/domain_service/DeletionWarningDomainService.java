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
package io.gravitee.apim.core.federated_subscription_status.domain_service;

import io.gravitee.apim.core.DomainService;
import io.gravitee.apim.core.api.crud_service.ApiCrudService;
import io.gravitee.apim.core.federated_subscription_status.crud_service.FederatedSubscriptionStatusCrudService;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import io.gravitee.apim.core.integration.crud_service.IntegrationCrudService;
import io.gravitee.apim.core.integration.model.CertificateOnlyAccess;
import io.gravitee.apim.core.integration.model.Integration;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.apim.core.plan.crud_service.PlanCrudService;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.subscription.crud_service.SubscriptionCrudService;
import io.gravitee.apim.core.subscription.model.DeletionWarning;
import io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.query_service.SubscriptionQueryService;
import io.gravitee.definition.model.federation.FederatedPlan;
import io.gravitee.rest.api.model.context.OriginContext;
import io.gravitee.rest.api.model.v4.plan.PlanSecurityType;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;

/**
 * Names the Message VPNs where ending an mTLS access request leaves the application no other live one, across every
 * integration on the same Solace organisation. Only a live access request keeps a Message VPN unnamed: one Solace reports
 * revoked, rejected, in error or not found, or one whose close is requested, does not count.
 */
@DomainService
@RequiredArgsConstructor
@CustomLog
public class DeletionWarningDomainService {

    private static final List<String> MTLS = List.of(PlanSecurityType.MTLS.name());
    private static final Set<FederatedSubscriptionStatus.Status> NOT_LIVE = EnumSet.of(
        FederatedSubscriptionStatus.Status.REVOKED,
        FederatedSubscriptionStatus.Status.REJECTED,
        FederatedSubscriptionStatus.Status.ERROR,
        FederatedSubscriptionStatus.Status.NOT_FOUND
    );

    private final SubscriptionCrudService subscriptionCrudService;
    private final SubscriptionQueryService subscriptionQueryService;
    private final ApiCrudService apiCrudService;
    private final IntegrationCrudService integrationCrudService;
    private final PlanCrudService planCrudService;
    private final FederatedSubscriptionStatusCrudService statusCrudService;

    public DeletionWarning of(String subscriptionId) {
        return of(subscriptionCrudService.get(subscriptionId));
    }

    /** The warning for ending this access request; computed before the action, best effort. */
    public DeletionWarning of(SubscriptionEntity ending) {
        if (!hasFederatedCommonName(ending)) {
            return DeletionWarning.NONE;
        }
        try {
            return compute(ending);
        } catch (RuntimeException e) {
            log.warn("Unable to compute the Message VPNs of the deletion warning of subscription {}", ending.getId(), e);
            return DeletionWarning.NOT_COMPUTED;
        }
    }

    private DeletionWarning compute(SubscriptionEntity ending) {
        var endingAccess = accessOf(ending);
        var organization = endingAccess.state().recordedOrganizationId();
        var remaining = subscriptionQueryService
            .findActiveByApplicationIdAndPlanSecurityTypes(ending.getApplicationId(), MTLS)
            .stream()
            .filter(subscription -> !subscription.getId().equals(ending.getId()))
            // Only federated subscriptions record a CN; a regular mTLS subscription has no federated access to read.
            .filter(DeletionWarningDomainService::hasFederatedCommonName)
            .filter(subscription -> subscription.isAccepted() || subscription.isPaused())
            .filter(subscription -> !FederatedSubscriptionMetadata.has(subscription, FederatedSubscriptionMetadata.CLOSE_REQUESTED_AT))
            .toList();
        var statuses = statusCrudService
            .findBySubscriptionIds(remaining.stream().map(SubscriptionEntity::getId).toList())
            .stream()
            .collect(Collectors.toMap(FederatedSubscriptionStatus::subscriptionId, FederatedSubscriptionStatus::status, (a, b) -> a));
        Set<String> held = remaining
            .stream()
            .filter(subscription -> !NOT_LIVE.contains(statuses.get(subscription.getId())))
            .map(this::accessOf)
            .filter(access -> Objects.equals(access.state().recordedOrganizationId(), organization))
            .flatMap(access -> access.brokers().stream())
            .map(IntegrationAgentState.Broker::messagingServiceId)
            .collect(Collectors.toSet());
        var messageVpns = endingAccess
            .brokers()
            .stream()
            .filter(broker -> CertificateOnlyAccess.issueOf(broker) != CertificateOnlyAccess.Issue.NOT_RESOLVED)
            .filter(broker -> !held.contains(broker.messagingServiceId()))
            .map(DeletionWarningDomainService::nameOf)
            .distinct()
            .sorted()
            .toList();
        return new DeletionWarning(messageVpns, true);
    }

    private Access accessOf(SubscriptionEntity subscription) {
        var api = apiCrudService.findById(subscription.referenceIdOrApiId()).orElseThrow();
        var integrationId = api.getOriginContext() instanceof OriginContext.Integration integration ? integration.integrationId() : null;
        var state = integrationCrudService
            .findApiIntegrationById(integrationId)
            .map(Integration.ApiIntegration::agentStateOrInitial)
            .orElseThrow();
        // The provider product of an ingested federated plan is its stable id.
        var productId = planCrudService
            .findById(subscription.getPlanId())
            .map(Plan::getFederatedPlanDefinition)
            .map(FederatedPlan::getStableId)
            .orElse(null);
        return new Access(state, state.brokersOf(productId));
    }

    private static boolean hasFederatedCommonName(SubscriptionEntity subscription) {
        return subscription.getFederatedMtlsCommonName() != null && !subscription.getFederatedMtlsCommonName().isBlank();
    }

    private static String nameOf(IntegrationAgentState.Broker broker) {
        return broker.msgVpnName() != null && !broker.msgVpnName().isBlank() ? broker.msgVpnName() : broker.messagingServiceId();
    }

    private record Access(IntegrationAgentState state, List<IntegrationAgentState.Broker> brokers) {}
}
