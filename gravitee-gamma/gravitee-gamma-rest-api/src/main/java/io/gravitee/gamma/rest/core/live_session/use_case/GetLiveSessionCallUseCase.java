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
package io.gravitee.gamma.rest.core.live_session.use_case;

import io.gravitee.apim.core.UseCase;
import io.gravitee.gamma.rest.core.live_session.domain_service.LiveSessionLookupDomainService;
import io.gravitee.gamma.rest.core.live_session.exception.LiveSessionCallNotFoundException;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import io.gravitee.gamma.rest.core.tracing.TraceScopeFilters;
import io.gravitee.gamma.rest.core.tracing.domain_service.AssembleTraceDetailDomainService;
import io.gravitee.gamma.rest.core.tracing.model.LiveSessionCallLocation;
import io.gravitee.gamma.rest.core.tracing.model.LiveSessionCallScope;
import io.gravitee.gamma.rest.core.tracing.model.Span;
import io.gravitee.gamma.rest.core.tracing.model.TraceDetail;
import io.gravitee.gamma.rest.core.tracing.port.service_provider.OtelLogPort;
import io.gravitee.gamma.rest.core.tracing.port.service_provider.TracingPort;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;

/**
 * Reads one call a live session captured: its server span and the spans under it, with their events and payload logs,
 * and the gateway that served it. A client that sends a {@code traceparent} puts several calls in one trace: the spans
 * of the other calls are left out. The spans are read in the window of the server span and the logs from its start, so
 * that only the calls of the trace that overlap it count against the limits of the searches; when its start cannot be
 * read, the whole trace and all its logs are.
 */
@UseCase
@RequiredArgsConstructor
public class GetLiveSessionCallUseCase {

    private final LiveSessionLookupDomainService liveSessionLookup;
    private final TracingPort tracingPort;
    private final OtelLogPort otelLogPort;
    private final AssembleTraceDetailDomainService assembleTraceDetail;

    public Output execute(Input input) {
        var session = liveSessionLookup.get(input.sessionId(), input.environmentId());
        var location = tracingPort
            .findLiveSessionCall(input.organizationId(), input.environmentId(), scopeOf(session), input.callId())
            .orElseThrow(() -> new LiveSessionCallNotFoundException(input.callId()));
        var spans = callSpans(input, session, location);
        // On the trace id alone: the gateway writes the environment and the API on the resource of the events, where the
        // log search does not look. An event of another call of the trace finds no span to go on, and is left out.
        var logs = otelLogPort.findLogs(input.organizationId(), input.environmentId(), location.traceId(), Map.of(), logsStart(location));
        return new Output(assembleTraceDetail.assemble(location.traceId(), spans, logs, input.callId()), location.gateway());
    }

    // The whole window, as for the list of the calls: the gateways learn of a stop at their next sync.
    private static LiveSessionCallScope scopeOf(LiveSession session) {
        return new LiveSessionCallScope(session.id(), session.apiId(), session.createdAt(), session.expiresAt());
    }

    /**
     * From the millisecond the call starts in, as the window of its spans, and with no end: the reporter can write a payload
     * log once the response is sent.
     */
    private static Instant logsStart(LiveSessionCallLocation location) {
        return location.startTime() == null ? null : location.startTime().truncatedTo(ChronoUnit.MILLIS);
    }

    /** Traces purged since the call was found, or a call past the spans the search reads, answer as an unknown call. */
    private List<Span> callSpans(Input input, LiveSession session, LiveSessionCallLocation location) {
        var traceSpans = tracingPort
            .getTraceSpans(
                input.organizationId(),
                input.environmentId(),
                location.traceId(),
                TraceScopeFilters.forLiveSession(input.environmentId(), session.apiId(), session.id()),
                location.startTime(),
                location.endTime()
            )
            .orElse(List.of());
        var callSpans = subtree(traceSpans, input.callId());
        if (callSpans.isEmpty()) {
            throw new LiveSessionCallNotFoundException(input.callId());
        }
        return callSpans;
    }

    /**
     * The span of the call and the spans under it, sorted by their precise start: the tracing backend sorts on whole
     * milliseconds, and the steps of a call often start in the same one. A span already met is not walked again, so that
     * spans that name each other as parent cannot loop.
     */
    private static List<Span> subtree(List<Span> traceSpans, String rootSpanId) {
        Map<String, List<Span>> childrenByParent = traceSpans
            .stream()
            .filter(span -> span.parentSpanId() != null)
            .collect(Collectors.groupingBy(Span::parentSpanId));
        Deque<Span> toVisit = traceSpans
            .stream()
            .filter(span -> rootSpanId.equals(span.spanId()))
            .collect(Collectors.toCollection(ArrayDeque::new));
        Set<String> visited = new HashSet<>();
        List<Span> subtree = new ArrayList<>();
        while (!toVisit.isEmpty()) {
            Span span = toVisit.pop();
            if (visited.add(span.spanId())) {
                subtree.add(span);
                toVisit.addAll(childrenByParent.getOrDefault(span.spanId(), List.of()));
            }
        }
        subtree.sort(Comparator.comparing(Span::startTime, Comparator.nullsLast(Comparator.naturalOrder())));
        return subtree;
    }

    /** @param callId the span id of the server span of the call */
    public record Input(String organizationId, String environmentId, String sessionId, String callId) {}

    /**
     * @param call the summary is read on the server span of the call, which keeps its parent when the client sent a
     *     {@code traceparent}
     */
    public record Output(TraceDetail call, LiveSessionCallLocation.Gateway gateway) {}
}
