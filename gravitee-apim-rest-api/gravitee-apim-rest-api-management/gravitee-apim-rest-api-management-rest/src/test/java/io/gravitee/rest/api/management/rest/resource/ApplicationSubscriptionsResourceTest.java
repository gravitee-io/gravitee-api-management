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
package io.gravitee.rest.api.management.rest.resource;

import static io.gravitee.common.http.HttpStatusCode.CREATED_201;
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata;
import io.gravitee.common.data.domain.Page;
import io.gravitee.definition.model.v4.plan.PlanMode;
import io.gravitee.definition.model.v4.plan.PlanSecurity;
import io.gravitee.rest.api.model.ApiKeyMode;
import io.gravitee.rest.api.model.NewSubscriptionEntity;
import io.gravitee.rest.api.model.PlanEntity;
import io.gravitee.rest.api.model.PlanSecurityType;
import io.gravitee.rest.api.model.PrimaryOwnerEntity;
import io.gravitee.rest.api.model.SubscriptionEntity;
import io.gravitee.rest.api.model.SubscriptionStatus;
import io.gravitee.rest.api.model.UserEntity;
import io.gravitee.rest.api.model.api.ApiEntity;
import io.gravitee.rest.api.model.pagedresult.Metadata;
import io.gravitee.rest.api.model.subscription.SubscriptionQuery;
import io.gravitee.rest.api.model.v4.plan.GenericPlanEntity;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * @author Florent CHAMFROY (florent.chamfroy at graviteesource.com)
 * @author GraviteeSource Team
 */
public class ApplicationSubscriptionsResourceTest extends AbstractResourceTest {

    private static final String SUBSCRIPTION = "my-subscription";
    private static final String APPLICATION = "my-application";
    private static final String PLAN = "my-plan";

    @Override
    protected String contextPath() {
        return "applications";
    }

    @Test
    public void shouldCreateSubscription_onV3plan() {
        reset(apiSearchServiceV4, planSearchService, subscriptionService, userService);

        NewSubscriptionEntity newSubscriptionEntity = new NewSubscriptionEntity();
        newSubscriptionEntity.setApplication(APPLICATION);
        newSubscriptionEntity.setPlan(PLAN);
        newSubscriptionEntity.setRequest("request");
        newSubscriptionEntity.setApiKeyMode(ApiKeyMode.EXCLUSIVE);

        when(planSearchService.findById(eq(GraviteeContext.getExecutionContext()), any())).thenReturn(mock(PlanEntity.class));

        SubscriptionEntity createdSubscription = new SubscriptionEntity();
        createdSubscription.setPlan(PLAN);
        createdSubscription.setId(SUBSCRIPTION);
        when(subscriptionService.create(eq(GraviteeContext.getExecutionContext()), any())).thenReturn(createdSubscription);
        when(userService.findById(eq(GraviteeContext.getExecutionContext()), any(), anyBoolean())).thenReturn(mock(UserEntity.class));

        ApiEntity foundApi = new ApiEntity();
        foundApi.setPrimaryOwner(mock(PrimaryOwnerEntity.class));
        when(
            apiSearchServiceV4.findGenericById(eq(GraviteeContext.getExecutionContext()), any(), eq(false), eq(false), eq(false))
        ).thenReturn(foundApi);

        PlanEntity foundPlan = new PlanEntity();
        foundPlan.setSecurity(PlanSecurityType.OAUTH2);
        when(planSearchService.findById(eq(GraviteeContext.getExecutionContext()), eq(PLAN))).thenReturn(foundPlan);

        final Response response = envTarget()
            .path(APPLICATION)
            .path("subscriptions")
            .queryParam("plan", PLAN)
            .request()
            .post(Entity.json(newSubscriptionEntity));

        assertEquals(CREATED_201, response.getStatus());
        assertEquals(
            envTarget().path(APPLICATION).path("subscriptions").path(SUBSCRIPTION).getUri().toString(),
            response.getHeaders().getFirst(HttpHeaders.LOCATION)
        );

        JsonNode responseBody = response.readEntity(JsonNode.class);
        assertEquals(PlanSecurityType.OAUTH2.name(), responseBody.get("plan").get("security").asText());
    }

    @Test
    public void shouldCreateSubscription_onV4plan() {
        reset(apiSearchServiceV4, planSearchService, subscriptionService, userService);

        NewSubscriptionEntity newSubscriptionEntity = new NewSubscriptionEntity();
        newSubscriptionEntity.setApplication(APPLICATION);
        newSubscriptionEntity.setPlan(PLAN);
        newSubscriptionEntity.setRequest("request");

        when(planSearchService.findById(eq(GraviteeContext.getExecutionContext()), any())).thenReturn(
            mock(io.gravitee.rest.api.model.v4.plan.PlanEntity.class)
        );

        SubscriptionEntity createdSubscription = new SubscriptionEntity();
        createdSubscription.setPlan(PLAN);
        createdSubscription.setId(SUBSCRIPTION);
        when(subscriptionService.create(eq(GraviteeContext.getExecutionContext()), any())).thenReturn(createdSubscription);
        when(userService.findById(eq(GraviteeContext.getExecutionContext()), any(), anyBoolean())).thenReturn(mock(UserEntity.class));

        ApiEntity foundApi = new ApiEntity();
        foundApi.setPrimaryOwner(mock(PrimaryOwnerEntity.class));
        when(
            apiSearchServiceV4.findGenericById(eq(GraviteeContext.getExecutionContext()), any(), eq(false), eq(false), eq(false))
        ).thenReturn(foundApi);

        io.gravitee.rest.api.model.v4.plan.PlanEntity foundPlan = new io.gravitee.rest.api.model.v4.plan.PlanEntity();
        PlanSecurity planSecurity = new PlanSecurity();
        planSecurity.setType("oauth2");
        foundPlan.setSecurity(planSecurity);
        foundPlan.setMode(PlanMode.STANDARD);
        when(planSearchService.findById(eq(GraviteeContext.getExecutionContext()), eq(PLAN))).thenReturn(foundPlan);

        final Response response = envTarget()
            .path(APPLICATION)
            .path("subscriptions")
            .queryParam("plan", PLAN)
            .request()
            .post(Entity.json(newSubscriptionEntity));

        assertEquals(CREATED_201, response.getStatus());
        assertEquals(
            envTarget().path(APPLICATION).path("subscriptions").path(SUBSCRIPTION).getUri().toString(),
            response.getHeaders().getFirst(HttpHeaders.LOCATION)
        );

        JsonNode responseBody = response.readEntity(JsonNode.class);
        assertEquals("oauth2", responseBody.get("plan").get("security").asText());
    }

    @Test
    void should_subscribe_to_plan_of_api_neither_member_of_nor_consumable_from_portal_when_admin() {
        reset(apiSearchServiceV4, apiAuthorizationServiceV4, accessControlService, planSearchService, subscriptionService, userService);

        io.gravitee.rest.api.model.v4.plan.PlanEntity foundPlan = new io.gravitee.rest.api.model.v4.plan.PlanEntity();
        foundPlan.setReferenceId("private-api");
        foundPlan.setReferenceType(io.gravitee.rest.api.model.v4.plan.GenericPlanEntity.ReferenceType.API);
        PlanSecurity planSecurity = new PlanSecurity();
        planSecurity.setType("api-key");
        foundPlan.setSecurity(planSecurity);
        when(planSearchService.findById(eq(GraviteeContext.getExecutionContext()), eq(PLAN))).thenReturn(foundPlan);
        ApiEntity privateApi = new ApiEntity();
        privateApi.setId("private-api");
        privateApi.setPrimaryOwner(mock(PrimaryOwnerEntity.class));
        when(
            apiSearchServiceV4.findGenericById(eq(GraviteeContext.getExecutionContext()), any(), eq(false), eq(false), eq(false))
        ).thenReturn(privateApi);
        when(accessControlService.canConsumeApiFromPortal(any(), any(String.class))).thenReturn(false);

        SubscriptionEntity createdSubscription = new SubscriptionEntity();
        createdSubscription.setPlan(PLAN);
        createdSubscription.setId(SUBSCRIPTION);
        when(subscriptionService.create(eq(GraviteeContext.getExecutionContext()), any())).thenReturn(createdSubscription);
        when(userService.findById(eq(GraviteeContext.getExecutionContext()), any(), anyBoolean())).thenReturn(mock(UserEntity.class));

        final Response response = envTarget()
            .path(APPLICATION)
            .path("subscriptions")
            .queryParam("plan", PLAN)
            .request()
            .post(Entity.json(new NewSubscriptionEntity()));

        assertEquals(CREATED_201, response.getStatus());
    }

    @Test
    public void shouldGetSubscriptions_expandingSecurity() {
        reset(apiSearchServiceV4, planSearchService, subscriptionService, userService);

        when(subscriptionService.search(eq(GraviteeContext.getExecutionContext()), any(), any(), eq(false), eq(true))).thenReturn(
            new Page<>(List.of(new SubscriptionEntity()), 1, 1, 1)
        );
        when(subscriptionService.getMetadata(eq(GraviteeContext.getExecutionContext()), any())).thenReturn(mock(Metadata.class));

        final Response response = envTarget().path(APPLICATION).path("subscriptions").queryParam("expand", "security").request().get();

        assertEquals(OK_200, response.getStatus());

        JsonNode responseBody = response.readEntity(JsonNode.class);
        assertTrue(responseBody.hasNonNull("data"));
        ArrayNode data = (ArrayNode) responseBody.get("data");
        assertEquals(1, data.size());

        verify(subscriptionService, times(1)).search(eq(GraviteeContext.getExecutionContext()), any(), any(), eq(false), eq(true));
    }

    @Test
    void should_not_list_why_an_approval_is_held() {
        reset(apiSearchServiceV4, planSearchService, subscriptionService, userService);
        SubscriptionEntity held = new SubscriptionEntity();
        held.setMetadata(
            Map.of(
                FederatedSubscriptionMetadata.HELD_REASON,
                "broker-a",
                FederatedSubscriptionMetadata.HELD_SINCE,
                "1",
                "expiredCloseRefusal",
                "agent offline",
                "other",
                "kept"
            )
        );
        when(subscriptionService.search(any(ExecutionContext.class), any(), any(), anyBoolean(), anyBoolean())).thenReturn(
            new Page<>(List.of(held), 1, 1, 1)
        );
        when(subscriptionService.getMetadata(any(ExecutionContext.class), any())).thenReturn(mock(Metadata.class));

        final Response response = envTarget().path(APPLICATION).path("subscriptions").request().get();

        assertEquals(OK_200, response.getStatus());
        JsonNode metadata = response.readEntity(JsonNode.class).get("data").get(0).get("metadata");
        assertThat(metadata.has(FederatedSubscriptionMetadata.HELD_REASON)).isFalse();
        assertThat(metadata.has("expiredCloseRefusal")).isFalse();
        assertThat(metadata.has(FederatedSubscriptionMetadata.HELD_SINCE)).isFalse();
        assertThat(metadata.get("other").asText()).isEqualTo("kept");
    }

    @Test
    public void shouldGetSubscriptions_WithDefaultStatus() {
        reset(apiSearchServiceV4, planSearchService, subscriptionService, userService);

        when(subscriptionService.search(any(ExecutionContext.class), any(), any(), anyBoolean(), anyBoolean())).thenReturn(
            new Page<>(List.of(new SubscriptionEntity()), 1, 1, 1)
        );
        when(subscriptionService.getMetadata(any(ExecutionContext.class), any())).thenReturn(mock(Metadata.class));

        final Response response = envTarget().path(APPLICATION).path("subscriptions").request().get();

        assertEquals(OK_200, response.getStatus());

        ArgumentCaptor<SubscriptionQuery> subscriptionQueryCaptor = ArgumentCaptor.forClass(SubscriptionQuery.class);

        verify(subscriptionService, times(1)).search(
            any(ExecutionContext.class),
            subscriptionQueryCaptor.capture(),
            any(),
            anyBoolean(),
            anyBoolean()
        );

        SubscriptionQuery subscriptionQuery = subscriptionQueryCaptor.getValue();
        assertThat(subscriptionQuery).extracting(SubscriptionQuery::getStatuses).isEqualTo(List.of(SubscriptionStatus.ACCEPTED));
    }

    @Test
    public void shouldGetSubscriptions_WithStatusFromQueryParams() {
        reset(apiSearchServiceV4, planSearchService, subscriptionService, userService);

        when(subscriptionService.search(any(ExecutionContext.class), any(), any(), anyBoolean(), anyBoolean())).thenReturn(
            new Page<>(List.of(new SubscriptionEntity()), 1, 1, 1)
        );
        when(subscriptionService.getMetadata(any(ExecutionContext.class), any())).thenReturn(mock(Metadata.class));

        final Response response = envTarget()
            .path(APPLICATION)
            .path("subscriptions")
            .queryParam("status", "PENDING, REJECTED, ACCEPTED")
            .request()
            .get();

        assertEquals(OK_200, response.getStatus());

        ArgumentCaptor<SubscriptionQuery> subscriptionQueryCaptor = ArgumentCaptor.forClass(SubscriptionQuery.class);

        verify(subscriptionService, times(1)).search(
            any(ExecutionContext.class),
            subscriptionQueryCaptor.capture(),
            any(),
            anyBoolean(),
            anyBoolean()
        );

        SubscriptionQuery subscriptionQuery = subscriptionQueryCaptor.getValue();
        assertThat(subscriptionQuery)
            .extracting(SubscriptionQuery::getStatuses)
            .isEqualTo(List.of(SubscriptionStatus.PENDING, SubscriptionStatus.REJECTED, SubscriptionStatus.ACCEPTED));
    }

    @Test
    void should_subscribe_admin_to_a_plan_of_an_api_product_they_do_not_belong_to() {
        reset(planSearchService, subscriptionService, userService);
        GenericPlanEntity plan = mock(GenericPlanEntity.class);
        when(plan.getReferenceType()).thenReturn(GenericPlanEntity.ReferenceType.API_PRODUCT);
        when(planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN)).thenReturn(plan);
        SubscriptionEntity createdSubscription = new SubscriptionEntity();
        createdSubscription.setPlan(PLAN);
        createdSubscription.setId(SUBSCRIPTION);
        when(subscriptionService.create(eq(GraviteeContext.getExecutionContext()), any())).thenReturn(createdSubscription);
        when(userService.findById(eq(GraviteeContext.getExecutionContext()), any(), anyBoolean())).thenReturn(mock(UserEntity.class));

        final Response response = envTarget()
            .path(APPLICATION)
            .path("subscriptions")
            .queryParam("plan", PLAN)
            .request()
            .post(Entity.json(new NewSubscriptionEntity()));

        assertEquals(CREATED_201, response.getStatus());
    }
}
