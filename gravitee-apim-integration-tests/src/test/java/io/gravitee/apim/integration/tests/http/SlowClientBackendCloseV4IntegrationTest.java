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
package io.gravitee.apim.integration.tests.http;

import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.apim.gateway.tests.sdk.AbstractGatewayTest;
import io.gravitee.apim.gateway.tests.sdk.annotations.DeployApi;
import io.gravitee.apim.gateway.tests.sdk.annotations.GatewayTest;
import io.gravitee.apim.gateway.tests.sdk.connector.EndpointBuilder;
import io.gravitee.apim.gateway.tests.sdk.connector.EntrypointBuilder;
import io.gravitee.apim.gateway.tests.sdk.parameters.GatewayDynamicConfig;
import io.gravitee.common.http.MediaType;
import io.gravitee.definition.model.v4.Api;
import io.gravitee.gateway.api.http.HttpHeaderNames;
import io.gravitee.gateway.reactor.ReactableApi;
import io.gravitee.plugin.endpoint.EndpointConnectorPlugin;
import io.gravitee.plugin.endpoint.http.proxy.HttpProxyEndpointConnectorFactory;
import io.gravitee.plugin.entrypoint.EntrypointConnectorPlugin;
import io.gravitee.plugin.entrypoint.http.proxy.HttpProxyEntrypointConnectorFactory;
import io.vertx.core.buffer.Buffer;
import io.vertx.rxjava3.core.http.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@GatewayTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class SlowClientBackendCloseV4IntegrationTest extends AbstractGatewayTest {

    private static final int BODY_SIZE = 1_165_335;
    private static final int REQUESTS = 40;
    private static final int PARALLEL_CLIENTS = 8;
    private static final int SLICE_BYTES = 30 * 1024;
    private static final long SLICE_PAUSE_MS = 100;
    private static final int READ_TIMEOUT_MS = 8_000;
    // A small receive buffer makes the gateway's writes to the client block, which pauses its reader on the backend
    // connection: the backend closing while the reader is paused is what used to cut the body short.
    private static final int CLIENT_RECEIVE_BUFFER_BYTES = 8 * 1024;
    private static final long SHUTDOWN_TIMEOUT_SECONDS = 30;
    private static final byte[] BODY = patternedBody();

    private int backendPort;
    private HttpServer backend;

    @Override
    public void configureApi(ReactableApi<?> api, Class<?> definitionClass) {
        if (api.getDefinition() instanceof Api definition) {
            backendPort = getAvailablePort();
            updateEndpointsPort(definition, backendPort);
        }
    }

    @Override
    public void configureEntrypoints(Map<String, EntrypointConnectorPlugin<?, ?>> entrypoints) {
        entrypoints.putIfAbsent("http-proxy", EntrypointBuilder.build("http-proxy", HttpProxyEntrypointConnectorFactory.class));
    }

    @Override
    public void configureEndpoints(Map<String, EndpointConnectorPlugin<?, ?>> endpoints) {
        endpoints.putIfAbsent("http-proxy", EndpointBuilder.build("http-proxy", HttpProxyEndpointConnectorFactory.class));
    }

    @AfterEach
    void stopBackend() {
        if (backend != null) {
            backend.rxClose().blockingAwait(SHUTDOWN_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        }
    }

    @Test
    @DeployApi("/apis/v4/http/connection/api-keep-alive-off.json")
    void should_deliver_the_complete_response_to_slow_clients_when_the_backend_closes_after_writing_with_keep_alive_off(
        GatewayDynamicConfig.HttpConfig gateway
    ) throws Exception {
        startBackendClosingAfterWrite();

        final List<String> truncatedResponses = requestSlowlyInParallel(gateway.httpPort());

        assertThat(truncatedResponses).as("responses shorter than the %d bytes announced", BODY_SIZE).isEmpty();
    }

    private void startBackendClosingAfterWrite() {
        backend = vertx
            .createHttpServer()
            .requestHandler(serverRequest ->
                serverRequest
                    .response()
                    .putHeader(HttpHeaderNames.CONTENT_TYPE, MediaType.APPLICATION_OCTET_STREAM)
                    .putHeader(HttpHeaderNames.CONTENT_LENGTH, String.valueOf(BODY.length))
                    .end(Buffer.buffer(BODY))
                    .onErrorComplete()
                    .subscribe(() -> serverRequest.connection().close().subscribe())
            )
            .rxListen(backendPort)
            .blockingGet();
    }

    private List<String> requestSlowlyInParallel(int gatewayPort) throws Exception {
        final List<String> truncatedResponses = Collections.synchronizedList(new ArrayList<>());
        final ExecutorService clients = Executors.newFixedThreadPool(PARALLEL_CLIENTS);
        try {
            final List<Future<?>> requests = new ArrayList<>();
            for (int request = 1; request <= REQUESTS; request++) {
                final int number = request;
                requests.add(
                    clients.submit(() -> {
                        final int received = readBodySlowly(gatewayPort);
                        if (received != BODY_SIZE) {
                            truncatedResponses.add("request " + number + ": " + received + " bytes");
                        }
                        return null;
                    })
                );
            }
            for (Future<?> request : requests) {
                request.get();
            }
        } finally {
            clients.shutdownNow();
        }
        return truncatedResponses;
    }

    private static int readBodySlowly(int gatewayPort) throws Exception {
        try (Socket client = new Socket()) {
            client.setReceiveBufferSize(CLIENT_RECEIVE_BUFFER_BYTES);
            client.connect(new InetSocketAddress("localhost", gatewayPort));
            client.setSoTimeout(READ_TIMEOUT_MS);
            client.getOutputStream().write("GET /keep-alive-off HTTP/1.1\r\nHost: localhost\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
            client.getOutputStream().flush();
            return countBodyBytes(client.getInputStream());
        }
    }

    private static int countBodyBytes(InputStream in) throws Exception {
        final ByteArrayOutputStream head = new ByteArrayOutputStream();
        final byte[] slice = new byte[SLICE_BYTES];
        int bodyBytes = 0;
        boolean headRead = false;
        try {
            int read;
            while (bodyBytes < BODY_SIZE && (read = in.read(slice)) != -1) {
                if (headRead) {
                    bodyBytes += read;
                } else {
                    head.write(slice, 0, read);
                    final String received = head.toString(StandardCharsets.ISO_8859_1);
                    final int headEnd = received.indexOf("\r\n\r\n");
                    if (headEnd >= 0) {
                        headRead = true;
                        bodyBytes = received.length() - (headEnd + 4);
                    }
                }
                Thread.sleep(SLICE_PAUSE_MS);
            }
        } catch (SocketTimeoutException e) {
            return bodyBytes;
        }
        return bodyBytes;
    }

    private static byte[] patternedBody() {
        final byte[] body = new byte[BODY_SIZE];
        for (int i = 0; i < body.length; i++) {
            body[i] = (byte) (i % 251);
        }
        return body;
    }
}
