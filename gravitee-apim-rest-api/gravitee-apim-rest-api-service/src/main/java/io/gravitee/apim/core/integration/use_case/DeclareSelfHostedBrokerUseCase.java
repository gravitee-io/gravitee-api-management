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
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.integration.crud_service.IntegrationCrudService;
import io.gravitee.apim.core.integration.exception.IntegrationNotFoundException;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.apim.core.integration.model.IntegrationAgentState.SelfHostedDeclaration;
import io.gravitee.apim.core.permission.domain_service.PermissionDomainService;
import io.gravitee.common.utils.TimeProvider;
import java.util.Map;
import lombok.Builder;
import lombok.RequiredArgsConstructor;

/**
 * An environment admin declares a messaging service self-hosted, so that certificate-only access is not checked on it while
 * it does not resolve in Solace Cloud. Only a service the agent read with no Solace Cloud service id, or one a successful
 * Solace Cloud read says does not exist, can be declared, and only with a written acceptance of the self-hosted prerequisite.
 */
@RequiredArgsConstructor
@UseCase
public class DeclareSelfHostedBrokerUseCase {

    public static final String PREREQUISITE =
        "A self-hosted broker must have basic authentication disabled on its Message VPN: Gravitee does not check it.";
    static final int MAX_ACCEPTANCE_LENGTH = 2000;
    static final String EXISTS = "EXISTS";
    static final String DOES_NOT_EXIST = "DOES_NOT_EXIST";

    private final IntegrationCrudService integrationCrudService;
    private final PermissionDomainService permissionDomainService;
    private final AuditDomainService auditDomainService;

    public Output execute(Input input) {
        var auditInfo = input.auditInfo();
        integrationCrudService
            .findApiIntegrationById(input.integrationId())
            .filter(found -> found.environmentId().equals(auditInfo.environmentId()))
            .orElseThrow(() -> new IntegrationNotFoundException(input.integrationId()));
        if (!permissionDomainService.isAdmin(auditInfo.organizationId(), auditInfo.environmentId(), auditInfo.actor().userId())) {
            throw new NotAllowedDomainException("Only an environment admin can declare a self-hosted broker");
        }
        var acceptance = input.acceptance() != null ? input.acceptance().strip() : "";
        if (acceptance.isEmpty()) {
            throw new ValidationDomainException("Accept the self-hosted prerequisite in writing: " + PREREQUISITE);
        }
        if (acceptance.length() > MAX_ACCEPTANCE_LENGTH) {
            throw new ValidationDomainException("The acceptance is longer than " + MAX_ACCEPTANCE_LENGTH + " characters");
        }
        var declaration = new SelfHostedDeclaration(
            input.messagingServiceId(),
            auditInfo.actor().userId(),
            TimeProvider.instantNow(),
            acceptance
        );
        integrationCrudService.updateAgentState(input.integrationId(), stored -> {
            checkDeclarable(stored, input.messagingServiceId());
            return stored.withSelfHostedDeclaration(declaration);
        });
        auditDomainService.createEnvironmentAuditLog(
            EnvironmentAuditLogEntity.builder()
                .organizationId(auditInfo.organizationId())
                .environmentId(auditInfo.environmentId())
                .actor(auditInfo.actor())
                .event(SelfHostedBrokerAuditEvent.SELF_HOSTED_BROKER_DECLARED)
                .properties(Map.of())
                .createdAt(TimeProvider.now())
                .newValue(Map.of("integrationId", input.integrationId(), "declaration", declaration))
                .build()
        );
        return new Output(declaration, PREREQUISITE);
    }

    private static void checkDeclarable(IntegrationAgentState state, String messagingServiceId) {
        var broker = state
            .brokerOf(messagingServiceId)
            .orElseThrow(() -> new ValidationDomainException("The agent read no broker with messaging service id " + messagingServiceId));
        if (broker.cloudServiceId() == null || broker.cloudServiceId().isBlank() || DOES_NOT_EXIST.equals(broker.serviceState())) {
            return;
        }
        if (EXISTS.equals(broker.serviceState())) {
            throw new ValidationDomainException(
                "Messaging service " + messagingServiceId + " resolves in Solace Cloud: Gravitee checks its certificate-only access"
            );
        }
        throw new ValidationDomainException(
            "No successful Solace Cloud read of messaging service " +
                messagingServiceId +
                " says it does not exist: declare it once a read does"
        );
    }

    @Builder
    public record Input(String integrationId, String messagingServiceId, String acceptance, AuditInfo auditInfo) {}

    public record Output(SelfHostedDeclaration declaration, String prerequisite) {}
}
