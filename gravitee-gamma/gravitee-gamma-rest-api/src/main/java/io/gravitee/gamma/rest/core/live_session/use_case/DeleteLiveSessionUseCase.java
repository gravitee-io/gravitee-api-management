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
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.gamma.rest.core.live_session.domain_service.LiveSessionAuditDomainService;
import io.gravitee.gamma.rest.core.live_session.domain_service.LiveSessionLookupDomainService;
import io.gravitee.gamma.rest.core.live_session.exception.LiveSessionStillRunningException;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import io.gravitee.gamma.rest.core.live_session.model.LiveSessionAuditEvent;
import io.gravitee.gamma.rest.core.live_session.port.repository.LiveSessionRepository;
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
    private final LiveSessionLookupDomainService liveSessionLookup;
    private final LiveSessionAuditDomainService liveSessionAudit;

    public Output execute(Input input) {
        var auditInfo = input.auditInfo();
        var session = liveSessionLookup.get(input.sessionId(), auditInfo.environmentId());
        var now = LiveSession.now();
        if (session.isRunningAt(now)) {
            throw new LiveSessionStillRunningException(session.id());
        }

        liveSessionRepository.delete(session.id());
        liveSessionAudit.audit(auditInfo, LiveSessionAuditEvent.LIVE_SESSION_DELETED, session, null, now);
        return new Output();
    }

    public record Input(AuditInfo auditInfo, String sessionId) {}

    public record Output() {}
}
