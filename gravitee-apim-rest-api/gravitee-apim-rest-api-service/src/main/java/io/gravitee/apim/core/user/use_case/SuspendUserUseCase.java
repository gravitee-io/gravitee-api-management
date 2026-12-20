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

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.audit.model.AuditProperties;
import io.gravitee.apim.core.audit.model.OrganizationAuditLogEntity;
import io.gravitee.apim.core.audit.model.event.UserAuditEvent;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.user.crud_service.UserCrudService;
import io.gravitee.apim.core.user.service_provider.UserAccessService;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.rest.api.service.exceptions.UserNotFoundException;
import io.gravitee.rest.api.service.exceptions.UserStateConflictException;
import java.util.Date;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;

/**
 * Cuts a user's access: status and sessions. Halting what the user owns is a separate use case, so that the suspension
 * is committed whatever happens to the resources.
 */
@UseCase
@RequiredArgsConstructor
public class SuspendUserUseCase {

    // Archived and rejected users are refused already; a pending user is rejected, not suspended.
    private static final Set<String> SUSPENDABLE_STATUSES = Set.of("ACTIVE", "SUSPENDED");

    private final UserCrudService userCrudService;
    private final UserAccessService userAccessService;
    private final AuditDomainService auditDomainService;

    public void execute(Input input) {
        var organizationId = input.auditInfo().organizationId();
        if (input.userId().equals(input.auditInfo().actor().userId())) {
            throw new ValidationDomainException("A user cannot suspend themselves");
        }
        var user = userCrudService
            .findBaseUserById(input.userId())
            .filter(found -> organizationId.equals(found.getOrganizationId()))
            .orElseThrow(() -> new UserNotFoundException(input.userId()));
        if (!SUSPENDABLE_STATUSES.contains(user.getStatus())) {
            throw new UserStateConflictException("User " + user.getId() + " is " + user.getStatus() + " and cannot be suspended");
        }

        var now = TimeProvider.now();
        var suspended = userCrudService.updateAccess(user.getId(), "SUSPENDED", Optional.of(Date.from(now.toInstant())));
        userAccessService.invalidate(organizationId, user.getId());

        auditDomainService.createOrganizationAuditLog(
            OrganizationAuditLogEntity.builder()
                .organizationId(organizationId)
                .actor(input.auditInfo().actor())
                .properties(Map.of(AuditProperties.USER, user.getId()))
                .event(UserAuditEvent.USER_SUSPENDED)
                .createdAt(now)
                .oldValue(user)
                .newValue(suspended)
                .build()
        );
    }

    public record Input(String userId, AuditInfo auditInfo) {}
}
