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

/**
 * Filter passed to {@link io.gravitee.repository.tracing.api.TracingRepository#searchSessionCalls}.
 *
 * @param scope the calls of the session to list
 * @param anchor where the page starts; {@code null} for the newest calls
 * @param limit the maximum number of calls in the page, from 1 to {@value #MAX_LIMIT}; a caller needing more of the
 *              session reads it page by page
 *
 * @author GraviteeSource Team
 */
public record SessionCallSearchCriteria(SessionCallScope scope, SessionCallAnchor anchor, int limit) {
    public static final int MAX_LIMIT = 1000;

    public SessionCallSearchCriteria {
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new IllegalArgumentException("The limit of a session call search must be between 1 and " + MAX_LIMIT + ", got " + limit);
        }
    }
}
