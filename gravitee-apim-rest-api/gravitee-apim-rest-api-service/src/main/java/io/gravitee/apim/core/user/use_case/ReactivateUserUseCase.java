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
import io.gravitee.apim.core.user.crud_service.UserCrudService;
import io.gravitee.apim.core.user.service_provider.PersonalAccessTokenService;
import io.gravitee.apim.core.user.service_provider.UserAccessService;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.rest.api.service.exceptions.UserNotFoundException;
import io.gravitee.rest.api.service.exceptions.UserStateConflictException;
import java.util.Date;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;

@UseCase
@RequiredArgsConstructor
public class ReactivateUserUseCase {

    private final UserCrudService userCrudService;
    private final UserAccessService userAccessService;
    private final PersonalAccessTokenService personalAccessTokenService;
    private final AuditDomainService auditDomainService;

    public void execute(Input input) {
        var organizationId = input.auditInfo().organizationId();
        var user = userCrudService
            .findBaseUserById(input.userId())
            .filter(found -> organizationId.equals(found.getOrganizationId()))
            .orElseThrow(() -> new UserNotFoundException(input.userId()));
        if ("ACTIVE".equals(user.getStatus())) {
            return;
        }
        if (!"SUSPENDED".equals(user.getStatus())) {
            throw new UserStateConflictException("User " + user.getId() + " is " + user.getStatus() + " and cannot be reactivated");
        }

        // The suspension may have failed to delete some tokens, which would work again: the user stays suspended if this fails.
        personalAccessTokenService.revokeAll(user.getId(), input.auditInfo());

        // The cut-off moves to now: no session issued before the reactivation, during the suspension included, comes back.
        var reactivated = userCrudService.updateAccess(user.getId(), "ACTIVE", Optional.of(Date.from(TimeProvider.now().toInstant())));
        userAccessService.invalidate(organizationId, user.getId());

        auditDomainService.createOrganizationAuditLog(
            OrganizationAuditLogEntity.builder()
                .organizationId(organizationId)
                .actor(input.auditInfo().actor())
                .properties(Map.of(AuditProperties.USER, user.getId()))
                .event(UserAuditEvent.USER_REACTIVATED)
                .createdAt(TimeProvider.now())
                .oldValue(user)
                .newValue(reactivated)
                .build()
        );
    }

    public record Input(String userId, AuditInfo auditInfo) {}
}
