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
package io.gravitee.gamma.rest.core.observability.logs.domain_service;

import io.gravitee.apim.core.DomainService;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.EnvironmentAuditLogEntity;
import io.gravitee.gamma.rest.core.observability.filter.model.FilterCondition;
import io.gravitee.gamma.rest.core.observability.filter.model.StaticFilters;
import io.gravitee.gamma.rest.core.observability.logs.model.ExportPageRead;
import io.gravitee.gamma.rest.core.observability.logs.model.LogsAuditEvent;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;

/**
 * Records a page read by a logs export in the audit trail of its environment: an export spans every API the caller may
 * read, so no single API owns the entry.
 */
@DomainService
@RequiredArgsConstructor
public class LogsExportAuditDomainService {

    /** The same for every text: its length would tell the size of a secret. */
    private static final String REDACTED = "<redacted>";

    private final AuditDomainService auditDomainService;

    /**
     * The text of a {@code PAYLOAD} condition is searched in request and response bodies, so it may be a secret, and the
     * readers of the audit trail need not be allowed to read the logs: the entry keeps its name and operator only.
     */
    public void audit(String organizationId, String environmentId, AuditActor actor, ExportPageRead read, Instant at) {
        auditDomainService.createEnvironmentAuditLog(
            EnvironmentAuditLogEntity.builder()
                .organizationId(organizationId)
                .environmentId(environmentId)
                .actor(actor)
                .event(LogsAuditEvent.LOGS_EXPORT_PAGE_READ)
                .newValue(withPayloadRedacted(read))
                .createdAt(at.atZone(ZoneOffset.UTC))
                .properties(Map.of())
                .build()
        );
    }

    private static ExportPageRead withPayloadRedacted(ExportPageRead read) {
        return read.withFilters(
            read
                .filters()
                .stream()
                .map(condition ->
                    StaticFilters.PAYLOAD.filterName().equals(condition.name())
                        ? new FilterCondition(condition.name(), condition.operator(), List.of(REDACTED))
                        : condition
                )
                .toList()
        );
    }
}
