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

import com.fasterxml.jackson.databind.JsonNode;
import fixtures.core.model.ApiFixtures;
import inmemory.AuditCrudServiceInMemory;
import inmemory.SubscriptionCrudServiceInMemory;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.model.SubscriptionReferenceType;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.common.GraviteeContext;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.Response;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

class ApiSubscriptionsResource_DismissUpgradeFlagTest extends ApiResourceTest {

    private static final String SUBSCRIPTION = "my-subscription";
    private static final Map<String, String> FLAGGED = Map.of("identityConfirmed", "true", "endedBeforeUpgrade", "true");

    @Autowired
    private SubscriptionCrudServiceInMemory subscriptionCrudServiceInMemory;

    @Autowired
    private AuditCrudServiceInMemory auditCrudServiceInMemory;

    @Override
    protected String contextPath() {
        return "/environments/" + ENVIRONMENT + "/apis/" + API + "/subscriptions/" + SUBSCRIPTION + "/_dismiss-upgrade-flag";
    }

    @BeforeEach
    void givenAFlaggedSubscription() {
        apiCrudService.initWith(List.of(ApiFixtures.aFederatedApi().toBuilder().id(API).environmentId(ENVIRONMENT).build()));
        givenSubscription(API, SubscriptionEntity.Status.ACCEPTED, FLAGGED);
    }

    @AfterEach
    void resetStores() {
        subscriptionCrudServiceInMemory.reset();
        auditCrudServiceInMemory.reset();
    }

    @ParameterizedTest
    @EnumSource(value = SubscriptionEntity.Status.class, names = { "ACCEPTED", "PAUSED" })
    void should_dismiss_the_flag_keep_the_status_and_audit_the_reason(SubscriptionEntity.Status status) {
        givenSubscription(API, status, FLAGGED);

        var response = dismiss(" Checked with the consumer ");

        assertThat(response).hasStatus(OK_200);
        var answer = response.readEntity(JsonNode.class);
        assertThat(answer.path("id").asText()).isEqualTo(SUBSCRIPTION);
        assertThat(answer.path("status").asText()).isEqualTo(status.name());
        assertThat(answer.has("endedBeforeUpgrade")).isFalse();
        var stored = subscriptionCrudServiceInMemory.get(SUBSCRIPTION);
        assertThat(stored.getStatus()).isEqualTo(status);
        assertThat(stored.getMetadata()).containsEntry("endedBeforeUpgrade", "true").containsEntry("endedBeforeUpgradeDismissed", "true");
        assertThat(auditCrudServiceInMemory.storage())
            .singleElement()
            .satisfies(audit -> {
                assertThat(audit.getEvent()).isEqualTo("SUBSCRIPTION_UPGRADE_FLAG_DISMISSED");
                assertThat(audit.getReferenceId()).isEqualTo(API);
                assertThat(audit.getProperties()).containsEntry("APPLICATION", "my-application");
                assertThat(audit.getPatch()).contains(SUBSCRIPTION).contains("\"Checked with the consumer\"");
            });
    }

    @ParameterizedTest
    @ValueSource(strings = { "{}", "{\"reason\":\"\"}", "{\"reason\":\"  \"}" })
    void should_refuse_it_without_a_reason(String body) {
        assertRefused(rootTarget().request().post(Entity.json(body)), BAD_REQUEST_400);
    }

    @Test
    void should_refuse_it_without_a_body() {
        assertRefused(rootTarget().request().post(Entity.json(null)), BAD_REQUEST_400);
    }

    @Test
    void should_refuse_a_reason_over_the_maximum_length() {
        assertRefused(dismiss("r".repeat(1001)), BAD_REQUEST_400);
        assertThat(dismiss("r".repeat(1000))).hasStatus(OK_200);
    }

    @Test
    void should_refuse_it_on_a_subscription_not_flagged() {
        givenSubscription(API, SubscriptionEntity.Status.ACCEPTED, Map.of("identityConfirmed", "true"));

        assertRefused(dismiss("reason"), BAD_REQUEST_400);
    }

    @Test
    void should_refuse_it_on_a_closed_subscription() {
        givenSubscription(API, SubscriptionEntity.Status.CLOSED, FLAGGED);

        assertRefused(dismiss("reason"), BAD_REQUEST_400);
    }

    @Test
    void should_refuse_to_dismiss_the_flag_twice() {
        dismiss("first");

        assertThat(dismiss("second")).hasStatus(BAD_REQUEST_400);
        assertThat(auditCrudServiceInMemory.storage()).hasSize(1);
    }

    @Test
    void should_answer_not_found_for_a_subscription_of_another_api() {
        apiCrudService.initWith(
            List.of(
                ApiFixtures.aFederatedApi().toBuilder().id(API).environmentId(ENVIRONMENT).build(),
                ApiFixtures.aFederatedApi().toBuilder().id("another-api").environmentId(ENVIRONMENT).build()
            )
        );
        givenSubscription("another-api", SubscriptionEntity.Status.ACCEPTED, FLAGGED);

        assertRefused(dismiss("reason"), NOT_FOUND_404);
    }

    @Test
    void should_answer_not_found_for_a_subscription_of_an_api_in_another_environment() {
        apiCrudService.initWith(List.of(ApiFixtures.aFederatedApi().toBuilder().id(API).environmentId("another-environment").build()));

        assertRefused(dismiss("reason"), NOT_FOUND_404);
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

        assertRefused(dismiss("reason"), FORBIDDEN_403);
    }

    private Response dismiss(String reason) {
        return rootTarget().request().post(Entity.json(Map.of("reason", reason)));
    }

    private void assertRefused(Response response, int status) {
        assertThat(response).hasStatus(status);
        assertThat(subscriptionCrudServiceInMemory.get(SUBSCRIPTION).getMetadata()).doesNotContainKey("endedBeforeUpgradeDismissed");
        assertThat(auditCrudServiceInMemory.storage()).isEmpty();
    }

    private void givenSubscription(String apiId, SubscriptionEntity.Status status, Map<String, String> metadata) {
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
                    .metadata(metadata)
                    .build()
            )
        );
    }
}
