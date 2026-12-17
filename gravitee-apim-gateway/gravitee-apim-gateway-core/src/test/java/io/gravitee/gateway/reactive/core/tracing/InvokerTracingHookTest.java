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
package io.gravitee.gateway.reactive.core.tracing;

import static io.gravitee.gateway.reactive.api.context.InternalContextAttributes.ATTR_INTERNAL_ENDPOINT_CONNECTOR_ID;
import static io.gravitee.gateway.reactive.api.context.InternalContextAttributes.ATTR_INTERNAL_TRACING_ENABLED;
import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCaptureSettings.ATTR_INTERNAL_LIVE_SESSION_BODY_CAPTURE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.gravitee.gateway.core.logging.LoggableContentType;
import io.gravitee.gateway.reactive.api.ExecutionPhase;
import io.gravitee.gateway.reactive.api.tracing.Tracer;
import io.gravitee.gateway.reactive.core.context.BufferedBodyReader;
import io.gravitee.gateway.reactive.core.context.DefaultExecutionContext;
import io.gravitee.node.api.opentelemetry.Span;
import io.gravitee.node.api.opentelemetry.internal.InternalRequest;
import io.gravitee.node.opentelemetry.tracer.noop.NoOpTracer;
import io.gravitee.node.opentelemetry.tracer.span.OpenTelemetrySpan;
import io.gravitee.reporter.api.v4.metric.Metrics;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.TraceFlags;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.context.Context;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class InvokerTracingHookTest {

    private DefaultExecutionContext ctx;
    private NoOpTracer openTelemetryTracer;
    private InvokerTracingHook hook;

    @BeforeEach
    void setUp() {
        ctx = new DefaultExecutionContext(null, null);
        ctx.metrics(mock(Metrics.class));
        openTelemetryTracer = spy(new NoOpTracer());
        ctx.tracer(new Tracer(null, openTelemetryTracer));
        hook = new InvokerTracingHook("Invoker");
    }

    @Test
    void should_start_and_end_the_invoker_span_when_the_request_is_traced() {
        // Given
        ctx.setInternalAttribute(ATTR_INTERNAL_TRACING_ENABLED, true);

        // When
        hook.pre("Invoker", ctx, ExecutionPhase.REQUEST).test().assertComplete();
        hook.post("Invoker", ctx, ExecutionPhase.REQUEST).test().assertComplete();

        // Then
        verify(openTelemetryTracer).startSpanFrom(any(), any());
        verify(openTelemetryTracer).end(any(), any());
        assertThat(ctx.<Span>getInternalAttribute("tracing-span-Invoker")).isNull();
    }

    @Test
    void should_end_the_invoker_span_once_when_the_hook_is_cancelled_after_its_post_step() {
        // Given
        ctx.setInternalAttribute(ATTR_INTERNAL_TRACING_ENABLED, true);
        hook.pre("Invoker", ctx, ExecutionPhase.REQUEST).test().assertComplete();
        hook.post("Invoker", ctx, ExecutionPhase.REQUEST).test().assertComplete();

        // When
        hook.cancel("Invoker", ctx, ExecutionPhase.REQUEST);

        // Then
        verify(openTelemetryTracer).end(any(), any());
        assertThat(ctx.<Span>getInternalAttribute("tracing-span-Invoker")).isNull();
    }

    @Test
    void should_complete_without_span_when_the_request_is_not_traced() {
        // Given
        ctx.setInternalAttribute(ATTR_INTERNAL_TRACING_ENABLED, false);

        // When
        hook.pre("Invoker", ctx, ExecutionPhase.REQUEST).test().assertComplete();
        hook.post("Invoker", ctx, ExecutionPhase.REQUEST).test().assertComplete();

        // Then
        verifyNoInteractions(openTelemetryTracer);
        assertThat(ctx.<Span>getInternalAttribute("tracing-span-Invoker")).isNull();
    }

    @ParameterizedTest
    @CsvSource(value = { "true,true", "false,false", "null,true" }, nullValues = "null")
    void should_be_active_only_when_the_request_is_traced(Boolean tracingEnabled, boolean expectedActive) {
        // Given
        ctx.setInternalAttribute(ATTR_INTERNAL_TRACING_ENABLED, tracingEnabled);

        // When
        boolean active = hook.isActive(ctx);

        // Then
        assertThat(active).isEqualTo(expectedActive);
    }

    /**
     * A live session that includes the bodies shows on the invoker span the request body sent to the backend.
     */
    @Nested
    class EndpointRequestBody {

        private final List<Map<String, Object>> endpointRequestEvents = new ArrayList<>();
        private final Map<String, Object> spanAttributes = new HashMap<>();
        private final LiveSessionBodyCaptureTest.TestRequest request = new LiveSessionBodyCaptureTest.TestRequest();
        private final DefaultExecutionContext sessionCtx = new DefaultExecutionContext(request, null);

        @BeforeEach
        void setUp() {
            var span = new OpenTelemetrySpan<>(
                null,
                Context.root().with(
                    io.opentelemetry.api.trace.Span.wrap(
                        SpanContext.create(
                            "0af7651916cd43dd8448eb211c80319c",
                            "b7ad6b7169203331",
                            TraceFlags.getSampled(),
                            TraceState.getDefault()
                        )
                    )
                ),
                null,
                false,
                null
            ) {
                @Override
                public Span addEvent(final String name, final Map<String, Object> attributes) {
                    assertThat(name).isEqualTo("gravitee.endpoint.request");
                    endpointRequestEvents.add(attributes);
                    return this;
                }

                @Override
                public <T> Span withAttribute(final String name, final T value) {
                    spanAttributes.put(name, value);
                    return this;
                }
            };
            Tracer tracer = mock(Tracer.class);
            when(tracer.startSpanFrom(any(InternalRequest.class))).thenReturn(span);
            sessionCtx.tracer(tracer);
            sessionCtx.putInternalAttribute(ATTR_INTERNAL_TRACING_ENABLED, true);
            // Without a logs endpoint, the event says so: enough to tell what the hook asks to capture
            sessionCtx.putInternalAttribute(
                ATTR_INTERNAL_LIVE_SESSION_BODY_CAPTURE,
                new LiveSessionBodyCaptureSettings(new LoggableContentType(), () -> false, null)
            );
            request.withBody("application/json", "{}");
        }

        @Test
        void should_add_the_request_body_to_the_invoker_span_without_reading_it() {
            // When
            hook.pre("endpoint-invoker", sessionCtx, ExecutionPhase.REQUEST).test().assertComplete();

            // Then
            assertThat(endpointRequestEvents)
                .singleElement()
                .satisfies(attributes -> assertThat(attributes).containsEntry("http.body.not_captured_reason", "no_logs_endpoint"));
            assertThat(BufferedBodyReader.forRequest(request).cachedBody()).isNull();
        }

        @Test
        void should_still_set_the_endpoint_id_on_the_invoker_span() {
            // Given
            sessionCtx.putInternalAttribute(ATTR_INTERNAL_ENDPOINT_CONNECTOR_ID, "http-proxy");

            // When
            hook.pre("endpoint-invoker", sessionCtx, ExecutionPhase.REQUEST).test().assertComplete();
            hook.post("endpoint-invoker", sessionCtx, ExecutionPhase.REQUEST).test().assertComplete();

            // Then
            assertThat(spanAttributes).containsEntry(InvokerTracingHook.SPAN_ENDPOINT_ID_ATTR, "http-proxy");
        }

        @Test
        void should_add_no_event_for_a_request_without_body() {
            // Given
            request.withBody("application/json", "");

            // When
            hook.pre("endpoint-invoker", sessionCtx, ExecutionPhase.REQUEST).test().assertComplete();

            // Then
            assertThat(endpointRequestEvents).isEmpty();
        }

        @Test
        void should_add_no_event_outside_a_session_that_includes_the_bodies() {
            // Given
            sessionCtx.removeInternalAttribute(ATTR_INTERNAL_LIVE_SESSION_BODY_CAPTURE);

            // When
            hook.pre("endpoint-invoker", sessionCtx, ExecutionPhase.REQUEST).test().assertComplete();

            // Then
            assertThat(endpointRequestEvents).isEmpty();
        }

        @Test
        void should_add_no_event_when_the_request_is_not_traced() {
            // Given
            sessionCtx.putInternalAttribute(ATTR_INTERNAL_TRACING_ENABLED, false);

            // When
            hook.pre("endpoint-invoker", sessionCtx, ExecutionPhase.REQUEST).test().assertComplete();

            // Then
            assertThat(endpointRequestEvents).isEmpty();
        }
    }
}
