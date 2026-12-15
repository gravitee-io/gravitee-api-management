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
package io.gravitee.gateway.reactive.http.vertx;

import static io.gravitee.common.http.HttpHeadersValues.CONNECTION_CLOSE;
import static io.vertx.core.http.HttpHeaders.CONNECTION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.common.http.MediaType;
import io.gravitee.gateway.api.buffer.Buffer;
import io.gravitee.gateway.api.http.HttpHeaderNames;
import io.gravitee.gateway.http.utils.RequestUtils;
import io.gravitee.gateway.reactive.api.ExecutionFailure;
import io.gravitee.gateway.reactive.api.context.GenericExecutionContext;
import io.gravitee.gateway.reactive.api.context.InternalContextAttributes;
import io.gravitee.gateway.reactive.api.context.Response;
import io.gravitee.gateway.reactive.api.message.Message;
import io.gravitee.gateway.reactive.core.MessageFlow;
import io.gravitee.gateway.reactive.core.context.OnMessagesInterceptor;
import io.gravitee.gateway.reactive.core.context.interruption.InterruptionFailureException;
import io.gravitee.gateway.reactive.http.vertx.VertxHttpServerRequest.UnconsumedBody;
import io.gravitee.reporter.api.v4.metric.Metrics;
import io.netty.handler.codec.http2.Http2Error;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.Flowable;
import io.reactivex.rxjava3.core.FlowableTransformer;
import io.reactivex.rxjava3.core.Maybe;
import io.reactivex.rxjava3.observers.TestObserver;
import io.reactivex.rxjava3.subscribers.TestSubscriber;
import io.vertx.rxjava3.core.http.HttpHeaders;
import io.vertx.rxjava3.core.http.HttpServerRequest;
import io.vertx.rxjava3.core.http.HttpServerResponse;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.Logger;
import org.slf4j.helpers.NOPLogger;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * @author Jeoffrey HAEYAERT (jeoffrey.haeyaert at graviteesource.com)
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class VertxHttpServerResponseTest {

    protected static final String NEW_CHUNK = "New chunk";
    protected static final String MOCK_EXCEPTION = "Mock exception";
    protected static final String BODY = "chunk1chunk2chunk3";

    @Mock
    private HttpServerResponse httpServerResponse;

    @Mock
    private VertxHttpServerRequest request;

    @Mock
    private GenericExecutionContext ctx;

    @Mock
    private HttpServerRequest httpServerRequest;

    @Mock
    private Metrics metrics;

    @Captor
    private ArgumentCaptor<Flowable<io.vertx.rxjava3.core.buffer.Buffer>> chunksCaptor;

    private AtomicInteger subscriptionCount;
    private VertxHttpServerResponse cut;

    @BeforeEach
    void init() {
        subscriptionCount = new AtomicInteger(0);
        Flowable<Buffer> chunks = Flowable.just(Buffer.buffer("chunk1"), Buffer.buffer("chunk2"), Buffer.buffer("chunk3")).doOnSubscribe(
            subscription -> subscriptionCount.incrementAndGet()
        );

        when(httpServerResponse.headers()).thenReturn(HttpHeaders.headers());
        when(httpServerResponse.trailers()).thenReturn(HttpHeaders.headers());
        when(httpServerRequest.response()).thenReturn(httpServerResponse);
        lenient().when(ctx.metrics()).thenReturn(metrics);
        lenient().when(httpServerResponse.rxSend(any(Flowable.class))).thenReturn(Completable.complete());
        lenient().when(request.unconsumedBody()).thenReturn(UnconsumedBody.NONE);
        lenient().when(ctx.withLogger(any())).thenReturn(NOPLogger.NOP_LOGGER);

        ReflectionTestUtils.setField(request, "nativeRequest", httpServerRequest);

        cut = new VertxHttpServerResponse(request);
        cut.chunks(chunks);
    }

    @Nested
    class ChunkSubscriptionTest {

        @Test
        void should_subscribe_once_when_ignoring_and_replacing_existing_chunks() {
            cut.chunks(cut.chunks().ignoreElements().andThen(Flowable.just(Buffer.buffer(NEW_CHUNK))));
            cut.end(ctx).test().assertComplete();

            verify(httpServerResponse).rxSend(chunksCaptor.capture());

            final TestSubscriber<io.vertx.rxjava3.core.buffer.Buffer> obs = chunksCaptor.getValue().test();

            obs.assertValue(buffer -> NEW_CHUNK.equals(buffer.toString()));
            assertEquals(1, subscriptionCount.get());
        }

        @Test
        void should_subscribe_once_when_replacing_existing_chunks_with_body() {
            cut
                .chunks()
                .ignoreElements()
                .andThen(Completable.fromRunnable(() -> cut.body(Buffer.buffer(NEW_CHUNK))))
                .andThen(Completable.defer(() -> cut.end(ctx)))
                .test()
                .assertComplete();

            verify(httpServerResponse).rxSend(chunksCaptor.capture());

            final TestSubscriber<io.vertx.rxjava3.core.buffer.Buffer> obs = chunksCaptor.getValue().test();

            obs.assertValue(buffer -> NEW_CHUNK.equals(buffer.toString()));
            assertEquals(1, subscriptionCount.get());
        }

        @Test
        void should_not_subscribe_on_existing_chunks_when_just_replacing_existing_body() {
            // Note: never do that unless you really know what you are doing.
            cut.body(Buffer.buffer(NEW_CHUNK));
            cut.end(ctx).test().assertComplete();

            verify(httpServerResponse).rxSend(chunksCaptor.capture());

            final TestSubscriber<io.vertx.rxjava3.core.buffer.Buffer> obs = chunksCaptor.getValue().test();
            obs.assertValue(buffer -> NEW_CHUNK.equals(buffer.toString()));

            // Existing chunks are not consumed at all (not subscribed).
            assertEquals(0, subscriptionCount.get());
        }

        @Test
        void should_not_subscribe_on_existing_chunks_when_just_replacing_existing_chunks() {
            // Note: never do that unless you really know what you are doing.
            cut.chunks(Flowable.just(Buffer.buffer(NEW_CHUNK)));
            cut.end(ctx).test().assertComplete();

            verify(httpServerResponse).rxSend(chunksCaptor.capture());

            final TestSubscriber<io.vertx.rxjava3.core.buffer.Buffer> obs = chunksCaptor.getValue().test();
            obs.assertValue(buffer -> NEW_CHUNK.equals(buffer.toString()));

            // Existing chunks are not consumed at all (not subscribed).
            assertEquals(0, subscriptionCount.get());
        }

        @Test
        void should_subscribe_once_when_using_on_chunks_then_getting_chunks_multiple_times() {
            cut
                .onChunks(chunks -> chunks.ignoreElements().andThen(Flowable.just(Buffer.buffer(NEW_CHUNK))))
                .andThen(Flowable.defer(() -> cut.chunks()))
                .ignoreElements()
                .andThen(Flowable.defer(() -> cut.chunks()))
                .ignoreElements()
                .andThen(Flowable.defer(() -> cut.chunks()))
                .test()
                .assertComplete();

            cut.end(ctx).test().assertComplete();

            verify(httpServerResponse).rxSend(chunksCaptor.capture());

            final TestSubscriber<io.vertx.rxjava3.core.buffer.Buffer> obs = chunksCaptor.getValue().test();

            obs.assertValue(buffer -> NEW_CHUNK.equals(buffer.toString()));
            assertEquals(1, subscriptionCount.get());
        }

        @Test
        void should_subscribe_once_when_using_on_chunks_then_getting_body_multiple_times() {
            cut
                .onChunks(chunks -> chunks.ignoreElements().andThen(Flowable.just(Buffer.buffer(NEW_CHUNK))))
                .andThen(Maybe.defer(() -> cut.body()))
                .ignoreElement()
                .andThen(Maybe.defer(() -> cut.body()))
                .ignoreElement()
                .andThen(Maybe.defer(() -> cut.body()))
                .test()
                .assertComplete();

            cut.end(ctx).test().assertComplete();

            verify(httpServerResponse).rxSend(chunksCaptor.capture());

            final TestSubscriber<io.vertx.rxjava3.core.buffer.Buffer> obs = chunksCaptor.getValue().test();

            obs.assertValue(buffer -> NEW_CHUNK.equals(buffer.toString()));
            assertEquals(1, subscriptionCount.get());
        }

        @Test
        void should_subscribe_once_when_getting_body_multiple_times() {
            cut
                .onChunks(chunks -> chunks)
                .andThen(Maybe.defer(() -> cut.body()))
                .ignoreElement()
                .andThen(Maybe.defer(() -> cut.body()))
                .ignoreElement()
                .andThen(Maybe.defer(() -> cut.body()))
                .test()
                .assertComplete();

            cut.end(ctx).test().assertComplete();

            verify(httpServerResponse).rxSend(chunksCaptor.capture());

            final TestSubscriber<io.vertx.rxjava3.core.buffer.Buffer> obs = chunksCaptor.getValue().test();

            obs.assertValue(buffer -> BODY.equals(buffer.toString()));
            assertEquals(1, subscriptionCount.get());
        }

        @Test
        void should_subscribe_once_when_using_on_body_then_getting_chunks_multiple_times() {
            cut
                .onBody(body -> body.ignoreElement().andThen(Maybe.just(Buffer.buffer(NEW_CHUNK))))
                .andThen(Flowable.defer(() -> cut.chunks()))
                .ignoreElements()
                .andThen(Flowable.defer(() -> cut.chunks()))
                .ignoreElements()
                .andThen(Flowable.defer(() -> cut.chunks()))
                .test()
                .assertComplete();

            cut.end(ctx).test().assertComplete();

            verify(httpServerResponse).rxSend(chunksCaptor.capture());

            final TestSubscriber<io.vertx.rxjava3.core.buffer.Buffer> obs = chunksCaptor.getValue().test();

            obs.assertValue(buffer -> NEW_CHUNK.equals(buffer.toString()));
            assertEquals(1, subscriptionCount.get());
        }

        @Test
        void should_subscribe_once_and_return_empty_when_using_on_body_then_getting_chunks_multiple_times() {
            mockWithEmpty();

            final TestSubscriber<Buffer> obs = cut
                .onBody(body -> body.flatMap(buffer -> Maybe.just(Buffer.buffer(NEW_CHUNK)))) // Should not reach it cause chunks are empty.
                .andThen(Flowable.defer(() -> cut.chunks()))
                .ignoreElements()
                .andThen(Flowable.defer(() -> cut.chunks()))
                .ignoreElements()
                .andThen(Flowable.defer(() -> cut.chunks()))
                .test();

            obs.assertNoValues();
            assertEquals(1, subscriptionCount.get());
        }

        @Test
        void should_return_empty_buffer_when_chunks_is_null() {
            mockWithNull();

            final TestObserver<Buffer> obs = cut.bodyOrEmpty().test();
            obs.assertValue(buffer -> "".equals(buffer.toString()));
        }

        @Test
        void should_return_empty_buffer_when_body_or_empty() {
            mockWithEmpty();

            final TestObserver<Buffer> obs = cut.bodyOrEmpty().test();
            obs.assertValue(buffer -> "".equals(buffer.toString()));
        }

        @Test
        void should_subscribe_once_and_return_empty_observable_when_body_or_empty_then_getting_chunks() {
            mockWithEmpty();

            final TestSubscriber<Buffer> obs = cut.bodyOrEmpty().ignoreElement().andThen(Flowable.defer(() -> cut.chunks())).test();

            obs.assertNoValues();
            assertEquals(1, subscriptionCount.get());
        }

        @Test
        void should_subscribe_once_when_error_occurs_and_using_on_body() {
            mockWithError();

            final TestSubscriber<Buffer> obs = cut
                .onBody(body -> body.ignoreElement().andThen(Maybe.just(Buffer.buffer(NEW_CHUNK))))
                .andThen(Flowable.defer(() -> cut.chunks()))
                .test();

            obs.assertError(throwable -> MOCK_EXCEPTION.equals(throwable.getMessage()));
            assertEquals(1, subscriptionCount.get());
        }

        @Test
        void should_subscribe_once_when_error_occurs_and_using_on_chunks() {
            mockWithError();

            final TestSubscriber<Buffer> obs = cut
                .onChunks(c -> c.ignoreElements().andThen(Flowable.just(Buffer.buffer(NEW_CHUNK))))
                .andThen(Flowable.defer(() -> cut.chunks()))
                .test();

            obs.assertError(throwable -> MOCK_EXCEPTION.equals(throwable.getMessage()));
            assertEquals(1, subscriptionCount.get());
        }

        @Test
        void should_subscribe_once_when_error_occurs_and_using_body() {
            mockWithError();

            final TestObserver<Buffer> obs = cut.body().test();

            obs.assertError(throwable -> MOCK_EXCEPTION.equals(throwable.getMessage()));
            assertEquals(1, subscriptionCount.get());
        }

        @Test
        void should_subscribe_once_when_error_occurs_and_using_chunks() {
            mockWithError();

            final TestSubscriber<Buffer> obs = cut.chunks().test();

            obs.assertError(throwable -> MOCK_EXCEPTION.equals(throwable.getMessage()));
            assertEquals(1, subscriptionCount.get());
        }

        @Test
        void should_subscribe_once_when_using_on_body_then_getting_body_multiple_times() {
            cut
                .onBody(body -> body.ignoreElement().andThen(Maybe.just(Buffer.buffer(NEW_CHUNK))))
                .andThen(Maybe.defer(() -> cut.body()))
                .ignoreElement()
                .andThen(Maybe.defer(() -> cut.body()))
                .ignoreElement()
                .andThen(Maybe.defer(() -> cut.body()))
                .test()
                .assertComplete();

            cut.end(ctx).test().assertComplete();

            verify(httpServerResponse).rxSend(chunksCaptor.capture());

            final TestSubscriber<io.vertx.rxjava3.core.buffer.Buffer> obs = chunksCaptor.getValue().test();

            obs.assertValue(buffer -> NEW_CHUNK.equals(buffer.toString()));
            assertEquals(1, subscriptionCount.get());
        }

        @Test
        void should_subscribe_once_when_using_on_body_multiple_times() {
            cut
                .onBody(body -> body.ignoreElement().andThen(Maybe.just(Buffer.buffer(NEW_CHUNK))))
                .andThen(Completable.defer(() -> cut.onBody(body -> body.ignoreElement().andThen(Maybe.just(Buffer.buffer(BODY))))))
                .test()
                .assertComplete();

            cut.end(ctx).test().assertComplete();

            verify(httpServerResponse).rxSend(chunksCaptor.capture());

            final TestSubscriber<io.vertx.rxjava3.core.buffer.Buffer> obs = chunksCaptor.getValue().test();

            obs.assertValue(buffer -> BODY.equals(buffer.toString()));
            assertEquals(1, subscriptionCount.get());
        }

        @Test
        void should_not_subscribe_and_complete_when_request_is_web_socket() {
            when(request.isWebSocketUpgraded()).thenReturn(true);

            final TestObserver<Void> obs = cut.end(ctx).test();

            obs.assertComplete();
            verify(httpServerResponse, times(0)).rxSend(any(Flowable.class));
            verify(httpServerResponse, times(0)).rxEnd();
        }
    }

    @Nested
    class StreamingRequestTest {

        @Mock
        private MockedStatic<RequestUtils> requestUtilsMockedStatic;

        @Test
        void should_check_streaming_only_once() {
            requestUtilsMockedStatic
                .when(() -> RequestUtils.isStreaming(any(VertxHttpServerRequest.class), any(Response.class)))
                .thenAnswer(invocation -> true);

            for (int i = 0; i < 2; i++) {
                assertTrue(cut.isStreaming());
            }

            requestUtilsMockedStatic.verify(
                () -> RequestUtils.isStreaming(any(VertxHttpServerRequest.class), any(Response.class)),
                times(1)
            );
        }
    }

    @Nested
    class MessagesInterceptorTest {

        @Test
        void should_set_on_messages_interceptor() {
            final MessageFlow<Message> messageFlow = mock(MessageFlow.class);
            ReflectionTestUtils.setField(cut, "messageFlow", messageFlow);
            final OnMessagesInterceptor.MessagesInterceptor interceptor = mock(OnMessagesInterceptor.MessagesInterceptor.class);
            cut.registerMessagesInterceptor(interceptor);

            verify(messageFlow).registerMessagesInterceptor(interceptor);
        }

        @Test
        void should_unset_on_messages_interceptor() {
            final MessageFlow<Message> messageFlow = mock(MessageFlow.class);
            ReflectionTestUtils.setField(cut, "messageFlow", messageFlow);

            cut.unregisterMessagesInterceptor("id");

            verify(messageFlow).unregisterMessagesInterceptor("id");
        }
    }

    @Nested
    class MetricsTest {

        @Test
        void should_set_metrics_content_length_when_ending_response() {
            cut.body(Buffer.buffer(BODY));
            cut.end(ctx).test().assertComplete();

            verify(httpServerResponse).rxSend(chunksCaptor.capture());

            final TestSubscriber<io.vertx.rxjava3.core.buffer.Buffer> obs = chunksCaptor.getValue().test();

            obs.assertValue(buffer -> BODY.equals(buffer.toString()));

            verify(metrics).setResponseContentLength(BODY.length());
        }

        @Test
        void should_record_client_close_reason_when_response_write_fails_and_preserve_committed_status() {
            lenient().when(ctx.withLogger(any())).thenReturn(NOPLogger.NOP_LOGGER);
            when(httpServerResponse.rxSend(any(Flowable.class))).thenReturn(Completable.error(new IOException("Connection reset by peer")));
            cut.body(Buffer.buffer(BODY));

            // The write failure is swallowed (the dispatch must end normally) but recorded on the metrics.
            cut.end(ctx).test().assertComplete().assertNoErrors();

            verify(metrics).setErrorKey(ClientCloseClassifier.CLIENT_ABORTED_TCP_RESET);
            verify(metrics).setFailure(any());
            // Mirror pattern: the committed HTTP status is never rewritten by the classification.
            verify(httpServerResponse, never()).setStatusCode(anyInt());
        }
    }

    @Nested
    class UnconsumedBodyTest {

        @Test
        void should_discard_unconsumed_body_and_keep_connection_after_end() {
            when(request.unconsumedBody()).thenReturn(UnconsumedBody.DISCARD);

            cut.end(ctx).test().assertComplete();

            assertThat(cut.headers().contains(CONNECTION)).isFalse();
            verify(request).discardUnconsumedBody(false);
        }

        @Test
        void should_announce_connection_close_and_close_after_discarding_unconsumed_body() {
            when(request.unconsumedBody()).thenReturn(UnconsumedBody.DISCARD_THEN_CLOSE);

            cut.end(ctx).test().assertComplete();

            assertThat(cut.headers().get(CONNECTION)).isEqualTo(CONNECTION_CLOSE);
            verify(request).discardUnconsumedBody(true);
        }

        @Test
        void should_discard_unconsumed_body_after_end_without_response_body() {
            when(request.unconsumedBody()).thenReturn(UnconsumedBody.DISCARD);
            when(httpServerResponse.rxEnd()).thenReturn(Completable.complete());
            mockWithNull();

            cut.end(ctx).test().assertComplete();

            verify(request).discardUnconsumedBody(false);
        }

        @Test
        void should_discard_unconsumed_body_when_response_write_fails() {
            when(request.unconsumedBody()).thenReturn(UnconsumedBody.DISCARD_THEN_CLOSE);
            when(httpServerResponse.rxSend(any(Flowable.class))).thenReturn(Completable.error(new IOException("Connection reset by peer")));

            cut.end(ctx).test().assertComplete();

            verify(request).discardUnconsumedBody(true);
        }

        @Test
        void should_decide_before_writing_the_response() {
            when(request.unconsumedBody()).thenReturn(UnconsumedBody.DISCARD_THEN_CLOSE, UnconsumedBody.NONE);
            when(httpServerResponse.rxSend(any(Flowable.class))).thenReturn(
                Completable.fromRunnable(() -> cut.headers().set(CONNECTION, "keep-alive"))
            );

            cut.end(ctx).test().assertComplete();

            verify(request).discardUnconsumedBody(true);
        }

        @Test
        void should_not_touch_connection_when_body_was_consumed() {
            cut.headers().set(CONNECTION, CONNECTION_CLOSE);

            cut.end(ctx).test().assertComplete();

            verify(request, never()).discardUnconsumedBody(anyBoolean());
        }
    }

    @Nested
    class BodyFailureTest {

        private final List<String> sent = new ArrayList<>();
        private final Logger logger = mock(Logger.class);

        @BeforeEach
        void sendLikeVertx() {
            lenient().when(ctx.withLogger(any())).thenReturn(logger);
            // rxSend pipes the flow into the response: a source error reaching it would end the response as complete.
            lenient()
                .when(httpServerResponse.rxSend(any(Flowable.class)))
                .thenAnswer(invocation ->
                    invocation
                        .<Flowable<io.vertx.rxjava3.core.buffer.Buffer>>getArgument(0)
                        .doOnNext(buffer -> sent.add(buffer.toString()))
                        .ignoreElements()
                );
        }

        @Test
        void should_reset_client_response_when_body_fails_after_a_first_chunk() {
            cut.chunks(Flowable.just(Buffer.buffer("chunk1")).concatWith(Flowable.error(new RuntimeException(MOCK_EXCEPTION))));

            // Completed before the reset, which on HTTP/2 disposes the exchange at once.
            cut
                .end(ctx)
                .doOnComplete(() -> verify(httpServerResponse, never()).reset(anyLong()))
                .test()
                .assertComplete();

            assertThat(sent).containsExactly("chunk1");
            verify(httpServerResponse).reset(Http2Error.INTERNAL_ERROR.code());
            verify(metrics).setErrorKey(VertxHttpServerResponse.RESPONSE_BODY_FAILURE_KEY);
            verify(ctx).putInternalAttribute(eq(InternalContextAttributes.ATTR_INTERNAL_TRACING_ERROR), any(RuntimeException.class));
            verify(httpServerResponse, never()).setStatusCode(anyInt());
            verify(logger).error(anyString(), any(RuntimeException.class));
        }

        @Test
        void should_reset_client_response_when_body_fails_after_head_was_sent() {
            when(httpServerResponse.headWritten()).thenReturn(true);
            cut.chunks(Flowable.error(new RuntimeException(MOCK_EXCEPTION)));

            cut.end(ctx).test().assertComplete();

            assertThat(sent).isEmpty();
            verify(httpServerResponse).reset(Http2Error.INTERNAL_ERROR.code());
            verify(httpServerResponse, never()).setStatusCode(anyInt());
        }

        @Test
        void should_not_discard_the_unconsumed_request_body_after_a_reset() {
            when(request.unconsumedBody()).thenReturn(UnconsumedBody.DISCARD);
            cut.chunks(Flowable.just(Buffer.buffer("chunk1")).concatWith(Flowable.error(new RuntimeException(MOCK_EXCEPTION))));

            cut.end(ctx).test().assertComplete();

            verify(httpServerResponse).reset(Http2Error.INTERNAL_ERROR.code());
            verify(request, never()).discardUnconsumedBody(anyBoolean());
        }

        @Test
        void should_reset_instead_of_reporting_a_client_close_when_the_source_fails_with_a_connection_reset() {
            cut.chunks(Flowable.just(Buffer.buffer("chunk1")).concatWith(Flowable.error(new IOException("Connection reset by peer"))));

            cut.end(ctx).test().assertComplete();

            verify(httpServerResponse).reset(Http2Error.INTERNAL_ERROR.code());
            verify(metrics).setErrorKey(VertxHttpServerResponse.RESPONSE_BODY_FAILURE_KEY);
            verify(metrics, never()).setErrorKey(ClientCloseClassifier.CLIENT_ABORTED_TCP_RESET);
        }

        @Test
        void should_record_the_interruption_when_body_is_interrupted_after_head_was_sent() {
            cut.chunks(
                Flowable.just(Buffer.buffer("chunk1")).concatWith(
                    Flowable.error(new InterruptionFailureException(new ExecutionFailure(503).key("STOPPING").message("Stopping")))
                )
            );

            cut.end(ctx).test().assertComplete();

            verify(httpServerResponse).reset(Http2Error.INTERNAL_ERROR.code());
            verify(metrics).setErrorKey("STOPPING");
        }

        @Test
        void should_record_a_client_abort_when_the_client_is_gone_when_the_body_fails() {
            // Open when the response starts, closed by the time the body fails.
            when(httpServerResponse.closed()).thenReturn(false, true);
            cut.chunks(Flowable.just(Buffer.buffer("chunk1")).concatWith(Flowable.error(new RuntimeException(MOCK_EXCEPTION))));

            // Left to the dispose the closed connection triggers, as for any client abort.
            cut.end(ctx).test().assertNotComplete().assertNoErrors();

            verify(metrics).setErrorKey(ClientCloseClassifier.CLIENT_ABORTED_CHANNEL_CLOSED);
            verify(httpServerResponse, never()).reset(anyLong());
            verify(logger, never()).error(anyString(), any(Throwable.class));
        }

        @Test
        void should_answer_an_error_when_body_fails_before_head_was_sent() {
            cut.chunks(Flowable.error(new RuntimeException(MOCK_EXCEPTION)));
            cut.headers().set(HttpHeaderNames.CONTENT_LENGTH, "1000");
            cut.headers().set(HttpHeaderNames.CONTENT_ENCODING, "gzip");

            cut.end(ctx).test().assertComplete();

            final String payload = "{\"message\":\"Internal Server Error\",\"http_status_code\":500}";
            assertThat(sent).containsExactly(payload);
            verify(httpServerResponse).setStatusCode(500);
            verify(httpServerResponse).setStatusMessage("Internal Server Error");
            verify(httpServerResponse, never()).reset(anyLong());
            assertThat(cut.headers().get(HttpHeaderNames.CONTENT_LENGTH)).isEqualTo(String.valueOf(payload.length()));
            assertThat(cut.headers().get(HttpHeaderNames.CONTENT_TYPE)).isEqualTo(MediaType.APPLICATION_JSON);
            assertThat(cut.headers().contains(HttpHeaderNames.CONTENT_ENCODING)).isFalse();
            verify(metrics).setErrorKey(VertxHttpServerResponse.RESPONSE_BODY_FAILURE_KEY);
            verify(metrics).setResponseContentLength(payload.length());
            verify(logger).error(anyString(), any(Object.class), any(Object.class));
        }

        @Test
        void should_answer_the_interruption_status_when_body_is_interrupted_before_head_was_sent() {
            cut.chunks(Flowable.error(new InterruptionFailureException(new ExecutionFailure(503).key("STOPPING").message("Stopping"))));

            cut.end(ctx).test().assertComplete();

            assertThat(sent).containsExactly("{\"message\":\"Stopping\",\"http_status_code\":503}");
            verify(httpServerResponse).setStatusCode(503);
            verify(metrics).setErrorKey("STOPPING");
            verify(logger, never()).error(anyString(), any(Object.class), any(Object.class));
        }

        @Test
        void should_answer_the_reason_phrase_when_the_interruption_has_no_message() {
            cut.chunks(Flowable.error(new InterruptionFailureException(new ExecutionFailure(503).key("STOPPING"))));

            cut.end(ctx).test().assertComplete();

            assertThat(sent).containsExactly("{\"message\":\"Service Unavailable\",\"http_status_code\":503}");
        }

        @Test
        void should_keep_chunked_framing_when_answering_an_error_before_head_was_sent() {
            cut.chunks(Flowable.error(new RuntimeException(MOCK_EXCEPTION)));
            cut.headers().set(HttpHeaderNames.TRANSFER_ENCODING, "chunked");

            cut.end(ctx).test().assertComplete();

            assertThat(cut.headers().contains(HttpHeaderNames.CONTENT_LENGTH)).isFalse();
            assertThat(cut.headers().get(HttpHeaderNames.TRANSFER_ENCODING)).isEqualTo("chunked");
        }

        @Test
        void should_log_the_body_failure_once_when_the_error_response_then_fails_to_be_sent() {
            when(httpServerResponse.rxSend(any(Flowable.class))).thenAnswer(invocation ->
                invocation
                    .<Flowable<io.vertx.rxjava3.core.buffer.Buffer>>getArgument(0)
                    .ignoreElements()
                    .andThen(Completable.error(new RuntimeException("Write failed")))
            );
            cut.chunks(Flowable.error(new RuntimeException(MOCK_EXCEPTION)));

            cut.end(ctx).test().assertComplete();

            verify(logger).error(anyString(), any(Object.class), any(Object.class));
            verify(logger, never()).error(anyString(), any(Throwable.class));
        }

        @Test
        void should_neither_reset_nor_answer_when_only_the_send_fails() {
            when(httpServerResponse.rxSend(any(Flowable.class))).thenReturn(Completable.error(new RuntimeException(MOCK_EXCEPTION)));

            cut.end(ctx).test().assertComplete();

            verify(httpServerResponse, never()).reset(anyLong());
            verify(httpServerResponse, never()).setStatusCode(anyInt());
            verify(metrics, never()).setErrorKey(VertxHttpServerResponse.RESPONSE_BODY_FAILURE_KEY);
        }
    }

    private void mockWithEmpty() {
        final Flowable<Buffer> chunks = Flowable.<Buffer>empty().doOnSubscribe(subscription -> subscriptionCount.incrementAndGet());

        cut = new VertxHttpServerResponse(request);
        cut.chunks(chunks);
    }

    private void mockWithNull() {
        cut = new VertxHttpServerResponse(request);
        cut.chunks(null);
    }

    private void mockWithError() {
        final Flowable<Buffer> chunks = Flowable.<Buffer>error(new RuntimeException(MOCK_EXCEPTION)).doOnSubscribe(subscription ->
            subscriptionCount.incrementAndGet()
        );

        cut = new VertxHttpServerResponse(request);
        cut.chunks(chunks);
    }
}
