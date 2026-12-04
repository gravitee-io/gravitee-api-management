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
package io.gravitee.plugin.endpoint.http.proxy.connector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.reactivex.rxjava3.subscribers.TestSubscriber;
import io.vertx.core.Context;
import io.vertx.core.Handler;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpClientResponse;
import io.vertx.core.http.HttpClosedException;
import io.vertx.core.http.HttpHeaders;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class CloseRecoveryResponseBodyTest {

    private static final int CHUNK_COUNT = 8;
    private static final int CHUNK_SIZE = 4096;
    private static final int CHUNKS_RECEIVED_BEFORE_CLOSE = 4;
    private static final int LATE_CHUNK_COUNT = 2;
    private static final long AWAIT_SECONDS = 5;
    private static final long UNKNOWN_LENGTH = -1;
    private static final long BODY_LENGTH = (long) CHUNK_COUNT * CHUNK_SIZE;
    private static final long LATE_TAIL_DELAY_MILLIS = 300;
    private static final long MISSING_BYTES_GRACE_MILLIS = 150;

    private static Vertx vertx;

    @BeforeAll
    static void startVertx() {
        vertx = Vertx.vertx();
    }

    @AfterAll
    static void stopVertx() {
        vertx.close().await();
    }

    static Stream<Arguments> closeCauses() {
        return Stream.of(
            Arguments.of("connection closed", new HttpClosedException("Connection was closed"), null),
            Arguments.of("connection reset", new SocketException("Connection reset"), "chunked")
        );
    }

    static Stream<Arguments> closeCausesAfterEndMarker() {
        return Stream.of(
            Arguments.of("connection closed", new HttpClosedException("Connection was closed"), null, UNKNOWN_LENGTH),
            Arguments.of("connection reset", new SocketException("Connection reset"), "chunked", UNKNOWN_LENGTH),
            Arguments.of("connection reset with mixed-case chunked", new SocketException("Connection reset"), "Chunked", UNKNOWN_LENGTH),
            Arguments.of(
                "connection reset with chunked after another coding",
                new SocketException("Connection reset"),
                "gzip, chunked",
                UNKNOWN_LENGTH
            ),
            Arguments.of(
                "connection reset with Content-Length",
                new SocketException("Connection reset"),
                null,
                (long) CHUNK_COUNT * CHUNK_SIZE
            )
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("closeCausesAfterEndMarker")
    void should_deliver_the_chunks_held_back_when_the_connection_closes_after_the_end_marker_arrived(
        final String name,
        final Throwable cause,
        final String transferEncoding,
        final long announcedBodyLength
    ) {
        final FakeEndpointResponse endpoint = new FakeEndpointResponse(transferEncoding);
        final TestSubscriber<Buffer> subscriber = new CloseRecoveryResponseBody(
            io.vertx.rxjava3.core.http.HttpClientResponse.newInstance(endpoint.response),
            announcedBodyLength,
            () -> true,
            () -> BODY_LENGTH
        ).test();

        endpoint.closeWithTailHeldBack(cause);

        subscriber.awaitDone(AWAIT_SECONDS, TimeUnit.SECONDS).assertComplete();
        assertThat(concatenated(subscriber.values())).isEqualTo(endpoint.body());
    }

    @Test
    void should_wait_for_the_body_bytes_the_connection_received_when_vertx_hands_them_over_late() {
        final FakeEndpointResponse endpoint = new FakeEndpointResponse(null);
        final TestSubscriber<Buffer> subscriber = new CloseRecoveryResponseBody(
            io.vertx.rxjava3.core.http.HttpClientResponse.newInstance(endpoint.response),
            UNKNOWN_LENGTH,
            () -> true,
            () -> BODY_LENGTH
        ).test();

        endpoint.closeWithLastChunksArrivingAfter(new HttpClosedException("Connection was closed"), LATE_TAIL_DELAY_MILLIS);

        subscriber.awaitDone(AWAIT_SECONDS, TimeUnit.SECONDS).assertComplete();
        assertThat(concatenated(subscriber.values())).isEqualTo(endpoint.body());
    }

    @Test
    void should_fail_with_the_close_cause_when_body_bytes_the_connection_received_never_reach_the_body() {
        final FakeEndpointResponse endpoint = new FakeEndpointResponse(null);
        final HttpClosedException cause = new HttpClosedException("Connection was closed");
        final TestSubscriber<Buffer> subscriber = new CloseRecoveryResponseBody(
            io.vertx.rxjava3.core.http.HttpClientResponse.newInstance(endpoint.response),
            UNKNOWN_LENGTH,
            () -> true,
            () -> BODY_LENGTH,
            MISSING_BYTES_GRACE_MILLIS
        ).test();

        endpoint.closeWithLastChunksArrivingAfter(cause, AWAIT_SECONDS * 1000);

        subscriber.awaitDone(AWAIT_SECONDS, TimeUnit.SECONDS).assertError(cause);
    }

    @Test
    void should_fail_with_the_reset_when_a_close_delimited_connection_is_reset_after_the_end_marker_arrived() {
        final FakeEndpointResponse endpoint = new FakeEndpointResponse();
        final TestSubscriber<Buffer> subscriber = new CloseRecoveryResponseBody(
            io.vertx.rxjava3.core.http.HttpClientResponse.newInstance(endpoint.response),
            UNKNOWN_LENGTH,
            () -> true,
            () -> BODY_LENGTH
        ).test();
        final SocketException cause = new SocketException("Connection reset");

        endpoint.closeWithTailHeldBack(cause);

        subscriber.awaitDone(AWAIT_SECONDS, TimeUnit.SECONDS).assertError(cause);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("closeCauses")
    void should_fail_with_the_close_cause_when_the_connection_closes_before_the_end_marker_arrived(
        final String name,
        final Throwable cause,
        final String transferEncoding
    ) {
        final FakeEndpointResponse endpoint = new FakeEndpointResponse(transferEncoding);
        final TestSubscriber<Buffer> subscriber = new CloseRecoveryResponseBody(
            io.vertx.rxjava3.core.http.HttpClientResponse.newInstance(endpoint.response),
            UNKNOWN_LENGTH,
            () -> false,
            () -> BODY_LENGTH
        ).test();

        endpoint.closeWithTailHeldBack(cause);

        subscriber.awaitDone(AWAIT_SECONDS, TimeUnit.SECONDS).assertError(cause);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("closeCauses")
    void should_fail_with_the_close_cause_when_it_is_unknown_whether_the_end_marker_arrived(
        final String name,
        final Throwable cause,
        final String transferEncoding
    ) {
        final FakeEndpointResponse endpoint = new FakeEndpointResponse(transferEncoding);
        final TestSubscriber<Buffer> subscriber = new CloseRecoveryResponseBody(
            io.vertx.rxjava3.core.http.HttpClientResponse.newInstance(endpoint.response),
            UNKNOWN_LENGTH,
            () -> null,
            () -> BODY_LENGTH
        ).test();

        endpoint.closeWithTailHeldBack(cause);

        subscriber.awaitDone(AWAIT_SECONDS, TimeUnit.SECONDS).assertError(cause);
    }

    private static byte[] concatenated(final List<Buffer> chunks) {
        final Buffer all = Buffer.buffer();
        chunks.forEach(all::appendBuffer);
        return all.getBytes();
    }

    private static final class FakeEndpointResponse {

        private final HttpClientResponse response = mock(HttpClientResponse.class);
        private final AtomicReference<Handler<Buffer>> chunkHandler = new AtomicReference<>();
        private final AtomicReference<Handler<Throwable>> exceptionHandler = new AtomicReference<>();
        private final List<Buffer> chunks = new ArrayList<>();
        private final List<Buffer> heldBack = new ArrayList<>();
        private final Context context = vertx.getOrCreateContext();

        FakeEndpointResponse() {
            this(null);
        }

        FakeEndpointResponse(final String transferEncoding) {
            when(response.getHeader(HttpHeaders.TRANSFER_ENCODING)).thenReturn(transferEncoding);
            for (int i = 0; i < CHUNK_COUNT; i++) {
                final byte[] bytes = new byte[CHUNK_SIZE];
                Arrays.fill(bytes, (byte) i);
                chunks.add(Buffer.buffer(bytes));
            }
            when(response.pause()).thenReturn(response);
            when(response.fetch(anyLong())).thenReturn(response);
            when(response.handler(any())).thenAnswer(invocation -> {
                chunkHandler.set(invocation.getArgument(0));
                return response;
            });
            when(response.endHandler(any())).thenReturn(response);
            when(response.exceptionHandler(any())).thenAnswer(invocation -> {
                exceptionHandler.set(invocation.getArgument(0));
                return response;
            });
            when(response.resume()).thenAnswer(invocation -> {
                context.runOnContext(v -> releaseHeldBackChunks());
                return response;
            });
        }

        byte[] body() {
            return concatenated(chunks);
        }

        void closeWithLastChunksArrivingAfter(final Throwable cause, final long delayMillis) {
            context.runOnContext(v -> {
                chunks.subList(0, CHUNKS_RECEIVED_BEFORE_CLOSE).forEach(chunkHandler.get()::handle);
                heldBack.addAll(chunks.subList(CHUNKS_RECEIVED_BEFORE_CLOSE, CHUNK_COUNT - LATE_CHUNK_COUNT));
                exceptionHandler.get().handle(cause);
                vertx.setTimer(delayMillis, id ->
                    context.runOnContext(late -> deliver(chunks.subList(CHUNK_COUNT - LATE_CHUNK_COUNT, CHUNK_COUNT)))
                );
            });
        }

        void closeWithTailHeldBack(final Throwable cause) {
            context.runOnContext(v -> {
                chunks.subList(0, CHUNKS_RECEIVED_BEFORE_CLOSE).forEach(chunkHandler.get()::handle);
                heldBack.addAll(chunks.subList(CHUNKS_RECEIVED_BEFORE_CLOSE, CHUNK_COUNT));
                exceptionHandler.get().handle(cause);
            });
        }

        private void releaseHeldBackChunks() {
            deliver(heldBack);
            heldBack.clear();
        }

        private void deliver(final List<Buffer> toDeliver) {
            final Handler<Buffer> handler = chunkHandler.get();
            if (handler != null) {
                toDeliver.forEach(handler::handle);
            }
        }
    }
}
