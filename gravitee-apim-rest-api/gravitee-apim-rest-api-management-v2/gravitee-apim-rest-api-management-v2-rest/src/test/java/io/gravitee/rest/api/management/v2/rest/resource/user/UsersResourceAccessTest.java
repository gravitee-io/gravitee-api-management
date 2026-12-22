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
package io.gravitee.rest.api.management.v2.rest.resource.user;

import static jakarta.ws.rs.client.Entity.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import fixtures.core.model.RoleFixtures;
import fixtures.core.model.SubscriptionFixtures;
import inmemory.AuditCrudServiceInMemory;
import inmemory.MembershipQueryServiceInMemory;
import inmemory.PauseSubscriptionDomainServiceInMemory;
import inmemory.PersonalAccessTokenServiceInMemory;
import inmemory.SubscriptionQueryServiceInMemory;
import inmemory.UserAccessServiceInMemory;
import inmemory.UserAccessServiceInMemory.Invalidation;
import io.gravitee.apim.core.audit.model.AuditEntity;
import io.gravitee.apim.core.membership.model.Membership;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.user.model.BaseUserEntity;
import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.rest.api.management.v2.rest.model.UserSuspension;
import io.gravitee.rest.api.management.v2.rest.model.UserSuspensionFailure;
import io.gravitee.rest.api.management.v2.rest.resource.AbstractResourceTest;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import jakarta.ws.rs.core.Response;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class UsersResourceAccessTest extends AbstractResourceTest {

    private static final String TARGET_ID = "target-id";

    @Autowired
    private UserAccessServiceInMemory userAccessService;

    @Autowired
    private AuditCrudServiceInMemory auditCrudService;

    @Autowired
    private MembershipQueryServiceInMemory membershipQueryService;

    @Autowired
    private SubscriptionQueryServiceInMemory subscriptionQueryService;

    @Autowired
    private PauseSubscriptionDomainServiceInMemory pauseSubscriptionDomainService;

    @Autowired
    private PersonalAccessTokenServiceInMemory personalAccessTokenService;

    @Override
    protected String contextPath() {
        return "/organizations/" + ORGANIZATION + "/users";
    }

    /** Shared with the other test classes of the module, which may leave entries behind. */
    @BeforeEach
    void resetSharedServices() {
        userCrudService.reset();
        userAccessService.reset();
        auditCrudService.reset();
        membershipQueryService.reset();
        subscriptionQueryService.reset();
        pauseSubscriptionDomainService.reset();
        personalAccessTokenService.reset();
    }

    @AfterEach
    public void tearDown() {
        super.tearDown();
        resetSharedServices();
    }

    @Nested
    class Suspend {

        @Test
        void should_suspend_the_user_and_revoke_its_access_on_every_node() {
            givenUser(TARGET_ID, "ACTIVE");

            var response = post(TARGET_ID, "_suspend");

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
            assertThat(userCrudService.getBaseUser(TARGET_ID).getStatus()).isEqualTo("SUSPENDED");
            assertThat(userCrudService.getSessionsValidAfter(TARGET_ID)).isPresent();
            assertThat(userAccessService.storage()).containsExactly(new Invalidation(ORGANIZATION, TARGET_ID));
            assertThat(auditCrudService.storage())
                .extracting(AuditEntity::getEvent)
                .containsExactly("USER_SUSPENDED", "USER_RESOURCES_HALTED");
            assertThat(personalAccessTokenService.storage()).containsExactly(TARGET_ID);
        }

        @Test
        void should_suspend_the_user_without_halting_its_resources_when_asked() {
            givenUser(TARGET_ID, "ACTIVE");
            givenOwnedAcceptedSubscription();

            var response = rootTarget().path(TARGET_ID).path("_suspend").queryParam("haltResources", false).request().post(json(null));

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
            assertThat(userCrudService.getBaseUser(TARGET_ID).getStatus()).isEqualTo("SUSPENDED");
            assertThat(personalAccessTokenService.storage()).containsExactly(TARGET_ID);
            assertThat(pauseSubscriptionDomainService.storage()).isEmpty();
            assertThat(auditCrudService.storage()).extracting(AuditEntity::getEvent).containsExactly("USER_SUSPENDED");
            assertThat(response.readEntity(UserSuspension.class)).isEqualTo(
                new UserSuspension().pausedSubscriptions(List.of()).stoppedApis(List.of()).failures(List.of())
            );
        }

        @Test
        void should_suspend_and_halt_even_when_the_tokens_cannot_be_revoked_and_report_it_with_a_fixed_reason() {
            givenUser(TARGET_ID, "ACTIVE");
            givenOwnedAcceptedSubscription();
            personalAccessTokenService.failsFor(TARGET_ID);

            var response = post(TARGET_ID, "_suspend");

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
            assertThat(response.readEntity(UserSuspension.class)).isEqualTo(
                new UserSuspension()
                    .pausedSubscriptions(List.of("accepted"))
                    .stoppedApis(List.of())
                    .failures(
                        List.of(new UserSuspensionFailure().type(UserSuspensionFailure.TypeEnum.TOKEN).message("Could not be revoked"))
                    )
            );
            assertThat(userCrudService.getBaseUser(TARGET_ID).getStatus()).isEqualTo("SUSPENDED");
            assertThat(auditCrudService.storage())
                .extracting(AuditEntity::getEvent)
                .containsExactly("USER_SUSPENDED", "USER_RESOURCES_HALTED");
        }

        @Test
        void should_report_the_subscriptions_it_paused() {
            givenUser(TARGET_ID, "ACTIVE");
            givenOwnedAcceptedSubscription();

            var response = post(TARGET_ID, "_suspend");

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
            assertThat(response.readEntity(UserSuspension.class)).isEqualTo(
                new UserSuspension().pausedSubscriptions(List.of("accepted")).stoppedApis(List.of()).failures(List.of())
            );
        }

        @Test
        void should_return_409_when_the_user_is_pending() {
            givenUser(TARGET_ID, "PENDING");

            assertThat(post(TARGET_ID, "_suspend").getStatus()).isEqualTo(HttpStatusCode.CONFLICT_409);
        }

        @Test
        void should_return_400_when_the_user_suspends_themselves() {
            givenUser(USER_NAME, "ACTIVE");

            assertThat(post(USER_NAME, "_suspend").getStatus()).isEqualTo(HttpStatusCode.BAD_REQUEST_400);
            assertThat(userCrudService.getBaseUser(USER_NAME).getStatus()).isEqualTo("ACTIVE");
        }

        @Test
        void should_return_404_when_the_user_does_not_exist() {
            assertThat(post(TARGET_ID, "_suspend").getStatus()).isEqualTo(HttpStatusCode.NOT_FOUND_404);
        }

        @Test
        void should_return_403_when_missing_permission() {
            givenUser(TARGET_ID, "ACTIVE");
            withoutUpdatePermission();

            assertThat(post(TARGET_ID, "_suspend").getStatus()).isEqualTo(HttpStatusCode.FORBIDDEN_403);
            assertThat(userCrudService.getBaseUser(TARGET_ID).getStatus()).isEqualTo("ACTIVE");
        }
    }

    @Nested
    class Reactivate {

        @Test
        void should_reactivate_the_user() {
            givenUser(TARGET_ID, "SUSPENDED");

            var response = post(TARGET_ID, "_reactivate");

            assertThat(response.getStatus()).isEqualTo(HttpStatusCode.NO_CONTENT_204);
            assertThat(userCrudService.getBaseUser(TARGET_ID).getStatus()).isEqualTo("ACTIVE");
            assertThat(userAccessService.storage()).containsExactly(new Invalidation(ORGANIZATION, TARGET_ID));
            assertThat(auditCrudService.storage()).extracting(AuditEntity::getEvent).containsExactly("USER_REACTIVATED");
            assertThat(personalAccessTokenService.storage()).containsExactly(TARGET_ID);
        }

        @Test
        void should_return_409_when_the_user_is_archived() {
            givenUser(TARGET_ID, "ARCHIVED");

            assertThat(post(TARGET_ID, "_reactivate").getStatus()).isEqualTo(HttpStatusCode.CONFLICT_409);
        }

        @Test
        void should_return_403_when_missing_permission() {
            givenUser(TARGET_ID, "SUSPENDED");
            withoutUpdatePermission();

            assertThat(post(TARGET_ID, "_reactivate").getStatus()).isEqualTo(HttpStatusCode.FORBIDDEN_403);
            assertThat(userCrudService.getBaseUser(TARGET_ID).getStatus()).isEqualTo("SUSPENDED");
        }
    }

    private Response post(String userId, String action) {
        return rootTarget().path(userId).path(action).request().post(json(null));
    }

    private void givenOwnedAcceptedSubscription() {
        roleQueryService.resetSystemRoles(ORGANIZATION);
        membershipQueryService.initWith(
            List.of(
                Membership.builder()
                    .id("membership")
                    .memberId(TARGET_ID)
                    .memberType(Membership.Type.USER)
                    .referenceType(Membership.ReferenceType.APPLICATION)
                    .referenceId("owned-app")
                    .roleId(RoleFixtures.applicationPrimaryOwnerRoleId(ORGANIZATION))
                    .build()
            )
        );
        subscriptionQueryService.initWith(
            List.of(
                SubscriptionFixtures.aSubscription()
                    .toBuilder()
                    .id("accepted")
                    .applicationId("owned-app")
                    .status(SubscriptionEntity.Status.ACCEPTED)
                    .build()
            )
        );
    }

    private void givenUser(String userId, String status) {
        givenExistingUsers(List.of(BaseUserEntity.builder().id(userId).organizationId(ORGANIZATION).status(status).build()));
    }

    private void withoutUpdatePermission() {
        when(
            permissionService.hasPermission(any(), eq(RolePermission.ORGANIZATION_USERS), eq(ORGANIZATION), eq(RolePermissionAction.UPDATE))
        ).thenReturn(false);
    }
}
