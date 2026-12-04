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
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import io.gravitee.gamma.rest.core.live_session.model.LiveSessionAuditEvent;
import io.gravitee.gamma.rest.core.live_session.port.repository.LiveSessionRepository;
import io.gravitee.gamma.rest.core.live_session.port.service_provider.LiveSessionOverlayPort;
import lombok.RequiredArgsConstructor;

/**
 * Stops a running live session of an environment: withdraws it from the gateways, stores its stop and audits it, in that
 * order. Until the stop is stored the session reads as running, so a second stop does it all again; stored first, a stop
 * the gateways never got would leave them tracing until the session expires, with no retry left.
 * <p>
 * A session already stopped or expired is left as it is, and so is a stop another request stores between this read and
 * this write: the first stop stored is kept, with its own audit only.
 */
@UseCase
@RequiredArgsConstructor
public class StopLiveSessionUseCase {

    private final LiveSessionRepository liveSessionRepository;
    private final LiveSessionLookupDomainService liveSessionLookup;
    private final LiveSessionOverlayPort liveSessionOverlay;
    private final LiveSessionAuditDomainService liveSessionAudit;

    public Output execute(Input input) {
        var auditInfo = input.auditInfo();
        var session = liveSessionLookup.get(input.sessionId(), auditInfo.environmentId());
        var now = LiveSession.now();
        if (!session.isRunningAt(now)) {
            return new Output();
        }

        var stoppedBy = auditInfo.actor().userId();
        var stopped = session.toBuilder().stoppedAt(now).stoppedBy(stoppedBy).build();
        liveSessionOverlay.withdraw(stopped, auditInfo);
        if (!liveSessionRepository.stop(session.id(), now, stoppedBy)) {
            return new Output();
        }
        // the stopped copy, not the row read again: a change stored by another request since the read is not the stop's
        liveSessionAudit.audit(auditInfo, LiveSessionAuditEvent.LIVE_SESSION_STOPPED, session, stopped, stopped.stoppedAt());
        return new Output();
    }

    public record Input(AuditInfo auditInfo, String sessionId) {}

    public record Output() {}
}
