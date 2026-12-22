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
import io.gravitee.apim.core.user.domain_service.halt.HaltUserResourcesDomainService;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.rest.api.service.exceptions.UserNotFoundException;
import io.gravitee.rest.api.service.exceptions.UserStateConflictException;
import java.util.Map;
import lombok.RequiredArgsConstructor;

/**
 * Stops what a suspended user owns from serving traffic. Run after {@link SuspendUserUseCase}, in its own transaction, and
 * again to retry what could not be halted.
 */
@UseCase
@RequiredArgsConstructor
public class HaltUserResourcesUseCase {

    private final UserCrudService userCrudService;
    private final AuditDomainService auditDomainService;
    private final HaltUserResourcesDomainService haltUserResourcesDomainService;

    public Output execute(Input input) {
        var organizationId = input.auditInfo().organizationId();
        var user = userCrudService
            .findBaseUserById(input.userId())
            .filter(found -> organizationId.equals(found.getOrganizationId()))
            .orElseThrow(() -> new UserNotFoundException(input.userId()));
        if (!"SUSPENDED".equals(user.getStatus())) {
            throw new UserStateConflictException("User " + user.getId() + " is " + user.getStatus() + ": only a suspended user is halted");
        }

        var halted = haltUserResourcesDomainService.halt(user.getId(), input.auditInfo());
        // Reactivation resumes none of it: the audit keeps the list to work from, failures included.
        auditDomainService.createOrganizationAuditLog(
            OrganizationAuditLogEntity.builder()
                .organizationId(organizationId)
                .actor(input.auditInfo().actor())
                .properties(Map.of(AuditProperties.USER, user.getId()))
                .event(UserAuditEvent.USER_RESOURCES_HALTED)
                .createdAt(TimeProvider.now())
                .newValue(halted)
                .build()
        );
        return new Output(halted);
    }

    public record Input(String userId, AuditInfo auditInfo) {}

    public record Output(HaltUserResourcesDomainService.Result haltedResources) {}
}
