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
import java.util.regex.Pattern;

/**
 * A position in the list of a live session's calls: the call at {@code startedAt} with span id {@code spanId}, and
 * the direction the next page extends to. The anchor call itself is not part of that page, unless an {@code OLDER}
 * anchor includes it: the page then starts on that call when it is in the scope, otherwise on the closest older call,
 * so the caller checks the first row.
 *
 * @param startedAt the start time of the anchor call, as {@link SessionCall#startedAt()} returned it
 * @param spanId the span id of the anchor call, 16 lowercase hexadecimal characters
 * @param direction {@link Direction#OLDER} for the calls started before the anchor, {@link Direction#NEWER} for the
 *                  calls started after it
 * @param included whether the page starts on the anchor call, when that call is in the scope;
 *                 {@link Direction#OLDER} only
 *
 * @author GraviteeSource Team
 */
public record SessionCallAnchor(Instant startedAt, String spanId, Direction direction, boolean included) {
    /** The search resumes after a span id followed by {@code "0"} and compares span ids as strings: both rely on it. */
    private static final Pattern SPAN_ID_FORMAT = Pattern.compile("[0-9a-f]{16}");

    public SessionCallAnchor {
        Objects.requireNonNull(startedAt, "The start time of a session call anchor is required");
        Objects.requireNonNull(spanId, "The span id of a session call anchor is required");
        Objects.requireNonNull(direction, "The direction of a session call anchor is required");
        if (!SPAN_ID_FORMAT.matcher(spanId).matches()) {
            throw new IllegalArgumentException("The span id of a session call anchor must be 16 lowercase hexadecimal characters");
        }
        if (included && direction == Direction.NEWER) {
            throw new IllegalArgumentException("Only an OLDER anchor can include its call in the page");
        }
    }

    public enum Direction {
        OLDER,
        NEWER,
    }
}
