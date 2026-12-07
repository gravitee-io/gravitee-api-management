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
package io.gravitee.gamma.rest.infra.adapter;

import io.gravitee.apim.core.api.service_provider.ApiLifecycleListener;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.gamma.rest.core.live_session.domain_service.EndLiveSessionDomainService;
import io.gravitee.gamma.rest.core.live_session.port.repository.LiveSessionRepository;
import lombok.RequiredArgsConstructor;

/**
 * Ends the running live session of a stopped API, and of a deleted API, whose sessions it then deletes. Withdrawing the
 * overlay is what matters: the gateways keep it while the API is undeployed, so an API that is started again, or comes
 * back with the same id, as a Kubernetes or an imported one does, would be traced for a session nobody sees.
 *
 * <p>Only the latest session is ended: a session starts only once the latest one has ended.
 *
 * <p>Two windows stay open, which only a lock on the start of a session would close. On a deletion, a session started
 * between {@code findLatestByApiId} and {@code deleteByApiId} has its row deleted without its overlay withdrawn: the
 * gateways keep the overlay until the session expires, at most {@code liveSessions.maxDuration}. On a stop, a session
 * started while the API stops may be created after this listener ran: it stays running on the stopped API until it
 * expires or is stopped.
 *
 * @author GraviteeSource Team
 */
@RequiredArgsConstructor
public class LiveSessionsApiLifecycleListenerAdapter implements ApiLifecycleListener {

    private final LiveSessionRepository liveSessionRepository;
    private final EndLiveSessionDomainService endLiveSession;

    @Override
    public void onApiStopped(String apiId, AuditInfo auditInfo) {
        endTheLatestSession(apiId, auditInfo);
    }

    @Override
    public void onApiDeleted(String apiId, AuditInfo auditInfo) {
        endTheLatestSession(apiId, auditInfo);
        liveSessionRepository.deleteByApiId(apiId);
    }

    private void endTheLatestSession(String apiId, AuditInfo auditInfo) {
        liveSessionRepository.findLatestByApiId(apiId).ifPresent(latest -> endLiveSession.end(latest, auditInfo));
    }
}
