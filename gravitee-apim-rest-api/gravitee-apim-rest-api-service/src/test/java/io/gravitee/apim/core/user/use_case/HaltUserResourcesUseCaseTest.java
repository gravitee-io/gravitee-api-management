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
package io.gravitee.apim.core.user.use_case;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import fixtures.core.model.RoleFixtures;
import fixtures.core.model.SubscriptionFixtures;
import inmemory.AbstractUseCaseTest;
import inmemory.ApiCrudServiceInMemory;
import inmemory.MembershipQueryServiceInMemory;
import inmemory.PauseSubscriptionDomainServiceInMemory;
import inmemory.RoleQueryServiceInMemory;
import inmemory.StopApiDomainServiceInMemory;
import inmemory.SubscriptionQueryServiceInMemory;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.AuditProperties;
import io.gravitee.apim.core.membership.model.Membership;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.user.domain_service.halt.HaltUserResourcesDomainService;
import io.gravitee.apim.core.user.model.BaseUserEntity;
import io.gravitee.apim.infra.json.jackson.JacksonJsonDiffProcessor;
import io.gravitee.rest.api.service.exceptions.UserNotFoundException;
import io.gravitee.rest.api.service.exceptions.UserStateConflictException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class HaltUserResourcesUseCaseTest extends AbstractUseCaseTest {

    private static final String TARGET_ID = "target-id";

    private final RoleQueryServiceInMemory roleQueryService = new RoleQueryServiceInMemory();
    private final MembershipQueryServiceInMemory membershipQueryService = new MembershipQueryServiceInMemory();
    private final SubscriptionQueryServiceInMemory subscriptionQueryService = new SubscriptionQueryServiceInMemory();
    private final PauseSubscriptionDomainServiceInMemory pauseSubscriptionDomainService = new PauseSubscriptionDomainServiceInMemory();
    private HaltUserResourcesUseCase cut;

    @BeforeEach
    void setUp() {
        userCrudService.reset();
        auditCrudService.reset();
        membershipQueryService.reset();
        subscriptionQueryService.reset();
        pauseSubscriptionDomainService.reset();
        roleQueryService.resetSystemRoles(ORG_ID);
        cut = new HaltUserResourcesUseCase(
            userCrudService,
            new AuditDomainService(auditCrudService, userCrudService, new JacksonJsonDiffProcessor()),
            new HaltUserResourcesDomainService(
                roleQueryService,
                membershipQueryService,
                subscriptionQueryService,
                pauseSubscriptionDomainService,
                new ApiCrudServiceInMemory(),
                new StopApiDomainServiceInMemory()
            )
        );
    }

    @Test
    void should_halt_what_the_suspended_user_owns() {
        givenUser("SUSPENDED", ORG_ID);
        givenOwnedAcceptedSubscription();

        var output = cut.execute(new HaltUserResourcesUseCase.Input(TARGET_ID, AUDIT_INFO));

        assertThat(pauseSubscriptionDomainService.storage()).containsExactly("accepted");
        assertThat(output.haltedResources().pausedSubscriptionIds()).containsExactly("accepted");
    }

    @Test
    void should_record_what_was_halted_in_the_organization_audit() {
        givenUser("SUSPENDED", ORG_ID);
        givenOwnedAcceptedSubscription();

        cut.execute(new HaltUserResourcesUseCase.Input(TARGET_ID, AUDIT_INFO));

        assertThat(auditCrudService.storage())
            .filteredOn(audit -> audit.getEvent().equals("USER_RESOURCES_HALTED"))
            .singleElement()
            .satisfies(audit -> {
                assertThat(audit.getProperties()).containsEntry(AuditProperties.USER.name(), TARGET_ID);
                assertThat(audit.getPatch()).contains("pausedSubscriptionIds", "accepted", "failures");
            });
    }

    @ParameterizedTest
    @ValueSource(strings = { "ACTIVE", "PENDING", "ARCHIVED", "REJECTED" })
    void should_halt_nothing_for_a_user_who_is_not_suspended(String status) {
        givenUser(status, ORG_ID);
        givenOwnedAcceptedSubscription();

        assertThatThrownBy(() -> cut.execute(new HaltUserResourcesUseCase.Input(TARGET_ID, AUDIT_INFO))).isInstanceOf(
            UserStateConflictException.class
        );

        assertThat(pauseSubscriptionDomainService.storage()).isEmpty();
        assertThat(auditCrudService.storage()).isEmpty();
    }

    @Test
    void should_throw_when_the_user_belongs_to_another_organization() {
        givenUser("SUSPENDED", "another-org");
        givenOwnedAcceptedSubscription();

        assertThatThrownBy(() -> cut.execute(new HaltUserResourcesUseCase.Input(TARGET_ID, AUDIT_INFO))).isInstanceOf(
            UserNotFoundException.class
        );

        assertThat(pauseSubscriptionDomainService.storage()).isEmpty();
    }

    private void givenOwnedAcceptedSubscription() {
        membershipQueryService.initWith(
            List.of(
                Membership.builder()
                    .id("membership")
                    .memberId(TARGET_ID)
                    .memberType(Membership.Type.USER)
                    .referenceType(Membership.ReferenceType.APPLICATION)
                    .referenceId("owned-app")
                    .roleId(RoleFixtures.applicationPrimaryOwnerRoleId(ORG_ID))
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

    private void givenUser(String status, String organizationId) {
        userCrudService.initWith(List.of(BaseUserEntity.builder().id(TARGET_ID).organizationId(organizationId).status(status).build()));
    }
}
