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
import static io.gravitee.common.http.HttpStatusCode.OK_200;

import fixtures.core.model.ApiFixtures;
import inmemory.IntegrationAgentInMemory;
import inmemory.SubscriptionCrudServiceInMemory;
import io.gravitee.apim.core.integration.service_provider.IntegrationAgent;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.model.SubscriptionReferenceType;
import io.gravitee.rest.api.management.v2.rest.model.CloseSubscriptionInGraviteeOnly;
import jakarta.ws.rs.client.Entity;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class ApiSubscriptionsResource_CloseInGraviteeOnlyEnvironmentAdminTest extends AbstractNonAdminApiResourceTest {

    private static final String SUBSCRIPTION = "my-subscription";

    @Autowired
    private SubscriptionCrudServiceInMemory subscriptionCrudServiceInMemory;

    @Autowired
    private IntegrationAgentInMemory integrationAgentInMemory;

    @Override
    protected String contextPath() {
        return "/environments/" + ENVIRONMENT + "/apis/" + API + "/subscriptions/" + SUBSCRIPTION + "/_close-in-gravitee-only";
    }

    @Override
    protected boolean hasRole(String role) {
        return "ENVIRONMENT:ADMIN".equals(role);
    }

    @AfterEach
    void resetStores() {
        subscriptionCrudServiceInMemory.reset();
        integrationAgentInMemory.reset();
    }

    @Test
    void should_let_an_environment_administrator_through() {
        apiCrudService.initWith(List.of(ApiFixtures.aFederatedApi().toBuilder().id(API).environmentId(ENVIRONMENT).build()));
        subscriptionCrudServiceInMemory.initWith(
            List.of(
                SubscriptionEntity.builder()
                    .id(SUBSCRIPTION)
                    .referenceId(API)
                    .referenceType(SubscriptionReferenceType.API)
                    .status(SubscriptionEntity.Status.ACCEPTED)
                    .build()
            )
        );

        integrationAgentInMemory.configureAgentFor("integration-id", IntegrationAgent.Status.DISCONNECTED);

        var response = rootTarget().request().post(Entity.json(new CloseSubscriptionInGraviteeOnly().acknowledged(false)));

        assertThat(response).hasStatus(OK_200);
    }
}
