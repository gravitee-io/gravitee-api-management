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
import io.gravitee.gamma.rest.core.live_session.domain_service.LiveSessionUsersDomainService;
import io.gravitee.gamma.rest.core.live_session.domain_service.ValidateLiveSessionDomainService;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import io.gravitee.gamma.rest.core.live_session.model.LiveSessionAuditEvent;
import io.gravitee.gamma.rest.core.live_session.model.LiveSessionWithUsers;
import io.gravitee.gamma.rest.core.live_session.model.NewLiveSessionCommand;
import io.gravitee.gamma.rest.core.live_session.port.repository.LiveSessionRepository;
import io.gravitee.gamma.rest.core.live_session.port.service_provider.LiveSessionOverlayPort;
import lombok.RequiredArgsConstructor;

/**
 * Starts a live session on an API: stores it, publishes it to the gateways and audits it, in that order. Published
 * first, a session the store then refuses would leave the gateways tracing without a session.
 */
@UseCase
@RequiredArgsConstructor
public class StartLiveSessionUseCase {

    private final ValidateLiveSessionDomainService validateLiveSession;
    private final LiveSessionUsersDomainService liveSessionUsers;
    private final LiveSessionRepository liveSessionRepository;
    private final LiveSessionOverlayPort liveSessionOverlay;
    private final LiveSessionAuditDomainService liveSessionAudit;

    public Output execute(Input input) {
        var auditInfo = input.auditInfo();
        var environmentId = auditInfo.environmentId();
        var now = LiveSession.now();
        var deploymentId = validateLiveSession.validateStart(input.command(), environmentId, now);

        // the users of the answer are read before the writes: failing after them, that read would hide a session that runs
        var started = liveSessionUsers.withUsers(
            LiveSession.start(input.command(), environmentId, auditInfo.actor().userId(), now, deploymentId)
        );
        var session = liveSessionRepository.create(started.session());
        publish(session, auditInfo);
        liveSessionAudit.audit(auditInfo, LiveSessionAuditEvent.LIVE_SESSION_CREATED, null, session, session.createdAt());
        return new Output(started.withSession(session));
    }

    /**
     * A session the gateways do not know is deleted: it would look running, and refuse every retry, for its whole
     * duration. The transaction is not enough, as {@link UseCase} commits on some failures and MongoDB has none.
     */
    private void publish(LiveSession session, AuditInfo auditInfo) {
        try {
            liveSessionOverlay.publish(session, auditInfo);
        } catch (RuntimeException failure) {
            discard(session, failure);
            throw failure;
        }
    }

    private void discard(LiveSession session, RuntimeException publicationFailure) {
        try {
            liveSessionRepository.delete(session.id());
        } catch (RuntimeException deletionFailure) {
            publicationFailure.addSuppressed(deletionFailure);
        }
    }

    public record Input(AuditInfo auditInfo, NewLiveSessionCommand command) {}

    public record Output(LiveSessionWithUsers session) {}
}
