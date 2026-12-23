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

import io.gravitee.apim.core.DomainService;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.audit.model.EnvironmentAuditLogEntity;
import io.gravitee.apim.core.audit.model.event.SelfHostedBrokerAuditEvent;
import io.gravitee.apim.core.integration.model.IntegrationAgentState.SelfHostedDeclaration;
import io.gravitee.apim.core.membership.model.Membership;
import io.gravitee.apim.core.membership.model.Role;
import io.gravitee.apim.core.membership.query_service.MembershipQueryService;
import io.gravitee.apim.core.membership.query_service.RoleQueryService;
import io.gravitee.apim.core.notification.domain_service.TriggerNotificationDomainService;
import io.gravitee.apim.core.notification.model.Recipient;
import io.gravitee.apim.core.notification.model.hook.portal.SelfHostedBrokerDroppedHookContext;
import io.gravitee.apim.core.user.crud_service.UserCrudService;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.rest.api.model.permissions.SystemRole;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;

/**
 * Tells the environment admins that a status sync dropped self-hosted declarations, and audits each drop. Integration
 * owners are not notified: they read the drop in the integration state.
 */
@CustomLog
@DomainService
@RequiredArgsConstructor
public class SelfHostedDeclarationDropDomainService {

    private final AuditDomainService auditDomainService;
    private final TriggerNotificationDomainService triggerNotificationDomainService;
    private final RoleQueryService roleQueryService;
    private final MembershipQueryService membershipQueryService;
    private final UserCrudService userCrudService;

    public void notifyDropped(String integrationId, List<SelfHostedDeclaration> dropped, AuditInfo auditInfo) {
        if (dropped.isEmpty()) {
            return;
        }
        for (var declaration : dropped) {
            auditDomainService.createEnvironmentAuditLog(
                EnvironmentAuditLogEntity.builder()
                    .organizationId(auditInfo.organizationId())
                    .environmentId(auditInfo.environmentId())
                    .actor(auditInfo.actor())
                    .event(SelfHostedBrokerAuditEvent.SELF_HOSTED_BROKER_DROPPED)
                    .properties(Map.of())
                    .createdAt(TimeProvider.now())
                    .newValue(Map.of("integrationId", integrationId, "declaration", declaration))
                    .build()
            );
        }
        try {
            var recipients = environmentAdmins(auditInfo.organizationId(), auditInfo.environmentId());
            for (var declaration : dropped) {
                triggerNotificationDomainService.triggerPortalNotification(
                    auditInfo.organizationId(),
                    auditInfo.environmentId(),
                    new SelfHostedBrokerDroppedHookContext(integrationId, declaration.messagingServiceId()),
                    recipients
                );
            }
        } catch (RuntimeException e) {
            log.error(
                "Failed to notify the environment admins of the self-hosted declarations dropped on integration {}",
                integrationId,
                e
            );
        }
    }

    private List<Recipient> environmentAdmins(String organizationId, String environmentId) {
        var userIds = roleQueryService
            .findByScopeAndName(Role.Scope.ENVIRONMENT, SystemRole.ADMIN.name(), organizationId)
            .map(role -> membershipQueryService.findByReferenceAndRoleId(Membership.ReferenceType.ENVIRONMENT, environmentId, role.getId()))
            .orElse(List.of())
            .stream()
            .map(Membership::getMemberId)
            .distinct()
            .toList();
        var recipients = new ArrayList<Recipient>();
        for (var user : userCrudService.findBaseUsersByIds(userIds)) {
            recipients.add(Recipient.portalUser(user.getId()));
            if (user.getEmail() != null && !user.getEmail().isBlank()) {
                recipients.add(Recipient.email(user.getEmail()));
            }
        }
        return recipients;
    }
}
