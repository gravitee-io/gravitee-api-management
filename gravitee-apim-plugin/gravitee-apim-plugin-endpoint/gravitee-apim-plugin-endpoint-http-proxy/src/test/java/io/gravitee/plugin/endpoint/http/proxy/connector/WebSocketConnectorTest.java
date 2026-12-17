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
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyShort;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.common.http.HttpMethod;
import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.common.util.LinkedMultiValueMap;
import io.gravitee.gateway.api.http.HttpHeaders;
import io.gravitee.gateway.reactive.api.ExecutionFailure;
import io.gravitee.gateway.reactive.api.context.ContextAttributes;
import io.gravitee.gateway.reactive.api.context.http.HttpExecutionContext;
import io.gravitee.gateway.reactive.api.context.http.HttpRequest;
import io.gravitee.gateway.reactive.api.context.http.HttpResponse;
import io.gravitee.gateway.reactive.api.tracing.Tracer;
import io.gravitee.gateway.reactive.api.ws.WebSocket;
import io.gravitee.gateway.reactive.http.vertx.ws.VertxWebSocket;
import io.gravitee.node.api.configuration.Configuration;
import io.gravitee.node.api.server.DefaultServerManager;
import io.gravitee.node.api.server.ServerManager;
import io.gravitee.node.opentelemetry.tracer.noop.NoOpTracer;
import io.gravitee.plugin.endpoint.http.proxy.client.HttpClientFactory;
import io.gravitee.plugin.endpoint.http.proxy.client.WebSocketClientFactory;
import io.gravitee.plugin.endpoint.http.proxy.configuration.HttpProxyEndpointConnectorConfiguration;
import io.gravitee.plugin.endpoint.http.proxy.configuration.HttpProxyEndpointConnectorSharedConfiguration;
import io.gravitee.reporter.api.v4.metric.Metrics;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.observers.TestObserver;
import io.vertx.core.Handler;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.WebSocketFrame;
import io.vertx.core.net.NetServer;
import io.vertx.rxjava3.core.RxHelper;
import io.vertx.rxjava3.core.Vertx;
import io.vertx.rxjava3.core.http.ServerWebSocket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.Logger;

/**
 * Drives the connector against a raw TCP backend that answers the WebSocket handshake the way an RFC 7692 server
 * does, so the real Vert.x/Netty client-side extension negotiation is exercised.
 */
@ExtendWith(MockitoExtension.class)
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class WebSocketConnectorTest {

    private static final int TIMEOUT_SECONDS = 10;
    private static final int TEXT_FRAME = 0x1;
    private static final int CLOSE_FRAME = 0x8;
    private static final String WEBSOCKET_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";

    private static Vertx vertx;

    @Mock
    private HttpExecutionContext ctx;

    @Mock
    private HttpRequest request;

    @Mock
    private HttpResponse response;

    @Mock
    private Metrics metrics;

    @Mock
    private WebSocket callerWebSocket;

    @Mock
    private VertxWebSocket upgradedCallerWebSocket;

    @Mock
    private ServerWebSocket callerServerWebSocket;

    private HttpHeaders requestHeaders;
    private HttpHeaders responseHeaders;
    private NetServer backend;
    private CompletableFuture<String> backendReceivedExtensions;
    private CompletableFuture<String> backendReceivedProtocol;
    private volatile String backendSelectedProtocol;
    private volatile Buffer backendBytesAfterHandshake;
    private volatile boolean backendRefusesHandshake;
    private CompletableFuture<Void> backendConnectionClosed;
    private CompletableFuture<Integer> backendReceivedFirstFrame;
    private CompletableFuture<Void> backendAnswerAllowed;
    private final List<io.vertx.core.net.NetSocket> backendSockets = new CopyOnWriteArrayList<>();
    private final List<Map<String, String>> backendHandshakes = new CopyOnWriteArrayList<>();
    private final List<String> backendRequestTargets = new CopyOnWriteArrayList<>();
    private HttpProxyEndpointConnectorSharedConfiguration sharedConfiguration;
    private HttpProxyEndpointConnectorConfiguration configuration;

    @BeforeAll
    static void startVertx() {
        vertx = Vertx.vertx();
    }

    @AfterAll
    static void stopVertx() {
        vertx.close().blockingAwait(TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }

    @BeforeEach
    void init() throws Exception {
        backendReceivedExtensions = new CompletableFuture<>();
        backendReceivedProtocol = new CompletableFuture<>();
        backendSelectedProtocol = null;
        backendBytesAfterHandshake = null;
        backendRefusesHandshake = false;
        backendConnectionClosed = new CompletableFuture<>();
        backendReceivedFirstFrame = new CompletableFuture<>();
        backendAnswerAllowed = CompletableFuture.completedFuture(null);
        backendSockets.clear();
        backendHandshakes.clear();
        backendRequestTargets.clear();
        backend = vertx.getDelegate().createNetServer().connectHandler(this::answerHandshakeLikeRfc7692Server);
        backend.listen(0).toCompletionStage().toCompletableFuture().get(TIMEOUT_SECONDS, TimeUnit.SECONDS);

        lenient().when(ctx.request()).thenReturn(request);
        lenient().when(ctx.response()).thenReturn(response);
        lenient().when(ctx.metrics()).thenReturn(metrics);
        lenient().when(ctx.getTracer()).thenReturn(new Tracer(null, new NoOpTracer()));
        lenient().when(ctx.withLogger(any())).thenReturn(mock(Logger.class));
        lenient().when(ctx.getComponent(Vertx.class)).thenReturn(vertx);
        lenient().when(ctx.getComponent(Configuration.class)).thenReturn(mock(Configuration.class));
        lenient().when(ctx.getComponent(ServerManager.class)).thenReturn(new DefaultServerManager());
        lenient().when(ctx.interruptWith(any(ExecutionFailure.class))).thenReturn(Completable.complete());

        requestHeaders = HttpHeaders.create();
        lenient().when(request.headers()).thenReturn(requestHeaders);
        lenient().when(request.method()).thenReturn(HttpMethod.GET);
        lenient().when(request.parameters()).thenReturn(new LinkedMultiValueMap<>());
        lenient().when(request.pathInfo()).thenReturn("");
        lenient().when(request.webSocket()).thenReturn(callerWebSocket);
        responseHeaders = HttpHeaders.create();
        lenient().when(response.headers()).thenReturn(responseHeaders);

        lenient().when(callerWebSocket.upgrade()).thenReturn(Single.just(upgradedCallerWebSocket));
        lenient().when(callerWebSocket.close(anyInt())).thenReturn(Completable.complete());
        lenient().when(upgradedCallerWebSocket.getDelegate()).thenReturn(callerServerWebSocket);

        configuration = new HttpProxyEndpointConnectorConfiguration();
        configuration.setTarget("http://localhost:" + backend.actualPort() + "/ws");
        sharedConfiguration = new HttpProxyEndpointConnectorSharedConfiguration();
    }

    @AfterEach
    void stopBackend() {
        backend.close();
    }

    @Test
    void should_open_backend_websocket_when_caller_offers_client_max_window_bits() throws Exception {
        requestHeaders.set("Sec-WebSocket-Extensions", "permessage-deflate; client_max_window_bits");

        connect();

        verify(ctx, never()).interruptWith(any(ExecutionFailure.class));
        verify(callerWebSocket).upgrade();
    }

    @Test
    void should_keep_caller_extension_offer_for_the_caller_side_handshake() throws Exception {
        requestHeaders.set("Sec-WebSocket-Extensions", "permessage-deflate; client_max_window_bits");

        connect();

        assertThat(requestHeaders.get("Sec-WebSocket-Extensions")).isEqualTo("permessage-deflate; client_max_window_bits");
    }

    @Test
    void should_not_relay_caller_extension_offer_to_backend() throws Exception {
        requestHeaders.set("Sec-WebSocket-Extensions", "permessage-deflate; client_max_window_bits");
        sharedConfiguration.getHttpOptions().setUseCompression(false);

        connect();

        assertThat(backendReceivedExtensions.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEmpty();
        verify(ctx, never()).interruptWith(any(ExecutionFailure.class));
    }

    @Test
    void should_not_relay_backend_extension_answer_to_caller() throws Exception {
        connect();

        assertThat(backendReceivedExtensions.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).contains("permessage-deflate");
        assertThat(responseHeaders.contains("Sec-WebSocket-Extensions")).isFalse();
        verify(callerWebSocket).upgrade();
    }

    @Test
    void should_accept_backend_that_selects_no_sub_protocol() throws Exception {
        requestHeaders.set("Sec-WebSocket-Protocol", "USP");

        connect();

        assertThat(backendReceivedProtocol.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo("USP");
        verify(ctx, never()).interruptWith(any(ExecutionFailure.class));
        verify(callerWebSocket).upgrade();
        assertThat(responseHeaders.contains("Sec-WebSocket-Protocol")).isFalse();
        // The first handshake declares the sub protocol and is rejected by the client; the retry relays it as a plain header.
        assertThat(backendHandshakes).hasSize(2);
        assertThat(backendHandshakes.get(1)).containsEntry("Sec-WebSocket-Protocol", "USP");
    }

    @Test
    void should_strip_caller_extension_offer_on_the_retry_without_sub_protocols() throws Exception {
        requestHeaders.set("Sec-WebSocket-Protocol", "USP");
        requestHeaders.set("Sec-WebSocket-Extensions", "permessage-deflate; client_max_window_bits");
        sharedConfiguration.getHttpOptions().setUseCompression(false);

        connect();

        verify(ctx, never()).interruptWith(any(ExecutionFailure.class));
        assertThat(backendHandshakes).hasSize(2);
        assertThat(backendHandshakes).allSatisfy(handshake -> assertThat(handshake).containsEntry("Sec-WebSocket-Extensions", ""));
        assertThat(backendHandshakes.get(1)).containsEntry("Sec-WebSocket-Protocol", "USP");
    }

    @Test
    void should_not_retry_when_backend_selects_a_sub_protocol_the_caller_did_not_offer() throws Exception {
        requestHeaders.set("Sec-WebSocket-Protocol", "USP");
        backendSelectedProtocol = "other";

        connect();

        assertThat(backendHandshakes).hasSize(1);
        verify(ctx).interruptWith(argThat((ExecutionFailure failure) -> failure.statusCode() == 500));
        verify(callerWebSocket, never()).upgrade();
    }

    @Test
    void should_not_retry_when_backend_selects_an_empty_sub_protocol() throws Exception {
        requestHeaders.set("Sec-WebSocket-Protocol", "USP");
        backendSelectedProtocol = "";

        connect();

        assertThat(backendHandshakes).hasSize(1);
        verify(ctx).interruptWith(argThat((ExecutionFailure failure) -> failure.statusCode() == 500));
    }

    @Test
    void should_relay_sub_protocol_selected_by_backend_to_caller() throws Exception {
        requestHeaders.set("Sec-WebSocket-Protocol", "chat, USP");
        backendSelectedProtocol = "USP";

        connect();

        assertThat(backendReceivedProtocol.get(TIMEOUT_SECONDS, TimeUnit.SECONDS).replace(" ", "")).isEqualTo("chat,USP");
        verify(ctx, never()).interruptWith(any(ExecutionFailure.class));
        assertThat(responseHeaders.get("Sec-WebSocket-Protocol")).isEqualTo("USP");
    }

    @Test
    void should_close_caller_with_message_too_big_when_backend_frame_exceeds_limit() throws Exception {
        // Header of an unmasked text frame announcing 65_537 bytes: the client rejects it from the length alone.
        backendBytesAfterHandshake = Buffer.buffer(new byte[] { (byte) 0x81, 127, 0, 0, 0, 0, 0, 1, 0, 1 });

        connect();

        backendConnectionClosed.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        verify(callerServerWebSocket, timeout(TIMEOUT_SECONDS * 1000L)).close((short) 1009);
        // Closing the backend connection raises a second error: it must not override the first close status.
        verify(callerServerWebSocket, never()).close((short) 1011);
    }

    @Test
    void should_close_caller_with_internal_error_when_backend_breaks_the_protocol() throws Exception {
        // Unmasked frame with the reserved opcode 0x3.
        backendBytesAfterHandshake = Buffer.buffer(new byte[] { (byte) 0x83, 0 });

        connect();

        backendConnectionClosed.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        verify(callerServerWebSocket, timeout(TIMEOUT_SECONDS * 1000L)).close((short) 1011);
    }

    @Test
    void should_keep_the_query_values_out_of_the_backend_failure_log_lines() throws Exception {
        final Logger logger = mock(Logger.class);
        when(ctx.withLogger(any())).thenReturn(logger);
        configuration.setTarget("http://localhost:" + backend.actualPort() + "/ws?ticket=secret");
        backendBytesAfterHandshake = Buffer.buffer(new byte[] { (byte) 0x83, 0 });

        connect();

        backendConnectionClosed.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        verify(logger, timeout(TIMEOUT_SECONDS * 1000L)).warn(
            eq("WebSocket to backend {} failed ({}), closing the client WebSocket with status {}"),
            argThat((Object uri) -> uri.toString().equals("ws://localhost:" + backend.actualPort() + "/ws?ticket=***")),
            any(),
            any()
        );
        verify(logger, timeout(TIMEOUT_SECONDS * 1000L)).debug(
            eq("WebSocket to backend {} failure"),
            argThat((Object uri) -> !uri.toString().contains("secret")),
            any(Throwable.class)
        );
    }

    @Test
    void should_reject_with_400_when_query_has_an_illegal_character() {
        final Logger logger = mock(Logger.class);
        when(ctx.withLogger(any())).thenReturn(logger);
        givenQueryParameter("api-version", "<");

        connect();

        verify(ctx).interruptWith(
            argThat(
                (ExecutionFailure failure) ->
                    failure.statusCode() == HttpStatusCode.BAD_REQUEST_400 &&
                    "HTTP_PROXY_WEBSOCKET_INVALID_URI".equals(failure.key()) &&
                    "Invalid WebSocket request URI".equals(failure.message())
            )
        );
        verify(callerWebSocket, never()).upgrade();
        assertThat(backendHandshakes).isEmpty();
        // The reason names the violation; the raw query (a token, possibly) stays out of the log line.
        verify(logger).debug(
            eq("Rejecting WebSocket upgrade to {}: the request URI is not valid ({}, index {})"),
            argThat((Object uri) -> uri.toString().contains("api-version=***") && !uri.toString().contains("<")),
            eq("Illegal character in query"),
            eq(16)
        );
    }

    @Test
    void should_not_exhaust_the_endpoint_pool_with_illegal_query_requests() {
        sharedConfiguration.getHttpOptions().setMaxConcurrentConnections(1);
        final LinkedMultiValueMap<String, String> parameters = givenQueryParameter("api-version", "<");

        final WebSocketConnector connector = newConnector();
        for (int attempt = 0; attempt < 3; attempt++) {
            connect(connector);
        }
        verify(callerWebSocket, never()).upgrade();
        assertThat(backendHandshakes).isEmpty();

        parameters.clear();
        connect(connector);

        verify(callerWebSocket).upgrade();
        verify(ctx, never()).interruptWith(argThat((ExecutionFailure failure) -> failure.statusCode() != HttpStatusCode.BAD_REQUEST_400));
    }

    @Test
    void should_reject_illegal_character_in_path() {
        when(request.pathInfo()).thenReturn("/a<b");

        connect();

        verify(ctx).interruptWith(argThat((ExecutionFailure failure) -> failure.statusCode() == HttpStatusCode.BAD_REQUEST_400));
        verify(callerWebSocket, never()).upgrade();
        assertThat(backendHandshakes).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({ "'', value", "X-Custom, ' value'" })
    void should_reject_with_400_when_a_request_header_is_not_valid(String name, String value) {
        requestHeaders.add(name, value);

        connect();

        verify(ctx).interruptWith(
            argThat(
                (ExecutionFailure failure) ->
                    failure.statusCode() == HttpStatusCode.BAD_REQUEST_400 &&
                    "HTTP_PROXY_WEBSOCKET_INVALID_HEADERS".equals(failure.key()) &&
                    "Invalid WebSocket request headers".equals(failure.message())
            )
        );
        verify(callerWebSocket, never()).upgrade();
        assertThat(backendHandshakes).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = { "TE", "Sec-WebSocket-Extensions", "sec-websocket-extensions" })
    void should_not_check_headers_that_are_not_forwarded(String name) {
        requestHeaders.set(name, " value");

        connect();

        verify(ctx, never()).interruptWith(any(ExecutionFailure.class));
        verify(callerWebSocket).upgrade();
    }

    @Test
    void should_open_the_backend_websocket_after_requests_with_headers_that_are_not_valid() {
        sharedConfiguration.getHttpOptions().setMaxConcurrentConnections(1);
        requestHeaders.add("", "value");

        final WebSocketConnector connector = newConnector();
        for (int attempt = 0; attempt < 3; attempt++) {
            connect(connector);
        }
        verify(callerWebSocket, never()).upgrade();

        requestHeaders.remove("");
        connect(connector);

        verify(callerWebSocket).upgrade();
        assertThat(backendHandshakes).hasSize(1);
        verify(ctx, times(3)).interruptWith(argThat((ExecutionFailure failure) -> failure.statusCode() == HttpStatusCode.BAD_REQUEST_400));
    }

    @Test
    void should_forward_encoded_query_unchanged() throws Exception {
        givenQueryParameter("api-version", "%3C");

        connect();

        verify(ctx, never()).interruptWith(any(ExecutionFailure.class));
        verify(callerWebSocket).upgrade();
        assertThat(backendRequestTargets).anyMatch(target -> target.contains("api-version=%3C") && !target.contains("api-version=<"));
    }

    @Test
    void should_not_close_caller_again_when_already_closed() throws Exception {
        when(callerServerWebSocket.isClosed()).thenReturn(true);
        backendBytesAfterHandshake = Buffer.buffer(new byte[] { (byte) 0x83, 0 });

        connect();

        backendConnectionClosed.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        // The backend failure is handled on the event loop, possibly after the backend connection is seen closed:
        // wait for the connector to check the caller state before asserting it took no action.
        verify(callerServerWebSocket, timeout(TIMEOUT_SECONDS * 1000L).atLeastOnce()).isClosed();
        verify(callerServerWebSocket, never()).close(anyShort());
    }

    @Test
    void should_reject_with_400_when_the_request_target_is_not_valid_in_an_absolute_uri() {
        configuration.setTarget("http://localhost:" + backend.actualPort());
        when(request.pathInfo()).thenReturn("//[::1]/x");

        connect();

        verify(ctx).interruptWith(argThat((ExecutionFailure failure) -> failure.statusCode() == HttpStatusCode.BAD_REQUEST_400));
        verify(callerWebSocket, never()).upgrade();
        assertThat(backendHandshakes).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(
        {
            "'', /chat, /chat",
            "'', //chat, //chat",
            "'', '/chat?room=a%5B1%5D', '/chat?room=a%5B1%5D'",
            "/ws, /chat:1/@me, /ws/chat:1/@me",
            "/ws, '', /ws",
        }
    )
    void should_connect_when_the_request_target_is_valid(String targetPath, String pathInfo, String expectedTarget) {
        configuration.setTarget("http://localhost:" + backend.actualPort() + targetPath);
        when(request.pathInfo()).thenReturn(pathInfo);

        connect();

        verify(ctx, never()).interruptWith(any(ExecutionFailure.class));
        verify(callerWebSocket).upgrade();
        assertThat(backendRequestTargets).containsExactly("GET " + expectedTarget + " HTTP/1.1");
    }

    @Test
    void should_connect_when_the_endpoint_is_overridden_with_an_absolute_url() {
        configuration.setTarget("http://unused.invalid");
        when(ctx.getAttribute(ContextAttributes.ATTR_REQUEST_ENDPOINT)).thenReturn("http://localhost:" + backend.actualPort() + "/other");

        connect();

        verify(ctx, never()).interruptWith(any(ExecutionFailure.class));
        verify(callerWebSocket).upgrade();
        assertThat(backendRequestTargets).containsExactly("GET /other HTTP/1.1");
    }

    @Test
    void should_relay_the_backend_status_when_the_backend_refuses_the_handshake() {
        backendRefusesHandshake = true;

        connect();

        verify(callerWebSocket).close(404);
        verify(ctx).interruptWith(argThat((ExecutionFailure failure) -> failure.statusCode() == 404));
        verify(callerWebSocket, never()).upgrade();
    }

    @Test
    void should_close_the_backend_websocket_when_the_caller_upgrade_fails() throws Exception {
        when(callerWebSocket.upgrade()).thenReturn(Single.error(new IllegalStateException("Caller upgrade refused")));

        connect();

        assertThat(backendReceivedFirstFrame.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo(CLOSE_FRAME);
        verify(ctx).interruptWith(argThat((ExecutionFailure failure) -> failure.statusCode() == 500));
    }

    @Test
    void should_close_the_backend_websocket_opened_without_sub_protocol_when_the_caller_upgrade_fails() throws Exception {
        requestHeaders.set("Sec-WebSocket-Protocol", "USP");
        when(callerWebSocket.upgrade()).thenReturn(Single.error(new IllegalStateException("Caller upgrade refused")));

        connect();

        assertThat(backendHandshakes).hasSize(2);
        assertThat(backendReceivedFirstFrame.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo(CLOSE_FRAME);
    }

    @Test
    void should_close_the_backend_websocket_when_cancelled_during_the_caller_upgrade() throws Exception {
        when(callerWebSocket.upgrade()).thenReturn(Single.never());

        final TestObserver<Void> observer = subscribe(newConnector());
        verify(callerWebSocket, timeout(TIMEOUT_SECONDS * 1000L)).upgrade();
        observer.dispose();

        assertThat(backendReceivedFirstFrame.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo(CLOSE_FRAME);
    }

    @Test
    void should_close_the_backend_websocket_when_cancelled_during_the_backend_handshake() throws Exception {
        backendAnswerAllowed = new CompletableFuture<>();

        final TestObserver<Void> observer = subscribe(newConnector());
        backendReceivedExtensions.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        observer.dispose();
        backendAnswerAllowed.complete(null);

        assertThat(backendReceivedFirstFrame.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo(CLOSE_FRAME);
        verify(callerWebSocket, never()).upgrade();
    }

    @Test
    void should_keep_both_websockets_wired_when_cancelled_after_the_caller_upgrade() throws Exception {
        final TestObserver<Void> observer = subscribe(newConnector());
        observer.awaitDone(TIMEOUT_SECONDS, TimeUnit.SECONDS).assertComplete();
        observer.dispose();

        final ArgumentCaptor<Handler<WebSocketFrame>> callerFrameHandler = ArgumentCaptor.captor();
        verify(callerServerWebSocket).frameHandler(callerFrameHandler.capture());
        callerFrameHandler.getValue().handle(WebSocketFrame.textFrame("from caller", true));
        assertThat(backendReceivedFirstFrame.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo(TEXT_FRAME);

        // Unmasked, final text frame holding "ok".
        backendSockets.getLast().write(Buffer.buffer(new byte[] { (byte) 0x81, 2, 'o', 'k' }));
        verify(callerServerWebSocket, timeout(TIMEOUT_SECONDS * 1000L)).writeFrame(argThat(frame -> "ok".equals(frame.textData())));
    }

    private LinkedMultiValueMap<String, String> givenQueryParameter(String name, String value) {
        final LinkedMultiValueMap<String, String> parameters = new LinkedMultiValueMap<>();
        parameters.add(name, value);
        when(request.parameters()).thenReturn(parameters);
        return parameters;
    }

    private WebSocketConnector newConnector() {
        return new WebSocketConnector(configuration, sharedConfiguration, new HttpClientFactory(), new WebSocketClientFactory());
    }

    private void connect() {
        connect(newConnector());
    }

    private void connect(WebSocketConnector connector) {
        subscribe(connector).awaitDone(TIMEOUT_SECONDS, TimeUnit.SECONDS).assertComplete();
    }

    private TestObserver<Void> subscribe(WebSocketConnector connector) {
        return connector
            .connect(ctx)
            // The gateway subscribes on an event loop. From the test thread, the backend handshake can complete before the
            // connector registers its handlers, and Vert.x drops the error and close events raised in between.
            .subscribeOn(RxHelper.scheduler(vertx.getOrCreateContext()))
            .test();
    }

    /**
     * Accepts the first permessage-deflate offer and answers with the parameter set an RFC 7692 server commonly returns:
     * both no-context-takeover flags, its own window size, and a client window size only when the offer allowed one.
     */
    private void answerHandshakeLikeRfc7692Server(io.vertx.core.net.NetSocket socket) {
        final Buffer received = Buffer.buffer();
        final AtomicBoolean answered = new AtomicBoolean();
        backendSockets.add(socket);
        socket.closeHandler(v -> backendConnectionClosed.complete(null));
        socket.handler(chunk -> {
            if (answered.get()) {
                backendReceivedFirstFrame.complete(chunk.getByte(0) & 0x0F);
                return;
            }
            received.appendBuffer(chunk);
            final String head = received.toString(StandardCharsets.ISO_8859_1);
            if (!head.contains("\r\n\r\n")) {
                return;
            }
            answered.set(true);
            backendRequestTargets.add(head.lines().findFirst().orElse(""));
            final String key = header(head, "Sec-WebSocket-Key");
            final String offer = header(head, "Sec-WebSocket-Extensions");
            backendReceivedExtensions.complete(offer);
            backendReceivedProtocol.complete(header(head, "Sec-WebSocket-Protocol"));
            backendHandshakes.add(
                Map.of("Sec-WebSocket-Extensions", offer, "Sec-WebSocket-Protocol", header(head, "Sec-WebSocket-Protocol"))
            );

            if (backendRefusesHandshake) {
                socket.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n");
                return;
            }

            final StringBuilder handshake = new StringBuilder()
                .append("HTTP/1.1 101 Switching Protocols\r\n")
                .append("Upgrade: websocket\r\n")
                .append("Connection: Upgrade\r\n")
                .append("Sec-WebSocket-Accept: ")
                .append(accept(key))
                .append("\r\n");
            if (backendSelectedProtocol != null) {
                handshake.append("Sec-WebSocket-Protocol: ").append(backendSelectedProtocol).append("\r\n");
            }
            final String firstOffer = Arrays.stream(offer.split(","))
                .map(String::trim)
                .filter(extension -> extension.startsWith("permessage-deflate"))
                .findFirst()
                .orElse("");
            if (!firstOffer.isEmpty()) {
                handshake.append("Sec-WebSocket-Extensions: permessage-deflate; client_no_context_takeover; server_no_context_takeover");
                if (firstOffer.contains("client_max_window_bits")) {
                    handshake.append("; client_max_window_bits=15");
                }
                handshake.append("; server_max_window_bits=15\r\n");
            }
            backendAnswerAllowed.thenRun(() -> {
                socket.write(handshake.append("\r\n").toString());
                if (backendBytesAfterHandshake != null) {
                    socket.write(backendBytesAfterHandshake);
                }
            });
        });
    }

    private static String header(String head, String name) {
        final String prefix = name.toLowerCase(Locale.ROOT) + ":";
        return head
            .lines()
            .filter(line -> line.toLowerCase(Locale.ROOT).startsWith(prefix))
            .map(line -> line.substring(prefix.length()).trim())
            .reduce((first, second) -> first + ", " + second)
            .orElse("");
    }

    private static String accept(String key) {
        try {
            final byte[] sha1 = MessageDigest.getInstance("SHA-1").digest((key + WEBSOCKET_GUID).getBytes(StandardCharsets.US_ASCII));
            return Base64.getEncoder().encodeToString(sha1);
        } catch (Exception e) {
            throw new IllegalStateException("Unable to compute the WebSocket accept value", e);
        }
    }
}
