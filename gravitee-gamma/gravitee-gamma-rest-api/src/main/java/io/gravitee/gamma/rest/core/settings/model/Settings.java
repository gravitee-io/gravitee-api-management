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
package io.gravitee.gamma.rest.core.settings.model;

/** What a member of an organization needs to know to use its features, grouped by domain. */
public record Settings(Otel otel, LiveSessions liveSessions) {
    /** Whether the Management API is configured to read the traces and the logs; not whether the gateways write them. */
    public record Otel(boolean traceStorage, boolean logStorage) {}

    /** @param maxDuration the longest duration of a session, in milliseconds, as a start applies it */
    public record LiveSessions(long maxDuration) {}
}
