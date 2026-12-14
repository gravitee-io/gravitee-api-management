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

/**
 * Where a call of a live session lies in the traces, and the gateway that served it, read on the server span of the call.
 * The start and the duration of that span bound the other spans of the call when its trace holds several calls.
 *
 * @param traceId shared by the calls a client sent with the same {@code traceparent}
 * @param startTime null when the traces cannot read it
 */
public record LiveSessionCallLocation(String traceId, Gateway gateway, Instant startTime, long durationNanos) {
    /** When the server span of the call ends, null when its start is unknown. */
    public Instant endTime() {
        return startTime == null ? null : startTime.plusNanos(durationNanos);
    }

    /**
     * The gateway instance that served a call.
     *
     * @param id the {@code service.instance.id} of the gateway, null when the span carries none
     * @param hostname null when the span carries none
     */
    public record Gateway(String id, String hostname) {}
}
