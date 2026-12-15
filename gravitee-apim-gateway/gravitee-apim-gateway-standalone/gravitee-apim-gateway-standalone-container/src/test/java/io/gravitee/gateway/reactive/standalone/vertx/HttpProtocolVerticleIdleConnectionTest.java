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
package io.gravitee.gateway.reactive.standalone.vertx;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.gravitee.gateway.reactive.reactor.HttpRequestDispatcher;
import io.gravitee.node.api.certificate.KeyStoreLoaderOptions;
import io.gravitee.node.api.certificate.TrustStoreLoaderOptions;
import io.gravitee.node.api.server.DefaultServerManager;
import io.gravitee.node.api.server.ServerManager;
import io.gravitee.node.certificates.DefaultKeyStoreLoaderFactoryRegistry;
import io.gravitee.node.vertx.server.http.VertxHttpServer;
import io.gravitee.node.vertx.server.http.VertxHttpServerFactory;
import io.gravitee.node.vertx.server.http.VertxHttpServerOptions;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.subjects.CompletableSubject;
import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpClient;
import io.vertx.core.http.HttpClientOptions;
import io.vertx.core.http.HttpClientRequest;
import io.vertx.core.http.HttpClientResponse;
import io.vertx.core.http.HttpConnection;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.HttpVersion;
import io.vertx.core.net.NetClient;
import io.vertx.core.net.NetSocket;
import io.vertx.junit5.VertxExtension;
import io.vertx.rxjava3.core.http.HttpServerRequest;
import java.lang.ref.WeakReference;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Uses a plain dispatcher rather than a mock, as a mock records its invocations and would retain the requests itself.
 */
@ExtendWith(VertxExtension.class)
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class HttpProtocolVerticleIdleConnectionTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final String HOST = "127.0.0.1";

    private final ServerManager serverManager = new DefaultServerManager();
    private final RetentionProbeDispatcher dispatcher = new RetentionProbeDispatcher();

    // Vert.x closes a client it finds unreachable on GC, and these tests force one: a local client may be closed mid-test.
    private HttpClient http1Client;
    private HttpClient http2Client;
    private NetClient netClient;

    @BeforeEach
    void deployVerticle(Vertx vertx) throws Exception {
        final VertxHttpServerFactory serverFactory = new VertxHttpServerFactory(
            io.vertx.rxjava3.core.Vertx.newInstance(vertx),
            new DefaultKeyStoreLoaderFactoryRegistry<>(),
            new DefaultKeyStoreLoaderFactoryRegistry<>()
        );
        serverManager.register(
            serverFactory.create(
                VertxHttpServerOptions.builder()
                    .id("UnitTest")
                    .prefix("servers[0]")
                    .port(0)
                    .keyStoreLoaderOptions(KeyStoreLoaderOptions.builder().build())
                    .trustStoreLoaderOptions(TrustStoreLoaderOptions.builder().build())
                    .build()
            )
        );
        get(vertx.deployVerticle(new HttpProtocolVerticle(serverManager, dispatcher)));

        http1Client = vertx.createHttpClient(new HttpClientOptions().setProtocolVersion(HttpVersion.HTTP_1_1));
        http2Client = vertx.createHttpClient(
            new HttpClientOptions().setProtocolVersion(HttpVersion.HTTP_2).setHttp2ClearTextUpgrade(false)
        );
        netClient = vertx.createNetClient();
    }

    @AfterEach
    void closeClients() throws Exception {
        get(Future.all(http1Client.close(), http2Client.close(), netClient.close()));
    }

    @ParameterizedTest
    @CsvSource({ "HTTP_1_1, /ended", "HTTP_1_1, /error", "HTTP_2, /ended", "HTTP_2, /error" })
    void should_release_a_finished_request_while_its_connection_stays_open(HttpVersion version, String path) throws Exception {
        // Given
        final AtomicBoolean connectionClosed = new AtomicBoolean();
        final HttpClientRequest request = open(version == HttpVersion.HTTP_2 ? http2Client : http1Client, path);
        request.connection().closeHandler(v -> connectionClosed.set(true));

        // When
        complete(request);

        // Then
        assertReleased(path);
        assertThat(connectionClosed).isFalse();
    }

    @Test
    void should_keep_cancelling_the_post_response_processing_when_the_connection_closes() throws Exception {
        // Given
        final HttpClientRequest request = open(http1Client, "/post-response-pending");
        complete(request);

        // When
        get(request.connection().close());

        // Then
        assertCancelled("/post-response-pending");
    }

    @Nested
    class Concurrent_http2_requests {

        @Test
        void should_all_be_released_once_ended() throws Exception {
            // Given
            final List<String> paths = IntStream.range(0, 50)
                .mapToObj(i -> "/pending-" + i)
                .toList();
            final HttpConnection connection = open(http2Client, "/ended").connection();
            for (String path : paths) {
                final HttpClientRequest request = open(http2Client, path);
                assertThat(request.connection()).isSameAs(connection);
                request.send();
            }
            awaitPending(paths.toArray(String[]::new));

            // When
            paths.forEach(path -> dispatcher.pending.remove(path).onComplete());

            // Then
            assertReleased(paths.toArray(String[]::new));
            assertThat(dispatcher.cancelled).isEmpty();
        }

        @Test
        void should_be_released_or_cancelled_independently() throws Exception {
            // Given
            final HttpClientRequest first = open(http2Client, "/pending-1");
            first.send();
            final HttpClientRequest second = open(http2Client, "/pending-2");
            second.send();
            awaitPending("/pending-1", "/pending-2");
            final HttpClientRequest ended = open(http2Client, "/ended");
            assertThat(List.of(second.connection(), ended.connection())).containsOnly(first.connection());

            // When
            complete(ended);

            // Then
            assertReleased("/ended");
            assertThat(dispatcher.cancelled).isEmpty();

            // When
            get(first.connection().close());

            // Then
            assertCancelled("/pending-1", "/pending-2");
            assertReleased("/pending-1", "/pending-2");
        }

        @Test
        void should_only_cancel_the_request_whose_stream_is_reset() throws Exception {
            // Given
            final HttpClientRequest reset = open(http2Client, "/pending-1");
            reset.send();
            final HttpClientRequest other = open(http2Client, "/pending-2");
            final Future<HttpClientResponse> otherResponse = other.send();
            awaitPending("/pending-1", "/pending-2");
            assertThat(other.connection()).isSameAs(reset.connection());

            // When
            reset.reset();

            // Then
            assertCancelled("/pending-1");
            assertReleased("/pending-1");

            // When
            dispatcher.pending.get("/pending-2").onComplete();

            // Then
            assertThat(get(otherResponse).statusCode()).isEqualTo(200);
            assertCancelled("/pending-1");
        }
    }

    @Nested
    class Pipelined_http1_requests {

        @Test
        void should_all_be_released_once_ended() throws Exception {
            // Given
            final AtomicBoolean connectionClosed = new AtomicBoolean();
            final NetSocket socket = get(netClient.connect(actualPort(), HOST));
            socket.closeHandler(v -> connectionClosed.set(true));
            socket.write(rawRequest("/ended-1") + rawRequest("/pending") + rawRequest("/ended-2"));
            awaitPending("/pending");

            // When
            dispatcher.pending.remove("/pending").onComplete();

            // Then
            await()
                .atMost(TIMEOUT)
                .until(() -> dispatcher.payloads.containsKey("/ended-2"));
            assertReleased("/ended-1", "/pending", "/ended-2");
            assertThat(connectionClosed).isFalse();
        }

        @Test
        void should_cancel_the_pending_one_when_the_connection_closes() throws Exception {
            // Given
            final NetSocket socket = get(netClient.connect(actualPort(), HOST));
            socket.write(rawRequest("/ended-1") + rawRequest("/pending") + rawRequest("/ended-2"));
            awaitPending("/pending");

            // When
            get(socket.close());

            // Then
            assertCancelled("/pending");
            assertReleased("/pending");
        }

        private String rawRequest(String path) {
            return "GET " + path + " HTTP/1.1\r\nHost: localhost\r\n\r\n";
        }
    }

    private HttpClientRequest open(HttpClient client, String path) throws Exception {
        return get(client.request(HttpMethod.GET, actualPort(), HOST, path));
    }

    private void complete(HttpClientRequest request) throws Exception {
        get(request.send().compose(HttpClientResponse::body));
    }

    private void awaitPending(String... paths) {
        await()
            .atMost(TIMEOUT)
            .untilAsserted(() -> assertThat(dispatcher.pending).containsOnlyKeys(paths));
    }

    private void assertReleased(String... paths) {
        await()
            .atMost(TIMEOUT)
            .untilAsserted(() -> {
                System.gc();
                assertThat(paths).allSatisfy(path -> {
                    assertThat(dispatcher.requests.get(path).get()).as("request %s", path).isNull();
                    assertThat(dispatcher.payloads.get(path).get()).as("payload of %s", path).isNull();
                });
            });
    }

    private void assertCancelled(String... paths) {
        await()
            .atMost(TIMEOUT)
            .untilAsserted(() -> assertThat(dispatcher.cancelled).containsExactlyInAnyOrder(paths));
    }

    private static <T> T get(Future<T> future) throws Exception {
        return future.toCompletionStage().toCompletableFuture().get(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
    }

    private int actualPort() {
        return serverManager.servers(VertxHttpServer.class).getFirst().instances().getFirst().actualPort();
    }

    private static class RetentionProbeDispatcher implements HttpRequestDispatcher {

        private final Map<String, WeakReference<Object>> requests = new ConcurrentHashMap<>();
        private final Map<String, WeakReference<byte[]>> payloads = new ConcurrentHashMap<>();
        private final Map<String, CompletableSubject> pending = new ConcurrentHashMap<>();
        private final Queue<String> cancelled = new ConcurrentLinkedQueue<>();

        @Override
        public Completable dispatch(HttpServerRequest request, String serverId) {
            final String path = request.path();
            final byte[] payload = new byte[1024];
            requests.put(path, new WeakReference<>(request.getDelegate()));
            payloads.put(path, new WeakReference<>(payload));

            final Completable dispatched;
            if (path.startsWith("/pending")) {
                dispatched = pending(path).andThen(request.response().rxEnd());
            } else if (path.startsWith("/post-response-pending")) {
                dispatched = request.response().rxEnd().andThen(pending(path));
            } else if (path.startsWith("/error")) {
                dispatched = Completable.error(new IllegalStateException("Dispatch failure"));
            } else {
                dispatched = request.response().rxEnd();
            }
            // Captures the payload so that it lives as long as the dispatch chain, as the bodies of a real request do.
            return dispatched.doFinally(() -> assertThat(payload).isNotNull());
        }

        private Completable pending(String path) {
            return Completable.defer(() -> {
                final CompletableSubject subject = CompletableSubject.create();
                pending.put(path, subject);
                return subject;
            }).doOnDispose(() -> cancelled.add(path));
        }
    }
}
