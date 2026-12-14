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

import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCapture.ATTR_HTTP_BODY_BINARY;
import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCapture.ATTR_HTTP_BODY_NOT_CAPTURED;
import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCapture.ATTR_HTTP_BODY_NOT_CAPTURED_REASON;
import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCapture.ATTR_HTTP_BODY_SIZE_DECLARED;
import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCapture.ATTR_HTTP_BODY_TRUNCATED;
import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCapture.ATTR_HTTP_BODY_UNCHANGED;
import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCapture.ATTR_HTTP_REQUEST_BODY;
import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCapture.ATTR_HTTP_REQUEST_BODY_SIZE;
import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCapture.ATTR_HTTP_RESPONSE_BODY;
import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCapture.ATTR_HTTP_RESPONSE_BODY_SIZE;
import static io.gravitee.gateway.reactive.policy.tracing.LiveSessionFixture.chunks;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.common.http.HttpMethod;
import io.gravitee.definition.model.v4.analytics.Analytics;
import io.gravitee.definition.model.v4.analytics.logging.Logging;
import io.gravitee.definition.model.v4.analytics.logging.LoggingContent;
import io.gravitee.definition.model.v4.analytics.logging.LoggingMode;
import io.gravitee.definition.model.v4.analytics.logging.LoggingPhase;
import io.gravitee.gateway.api.buffer.Buffer;
import io.gravitee.gateway.core.logging.LoggableContentType;
import io.gravitee.gateway.opentelemetry.TracingContext;
import io.gravitee.gateway.reactive.api.ExecutionPhase;
import io.gravitee.gateway.reactive.api.context.InternalContextAttributes;
import io.gravitee.gateway.reactive.core.context.BufferedBodyReader;
import io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCaptureSettings;
import io.gravitee.gateway.reactive.core.v4.analytics.AnalyticsContext;
import io.gravitee.gateway.reactive.core.v4.analytics.LoggingContext;
import io.gravitee.node.api.opentelemetry.internal.InternalRequest;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.Flowable;
import io.reactivex.rxjava3.core.Maybe;
import io.reactivex.rxjava3.core.MaybeTransformer;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class TracingPolicyHookBodyCaptureTest {

    private static final int MAX_SIZE = 10;
    private static final String JSON = "application/json";
    private static final List<String> BODY_ATTRIBUTES = List.of(
        ATTR_HTTP_REQUEST_BODY,
        ATTR_HTTP_RESPONSE_BODY,
        ATTR_HTTP_BODY_TRUNCATED,
        ATTR_HTTP_BODY_UNCHANGED,
        ATTR_HTTP_BODY_BINARY,
        ATTR_HTTP_BODY_NOT_CAPTURED,
        ATTR_HTTP_BODY_NOT_CAPTURED_REASON,
        ATTR_HTTP_REQUEST_BODY_SIZE,
        ATTR_HTTP_RESPONSE_BODY_SIZE,
        ATTR_HTTP_BODY_SIZE_DECLARED
    );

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
                .allSatisfy(event -> assertThat(event.attributes()).doesNotContainKeys(bodyAttributes()));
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
                .allSatisfy(event -> assertThat(event.attributes()).doesNotContainKeys(bodyAttributes()));
            assertThat(BufferedBodyReader.forRequest(fixture.request).cachedBody()).isNull();
        }

        @Test
        void should_emit_no_event_when_verbose_is_off_even_with_capture_on() {
            // Given
            fixture.withBodyCapture(MAX_SIZE);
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
    class Phases {

        @BeforeEach
        void setUp() {
            fixture.withBodyCapture(MAX_SIZE);
        }

        @Test
        void should_capture_the_request_body_in_the_request_phase() {
            // Given
            fixture.request.withBody(JSON, chunks("{\"a\":1}"), 7);

            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.REQUEST);

            // Then
            assertThat(fixture.event(0).attributes())
                .containsEntry(ATTR_HTTP_REQUEST_BODY, "{\"a\":1}")
                .doesNotContainKey(ATTR_HTTP_RESPONSE_BODY);
        }

        @Test
        void should_capture_the_response_body_in_the_response_phase() {
            // Given
            fixture.response.withBody(JSON, chunks("{\"b\":2}"), 7);

            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.RESPONSE);

            // Then
            assertThat(fixture.event(0).attributes())
                .containsEntry(ATTR_HTTP_RESPONSE_BODY, "{\"b\":2}")
                .doesNotContainKey(ATTR_HTTP_REQUEST_BODY);
        }

        @Test
        void should_capture_nothing_in_a_message_phase() {
            // Given
            fixture.request.withBody(JSON, chunks("{}"), 2);

            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.MESSAGE_REQUEST);

            // Then
            assertThat(fixture.events)
                .hasSize(2)
                .allSatisfy(event -> assertThat(event.attributes()).doesNotContainKeys(bodyAttributes()));
            assertThat(BufferedBodyReader.forRequest(fixture.request).cachedBody()).isNull();
        }
    }

    @Nested
    class PreAndPost {

        @ParameterizedTest
        @EnumSource(value = ExecutionPhase.class, names = { "REQUEST", "RESPONSE" })
        void should_read_the_body_before_the_policy_span_starts(final ExecutionPhase executionPhase) {
            // Given
            fixture.withBodyCapture(MAX_SIZE);
            List<String> timeline = new ArrayList<>();
            Flowable<Buffer> body = chunks("slow", "body").doOnComplete(() -> timeline.add("body read"));
            if (executionPhase == ExecutionPhase.REQUEST) {
                fixture.request.withBody(JSON, body, 8);
            } else {
                fixture.response.withBody(JSON, body, 8);
            }
            when(fixture.tracer.startSpanFrom(any(InternalRequest.class))).thenAnswer(invocation -> {
                timeline.add("span started");
                return fixture.span;
            });

            // When
            fixture.runPolicy(hook, "policy", executionPhase);

            // Then
            assertThat(timeline).containsExactly("body read", "span started");
            assertThat(fixture.event(0).attributes()).containsValue("slowbody");
        }

        @Test
        void should_capture_the_original_body_on_pre_and_the_rewritten_one_on_post() {
            // Given
            fixture.withBodyCapture(MAX_SIZE);
            fixture.request.withBody(JSON, chunks("original"), 8);

            // When
            fixture.runPolicy(hook, "rewrite", ExecutionPhase.REQUEST, () -> fixture.request.onBody(rewriteTo("rewritten")));

            // Then
            assertThat(fixture.event(0).name()).isEqualTo("gravitee.policy.pre");
            assertThat(fixture.event(0).attributes()).containsEntry(ATTR_HTTP_REQUEST_BODY, "original");
            assertThat(fixture.event(1).name()).isEqualTo("gravitee.policy.post");
            assertThat(fixture.event(1).attributes())
                .containsEntry(ATTR_HTTP_REQUEST_BODY, "rewritten")
                .doesNotContainKey(ATTR_HTTP_BODY_UNCHANGED);
        }
    }

    @Nested
    class Unchanged {

        @BeforeEach
        void setUp() {
            fixture.withBodyCapture(MAX_SIZE);
        }

        @Test
        void should_mark_the_body_unchanged_on_post_when_the_policy_does_not_touch_it() {
            // Given
            fixture.request.withBody(JSON, chunks("body"), 4);

            // When
            fixture.runPolicy(hook, "untouched", ExecutionPhase.REQUEST);

            // Then
            assertThat(fixture.event(0).attributes()).containsEntry(ATTR_HTTP_REQUEST_BODY, "body");
            assertThat(fixture.event(1).attributes())
                .containsEntry(ATTR_HTTP_BODY_UNCHANGED, "true")
                .doesNotContainKey(ATTR_HTTP_REQUEST_BODY);
        }

        @Test
        void should_capture_a_body_changed_in_place_by_the_policy() {
            // Given
            fixture.request.withBody(JSON, chunks("body"), 4);

            // When
            fixture.runPolicy(hook, "append", ExecutionPhase.REQUEST, () ->
                fixture.request.onBody(body -> body.map(buffer -> buffer.appendString("+")))
            );

            // Then
            assertThat(fixture.event(0).attributes()).containsEntry(ATTR_HTTP_REQUEST_BODY, "body");
            assertThat(fixture.event(1).attributes())
                .containsEntry(ATTR_HTTP_REQUEST_BODY, "body+")
                .doesNotContainKey(ATTR_HTTP_BODY_UNCHANGED);
        }

        @Test
        void should_compare_a_body_held_off_heap() {
            // Given
            ByteBuf direct = Unpooled.directBuffer().writeBytes("body".getBytes(StandardCharsets.UTF_8));
            fixture.request.withBody(JSON, Flowable.just(Buffer.buffer(direct)), 4);

            // When
            fixture.runPolicy(hook, "untouched", ExecutionPhase.REQUEST);
            fixture.runPolicy(hook, "rewrite", ExecutionPhase.REQUEST, () -> fixture.request.onBody(rewriteTo("rewritten")));

            // Then
            assertThat(fixture.event(1).attributes()).containsEntry(ATTR_HTTP_BODY_UNCHANGED, "true");
            assertThat(fixture.event(3).attributes()).containsEntry(ATTR_HTTP_REQUEST_BODY, "rewritten");
        }

        @Test
        void should_mark_an_untouched_truncated_body_unchanged() {
            // Given
            fixture.request.withChunks(JSON, chunks("0123456789abcdef"));
            fixture.request.headers().set("Transfer-Encoding", "chunked");
            fixture.request.body().test().assertComplete();

            // When
            fixture.runPolicy(hook, "untouched", ExecutionPhase.REQUEST);

            // Then
            assertThat(fixture.event(0).attributes())
                .containsEntry(ATTR_HTTP_REQUEST_BODY, "0123456789")
                .containsEntry(ATTR_HTTP_BODY_TRUNCATED, "true");
            assertThat(fixture.event(1).attributes())
                .containsEntry(ATTR_HTTP_BODY_UNCHANGED, "true")
                .doesNotContainKeys(ATTR_HTTP_REQUEST_BODY, ATTR_HTTP_BODY_TRUNCATED);
        }

        @Test
        void should_mark_the_body_unchanged_on_the_next_policy_pre() {
            // Given
            fixture.request.withBody(JSON, chunks("original"), 8);
            fixture.runPolicy(hook, "rewrite", ExecutionPhase.REQUEST, () -> fixture.request.onBody(rewriteTo("rewritten")));

            // When
            fixture.runPolicy(hook, "next", ExecutionPhase.REQUEST);

            // Then
            assertThat(fixture.event(1).attributes()).containsEntry(ATTR_HTTP_REQUEST_BODY, "rewritten");
            assertThat(fixture.event(2).attributes())
                .containsEntry(ATTR_HTTP_BODY_UNCHANGED, "true")
                .doesNotContainKey(ATTR_HTTP_REQUEST_BODY);
        }

        @Test
        void should_mark_the_body_unchanged_through_two_policies_in_a_row() {
            // Given
            fixture.request.withBody(JSON, chunks("body"), 4);

            // When
            fixture.runPolicy(hook, "first", ExecutionPhase.REQUEST);
            fixture.runPolicy(hook, "second", ExecutionPhase.REQUEST);

            // Then
            assertThat(fixture.events).hasSize(4);
            assertThat(fixture.event(0).attributes()).containsEntry(ATTR_HTTP_REQUEST_BODY, "body");
            assertThat(fixture.events.subList(1, 4)).allSatisfy(event ->
                assertThat(event.attributes()).containsEntry(ATTR_HTTP_BODY_UNCHANGED, "true").doesNotContainKey(ATTR_HTTP_REQUEST_BODY)
            );
        }

        @Test
        void should_track_the_request_and_response_phases_separately() {
            // Given
            fixture.request.withBody(JSON, chunks("same"), 4);
            fixture.response.withBody(JSON, chunks("same"), 4);
            fixture.runPolicy(hook, "on-request", ExecutionPhase.REQUEST);

            // When
            fixture.runPolicy(hook, "on-response", ExecutionPhase.RESPONSE);

            // Then
            assertThat(fixture.event(2).attributes())
                .containsEntry(ATTR_HTTP_RESPONSE_BODY, "same")
                .doesNotContainKey(ATTR_HTTP_BODY_UNCHANGED);
        }

        @Test
        void should_send_a_body_in_full_after_a_policy_emptied_it() {
            // Given
            fixture.request.withBody(JSON, chunks("body"), 4);
            fixture.runPolicy(hook, "empty", ExecutionPhase.REQUEST, () -> fixture.request.onBody(body -> body.filter(buffer -> false)));

            // When
            fixture.runPolicy(hook, "restore", ExecutionPhase.REQUEST, () ->
                fixture.request.onBody(body -> Maybe.just(Buffer.buffer("body")))
            );

            // Then
            assertThat(fixture.event(0).attributes()).containsEntry(ATTR_HTTP_REQUEST_BODY, "body");
            assertThat(fixture.event(3).attributes())
                .containsEntry(ATTR_HTTP_REQUEST_BODY, "body")
                .doesNotContainKey(ATTR_HTTP_BODY_UNCHANGED);
        }

        @Test
        void should_send_a_body_in_full_after_a_policy_replaced_it_with_an_empty_buffer() {
            // Given
            fixture.request.withBody(JSON, chunks("body"), 4);
            fixture.runPolicy(hook, "empty", ExecutionPhase.REQUEST, () -> fixture.request.onBody(body -> Maybe.just(Buffer.buffer())));
            fixture.request.body(Buffer.buffer("body"));

            // When
            fixture.runPolicy(hook, "next", ExecutionPhase.REQUEST);

            // Then
            assertThat(fixture.event(2).attributes())
                .containsEntry(ATTR_HTTP_REQUEST_BODY, "body")
                .doesNotContainKey(ATTR_HTTP_BODY_UNCHANGED);
        }

        @Test
        void should_send_the_next_body_in_full_after_a_not_captured_event() {
            // Given
            fixture.request.withBody(JSON, chunks("body"), 4);
            fixture.runPolicy(hook, "stream", ExecutionPhase.REQUEST, () -> {
                fixture.request.headers().remove("Content-Length");
                fixture.request.headers().set("Transfer-Encoding", "chunked");
                fixture.request.chunks(chunks("bo", "dy"));
                return Completable.complete();
            });

            // When
            fixture.runPolicy(hook, "buffer", ExecutionPhase.REQUEST, () -> fixture.request.onBody(rewriteTo("body")));

            // Then
            assertThat(fixture.event(0).attributes()).containsEntry(ATTR_HTTP_REQUEST_BODY, "body");
            assertThat(fixture.event(1).attributes()).containsEntry(ATTR_HTTP_BODY_NOT_CAPTURED, "true");
            assertThat(fixture.event(2).attributes()).containsEntry(ATTR_HTTP_BODY_NOT_CAPTURED, "true");
            assertThat(fixture.event(3).attributes())
                .containsEntry(ATTR_HTTP_REQUEST_BODY, "body")
                .doesNotContainKey(ATTR_HTTP_BODY_UNCHANGED);
        }
    }

    @Nested
    class Sizes {

        @BeforeEach
        void setUp() {
            fixture.withBodyCapture(MAX_SIZE);
        }

        @Test
        void should_capture_a_body_whose_content_length_is_below_the_max_size() {
            // Given
            fixture.request.withBody(JSON, chunks("123456789"), 9);

            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.REQUEST);

            // Then
            assertThat(fixture.event(0).attributes())
                .containsEntry(ATTR_HTTP_REQUEST_BODY, "123456789")
                .doesNotContainKeys(ATTR_HTTP_BODY_TRUNCATED, ATTR_HTTP_REQUEST_BODY_SIZE);
        }

        @Test
        void should_capture_a_body_whose_content_length_equals_the_max_size() {
            // Given
            fixture.request.withBody(JSON, chunks("1234567890"), 10);

            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.REQUEST);

            // Then
            assertThat(fixture.event(0).attributes())
                .containsEntry(ATTR_HTTP_REQUEST_BODY, "1234567890")
                .doesNotContainKey(ATTR_HTTP_BODY_TRUNCATED);
        }

        @Test
        void should_not_buffer_a_body_whose_content_length_is_above_the_max_size() {
            // Given
            fixture.request.withBody(JSON, chunks("12345", "678901"), 11);

            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.REQUEST);

            // Then
            assertThat(fixture.events).allSatisfy(event ->
                assertThat(event.attributes())
                    .containsEntry(ATTR_HTTP_BODY_NOT_CAPTURED, "true")
                    .containsEntry(ATTR_HTTP_BODY_NOT_CAPTURED_REASON, "max_size")
                    .containsEntry(ATTR_HTTP_BODY_SIZE_DECLARED, 11L)
                    .doesNotContainKeys(ATTR_HTTP_REQUEST_BODY, ATTR_HTTP_REQUEST_BODY_SIZE)
            );
            assertThat(BufferedBodyReader.forRequest(fixture.request).cachedBody()).isNull();
            fixture.request.chunks().map(Buffer::toString).test().assertValues("12345", "678901");
        }

        @Test
        void should_not_buffer_a_chunked_body_and_leave_its_chunks_intact() {
            // Given
            fixture.request.withChunks(JSON, chunks("chunk-1", "chunk-2"));
            fixture.request.headers().set("Transfer-Encoding", "chunked");

            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.REQUEST);

            // Then
            assertThat(fixture.events).allSatisfy(event ->
                assertThat(event.attributes())
                    .containsEntry(ATTR_HTTP_BODY_NOT_CAPTURED, "true")
                    .containsEntry(ATTR_HTTP_BODY_NOT_CAPTURED_REASON, "size_unknown")
                    .doesNotContainKeys(ATTR_HTTP_REQUEST_BODY, ATTR_HTTP_REQUEST_BODY_SIZE, ATTR_HTTP_BODY_SIZE_DECLARED)
            );
            fixture.request.chunks().map(Buffer::toString).test().assertValues("chunk-1", "chunk-2");
        }

        @Test
        void should_add_nothing_for_a_request_without_content_length_nor_transfer_encoding() {
            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.REQUEST);

            // Then
            assertThat(fixture.events)
                .hasSize(2)
                .allSatisfy(event -> assertThat(event.attributes()).doesNotContainKeys(bodyAttributes()));
        }

        @Test
        void should_not_capture_a_response_without_content_length() {
            // Given
            fixture.response.withChunks(JSON, chunks("response"));

            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.RESPONSE);

            // Then
            assertThat(fixture.event(0).attributes())
                .containsEntry(ATTR_HTTP_BODY_NOT_CAPTURED, "true")
                .containsEntry(ATTR_HTTP_BODY_NOT_CAPTURED_REASON, "size_unknown")
                .doesNotContainKey(ATTR_HTTP_RESPONSE_BODY);
            assertThat(BufferedBodyReader.forResponse(fixture.response).cachedBody()).isNull();
        }

        @ParameterizedTest
        @ValueSource(ints = { 100, 101, 204, 304 })
        void should_mark_nothing_for_a_response_status_without_body(final int status) {
            // Given
            fixture.response.status(status);
            fixture.response.withChunks(null, Flowable.empty());

            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.RESPONSE);

            // Then
            assertThat(fixture.events)
                .hasSize(2)
                .allSatisfy(event -> assertThat(event.attributes()).doesNotContainKeys(bodyAttributes()));
            assertThat(BufferedBodyReader.forResponse(fixture.response).cachedBody()).isNull();
        }

        @Test
        void should_mark_nothing_for_the_response_to_a_head_request() {
            // Given
            fixture.request.method(HttpMethod.HEAD);
            fixture.response.status(200);
            fixture.response.withChunks(JSON, Flowable.empty());

            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.RESPONSE);

            // Then
            assertThat(fixture.events)
                .hasSize(2)
                .allSatisfy(event -> assertThat(event.attributes()).doesNotContainKeys(bodyAttributes()));
            assertThat(BufferedBodyReader.forResponse(fixture.response).cachedBody()).isNull();
        }

        @Test
        void should_give_the_declared_size_of_a_response_body_above_the_max_size() {
            // Given
            fixture.response.withBody(JSON, chunks("0123456789abcdef"), 16);

            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.RESPONSE);

            // Then
            assertThat(fixture.event(0).attributes())
                .containsEntry(ATTR_HTTP_BODY_NOT_CAPTURED, "true")
                .containsEntry(ATTR_HTTP_BODY_NOT_CAPTURED_REASON, "max_size")
                .containsEntry(ATTR_HTTP_BODY_SIZE_DECLARED, 16L)
                .doesNotContainKeys(ATTR_HTTP_RESPONSE_BODY, ATTR_HTTP_RESPONSE_BODY_SIZE, ATTR_HTTP_REQUEST_BODY_SIZE);
        }

        @Test
        void should_cut_an_already_buffered_body_larger_than_the_max_size() {
            // Given
            fixture.request.withChunks(JSON, chunks("0123456789abcdef"));
            fixture.request.headers().set("Transfer-Encoding", "chunked");
            fixture.request.body().test().assertComplete();

            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.REQUEST);

            // Then
            assertThat(fixture.event(0).attributes())
                .containsEntry(ATTR_HTTP_REQUEST_BODY, "0123456789")
                .containsEntry(ATTR_HTTP_BODY_TRUNCATED, "true")
                .containsEntry(ATTR_HTTP_REQUEST_BODY_SIZE, 16L);
            fixture.request.body().map(Buffer::toString).test().assertValue("0123456789abcdef");
        }

        @Test
        void should_cut_to_the_max_size_a_body_larger_than_its_stale_content_length() {
            // Given
            fixture.request.withBody(JSON, chunks("0123456789abcdef"), 5);

            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.REQUEST);

            // Then
            assertThat(fixture.event(0).attributes())
                .containsEntry(ATTR_HTTP_REQUEST_BODY, "0123456789")
                .containsEntry(ATTR_HTTP_BODY_TRUNCATED, "true")
                .containsEntry(ATTR_HTTP_REQUEST_BODY_SIZE, 16L);
        }

        @Test
        void should_add_nothing_for_a_content_length_of_zero() {
            // Given
            fixture.request.withBody(JSON, Flowable.empty(), 0);

            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.REQUEST);

            // Then
            assertThat(fixture.events)
                .hasSize(2)
                .allSatisfy(event -> assertThat(event.attributes()).doesNotContainKeys(bodyAttributes()));
            assertThat(BufferedBodyReader.forRequest(fixture.request).cachedBody()).isNull();
        }

        @ParameterizedTest
        @ValueSource(strings = { "", "not-a-number", "-1" })
        void should_not_buffer_a_body_whose_content_length_is_invalid(final String contentLength) {
            // Given
            fixture.request.withChunks(JSON, chunks("body"));
            fixture.request.headers().set("Content-Length", contentLength);

            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.REQUEST);

            // Then
            assertThat(fixture.events).allSatisfy(event ->
                assertThat(event.attributes())
                    .containsEntry(ATTR_HTTP_BODY_NOT_CAPTURED, "true")
                    .containsEntry(ATTR_HTTP_BODY_NOT_CAPTURED_REASON, "size_unknown")
                    .doesNotContainKey(ATTR_HTTP_REQUEST_BODY)
            );
            assertThat(BufferedBodyReader.forRequest(fixture.request).cachedBody()).isNull();
            fixture.request.chunks().map(Buffer::toString).test().assertValues("body");
        }
    }

    @Nested
    class Text {

        @BeforeEach
        void setUp() {
            fixture.withBodyCapture(MAX_SIZE);
        }

        @ParameterizedTest
        @ValueSource(strings = { "application/json", "application/xml", "application/x-www-form-urlencoded", "application/graphql", "" })
        void should_capture_a_text_body(final String contentType) {
            // Given
            fixture.request.withBody(contentType.isEmpty() ? null : contentType, chunks("a=1"), 3);

            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.REQUEST);

            // Then
            assertThat(fixture.event(0).attributes()).containsEntry(ATTR_HTTP_REQUEST_BODY, "a=1").doesNotContainKey(ATTR_HTTP_BODY_BINARY);
        }

        @ParameterizedTest
        @ValueSource(strings = { "image/png", "application/octet-stream" })
        void should_mark_a_binary_body_without_buffering_it(final String contentType) {
            // Given
            fixture.request.withBody(contentType, chunks("binary"), 6);

            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.REQUEST);

            // Then
            assertThat(fixture.events).allSatisfy(event ->
                assertThat(event.attributes()).containsEntry(ATTR_HTTP_BODY_BINARY, "true").doesNotContainKey(ATTR_HTTP_REQUEST_BODY)
            );
            assertThat(BufferedBodyReader.forRequest(fixture.request).cachedBody()).isNull();
        }

        @ParameterizedTest
        @ValueSource(strings = { "gzip", "br", "deflate", " GZIP " })
        void should_mark_an_encoded_body_binary_without_buffering_it(final String contentEncoding) {
            // Given
            fixture.request.withBody(JSON, chunks("zipped"), 6);
            fixture.request.headers().set("Content-Encoding", contentEncoding);

            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.REQUEST);

            // Then
            assertThat(fixture.events).allSatisfy(event ->
                assertThat(event.attributes()).containsEntry(ATTR_HTTP_BODY_BINARY, "true").doesNotContainKey(ATTR_HTTP_REQUEST_BODY)
            );
            assertThat(BufferedBodyReader.forRequest(fixture.request).cachedBody()).isNull();
        }

        @Test
        void should_capture_a_body_with_the_identity_content_encoding() {
            // Given
            fixture.request.withBody(JSON, chunks("{}"), 2);
            fixture.request.headers().set("Content-Encoding", "identity");

            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.REQUEST);

            // Then
            assertThat(fixture.event(0).attributes()).containsEntry(ATTR_HTTP_REQUEST_BODY, "{}").doesNotContainKey(ATTR_HTTP_BODY_BINARY);
        }

        @Test
        void should_mark_an_already_buffered_binary_body_without_capturing_it() {
            // Given
            fixture.request.withBody("image/png", chunks("binary"), 6);
            fixture.request.body().test().assertComplete();

            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.REQUEST);

            // Then
            assertThat(fixture.events).allSatisfy(event ->
                assertThat(event.attributes()).containsEntry(ATTR_HTTP_BODY_BINARY, "true").doesNotContainKey(ATTR_HTTP_REQUEST_BODY)
            );
            fixture.request.body().map(Buffer::toString).test().assertValue("binary");
        }

        @Test
        void should_honour_the_per_request_loggable_content_type_override() {
            // Given
            fixture.ctx.putInternalAttribute(
                InternalContextAttributes.ATTR_INTERNAL_OVERRIDE_LOGGABLE_CONTENT_TYPE_PATTERN,
                Pattern.compile("application/json")
            );
            fixture.request.withBody("image/png", chunks("png"), 3);
            fixture.response.withBody(JSON, chunks("{}"), 2);

            // When
            fixture.runPolicy(hook, "on-request", ExecutionPhase.REQUEST);
            fixture.runPolicy(hook, "on-response", ExecutionPhase.RESPONSE);

            // Then
            assertThat(fixture.event(0).attributes()).containsEntry(ATTR_HTTP_REQUEST_BODY, "png");
            assertThat(fixture.event(2).attributes())
                .containsEntry(ATTR_HTTP_BODY_BINARY, "true")
                .doesNotContainKey(ATTR_HTTP_RESPONSE_BODY);
        }

        @Test
        void should_drop_a_multi_byte_character_cut_in_the_middle() {
            // Given "ééé" is 6 bytes in UTF-8: a cut at 5 bytes leaves half of the last character.
            fixture.withBodyCapture(5);
            fixture.request.withChunks("text/plain; charset=UTF-8", chunks("ééé"));
            fixture.request.headers().set("Transfer-Encoding", "chunked");
            fixture.request.body().test().assertComplete();

            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.REQUEST);

            // Then
            assertThat(fixture.event(0).attributes())
                .containsEntry(ATTR_HTTP_REQUEST_BODY, "éé")
                .containsEntry(ATTR_HTTP_BODY_TRUNCATED, "true");
        }

        @Test
        void should_cut_a_body_that_grows_once_encoded_in_utf8_to_the_max_size() {
            // Given "éééééééééé" is 10 bytes in ISO-8859-1, within the max size, but 20 bytes once exported in UTF-8.
            byte[] latin1 = "éééééééééé".getBytes(StandardCharsets.ISO_8859_1);
            fixture.request.withBody("text/plain; charset=ISO-8859-1", Flowable.just(Buffer.buffer(latin1)), latin1.length);

            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.REQUEST);

            // Then
            assertThat(fixture.event(0).attributes())
                .containsEntry(ATTR_HTTP_REQUEST_BODY, "ééééé")
                .containsEntry(ATTR_HTTP_BODY_TRUNCATED, "true");
        }

        @Test
        void should_cut_the_replacement_characters_of_an_undecodable_body_to_the_max_size() {
            // Given 10 bytes that are not UTF-8: each one is decoded as U+FFFD, 3 bytes once exported in UTF-8.
            byte[] notUtf8 = new byte[10];
            Arrays.fill(notUtf8, (byte) 0xFF);
            fixture.request.withBody("text/plain", Flowable.just(Buffer.buffer(notUtf8)), notUtf8.length);

            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.REQUEST);

            // Then
            assertThat(fixture.event(0).attributes())
                .containsEntry(ATTR_HTTP_REQUEST_BODY, "���")
                .containsEntry(ATTR_HTTP_BODY_TRUNCATED, "true");
        }

        @Test
        void should_decode_the_body_with_the_charset_of_the_content_type() {
            // Given
            byte[] latin1 = "café".getBytes(StandardCharsets.ISO_8859_1);
            fixture.request.withBody("text/plain; charset=ISO-8859-1", Flowable.just(Buffer.buffer(latin1)), latin1.length);

            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.REQUEST);

            // Then
            assertThat(fixture.event(0).attributes()).containsEntry(ATTR_HTTP_REQUEST_BODY, "café");
        }

        @ParameterizedTest
        @ValueSource(strings = { "utf8mb4", "", "\"not a charset\"" })
        void should_decode_a_body_with_an_unknown_charset_as_utf8(final String charset) {
            // Given
            byte[] utf8 = "café".getBytes(StandardCharsets.UTF_8);
            fixture.request.withBody("text/plain; charset=" + charset, Flowable.just(Buffer.buffer(utf8)), utf8.length);

            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.REQUEST);

            // Then
            assertThat(fixture.event(0).attributes()).containsEntry(ATTR_HTTP_REQUEST_BODY, "café");
        }
    }

    @Nested
    class PayloadLoggingSettings {

        @Test
        void should_mark_a_content_type_excluded_by_the_gateway_binary() {
            // Given
            fixture.withBodyCapture(
                new LiveSessionBodyCaptureSettings(
                    MAX_SIZE,
                    excluding("application/xml"),
                    () -> false,
                    LiveSessionFixture.unlimitedBudget()
                )
            );
            fixture.request.withBody("application/xml", chunks("<a/>"), 4);

            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.REQUEST);

            // Then
            assertThat(fixture.event(0).attributes())
                .containsEntry(ATTR_HTTP_BODY_BINARY, "true")
                .doesNotContainKey(ATTR_HTTP_REQUEST_BODY);
        }

        @Test
        void should_capture_a_content_type_the_gateway_list_no_longer_excludes() {
            // Given
            fixture.withBodyCapture(
                new LiveSessionBodyCaptureSettings(
                    MAX_SIZE,
                    excluding("application/xml"),
                    () -> false,
                    LiveSessionFixture.unlimitedBudget()
                )
            );
            fixture.request.withBody("application/pdf", chunks("pdf"), 3);

            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.REQUEST);

            // Then
            assertThat(fixture.event(0).attributes()).containsEntry(ATTR_HTTP_REQUEST_BODY, "pdf");
        }

        @Test
        void should_not_buffer_a_body_while_the_memory_pressure_guard_is_active() {
            // Given
            fixture.withBodyCapture(
                new LiveSessionBodyCaptureSettings(MAX_SIZE, new LoggableContentType(), () -> true, LiveSessionFixture.unlimitedBudget())
            );
            fixture.request.withBody(JSON, chunks("{}"), 2);

            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.REQUEST);

            // Then
            assertThat(fixture.events).allSatisfy(event ->
                assertThat(event.attributes())
                    .containsEntry(ATTR_HTTP_BODY_NOT_CAPTURED, "true")
                    .containsEntry(ATTR_HTTP_BODY_NOT_CAPTURED_REASON, "memory_pressure")
                    .containsEntry(ATTR_HTTP_BODY_SIZE_DECLARED, 2L)
                    .doesNotContainKeys(ATTR_HTTP_REQUEST_BODY, ATTR_HTTP_REQUEST_BODY_SIZE)
            );
            assertThat(BufferedBodyReader.forRequest(fixture.request).cachedBody()).isNull();
        }

        @Test
        void should_not_capture_an_already_buffered_body_while_the_memory_pressure_guard_is_active() {
            // Given
            fixture.withBodyCapture(
                new LiveSessionBodyCaptureSettings(MAX_SIZE, new LoggableContentType(), () -> true, LiveSessionFixture.unlimitedBudget())
            );
            fixture.request.withBody(JSON, chunks("{}"), 2);
            fixture.request.body().test().assertComplete();

            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.REQUEST);

            // Then
            assertThat(fixture.events).allSatisfy(event ->
                assertThat(event.attributes())
                    .containsEntry(ATTR_HTTP_BODY_NOT_CAPTURED, "true")
                    .containsEntry(ATTR_HTTP_BODY_NOT_CAPTURED_REASON, "memory_pressure")
                    .doesNotContainKey(ATTR_HTTP_REQUEST_BODY)
            );
            fixture.request.body().map(Buffer::toString).test().assertValue("{}");
        }

        @Test
        void should_add_nothing_for_a_request_without_body_while_the_memory_pressure_guard_is_active() {
            // Given
            fixture.withBodyCapture(
                new LiveSessionBodyCaptureSettings(MAX_SIZE, new LoggableContentType(), () -> true, LiveSessionFixture.unlimitedBudget())
            );

            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.REQUEST);

            // Then
            assertThat(fixture.events)
                .hasSize(2)
                .allSatisfy(event -> assertThat(event.attributes()).doesNotContainKeys(bodyAttributes()));
        }

        private static LoggableContentType excluding(final String excludedResponseTypes) {
            LoggableContentType loggableContentType = new LoggableContentType();
            loggableContentType.setExcludedResponseTypes(excludedResponseTypes);
            return loggableContentType;
        }
    }

    @Nested
    class LoggingInterceptors {

        // The endpoint log interceptors are registered by the logging invoker hook, after the request policies and before
        // the backend response chunks are set: these tests follow that order.

        @Test
        void should_let_the_endpoint_request_log_see_the_rewritten_body_once() {
            // Given
            fixture.withBodyCapture(MAX_SIZE);
            fixture.request.withBody(JSON, chunks("original"), 8);
            List<String> logged = new ArrayList<>();
            fixture.runPolicy(hook, "rewrite", ExecutionPhase.REQUEST, () -> fixture.request.onBody(rewriteTo("rewritten")));

            // When
            fixture.request.registerBuffersInterceptor(upstream -> upstream.doOnNext(buffer -> logged.add(buffer.toString())));
            fixture.request.chunks().test().assertComplete();

            // Then
            assertThat(fixture.event(0).attributes()).containsEntry(ATTR_HTTP_REQUEST_BODY, "original");
            assertThat(logged).containsExactly("rewritten");
        }

        @Test
        void should_let_the_endpoint_response_log_see_the_backend_body_once() {
            // Given
            fixture.withBodyCapture(MAX_SIZE);
            List<String> logged = new ArrayList<>();
            fixture.response.registerBuffersInterceptor(upstream -> upstream.doOnNext(buffer -> logged.add(buffer.toString())));
            fixture.response.withBody(JSON, chunks("original"), 8);

            // When
            fixture.runPolicy(hook, "rewrite", ExecutionPhase.RESPONSE, () -> fixture.response.onBody(rewriteTo("rewritten")));
            fixture.response.chunks().map(Buffer::toString).test().assertValue("rewritten");

            // Then
            assertThat(fixture.event(0).attributes()).containsEntry(ATTR_HTTP_RESPONSE_BODY, "original");
            assertThat(fixture.event(1).attributes()).containsEntry(ATTR_HTTP_RESPONSE_BODY, "rewritten");
            assertThat(logged).containsExactly("original");
        }
    }

    @Nested
    class Errors {

        @BeforeEach
        void setUp() {
            fixture.withBodyCapture(MAX_SIZE);
        }

        @Test
        void should_hand_the_body_flow_error_to_the_next_reader_of_the_body() {
            // Given
            IOException failure = new IOException("connection reset");
            fixture.request.withBody(JSON, Flowable.error(failure), 4);

            // When
            hook.pre("policy", fixture.ctx, ExecutionPhase.REQUEST).test().assertComplete();

            // Then
            assertThat(fixture.event(0).attributes()).doesNotContainKeys(bodyAttributes());
            fixture.request.body().test().assertError(failure);
        }

        @Test
        void should_end_the_span_when_the_body_flow_fails_on_post() {
            // Given
            IOException failure = new IOException("connection reset");
            fixture.request.withBody(JSON, chunks("body"), 4);
            hook.pre("policy", fixture.ctx, ExecutionPhase.REQUEST).test().assertComplete();
            fixture.request.chunks(Flowable.error(failure));

            // When
            hook.post("policy", fixture.ctx, ExecutionPhase.REQUEST).test().assertComplete();

            // Then
            assertThat(fixture.event(1).attributes()).doesNotContainKeys(bodyAttributes());
            verify(fixture.tracer).end(fixture.span);
            fixture.request.body().test().assertError(failure);
        }

        @Test
        void should_emit_the_event_without_body_and_end_the_span_when_the_capture_fails() {
            // Given a released buffer, whose bytes can no longer be read, makes the capture fail
            ByteBuf released = Unpooled.directBuffer().writeBytes("body".getBytes(StandardCharsets.UTF_8));
            Buffer body = Buffer.buffer(released);
            released.release();
            fixture.request.withBody(JSON, Flowable.just(body), 4);

            // When
            fixture.runPolicy(hook, "policy", ExecutionPhase.REQUEST);

            // Then
            assertThat(fixture.events)
                .hasSize(2)
                .allSatisfy(event -> assertThat(event.attributes()).doesNotContainKey(ATTR_HTTP_REQUEST_BODY));
            verify(fixture.tracer).end(fixture.span);
            fixture.request.body().test().assertValue(body);
        }

        @Test
        void should_send_a_body_in_full_after_a_failed_capture() {
            // Given a released buffer, whose bytes can no longer be read, makes the capture of the post event fail
            ByteBuf released = Unpooled.directBuffer().writeBytes("body".getBytes(StandardCharsets.UTF_8));
            released.release();
            fixture.request.withBody(JSON, chunks("body"), 4);
            fixture.runPolicy(hook, "release", ExecutionPhase.REQUEST, () ->
                fixture.request.onBody(body -> Maybe.just(Buffer.buffer(released)))
            );
            fixture.request.body(Buffer.buffer("body"));

            // When
            fixture.runPolicy(hook, "next", ExecutionPhase.REQUEST);

            // Then
            assertThat(fixture.event(2).attributes())
                .containsEntry(ATTR_HTTP_REQUEST_BODY, "body")
                .doesNotContainKey(ATTR_HTTP_BODY_UNCHANGED);
        }
    }

    private static String[] bodyAttributes() {
        return BODY_ATTRIBUTES.toArray(String[]::new);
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
