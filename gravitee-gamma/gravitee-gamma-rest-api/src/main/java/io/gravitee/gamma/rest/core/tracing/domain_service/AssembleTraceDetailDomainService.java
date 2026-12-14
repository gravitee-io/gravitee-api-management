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
package io.gravitee.gamma.rest.core.tracing.domain_service;

import io.gravitee.apim.core.DomainService;
import io.gravitee.gamma.rest.core.tracing.model.PayloadLog;
import io.gravitee.gamma.rest.core.tracing.model.Span;
import io.gravitee.gamma.rest.core.tracing.model.SpanEvent;
import io.gravitee.gamma.rest.core.tracing.model.SpanStatus;
import io.gravitee.gamma.rest.core.tracing.model.TraceDetail;
import io.gravitee.gamma.rest.core.tracing.port.service_provider.OtelLogPort;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Builds the detail of a trace from its spans and its OTel log records: each event and payload log goes on the span of
 * its {@code spanId}, sorted by time, and the summary is read on the root span.
 */
@DomainService
public class AssembleTraceDetailDomainService {

    /**
     * The root is the span without a parent, else the earliest one, so that the summary still resolves when the root of
     * the trace was not ingested.
     */
    public TraceDetail assemble(String traceId, List<Span> spans, OtelLogPort.TraceLogs logs) {
        List<Span> stitchedSpans = stitch(spans, logs);
        return detail(traceId, stitchedSpans, pickRootSpan(stitchedSpans));
    }

    /**
     * The root is the span with this id, such as the server span of a call, which keeps its parent when the client sent a
     * {@code traceparent}.
     */
    public TraceDetail assemble(String traceId, List<Span> spans, OtelLogPort.TraceLogs logs, String rootSpanId) {
        List<Span> stitchedSpans = stitch(spans, logs);
        Span rootSpan = stitchedSpans
            .stream()
            .filter(span -> rootSpanId.equals(span.spanId()))
            .findFirst()
            .orElse(null);
        return detail(traceId, stitchedSpans, rootSpan);
    }

    private static List<Span> stitch(List<Span> spans, OtelLogPort.TraceLogs logs) {
        // Group by spanId once, then look up per span — O(events + spans) instead of nested-loop O(n*m).
        Map<String, List<SpanEvent>> eventsBySpan = logs.events().stream().collect(Collectors.groupingBy(SpanEvent::spanId));
        Map<String, List<PayloadLog>> payloadsBySpan = logs.payloadLogs().stream().collect(Collectors.groupingBy(PayloadLog::spanId));

        List<Span> stitchedSpans = new ArrayList<>(spans.size());
        for (Span span : spans) {
            stitchedSpans.add(
                new Span(
                    span.spanId(),
                    span.parentSpanId(),
                    span.operationName(),
                    span.serviceName(),
                    span.startTime(),
                    span.durationNanos(),
                    span.status(),
                    span.kind(),
                    span.attributes(),
                    sortByTimestamp(eventsBySpan.getOrDefault(span.spanId(), List.of()), SpanEvent::timestamp),
                    sortByTimestamp(payloadsBySpan.getOrDefault(span.spanId(), List.of()), PayloadLog::timestamp)
                )
            );
        }
        return stitchedSpans;
    }

    private static TraceDetail detail(String traceId, List<Span> stitchedSpans, Span rootSpan) {
        // Trace-level status uses the same UNSET/OK/ERROR vocabulary as a span: any ERROR wins; else fall back to
        // the root span's own status. Keeps the wire status field useful for "is this trace healthy?" filtering
        // without forcing the consumer to walk every span.
        SpanStatus traceStatus;
        if (stitchedSpans.stream().anyMatch(s -> s.status() == SpanStatus.ERROR)) {
            traceStatus = SpanStatus.ERROR;
        } else {
            traceStatus = rootSpan != null ? rootSpan.status() : SpanStatus.UNSET;
        }
        return new TraceDetail(
            traceId,
            rootSpan != null ? rootSpan.startTime() : null,
            rootSpan != null ? rootSpan.durationNanos() : 0L,
            rootSpan != null ? rootSpan.serviceName() : null,
            rootSpan != null ? rootSpan.operationName() : null,
            traceStatus,
            stitchedSpans.size(),
            stitchedSpans
        );
    }

    private static Span pickRootSpan(List<Span> spans) {
        return spans
            .stream()
            .filter(s -> s.parentSpanId() == null || s.parentSpanId().isEmpty())
            .findFirst()
            .orElseGet(() ->
                spans.stream().min(Comparator.comparing(Span::startTime, Comparator.nullsLast(Comparator.naturalOrder()))).orElse(null)
            );
    }

    private static <T> List<T> sortByTimestamp(List<T> items, Function<T, Instant> timestampOf) {
        return items.stream().sorted(Comparator.comparing(timestampOf, Comparator.nullsLast(Comparator.naturalOrder()))).toList();
    }
}
