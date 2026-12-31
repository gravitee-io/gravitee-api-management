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

import static io.gravitee.common.http.HttpStatusCode.FORBIDDEN_403;
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import assertions.MAPIAssertions;
import fixtures.ApplicationFixtures;
import fixtures.PlanFixtures;
import fixtures.SubscriptionFixtures;
import inmemory.FederatedSubscriptionStatusCrudServiceInMemory;
import io.gravitee.apim.core.application_certificate.domain_service.FederatedMtlsCertificateRulesDomainService;
import io.gravitee.apim.core.application_certificate.model.FederatedMtlsCertificateFlag;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import io.gravitee.common.data.domain.Page;
import io.gravitee.rest.api.management.v2.rest.model.Error;
import io.gravitee.rest.api.management.v2.rest.model.FederatedAccessStatus;
import io.gravitee.rest.api.management.v2.rest.model.Links;
import io.gravitee.rest.api.management.v2.rest.model.Pagination;
import io.gravitee.rest.api.management.v2.rest.model.Subscription;
import io.gravitee.rest.api.management.v2.rest.model.SubscriptionUnavailableFact;
import io.gravitee.rest.api.management.v2.rest.model.SubscriptionsResponse;
import io.gravitee.rest.api.model.SubscriptionEntity;
import io.gravitee.rest.api.model.SubscriptionStatus;
import io.gravitee.rest.api.model.common.PageableImpl;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.model.subscription.SubscriptionQuery;
import io.gravitee.rest.api.service.common.GraviteeContext;
import jakarta.ws.rs.core.Response;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;

public class ApiSubscriptionsResource_ListTest extends AbstractApiSubscriptionsResourceTest {

    @Autowired
    private FederatedMtlsCertificateRulesDomainService federatedMtlsCertificateRulesDomainService;

    @AfterEach
    void resetCertificateFlag() {
        Mockito.reset(federatedMtlsCertificateRulesDomainService);
    }

    @Autowired
    private FederatedSubscriptionStatusCrudServiceInMemory federatedSubscriptionStatusCrudService;

    @AfterEach
    void resetFederatedStatuses() {
        federatedSubscriptionStatusCrudService.reset();
    }

    @Override
    protected String contextPath() {
        return "/environments/" + ENVIRONMENT + "/apis/" + API + "/subscriptions";
    }

    @Test
    public void should_return_empty_page_if_no_subscriptions() {
        var subscriptionQuery = SubscriptionQuery.builder().apis(List.of(API)).statuses(Set.of(SubscriptionStatus.ACCEPTED)).build();

        when(
            subscriptionService.search(eq(GraviteeContext.getExecutionContext()), eq(subscriptionQuery), any(), eq(false), eq(false))
        ).thenReturn(new Page<>(List.of(), 0, 0, 0));

        final Response response = rootTarget().request().get();

        assertEquals(OK_200, response.getStatus());

        var subscriptionsResponse = response.readEntity(SubscriptionsResponse.class);

        // Check data
        assertEquals(0, subscriptionsResponse.getData().size());

        // Check pagination
        Assertions.assertThat(subscriptionsResponse.getPagination())
            .hasFieldOrPropertyWithValue("page", 1)
            .hasFieldOrPropertyWithValue("perPage", 10)
            .hasFieldOrPropertyWithValue("pageCount", 0)
            .hasFieldOrPropertyWithValue("pageItemsCount", 0)
            .hasFieldOrPropertyWithValue("totalCount", 0L);

        // Check links
        Links links = subscriptionsResponse.getLinks();
        MAPIAssertions.assertThat(links).isEqualTo(new Links().self(rootTarget().getUri().toString()));
    }

    @Test
    public void should_show_why_a_listed_approval_is_held() {
        when(subscriptionService.search(eq(GraviteeContext.getExecutionContext()), any(), any(), eq(false), eq(false))).thenReturn(
            new Page<>(
                List.of(
                    SubscriptionFixtures.aSubscriptionEntity()
                        .toBuilder()
                        .id("held")
                        .status(SubscriptionStatus.PENDING)
                        .metadata(Map.of("heldReason", "certificate-only access is not confirmed", "heldSince", "1000"))
                        .build(),
                    SubscriptionFixtures.aSubscriptionEntity().toBuilder().id("not-held").status(SubscriptionStatus.PENDING).build()
                ),
                1,
                10,
                2
            )
        );

        var subscriptions = rootTarget().request().get().readEntity(SubscriptionsResponse.class).getData();

        assertEquals("certificate-only access is not confirmed", subscriptions.get(0).getApprovalHold().getReason());
        assertNull(subscriptions.get(1).getApprovalHold());
    }

    @Test
    public void should_return_403_if_incorrect_permissions() {
        when(
            permissionService.hasPermission(
                eq(GraviteeContext.getExecutionContext()),
                eq(RolePermission.API_SUBSCRIPTION),
                eq(API),
                eq(RolePermissionAction.READ)
            )
        ).thenReturn(false);

        final Response response = rootTarget().request().get();
        assertEquals(FORBIDDEN_403, response.getStatus());

        var error = response.readEntity(Error.class);
        assertEquals(FORBIDDEN_403, (int) error.getHttpStatus());
        assertEquals("You do not have sufficient rights to access this resource", error.getMessage());
    }

    @Test
    public void should_not_return_the_certificate_flag_on_the_subscription_list() {
        Mockito.reset(federatedMtlsCertificateRulesDomainService);
        var subscriptionQuery = SubscriptionQuery.builder().apis(List.of(API)).statuses(Set.of(SubscriptionStatus.ACCEPTED)).build();
        when(
            subscriptionService.search(eq(GraviteeContext.getExecutionContext()), eq(subscriptionQuery), any(), eq(false), eq(false))
        ).thenReturn(
            new Page<>(
                List.of(
                    SubscriptionFixtures.aSubscriptionEntity().toBuilder().id(SUBSCRIPTION).status(SubscriptionStatus.ACCEPTED).build()
                ),
                1,
                10,
                1
            )
        );
        when(federatedMtlsCertificateRulesDomainService.subscriptionCertificateFlag(any(), any(), any(), any(), any())).thenReturn(
            Optional.of(new FederatedMtlsCertificateFlag(FederatedMtlsCertificateFlag.Type.NO_VALID_CERTIFICATE, null))
        );

        final Response response = rootTarget().request().get();

        assertEquals(OK_200, response.getStatus());
        var subscriptions = response.readEntity(SubscriptionsResponse.class).getData();
        assertEquals(1, subscriptions.size());
        assertNull(subscriptions.get(0).getCertificateFlag());
        verifyNoInteractions(federatedMtlsCertificateRulesDomainService);
    }

    @Test
    public void should_return_list_of_subscriptions() {
        var subscriptionQuery = SubscriptionQuery.builder().apis(List.of(API)).statuses(Set.of(SubscriptionStatus.ACCEPTED)).build();

        when(
            subscriptionService.search(eq(GraviteeContext.getExecutionContext()), eq(subscriptionQuery), any(), eq(false), eq(false))
        ).thenReturn(
            new Page<>(
                List.of(
                    SubscriptionFixtures.aSubscriptionEntity().toBuilder().id("subscription-1").build(),
                    SubscriptionFixtures.aSubscriptionEntity().toBuilder().id("subscription-2").build()
                ),
                1,
                10,
                2
            )
        );

        final Response response = rootTarget().request().get();

        assertEquals(OK_200, response.getStatus());

        var subscriptionsResponse = response.readEntity(SubscriptionsResponse.class);

        // Check data
        assertEquals(2, subscriptionsResponse.getData().size());

        assertEquals("subscription-1", subscriptionsResponse.getData().get(0).getId());
        assertEquals("subscription-2", subscriptionsResponse.getData().get(1).getId());

        // Check pagination
        Pagination pagination = subscriptionsResponse.getPagination();
        assertEquals(1L, pagination.getPage().longValue());
        assertEquals(10L, pagination.getPerPage().longValue());
        assertEquals(2L, pagination.getPageItemsCount().longValue());
        assertEquals(2L, pagination.getTotalCount().longValue());
        assertEquals(1L, pagination.getPageCount().longValue());

        // Check links
        Links links = subscriptionsResponse.getLinks();
        assert links != null;
        assertNotNull(links.getSelf());
        assertNull(links.getFirst());
        assertNull(links.getPrevious());
        assertNull(links.getNext());
        assertNull(links.getLast());
    }

    @Test
    public void should_return_the_solace_access_of_each_federated_subscription_listed() {
        when(subscriptionService.search(any(), any(), any(), eq(false), eq(false))).thenReturn(
            new Page<>(
                List.of(
                    SubscriptionFixtures.aSubscriptionEntity().toBuilder().id("federated").build(),
                    SubscriptionFixtures.aSubscriptionEntity().toBuilder().id("gateway").build()
                ),
                1,
                10,
                2
            )
        );
        federatedSubscriptionStatusCrudService.initWith(
            List.of(
                FederatedSubscriptionStatus.builder()
                    .subscriptionId("federated")
                    .status(FederatedSubscriptionStatus.Status.NOT_FOUND)
                    .unreadableSince(new Date())
                    .build()
            )
        );

        final Response response = rootTarget().request().get();

        assertEquals(OK_200, response.getStatus());
        var data = response.readEntity(SubscriptionsResponse.class).getData();
        assertNotNull(data.get(0).getProviderAccess());
        assertEquals(FederatedAccessStatus.UNKNOWN, data.get(0).getProviderAccess().getStatus());
        assertEquals(FederatedAccessStatus.NOT_FOUND, data.get(0).getProviderAccess().getLastKnownStatus());
        assertNull(data.get(1).getProviderAccess());
    }

    @Test
    public void should_say_on_each_subscription_listed_that_its_solace_access_cannot_be_read() {
        when(subscriptionService.search(any(), any(), any(), eq(false), eq(false))).thenReturn(
            new Page<>(
                List.of(
                    SubscriptionFixtures.aSubscriptionEntity().toBuilder().id("mtls").federatedMtlsCommonName("consumer_alpha").build(),
                    SubscriptionFixtures.aSubscriptionEntity().toBuilder().id("oauth2").build()
                ),
                1,
                10,
                2
            )
        );
        federatedSubscriptionStatusCrudService.failReads();

        var data = rootTarget().request().get().readEntity(SubscriptionsResponse.class).getData();

        assertNull(data.get(0).getProviderAccess());
        assertEquals(
            List.of(SubscriptionUnavailableFact.PROVIDER_ACCESS, SubscriptionUnavailableFact.FEDERATED_CERTIFICATES),
            data.get(0).getUnavailableFacts()
        );
        assertEquals(List.of(SubscriptionUnavailableFact.PROVIDER_ACCESS), data.get(1).getUnavailableFacts());
    }

    @Test
    public void should_return_search_multi_criteria() {
        var subscriptionQuery = SubscriptionQuery.builder()
            .apis(List.of(API))
            .apiKey("apiKey")
            .plans(Set.of("plan-1", "plan-2"))
            .applications(Set.of("application-1", "application-2"))
            .statuses(Set.of(SubscriptionStatus.ACCEPTED, SubscriptionStatus.CLOSED))
            .build();

        when(subscriptionService.search(any(), any(), any(), eq(false), eq(false))).thenReturn(
            new Page<>(List.of(SubscriptionFixtures.aSubscriptionEntity().toBuilder().id("subscription-1").build()), 1, 10, 1)
        );

        final Response response = rootTarget()
            .queryParam("applicationIds", "application-1, application-2")
            .queryParam("planIds", "plan-1, plan-2")
            .queryParam("statuses", "ACCEPTED, CLOSED")
            .queryParam("apiKey", "apiKey")
            .queryParam("page", 2)
            .queryParam("perPage", 20)
            .request()
            .get();

        assertEquals(OK_200, response.getStatus());

        var subscriptionsResponse = response.readEntity(SubscriptionsResponse.class);

        // Check data
        assertEquals(1, subscriptionsResponse.getData().size());

        verify(subscriptionService).search(
            eq(GraviteeContext.getExecutionContext()),
            eq(subscriptionQuery),
            eq(new PageableImpl(2, 20)),
            eq(false),
            eq(false)
        );
    }

    @Test
    public void should_return_list_of_subscriptions_with_expands() {
        var subscriptionQuery = SubscriptionQuery.builder().apis(List.of(API)).statuses(Set.of(SubscriptionStatus.ACCEPTED)).build();

        final List<SubscriptionEntity> subscriptionsEntities = List.of(
            SubscriptionFixtures.aSubscriptionEntity().toBuilder().id("subscription-1").plan("plan-1").application("application-1").build(),
            SubscriptionFixtures.aSubscriptionEntity().toBuilder().id("subscription-2").plan("plan-2").application("application-2").build(),
            SubscriptionFixtures.aSubscriptionEntity().toBuilder().id("subscription-3").plan("plan-3").application("application-1").build(),
            SubscriptionFixtures.aSubscriptionEntity().toBuilder().id("subscription-4").plan("plan-2").application("application-1").build()
        );

        when(
            subscriptionService.search(eq(GraviteeContext.getExecutionContext()), eq(subscriptionQuery), any(), eq(false), eq(false))
        ).thenReturn(new Page<>(subscriptionsEntities, 1, 10, 2));

        when(planSearchService.findByIdIn(GraviteeContext.getExecutionContext(), Set.of("plan-1", "plan-2", "plan-3"))).thenReturn(
            Set.of(
                PlanFixtures.aPlanEntityV4().toBuilder().id("plan-1").build(),
                PlanFixtures.aPlanEntityV4().toBuilder().id("plan-2").build(),
                PlanFixtures.aPlanEntityV4().toBuilder().id("plan-3").build()
            )
        );
        when(
            applicationService.findByIds(
                eq(GraviteeContext.getExecutionContext()),
                argThat(argument -> List.of("application-1", "application-2").containsAll(argument))
            )
        ).thenReturn(
            Set.of(
                ApplicationFixtures.anApplicationListItem().toBuilder().id("application-1").build(),
                ApplicationFixtures.anApplicationListItem().toBuilder().id("application-2").build()
            )
        );

        final Response response = rootTarget().queryParam("expands", "plan,application").request().get();

        assertEquals(OK_200, response.getStatus());

        var subscriptionsResponse = response.readEntity(SubscriptionsResponse.class);

        // Check data
        assertEquals(4, subscriptionsResponse.getData().size());

        for (int i = 0; i < subscriptionsResponse.getData().size(); i++) {
            final SubscriptionEntity subscriptionEntity = subscriptionsEntities.get(i);
            final Subscription subscription = subscriptionsResponse.getData().get(i);

            assertEquals(subscriptionEntity.getId(), subscription.getId());
            assertEquals(subscriptionEntity.getPlan(), subscription.getPlan().getId());
            assertNotNull(subscription.getPlan().getName());
            assertNotNull(subscription.getPlan().getDescription());
            assertEquals(subscriptionEntity.getApplication(), subscription.getApplication().getId());
            assertNotNull(subscription.getApplication().getName());
            assertNotNull(subscription.getApplication().getDescription());
        }
    }

    @Test
    public void should_return_expanded_plans_without_security_configuration_when_user_cannot_read_gateway_definition() {
        var subscriptionQuery = SubscriptionQuery.builder().apis(List.of(API)).statuses(Set.of(SubscriptionStatus.ACCEPTED)).build();
        when(
            subscriptionService.search(eq(GraviteeContext.getExecutionContext()), eq(subscriptionQuery), any(), eq(false), eq(false))
        ).thenReturn(
            new Page<>(
                List.of(SubscriptionFixtures.aSubscriptionEntity().toBuilder().id("subscription-1").plan("plan-1").build()),
                1,
                10,
                1
            )
        );
        when(planSearchService.findByIdIn(GraviteeContext.getExecutionContext(), Set.of("plan-1"))).thenReturn(
            Set.of(PlanFixtures.aPlanEntityV4().toBuilder().id("plan-1").build())
        );
        denyGatewayDefinitionRead();

        final Response response = rootTarget().queryParam("expands", "plan").request().get();

        assertEquals(OK_200, response.getStatus());
        var plan = response.readEntity(SubscriptionsResponse.class).getData().get(0).getPlan();
        assertNotNull(plan.getSecurity().getType());
        assertNull(plan.getSecurity().getConfiguration());
    }
}
