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
import static io.gravitee.common.http.HttpStatusCode.BAD_REQUEST_400;
import static io.gravitee.common.http.HttpStatusCode.FORBIDDEN_403;
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import fixtures.core.model.ApiFixtures;
import fixtures.core.model.IntegrationFixture;
import inmemory.ApplicationCrudServiceInMemory;
import inmemory.IntegrationAgentInMemory;
import inmemory.IntegrationCrudServiceInMemory;
import inmemory.SubscriptionCrudServiceInMemory;
import io.gravitee.apim.core.integration.service_provider.IntegrationAgent;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.model.SubscriptionReferenceType;
import io.gravitee.rest.api.management.v2.rest.model.CloseSubscriptionInGraviteeOnly;
import io.gravitee.rest.api.management.v2.rest.model.FederatedAccessRequest;
import io.gravitee.rest.api.management.v2.rest.model.SubscriptionClosedInGraviteeOnly;
import io.gravitee.rest.api.management.v2.rest.model.SubscriptionStatus;
import io.gravitee.rest.api.model.BaseApplicationEntity;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.common.GraviteeContext;
import jakarta.ws.rs.client.Entity;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class ApiSubscriptionsResource_CloseInGraviteeOnlyTest extends ApiResourceTest {

    private static final String SUBSCRIPTION = "my-subscription";
    private static final String APPLICATION = "my-application";

    @Autowired
    private SubscriptionCrudServiceInMemory subscriptionCrudServiceInMemory;

    @Autowired
    private ApplicationCrudServiceInMemory applicationCrudServiceInMemory;

    @Autowired
    private IntegrationCrudServiceInMemory integrationCrudServiceInMemory;

    @Autowired
    private IntegrationAgentInMemory integrationAgentInMemory;

    @Override
    protected String contextPath() {
        return "/environments/" + ENVIRONMENT + "/apis/" + API + "/subscriptions/" + SUBSCRIPTION + "/_close-in-gravitee-only";
    }

    @BeforeEach
    void givenAFederatedSubscription() {
        apiCrudService.initWith(List.of(ApiFixtures.aFederatedApi().toBuilder().id(API).environmentId(ENVIRONMENT).build()));
        integrationCrudServiceInMemory.initWith(List.of(IntegrationFixture.anApiIntegration()));
        applicationCrudServiceInMemory.initWith(List.of(BaseApplicationEntity.builder().id(APPLICATION).build()));
        subscriptionCrudServiceInMemory.initWith(
            List.of(
                SubscriptionEntity.builder()
                    .id(SUBSCRIPTION)
                    .apiId(API)
                    .referenceId(API)
                    .referenceType(SubscriptionReferenceType.API)
                    .planId("my-plan")
                    .applicationId(APPLICATION)
                    .status(SubscriptionEntity.Status.ACCEPTED)
                    .metadata(
                        Map.of("registrationId", "registration-1", "accessRequestId", "access-request-1", "identityConfirmed", "true")
                    )
                    .build()
            )
        );
    }

    @AfterEach
    void resetStores() {
        subscriptionCrudServiceInMemory.reset();
        integrationCrudServiceInMemory.reset();
        integrationAgentInMemory.reset();
    }

    @Test
    void should_answer_the_warning_and_the_access_requests_and_change_nothing_without_the_acknowledgement() {
        integrationAgentInMemory.configureAgentFor("integration-id", IntegrationAgent.Status.DISCONNECTED);

        var response = rootTarget().request().post(Entity.json(new CloseSubscriptionInGraviteeOnly().acknowledged(false)));

        assertThat(response)
            .hasStatus(OK_200)
            .asEntity(SubscriptionClosedInGraviteeOnly.class)
            .satisfies(answer -> {
                assertThat(answer.getClosed()).isFalse();
                assertThat(answer.getWarning()).isEqualTo("Solace access may remain: remove it in Event Portal");
                assertThat(answer.getAccessRequests()).containsExactly(
                    new FederatedAccessRequest()
                        .subscriptionId(SUBSCRIPTION)
                        .registrationId("registration-1")
                        .accessRequestId("access-request-1")
                        .identityConfirmed(true)
                );
            });
        assertThat(subscriptionCrudServiceInMemory.get(SUBSCRIPTION).getStatus()).isEqualTo(SubscriptionEntity.Status.ACCEPTED);
    }

    @Test
    void should_close_the_subscription_with_the_acknowledgement() {
        integrationAgentInMemory.configureAgentFor("integration-id", IntegrationAgent.Status.DISCONNECTED);

        var response = rootTarget().request().post(Entity.json(new CloseSubscriptionInGraviteeOnly().acknowledged(true)));

        assertThat(response)
            .hasStatus(OK_200)
            .asEntity(SubscriptionClosedInGraviteeOnly.class)
            .satisfies(answer -> {
                assertThat(answer.getClosed()).isTrue();
                assertThat(answer.getSubscription().getStatus()).isEqualTo(SubscriptionStatus.CLOSED);
            });
        assertThat(subscriptionCrudServiceInMemory.get(SUBSCRIPTION).getMetadata()).containsEntry("closedInGraviteeOnly", "true");
    }

    @Test
    void should_refuse_it_while_the_provider_can_confirm_the_close() {
        var response = rootTarget().request().post(Entity.json(new CloseSubscriptionInGraviteeOnly().acknowledged(true)));

        assertThat(response).hasStatus(BAD_REQUEST_400);
        assertThat(subscriptionCrudServiceInMemory.get(SUBSCRIPTION).getStatus()).isEqualTo(SubscriptionEntity.Status.ACCEPTED);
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

        var response = rootTarget().request().post(Entity.json(new CloseSubscriptionInGraviteeOnly().acknowledged(true)));

        assertThat(response).hasStatus(FORBIDDEN_403);
    }
}
