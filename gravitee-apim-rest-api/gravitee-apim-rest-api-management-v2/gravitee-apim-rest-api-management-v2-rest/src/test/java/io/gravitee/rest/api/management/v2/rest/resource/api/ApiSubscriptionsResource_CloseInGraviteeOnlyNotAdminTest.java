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
import static io.gravitee.common.http.HttpStatusCode.FORBIDDEN_403;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import fixtures.core.model.ApiFixtures;
import inmemory.SubscriptionCrudServiceInMemory;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.model.SubscriptionReferenceType;
import io.gravitee.rest.api.management.v2.rest.model.CloseSubscriptionInGraviteeOnly;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import jakarta.ws.rs.client.Entity;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class ApiSubscriptionsResource_CloseInGraviteeOnlyNotAdminTest extends AbstractNonAdminApiResourceTest {

    private static final String SUBSCRIPTION = "my-subscription";

    @Autowired
    private SubscriptionCrudServiceInMemory subscriptionCrudServiceInMemory;

    @Override
    protected String contextPath() {
        return "/environments/" + ENVIRONMENT + "/apis/" + API + "/subscriptions/" + SUBSCRIPTION + "/_close-in-gravitee-only";
    }

    @AfterEach
    void resetStores() {
        subscriptionCrudServiceInMemory.reset();
    }

    @Test
    void should_refuse_a_caller_without_the_federated_subscription_permission() {
        when(
            permissionService.hasPermission(
                any(),
                eq(RolePermission.ENVIRONMENT_FEDERATED_SUBSCRIPTION),
                eq(ENVIRONMENT),
                eq(RolePermissionAction.UPDATE)
            )
        ).thenReturn(false);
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

        var response = rootTarget().request().post(Entity.json(new CloseSubscriptionInGraviteeOnly().acknowledged(true)));

        assertThat(response).hasStatus(FORBIDDEN_403).asError().hasMessage("You do not have sufficient rights to access this resource");
        assertThat(subscriptionCrudServiceInMemory.get(SUBSCRIPTION).getStatus()).isEqualTo(SubscriptionEntity.Status.ACCEPTED);
    }
}
