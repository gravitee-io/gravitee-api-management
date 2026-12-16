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
import static io.gravitee.gateway.reactive.core.tracing.InvokerTracingHook.ATTR_INTERNAL_ENDPOINT_REQUEST_BODY;
import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCapture.ATTR_HTTP_REQUEST_BODY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.gravitee.gateway.reactive.api.ExecutionPhase;
import io.gravitee.gateway.reactive.api.tracing.Tracer;
import io.gravitee.gateway.reactive.core.context.DefaultExecutionContext;
import io.gravitee.node.api.opentelemetry.Span;
import io.gravitee.node.api.opentelemetry.internal.InternalRequest;
import io.gravitee.node.opentelemetry.tracer.noop.NoOpTracer;
import io.gravitee.reporter.api.v4.metric.Metrics;
import java.util.ArrayList;
import java.util.LinkedHashMap;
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
     * A live session that includes the bodies shows on the invoker span the request body the reactor captured before
     * invoking the backend.
     */
    @Nested
    class EndpointRequestBody {

        private static final String EVENT_ENDPOINT_REQUEST = "gravitee.endpoint.request";

        private final DefaultExecutionContext sessionCtx = new DefaultExecutionContext(null, null);
        private final Tracer tracer = mock(Tracer.class);
        private final Span span = mock(Span.class);
        private final List<Map<String, Object>> endpointRequestEvents = new ArrayList<>();

        @BeforeEach
        void setUp() {
            when(tracer.startSpanFrom(any(InternalRequest.class))).thenReturn(span);
            lenient()
                .when(span.addEvent(anyString(), anyMap()))
                .thenAnswer(invocation -> {
                    if (EVENT_ENDPOINT_REQUEST.equals(invocation.getArgument(0))) {
                        endpointRequestEvents.add(new LinkedHashMap<>(invocation.getArgument(1)));
                    }
                    return span;
                });
            sessionCtx.tracer(tracer);
            sessionCtx.putInternalAttribute(ATTR_INTERNAL_TRACING_ENABLED, true);
        }

        @Test
        void should_add_the_request_body_captured_before_the_invocation_to_the_invoker_span() {
            // Given
            sessionCtx.putInternalAttribute(ATTR_INTERNAL_ENDPOINT_REQUEST_BODY, Map.of(ATTR_HTTP_REQUEST_BODY, "{\"a\":1}"));

            // When
            invoke();

            // Then
            assertThat(endpointRequestEvents)
                .singleElement()
                .satisfies(attributes -> assertThat(attributes).containsEntry(ATTR_HTTP_REQUEST_BODY, "{\"a\":1}"));
        }

        @Test
        void should_add_no_event_when_no_request_body_was_captured() {
            // When
            invoke();

            // Then
            assertThat(endpointRequestEvents).isEmpty();
        }

        @Test
        void should_add_no_event_when_the_request_is_not_traced() {
            // Given
            sessionCtx.putInternalAttribute(ATTR_INTERNAL_TRACING_ENABLED, false);
            sessionCtx.putInternalAttribute(ATTR_INTERNAL_ENDPOINT_REQUEST_BODY, Map.of(ATTR_HTTP_REQUEST_BODY, "{\"a\":1}"));

            // When
            invoke();

            // Then
            assertThat(endpointRequestEvents).isEmpty();
        }

        @Test
        void should_release_the_captured_request_body_from_the_context_once_read() {
            // Given
            sessionCtx.putInternalAttribute(ATTR_INTERNAL_ENDPOINT_REQUEST_BODY, Map.of(ATTR_HTTP_REQUEST_BODY, "{\"a\":1}"));

            // When
            invoke();

            // Then
            assertThat(sessionCtx.<Map<String, Object>>getInternalAttribute(ATTR_INTERNAL_ENDPOINT_REQUEST_BODY)).isNull();
        }

        @Test
        void should_still_set_the_endpoint_id_on_the_invoker_span() {
            // Given
            sessionCtx.putInternalAttribute(ATTR_INTERNAL_ENDPOINT_REQUEST_BODY, Map.of(ATTR_HTTP_REQUEST_BODY, "{\"a\":1}"));
            sessionCtx.putInternalAttribute(ATTR_INTERNAL_ENDPOINT_CONNECTOR_ID, "http-proxy");

            // When
            invoke();

            // Then
            verify(span).withAttribute(InvokerTracingHook.SPAN_ENDPOINT_ID_ATTR, "http-proxy");
        }

        private void invoke() {
            hook.pre("endpoint-invoker", sessionCtx, ExecutionPhase.REQUEST).test().assertComplete();
            hook.post("endpoint-invoker", sessionCtx, ExecutionPhase.REQUEST).test().assertComplete();
        }
    }
}
