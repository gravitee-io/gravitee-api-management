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
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.common.http.HttpMethod;
import io.gravitee.common.util.LinkedMultiValueMap;
import io.gravitee.gateway.api.http.HttpHeaders;
import io.gravitee.gateway.reactive.api.ExecutionFailure;
import io.gravitee.gateway.reactive.api.context.http.HttpExecutionContext;
import io.gravitee.gateway.reactive.api.context.http.HttpRequest;
import io.gravitee.gateway.reactive.api.context.http.HttpResponse;
import io.gravitee.gateway.reactive.api.tracing.Tracer;
import io.gravitee.gateway.reactive.api.ws.WebSocket;
import io.gravitee.gateway.reactive.core.tls.TlsCapturePolicy;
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
import io.vertx.core.buffer.Buffer;
import io.vertx.core.net.NetServer;
import io.vertx.core.net.NetServerOptions;
import io.vertx.core.net.SelfSignedCertificate;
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
    private CompletableFuture<Void> backendConnectionClosed;
    private final List<Map<String, String>> backendHandshakes = new CopyOnWriteArrayList<>();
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
        backendConnectionClosed = new CompletableFuture<>();
        backendHandshakes.clear();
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
    void should_not_close_caller_again_when_already_closed() throws Exception {
        when(callerServerWebSocket.isClosed()).thenReturn(true);
        backendBytesAfterHandshake = Buffer.buffer(new byte[] { (byte) 0x83, 0 });

        connect();

        backendConnectionClosed.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        verify(callerServerWebSocket, never()).close(anyShort());
    }

    @Test
    void should_record_the_tls_key_exchange_of_the_backend_websocket_connection() throws Exception {
        final SelfSignedCertificate cert = SelfSignedCertificate.create("localhost");
        final NetServer tlsBackend = vertx
            .getDelegate()
            .createNetServer(new NetServerOptions().setSsl(true).setKeyCertOptions(cert.keyCertOptions()))
            .connectHandler(this::answerHandshakeLikeRfc7692Server);
        tlsBackend.listen(0).toCompletionStage().toCompletableFuture().get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        try {
            configuration.setTarget("https://localhost:" + tlsBackend.actualPort() + "/ws");
            sharedConfiguration.getSslOptions().setTrustAll(true);
            sharedConfiguration.getSslOptions().setHostnameVerifier(false);
            when(ctx.getInternalAttribute(TlsCapturePolicy.CONTEXT_ATTRIBUTE)).thenReturn(TlsCapturePolicy.ENABLED_DEFAULT);

            connect();

            verify(metrics).putAdditionalKeywordMetric(eq("keyword_tls_endpoint_protocol"), anyString());
            verify(metrics).putAdditionalKeywordMetric(eq("keyword_tls_endpoint_cipher"), anyString());
            verify(metrics).putAdditionalKeywordMetric(eq("keyword_tls_endpoint_pqc-readiness"), anyString());
            verify(metrics).putAdditionalKeywordMetric(eq("keyword_tls_endpoint_group"), anyString());
            verify(metrics).putAdditionalKeywordMetric(eq("keyword_tls_endpoint_cert-key-alg"), anyString());
            verify(metrics).putAdditionalKeywordMetric(eq("keyword_tls_endpoint_host"), eq("localhost:" + tlsBackend.actualPort()));
        } finally {
            tlsBackend.close();
            cert.delete();
        }
    }

    @Test
    void should_respect_tls_capture_policy_on_backend_websocket_connection() throws Exception {
        final SelfSignedCertificate cert = SelfSignedCertificate.create("localhost");
        final NetServer tlsBackend = vertx
            .getDelegate()
            .createNetServer(new NetServerOptions().setSsl(true).setKeyCertOptions(cert.keyCertOptions()))
            .connectHandler(this::answerHandshakeLikeRfc7692Server);
        tlsBackend.listen(0).toCompletionStage().toCompletableFuture().get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        try {
            configuration.setTarget("https://localhost:" + tlsBackend.actualPort() + "/ws");
            sharedConfiguration.getSslOptions().setTrustAll(true);
            sharedConfiguration.getSslOptions().setHostnameVerifier(false);
            when(ctx.getInternalAttribute(TlsCapturePolicy.CONTEXT_ATTRIBUTE)).thenReturn(new TlsCapturePolicy(true, true, false, null));

            connect();

            verify(metrics).putAdditionalKeywordMetric(eq("keyword_tls_endpoint_protocol"), anyString());
            verify(metrics, never()).putAdditionalKeywordMetric(eq("keyword_tls_endpoint_cert-key-alg"), anyString());
        } finally {
            tlsBackend.close();
            cert.delete();
        }
    }

    @Test
    void should_record_no_tls_metric_for_a_plain_ws_backend() {
        connect();

        verify(metrics, never()).putAdditionalKeywordMetric(eq("keyword_tls_endpoint_protocol"), anyString());
    }

    @Test
    void should_fail_closed_when_tls_capture_policy_is_missing_on_backend_websocket_connection() throws Exception {
        final SelfSignedCertificate cert = SelfSignedCertificate.create("localhost");
        final NetServer tlsBackend = vertx
            .getDelegate()
            .createNetServer(new NetServerOptions().setSsl(true).setKeyCertOptions(cert.keyCertOptions()))
            .connectHandler(this::answerHandshakeLikeRfc7692Server);
        tlsBackend.listen(0).toCompletionStage().toCompletableFuture().get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        try {
            configuration.setTarget("https://localhost:" + tlsBackend.actualPort() + "/ws");
            sharedConfiguration.getSslOptions().setTrustAll(true);
            sharedConfiguration.getSslOptions().setHostnameVerifier(false);

            connect();

            verify(metrics, never()).putAdditionalKeywordMetric(eq("keyword_tls_endpoint_protocol"), anyString());
            verify(metrics, never()).putAdditionalKeywordMetric(eq("keyword_tls_endpoint_cert-key-alg"), anyString());
        } finally {
            tlsBackend.close();
            cert.delete();
        }
    }

    @Test
    void should_continue_upgrading_websocket_when_endpoint_tls_telemetry_throws() throws Exception {
        final SelfSignedCertificate cert = SelfSignedCertificate.create("localhost");
        final NetServer tlsBackend = vertx
            .getDelegate()
            .createNetServer(new NetServerOptions().setSsl(true).setKeyCertOptions(cert.keyCertOptions()))
            .connectHandler(this::answerHandshakeLikeRfc7692Server);
        tlsBackend.listen(0).toCompletionStage().toCompletableFuture().get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        try {
            configuration.setTarget("https://localhost:" + tlsBackend.actualPort() + "/ws");
            sharedConfiguration.getSslOptions().setTrustAll(true);
            sharedConfiguration.getSslOptions().setHostnameVerifier(false);
            when(ctx.getInternalAttribute(TlsCapturePolicy.CONTEXT_ATTRIBUTE)).thenReturn(TlsCapturePolicy.ENABLED_DEFAULT);
            doThrow(new RuntimeException("telemetry failure")).when(metrics).putAdditionalKeywordMetric(anyString(), anyString());

            connect();

            verify(ctx, never()).interruptWith(any(ExecutionFailure.class));
            verify(callerWebSocket).upgrade();
        } finally {
            tlsBackend.close();
            cert.delete();
        }
    }

    private void connect() {
        new WebSocketConnector(configuration, sharedConfiguration, new HttpClientFactory(), new WebSocketClientFactory())
            .connect(ctx)
            .test()
            .awaitDone(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .assertComplete();
    }

    /**
     * Accepts the first permessage-deflate offer and answers with the parameter set an RFC 7692 server commonly returns:
     * both no-context-takeover flags, its own window size, and a client window size only when the offer allowed one.
     */
    private void answerHandshakeLikeRfc7692Server(io.vertx.core.net.NetSocket socket) {
        final Buffer received = Buffer.buffer();
        final AtomicBoolean answered = new AtomicBoolean();
        socket.closeHandler(v -> backendConnectionClosed.complete(null));
        socket.handler(chunk -> {
            if (answered.get()) {
                return;
            }
            received.appendBuffer(chunk);
            final String head = received.toString(StandardCharsets.ISO_8859_1);
            if (!head.contains("\r\n\r\n")) {
                return;
            }
            answered.set(true);
            final String key = header(head, "Sec-WebSocket-Key");
            final String offer = header(head, "Sec-WebSocket-Extensions");
            backendReceivedExtensions.complete(offer);
            backendReceivedProtocol.complete(header(head, "Sec-WebSocket-Protocol"));
            backendHandshakes.add(
                Map.of("Sec-WebSocket-Extensions", offer, "Sec-WebSocket-Protocol", header(head, "Sec-WebSocket-Protocol"))
            );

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
            socket.write(handshake.append("\r\n").toString());
            if (backendBytesAfterHandshake != null) {
                socket.write(backendBytesAfterHandshake);
            }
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
