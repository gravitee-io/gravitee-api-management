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
package io.gravitee.gamma.rest.core.live_session;

import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.API_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.ENVIRONMENT_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.NOW;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.SESSION_ID;

import io.gravitee.gamma.rest.core.tracing.model.PayloadLog;
import io.gravitee.gamma.rest.core.tracing.model.Span;
import io.gravitee.gamma.rest.core.tracing.model.SpanEvent;
import io.gravitee.gamma.rest.core.tracing.model.SpanKind;
import io.gravitee.gamma.rest.core.tracing.model.SpanStatus;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The spans of the calls a live session captured, shaped as the gateway writes them (span names, attributes, event keys)
 * and as the traces give them back, each with the events the gateway logged on it.
 */
public final class LiveSessionCallTraces {

    public static final String TRACE_ID = "538a538a538a538a538a538a538a538a";
    public static final String CALL_ID = "333f741d5866c4a4";
    public static final String GATEWAY_ID = "6e0d5c1a-9f4e-4b8e-a5f2-3c2d1b0a9e8f";
    public static final String GATEWAY_HOSTNAME = "apim-gateway-7d9f8-x2k4q";
    public static final String GATEWAY_SERVICE = "gio-apim-gateway";
    public static final String REQUEST_ID = "c0ffee00-1234-4abc-9def-0123456789ab";
    public static final Instant CALL_START = NOW.plusSeconds(1);

    private LiveSessionCallTraces() {}

    /** The resource of the tracer a gateway opens for a live session on an API. */
    public static Map<String, String> sessionResource(String sessionId, String apiId) {
        var resource = new LinkedHashMap<String, String>();
        resource.put("service.name", GATEWAY_SERVICE);
        resource.put("service.instance.id", GATEWAY_ID);
        resource.put("hostname", GATEWAY_HOSTNAME);
        resource.put("gravitee.env.id", ENVIRONMENT_ID);
        resource.put("gravitee.api.id", apiId);
        resource.put("gravitee.live_session.id", sessionId);
        return resource;
    }

    public static Map<String, String> sessionResource() {
        return sessionResource(SESSION_ID, API_ID);
    }

    /** {@code micros} microseconds after {@link #CALL_START}. */
    public static Instant at(long micros) {
        return CALL_START.plus(micros, ChronoUnit.MICROS);
    }

    public static SpanBuilder aSpan(String spanId) {
        return new SpanBuilder(spanId);
    }

    /**
     * The server span the gateway opens for a call to {@code GET /pets}, at {@link #CALL_START}: it lasts 230 ms, longer than
     * the steps the tests give it, which the traces read in its window.
     */
    public static SpanBuilder serverSpan(String spanId) {
        return aSpan(spanId)
            .name("GET /pets")
            .kind(SpanKind.SERVER)
            .start(CALL_START)
            .duration(230_000_000L)
            .attribute("http.method", "GET")
            .attribute("http.target", "/pets")
            .attribute("http.status_code", "200")
            .attribute("gravitee.request.id", REQUEST_ID)
            .attribute("gravitee.application.id", "1");
    }

    /** {@code Request phase} or {@code Response phase}. */
    public static SpanBuilder phaseSpan(String spanId, String parentSpanId, String phase, long micros) {
        return aSpan(spanId).parent(parentSpanId).name(phase + " phase").start(at(micros));
    }

    /** A flow of a chain, such as {@code api-flow-1}, {@code plan-keyless} or {@code organization-add-headers}. */
    public static SpanBuilder flowSpan(String spanId, String parentSpanId, String phase, String flow, long micros) {
        return aSpan(spanId)
            .parent(parentSpanId)
            .name(phase + " flow (" + flow + ")")
            .start(at(micros))
            .attribute("gravitee.execution.phase", phase.toLowerCase())
            .attribute("gravitee.request.id", REQUEST_ID)
            .attribute("flow", flow);
    }

    /** A policy the gateway ran: its condition, when it has one, is true unless the attributes say otherwise. */
    public static SpanBuilder policySpan(String spanId, String parentSpanId, String phase, String policy, String name, long micros) {
        return aSpan(spanId)
            .parent(parentSpanId)
            .name(phase + " policy-" + policy)
            .start(at(micros))
            .attribute("gravitee.execution.phase", phase.toLowerCase())
            .attribute("gravitee.request.id", REQUEST_ID)
            .attribute("gravitee.policy", policy)
            .attribute("gravitee.policy.name", name)
            .attribute("gravitee.policy.trigger.executed", "true");
    }

    /** The security chain of the plans, such as {@code keyless}. */
    public static SpanBuilder securitySpan(String spanId, String parentSpanId, String plan, long micros) {
        return aSpan(spanId)
            .parent(parentSpanId)
            .name("REQUEST Security (" + plan + ")")
            .start(at(micros))
            .attribute("gravitee.execution.phase", "request")
            .attribute("gravitee.request.id", REQUEST_ID)
            .attribute("Security", plan);
    }

    public static SpanEvent preEvent(String spanId, long micros, Map<String, String> attributes) {
        return new SpanEvent(spanId, "gravitee.policy.pre", at(micros), attributes);
    }

    public static SpanEvent postEvent(String spanId, long micros, Map<String, String> attributes) {
        return new SpanEvent(spanId, "gravitee.policy.post", at(micros), attributes);
    }

    /** A payload log the reporter writes for a call, such as the body of its response. */
    public static PayloadLog payloadLog(String spanId, Instant timestamp, String body) {
        return new PayloadLog(spanId, timestamp, "INFO", body, Map.of());
    }

    /** As the traces store it: its events and payload logs are in the logs. */
    public static Span withoutLogs(Span span) {
        return new Span(
            span.spanId(),
            span.parentSpanId(),
            span.operationName(),
            span.serviceName(),
            span.startTime(),
            span.durationNanos(),
            span.status(),
            span.kind(),
            span.attributes(),
            List.of(),
            List.of()
        );
    }

    /** An internal span of the gateway, of status unset, that lasts a millisecond, with no events. */
    public static final class SpanBuilder {

        private final String spanId;
        private String parentSpanId;
        private String operationName = "endpoint-invoker";
        private String serviceName = GATEWAY_SERVICE;
        private Instant startTime = CALL_START;
        private long durationNanos = 1_000_000L;
        private SpanStatus status = SpanStatus.UNSET;
        private SpanKind kind = SpanKind.INTERNAL;
        private final Map<String, String> attributes = new LinkedHashMap<>();
        private final List<SpanEvent> events = new ArrayList<>();
        private final List<PayloadLog> payloadLogs = new ArrayList<>();

        private SpanBuilder(String spanId) {
            this.spanId = spanId;
        }

        public SpanBuilder parent(String parentSpanId) {
            this.parentSpanId = parentSpanId;
            return this;
        }

        public SpanBuilder name(String operationName) {
            this.operationName = operationName;
            return this;
        }

        public SpanBuilder service(String serviceName) {
            this.serviceName = serviceName;
            return this;
        }

        public SpanBuilder start(Instant startTime) {
            this.startTime = startTime;
            return this;
        }

        public SpanBuilder duration(long durationNanos) {
            this.durationNanos = durationNanos;
            return this;
        }

        public SpanBuilder status(SpanStatus status) {
            this.status = status;
            return this;
        }

        public SpanBuilder kind(SpanKind kind) {
            this.kind = kind;
            return this;
        }

        public SpanBuilder attribute(String key, String value) {
            attributes.put(key, value);
            return this;
        }

        /** The events the gateway logged on the span, in the order of their timestamps. */
        public SpanBuilder events(SpanEvent... events) {
            this.events.addAll(Arrays.asList(events));
            return this;
        }

        public SpanBuilder payloadLogs(PayloadLog... payloadLogs) {
            this.payloadLogs.addAll(Arrays.asList(payloadLogs));
            return this;
        }

        public Span build() {
            return new Span(
                spanId,
                parentSpanId,
                operationName,
                serviceName,
                startTime,
                durationNanos,
                status,
                kind,
                Collections.unmodifiableMap(new LinkedHashMap<>(attributes)),
                List.copyOf(events),
                List.copyOf(payloadLogs)
            );
        }
    }
}
