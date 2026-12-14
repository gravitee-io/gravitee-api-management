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
package io.gravitee.gamma.rest.core.tracing.port.service_provider;

import io.gravitee.common.data.domain.Page;
import io.gravitee.gamma.rest.core.tracing.model.LiveSessionCallAnchor;
import io.gravitee.gamma.rest.core.tracing.model.LiveSessionCallLocation;
import io.gravitee.gamma.rest.core.tracing.model.LiveSessionCallPage;
import io.gravitee.gamma.rest.core.tracing.model.LiveSessionCallScope;
import io.gravitee.gamma.rest.core.tracing.model.Span;
import io.gravitee.gamma.rest.core.tracing.model.Trace;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Core-side port for reading traces. The infra adapter delegates to the platform-level
 * {@code TracingRepository} SPI but exposes a blocking, framework-free signature so use cases can stay
 * unaware of RxJava / repository internals.
 *
 * @author GraviteeSource Team
 */
public interface TracingPort {
    /**
     * Lists traces matching the criteria, ordered by start time descending, paginated.
     * {@code resourceAttributeFilters} is the scope envelope ({@code gravitee.module},
     * {@code gravitee.env.id}, …) — the impl emits each entry as a resource-attribute filter against
     * the tracing backend so traces from another env / module are excluded server-side.
     */
    Page<Trace> searchTraces(
        String orgId,
        String envId,
        Map<String, String> resourceAttributeFilters,
        Map<String, String> attributeFilters,
        Instant start,
        Instant end,
        int page,
        int perPage
    );

    /**
     * Returns the spans for a single trace, or {@link Optional#empty()} if the trace doesn't exist (or the
     * resource scope rejected it). Span events / payload logs are NOT fetched here — they live behind
     * {@link OtelLogPort#findLogs} and the use case stitches them on the spans.
     */
    Optional<List<Span>> getTraceSpans(String orgId, String envId, String traceId, Map<String, String> resourceAttributeFilters);

    /**
     * Returns the spans of a trace that start in a window, such as the spans of one call of a trace that holds several, or
     * {@link Optional#empty()} when none matches. The window covers whole milliseconds, rounded outward; a null bound
     * leaves it open on that side.
     */
    Optional<List<Span>> getTraceSpans(
        String orgId,
        String envId,
        String traceId,
        Map<String, String> resourceAttributeFilters,
        Instant from,
        Instant to
    );

    /**
     * Lists the calls a live session captured in {@code scope}, one per server span, newest first then by id descending.
     * Without an anchor the page holds the newest calls; with one, the {@code limit} calls closest to it, beyond it in
     * its direction, still newest first. An included anchor starts the page on its call when that call is in the scope,
     * otherwise on the closest older call: the caller checks the first row.
     *
     * @param anchor null for the newest calls
     * @param limit from 1 to 1000
     */
    LiveSessionCallPage searchLiveSessionCalls(
        String orgId,
        String envId,
        LiveSessionCallScope scope,
        LiveSessionCallAnchor anchor,
        int limit
    );

    /**
     * Finds a call a live session captured by the span id of its server span: the trace that holds it, the gateway that
     * served it, and the start and the duration of its server span. Empty when no server span with this id is in
     * {@code scope}.
     */
    Optional<LiveSessionCallLocation> findLiveSessionCall(String orgId, String envId, LiveSessionCallScope scope, String callId);
}
