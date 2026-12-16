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
package io.gravitee.repository.elasticsearch.tracing;

import static io.gravitee.repository.elasticsearch.tracing.ElasticsearchTracingTestRepositoryConfiguration.OTEL_COLLECTOR_OTLP_HTTP_PORT;
import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static org.awaitility.Awaitility.await;

import io.gravitee.repository.common.query.QueryContext;
import io.gravitee.repository.config.TestRepositoryInitializer;
import io.gravitee.repository.tracing.TracingRepositoryTest.Fixtures;
import io.gravitee.repository.tracing.api.TracingRepository;
import io.gravitee.repository.tracing.model.SessionCall;
import io.gravitee.repository.tracing.model.SessionCallScope;
import io.gravitee.repository.tracing.model.SessionCallSearchCriteria;
import io.gravitee.repository.tracing.model.Trace;
import io.gravitee.repository.tracing.model.TraceSearchCriteria;
import io.gravitee.repository.tracing.model.TraceSpan;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.TraceFlags;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Context;
import io.opentelemetry.exporter.otlp.http.trace.OtlpHttpSpanExporter;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.resources.Resource;
import io.opentelemetry.sdk.trace.IdGenerator;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Autowired;
import org.testcontainers.containers.GenericContainer;

/**
 * Pushes the {@link Fixtures} traces into the OTel Collector via OTLP HTTP, then waits for them to become queryable
 * through the production {@link ElasticsearchTracingRepository} (which queries Elasticsearch directly). The collector
 * forwards the spans to ES through its {@code elasticsearch} exporter in {@code mapping.mode: otel}, so the
 * production repository's snake_case field parser sees the same document layout it does at runtime.
 * <p>
 * Seeding runs once across the suite — ES persists ingested spans, so re-pushing on every test would inflate
 * {@code searchTraces} results.
 *
 * @author GraviteeSource Team
 */
public class ElasticsearchTracingTestRepositoryInitializer implements TestRepositoryInitializer {

    private static final Duration QUERYABLE_POLL_TIMEOUT = Duration.ofSeconds(60);
    private static final Duration QUERYABLE_POLL_INTERVAL = Duration.ofMillis(500);

    private final GenericContainer<?> otelCollectorContainer;
    private final TracingRepository tracingRepository;

    private boolean seeded = false;

    @Autowired
    public ElasticsearchTracingTestRepositoryInitializer(
        GenericContainer<?> tracingTestOtelCollectorContainer,
        TracingRepository tracingRepository
    ) {
        this.otelCollectorContainer = tracingTestOtelCollectorContainer;
        this.tracingRepository = tracingRepository;
    }

    @Override
    public void setUp() {
        if (seeded) {
            return;
        }
        seedFixtureTraces();
        seedLiveSessionCalls();
        awaitTracesQueryable();
        awaitLiveSessionCallsQueryable();
        seeded = true;
    }

    @Override
    public void tearDown() {
        // ES storage is bound to the container lifecycle (managed by the Spring context), so per-test cleanup is
        // unnecessary — the suite seeds once and tests share the read-only fixture set.
    }

    private String otlpEndpoint() {
        return (
            "http://" +
            otelCollectorContainer.getHost() +
            ":" +
            otelCollectorContainer.getMappedPort(OTEL_COLLECTOR_OTLP_HTTP_PORT) +
            "/v1/traces"
        );
    }

    private void seedFixtureTraces() {
        OtlpHttpSpanExporter exporter = OtlpHttpSpanExporter.builder().setEndpoint(otlpEndpoint()).build();
        FixtureIdGenerator ids = new FixtureIdGenerator();
        // ElasticsearchTracingRepository adds no environment clause of its own: a caller scopes a search with its
        // resource-attribute filters, as the contract tests do with service.name.
        SdkTracerProvider tracerProvider = SdkTracerProvider.builder()
            .setResource(
                Resource.create(
                    Attributes.of(stringKey("service.name"), Fixtures.SERVICE_NAME, stringKey("gravitee.environment.id"), Fixtures.ENV_ID)
                )
            )
            .setIdGenerator(ids)
            .addSpanProcessor(SimpleSpanProcessor.create(exporter))
            .build();

        try (OpenTelemetrySdk sdk = OpenTelemetrySdk.builder().setTracerProvider(tracerProvider).build()) {
            Tracer tracer = sdk.getTracer("elasticsearch-tracing-test-fixtures");

            long okStartNanos = nanos(Fixtures.TRACE_OK_START_TIME.getEpochSecond());
            ids.nextTraceId(Fixtures.TRACE_OK_ID);
            ids.nextSpanId("0000000000000a01");
            Span okSpan = tracer
                .spanBuilder(Fixtures.TRACE_OK_ROOT_OPERATION)
                .setStartTimestamp(okStartNanos, TimeUnit.NANOSECONDS)
                .setAttribute("http.status_code", "200")
                .startSpan();
            okSpan.end(okStartNanos + Duration.ofMillis(5).toNanos(), TimeUnit.NANOSECONDS);

            long errorStartNanos = nanos(Fixtures.TRACE_ERROR_START_TIME.getEpochSecond());
            ids.nextTraceId(Fixtures.TRACE_ERROR_ID);
            ids.nextSpanId("0000000000000a02");
            Span errorSpan = tracer
                .spanBuilder(Fixtures.TRACE_ERROR_ROOT_OPERATION)
                .setStartTimestamp(errorStartNanos, TimeUnit.NANOSECONDS)
                .setAttribute("http.status_code", "500")
                .startSpan();
            errorSpan.setStatus(StatusCode.ERROR);
            errorSpan.end(errorStartNanos + Duration.ofMillis(7).toNanos(), TimeUnit.NANOSECONDS);

            tracerProvider.forceFlush().join(10, TimeUnit.SECONDS);
        }
    }

    /** Seeds the session's calls and the spans its list must leave out. */
    private void seedLiveSessionCalls() {
        try (
            LiveSessionGateway otherSession = new LiveSessionGateway(
                Fixtures.ENV_ID,
                Fixtures.OTHER_LIVE_SESSION_ID,
                Fixtures.LIVE_SESSION_API_ID
            );
            LiveSessionGateway otherApi = new LiveSessionGateway(Fixtures.ENV_ID, Fixtures.LIVE_SESSION_ID, Fixtures.OTHER_API_ID);
            LiveSessionGateway otherEnvironment = new LiveSessionGateway(
                Fixtures.OTHER_ENV_ID,
                Fixtures.LIVE_SESSION_ID,
                Fixtures.LIVE_SESSION_API_ID
            )
        ) {
            otherSession.call(Fixtures.OTHER_SESSION_CALL, 0L);
            otherApi.call(Fixtures.OTHER_API_CALL, 0L);
            otherEnvironment.call(Fixtures.OTHER_ENVIRONMENT_CALL, 0L);
        }
        try (LiveSessionGateway gateway = new LiveSessionGateway(Fixtures.ENV_ID, Fixtures.LIVE_SESSION_ID, Fixtures.LIVE_SESSION_API_ID)) {
            gateway.call(Fixtures.OUT_OF_WINDOW_CALL, 0L);
            gateway.call(Fixtures.CALL_1, 250_000L);
            gateway.childSpan(Fixtures.CALL_1, Fixtures.CHILD_SPAN_ID, "policy", SpanKind.INTERNAL, Fixtures.CHILD_SPAN_START_TIME);
            gateway.childSpan(
                Fixtures.CALL_1,
                Fixtures.CLIENT_SPAN_ID,
                "endpoint",
                SpanKind.CLIENT,
                Fixtures.CALL_1.startedAt().plusMillis(1)
            );
            gateway.call(Fixtures.CALL_2, 0L);
            // The gateway continues the client's trace: both server spans have a remote parent and share its trace id.
            gateway.callUnderRemoteParent(Fixtures.CALL_3, "a1a1a1a1a1a1a1a1");
            gateway.childSpan(
                Fixtures.CALL_3,
                Fixtures.CALL_3_LAST_MILLISECOND_SPAN_ID,
                "policy",
                SpanKind.INTERNAL,
                Fixtures.CALL_3_LAST_MILLISECOND_SPAN_START_TIME
            );
            gateway.callUnderRemoteParent(Fixtures.CALL_4, "b2b2b2b2b2b2b2b2");
            gateway.call(Fixtures.CALL_5A, Duration.between(Fixtures.CALL_5A.startedAt(), Fixtures.CALL_5A_START_TIME).toNanos());
            gateway.call(Fixtures.CALL_5B, 100_000L);
            gateway.call(Fixtures.CALL_6, 0L);
        }
    }

    /**
     * Waits for every live session span, the ones the list must leave out included: a test asserting that a span is left
     * out would pass whatever the filters do if that span never got indexed.
     */
    private void awaitLiveSessionCallsQueryable() {
        QueryContext queryContext = new QueryContext(Fixtures.ORG_ID, Fixtures.ENV_ID);
        SessionCallSearchCriteria sessionCalls = new SessionCallSearchCriteria(
            new SessionCallScope(
                Fixtures.LIVE_SESSION_ID,
                Fixtures.LIVE_SESSION_API_ID,
                Fixtures.ENV_ID,
                Fixtures.LIVE_SESSION_FROM,
                Fixtures.LIVE_SESSION_TO
            ),
            null,
            1
        );
        SessionCallScope otherSession = new SessionCallScope(
            Fixtures.OTHER_LIVE_SESSION_ID,
            Fixtures.LIVE_SESSION_API_ID,
            Fixtures.ENV_ID,
            Fixtures.LIVE_SESSION_FROM,
            Fixtures.LIVE_SESSION_TO
        );
        SessionCallScope otherApi = new SessionCallScope(
            Fixtures.LIVE_SESSION_ID,
            Fixtures.OTHER_API_ID,
            Fixtures.ENV_ID,
            Fixtures.LIVE_SESSION_FROM,
            Fixtures.LIVE_SESSION_TO
        );
        SessionCallScope otherEnvironment = new SessionCallScope(
            Fixtures.LIVE_SESSION_ID,
            Fixtures.LIVE_SESSION_API_ID,
            Fixtures.OTHER_ENV_ID,
            Fixtures.LIVE_SESSION_FROM,
            Fixtures.LIVE_SESSION_TO
        );
        SessionCallScope windowUpToTheOutOfWindowCall = new SessionCallScope(
            Fixtures.LIVE_SESSION_ID,
            Fixtures.LIVE_SESSION_API_ID,
            Fixtures.ENV_ID,
            Fixtures.LIVE_SESSION_FROM,
            Fixtures.OUT_OF_WINDOW_CALL.startedAt()
        );

        await()
            .atMost(QUERYABLE_POLL_TIMEOUT)
            .pollInterval(QUERYABLE_POLL_INTERVAL)
            .until(
                () ->
                    tracingRepository.searchSessionCalls(queryContext, sessionCalls).blockingGet().total() >=
                        Fixtures.LIVE_SESSION_CALLS.size() &&
                    isIndexed(queryContext, otherSession, Fixtures.OTHER_SESSION_CALL) &&
                    isIndexed(queryContext, otherApi, Fixtures.OTHER_API_CALL) &&
                    isIndexed(queryContext, otherEnvironment, Fixtures.OTHER_ENVIRONMENT_CALL) &&
                    isIndexed(queryContext, windowUpToTheOutOfWindowCall, Fixtures.OUT_OF_WINDOW_CALL) &&
                    areChildSpansIndexed(queryContext) &&
                    isSpanIndexed(queryContext, Fixtures.SHARED_TRACE_ID, Fixtures.CALL_3_LAST_MILLISECOND_SPAN_ID)
            );
    }

    /** Reads {@code call} as the newest call of {@code scope}: each scope given here holds no call newer than it. */
    private boolean isIndexed(QueryContext queryContext, SessionCallScope scope, SessionCall call) {
        return tracingRepository
            .searchSessionCalls(queryContext, new SessionCallSearchCriteria(scope, null, 1))
            .blockingGet()
            .calls()
            .stream()
            .anyMatch(newest -> newest.spanId().equals(call.spanId()));
    }

    private boolean areChildSpansIndexed(QueryContext queryContext) {
        Trace trace = tracingRepository.getTrace(queryContext, Fixtures.CALL_1.traceId(), Map.of()).blockingGet();
        return (
            trace != null &&
            trace.spans().stream().map(TraceSpan::spanId).toList().containsAll(List.of(Fixtures.CHILD_SPAN_ID, Fixtures.CLIENT_SPAN_ID))
        );
    }

    private boolean isSpanIndexed(QueryContext queryContext, String traceId, String spanId) {
        Trace trace = tracingRepository.getTrace(queryContext, traceId, Map.of()).blockingGet();
        return (
            trace != null &&
            trace
                .spans()
                .stream()
                .anyMatch(span -> span.spanId().equals(spanId))
        );
    }

    private void awaitTracesQueryable() {
        QueryContext queryContext = new QueryContext(Fixtures.ORG_ID, Fixtures.ENV_ID);
        TraceSearchCriteria criteria = new TraceSearchCriteria(Map.of(), 20, null, null, Map.of("service.name", Fixtures.SERVICE_NAME));

        await()
            .atMost(QUERYABLE_POLL_TIMEOUT)
            .pollInterval(QUERYABLE_POLL_INTERVAL)
            .until(() -> {
                var page = tracingRepository.searchTraces(queryContext, criteria).blockingGet();
                return page.getContent().size() >= 2;
            });
    }

    private static long nanos(long epochSeconds) {
        return epochSeconds * 1_000_000_000L;
    }

    private static long nanos(Instant instant) {
        return nanos(instant.getEpochSecond()) + instant.getNano();
    }

    /**
     * Hands the fixture IDs queued before a span starts to the OTel SDK, which asks for a trace ID only for a span
     * without parent, and for a span ID for every span. Falls back to random IDs once a queue is empty.
     */
    private static final class FixtureIdGenerator implements IdGenerator {

        private final Deque<String> traceIds = new ArrayDeque<>();
        private final Deque<String> spanIds = new ArrayDeque<>();

        void nextTraceId(String traceId) {
            traceIds.add(traceId);
        }

        void nextSpanId(String spanId) {
            spanIds.add(spanId);
        }

        @Override
        public String generateTraceId() {
            String traceId = traceIds.poll();
            return traceId != null ? traceId : IdGenerator.random().generateTraceId();
        }

        @Override
        public String generateSpanId() {
            String spanId = spanIds.poll();
            return spanId != null ? spanId : IdGenerator.random().generateSpanId();
        }
    }

    /**
     * A gateway capturing the calls of one live session on one API: its spans carry {@code gravitee.env.id},
     * {@code gravitee.live_session.id} and {@code gravitee.api.id} on their resource, the keys the gateway's tracer
     * writes during a live session, next to the gateway's own {@code service.instance.id} and {@code hostname}.
     */
    private final class LiveSessionGateway implements AutoCloseable {

        private final FixtureIdGenerator ids = new FixtureIdGenerator();
        private final SdkTracerProvider tracerProvider;
        private final Tracer tracer;

        LiveSessionGateway(String environmentId, String sessionId, String apiId) {
            tracerProvider = SdkTracerProvider.builder()
                .setResource(
                    Resource.create(
                        Attributes.builder()
                            .put("service.name", Fixtures.LIVE_SESSION_SERVICE_NAME)
                            .put("gravitee.env.id", environmentId)
                            .put("gravitee.live_session.id", sessionId)
                            .put("gravitee.api.id", apiId)
                            .put("service.instance.id", Fixtures.LIVE_SESSION_GATEWAY.instanceId())
                            .put("hostname", Fixtures.LIVE_SESSION_GATEWAY.hostname())
                            .build()
                    )
                )
                .setIdGenerator(ids)
                .addSpanProcessor(SimpleSpanProcessor.create(OtlpHttpSpanExporter.builder().setEndpoint(otlpEndpoint()).build()))
                .build();
            tracer = tracerProvider.get("elasticsearch-tracing-test-fixtures");
        }

        /** Records the call as a server span without parent, started {@code subMillisNanos} into its millisecond. */
        void call(SessionCall call, long subMillisNanos) {
            ids.nextTraceId(call.traceId());
            ids.nextSpanId(call.spanId());
            recordServerSpan(call, subMillisNanos, Context.root());
        }

        /** Records the call as a server span continuing the client's trace, as an incoming {@code traceparent} makes it. */
        void callUnderRemoteParent(SessionCall call, String remoteParentSpanId) {
            ids.nextSpanId(call.spanId());
            SpanContext remoteParent = SpanContext.createFromRemoteParent(
                call.traceId(),
                remoteParentSpanId,
                TraceFlags.getSampled(),
                TraceState.getDefault()
            );
            recordServerSpan(call, 0L, Context.root().with(Span.wrap(remoteParent)));
        }

        /** Records a span under the call's server span, lasting one millisecond. */
        void childSpan(SessionCall call, String spanId, String name, SpanKind kind, Instant startedAt) {
            ids.nextSpanId(spanId);
            SpanContext parent = SpanContext.create(call.traceId(), call.spanId(), TraceFlags.getSampled(), TraceState.getDefault());
            long startNanos = nanos(startedAt);
            tracer
                .spanBuilder(name)
                .setSpanKind(kind)
                .setParent(Context.root().with(Span.wrap(parent)))
                .setStartTimestamp(startNanos, TimeUnit.NANOSECONDS)
                .startSpan()
                .end(startNanos + Duration.ofMillis(1).toNanos(), TimeUnit.NANOSECONDS);
        }

        private void recordServerSpan(SessionCall call, long subMillisNanos, Context parent) {
            long startNanos = nanos(call.startedAt()) + subMillisNanos;
            Span span = tracer
                .spanBuilder(call.method() + " " + call.path())
                .setSpanKind(SpanKind.SERVER)
                .setParent(parent)
                .setStartTimestamp(startNanos, TimeUnit.NANOSECONDS)
                .setAttribute("http.method", call.method())
                .setAttribute("http.target", call.path())
                .startSpan();
            if (call.status() != null) {
                span.setAttribute("http.status_code", call.status().longValue());
            }
            span.end(
                startNanos + Duration.ofMillis(call.durationMs()).toNanos() + Fixtures.CALL_DURATION_REMAINDER_NANOS,
                TimeUnit.NANOSECONDS
            );
        }

        @Override
        public void close() {
            CompletableResultCode flush = tracerProvider.forceFlush().join(10, TimeUnit.SECONDS);
            tracerProvider.close();
            if (!flush.isSuccess()) {
                throw new IllegalStateException("The live session fixture spans did not reach the OTel collector");
            }
        }
    }
}
