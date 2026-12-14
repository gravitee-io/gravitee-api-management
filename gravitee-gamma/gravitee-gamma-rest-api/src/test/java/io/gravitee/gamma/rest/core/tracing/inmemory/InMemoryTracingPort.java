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
package io.gravitee.gamma.rest.core.tracing.inmemory;

import io.gravitee.common.data.domain.Page;
import io.gravitee.gamma.rest.core.tracing.TraceScopeFilters;
import io.gravitee.gamma.rest.core.tracing.model.LiveSessionCall;
import io.gravitee.gamma.rest.core.tracing.model.LiveSessionCallAnchor;
import io.gravitee.gamma.rest.core.tracing.model.LiveSessionCallLocation;
import io.gravitee.gamma.rest.core.tracing.model.LiveSessionCallPage;
import io.gravitee.gamma.rest.core.tracing.model.LiveSessionCallScope;
import io.gravitee.gamma.rest.core.tracing.model.Span;
import io.gravitee.gamma.rest.core.tracing.model.SpanKind;
import io.gravitee.gamma.rest.core.tracing.model.Trace;
import io.gravitee.gamma.rest.core.tracing.port.service_provider.TracingPort;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import lombok.Getter;

/**
 * In-memory {@link TracingPort} for domain tests. Seed with {@link #givenTrace(String, String, Map, Trace, List)}
 * or {@link #givenSpans} — the seeded traces are filtered on org / env / resource-attribute scope just like the real
 * adapter would scope ES queries, so the use case's filter envelope is exercised end-to-end rather than mocked. The
 * summaries of the traces answer {@link #searchTraces}; their spans, like the ones given with {@link #givenSpans}, all
 * go to one store, which {@link #getTraceSpans} and {@link #findLiveSessionCall} read.
 * Captured invocation args are exposed as getters so tests can assert plumbing (default lookback,
 * pagination) without a separate mock framework.
 */
public class InMemoryTracingPort implements TracingPort {

    private static final Comparator<LiveSessionCall> NEWEST_FIRST = Comparator.comparing(LiveSessionCall::startedAt)
        .thenComparing(LiveSessionCall::id)
        .reversed();

    private final List<TraceFixture> traces = new ArrayList<>();
    private final List<SessionCallFixture> sessionCalls = new ArrayList<>();
    private final List<StoredSpan> storedSpans = new ArrayList<>();

    @Getter
    private Map<String, String> lastResourceAttributeFilters;

    @Getter
    private Map<String, String> lastAttributeFilters;

    @Getter
    private Instant lastStart;

    @Getter
    private Instant lastEnd;

    @Getter
    private Integer lastPage;

    @Getter
    private Integer lastPerPage;

    public record TraceFixture(String orgId, String envId, Map<String, String> scope, Trace trace) {
        boolean matches(String orgId, String envId, Map<String, String> resourceAttributeFilters) {
            return (
                Objects.equals(this.orgId, orgId) &&
                Objects.equals(this.envId, envId) &&
                resourceAttributeFilters
                    .entrySet()
                    .stream()
                    .allMatch(e -> Objects.equals(scope.get(e.getKey()), e.getValue()))
            );
        }
    }

    /**
     * A call a live session captured: its server span carries the id of the session and the one of its API, and is read
     * in the traces of its organization and environment, as the seeded traces are.
     */
    public record SessionCallFixture(String orgId, String envId, String sessionId, String apiId, LiveSessionCall call) {
        boolean matches(String orgId, String envId, LiveSessionCallScope scope) {
            return (
                Objects.equals(this.orgId, orgId) &&
                Objects.equals(this.envId, envId) &&
                sessionId.equals(scope.sessionId()) &&
                apiId.equals(scope.apiId()) &&
                scope.includes(call.startedAt())
            );
        }
    }

    /**
     * A span as the traces store it: with its trace, and the resource of the tracer that recorded it, which each span
     * carries in its own document.
     */
    public record StoredSpan(String orgId, String envId, String traceId, Map<String, String> resource, Span span) {
        boolean matches(String orgId, String envId, Map<String, String> resourceAttributeFilters) {
            return (
                Objects.equals(this.orgId, orgId) &&
                Objects.equals(this.envId, envId) &&
                resourceAttributeFilters
                    .entrySet()
                    .stream()
                    .allMatch(e -> Objects.equals(resource.get(e.getKey()), e.getValue()))
            );
        }

        /** A span without start stands for one whose start the traces cannot read: Elasticsearch scopes it on its own reading. */
        boolean isServerSpanOf(String envId, LiveSessionCallScope scope, String spanId) {
            return (
                span.kind() == SpanKind.SERVER &&
                span.spanId().equals(spanId) &&
                scope.sessionId().equals(resource.get(TraceScopeFilters.LIVE_SESSION_ID_KEY)) &&
                scope.apiId().equals(resource.get(TraceScopeFilters.API_ID_KEY)) &&
                envId.equals(resource.get(TraceScopeFilters.ENV_ID_KEY)) &&
                (span.startTime() == null || scope.includes(span.startTime()))
            );
        }
    }

    /** A trace for the search, and its spans, which carry the scope of the trace as their resource. */
    public void givenTrace(String orgId, String envId, Map<String, String> scope, Trace trace, List<Span> spans) {
        traces.add(new TraceFixture(orgId, envId, scope, trace));
        if (spans != null) {
            givenSpans(orgId, envId, trace.traceId(), scope, spans);
        }
    }

    public void givenLiveSessionCall(String orgId, String envId, String sessionId, String apiId, LiveSessionCall call) {
        sessionCalls.add(new SessionCallFixture(orgId, envId, sessionId, apiId, call));
    }

    /**
     * Spans of a trace that one tracer recorded: {@link #getTraceSpans} filters each on its resource, and
     * {@link #findLiveSessionCall} reads the gateway on it, as Elasticsearch does.
     */
    public void givenSpans(String orgId, String envId, String traceId, Map<String, String> resource, List<Span> spans) {
        spans.forEach(span -> storedSpans.add(new StoredSpan(orgId, envId, traceId, resource, span)));
    }

    public void reset() {
        traces.clear();
        sessionCalls.clear();
        storedSpans.clear();
        lastResourceAttributeFilters = null;
        lastAttributeFilters = null;
        lastStart = null;
        lastEnd = null;
        lastPage = null;
        lastPerPage = null;
    }

    @Override
    public Page<Trace> searchTraces(
        String orgId,
        String envId,
        Map<String, String> resourceAttributeFilters,
        Map<String, String> attributeFilters,
        Instant start,
        Instant end,
        int page,
        int perPage
    ) {
        this.lastResourceAttributeFilters = resourceAttributeFilters;
        this.lastAttributeFilters = attributeFilters;
        this.lastStart = start;
        this.lastEnd = end;
        this.lastPage = page;
        this.lastPerPage = perPage;

        List<Trace> matching = traces
            .stream()
            .filter(t -> t.matches(orgId, envId, resourceAttributeFilters))
            .filter(t -> (start == null || !t.trace().startTime().isBefore(start)))
            .filter(t -> (end == null || !t.trace().startTime().isAfter(end)))
            .map(TraceFixture::trace)
            .toList();

        int from = Math.max(0, page) * Math.max(1, perPage);
        int to = Math.min(from + Math.max(1, perPage), matching.size());
        List<Trace> pageContent = from >= matching.size() ? List.of() : matching.subList(from, to);
        return new Page<>(pageContent, page, pageContent.size(), matching.size());
    }

    /**
     * The spans of the trace whose resource matches every filter, in the order they were given; empty when none does.
     * Elasticsearch sorts them on a start time at the millisecond and leaves the spans of one millisecond in any order: a
     * test stands for that by giving them out of order.
     */
    @Override
    public Optional<List<Span>> getTraceSpans(String orgId, String envId, String traceId, Map<String, String> resourceAttributeFilters) {
        this.lastResourceAttributeFilters = resourceAttributeFilters;
        List<Span> spans = storedSpans
            .stream()
            .filter(s -> s.traceId().equals(traceId) && s.matches(orgId, envId, resourceAttributeFilters))
            .map(StoredSpan::span)
            .toList();
        return spans.isEmpty() ? Optional.empty() : Optional.of(spans);
    }

    /**
     * The spans of the trace whose resource matches every filter and that start in the window, in the order they were
     * given; empty when none does. Like Elasticsearch, the window covers whole milliseconds, rounded outward, and leaves
     * out the spans without start.
     */
    @Override
    public Optional<List<Span>> getTraceSpans(
        String orgId,
        String envId,
        String traceId,
        Map<String, String> resourceAttributeFilters,
        Instant from,
        Instant to
    ) {
        this.lastResourceAttributeFilters = resourceAttributeFilters;
        List<Span> spans = storedSpans
            .stream()
            .filter(s -> s.traceId().equals(traceId) && s.matches(orgId, envId, resourceAttributeFilters))
            .map(StoredSpan::span)
            .filter(span -> startsIn(span, from, to))
            .toList();
        return spans.isEmpty() ? Optional.empty() : Optional.of(spans);
    }

    private static boolean startsIn(Span span, Instant from, Instant to) {
        if (from == null && to == null) {
            return true;
        }
        Instant start = span.startTime();
        return (
            start != null &&
            (from == null || !start.isBefore(from.truncatedTo(ChronoUnit.MILLIS))) &&
            (to == null || start.isBefore(to.truncatedTo(ChronoUnit.MILLIS).plusMillis(1)))
        );
    }

    /** Like Elasticsearch: a server span of the session, of its API and of its environment, started within the window. */
    @Override
    public Optional<LiveSessionCallLocation> findLiveSessionCall(String orgId, String envId, LiveSessionCallScope scope, String callId) {
        return storedSpans
            .stream()
            .filter(s -> Objects.equals(s.orgId(), orgId) && Objects.equals(s.envId(), envId))
            .filter(s -> s.isServerSpanOf(envId, scope, callId))
            .findFirst()
            .map(s ->
                new LiveSessionCallLocation(
                    s.traceId(),
                    new LiveSessionCallLocation.Gateway(s.resource().get("service.instance.id"), s.resource().get("hostname")),
                    s.span().startTime(),
                    s.span().durationNanos()
                )
            );
    }

    /**
     * Like Elasticsearch: sorted by start time then id, beyond the anchor, from its call for an included one, and whether
     * calls newer than an included anchor exist.
     */
    @Override
    public LiveSessionCallPage searchLiveSessionCalls(
        String orgId,
        String envId,
        LiveSessionCallScope scope,
        LiveSessionCallAnchor anchor,
        int limit
    ) {
        List<LiveSessionCall> newestFirst = sessionCalls
            .stream()
            .filter(fixture -> fixture.matches(orgId, envId, scope))
            .map(SessionCallFixture::call)
            .sorted(NEWEST_FIRST)
            .toList();
        if (anchor == null) {
            return new LiveSessionCallPage(newestFirst.stream().limit(limit).toList(), newestFirst.size(), false);
        }
        var position = new LiveSessionCall(anchor.callId(), null, null, null, null, 0, anchor.startedAt());
        return switch (anchor.direction()) {
            case OLDER -> new LiveSessionCallPage(
                newestFirst
                    .stream()
                    .filter(call ->
                        anchor.included() ? NEWEST_FIRST.compare(call, position) >= 0 : NEWEST_FIRST.compare(call, position) > 0
                    )
                    .limit(limit)
                    .toList(),
                newestFirst.size(),
                anchor.included() && newestFirst.stream().anyMatch(call -> NEWEST_FIRST.compare(call, position) < 0)
            );
            case NEWER -> {
                var newer = newestFirst
                    .stream()
                    .filter(call -> NEWEST_FIRST.compare(call, position) < 0)
                    .toList();
                // the closest newer calls are the last ones of the list
                yield new LiveSessionCallPage(newer.subList(Math.max(0, newer.size() - limit), newer.size()), newestFirst.size(), false);
            }
        };
    }
}
