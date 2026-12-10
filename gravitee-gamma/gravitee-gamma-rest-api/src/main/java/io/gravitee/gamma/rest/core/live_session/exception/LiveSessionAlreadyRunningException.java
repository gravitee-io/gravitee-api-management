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
package io.gravitee.gamma.rest.core.live_session.exception;

import io.gravitee.apim.core.exception.ConflictDomainException;
import io.gravitee.gamma.rest.core.live_session.model.LiveSessionWithUsers;
import java.time.Instant;
import lombok.Getter;

/**
 * Carries the running session and the instant it was found running at, so that a caller can show it as it was then,
 * without a second request.
 */
@Getter
public class LiveSessionAlreadyRunningException extends ConflictDomainException {

    private final transient LiveSessionWithUsers running;
    private final Instant decidedAt;

    public LiveSessionAlreadyRunningException(LiveSessionWithUsers running, Instant decidedAt) {
        super("A live session is already running on API '" + running.session().apiId() + "'.");
        this.running = running;
        this.decidedAt = decidedAt;
    }
}
