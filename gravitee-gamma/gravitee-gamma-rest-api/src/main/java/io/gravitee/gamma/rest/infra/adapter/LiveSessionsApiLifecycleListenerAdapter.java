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
 * Ends the running live session of a deleted API, then deletes all its sessions. Deleting the rows alone would leave the
 * overlay of a running session published: an API that comes back with the same id, as a Kubernetes or an imported one
 * does, would be traced for a session nobody sees.
 *
 * <p>Only the latest session is ended: a session starts only once the latest one has ended.
 *
 * @author GraviteeSource Team
 */
@RequiredArgsConstructor
public class LiveSessionsApiLifecycleListenerAdapter implements ApiLifecycleListener {

    private final LiveSessionRepository liveSessionRepository;
    private final EndLiveSessionDomainService endLiveSession;

    @Override
    public void onApiDeleted(String apiId, AuditInfo auditInfo) {
        liveSessionRepository.findLatestByApiId(apiId).ifPresent(latest -> endLiveSession.end(latest, auditInfo));
        liveSessionRepository.deleteByApiId(apiId);
    }
}
