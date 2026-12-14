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

import fixtures.core.model.PlanFixtures;
import fixtures.core.model.SubscriptionFixtures;
import inmemory.ApiCrudServiceInMemory;
import inmemory.ApiQueryServiceInMemory;
import inmemory.FederatedSubscriptionStatusCrudServiceInMemory;
import inmemory.SubscriptionCrudServiceInMemory;
import inmemory.SubscriptionQueryServiceInMemory;
import io.gravitee.apim.core.federated_subscription_status.domain_service.FederatedAccessProperties;
import io.gravitee.apim.core.federated_subscription_status.domain_service.LeftoverAccessDomainService;
import io.gravitee.apim.core.federated_subscription_status.domain_service.WatchedAccessDomainService;
import io.gravitee.apim.core.plan.crud_service.PlanCrudService;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.definition.model.v4.plan.PlanSecurity;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Map;

/** Federated mTLS subscriptions that may leave something in the provider, on the API "api-1" of the environment "my-env". */
final class LeftoverFixtures {

    static final String API_ID = "api-1";
    static final String APPLICATION_ID = "application-1";
    static final String MTLS_REGISTRATION_ID = "gravitee-mtls-" + APPLICATION_ID;
    static final String MTLS_PLAN_ID = "mtls-plan";

    private LeftoverFixtures() {}

    static LeftoverAccessDomainService leftoverAccessDomainService(
        ApiCrudServiceInMemory apiCrudService,
        SubscriptionCrudServiceInMemory subscriptionCrudService,
        PlanCrudService planCrudService,
        FederatedSubscriptionStatusCrudServiceInMemory statusCrudService,
        FederatedAccessProperties properties
    ) {
        var subscriptionQueryService = new SubscriptionQueryServiceInMemory(subscriptionCrudService, planCrudService);
        return new LeftoverAccessDomainService(
            subscriptionQueryService,
            subscriptionCrudService,
            statusCrudService,
            properties,
            new WatchedAccessDomainService(
                new ApiQueryServiceInMemory(apiCrudService),
                subscriptionQueryService,
                subscriptionCrudService,
                statusCrudService
            )
        );
    }

    /** The plan of {@link #mtlsSubscription}, with the security type the subscription search reads. */
    static Plan mtlsPlan() {
        var definition = fixtures.definition.PlanFixtures.aFederatedPlan()
            .toBuilder()
            .id(MTLS_PLAN_ID)
            .security(PlanSecurity.builder().type("MTLS").build())
            .build();
        return PlanFixtures.aFederatedPlan().toBuilder().id(MTLS_PLAN_ID).federatedPlanDefinition(definition).build();
    }

    static SubscriptionEntity mtlsSubscription(String id, SubscriptionEntity.Status status, Map<String, String> metadata) {
        return SubscriptionFixtures.aSubscription()
            .toBuilder()
            .id(id)
            .apiId(API_ID)
            .referenceId(API_ID)
            .environmentId("my-env")
            .applicationId(APPLICATION_ID)
            .planId(MTLS_PLAN_ID)
            .federatedMtlsCommonName("application.example.com")
            .status(status)
            .metadata(metadata)
            .build();
    }

    /** Rejected after its subscribe command was sent to the organization "org-sent". */
    static SubscriptionEntity failedApproval(String id, Instant sentAt) {
        return mtlsSubscription(
            id,
            SubscriptionEntity.Status.REJECTED,
            Map.of(
                FederatedSubscriptionMetadata.SUBSCRIBE_COMMAND_SENT_AT,
                String.valueOf(sentAt.toEpochMilli()),
                FederatedSubscriptionMetadata.SUBSCRIBE_COMMAND_ORGANIZATION_ID,
                "org-sent"
            )
        );
    }

    /** Closed with the confirmed identity of the application's mTLS registration. */
    static SubscriptionEntity closedMtls(String id, Instant closedAt) {
        return mtlsSubscription(
            id,
            SubscriptionEntity.Status.CLOSED,
            Map.of("registrationId", MTLS_REGISTRATION_ID, "accessRequestId", id, "identityConfirmed", "true")
        )
            .toBuilder()
            .closedAt(closedAt.atZone(ZoneId.of("UTC")))
            .build();
    }
}
