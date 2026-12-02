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
import io.gravitee.gamma.rest.core.live_session.domain_service.LiveSessionUsersDomainService;
import io.gravitee.gamma.rest.core.live_session.domain_service.ValidateLiveSessionDomainService;
import io.gravitee.gamma.rest.core.live_session.exception.LiveSessionNotFoundException;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import io.gravitee.gamma.rest.core.live_session.model.LiveSessionAuditEvent;
import io.gravitee.gamma.rest.core.live_session.model.LiveSessionWithUsers;
import io.gravitee.gamma.rest.core.live_session.model.UpdateLiveSessionCommand;
import io.gravitee.gamma.rest.core.live_session.port.repository.LiveSessionRepository;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import lombok.RequiredArgsConstructor;

/**
 * Renames a live session of an environment, running or ended. Only the name is stored, then audited; the gateways never
 * read it, so they are not told. A name that is already the name of the session once normalized writes nothing.
 * <p>
 * The rename cannot undo a stop: it writes the name alone.
 */
@UseCase
@RequiredArgsConstructor
public class UpdateLiveSessionUseCase {

    private final LiveSessionRepository liveSessionRepository;
    private final ValidateLiveSessionDomainService validateLiveSession;
    private final LiveSessionUsersDomainService liveSessionUsers;
    private final AuditDomainService auditDomainService;

    public Output execute(Input input) {
        var auditInfo = input.auditInfo();
        var session = liveSessionRepository
            .findByIdAndEnvironmentId(input.sessionId(), auditInfo.environmentId())
            .orElseThrow(() -> new LiveSessionNotFoundException(input.sessionId()));
        var name = validateLiveSession.validateNewName(input.command().name());
        if (name.equals(session.name())) {
            return new Output(liveSessionUsers.withUsers(session));
        }

        // cut to the millisecond, the precision the stores keep, as the start and the stop of a session
        var now = TimeProvider.instantNow().truncatedTo(ChronoUnit.MILLIS);
        var saved = liveSessionRepository.updateName(session.id(), name);
        audit(session, session.toBuilder().name(name).build(), now, auditInfo);
        return new Output(liveSessionUsers.withUsers(saved));
    }

    /** The new value is the session read with its new name: a stop saved meanwhile is recorded by its own audit. */
    private void audit(LiveSession before, LiveSession after, Instant renamedAt, AuditInfo auditInfo) {
        auditDomainService.createApiAuditLog(
            ApiAuditLogEntity.builder()
                .organizationId(auditInfo.organizationId())
                .environmentId(auditInfo.environmentId())
                .apiId(after.apiId())
                .actor(auditInfo.actor())
                .event(LiveSessionAuditEvent.LIVE_SESSION_UPDATED)
                .oldValue(before)
                .newValue(after)
                .createdAt(renamedAt.atZone(ZoneOffset.UTC))
                .properties(Map.of(AuditProperties.LIVE_SESSION, after.id()))
                .build()
        );
    }

    public record Input(AuditInfo auditInfo, String sessionId, UpdateLiveSessionCommand command) {}

    public record Output(LiveSessionWithUsers session) {}
}
