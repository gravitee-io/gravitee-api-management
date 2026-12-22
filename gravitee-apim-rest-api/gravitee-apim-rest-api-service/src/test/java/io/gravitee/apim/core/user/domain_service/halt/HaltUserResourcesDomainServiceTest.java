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
package io.gravitee.apim.core.user.domain_service.halt;

import static fixtures.core.model.RoleFixtures.apiPrimaryOwnerRoleId;
import static fixtures.core.model.RoleFixtures.applicationPrimaryOwnerRoleId;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import fixtures.core.model.ApiFixtures;
import fixtures.core.model.SubscriptionFixtures;
import inmemory.AbstractUseCaseTest;
import inmemory.ApiCrudServiceInMemory;
import inmemory.MembershipQueryServiceInMemory;
import inmemory.PauseSubscriptionDomainServiceInMemory;
import inmemory.RoleQueryServiceInMemory;
import inmemory.StopApiDomainServiceInMemory;
import inmemory.SubscriptionQueryServiceInMemory;
import io.gravitee.apim.core.api.crud_service.ApiCrudService;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.membership.model.Membership;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.query_service.SubscriptionQueryService;
import io.gravitee.apim.core.user.domain_service.halt.HaltUserResourcesDomainService.Failure;
import io.gravitee.apim.core.user.domain_service.halt.HaltUserResourcesDomainService.ResourceType;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class HaltUserResourcesDomainServiceTest extends AbstractUseCaseTest {

    private static final String TARGET_ID = "target-id";

    private final RoleQueryServiceInMemory roleQueryService = new RoleQueryServiceInMemory();
    private final MembershipQueryServiceInMemory membershipQueryService = new MembershipQueryServiceInMemory();
    private final SubscriptionQueryServiceInMemory subscriptionQueryService = new SubscriptionQueryServiceInMemory();
    private final PauseSubscriptionDomainServiceInMemory pauseSubscriptionDomainService = new PauseSubscriptionDomainServiceInMemory();
    private final ApiCrudServiceInMemory apiCrudService = new ApiCrudServiceInMemory();
    private final StopApiDomainServiceInMemory stopApiDomainService = new StopApiDomainServiceInMemory();
    private HaltUserResourcesDomainService cut;

    @BeforeEach
    void setUp() {
        roleQueryService.resetSystemRoles(ORG_ID);
        cut = new HaltUserResourcesDomainService(
            roleQueryService,
            membershipQueryService,
            subscriptionQueryService,
            pauseSubscriptionDomainService,
            apiCrudService,
            stopApiDomainService
        );
    }

    @Test
    void should_pause_the_accepted_subscriptions_of_the_applications_the_user_owns() {
        givenMembership(Membership.ReferenceType.APPLICATION, "owned-app", applicationPrimaryOwnerRoleId(ORG_ID));
        givenMembership(Membership.ReferenceType.APPLICATION, "member-app", "a-user-role");
        subscriptionQueryService.initWith(
            List.of(
                subscription("accepted", "owned-app", SubscriptionEntity.Status.ACCEPTED),
                subscription("pending", "owned-app", SubscriptionEntity.Status.PENDING),
                subscription("of-a-member-app", "member-app", SubscriptionEntity.Status.ACCEPTED)
            )
        );

        var result = cut.halt(TARGET_ID, AUDIT_INFO);

        assertThat(pauseSubscriptionDomainService.storage()).containsExactly("accepted");
        assertThat(result.pausedSubscriptionIds()).containsExactly("accepted");
    }

    @Test
    void should_stop_the_started_apis_the_user_owns_in_their_environment() {
        givenMembership(Membership.ReferenceType.API, "owned-started", apiPrimaryOwnerRoleId(ORG_ID));
        givenMembership(Membership.ReferenceType.API, "owned-stopped", apiPrimaryOwnerRoleId(ORG_ID));
        givenMembership(Membership.ReferenceType.API, "member-api", "a-user-role");
        apiCrudService.initWith(
            List.of(
                api("owned-started", Api.LifecycleState.STARTED),
                api("owned-stopped", Api.LifecycleState.STOPPED),
                api("member-api", Api.LifecycleState.STARTED)
            )
        );

        var result = cut.halt(TARGET_ID, AUDIT_INFO);

        assertThat(stopApiDomainService.storage()).containsExactly("owned-started");
        assertThat(stopApiDomainService.auditInfoOf("owned-started").environmentId()).isEqualTo("api-env");
        assertThat(stopApiDomainService.auditInfoOf("owned-started").actor().userId()).isEqualTo(USER_ID);
        assertThat(result.stoppedApiIds()).containsExactly("owned-started");
    }

    @Test
    void should_carry_on_and_report_what_could_not_be_halted() {
        givenMembership(Membership.ReferenceType.APPLICATION, "owned-app", applicationPrimaryOwnerRoleId(ORG_ID));
        givenMembership(Membership.ReferenceType.API, "failing-api", apiPrimaryOwnerRoleId(ORG_ID));
        givenMembership(Membership.ReferenceType.API, "owned-api", apiPrimaryOwnerRoleId(ORG_ID));
        subscriptionQueryService.initWith(
            List.of(
                subscription("failing-subscription", "owned-app", SubscriptionEntity.Status.ACCEPTED),
                subscription("accepted", "owned-app", SubscriptionEntity.Status.ACCEPTED)
            )
        );
        pauseSubscriptionDomainService.failsFor("failing-subscription");
        apiCrudService.initWith(List.of(api("failing-api", Api.LifecycleState.STARTED), api("owned-api", Api.LifecycleState.STARTED)));
        stopApiDomainService.failsFor("failing-api");

        var result = cut.halt(TARGET_ID, AUDIT_INFO);

        assertThat(result.pausedSubscriptionIds()).containsExactly("accepted");
        assertThat(result.stoppedApiIds()).containsExactly("owned-api");
        assertThat(result.failures()).containsExactlyInAnyOrder(
            new Failure(ResourceType.SUBSCRIPTION, "failing-subscription", Failure.NOT_PAUSED),
            new Failure(ResourceType.API, "failing-api", Failure.NOT_STOPPED)
        );
    }

    @Test
    void should_report_an_api_that_only_kubernetes_can_stop() {
        givenMembership(Membership.ReferenceType.API, "kubernetes-api", apiPrimaryOwnerRoleId(ORG_ID));
        apiCrudService.initWith(List.of(api("kubernetes-api", Api.LifecycleState.STARTED)));
        stopApiDomainService.isFedByKubernetes("kubernetes-api");

        var result = cut.halt(TARGET_ID, AUDIT_INFO);

        assertThat(result.stoppedApiIds()).isEmpty();
        assertThat(result.failures()).containsExactly(new Failure(ResourceType.API, "kubernetes-api", Failure.FED_BY_KUBERNETES));
    }

    @Test
    void should_stop_the_apis_when_the_subscriptions_cannot_be_listed() {
        var failingSubscriptionQueryService = mock(SubscriptionQueryService.class);
        when(failingSubscriptionQueryService.findAcceptedByApplicationIds(any())).thenThrow(
            new TechnicalManagementException("subscriptions unavailable")
        );
        cut = new HaltUserResourcesDomainService(
            roleQueryService,
            membershipQueryService,
            failingSubscriptionQueryService,
            pauseSubscriptionDomainService,
            apiCrudService,
            stopApiDomainService
        );
        givenMembership(Membership.ReferenceType.API, "owned-api", apiPrimaryOwnerRoleId(ORG_ID));
        apiCrudService.initWith(List.of(api("owned-api", Api.LifecycleState.STARTED)));

        var result = cut.halt(TARGET_ID, AUDIT_INFO);

        assertThat(result.stoppedApiIds()).containsExactly("owned-api");
        assertThat(result.failures()).containsExactly(new Failure(ResourceType.SUBSCRIPTION, null, Failure.NOT_LISTED));
    }

    @Test
    void should_pause_the_subscriptions_when_the_apis_cannot_be_listed() {
        var failingApiCrudService = mock(ApiCrudService.class);
        when(failingApiCrudService.findByIds(any())).thenThrow(new TechnicalManagementException("apis unavailable"));
        cut = new HaltUserResourcesDomainService(
            roleQueryService,
            membershipQueryService,
            subscriptionQueryService,
            pauseSubscriptionDomainService,
            failingApiCrudService,
            stopApiDomainService
        );
        givenMembership(Membership.ReferenceType.APPLICATION, "owned-app", applicationPrimaryOwnerRoleId(ORG_ID));
        givenMembership(Membership.ReferenceType.API, "owned-api", apiPrimaryOwnerRoleId(ORG_ID));
        subscriptionQueryService.initWith(List.of(subscription("accepted", "owned-app", SubscriptionEntity.Status.ACCEPTED)));

        var result = cut.halt(TARGET_ID, AUDIT_INFO);

        assertThat(result.pausedSubscriptionIds()).containsExactly("accepted");
        assertThat(result.failures()).containsExactly(new Failure(ResourceType.API, null, Failure.NOT_LISTED));
    }

    @Test
    void should_halt_nothing_for_a_user_who_owns_nothing() {
        var result = cut.halt(TARGET_ID, AUDIT_INFO);

        assertThat(result.pausedSubscriptionIds()).isEmpty();
        assertThat(result.stoppedApiIds()).isEmpty();
        assertThat(result.failures()).isEmpty();
        assertThat(stopApiDomainService.storage()).isEmpty();
    }

    private void givenMembership(Membership.ReferenceType referenceType, String referenceId, String roleId) {
        membershipQueryService.initWith(
            List.of(
                Membership.builder()
                    .id(referenceId + "-membership")
                    .memberId(TARGET_ID)
                    .memberType(Membership.Type.USER)
                    .referenceType(referenceType)
                    .referenceId(referenceId)
                    .roleId(roleId)
                    .build()
            )
        );
    }

    private static SubscriptionEntity subscription(String id, String applicationId, SubscriptionEntity.Status status) {
        return SubscriptionFixtures.aSubscription().toBuilder().id(id).applicationId(applicationId).status(status).build();
    }

    private static Api api(String id, Api.LifecycleState lifecycleState) {
        return ApiFixtures.aProxyApiV4().toBuilder().id(id).environmentId("api-env").lifecycleState(lifecycleState).build();
    }
}
