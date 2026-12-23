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
import static io.gravitee.common.http.HttpStatusCode.NOT_FOUND_404;
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import fixtures.core.model.ApiFixtures;
import inmemory.AuditCrudServiceInMemory;
import inmemory.FederatedSubscriptionStatusCrudServiceInMemory;
import inmemory.SubscriptionCrudServiceInMemory;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.model.SubscriptionReferenceType;
import io.gravitee.rest.api.management.v2.rest.model.Subscription;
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

class ApiSubscriptionsResource_ReleaseTest extends ApiResourceTest {

    private static final String SUBSCRIPTION = "my-subscription";

    @Autowired
    private SubscriptionCrudServiceInMemory subscriptionCrudServiceInMemory;

    @Autowired
    private FederatedSubscriptionStatusCrudServiceInMemory federatedSubscriptionStatusCrudServiceInMemory;

    @Autowired
    private AuditCrudServiceInMemory auditCrudServiceInMemory;

    @Override
    protected String contextPath() {
        return "/environments/" + ENVIRONMENT + "/apis/" + API + "/subscriptions/" + SUBSCRIPTION + "/_release";
    }

    @BeforeEach
    void givenASubscriptionClosedByTheProvider() {
        apiCrudService.initWith(List.of(ApiFixtures.aFederatedApi().toBuilder().id(API).environmentId(ENVIRONMENT).build()));
        givenSubscription(API, SubscriptionEntity.Status.CLOSED);
        federatedSubscriptionStatusCrudServiceInMemory.create(
            FederatedSubscriptionStatus.builder()
                .subscriptionId(SUBSCRIPTION)
                .integrationId("integration-id")
                .organizationId("org-1")
                .status(FederatedSubscriptionStatus.Status.REVOKED)
                .closedByProvider(FederatedSubscriptionStatus.Status.REVOKED)
                .build()
        );
    }

    @AfterEach
    void resetStores() {
        subscriptionCrudServiceInMemory.reset();
        federatedSubscriptionStatusCrudServiceInMemory.reset();
        auditCrudServiceInMemory.reset();
    }

    @Test
    void should_release_the_access_and_audit_it() {
        var response = rootTarget().request().post(Entity.json(null));

        var released = assertThat(response).hasStatus(OK_200).asEntity(Subscription.class).actual();
        assertThat(released.getId()).isEqualTo(SUBSCRIPTION);
        assertThat(released.getProviderAccess().getReleasedAt()).isNotNull();
        assertThat(released.getDeletionWarning()).isNull();
        var status = federatedSubscriptionStatusCrudServiceInMemory.findBySubscriptionId(SUBSCRIPTION).orElseThrow();
        assertThat(status.releasedAt()).isNotNull();
        assertThat(status.deletionState()).isEqualTo(FederatedSubscriptionStatus.DeletionState.PENDING);
        assertThat(auditCrudServiceInMemory.storage())
            .extracting(audit -> audit.getEvent())
            .containsExactly("SUBSCRIPTION_ACCESS_RELEASED");
    }

    @Test
    void should_answer_that_the_deletion_warning_could_not_be_computed_and_still_release() {
        subscriptionCrudServiceInMemory.initWith(
            List.of(subscriptionCrudServiceInMemory.get(SUBSCRIPTION).toBuilder().federatedMtlsCommonName("client.example.com").build())
        );

        var response = rootTarget().request().post(Entity.json(null));

        var warning = assertThat(response).hasStatus(OK_200).asEntity(Subscription.class).actual().getDeletionWarning();
        assertThat(warning.getComputed()).isFalse();
        assertThat(warning.getMessage()).contains("could not compute");
        assertThat(
            federatedSubscriptionStatusCrudServiceInMemory.findBySubscriptionId(SUBSCRIPTION).orElseThrow().releasedAt()
        ).isNotNull();
    }

    @Test
    void should_refuse_to_release_an_access_twice() {
        rootTarget().request().post(Entity.json(null));

        var response = rootTarget().request().post(Entity.json(null));

        assertThat(response).hasStatus(BAD_REQUEST_400);
    }

    @Test
    void should_refuse_to_release_the_access_of_a_subscription_not_closed() {
        givenSubscription(API, SubscriptionEntity.Status.ACCEPTED);

        var response = rootTarget().request().post(Entity.json(null));

        assertThat(response).hasStatus(BAD_REQUEST_400);
        assertThat(federatedSubscriptionStatusCrudServiceInMemory.findBySubscriptionId(SUBSCRIPTION).orElseThrow().releasedAt()).isNull();
    }

    @Test
    void should_answer_not_found_for_a_subscription_of_another_api() {
        givenSubscription("another-api", SubscriptionEntity.Status.CLOSED);

        var response = rootTarget().request().post(Entity.json(null));

        assertThat(response).hasStatus(NOT_FOUND_404);
        assertThat(federatedSubscriptionStatusCrudServiceInMemory.findBySubscriptionId(SUBSCRIPTION).orElseThrow().releasedAt()).isNull();
    }

    @Test
    void should_answer_not_found_for_a_subscription_of_an_api_in_another_environment() {
        apiCrudService.initWith(List.of(ApiFixtures.aFederatedApi().toBuilder().id(API).environmentId("another-environment").build()));

        var response = rootTarget().request().post(Entity.json(null));

        assertThat(response).hasStatus(NOT_FOUND_404);
        assertThat(federatedSubscriptionStatusCrudServiceInMemory.findBySubscriptionId(SUBSCRIPTION).orElseThrow().releasedAt()).isNull();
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
        assertThat(federatedSubscriptionStatusCrudServiceInMemory.findBySubscriptionId(SUBSCRIPTION).orElseThrow().releasedAt()).isNull();
    }

    private void givenSubscription(String apiId, SubscriptionEntity.Status status) {
        subscriptionCrudServiceInMemory.initWith(
            List.of(
                SubscriptionEntity.builder()
                    .id(SUBSCRIPTION)
                    .apiId(apiId)
                    .referenceId(apiId)
                    .referenceType(SubscriptionReferenceType.API)
                    .planId("my-plan")
                    .applicationId("my-application")
                    .status(status)
                    .metadata(
                        Map.of("registrationId", "registration-1", "accessRequestId", "access-request-1", "identityConfirmed", "true")
                    )
                    .build()
            )
        );
    }
}
