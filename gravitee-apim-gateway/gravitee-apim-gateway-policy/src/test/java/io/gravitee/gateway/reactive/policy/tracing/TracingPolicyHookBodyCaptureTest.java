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
package io.gravitee.gateway.reactive.policy.tracing;

import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCapture.ATTR_HTTP_BODY_NOT_CAPTURED;
import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCapture.ATTR_HTTP_BODY_NOT_CAPTURED_REASON;
import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCapture.ATTR_HTTP_REQUEST_BODY;
import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCapture.ATTR_HTTP_REQUEST_BODY_ID;
import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCapture.ATTR_HTTP_RESPONSE_BODY;
import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCapture.ATTR_HTTP_RESPONSE_BODY_ID;
import static io.gravitee.gateway.reactive.policy.tracing.LiveSessionFixture.chunks;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;

import io.gravitee.definition.model.v4.analytics.Analytics;
import io.gravitee.definition.model.v4.analytics.logging.Logging;
import io.gravitee.definition.model.v4.analytics.logging.LoggingContent;
import io.gravitee.definition.model.v4.analytics.logging.LoggingMode;
import io.gravitee.definition.model.v4.analytics.logging.LoggingPhase;
import io.gravitee.gateway.api.buffer.Buffer;
import io.gravitee.gateway.opentelemetry.TracingContext;
import io.gravitee.gateway.reactive.api.ExecutionPhase;
import io.gravitee.gateway.reactive.api.context.InternalContextAttributes;
import io.gravitee.gateway.reactive.core.context.BufferedBodyReader;
import io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCaptureSettings;
import io.gravitee.gateway.reactive.core.v4.analytics.AnalyticsContext;
import io.gravitee.gateway.reactive.core.v4.analytics.LoggingContext;
import io.reactivex.rxjava3.core.Flowable;
import io.reactivex.rxjava3.core.MaybeTransformer;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * What the hook asks to capture; {@code LiveSessionBodyCaptureTest} covers what becomes of a body.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class TracingPolicyHookBodyCaptureTest {

    private static final String JSON = "application/json";
    private static final String[] BODY_ATTRIBUTES = {
        ATTR_HTTP_REQUEST_BODY_ID,
        ATTR_HTTP_RESPONSE_BODY_ID,
        ATTR_HTTP_BODY_NOT_CAPTURED,
        ATTR_HTTP_BODY_NOT_CAPTURED_REASON,
    };

    private final TracingPolicyHook hook = new TracingPolicyHook();
    private LiveSessionFixture fixture;

    @BeforeEach
    void setUp() {
        fixture = new LiveSessionFixture();
    }

    @Nested
    class ModeGate {

        @Test
        void should_capture_no_body_without_the_capture_attribute_even_with_verbose_tracing_and_payload_logging() {
            // Given
            AnalyticsContext analyticsContext = payloadLoggingAnalyticsContext();
            assertThat(analyticsContext.getLoggingContext().entrypointRequestPayload()).isTrue();
            fixture.ctx.putInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_ANALYTICS_CONTEXT, analyticsContext);
            fixture.request.withBody(JSON, chunks("{}"), 2);

            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.REQUEST);

            // Then
            assertThat(fixture.events)
                .hasSize(2)
                .allSatisfy(event -> assertThat(event.attributes()).doesNotContainKeys(BODY_ATTRIBUTES));
            assertThat(BufferedBodyReader.forRequest(fixture.request).cachedBody()).isNull();
        }

        @Test
        void should_capture_no_body_when_the_capture_attribute_holds_no_settings() {
            // Given
            fixture.ctx.putInternalAttribute(LiveSessionBodyCaptureSettings.ATTR_INTERNAL_LIVE_SESSION_BODY_CAPTURE, true);
            fixture.request.withBody(JSON, chunks("{}"), 2);

            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.REQUEST);

            // Then
            assertThat(fixture.events)
                .hasSize(2)
                .allSatisfy(event -> assertThat(event.attributes()).doesNotContainKeys(BODY_ATTRIBUTES));
            assertThat(BufferedBodyReader.forRequest(fixture.request).cachedBody()).isNull();
        }

        @Test
        void should_emit_no_event_when_verbose_is_off_even_with_capture_on() {
            // Given
            fixture.withBodyCapture();
            fixture.ctx.putInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_VERBOSE_ENABLED, false);
            fixture.request.withBody(JSON, chunks("{}"), 2);

            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.REQUEST);

            // Then
            assertThat(fixture.events).isEmpty();
            assertThat(BufferedBodyReader.forRequest(fixture.request).cachedBody()).isNull();
        }
    }

    @Nested
    class Events {

        @BeforeEach
        void setUp() {
            fixture.withBodyCapture();
        }

        @Test
        void should_carry_the_id_of_the_request_body_and_never_its_text() {
            // Given
            fixture.request.withBody(JSON, chunks("{}"), 2);

            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.REQUEST);

            // Then
            assertThat(fixture.events)
                .hasSize(2)
                .allSatisfy(event ->
                    assertThat(event.attributes())
                        .containsKey(ATTR_HTTP_REQUEST_BODY_ID)
                        .doesNotContainKeys(ATTR_HTTP_REQUEST_BODY, ATTR_HTTP_RESPONSE_BODY_ID)
                );
            assertThat(fixture.event(1).attributes().get(ATTR_HTTP_REQUEST_BODY_ID)).isEqualTo(
                fixture.event(0).attributes().get(ATTR_HTTP_REQUEST_BODY_ID)
            );
        }

        @Test
        void should_carry_the_id_of_the_response_body_and_never_its_text() {
            // Given
            fixture.response.withBody(JSON, chunks("{}"), 2);

            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.RESPONSE);

            // Then
            assertThat(fixture.events)
                .hasSize(2)
                .allSatisfy(event ->
                    assertThat(event.attributes())
                        .containsKey(ATTR_HTTP_RESPONSE_BODY_ID)
                        .doesNotContainKeys(ATTR_HTTP_RESPONSE_BODY, ATTR_HTTP_REQUEST_BODY_ID)
                );
        }

        @Test
        void should_carry_another_id_once_the_policy_has_rewritten_the_body() throws Exception {
            // Given
            fixture.request.withBody(JSON, chunks("original"), 8);

            // When
            fixture.runPolicy(hook, "rewrite", ExecutionPhase.REQUEST, () -> fixture.request.onBody(rewriteTo("rewritten")));

            // Then
            assertThat(fixture.event(0).name()).isEqualTo("gravitee.policy.pre");
            assertThat(fixture.event(1).name()).isEqualTo("gravitee.policy.post");
            assertThat(fixture.event(1).attributes().get(ATTR_HTTP_REQUEST_BODY_ID))
                .isNotNull()
                .isNotEqualTo(fixture.event(0).attributes().get(ATTR_HTTP_REQUEST_BODY_ID));
            assertThat(fixture.nextLog()).isEqualTo("original");
            assertThat(fixture.nextLog()).isEqualTo("rewritten");
        }

        @Test
        void should_carry_nothing_in_a_message_phase() {
            // Given
            fixture.request.withBody(JSON, chunks("{}"), 2);

            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.MESSAGE_REQUEST);

            // Then
            assertThat(fixture.events)
                .hasSize(2)
                .allSatisfy(event -> assertThat(event.attributes()).doesNotContainKeys(BODY_ATTRIBUTES));
        }

        @Test
        void should_tell_why_no_body_is_captured() {
            // Given
            fixture.withBodyCaptureWithoutLogsEndpoint();
            fixture.request.withBody(JSON, chunks("{}"), 2);

            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.REQUEST);

            // Then
            assertThat(fixture.events)
                .hasSize(2)
                .allSatisfy(event -> assertThat(event.attributes()).containsEntry(ATTR_HTTP_BODY_NOT_CAPTURED_REASON, "no_logs_endpoint"));
        }

        @Test
        void should_not_wait_for_a_body_that_has_not_arrived() {
            // Given
            fixture.request.withBody(JSON, Flowable.never(), 2);

            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.REQUEST);

            // Then
            assertThat(fixture.events).hasSize(2);
            verify(fixture.tracer).end(fixture.span);
        }

        @Test
        void should_end_the_span_and_leave_the_error_of_the_body_to_its_reader() {
            // Given
            IOException failure = new IOException("connection reset");
            fixture.request.withBody(JSON, Flowable.error(failure), 4);

            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.REQUEST);

            // Then
            verify(fixture.tracer).end(fixture.span);
            fixture.request.body().test().assertError(failure);
        }
    }

    @Nested
    class LoggingInterceptors {

        // The endpoint log interceptors are registered by the logging invoker hook, after the request policies and before
        // the backend response chunks are set: these tests follow that order.

        @Test
        void should_let_the_endpoint_request_log_see_the_rewritten_body_once() throws Exception {
            // Given
            fixture.withBodyCapture();
            fixture.request.withBody(JSON, chunks("original"), 8);
            List<String> logged = new ArrayList<>();
            fixture.runPolicy(hook, "rewrite", ExecutionPhase.REQUEST, () -> fixture.request.onBody(rewriteTo("rewritten")));

            // When
            fixture.request.registerBuffersInterceptor(upstream -> upstream.doOnNext(buffer -> logged.add(buffer.toString())));
            fixture.request.chunks().test().assertComplete();

            // Then
            assertThat(fixture.nextLog()).isEqualTo("original");
            assertThat(logged).containsExactly("rewritten");
        }

        @Test
        void should_let_the_endpoint_response_log_see_the_backend_body_once() throws Exception {
            // Given
            fixture.withBodyCapture();
            List<String> logged = new ArrayList<>();
            fixture.response.registerBuffersInterceptor(upstream -> upstream.doOnNext(buffer -> logged.add(buffer.toString())));
            fixture.response.withBody(JSON, chunks("original"), 8);

            // When
            fixture.runPolicy(hook, "rewrite", ExecutionPhase.RESPONSE, () -> fixture.response.onBody(rewriteTo("rewritten")));
            fixture.response.chunks().map(Buffer::toString).test().assertValue("rewritten");

            // Then
            assertThat(fixture.nextLog()).isEqualTo("original");
            assertThat(fixture.nextLog()).isEqualTo("rewritten");
            assertThat(logged).containsExactly("original");
        }
    }

    private static MaybeTransformer<Buffer, Buffer> rewriteTo(final String content) {
        return body -> body.map(buffer -> Buffer.buffer(content));
    }

    private static AnalyticsContext payloadLoggingAnalyticsContext() {
        Logging logging = Logging.builder()
            .mode(LoggingMode.builder().entrypoint(true).endpoint(true).build())
            .phase(LoggingPhase.builder().request(true).response(true).build())
            .content(LoggingContent.builder().headers(true).payload(true).build())
            .build();
        Analytics analytics = Analytics.builder().enabled(true).logging(logging).build();
        return new AnalyticsContext(analytics, new LoggingContext(logging), TracingContext.noop());
    }
}
