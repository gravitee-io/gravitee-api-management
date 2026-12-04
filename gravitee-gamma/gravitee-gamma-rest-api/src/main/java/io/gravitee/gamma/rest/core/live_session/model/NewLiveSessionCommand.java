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
package io.gravitee.gamma.rest.core.live_session.model;

import java.util.List;

/**
 * A session to start.
 *
 * @param name optional
 * @param duration in milliseconds
 * @param filters optional: without them, the session captures every call
 */
public record NewLiveSessionCommand(String id, String apiId, String name, Long duration, Boolean includeBodies, Filters filters) {
    /** The filters as they are asked for, so that each value can be checked: a list may be null, or hold a null. */
    public record Filters(List<String> methods, List<String> paths, List<Integer> statuses) {}
}
