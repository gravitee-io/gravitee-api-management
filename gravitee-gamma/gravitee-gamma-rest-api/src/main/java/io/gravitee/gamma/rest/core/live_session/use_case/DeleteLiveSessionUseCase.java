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
package io.gravitee.gamma.rest.core.live_session.use_case;

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.ApiAuditLogEntity;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.audit.model.AuditProperties;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.gamma.rest.core.live_session.exception.LiveSessionNotFoundException;
import io.gravitee.gamma.rest.core.live_session.exception.LiveSessionStillRunningException;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import io.gravitee.gamma.rest.core.live_session.model.LiveSessionAuditEvent;
import io.gravitee.gamma.rest.core.live_session.port.repository.LiveSessionRepository;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import lombok.RequiredArgsConstructor;

/**
 * Deletes an ended live session of an environment, stopped or expired, then audits it. A running session is refused: it
 * has to be stopped first.
 * <p>
 * Only the session is deleted. Its event is left to the gateways, which read it alone and see it already withdrawn or
 * expired, until the purge of the generic events removes it; its traces stay in the tracing backend.
 * <p>
 * Two deletes of the same session at the same instant both read it, both succeed and both audit it.
 */
@UseCase
@RequiredArgsConstructor
public class DeleteLiveSessionUseCase {

    private final LiveSessionRepository liveSessionRepository;
    private final AuditDomainService auditDomainService;

    public Output execute(Input input) {
        var auditInfo = input.auditInfo();
        var session = liveSessionRepository
            .findByIdAndEnvironmentId(input.sessionId(), auditInfo.environmentId())
            .orElseThrow(() -> new LiveSessionNotFoundException(input.sessionId()));
        // cut to the millisecond, the precision the stores keep, as the start, the stop and the update of a session
        var now = TimeProvider.instantNow().truncatedTo(ChronoUnit.MILLIS);
        if (session.isRunningAt(now)) {
            throw new LiveSessionStillRunningException(session.id());
        }

        liveSessionRepository.delete(session.id());
        audit(session, now, auditInfo);
        return new Output();
    }

    private void audit(LiveSession deleted, Instant deletedAt, AuditInfo auditInfo) {
        auditDomainService.createApiAuditLog(
            ApiAuditLogEntity.builder()
                .organizationId(auditInfo.organizationId())
                .environmentId(auditInfo.environmentId())
                .apiId(deleted.apiId())
                .actor(auditInfo.actor())
                .event(LiveSessionAuditEvent.LIVE_SESSION_DELETED)
                .oldValue(deleted)
                .createdAt(deletedAt.atZone(ZoneOffset.UTC))
                .properties(Map.of(AuditProperties.LIVE_SESSION, deleted.id()))
                .build()
        );
    }

    public record Input(AuditInfo auditInfo, String sessionId) {}

    public record Output() {}
}
