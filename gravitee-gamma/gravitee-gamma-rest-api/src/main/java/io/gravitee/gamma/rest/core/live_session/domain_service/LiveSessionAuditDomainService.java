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
package io.gravitee.gamma.rest.core.live_session.domain_service;

import io.gravitee.apim.core.DomainService;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.ApiAuditLogEntity;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.audit.model.AuditProperties;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import io.gravitee.gamma.rest.core.live_session.model.LiveSessionAuditEvent;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import lombok.RequiredArgsConstructor;

/** Records a change of a live session in the audit trail of its API. */
@DomainService
@RequiredArgsConstructor
public class LiveSessionAuditDomainService {

    private final AuditDomainService auditDomainService;

    /**
     * @param oldValue null when the session is created
     * @param newValue null when the session is deleted
     */
    public void audit(AuditInfo auditInfo, LiveSessionAuditEvent event, LiveSession oldValue, LiveSession newValue, Instant at) {
        var session = newValue != null ? newValue : oldValue;
        auditDomainService.createApiAuditLog(
            ApiAuditLogEntity.builder()
                .organizationId(auditInfo.organizationId())
                .environmentId(auditInfo.environmentId())
                .apiId(session.apiId())
                .actor(auditInfo.actor())
                .event(event)
                .oldValue(oldValue)
                .newValue(newValue)
                .createdAt(at.atZone(ZoneOffset.UTC))
                .properties(Map.of(AuditProperties.LIVE_SESSION, session.id()))
                .build()
        );
    }
}
