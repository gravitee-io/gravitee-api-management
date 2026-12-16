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
package io.gravitee.repository.tracing.model;

import java.time.Instant;
import java.util.Objects;

/**
 * The calls a live session captured: the server spans carrying the session id, of the session's API and environment,
 * started within the window, both ends included.
 *
 * @author GraviteeSource Team
 */
public record SessionCallScope(String sessionId, String apiId, String environmentId, Instant from, Instant to) {
    public SessionCallScope {
        Objects.requireNonNull(sessionId, "The session id of a session call scope is required");
        Objects.requireNonNull(apiId, "The API id of a session call scope is required");
        Objects.requireNonNull(environmentId, "The environment id of a session call scope is required");
        Objects.requireNonNull(from, "The start of a session call scope is required");
        Objects.requireNonNull(to, "The end of a session call scope is required");
    }
}
