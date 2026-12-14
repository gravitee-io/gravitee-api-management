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

/**
 * Where a call of a live session lies in the traces, and the gateway that served it, read on the call's server span. The
 * start and the duration of that span bound the call's other spans when its trace holds several calls.
 *
 * @param traceId the trace holding the call, shared by the calls a client sent with the same {@code traceparent}
 * @param gateway the gateway that served the call
 * @param startTime when the call's server span starts, {@code null} when the backend's value cannot be read
 * @param durationNanos how long the call's server span lasts, in nanoseconds
 *
 * @author GraviteeSource Team
 */
public record SessionCallLocation(String traceId, Gateway gateway, Instant startTime, long durationNanos) {
    /**
     * The gateway instance that served a call, read on the resource of its server span.
     *
     * @param instanceId the {@code service.instance.id} of the gateway, {@code null} when the span carries none
     * @param hostname the host name of the gateway, {@code null} when the span carries none
     */
    public record Gateway(String instanceId, String hostname) {}
}
