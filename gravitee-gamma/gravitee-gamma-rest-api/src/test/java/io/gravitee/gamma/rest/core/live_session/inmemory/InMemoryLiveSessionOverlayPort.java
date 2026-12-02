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
package io.gravitee.gamma.rest.core.live_session.inmemory;

import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import io.gravitee.gamma.rest.core.live_session.port.service_provider.LiveSessionOverlayPort;
import java.util.ArrayList;
import java.util.List;

public class InMemoryLiveSessionOverlayPort implements LiveSessionOverlayPort {

    private final List<LiveSession> published = new ArrayList<>();
    private RuntimeException failure;
    private final List<LiveSession> withdrawn = new ArrayList<>();
    private RuntimeException withdrawalFailure;

    @Override
    public void publish(LiveSession session, AuditInfo auditInfo) {
        if (failure != null) {
            throw failure;
        }
        published.add(session);
    }

    @Override
    public void withdraw(LiveSession session, AuditInfo auditInfo) {
        if (withdrawalFailure != null) {
            throw withdrawalFailure;
        }
        withdrawn.add(session);
    }

    public List<LiveSession> published() {
        return List.copyOf(published);
    }

    public void failToPublish(RuntimeException failure) {
        this.failure = failure;
    }

    public List<LiveSession> withdrawn() {
        return List.copyOf(withdrawn);
    }

    public void failToWithdraw(RuntimeException failure) {
        withdrawalFailure = failure;
    }

    public void reset() {
        published.clear();
        failure = null;
        withdrawn.clear();
        withdrawalFailure = null;
    }
}
