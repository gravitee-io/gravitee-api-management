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
package io.gravitee.plugin.endpoint.http.proxy.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;

import io.vertx.core.http.HttpClientOptions;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.PoolOptions;
import io.vertx.core.net.NetSocket;
import io.vertx.rxjava3.core.Vertx;
import io.vertx.rxjava3.core.http.HttpClient;
import io.vertx.rxjava3.core.http.HttpClientResponse;
import io.vertx.rxjava3.core.http.HttpConnection;
import io.vertx.rxjava3.core.net.NetServer;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ResponseEndMarkerWatcherTest {

    private static final int BODY_SIZE = 147_456;
    private static final long WAIT_SECONDS = 10;
    private static final String CHUNKED_HEAD = "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\nConnection: close\r\n\r\n";
    private static final String TERMINAL_CHUNK = "\r\n0\r\n\r\n";
    private static final String COMPLETE_KEEP_ALIVE_RESPONSE = "HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\nok";

    private Vertx vertx;
    private NetServer backend;
    private HttpClient client;
    private boolean watching;

    @BeforeEach
    void startVertx() {
        vertx = Vertx.vertx();
    }

    @AfterEach
    void stopVertx() {
        if (client != null) {
            client.close().blockingAwait(WAIT_SECONDS, TimeUnit.SECONDS);
        }
        if (backend != null) {
            backend.rxClose().blockingAwait(WAIT_SECONDS, TimeUnit.SECONDS);
        }
        vertx.close().blockingAwait(WAIT_SECONDS, TimeUnit.SECONDS);
    }

    static Stream<Arguments> watchedResponses() {
        return Stream.of(
            Arguments.of(
                Named.of(
                    "complete chunked response that closed before the client read it",
                    new Object[] { CHUNKED_HEAD, Integer.toHexString(BODY_SIZE) + "\r\n", body(), TERMINAL_CHUNK }
                ),
                true
            ),
            Arguments.of(
                Named.of(
                    "chunked response cut off before its terminal chunk",
                    new Object[] { CHUNKED_HEAD, Integer.toHexString(BODY_SIZE) + "\r\n", body() }
                ),
                false
            ),
            Arguments.of(
                Named.of(
                    "chunked response whose next chunk size line is malformed",
                    new Object[] { CHUNKED_HEAD, Integer.toHexString(BODY_SIZE) + "\r\n", body(), "\r\nzz\r\n" }
                ),
                false
            ),
            Arguments.of(
                Named.of(
                    "complete fixed-length response that closed before the client read it",
                    new Object[] { "HTTP/1.1 200 OK\r\nContent-Length: " + BODY_SIZE + "\r\nConnection: close\r\n\r\n", body() }
                ),
                true
            )
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("watchedResponses")
    void should_report_whether_a_watched_response_was_fully_received(final Object[] backendParts, final boolean expectedFullyReceived)
        throws InterruptedException {
        backend = backendWritingThenClosing(backendParts);
        client = watchedClient();

        final ClosedResponse closed = receiveResponseUntilItsConnectionCloses();

        assertThat(ResponseEndMarkerWatcher.lastResponseFullyReceived(closed.connection())).isEqualTo(expectedFullyReceived);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("watchedResponses")
    void should_count_the_body_bytes_a_watched_response_received(final Object[] backendParts) throws InterruptedException {
        backend = backendWritingThenClosing(backendParts);
        client = watchedClient();

        final ClosedResponse closed = receiveResponseUntilItsConnectionCloses();

        assertThat(ResponseEndMarkerWatcher.lastResponseBodyBytesReceived(closed.connection())).isEqualTo(BODY_SIZE);
    }

    @Test
    void should_report_unknown_when_the_connection_was_not_watched() throws InterruptedException {
        backend = backendWritingThenClosing(CHUNKED_HEAD, Integer.toHexString(BODY_SIZE) + "\r\n", body(), TERMINAL_CHUNK);
        client = vertx.createHttpClient(new HttpClientOptions().setKeepAlive(false));

        final ClosedResponse closed = receiveResponseUntilItsConnectionCloses();

        assertThat(ResponseEndMarkerWatcher.lastResponseFullyReceived(closed.connection())).isNull();
        assertThat(ResponseEndMarkerWatcher.lastResponseBodyBytesReceived(closed.connection())).isNegative();
    }

    @Test
    void should_report_unknown_when_a_watched_connection_received_no_response_head() throws InterruptedException {
        backend = backendWritingThenClosing();
        client = watchedClient();

        final HttpConnection connection = watchConnectionUntilItCloses();

        assertThat(ResponseEndMarkerWatcher.lastResponseFullyReceived(connection)).isNull();
        assertThat(ResponseEndMarkerWatcher.lastResponseBodyBytesReceived(connection)).isNegative();
    }

    static Stream<Arguments> secondResponsesOnAReusedConnection() {
        return Stream.of(
            Arguments.of(
                Named.of(
                    "complete second response that closed before the client read it",
                    new Object[] { CHUNKED_HEAD, Integer.toHexString(BODY_SIZE) + "\r\n", body(), TERMINAL_CHUNK }
                ),
                true
            ),
            Arguments.of(
                Named.of(
                    "second chunked response cut off before its terminal chunk",
                    new Object[] { CHUNKED_HEAD, Integer.toHexString(BODY_SIZE) + "\r\n", body() }
                ),
                false
            )
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("secondResponsesOnAReusedConnection")
    void should_judge_only_the_last_response_of_a_reused_keep_alive_connection(
        final Object[] secondResponseParts,
        final boolean expectedFullyReceived
    ) throws InterruptedException {
        backend = backendAnsweringTwiceThenClosing(new Object[] { COMPLETE_KEEP_ALIVE_RESPONSE }, secondResponseParts);
        client = watchedKeepAliveClientWithOneConnection();

        final HttpConnection firstConnection = receiveWatchedResponseFully();
        final ClosedResponse closed = receiveResponseUntilItsConnectionCloses();

        assertThat(closed.connection().getDelegate())
            .as("The second request reused the first connection")
            .isSameAs(firstConnection.getDelegate());
        assertThat(ResponseEndMarkerWatcher.lastResponseFullyReceived(closed.connection())).isEqualTo(expectedFullyReceived);
        assertThat(ResponseEndMarkerWatcher.lastResponseBodyBytesReceived(closed.connection())).isEqualTo(BODY_SIZE);
    }

    private HttpClient watchedKeepAliveClientWithOneConnection() {
        watching = true;
        return vertx.createHttpClient(new HttpClientOptions().setKeepAlive(true), new PoolOptions().setHttp1MaxSize(1));
    }

    private HttpConnection receiveWatchedResponseFully() {
        return client
            .rxRequest(HttpMethod.GET, backend.actualPort(), "localhost", "/")
            .flatMap(request -> {
                ResponseEndMarkerWatcher.watch(request.connection());
                return request
                    .rxSend()
                    .flatMap(response -> response.rxBody())
                    .map(body -> request.connection());
            })
            .timeout(WAIT_SECONDS, TimeUnit.SECONDS)
            .blockingGet();
    }

    private HttpConnection watchConnectionUntilItCloses() throws InterruptedException {
        final CountDownLatch connectionClosed = new CountDownLatch(1);
        final AtomicReference<HttpConnection> watched = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        client
            .rxRequest(HttpMethod.GET, backend.actualPort(), "localhost", "/")
            .flatMap(request -> {
                ResponseEndMarkerWatcher.watch(request.connection());
                watched.set(request.connection());
                request.connection().closeHandler(v -> connectionClosed.countDown());
                return request.rxSend();
            })
            .subscribe(
                response -> {},
                error -> {
                    if (watched.get() == null) {
                        failure.set(error);
                        connectionClosed.countDown();
                    }
                }
            );
        assertThat(connectionClosed.await(WAIT_SECONDS, TimeUnit.SECONDS)).as("The backend closed the connection").isTrue();
        if (failure.get() != null) {
            fail("The client request failed", failure.get());
        }
        return watched.get();
    }

    private HttpClient watchedClient() {
        watching = true;
        return vertx.createHttpClient(new HttpClientOptions().setKeepAlive(false));
    }

    private ClosedResponse receiveResponseUntilItsConnectionCloses() throws InterruptedException {
        final CountDownLatch connectionClosed = new CountDownLatch(1);
        final AtomicReference<ClosedResponse> received = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        client
            .rxRequest(HttpMethod.GET, backend.actualPort(), "localhost", "/")
            .flatMap(request -> {
                if (watching) {
                    ResponseEndMarkerWatcher.watch(request.connection());
                }
                request.connection().closeHandler(v -> connectionClosed.countDown());
                return request.rxSend().map(response -> new ClosedResponse(response, request.connection()));
            })
            .subscribe(
                closedResponse -> {
                    closedResponse.response().pause();
                    received.set(closedResponse);
                },
                error -> {
                    failure.set(error);
                    connectionClosed.countDown();
                }
            );
        assertThat(connectionClosed.await(WAIT_SECONDS, TimeUnit.SECONDS)).as("The backend closed the connection").isTrue();
        if (failure.get() != null) {
            fail("The client request failed", failure.get());
        }
        return received.get();
    }

    private NetServer backendWritingThenClosing(final Object... parts) {
        final AtomicBoolean answered = new AtomicBoolean();
        return vertx
            .createNetServer()
            .connectHandler(socket ->
                socket.handler(requestBytes -> {
                    if (answered.compareAndSet(false, true)) {
                        writeThenClose(socket.getDelegate(), parts);
                    }
                })
            )
            .rxListen(0)
            .blockingGet();
    }

    private NetServer backendAnsweringTwiceThenClosing(final Object[] firstResponseParts, final Object[] secondResponseParts) {
        return vertx
            .createNetServer()
            .connectHandler(socket -> {
                final AtomicInteger requestsAnswered = new AtomicInteger();
                socket.handler(requestBytes -> {
                    switch (requestsAnswered.getAndIncrement()) {
                        case 0 -> write(socket.getDelegate(), firstResponseParts);
                        case 1 -> writeThenClose(socket.getDelegate(), secondResponseParts);
                    }
                });
            })
            .rxListen(0)
            .blockingGet();
    }

    private static void writeThenClose(final NetSocket rawSocket, final Object[] parts) {
        write(rawSocket, parts);
        rawSocket.write("").onComplete(written -> rawSocket.close());
    }

    private static void write(final NetSocket rawSocket, final Object[] parts) {
        for (final Object part : parts) {
            if (part instanceof byte[] bytes) {
                rawSocket.write(io.vertx.core.buffer.Buffer.buffer(bytes));
            } else {
                rawSocket.write(part.toString());
            }
        }
    }

    private static byte[] body() {
        final byte[] body = new byte[BODY_SIZE];
        for (int i = 0; i < body.length; i++) {
            body[i] = (byte) ('a' + (i % 26));
        }
        return body;
    }

    private record ClosedResponse(HttpClientResponse response, HttpConnection connection) {}
}
