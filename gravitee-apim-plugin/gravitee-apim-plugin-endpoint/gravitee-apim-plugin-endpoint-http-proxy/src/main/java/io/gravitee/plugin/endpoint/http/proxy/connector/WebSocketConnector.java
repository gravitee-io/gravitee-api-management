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

import static io.gravitee.gateway.api.http.HttpHeaderNames.KEEP_ALIVE;
import static io.gravitee.gateway.api.http.HttpHeaderNames.PROXY_AUTHENTICATE;
import static io.gravitee.gateway.api.http.HttpHeaderNames.PROXY_AUTHORIZATION;
import static io.gravitee.gateway.api.http.HttpHeaderNames.PROXY_CONNECTION;
import static io.gravitee.gateway.api.http.HttpHeaderNames.TE;
import static io.gravitee.gateway.api.http.HttpHeaderNames.TRAILER;

import io.gravitee.apim.common.log.LoggableUri;
import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.gateway.reactive.api.ExecutionFailure;
import io.gravitee.gateway.reactive.api.context.http.HttpExecutionContext;
import io.gravitee.gateway.reactive.api.context.http.HttpRequest;
import io.gravitee.gateway.reactive.http.vertx.ws.VertxWebSocket;
import io.gravitee.node.api.opentelemetry.Span;
import io.gravitee.node.api.opentelemetry.http.ObservableHttpClientRequest;
import io.gravitee.plugin.endpoint.http.proxy.client.HttpClientFactory;
import io.gravitee.plugin.endpoint.http.proxy.client.WebSocketClientFactory;
import io.gravitee.plugin.endpoint.http.proxy.configuration.HttpProxyEndpointConnectorConfiguration;
import io.gravitee.plugin.endpoint.http.proxy.configuration.HttpProxyEndpointConnectorSharedConfiguration;
import io.netty.handler.codec.http.DefaultHttpHeaders;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.websocketx.CorruptedWebSocketFrameException;
import io.netty.handler.codec.http.websocketx.WebSocketClientHandshakeException;
import io.netty.handler.codec.http.websocketx.WebSocketCloseStatus;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.Single;
import io.vertx.core.http.RequestOptions;
import io.vertx.core.http.UpgradeRejectedException;
import io.vertx.core.http.WebSocketConnectOptions;
import io.vertx.rxjava3.core.http.ServerWebSocket;
import io.vertx.rxjava3.core.http.WebSocket;
import io.vertx.rxjava3.core.http.WebSocketClient;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import lombok.CustomLog;

/**
 * @author Guillaume LAMIRAND (guillaume.lamirand at graviteesource.com)
 * @author GraviteeSource Team
 */
@CustomLog
public class WebSocketConnector extends HttpConnector {

    static final Set<CharSequence> HOP_HEADERS = Set.of(KEEP_ALIVE, PROXY_AUTHORIZATION, PROXY_AUTHENTICATE, PROXY_CONNECTION, TE, TRAILER);
    private static final String HTTP_PROXY_WEBSOCKET_UPGRADE_FAILURE = "HTTP_PROXY_WEBSOCKET_UPGRADE_FAILURE";
    private static final String HTTP_PROXY_WEBSOCKET_FAILURE = "HTTP_PROXY_WEBSOCKET_FAILURE";
    private static final String HTTP_PROXY_WEBSOCKET_INVALID_URI = "HTTP_PROXY_WEBSOCKET_INVALID_URI";
    private static final String HTTP_PROXY_WEBSOCKET_INVALID_HEADERS = "HTTP_PROXY_WEBSOCKET_INVALID_HEADERS";
    // Fragment of the Netty client handshake error raised when the backend selects no sub protocol.
    private static final String NO_SUB_PROTOCOL_SELECTED_MESSAGE = "Actual: null";

    private static final String PLACEHOLDER_ORIGIN = "http://localhost:80";

    protected final HttpProxyEndpointConnectorConfiguration configuration;
    protected final HttpProxyEndpointConnectorSharedConfiguration sharedConfiguration;
    protected final WebSocketClientFactory webSocketClientFactory;

    public WebSocketConnector(
        final HttpProxyEndpointConnectorConfiguration configuration,
        final HttpProxyEndpointConnectorSharedConfiguration sharedConfiguration,
        final HttpClientFactory httpClientFactory,
        final WebSocketClientFactory webSocketClientFactory
    ) {
        super(configuration, sharedConfiguration, httpClientFactory);
        this.configuration = configuration;
        this.sharedConfiguration = sharedConfiguration;
        this.webSocketClientFactory = webSocketClientFactory;
    }

    @SuppressWarnings("ReactiveStreamsUnusedPublisher")
    // Use NOOP Subscriber on websocket close so return completable could be ignored
    @Override
    public Completable connect(final HttpExecutionContext ctx) {
        try {
            final HttpRequest request = ctx.request();
            final RequestOptions options = buildRequestOptions(ctx);

            final String endpointUri = buildWebSocketUri(options);
            ctx.metrics().setEndpoint(endpointUri);

            // Vert.x parses the target with java.net.URI only after taking a pooled connection
            // (Http1xClientConnection.toWebSocket) and never releases that connection when the parse fails:
            // reject an unparsable target before connecting.
            final URISyntaxException invalidUri = invalidWebSocketUri(options);
            if (invalidUri != null) {
                // reason and index only: the exception message repeats the raw query, which may carry a secret.
                ctx
                    .withLogger(log)
                    .debug(
                        "Rejecting WebSocket upgrade to {}: the request URI is not valid ({}, index {})",
                        LoggableUri.of(endpointUri),
                        invalidUri.getReason(),
                        invalidUri.getIndex()
                    );
                // The caller is not upgraded. VertxWebSocket.close(int) completes without writing a status until then,
                // so interruptWith is what returns the 400. The other error paths close first because they run after
                // the backend handshake has started.
                return ctx.interruptWith(
                    new ExecutionFailure(HttpStatusCode.BAD_REQUEST_400)
                        .key(HTTP_PROXY_WEBSOCKET_INVALID_URI)
                        .message("Invalid WebSocket request URI")
                );
            }

            if (!hasValidHeaders(options)) {
                ctx.withLogger(log).debug("Rejecting WebSocket upgrade to {}: a request header is not valid", LoggableUri.of(endpointUri));
                return ctx.interruptWith(
                    new ExecutionFailure(HttpStatusCode.BAD_REQUEST_400)
                        .key(HTTP_PROXY_WEBSOCKET_INVALID_HEADERS)
                        .message("Invalid WebSocket request headers")
                );
            }

            ObservableHttpClientRequest observableHttpClientRequest = new ObservableHttpClientRequest(options);
            Span httpRequestSpan = ctx.getTracer().startSpanFrom(observableHttpClientRequest);
            WebSocketConnectOptions webSocketConnectOptions = new WebSocketConnectOptions(options.toJson());
            // Extensions are negotiated independently on each leg: the gateway terminates both WebSockets and re-encodes
            // every frame. Relaying the caller's offer would make the backend answer with parameters the gateway client
            // never offered itself and rejects. The caller's own headers are left untouched for the caller-side handshake.
            webSocketConnectOptions.removeHeader(HttpHeaderNames.SEC_WEBSOCKET_EXTENSIONS);

            // Sub protocols requested by the caller are declared on the client so that a backend selecting one is accepted.
            // The client rejects a backend that selects none (allowed by RFC 6455): connectToBackend() retries without.
            final List<String> subProtocols = request.headers().contains(HttpHeaderNames.SEC_WEBSOCKET_PROTOCOL)
                ? parseSubProtocols(request)
                : List.of();
            if (!subProtocols.isEmpty()) {
                webSocketConnectOptions.setSubProtocols(subProtocols);
            }

            final BackendWebSocket backend = new BackendWebSocket();
            return connectToBackend(ctx, webSocketConnectOptions, backend)
                .flatMap(endpointWebSocket -> {
                    endpointWebSocket.pause();

                    endpointWebSocket
                        .headers()
                        .forEach((name, value) -> {
                            ctx.response().headers().add(name, value);
                        });

                    for (CharSequence header : hopHeaders()) {
                        ctx.response().headers().remove(header.toString());
                    }
                    // The backend's answer describes the gateway-to-backend leg only; the caller-side handshake adds its own.
                    ctx.response().headers().remove(HttpHeaderNames.SEC_WEBSOCKET_EXTENSIONS.toString());

                    return request
                        .webSocket()
                        .upgrade()
                        .doOnSuccess(requestWebSocket -> {
                            ServerWebSocket serverWebSocket = ((VertxWebSocket) requestWebSocket).getDelegate();
                            // Entrypoint to Endpoint
                            serverWebSocket.frameHandler(endpointWebSocket::writeFrame);
                            serverWebSocket.closeHandler(v ->
                                // Use NOOP Subscriber to completable could be ignored
                                endpointWebSocket.close()
                            );

                            // Endpoint to Entrypoint
                            endpointWebSocket.frameHandler(serverWebSocket::writeFrame);
                            endpointWebSocket.closeHandler(v ->
                                // Use NOOP Subscriber to completable could be ignored
                                serverWebSocket.close()
                            );
                            // A backend failure is followed by more errors (connection closed or reset) while the client
                            // is still closing, before isClosed() turns true: only the first one is reported.
                            final AtomicBoolean backendFailureReported = new AtomicBoolean();
                            endpointWebSocket.exceptionHandler(throwable -> {
                                if (serverWebSocket.isClosed() || !backendFailureReported.compareAndSet(false, true)) {
                                    return;
                                }
                                final WebSocketCloseStatus closeStatus = clientCloseStatus(throwable);
                                ctx
                                    .withLogger(log)
                                    .warn(
                                        "WebSocket to backend {} failed ({}), closing the client WebSocket with status {}",
                                        LoggableUri.of(endpointUri),
                                        throwable.toString(),
                                        closeStatus.code()
                                    );
                                ctx.withLogger(log).debug("WebSocket to backend {} failure", LoggableUri.of(endpointUri), throwable);
                                serverWebSocket.close((short) closeStatus.code());
                            });
                            endpointWebSocket.resume();
                            backend.handOver();
                        });
                })
                .doOnError(throwable -> backend.release())
                .doOnDispose(backend::release)
                .ignoreElement()
                .onErrorResumeNext(throwable -> {
                    if (throwable instanceof UpgradeRejectedException) {
                        UpgradeRejectedException rejectedException = (UpgradeRejectedException) throwable;
                        return request
                            .webSocket()
                            .close(rejectedException.getStatus())
                            .andThen(
                                ctx.interruptWith(
                                    new ExecutionFailure(rejectedException.getStatus())
                                        .key(HTTP_PROXY_WEBSOCKET_UPGRADE_FAILURE)
                                        .cause(throwable.getCause())
                                        .message(rejectedException.getMessage())
                                )
                            );
                    }
                    return request
                        .webSocket()
                        .close(HttpStatusCode.INTERNAL_SERVER_ERROR_500)
                        .andThen(
                            ctx.interruptWith(
                                new ExecutionFailure(HttpStatusCode.INTERNAL_SERVER_ERROR_500)
                                    .key(HTTP_PROXY_WEBSOCKET_FAILURE)
                                    .cause(throwable)
                                    .message("Endpoint Websocket connection in error")
                            )
                        );
                })
                .doFinally(() -> ctx.getTracer().end(httpRequestSpan));
        } catch (Exception e) {
            return Completable.error(e);
        }
    }

    /**
     * Checks the request target on its own, then behind a scheme and an authority: the handshake uses both forms.
     * The authority is a placeholder, so the outcome depends on the request target only, never on the configured host.
     */
    private URISyntaxException invalidWebSocketUri(RequestOptions options) {
        try {
            new URI(options.getURI());
            new URI(PLACEHOLDER_ORIGIN + options.getURI());
            return null;
        } catch (URISyntaxException e) {
            return e;
        }
    }

    /** Applies the checks that the handshake makes on the name and value of each forwarded header. */
    private boolean hasValidHeaders(RequestOptions options) {
        final DefaultHttpHeaders handshakeHeaders = new DefaultHttpHeaders();
        try {
            options
                .getHeaders()
                .forEach((name, value) -> {
                    // The caller's extensions are not forwarded.
                    if (!HttpHeaderNames.SEC_WEBSOCKET_EXTENSIONS.contentEqualsIgnoreCase(name)) {
                        handshakeHeaders.add(name, value);
                    }
                });
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private Single<WebSocket> connectToBackend(
        final HttpExecutionContext ctx,
        final WebSocketConnectOptions webSocketConnectOptions,
        final BackendWebSocket backend
    ) {
        final WebSocketClient client = webSocketClientFactory.getOrBuildWebSocketClient(ctx, configuration, sharedConfiguration);
        return openWebSocket(client, webSocketConnectOptions, backend).onErrorResumeNext(throwable -> {
            final boolean subProtocolsDeclared =
                webSocketConnectOptions.getSubProtocols() != null && !webSocketConnectOptions.getSubProtocols().isEmpty();
            if (subProtocolsDeclared && isNoSubProtocolSelected(throwable)) {
                // Same options minus the declared sub protocols: the caller's header is still relayed as a plain header
                // and the extension offer stays stripped.
                ctx.withLogger(log).debug("Backend selected no sub protocol, retrying the WebSocket handshake without declaring them");
                final WebSocketConnectOptions withoutSubProtocols = new WebSocketConnectOptions(webSocketConnectOptions);
                withoutSubProtocols.setSubProtocols(null);
                return openWebSocket(client, withoutSubProtocols, backend);
            }
            return Single.error(throwable);
        });
    }

    /**
     * The cached connection outlives a cancelled subscription, so {@code backend} always receives the WebSocket.
     */
    private static Single<WebSocket> openWebSocket(WebSocketClient client, WebSocketConnectOptions options, BackendWebSocket backend) {
        return client.rxConnect(options).doOnSuccess(backend::opened).cache();
    }

    private static WebSocketCloseStatus clientCloseStatus(Throwable throwable) {
        if (
            throwable instanceof CorruptedWebSocketFrameException corrupted &&
            corrupted.closeStatus().code() == WebSocketCloseStatus.MESSAGE_TOO_BIG.code()
        ) {
            return WebSocketCloseStatus.MESSAGE_TOO_BIG;
        }
        return WebSocketCloseStatus.INTERNAL_SERVER_ERROR;
    }

    private static boolean isNoSubProtocolSelected(Throwable throwable) {
        for (Throwable t = throwable; t != null; t = t.getCause()) {
            if (
                t instanceof WebSocketClientHandshakeException && String.valueOf(t.getMessage()).contains(NO_SUB_PROTOCOL_SELECTED_MESSAGE)
            ) {
                return true;
            }
        }
        return false;
    }

    protected Set<CharSequence> hopHeaders() {
        return HOP_HEADERS;
    }

    private String buildWebSocketUri(RequestOptions options) {
        String protocol = options.isSsl() ? "wss" : "ws";
        return protocol + "://" + defaultHost + ":" + defaultPort + options.getURI();
    }

    private List<String> parseSubProtocols(HttpRequest request) {
        return request
            .headers()
            .getAll(HttpHeaderNames.SEC_WEBSOCKET_PROTOCOL)
            .stream()
            .flatMap(header -> Arrays.stream(header.split(",")))
            .map(String::trim)
            .filter(s -> !s.isEmpty())
            .collect(Collectors.toList());
    }

    /**
     * Holds the backend WebSocket until it is wired to the caller's one: from then on, each side closes the other.
     */
    private static final class BackendWebSocket {

        private WebSocket webSocket;
        private boolean handedOver;
        private boolean released;

        synchronized void opened(WebSocket opened) {
            webSocket = opened;
            if (released) {
                webSocket.close();
            }
        }

        synchronized void handOver() {
            handedOver = true;
        }

        synchronized void release() {
            if (handedOver) {
                return;
            }
            released = true;
            if (webSocket != null) {
                webSocket.close();
            }
        }
    }
}
