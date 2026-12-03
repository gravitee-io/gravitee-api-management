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
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import io.gravitee.gamma.rest.core.live_session.model.LiveSessionAuditEvent;
import io.gravitee.gamma.rest.core.live_session.port.repository.LiveSessionRepository;
import io.gravitee.gamma.rest.core.live_session.port.service_provider.LiveSessionOverlayPort;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Map;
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
    private final LiveSessionOverlayPort liveSessionOverlay;
    private final AuditDomainService auditDomainService;

    public Output execute(Input input) {
        var auditInfo = input.auditInfo();
        var session = liveSessionRepository
            .findByIdAndEnvironmentId(input.sessionId(), auditInfo.environmentId())
            .orElseThrow(() -> new LiveSessionNotFoundException(input.sessionId()));
        // cut to the millisecond, the precision the stores keep, as the start of a session
        var now = TimeProvider.instantNow().truncatedTo(ChronoUnit.MILLIS);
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
        audit(session, stopped, auditInfo);
        return new Output();
    }

    private void audit(LiveSession before, LiveSession after, AuditInfo auditInfo) {
        auditDomainService.createApiAuditLog(
            ApiAuditLogEntity.builder()
                .organizationId(auditInfo.organizationId())
                .environmentId(auditInfo.environmentId())
                .apiId(after.apiId())
                .actor(auditInfo.actor())
                .event(LiveSessionAuditEvent.LIVE_SESSION_STOPPED)
                .oldValue(before)
                .newValue(after)
                .createdAt(after.stoppedAt().atZone(ZoneOffset.UTC))
                .properties(Map.of(AuditProperties.LIVE_SESSION, after.id()))
                .build()
        );
    }

    public record Input(AuditInfo auditInfo, String sessionId) {}

    public record Output() {}
}
