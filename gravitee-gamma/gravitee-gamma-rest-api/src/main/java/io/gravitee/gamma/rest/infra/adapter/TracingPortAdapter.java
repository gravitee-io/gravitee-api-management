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
package io.gravitee.gamma.rest.infra.adapter;

import io.gravitee.common.data.domain.Page;
import io.gravitee.gamma.rest.core.tracing.model.LiveSessionCall;
import io.gravitee.gamma.rest.core.tracing.model.LiveSessionCallAnchor;
import io.gravitee.gamma.rest.core.tracing.model.LiveSessionCallLocation;
import io.gravitee.gamma.rest.core.tracing.model.LiveSessionCallPage;
import io.gravitee.gamma.rest.core.tracing.model.LiveSessionCallScope;
import io.gravitee.gamma.rest.core.tracing.model.Span;
import io.gravitee.gamma.rest.core.tracing.model.SpanKind;
import io.gravitee.gamma.rest.core.tracing.model.SpanStatus;
import io.gravitee.gamma.rest.core.tracing.model.Trace;
import io.gravitee.gamma.rest.core.tracing.port.service_provider.TracingPort;
import io.gravitee.repository.common.query.QueryContext;
import io.gravitee.repository.tracing.api.TracingRepository;
import io.gravitee.repository.tracing.model.SessionCall;
import io.gravitee.repository.tracing.model.SessionCallAnchor;
import io.gravitee.repository.tracing.model.SessionCallLocation;
import io.gravitee.repository.tracing.model.SessionCallPage;
import io.gravitee.repository.tracing.model.SessionCallScope;
import io.gravitee.repository.tracing.model.SessionCallSearchCriteria;
import io.gravitee.repository.tracing.model.TraceSearchCriteria;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;

/**
 * Wraps the platform-level {@code TracingRepository} SPI for the core layer. The SPI bean is always
 * present in the parent context — either a real impl (Elasticsearch / future Tempo) when the operator
 * configured a backend for the {@code OTEL_TRACES} scope, or the no-op fallback from
 * {@code gravitee-apim-repository-noop} when the operator set {@code repositories.otel-traces.type=none}.
 * No optional-injection fallback needed here.
 *
 * @author GraviteeSource Team
 */
@RequiredArgsConstructor
public class TracingPortAdapter implements TracingPort {

    private final TracingRepository tracingRepository;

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
        QueryContext queryContext = new QueryContext(orgId, envId);
        // ES terms aggs don't support from/size paging natively (only `size` = the first N buckets).
        // Until the tracing SPI grows composite-aggregation support, MVP paging is fetch-and-slice:
        // ask the SPI for the first (page+1)*perPage buckets, then slice client-side. Bounded by the
        // SPI's own MAX_SEARCH_RESULTS cap (200), so pages beyond the first ~10 with perPage=20 will
        // return an empty slice. Acceptable as a starting point; revisit when traces routinely exceed
        // 200 per query window.
        int fetchSize = (page + 1) * perPage;
        TraceSearchCriteria criteria = new TraceSearchCriteria(attributeFilters, fetchSize, start, end, resourceAttributeFilters);
        // The SPI is non-blocking (Single) but the use case wants a List — block here, at the boundary
        // between reactive infra and synchronous core. Acceptable trade-off: a REST request is already a
        // blocking unit of work and the trace search is bounded by the indexed window + the agg limit.
        Page<io.gravitee.repository.tracing.model.Trace> spiPage = tracingRepository.searchTraces(queryContext, criteria).blockingGet();
        List<io.gravitee.repository.tracing.model.Trace> fullPage = spiPage.getContent();
        // Total distinct traces matching the filter (from the SPI's cardinality agg), capped by the SPI at what it can
        // actually serve — so pageCount reflects the reachable pages, not just the size of this fetched slice.
        long total = spiPage.getTotalElements();

        int fromIndex = Math.min(page * perPage, fullPage.size());
        int toIndex = Math.min(fromIndex + perPage, fullPage.size());
        List<Trace> slice = fullPage.subList(fromIndex, toIndex).stream().map(TracingPortAdapter::toCoreTrace).toList();
        return new Page<>(slice, page, perPage, total);
    }

    @Override
    public Optional<List<Span>> getTraceSpans(String orgId, String envId, String traceId, Map<String, String> resourceAttributeFilters) {
        QueryContext queryContext = new QueryContext(orgId, envId);
        // The SPI returns Maybe.empty() when the trace doesn't exist OR the env scope rejected it — both
        // collapse to Optional.empty here. The use case then short-circuits to a 404.
        return Optional.ofNullable(tracingRepository.getTrace(queryContext, traceId, resourceAttributeFilters).blockingGet()).map(trace ->
            trace.spans().stream().map(TracingPortAdapter::toCoreSpan).toList()
        );
    }

    @Override
    public Optional<List<Span>> getTraceSpans(
        String orgId,
        String envId,
        String traceId,
        Map<String, String> resourceAttributeFilters,
        Instant from,
        Instant to
    ) {
        return Optional.ofNullable(
            tracingRepository.getTrace(new QueryContext(orgId, envId), traceId, resourceAttributeFilters, from, to).blockingGet()
        ).map(trace -> trace.spans().stream().map(TracingPortAdapter::toCoreSpan).toList());
    }

    @Override
    public LiveSessionCallPage searchLiveSessionCalls(
        String orgId,
        String envId,
        LiveSessionCallScope scope,
        LiveSessionCallAnchor anchor,
        int limit
    ) {
        var criteria = new SessionCallSearchCriteria(
            toSessionCallScope(scope, envId),
            anchor == null ? null : toSessionCallAnchor(anchor),
            limit
        );
        SessionCallPage page = tracingRepository.searchSessionCalls(new QueryContext(orgId, envId), criteria).blockingGet();
        return new LiveSessionCallPage(page.calls().stream().map(TracingPortAdapter::toCoreCall).toList(), page.total(), page.hasNewer());
    }

    @Override
    public Optional<LiveSessionCallLocation> findLiveSessionCall(String orgId, String envId, LiveSessionCallScope scope, String callId) {
        return Optional.ofNullable(
            tracingRepository.findSessionCall(new QueryContext(orgId, envId), toSessionCallScope(scope, envId), callId).blockingGet()
        ).map(TracingPortAdapter::toCoreLocation);
    }

    private static SessionCallScope toSessionCallScope(LiveSessionCallScope scope, String envId) {
        return new SessionCallScope(scope.sessionId(), scope.apiId(), envId, scope.from(), scope.to());
    }

    private static LiveSessionCallLocation toCoreLocation(SessionCallLocation source) {
        var gateway = source.gateway();
        return new LiveSessionCallLocation(
            source.traceId(),
            new LiveSessionCallLocation.Gateway(gateway.instanceId(), gateway.hostname()),
            source.startTime(),
            source.durationNanos()
        );
    }

    private static SessionCallAnchor toSessionCallAnchor(LiveSessionCallAnchor anchor) {
        var direction = switch (anchor.direction()) {
            case OLDER -> SessionCallAnchor.Direction.OLDER;
            case NEWER -> SessionCallAnchor.Direction.NEWER;
        };
        return new SessionCallAnchor(anchor.startedAt(), anchor.callId(), direction, anchor.included());
    }

    private static LiveSessionCall toCoreCall(SessionCall source) {
        return new LiveSessionCall(
            source.spanId(),
            source.traceId(),
            source.method(),
            source.path(),
            source.status(),
            source.durationMs(),
            source.startedAt()
        );
    }

    private static Trace toCoreTrace(io.gravitee.repository.tracing.model.Trace source) {
        return new Trace(
            source.traceId(),
            source.startTime(),
            source.durationNanos(),
            source.rootService(),
            source.rootOperation(),
            // The SPI emits status as a UNSET/OK/ERROR string (matches per-span normalizeStatusCode output); the
            // core layer lifts it to the typed enum so the use case + DTO don't have to know the string vocabulary.
            SpanStatus.fromAttribute(source.status()),
            source.spanCount()
        );
    }

    private static Span toCoreSpan(io.gravitee.repository.tracing.model.TraceSpan source) {
        Map<String, String> attrs = source.attributes();
        return new Span(
            source.spanId(),
            source.parentSpanId(),
            source.operationName(),
            source.serviceName(),
            source.startTime(),
            source.durationNanos(),
            // The ES adapter normalises status.code into otel.status_code (UNSET/OK/ERROR) on the
            // attribute map — see ElasticsearchTracingRepository.normalizeStatusCode. The promotion to
            // a first-class field happens here so consumers don't need to know the attribute key.
            SpanStatus.fromAttribute(attrs.get("otel.status_code")),
            SpanKind.fromValue(source.kind()),
            attrs,
            // Span events on the spans returned by the SPI are usually empty in the OTel-collector path
            // (events get extracted into the logs data stream — fetched separately via OtelLogPort).
            // Keep the list shape consistent so the use case can stitch events onto it without nulls.
            new ArrayList<>(),
            new ArrayList<>()
        );
    }
}
