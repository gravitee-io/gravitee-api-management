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

import io.gravitee.gamma.rest.core.tracing.model.PayloadLog;
import io.gravitee.gamma.rest.core.tracing.model.SpanEvent;
import io.gravitee.gamma.rest.core.tracing.port.service_provider.OtelLogPort;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * In-memory {@link OtelLogPort} for domain tests. Seed events / payload logs per traceId; the use case
 * fetches them with {@link #findLogs(String, String, String, Map, Instant)} and stitches them onto matching
 * spans by spanId. Unknown trace ids return empty lists (matching the prod adapter's degraded mode).
 */
public class InMemoryOtelLogPort implements OtelLogPort {

    /** As many records of a trace as one Elasticsearch search reads, the oldest first. */
    private static final int MAX_RECORDS_PER_TRACE = 5000;

    private final Map<String, List<SpanEvent>> eventsByTraceId = new HashMap<>();
    private final Map<String, List<PayloadLog>> payloadsByTraceId = new HashMap<>();
    private Map<String, String> lastAttributeFilters;

    /** Added to the events already given for the trace, such as the ones of another call of it. */
    public void givenEvents(String traceId, List<SpanEvent> events) {
        eventsByTraceId.computeIfAbsent(traceId, id -> new ArrayList<>()).addAll(events);
    }

    public void givenPayloadLogs(String traceId, List<PayloadLog> payloadLogs) {
        payloadsByTraceId.computeIfAbsent(traceId, id -> new ArrayList<>()).addAll(payloadLogs);
    }

    /** Last attributeFilters map passed to {@link #findLogs} — for asserting the use case sends the right scope. */
    public Map<String, String> lastAttributeFilters() {
        return lastAttributeFilters;
    }

    public void reset() {
        eventsByTraceId.clear();
        payloadsByTraceId.clear();
        lastAttributeFilters = null;
    }

    /** Like Elasticsearch: the records stamped from {@code start} on, events and payload logs in one search, oldest first. */
    @Override
    public TraceLogs findLogs(String orgId, String envId, String traceId, Map<String, String> attributeFilters, Instant start) {
        this.lastAttributeFilters = attributeFilters;
        List<StoredLog> read = Stream.concat(
            eventsByTraceId
                .getOrDefault(traceId, List.of())
                .stream()
                .map(event -> new StoredLog(event.timestamp(), event, null)),
            payloadsByTraceId
                .getOrDefault(traceId, List.of())
                .stream()
                .map(payloadLog -> new StoredLog(payloadLog.timestamp(), null, payloadLog))
        )
            .filter(log -> start == null || (log.timestamp() != null && !log.timestamp().isBefore(start)))
            .sorted(Comparator.comparing(StoredLog::timestamp, Comparator.nullsLast(Comparator.naturalOrder())))
            .limit(MAX_RECORDS_PER_TRACE)
            .toList();
        return new TraceLogs(
            read.stream().map(StoredLog::event).filter(Objects::nonNull).toList(),
            read.stream().map(StoredLog::payloadLog).filter(Objects::nonNull).toList()
        );
    }

    private record StoredLog(Instant timestamp, SpanEvent event, PayloadLog payloadLog) {}
}
