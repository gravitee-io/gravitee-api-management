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

import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCapture.ATTR_HTTP_BODY_BINARY;
import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCapture.ATTR_HTTP_BODY_NOT_CAPTURED;
import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCapture.ATTR_HTTP_BODY_NOT_CAPTURED_REASON;
import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCapture.ATTR_HTTP_BODY_SIZE_DECLARED;
import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCapture.ATTR_HTTP_REQUEST_BODY_ID;
import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCapture.ATTR_HTTP_RESPONSE_BODY_ID;
import static io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCaptureSettings.ATTR_INTERNAL_LIVE_SESSION_BODY_CAPTURE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.gravitee.common.http.HttpMethod;
import io.gravitee.gateway.api.buffer.Buffer;
import io.gravitee.gateway.api.http.HttpHeaders;
import io.gravitee.gateway.core.logging.LoggableContentType;
import io.gravitee.gateway.reactive.api.ExecutionPhase;
import io.gravitee.gateway.reactive.api.context.InternalContextAttributes;
import io.gravitee.gateway.reactive.core.context.AbstractRequest;
import io.gravitee.gateway.reactive.core.context.AbstractResponse;
import io.gravitee.gateway.reactive.core.context.BufferedBodyReader;
import io.gravitee.gateway.reactive.core.context.DefaultExecutionContext;
import io.gravitee.gateway.reactive.core.context.MutableRequest;
import io.gravitee.node.opentelemetry.tracer.span.OpenTelemetrySpan;
import io.netty.buffer.Unpooled;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.TraceFlags;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.context.Context;
import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.logs.data.LogRecordData;
import io.opentelemetry.sdk.logs.export.LogRecordExporter;
import io.opentelemetry.sdk.resources.Resource;
import io.reactivex.rxjava3.core.Flowable;
import io.reactivex.rxjava3.core.Maybe;
import io.reactivex.rxjava3.processors.UnicastProcessor;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LiveSessionBodyCaptureTest {

    private static final int MAX_SIZE = 2048;
    private static final String JSON = "application/json";
    private static final String TRACE_ID = "0af7651916cd43dd8448eb211c80319c";
    private static final String FIRST_SPAN = "b7ad6b7169203331";
    private static final String NEXT_SPAN = "b7ad6b7169203332";

    private final RecordingExporter exporter = new RecordingExporter();
    private final LiveSessionBodyBudget budget = new LiveSessionBodyBudget(100 * 1024);
    private final LiveSessionBodySender sender = new LiveSessionBodySender(exporter, budget, MAX_SIZE);
    private final long idle = budget.reserved();
    private final LiveSessionBodyCapture cut = new LiveSessionBodyCapture();
    private final TestRequest request = new TestRequest();
    private final TestResponse response = new TestResponse();
    private final DefaultExecutionContext ctx = new DefaultExecutionContext(request, response);

    private LiveSessionBodies awaitingDecision;

    LiveSessionBodyCaptureTest() {
        withSession(false);
    }

    @AfterEach
    void tearDown() {
        sender.stop();
    }

    @Nested
    class Follow {

        @Test
        void should_send_the_body_once_it_has_flowed_linked_to_the_span_of_its_event() {
            // Given
            request.withBody(JSON, "{}");

            // When
            Map<String, Object> event = capture(ExecutionPhase.REQUEST, FIRST_SPAN);

            // Then
            assertThat(event).containsOnlyKeys(ATTR_HTTP_REQUEST_BODY_ID);
            assertThat(BufferedBodyReader.forRequest(request).cachedBody()).isNull();
            assertThat(budget.reserved()).isEqualTo(idle);

            // When
            read(request);

            // Then
            LogRecordData log = onlyLog();
            assertThat(log.getBody().asString()).isEqualTo("{}");
            assertThat(attribute(log, "id")).isEqualTo(event.get(ATTR_HTTP_REQUEST_BODY_ID));
            assertThat(log.getSpanContext().getTraceId()).isEqualTo(TRACE_ID);
            assertThat(log.getSpanContext().getSpanId()).isEqualTo(FIRST_SPAN);
            awaitIdle();
        }

        @Test
        void should_let_each_chunk_reach_its_reader_before_the_next_one_arrives() {
            // Given
            UnicastProcessor<Buffer> backend = UnicastProcessor.create();
            response.withChunks(JSON, backend);
            capture(ExecutionPhase.RESPONSE, FIRST_SPAN);
            var client = response.chunks().map(Buffer::toString).test();

            // When
            backend.onNext(Buffer.buffer("first"));

            // Then
            client.assertValues("first");
            backend.onNext(Buffer.buffer("second"));
            backend.onComplete();
            client.assertValues("first", "second").assertComplete();
            assertThat(onlyLog().getBody().asString()).isEqualTo("firstsecond");
        }

        @Test
        void should_take_a_body_already_buffered() {
            // Given
            request.withBody(JSON, "buffered");
            request.body().test().assertComplete();

            // When
            capture(ExecutionPhase.REQUEST, FIRST_SPAN);

            // Then
            assertThat(onlyLog().getBody().asString()).isEqualTo("buffered");
            request.body().map(Buffer::toString).test().assertValue("buffered");
        }

        @Test
        void should_send_a_chunked_body_of_zero_bytes_without_a_reason() {
            // Given
            response.withChunks(JSON, Flowable.empty());
            capture(ExecutionPhase.RESPONSE, FIRST_SPAN);

            // When
            response.chunks().test().assertComplete();

            // Then
            LogRecordData log = onlyLog();
            assertThat(log.getBody().asString()).isEmpty();
            assertThat(log.getAttributes().get(AttributeKey.longKey("gravitee.live_session.body.size"))).isZero();
            assertThat(attribute(log, "not_captured_reason")).isNull();
        }

        @Test
        void should_not_send_a_body_above_the_max_size_and_tell_its_declared_size() {
            // Given
            request.withBody(JSON, "a".repeat(MAX_SIZE + 1));
            capture(ExecutionPhase.REQUEST, FIRST_SPAN);

            // When
            read(request);

            // Then
            LogRecordData log = onlyLog();
            assertThat(log.getBody().asString()).isEmpty();
            assertThat(attribute(log, "not_captured_reason")).isEqualTo("max_size");
            assertThat(log.getAttributes().get(AttributeKey.longKey("gravitee.live_session.body.size_declared"))).isEqualTo(MAX_SIZE + 1L);
        }

        @Test
        void should_follow_only_the_first_reading() {
            // Given
            request.withBody(JSON, "{}");
            capture(ExecutionPhase.REQUEST, FIRST_SPAN);
            Flowable<Buffer> chunks = request.chunks();
            chunks.test().assertComplete();

            // When
            chunks.map(Buffer::toString).test().assertValues("{}").assertComplete();

            // Then
            assertThat(onlyLog().getBody().asString()).isEqualTo("{}");
        }

        @ParameterizedTest
        @ValueSource(strings = { "utf8mb4", "", "\"not a charset\"" })
        void should_read_an_unknown_charset_as_utf8(final String charset) {
            // Given
            request.withBody("text/plain; charset=" + charset, "café");
            capture(ExecutionPhase.REQUEST, FIRST_SPAN);

            // When
            read(request);

            // Then
            assertThat(onlyLog().getBody().asString()).isEqualTo("café");
        }

        @Test
        void should_read_the_charset_of_the_content_type() {
            // Given
            request.withChunks(
                "text/plain; charset=ISO-8859-1",
                Flowable.just(Buffer.buffer("café".getBytes(StandardCharsets.ISO_8859_1)))
            );
            capture(ExecutionPhase.REQUEST, FIRST_SPAN);

            // When
            read(request);

            // Then
            assertThat(onlyLog().getBody().asString()).isEqualTo("café");
        }
    }

    @Nested
    class Ids {

        @Test
        void should_keep_the_id_of_a_body_nothing_has_read() {
            // Given
            request.withBody(JSON, "{}");
            Map<String, Object> first = capture(ExecutionPhase.REQUEST, FIRST_SPAN);

            // When
            Map<String, Object> next = capture(ExecutionPhase.REQUEST, NEXT_SPAN);

            // Then
            assertThat(next).isEqualTo(first);
            read(request);
            assertThat(onlyLog().getSpanContext().getSpanId()).isEqualTo(FIRST_SPAN);
        }

        @Test
        void should_keep_the_id_of_a_body_that_was_only_read() {
            // Given
            request.withBody(JSON, "{}");
            Map<String, Object> first = capture(ExecutionPhase.REQUEST, FIRST_SPAN);
            request.body().test().assertComplete();

            // When
            Map<String, Object> next = capture(ExecutionPhase.REQUEST, NEXT_SPAN);

            // Then
            assertThat(next).isEqualTo(first);
            onlyLog();
        }

        @Test
        void should_keep_the_id_of_a_body_set_again_with_the_same_content() {
            // Given
            request.withBody(JSON, "{}");
            Map<String, Object> first = capture(ExecutionPhase.REQUEST, FIRST_SPAN);
            request
                .onBody(body -> body.map(buffer -> Buffer.buffer("{}")))
                .test()
                .assertComplete();

            // When
            Map<String, Object> next = capture(ExecutionPhase.REQUEST, NEXT_SPAN);

            // Then
            assertThat(next).isEqualTo(first);
            assertThat(capture(ExecutionPhase.REQUEST, NEXT_SPAN)).isEqualTo(first);
            onlyLog();
        }

        @ParameterizedTest
        @EnumSource(Change.class)
        void should_give_a_new_id_to_a_changed_body(final Change change) {
            // Given
            request.withBody(JSON, "original");
            Map<String, Object> first = capture(ExecutionPhase.REQUEST, FIRST_SPAN);
            change.apply(request);

            // When
            Map<String, Object> next = capture(ExecutionPhase.REQUEST, NEXT_SPAN);

            // Then
            assertThat(next).containsOnlyKeys(ATTR_HTTP_REQUEST_BODY_ID).isNotEqualTo(first);
            read(request);
            LogRecordData changed = logOf(next.get(ATTR_HTTP_REQUEST_BODY_ID));
            assertThat(changed.getBody().asString()).isEqualTo("original+");
            assertThat(changed.getSpanContext().getSpanId()).isEqualTo(NEXT_SPAN);
            assertThat(logOf(first.get(ATTR_HTTP_REQUEST_BODY_ID)).getBody().asString()).isEqualTo("original");
        }

        @Test
        void should_give_a_new_id_to_a_body_restored_after_a_policy_emptied_it() {
            // Given
            request.withBody(JSON, "{}");
            Map<String, Object> first = capture(ExecutionPhase.REQUEST, FIRST_SPAN);
            request
                .onBody(body -> body.filter(buffer -> false))
                .test()
                .assertComplete();
            assertThat(capture(ExecutionPhase.REQUEST, NEXT_SPAN)).isEmpty();
            request.body(Buffer.buffer("{}"));

            // When
            Map<String, Object> next = capture(ExecutionPhase.REQUEST, NEXT_SPAN);

            // Then
            assertThat(next).containsOnlyKeys(ATTR_HTTP_REQUEST_BODY_ID).isNotEqualTo(first);
        }

        @Test
        void should_give_a_new_id_to_the_body_that_follows_a_given_up_one() {
            // Given
            String tooLarge = "a".repeat(MAX_SIZE + 1);
            request.withBody(JSON, tooLarge);
            Map<String, Object> first = capture(ExecutionPhase.REQUEST, FIRST_SPAN);
            request
                .onBody(body -> body.map(buffer -> Buffer.buffer(tooLarge)))
                .test()
                .assertComplete();

            // When
            Map<String, Object> next = capture(ExecutionPhase.REQUEST, NEXT_SPAN);

            // Then
            assertThat(next).containsOnlyKeys(ATTR_HTTP_REQUEST_BODY_ID).isNotEqualTo(first);
        }

        @Test
        void should_tell_the_request_from_the_response() {
            // Given
            request.withBody(JSON, "same");
            response.withBody(JSON, "same");

            // When
            Map<String, Object> onRequest = capture(ExecutionPhase.REQUEST, FIRST_SPAN);
            Map<String, Object> onResponse = capture(ExecutionPhase.RESPONSE, NEXT_SPAN);

            // Then
            assertThat(onResponse).containsOnlyKeys(ATTR_HTTP_RESPONSE_BODY_ID);
            assertThat(onResponse.get(ATTR_HTTP_RESPONSE_BODY_ID)).isNotEqualTo(onRequest.get(ATTR_HTTP_REQUEST_BODY_ID));
        }

        enum Change {
            BODY {
                @Override
                void apply(final TestRequest request) {
                    request.body().test().assertComplete();
                    request.body(Buffer.buffer("original+"));
                }
            },
            ON_BODY_IN_PLACE {
                @Override
                void apply(final TestRequest request) {
                    request
                        .onBody(body -> body.map(buffer -> buffer.appendString("+")))
                        .test()
                        .assertComplete();
                }
            },
            CHUNKS {
                @Override
                void apply(final TestRequest request) {
                    request.chunks(request.chunks().concatWith(Flowable.just(Buffer.buffer("+"))));
                }
            },
            ON_CHUNKS {
                @Override
                void apply(final TestRequest request) {
                    request
                        .onChunks(chunks -> chunks.concatWith(Flowable.just(Buffer.buffer("+"))))
                        .test()
                        .assertComplete();
                }
            };

            abstract void apply(TestRequest request);
        }
    }

    @Nested
    class Failures {

        @Test
        void should_hand_the_error_of_the_body_to_its_reader_and_say_it_was_interrupted() {
            // Given
            var failure = new IOException("connection reset");
            response.withChunks(JSON, Flowable.just(Buffer.buffer("start")).concatWith(Flowable.error(failure)));
            capture(ExecutionPhase.RESPONSE, FIRST_SPAN);

            // When
            response.chunks().test().assertError(failure);

            // Then
            LogRecordData log = onlyLog();
            assertThat(log.getBody().asString()).isEmpty();
            assertThat(attribute(log, "not_captured_reason")).isEqualTo("interrupted");
            awaitIdle();
        }

        @Test
        void should_say_a_cancelled_body_was_interrupted() {
            // Given
            response.withChunks(JSON, Flowable.just(Buffer.buffer("start")).concatWith(Flowable.never()));
            capture(ExecutionPhase.RESPONSE, FIRST_SPAN);

            // When
            response.chunks().test().cancel();

            // Then
            assertThat(attribute(onlyLog(), "not_captured_reason")).isEqualTo("interrupted");
            awaitIdle();
        }

        @Test
        void should_hand_a_buffer_that_cannot_be_copied_to_its_reader() {
            // Given
            var released = Unpooled.directBuffer().writeBytes("body".getBytes(StandardCharsets.UTF_8));
            Buffer body = Buffer.buffer(released);
            released.release();
            request.withChunks(JSON, Flowable.just(body));
            capture(ExecutionPhase.REQUEST, FIRST_SPAN);

            // When
            request.chunks().test().assertValue(body).assertComplete();

            // Then
            assertThat(attribute(onlyLog(), "not_captured_reason")).isNotNull();
            awaitIdle();
        }
    }

    @Nested
    class EndOfRequest {

        @Test
        void should_say_a_body_was_not_read() {
            // Given
            request.withBody(JSON, "{}");
            capture(ExecutionPhase.REQUEST, FIRST_SPAN);

            // When
            LiveSessionBodies.end(ctx);

            // Then
            LogRecordData log = onlyLog();
            assertThat(attribute(log, "not_captured_reason")).isEqualTo("not_read");
            assertThat(log.getAttributes().get(AttributeKey.longKey("gravitee.live_session.body.size_declared"))).isEqualTo(2);
            awaitIdle();
        }

        @Test
        void should_give_back_the_bytes_of_a_body_still_flowing() {
            // Given
            request.withChunks(JSON, Flowable.just(Buffer.buffer("start")).concatWith(Flowable.never()));
            capture(ExecutionPhase.REQUEST, FIRST_SPAN);
            request.chunks().test().assertNotComplete();
            assertThat(budget.reserved()).isGreaterThan(idle);

            // When
            LiveSessionBodies.end(ctx);

            // Then
            assertThat(attribute(onlyLog(), "not_captured_reason")).isEqualTo("interrupted");
            awaitIdle();
        }

        @Test
        void should_do_nothing_for_a_request_without_captured_body() {
            // When
            LiveSessionBodies.end(ctx);

            // Then
            assertThat(budget.reserved()).isEqualTo(idle);
        }

        @ParameterizedTest
        @ValueSource(booleans = { true, false })
        void should_wait_for_a_decision_that_comes_after_the_end_of_the_request(final boolean kept) {
            // Given
            withSession(true);
            request.withBody(JSON, "{}");
            capture(ExecutionPhase.REQUEST, FIRST_SPAN);
            read(request);
            LiveSessionBodies.end(ctx);
            assertThat(budget.reserved()).isGreaterThan(idle);
            assertNothingSent();

            // When
            if (kept) {
                awaitingDecision.keep();
            } else {
                awaitingDecision.drop();
            }

            // Then
            awaitIdle();
            if (kept) {
                assertThat(onlyLog().getBody().asString()).isEqualTo("{}");
            } else {
                assertNothingSent();
            }
        }
    }

    @Nested
    class Decision {

        @Test
        void should_send_every_body_of_a_kept_request_those_ending_later_included() {
            // Given
            withSession(true);
            request.withBody(JSON, "request");
            response.withBody(JSON, "response");
            capture(ExecutionPhase.REQUEST, FIRST_SPAN);
            read(request);
            capture(ExecutionPhase.RESPONSE, NEXT_SPAN);
            assertNothingSent();

            // When
            awaitingDecision.keep();
            response.chunks().test().assertComplete();

            // Then
            await().untilAsserted(() ->
                assertThat(exporter.logs)
                    .extracting(log -> log.getBody().asString())
                    .containsExactly("request", "response")
            );
            awaitIdle();
        }

        @Test
        void should_send_no_body_of_a_dropped_request_nor_one_ending_later() {
            // Given
            withSession(true);
            request.withBody(JSON, "request");
            response.withBody(JSON, "response");
            capture(ExecutionPhase.REQUEST, FIRST_SPAN);
            read(request);
            capture(ExecutionPhase.RESPONSE, NEXT_SPAN);

            // When
            awaitingDecision.drop();
            response.chunks().test().assertComplete();
            response.body(Buffer.buffer("changed"));
            capture(ExecutionPhase.RESPONSE, NEXT_SPAN);

            // Then
            assertThat(budget.reserved()).isEqualTo(idle);
            assertNothingSent();
        }

        @Test
        void should_drop_the_bodies_of_a_request_that_gets_no_decision() {
            // Given
            withSettings(
                new LiveSessionBodyCaptureSettings(
                    new LoggableContentType(),
                    () -> false,
                    new LiveSessionBodyCaptureSettings.Destination(sender, origin(), (spanId, bodies) -> false)
                )
            );
            request.withBody(JSON, "{}");

            // When
            capture(ExecutionPhase.REQUEST, FIRST_SPAN);
            read(request);

            // Then
            assertThat(budget.reserved()).isEqualTo(idle);
            assertNothingSent();
        }
    }

    @Nested
    class EndOfSession {

        @Test
        void should_drop_the_body_of_a_call_in_progress() {
            // Given
            var destination = destination(false);
            withSettings(new LiveSessionBodyCaptureSettings(new LoggableContentType(), () -> false, destination));
            UnicastProcessor<Buffer> backend = UnicastProcessor.create();
            response.withChunks(JSON, backend);
            capture(ExecutionPhase.RESPONSE, FIRST_SPAN);
            var client = response.chunks().map(Buffer::toString).test();
            backend.onNext(Buffer.buffer("before"));

            // When
            destination.endSession();
            backend.onNext(Buffer.buffer("after"));

            // Then
            assertThat(budget.reserved()).isEqualTo(idle);
            backend.onComplete();
            client.assertValues("before", "after").assertComplete();
            assertNothingSent();
        }

        @Test
        void should_drop_a_body_that_ended_and_waits_for_a_decision() {
            // Given
            var destination = destination(true);
            withSettings(new LiveSessionBodyCaptureSettings(new LoggableContentType(), () -> false, destination));
            request.withBody(JSON, "{}");
            capture(ExecutionPhase.REQUEST, FIRST_SPAN);
            read(request);

            // When
            destination.endSession();
            awaitingDecision.keep();

            // Then
            assertThat(budget.reserved()).isEqualTo(idle);
            assertNothingSent();
        }
    }

    @Nested
    class NothingToFollow {

        @Test
        void should_ignore_a_request_without_content_length_nor_transfer_encoding() {
            // Given
            request.chunks(Flowable.empty());

            // When / Then
            assertThat(capture(ExecutionPhase.REQUEST, FIRST_SPAN)).isEmpty();
        }

        @Test
        void should_ignore_a_content_length_of_zero() {
            // Given
            response.withBody(JSON, "");

            // When / Then
            assertThat(capture(ExecutionPhase.RESPONSE, FIRST_SPAN)).isEmpty();
        }

        @ParameterizedTest
        @ValueSource(ints = { 100, 101, 204, 304 })
        void should_ignore_a_response_status_without_body(final int status) {
            // Given
            response.withChunks(null, Flowable.empty());
            response.status(status);

            // When / Then
            assertThat(capture(ExecutionPhase.RESPONSE, FIRST_SPAN)).isEmpty();
        }

        @Test
        void should_ignore_the_response_to_a_head_request() {
            // Given
            request.method(HttpMethod.HEAD);
            response.withBody(JSON, "{}");

            // When / Then
            assertThat(capture(ExecutionPhase.RESPONSE, FIRST_SPAN)).isEmpty();
        }

        @ParameterizedTest
        @ValueSource(strings = { "image/png", "application/octet-stream" })
        void should_mark_a_binary_body(final String contentType) {
            // Given
            response.withBody(contentType, "binary");

            // When / Then
            assertThat(capture(ExecutionPhase.RESPONSE, FIRST_SPAN)).containsOnly(Map.entry(ATTR_HTTP_BODY_BINARY, "true"));
        }

        @ParameterizedTest
        @ValueSource(strings = { "gzip", "br", "deflate", " GZIP " })
        void should_mark_an_encoded_body_binary(final String contentEncoding) {
            // Given
            response.withBody(JSON, "zipped");
            response.headers().set("Content-Encoding", contentEncoding);

            // When / Then
            assertThat(capture(ExecutionPhase.RESPONSE, FIRST_SPAN)).containsOnly(Map.entry(ATTR_HTTP_BODY_BINARY, "true"));
        }

        @Test
        void should_follow_a_body_with_the_identity_content_encoding() {
            // Given
            response.withBody(JSON, "{}");
            response.headers().set("Content-Encoding", "identity");

            // When / Then
            assertThat(capture(ExecutionPhase.RESPONSE, FIRST_SPAN)).containsOnlyKeys(ATTR_HTTP_RESPONSE_BODY_ID);
        }

        @Test
        void should_honour_the_content_types_of_the_gateway_and_of_the_request() {
            // Given
            var excludingXml = new LoggableContentType();
            excludingXml.setExcludedResponseTypes("application/xml");
            withSettings(new LiveSessionBodyCaptureSettings(excludingXml, () -> false, destination(false)));
            request.withBody("application/xml", "<a/>");
            response.withBody("application/pdf", "pdf");

            // When / Then
            assertThat(capture(ExecutionPhase.REQUEST, FIRST_SPAN)).containsOnlyKeys(ATTR_HTTP_BODY_BINARY);
            assertThat(capture(ExecutionPhase.RESPONSE, FIRST_SPAN)).containsOnlyKeys(ATTR_HTTP_RESPONSE_BODY_ID);
            ctx.putInternalAttribute(
                InternalContextAttributes.ATTR_INTERNAL_OVERRIDE_LOGGABLE_CONTENT_TYPE_PATTERN,
                Pattern.compile("application/json")
            );
            assertThat(capture(ExecutionPhase.REQUEST, NEXT_SPAN)).containsOnlyKeys(ATTR_HTTP_REQUEST_BODY_ID);
        }

        @Test
        void should_hold_no_body_while_the_memory_pressure_guard_is_active() {
            // Given
            withSettings(new LiveSessionBodyCaptureSettings(new LoggableContentType(), () -> true, destination(false)));
            request.withBody(JSON, "{}");

            // When
            Map<String, Object> event = capture(ExecutionPhase.REQUEST, FIRST_SPAN);

            // Then
            assertNotCaptured(event, "memory_pressure");
            assertThat(event).containsEntry(ATTR_HTTP_BODY_SIZE_DECLARED, 2L);
        }

        @Test
        void should_say_there_is_no_logs_endpoint() {
            // Given
            withSettings(new LiveSessionBodyCaptureSettings(new LoggableContentType(), () -> false, null));
            request.withBody(JSON, "{}");

            // When
            Map<String, Object> event = capture(ExecutionPhase.REQUEST, FIRST_SPAN);

            // Then
            assertNotCaptured(event, "no_logs_endpoint");
        }

        @Test
        void should_say_a_request_that_gives_no_access_to_its_body_is_unsupported() {
            // Given
            MutableRequest other = mock(MutableRequest.class);
            when(other.headers()).thenReturn(HttpHeaders.create());
            var otherCtx = new DefaultExecutionContext(other, response);
            otherCtx.putInternalAttribute(
                ATTR_INTERNAL_LIVE_SESSION_BODY_CAPTURE,
                ctx.<Object>getInternalAttribute(ATTR_INTERNAL_LIVE_SESSION_BODY_CAPTURE)
            );
            Map<String, Object> event = new LinkedHashMap<>();

            // When
            cut.capture(otherCtx, ExecutionPhase.REQUEST, span(FIRST_SPAN, true), event);

            // Then
            assertNotCaptured(event, "unsupported");
        }

        @Test
        void should_follow_nothing_outside_a_session_that_includes_the_bodies() {
            // Given
            ctx.removeInternalAttribute(ATTR_INTERNAL_LIVE_SESSION_BODY_CAPTURE);
            request.withBody(JSON, "{}");

            // When / Then
            assertThat(capture(ExecutionPhase.REQUEST, FIRST_SPAN)).isEmpty();
        }

        @ParameterizedTest
        @EnumSource(value = ExecutionPhase.class, names = { "REQUEST", "RESPONSE" }, mode = EnumSource.Mode.EXCLUDE)
        void should_follow_nothing_in_a_message_phase(final ExecutionPhase phase) {
            // Given
            request.withBody(JSON, "{}");
            response.withBody(JSON, "{}");

            // When / Then
            assertThat(capture(phase, FIRST_SPAN)).isEmpty();
        }

        @ParameterizedTest
        @ValueSource(booleans = { true, false })
        void should_send_nothing_for_a_request_that_is_not_sampled(final boolean filtered) {
            // Given
            withSession(filtered);
            request.withBody(JSON, "{}");
            Map<String, Object> event = new LinkedHashMap<>();

            // When
            cut.capture(ctx, ExecutionPhase.REQUEST, span(FIRST_SPAN, false), event);
            read(request);
            LiveSessionBodies.end(ctx);

            // Then
            assertThat(event).isEmpty();
            assertThat(budget.reserved()).isEqualTo(idle);
            assertNothingSent();
        }

        private void assertNotCaptured(final Map<String, Object> event, final String reason) {
            assertThat(event)
                .containsEntry(ATTR_HTTP_BODY_NOT_CAPTURED, "true")
                .containsEntry(ATTR_HTTP_BODY_NOT_CAPTURED_REASON, reason)
                .doesNotContainKey(ATTR_HTTP_REQUEST_BODY_ID);
            read(request);
            assertThat(budget.reserved()).isEqualTo(idle);
            assertNothingSent();
        }
    }

    private void withSession(final boolean filtered) {
        withSettings(new LiveSessionBodyCaptureSettings(new LoggableContentType(), () -> false, destination(filtered)));
    }

    private void withSettings(final LiveSessionBodyCaptureSettings settings) {
        ctx.putInternalAttribute(ATTR_INTERNAL_LIVE_SESSION_BODY_CAPTURE, settings);
    }

    private LiveSessionBodyCaptureSettings.Destination destination(final boolean filtered) {
        LiveSessionBodyCaptureSettings.RequestSelection selection = (spanId, bodies) -> {
            awaitingDecision = bodies;
            return true;
        };
        return new LiveSessionBodyCaptureSettings.Destination(sender, origin(), filtered ? selection : null);
    }

    private static LiveSessionBodyLog.Origin origin() {
        return new LiveSessionBodyLog.Origin(Resource.empty(), (name, value) -> value, "api-1", "env-1");
    }

    private Map<String, Object> capture(final ExecutionPhase executionPhase, final String spanId) {
        Map<String, Object> eventAttributes = new LinkedHashMap<>();
        cut.capture(ctx, executionPhase, span(spanId, true), eventAttributes);
        return eventAttributes;
    }

    private static OpenTelemetrySpan<?> span(final String spanId, final boolean sampled) {
        var spanContext = SpanContext.create(
            TRACE_ID,
            spanId,
            sampled ? TraceFlags.getSampled() : TraceFlags.getDefault(),
            TraceState.getDefault()
        );
        return new OpenTelemetrySpan<>(null, Context.root().with(Span.wrap(spanContext)), null, false, null);
    }

    private static void read(final TestRequest request) {
        request.chunks().test().assertComplete();
    }

    private LogRecordData onlyLog() {
        await().untilAsserted(() -> assertThat(exporter.logs).hasSize(1));
        return exporter.logs.get(0);
    }

    private LogRecordData logOf(final Object id) {
        return await().until(
            () ->
                exporter.logs
                    .stream()
                    .filter(log -> id.equals(attribute(log, "id")))
                    .findFirst()
                    .orElse(null),
            log -> log != null
        );
    }

    /**
     * The sender works on its own thread, in order: once a body sent afterwards has arrived, one sent before would have too.
     */
    private void assertNothingSent() {
        sender.send(
            new LiveSessionBodyLog(
                new LiveSessionBodyLog.Origin(Resource.empty(), (name, value) -> value, null, null),
                "witness",
                LiveSessionBodyLog.Side.REQUEST,
                TRACE_ID,
                FIRST_SPAN,
                StandardCharsets.UTF_8,
                null
            ),
            sender.newBody()
        );
        logOf("witness");
        assertThat(exporter.logs).hasSize(1);
        exporter.logs.clear();
    }

    private void awaitIdle() {
        await().untilAsserted(() -> assertThat(budget.reserved()).isEqualTo(idle));
    }

    private static String attribute(final LogRecordData log, final String name) {
        return log.getAttributes().get(AttributeKey.stringKey("gravitee.live_session.body." + name));
    }

    private static final class RecordingExporter implements LogRecordExporter {

        private final List<LogRecordData> logs = new CopyOnWriteArrayList<>();

        @Override
        public CompletableResultCode export(final Collection<LogRecordData> exported) {
            logs.addAll(exported);
            return CompletableResultCode.ofSuccess();
        }

        @Override
        public CompletableResultCode flush() {
            return CompletableResultCode.ofSuccess();
        }

        @Override
        public CompletableResultCode shutdown() {
            return CompletableResultCode.ofSuccess();
        }
    }

    static final class TestRequest extends AbstractRequest {

        TestRequest() {
            this.id = "request-id";
            this.headers = HttpHeaders.create();
        }

        void withBody(final String contentType, final String body) {
            withChunks(contentType, Maybe.just(Buffer.buffer(body)).toFlowable());
            headers.remove("Transfer-Encoding");
            headers.set("Content-Length", Integer.toString(body.getBytes(StandardCharsets.UTF_8).length));
        }

        void withChunks(final String contentType, final Flowable<Buffer> chunks) {
            headers.set("Content-Type", contentType);
            headers.set("Transfer-Encoding", "chunked");
            chunks(chunks);
        }
    }

    static final class TestResponse extends AbstractResponse {

        TestResponse() {
            this.headers = HttpHeaders.create();
        }

        void withBody(final String contentType, final String body) {
            withChunks(contentType, Flowable.just(Buffer.buffer(body)));
            headers.set("Content-Length", Integer.toString(body.getBytes(StandardCharsets.UTF_8).length));
        }

        void withChunks(final String contentType, final Flowable<Buffer> chunks) {
            if (contentType != null) {
                headers.set("Content-Type", contentType);
            }
            chunks(chunks);
        }
    }
}
