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
package io.gravitee.gamma.module.platform.core.am.use_case.connection;

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.OrganizationAuditLogEntity;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.plugin.gamma.api.identity.AmConnection;
import io.gravitee.apim.plugin.gamma.api.identity.AmConnectionRepository;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.gamma.module.platform.core.am.domain_service.AmConnectionViewDomainService;
import io.gravitee.gamma.module.platform.core.am.model.AmConnectionAuditEvent;
import io.gravitee.gamma.module.platform.core.am.model.AmConnectionAuditValue;
import java.util.Map;
import lombok.RequiredArgsConstructor;

@UseCase
@RequiredArgsConstructor
public class SaveAmConnectionUseCase {

    private final AmConnectionRepository amConnectionRepository;
    private final AmConnectionViewDomainService amConnectionViewDomainService;
    private final AuditDomainService auditDomainService;

    public record Input(
        String orgId,
        String baseUrl,
        String serviceAccountAccessToken,
        String amOrganizationId,
        String environmentId,
        String defaultDomainId,
        String defaultDomainHrid,
        String gatewayUrl,
        AuditActor actor
    ) {}

    public record Output(
        String baseUrl,
        boolean hasAccessToken,
        String amOrganizationId,
        String environmentId,
        String defaultDomainId,
        String defaultDomainHrid,
        String gatewayUrl
    ) {}

    public Output execute(Input input) {
        // The DTO checks the base URL format only, because _test accepts a request without one.
        if (input.baseUrl() == null || input.baseUrl().isBlank()) {
            throw new ValidationDomainException("AM base URL is required");
        }
        if (input.amOrganizationId() == null || input.amOrganizationId().isBlank()) {
            throw new ValidationDomainException("AM organization is required");
        }
        // Store the trimmed org so the persisted value matches what TestAmConnectionUseCase verifies.
        var amOrganizationId = input.amOrganizationId().trim();
        var before = amConnectionViewDomainService.forOrg(input.orgId());
        amConnectionRepository.save(
            input.orgId(),
            new AmConnection(
                input.baseUrl(),
                input.serviceAccountAccessToken(),
                amOrganizationId,
                input.environmentId(),
                input.defaultDomainId(),
                input.defaultDomainHrid(),
                input.gatewayUrl()
            )
        );
        var view = amConnectionViewDomainService.forOrg(input.orgId());
        var token = input.serviceAccountAccessToken();
        boolean tokenChanged = token != null && (!token.isBlank() || before.hasAccessToken());
        auditDomainService.createOrganizationAuditLog(
            OrganizationAuditLogEntity.builder()
                .organizationId(input.orgId())
                .actor(input.actor())
                .event(AmConnectionAuditEvent.AM_CONNECTION_UPDATED)
                .properties(Map.of())
                .createdAt(TimeProvider.now())
                // No flag on the old side, so the diff always records the new tokenChanged value.
                .oldValue(new AmConnectionAuditValue(before, null))
                .newValue(new AmConnectionAuditValue(view, tokenChanged))
                .build()
        );
        return new Output(
            view.baseUrl(),
            view.hasAccessToken(),
            view.amOrganizationId(),
            view.environmentId(),
            view.defaultDomainId(),
            view.defaultDomainHrid(),
            view.gatewayUrl()
        );
    }
}
