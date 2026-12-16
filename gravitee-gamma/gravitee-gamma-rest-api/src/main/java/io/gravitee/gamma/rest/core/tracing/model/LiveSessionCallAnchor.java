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
package io.gravitee.gamma.rest.core.tracing.model;

import java.time.Instant;
import java.util.Objects;

/**
 * Where a page of calls starts, at one call, toward the older or the newer calls. The call is named by its place in the
 * list, its start time then its id, so that the page does not move when newer calls arrive. The call is left out of the
 * page, unless an {@link Direction#OLDER} anchor includes it: the page then starts on it when it is in the scope,
 * otherwise on the closest older call.
 *
 * @param included {@link Direction#OLDER} only
 */
public record LiveSessionCallAnchor(Instant startedAt, String callId, Direction direction, boolean included) {
    public LiveSessionCallAnchor {
        Objects.requireNonNull(startedAt, "The start time of a live session call anchor is required");
        Objects.requireNonNull(callId, "The call id of a live session call anchor is required");
        Objects.requireNonNull(direction, "The direction of a live session call anchor is required");
        if (included && direction == Direction.NEWER) {
            throw new IllegalArgumentException("Only an OLDER anchor can include its call in the page");
        }
    }

    public enum Direction {
        OLDER,
        NEWER,
    }

    /** The page that starts on the call, then goes on to the older calls. */
    public static LiveSessionCallAnchor startingAt(Instant startedAt, String callId) {
        return new LiveSessionCallAnchor(startedAt, callId, Direction.OLDER, true);
    }

    /** The calls just newer than the call, the call left out. */
    public static LiveSessionCallAnchor newerThan(Instant startedAt, String callId) {
        return new LiveSessionCallAnchor(startedAt, callId, Direction.NEWER, false);
    }
}
