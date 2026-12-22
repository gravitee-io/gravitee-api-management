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
package io.gravitee.apim.core.integration.use_case;

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.audit.model.EnvironmentAuditLogEntity;
import io.gravitee.apim.core.audit.model.event.SelfHostedBrokerAuditEvent;
import io.gravitee.apim.core.exception.NotAllowedDomainException;
import io.gravitee.apim.core.exception.NotFoundDomainException;
import io.gravitee.apim.core.integration.crud_service.IntegrationCrudService;
import io.gravitee.apim.core.integration.exception.IntegrationNotFoundException;
import io.gravitee.apim.core.integration.model.IntegrationAgentState.SelfHostedDeclaration;
import io.gravitee.apim.core.permission.domain_service.PermissionDomainService;
import io.gravitee.common.utils.TimeProvider;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import lombok.Builder;
import lombok.RequiredArgsConstructor;

/** An environment admin withdraws a self-hosted declaration: certificate-only access is checked on the broker again. */
@RequiredArgsConstructor
@UseCase
public class WithdrawSelfHostedBrokerUseCase {

    private final IntegrationCrudService integrationCrudService;
    private final PermissionDomainService permissionDomainService;
    private final AuditDomainService auditDomainService;

    public void execute(Input input) {
        var auditInfo = input.auditInfo();
        integrationCrudService
            .findApiIntegrationById(input.integrationId())
            .filter(found -> found.environmentId().equals(auditInfo.environmentId()))
            .orElseThrow(() -> new IntegrationNotFoundException(input.integrationId()));
        if (!permissionDomainService.isAdmin(auditInfo.organizationId(), auditInfo.environmentId(), auditInfo.actor().userId())) {
            throw new NotAllowedDomainException("Only an environment admin can withdraw a self-hosted declaration");
        }
        var withdrawn = new AtomicReference<SelfHostedDeclaration>();
        integrationCrudService.updateAgentState(input.integrationId(), stored -> {
            withdrawn.set(
                stored
                    .selfHostedDeclaration(input.messagingServiceId())
                    .orElseThrow(() ->
                        new NotFoundDomainException("No self-hosted declaration of this messaging service", input.messagingServiceId())
                    )
            );
            return stored.withoutSelfHostedDeclaration(input.messagingServiceId());
        });
        auditDomainService.createEnvironmentAuditLog(
            EnvironmentAuditLogEntity.builder()
                .organizationId(auditInfo.organizationId())
                .environmentId(auditInfo.environmentId())
                .actor(auditInfo.actor())
                .event(SelfHostedBrokerAuditEvent.SELF_HOSTED_BROKER_WITHDRAWN)
                .properties(Map.of())
                .createdAt(TimeProvider.now())
                .newValue(Map.of("integrationId", input.integrationId(), "withdrawnDeclaration", withdrawn.get()))
                .build()
        );
    }

    @Builder
    public record Input(String integrationId, String messagingServiceId, AuditInfo auditInfo) {}
}
