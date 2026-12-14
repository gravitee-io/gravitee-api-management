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
package io.gravitee.rest.api.management.v2.rest.resource.api;

import static assertions.MAPIAssertions.assertThat;
import static io.gravitee.common.http.HttpStatusCode.ACCEPTED_202;
import static io.gravitee.common.http.HttpStatusCode.BAD_REQUEST_400;
import static io.gravitee.common.http.HttpStatusCode.FORBIDDEN_403;
import static io.gravitee.common.http.HttpStatusCode.NOT_FOUND_404;
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import fixtures.ApplicationModelFixtures;
import fixtures.core.model.ApiFixtures;
import fixtures.core.model.IntegrationFixture;
import fixtures.core.model.PlanFixtures;
import inmemory.ApplicationCrudServiceInMemory;
import inmemory.AuditCrudServiceInMemory;
import inmemory.FederatedSubscriptionStatusCrudServiceInMemory;
import inmemory.IntegrationAgentInMemory;
import inmemory.IntegrationCrudServiceInMemory;
import inmemory.PlanCrudServiceInMemory;
import inmemory.SubscriptionCrudServiceInMemory;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.apim.core.integration.model.IntegrationSubscription;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.model.SubscriptionReferenceType;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.definition.model.federation.FederatedPlan;
import io.gravitee.definition.model.v4.plan.PlanSecurity;
import io.gravitee.rest.api.management.v2.rest.model.FederatedAccessStatus;
import io.gravitee.rest.api.management.v2.rest.model.Subscription;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.common.GraviteeContext;
import jakarta.ws.rs.client.Entity;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class ApiSubscriptionsResource_RecreateTest extends ApiResourceTest {

    private static final String SUBSCRIPTION = "my-subscription";
    private static final String INTEGRATION = "integration-id";

    @Autowired
    private SubscriptionCrudServiceInMemory subscriptionCrudServiceInMemory;

    @Autowired
    private FederatedSubscriptionStatusCrudServiceInMemory federatedSubscriptionStatusCrudServiceInMemory;

    @Autowired
    private AuditCrudServiceInMemory auditCrudServiceInMemory;

    @Autowired
    private PlanCrudServiceInMemory planCrudServiceInMemory;

    @Autowired
    private IntegrationCrudServiceInMemory integrationCrudServiceInMemory;

    @Autowired
    private IntegrationAgentInMemory integrationAgentInMemory;

    @Autowired
    private ApplicationCrudServiceInMemory applicationCrudServiceInMemory;

    @Override
    protected String contextPath() {
        return "/environments/" + ENVIRONMENT + "/apis/" + API + "/subscriptions/" + SUBSCRIPTION + "/_recreate";
    }

    @BeforeEach
    void givenAnOauth2SubscriptionNotFoundInSolace() {
        apiCrudService.initWith(List.of(ApiFixtures.aFederatedApi().toBuilder().id(API).environmentId(ENVIRONMENT).build()));
        planCrudServiceInMemory.reset();
        planCrudServiceInMemory.initWith(
            List.of(
                PlanFixtures.HttpV4.anApiKey()
                    .toBuilder()
                    .id("my-plan")
                    .definitionVersion(DefinitionVersion.FEDERATED)
                    .federatedPlanDefinition(FederatedPlan.builder().security(PlanSecurity.builder().type("oauth2").build()).build())
                    .build()
            )
        );
        integrationCrudServiceInMemory.initWith(List.of(IntegrationFixture.anApiIntegration()));
        applicationCrudServiceInMemory.initWith(
            List.of(ApplicationModelFixtures.anApplicationEntity().toBuilder().id("my-application").build())
        );
        integrationAgentInMemory.configureSubscriptionIdentityFor(
            INTEGRATION,
            new IntegrationSubscription.Identity("client-1", "access-request-2", "org-1")
        );
        givenSubscription(API);
        federatedSubscriptionStatusCrudServiceInMemory.create(
            FederatedSubscriptionStatus.builder()
                .subscriptionId(SUBSCRIPTION)
                .integrationId(INTEGRATION)
                .organizationId("org-1")
                .status(FederatedSubscriptionStatus.Status.NOT_FOUND)
                .build()
        );
    }

    @AfterEach
    void resetStores() {
        subscriptionCrudServiceInMemory.reset();
        federatedSubscriptionStatusCrudServiceInMemory.reset();
        auditCrudServiceInMemory.reset();
        planCrudServiceInMemory.reset();
        integrationCrudServiceInMemory.reset();
        integrationAgentInMemory.reset();
        applicationCrudServiceInMemory.reset();
    }

    @Test
    void should_recreate_the_access_and_audit_it() {
        var response = rootTarget().request().post(Entity.json(null));

        var recreated = assertThat(response).hasStatus(OK_200).asEntity(Subscription.class).actual();
        assertThat(recreated.getId()).isEqualTo(SUBSCRIPTION);
        assertThat(recreated.getProviderAccess().getStatus()).isEqualTo(FederatedAccessStatus.UNKNOWN);
        assertThat(subscriptionCrudServiceInMemory.get(SUBSCRIPTION).getMetadata()).containsEntry("accessRequestId", "access-request-2");
        assertThat(auditCrudServiceInMemory.storage())
            .extracting(audit -> audit.getEvent())
            .containsExactly("SUBSCRIPTION_ACCESS_RECREATED");
    }

    @Test
    void should_answer_accepted_with_why_an_mtls_recreate_is_held() {
        planCrudServiceInMemory.reset();
        planCrudServiceInMemory.initWith(
            List.of(
                PlanFixtures.HttpV4.anApiKey()
                    .toBuilder()
                    .id("my-plan")
                    .referenceId(API)
                    .definitionVersion(DefinitionVersion.FEDERATED)
                    .federatedPlanDefinition(FederatedPlan.builder().security(PlanSecurity.builder().type("mtls").build()).build())
                    .build()
            )
        );
        integrationCrudServiceInMemory.initWith(
            List.of(
                IntegrationFixture.anApiIntegration().withAgentState(
                    IntegrationAgentState.initial().connected(Set.of(IntegrationAgentState.IDENTITY, IntegrationAgentState.MTLS), "org-1")
                )
            )
        );
        var withCommonName = subscriptionCrudServiceInMemory
            .get(SUBSCRIPTION)
            .toBuilder()
            .federatedMtlsCommonName("consumer-alpha")
            .build();
        subscriptionCrudServiceInMemory.reset();
        subscriptionCrudServiceInMemory.initWith(List.of(withCommonName));

        var response = rootTarget().request().post(Entity.json(null));

        var held = assertThat(response).hasStatus(ACCEPTED_202).asEntity(Subscription.class).actual();
        assertThat(held.getId()).isEqualTo(SUBSCRIPTION);
        assertThat(held.getApprovalHold().getReason()).startsWith("certificate-only access is not confirmed");
        assertThat(integrationAgentInMemory.sentSubscriptionParameters()).isEmpty();
    }

    @Test
    void should_refuse_to_recreate_an_access_not_shown_not_found() {
        federatedSubscriptionStatusCrudServiceInMemory.update(
            federatedSubscriptionStatusCrudServiceInMemory
                .findBySubscriptionId(SUBSCRIPTION)
                .orElseThrow()
                .toBuilder()
                .status(FederatedSubscriptionStatus.Status.GRANTED)
                .build()
        );

        var response = rootTarget().request().post(Entity.json(null));

        assertThat(response).hasStatus(BAD_REQUEST_400);
        assertThat(integrationAgentInMemory.sentSubscriptionParameters()).isEmpty();
    }

    @Test
    void should_answer_not_found_for_a_subscription_of_another_api() {
        givenSubscription("another-api");

        var response = rootTarget().request().post(Entity.json(null));

        assertThat(response).hasStatus(NOT_FOUND_404);
        assertThat(integrationAgentInMemory.sentSubscriptionParameters()).isEmpty();
    }

    @Test
    void should_refuse_it_without_the_subscription_update_permission() {
        when(
            permissionService.hasPermission(
                eq(GraviteeContext.getExecutionContext()),
                eq(RolePermission.API_SUBSCRIPTION),
                eq(API),
                eq(RolePermissionAction.UPDATE)
            )
        ).thenReturn(false);

        var response = rootTarget().request().post(Entity.json(null));

        assertThat(response).hasStatus(FORBIDDEN_403);
        assertThat(integrationAgentInMemory.sentSubscriptionParameters()).isEmpty();
    }

    private void givenSubscription(String apiId) {
        subscriptionCrudServiceInMemory.initWith(
            List.of(
                SubscriptionEntity.builder()
                    .id(SUBSCRIPTION)
                    .apiId(apiId)
                    .referenceId(apiId)
                    .referenceType(SubscriptionReferenceType.API)
                    .planId("my-plan")
                    .applicationId("my-application")
                    .clientId("client-1")
                    .status(SubscriptionEntity.Status.ACCEPTED)
                    .metadata(Map.of("registrationId", "client-1", "accessRequestId", "access-request-1", "identityConfirmed", "true"))
                    .build()
            )
        );
    }
}
