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

import io.gravitee.gamma.rest.core.live_session.exception.InvalidLiveSessionCallPositionException;
import io.gravitee.gamma.rest.core.tracing.model.LiveSessionCall;
import io.gravitee.gamma.rest.core.tracing.model.LiveSessionCallAnchor;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.regex.Pattern;

/**
 * One call of a live session in clear text, {@code <startedAt>_<id>}, such as
 * {@code 2026-12-10T10:02:03.417Z_f57242c2a1da3ae1}: the start time as a row writes it, then the id. A client builds it from
 * any row, and the start time tells the tracing backend where the call is, so the call is never looked up first.
 */
public record LiveSessionCallPosition(Instant startedAt, String callId) {
    // neither an ISO-8601 instant nor a span id holds an underscore
    private static final Pattern POSITION = Pattern.compile("(.+)_([0-9a-f]{16})");

    public static LiveSessionCallPosition of(LiveSessionCall call) {
        return new LiveSessionCallPosition(call.startedAt(), call.id());
    }

    /**
     * @param parameter the query parameter the value came in, which the refusals name
     * @throws InvalidLiveSessionCallPositionException when the value is not a position
     */
    public static LiveSessionCallPosition parse(String parameter, String value) {
        var matcher = POSITION.matcher(value);
        if (!matcher.matches()) {
            throw InvalidLiveSessionCallPositionException.unreadable(parameter);
        }
        Instant startedAt;
        try {
            startedAt = Instant.parse(matcher.group(1));
        } catch (DateTimeParseException e) {
            throw InvalidLiveSessionCallPositionException.unreadable(parameter, e);
        }
        return new LiveSessionCallPosition(startedAt, matcher.group(2));
    }

    public boolean names(LiveSessionCall call) {
        return startedAt.equals(call.startedAt()) && callId.equals(call.id());
    }

    /** The page that starts on the call, then goes on to the older calls. */
    public LiveSessionCallAnchor fromHere() {
        return LiveSessionCallAnchor.startingAt(startedAt, callId);
    }

    /** The calls just newer than the call. */
    public LiveSessionCallAnchor beforeHere() {
        return LiveSessionCallAnchor.newerThan(startedAt, callId);
    }

    /** {@link Instant#toString()} writes the start time as the JSON of a row does: ISO-8601, no decimals on a whole second. */
    @Override
    public String toString() {
        return startedAt + "_" + callId;
    }
}
