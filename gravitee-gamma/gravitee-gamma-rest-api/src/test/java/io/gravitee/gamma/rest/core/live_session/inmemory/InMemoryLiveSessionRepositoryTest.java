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

import io.gravitee.gamma.rest.core.live_session.port.LiveSessionRepositoryContractTest;
import io.gravitee.gamma.rest.core.live_session.port.repository.LiveSessionRepository;

class InMemoryLiveSessionRepositoryTest extends LiveSessionRepositoryContractTest {

    private final InMemoryLiveSessionRepository repository = new InMemoryLiveSessionRepository();

    @Override
    protected LiveSessionRepository repository() {
        return repository;
    }

    @Override
    protected void renameInTheStore(String sessionId, String name) {
        var stored = repository
            .sessions()
            .stream()
            .filter(session -> session.id().equals(sessionId))
            .findFirst()
            .orElseThrow();
        repository.delete(sessionId);
        repository.create(stored.toBuilder().name(name).build());
    }
}
