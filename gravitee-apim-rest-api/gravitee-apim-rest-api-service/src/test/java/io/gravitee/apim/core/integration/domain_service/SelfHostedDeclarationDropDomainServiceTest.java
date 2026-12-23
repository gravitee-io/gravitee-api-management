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
package io.gravitee.apim.core.integration.domain_service;

import static org.assertj.core.api.Assertions.assertThat;

import fixtures.core.model.RoleFixtures;
import inmemory.AuditCrudServiceInMemory;
import inmemory.MembershipQueryServiceInMemory;
import inmemory.RoleQueryServiceInMemory;
import inmemory.TriggerNotificationDomainServiceInMemory;
import inmemory.UserCrudServiceInMemory;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.integration.model.IntegrationAgentState.SelfHostedDeclaration;
import io.gravitee.apim.core.membership.model.Membership;
import io.gravitee.apim.core.membership.model.Role;
import io.gravitee.apim.core.notification.model.Recipient;
import io.gravitee.apim.core.notification.model.hook.portal.SelfHostedBrokerDroppedHookContext;
import io.gravitee.apim.core.user.model.BaseUserEntity;
import io.gravitee.apim.infra.json.jackson.JacksonJsonDiffProcessor;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SelfHostedDeclarationDropDomainServiceTest {

    private static final String ORGANIZATION_ID = "organization-id";
    private static final String ENVIRONMENT_ID = "environment-id";
    private static final String INTEGRATION_ID = "integration-id";
    private static final Instant DROPPED_AT = Instant.parse("2026-12-22T10:00:00Z");
    private static final AuditInfo AGENT = new AuditInfo(ORGANIZATION_ID, ENVIRONMENT_ID, new AuditActor("agent-user", null, null));

    private final AuditCrudServiceInMemory auditCrudService = new AuditCrudServiceInMemory();
    private final RoleQueryServiceInMemory roleQueryService = new RoleQueryServiceInMemory();
    private final MembershipQueryServiceInMemory membershipQueryService = new MembershipQueryServiceInMemory();
    private final UserCrudServiceInMemory userCrudService = new UserCrudServiceInMemory();
    private final TriggerNotificationDomainServiceInMemory notifications = new TriggerNotificationDomainServiceInMemory();

    private final SelfHostedDeclarationDropDomainService service = new SelfHostedDeclarationDropDomainService(
        new AuditDomainService(auditCrudService, userCrudService, new JacksonJsonDiffProcessor()),
        notifications,
        roleQueryService,
        membershipQueryService,
        userCrudService
    );

    @BeforeEach
    void setUp() {
        roleQueryService.resetSystemRoles(ORGANIZATION_ID);
        var adminRoleId = RoleFixtures.anEnvironmentAdminRole(ORGANIZATION_ID).getId();
        membershipQueryService.initWith(
            List.of(
                envMembership("admin-1", adminRoleId),
                envMembership("admin-2", adminRoleId),
                envMembership("admin-4", adminRoleId),
                envMembership("user-1", "environment-user-role"),
                Membership.builder()
                    .id("other-env-admin")
                    .memberId("admin-3")
                    .memberType(Membership.Type.USER)
                    .referenceType(Membership.ReferenceType.ENVIRONMENT)
                    .referenceId("other-environment")
                    .roleId(adminRoleId)
                    .build()
            )
        );
        userCrudService.initWith(
            List.of(
                BaseUserEntity.builder().id("admin-1").email("admin-1@gio.test").build(),
                BaseUserEntity.builder().id("admin-2").build(),
                BaseUserEntity.builder().id("admin-4").email(" ").build(),
                BaseUserEntity.builder().id("user-1").email("user-1@gio.test").build(),
                BaseUserEntity.builder().id("admin-3").email("admin-3@gio.test").build()
            )
        );
    }

    @Test
    void should_audit_and_notify_the_environment_admins_of_each_dropped_declaration() {
        service.notifyDropped(INTEGRATION_ID, List.of(dropped("ms-1"), dropped("ms-2")), AGENT);

        assertThat(auditCrudService.storage())
            .hasSize(2)
            .allSatisfy(audit -> {
                assertThat(audit.getEvent()).isEqualTo("SELF_HOSTED_BROKER_DROPPED");
                assertThat(audit.getReferenceId()).isEqualTo(ENVIRONMENT_ID);
                assertThat(audit.getPatch()).contains(INTEGRATION_ID).contains("accepted");
            });
        assertThat(auditCrudService.storage().get(0).getPatch()).contains("ms-1");
        assertThat(auditCrudService.storage().get(1).getPatch()).contains("ms-2");
        assertThat(notifications.getPortalNotifications()).containsExactly(
            new SelfHostedBrokerDroppedHookContext(INTEGRATION_ID, "ms-1"),
            new SelfHostedBrokerDroppedHookContext(INTEGRATION_ID, "ms-2")
        );
        assertThat(notifications.getPortalRecipients())
            .filteredOn(sent -> sent.context().equals(new SelfHostedBrokerDroppedHookContext(INTEGRATION_ID, "ms-1")))
            .extracting(TriggerNotificationDomainServiceInMemory.PortalNotification::recipient)
            .containsExactlyInAnyOrder(
                Recipient.portalUser("admin-1"),
                Recipient.email("admin-1@gio.test"),
                Recipient.portalUser("admin-2"),
                Recipient.portalUser("admin-4")
            );
    }

    @Test
    void should_still_audit_when_the_environment_has_no_admin() {
        membershipQueryService.reset();

        service.notifyDropped(INTEGRATION_ID, List.of(dropped("ms-1")), AGENT);

        assertThat(auditCrudService.storage()).hasSize(1);
        assertThat(notifications.getPortalRecipients()).isEmpty();
    }

    @Test
    void should_audit_every_drop_when_the_environment_admins_cannot_be_read() {
        var failingRoles = new RoleQueryServiceInMemory() {
            @Override
            public Optional<Role> findByScopeAndName(Role.Scope scope, String name, String organizationId) {
                throw new IllegalStateException("roles unavailable");
            }
        };
        var failing = new SelfHostedDeclarationDropDomainService(
            new AuditDomainService(auditCrudService, userCrudService, new JacksonJsonDiffProcessor()),
            notifications,
            failingRoles,
            membershipQueryService,
            userCrudService
        );

        failing.notifyDropped(INTEGRATION_ID, List.of(dropped("ms-1"), dropped("ms-2")), AGENT);

        assertThat(auditCrudService.storage()).hasSize(2);
        assertThat(notifications.getPortalNotifications()).isEmpty();
    }

    private static Membership envMembership(String userId, String roleId) {
        return Membership.builder()
            .id(userId + "-membership")
            .memberId(userId)
            .memberType(Membership.Type.USER)
            .referenceType(Membership.ReferenceType.ENVIRONMENT)
            .referenceId(ENVIRONMENT_ID)
            .roleId(roleId)
            .build();
    }

    private static SelfHostedDeclaration dropped(String messagingServiceId) {
        return new SelfHostedDeclaration(messagingServiceId, "admin-1", DROPPED_AT.minusSeconds(3600), "accepted", DROPPED_AT);
    }
}
