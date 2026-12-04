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
import io.gravitee.gamma.rest.core.live_session.domain_service.LiveSessionUsersDomainService;
import io.gravitee.gamma.rest.core.live_session.domain_service.ValidateLiveSessionDomainService;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import io.gravitee.gamma.rest.core.live_session.model.LiveSessionAuditEvent;
import io.gravitee.gamma.rest.core.live_session.model.LiveSessionWithUsers;
import io.gravitee.gamma.rest.core.live_session.model.UpdateLiveSessionCommand;
import io.gravitee.gamma.rest.core.live_session.port.repository.LiveSessionRepository;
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
    private final LiveSessionLookupDomainService liveSessionLookup;
    private final ValidateLiveSessionDomainService validateLiveSession;
    private final LiveSessionUsersDomainService liveSessionUsers;
    private final LiveSessionAuditDomainService liveSessionAudit;

    public Output execute(Input input) {
        var auditInfo = input.auditInfo();
        var session = liveSessionLookup.get(input.sessionId(), auditInfo.environmentId());
        var name = validateLiveSession.validateNewName(input.command().name());
        if (name.equals(session.name())) {
            return new Output(liveSessionUsers.withUsers(session));
        }

        var now = LiveSession.now();
        var saved = liveSessionRepository.updateName(session.id(), name);
        // the session read with its new name: a stop saved meanwhile is recorded by its own audit
        var renamed = session.toBuilder().name(name).build();
        liveSessionAudit.audit(auditInfo, LiveSessionAuditEvent.LIVE_SESSION_UPDATED, session, renamed, now);
        return new Output(liveSessionUsers.withUsers(saved));
    }

    public record Input(AuditInfo auditInfo, String sessionId, UpdateLiveSessionCommand command) {}

    public record Output(LiveSessionWithUsers session) {}
}
