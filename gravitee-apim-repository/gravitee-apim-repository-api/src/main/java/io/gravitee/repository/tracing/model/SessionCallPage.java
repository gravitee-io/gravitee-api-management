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

import java.util.List;

/**
 * A page of a live session's calls, newest first.
 *
 * @param calls the calls of the page, newest first, at most the limit of the search
 * @param total the number of calls in the session's scope, whatever the anchor of the page
 * @param hasNewer whether calls newer than the anchor call exist, the anchor call itself not counted; computed for an
 *                 included anchor only, {@code false} for any other search
 *
 * @author GraviteeSource Team
 */
public record SessionCallPage(List<SessionCall> calls, long total, boolean hasNewer) {
    public static SessionCallPage empty() {
        return new SessionCallPage(List.of(), 0L, false);
    }
}
