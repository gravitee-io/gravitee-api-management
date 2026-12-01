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
package io.gravitee.apim.gateway.integration.tests.http;

import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.apim.gateway.integration.tests.fake.BufferResponseBodyPolicy;
import io.gravitee.apim.gateway.tests.sdk.AbstractGatewayTest;
import io.gravitee.apim.gateway.tests.sdk.annotations.DeployApi;
import io.gravitee.apim.gateway.tests.sdk.annotations.GatewayTest;
import io.gravitee.apim.gateway.tests.sdk.connector.EndpointBuilder;
import io.gravitee.apim.gateway.tests.sdk.connector.EntrypointBuilder;
import io.gravitee.apim.gateway.tests.sdk.parameters.GatewayDynamicConfig;
import io.gravitee.apim.gateway.tests.sdk.policy.PolicyBuilder;
import io.gravitee.definition.model.v4.Api;
import io.gravitee.gateway.reactor.ReactableApi;
import io.gravitee.plugin.endpoint.EndpointConnectorPlugin;
import io.gravitee.plugin.endpoint.http.proxy.HttpProxyEndpointConnectorFactory;
import io.gravitee.plugin.entrypoint.EntrypointConnectorPlugin;
import io.gravitee.plugin.entrypoint.http.proxy.HttpProxyEntrypointConnectorFactory;
import io.gravitee.plugin.policy.PolicyPlugin;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * End-to-end coverage of a backend that commits a response head and then stops before the body it announced is
 * complete. The client must see its connection closed, so it knows the body is incomplete, instead of waiting for
 * bytes that will never come or reading a truncated body framed as complete.
 *
 * The backend is a raw socket opened by the test: an HTTP server library would not let a response end short of its
 * own framing. The client is a raw socket too, so the test observes the connection itself rather than what an HTTP
 * client library makes of it.
 */
@GatewayTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class TruncatedUpstreamResponseV4IntegrationTest extends AbstractGatewayTest {

    private static final String BODY_CHUNK = "a".repeat(100);
    private static final String SHORT_CONTENT_LENGTH_HEAD = "HTTP/1.1 200 OK\r\nContent-Length: 1000\r\n\r\n";
    private static final int CLIENT_READ_TIMEOUT_MS = 10_000;
    private static final int BACKEND_DONE_TIMEOUT_MS = 10_000;

    private int backendPort;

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
    public void configurePolicies(Map<String, PolicyPlugin> policies) {
        policies.put(
            BufferResponseBodyPolicy.POLICY_ID,
            PolicyBuilder.build(BufferResponseBodyPolicy.POLICY_ID, BufferResponseBodyPolicy.class)
        );
    }

    @Override
    public void configureEndpoints(Map<String, EndpointConnectorPlugin<?, ?>> endpoints) {
        endpoints.putIfAbsent("http-proxy", EndpointBuilder.build("http-proxy", HttpProxyEndpointConnectorFactory.class));
    }

    @Test
    @DeployApi("/apis/v4/http/api.json")
    void should_close_client_connection_when_backend_closes_before_announced_content_length(GatewayDynamicConfig.HttpConfig gateway)
        throws Exception {
        final ClientResponse response = callThroughGateway(gateway, SHORT_CONTENT_LENGTH_HEAD + BODY_CHUNK, false);

        assertClientToldBodyIsIncomplete(response);
    }

    @Test
    @DeployApi("/apis/v4/http/api.json")
    void should_close_client_connection_when_backend_closes_before_last_chunk(GatewayDynamicConfig.HttpConfig gateway) throws Exception {
        final ClientResponse response = callThroughGateway(
            gateway,
            "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n" +
                Integer.toHexString(BODY_CHUNK.length()) +
                "\r\n" +
                BODY_CHUNK +
                "\r\n",
            false
        );

        assertClientToldBodyIsIncomplete(response);
    }

    @Test
    @DeployApi("/apis/v4/http/api.json")
    void should_close_client_connection_when_backend_resets_before_announced_content_length(GatewayDynamicConfig.HttpConfig gateway)
        throws Exception {
        final ClientResponse response = callThroughGateway(gateway, SHORT_CONTENT_LENGTH_HEAD + BODY_CHUNK, true);

        assertClientToldBodyIsIncomplete(response);
    }

    @Test
    @DeployApi("/apis/v4/http/api-buffer-response-body.json")
    void should_close_client_connection_without_response_when_response_policy_buffers_a_truncated_body(
        GatewayDynamicConfig.HttpConfig gateway
    ) throws Exception {
        final ClientResponse response = callThroughGateway(gateway, SHORT_CONTENT_LENGTH_HEAD + BODY_CHUNK, false);

        assertThat(response.timedOut()).as("client left waiting for a response").isFalse();
        assertThat(response.head()).as("truncated body sent as a response").isEmpty();
        assertThat(response.connectionClosed()).isTrue();
    }

    private static void assertClientToldBodyIsIncomplete(ClientResponse response) {
        assertThat(response.head()).startsWith("HTTP/1.1 200");
        assertThat(response.timedOut()).as("client left waiting for the rest of the body").isFalse();
        assertThat(response.bodyComplete()).as("truncated body framed as complete").isFalse();
        assertThat(response.connectionClosed()).isTrue();
    }

    private ClientResponse callThroughGateway(GatewayDynamicConfig.HttpConfig gateway, String backendResponse, boolean resetAfterWrite)
        throws Exception {
        try (ServerSocket backend = new ServerSocket(backendPort)) {
            final CompletableFuture<Void> backendDone = CompletableFuture.runAsync(() ->
                serveOnce(backend, backendResponse, resetAfterWrite)
            );
            try (Socket client = new Socket("localhost", gateway.httpPort())) {
                client.setSoTimeout(CLIENT_READ_TIMEOUT_MS);
                client.getOutputStream().write("GET /test HTTP/1.1\r\nHost: localhost\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                client.getOutputStream().flush();
                final ClientResponse response = readResponse(client.getInputStream());
                backendDone.get(BACKEND_DONE_TIMEOUT_MS, TimeUnit.MILLISECONDS);
                return response;
            }
        }
    }

    private static void serveOnce(ServerSocket backend, String response, boolean resetAfterWrite) {
        try (Socket connection = backend.accept()) {
            readRequestHead(connection.getInputStream());
            final OutputStream out = connection.getOutputStream();
            out.write(response.getBytes(StandardCharsets.US_ASCII));
            out.flush();
            if (resetAfterWrite) {
                // Linger 0 turns the close into a TCP RST instead of a FIN.
                connection.setSoLinger(true, 0);
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void readRequestHead(InputStream in) throws IOException {
        final StringBuilder head = new StringBuilder();
        int b;
        while ((b = in.read()) != -1) {
            head.append((char) b);
            if (head.indexOf("\r\n\r\n", head.length() - 4) >= 0) {
                return;
            }
        }
    }

    /**
     * Reads one response the way an HTTP client frames it: by Content-Length or by chunks. Stops as soon as the body is
     * complete, the connection is closed or the read times out.
     */
    private static ClientResponse readResponse(InputStream in) throws IOException {
        final ByteArrayOutputStream received = new ByteArrayOutputStream();
        boolean closed = false;
        boolean timedOut = false;
        final byte[] buffer = new byte[1024];
        try {
            while (!isComplete(received.toString(StandardCharsets.US_ASCII))) {
                final int read = in.read(buffer);
                if (read == -1) {
                    closed = true;
                    break;
                }
                received.write(buffer, 0, read);
            }
        } catch (SocketTimeoutException e) {
            timedOut = true;
        } catch (IOException e) {
            // A reset of the client connection is a close too.
            closed = true;
        }
        final String raw = received.toString(StandardCharsets.US_ASCII);
        final int headEnd = raw.indexOf("\r\n\r\n");
        final String head = headEnd < 0 ? raw : raw.substring(0, headEnd);
        final String body = headEnd < 0 ? "" : raw.substring(headEnd + 4);
        return new ClientResponse(head, body, isComplete(raw), closed, timedOut);
    }

    private static boolean isComplete(String raw) {
        final int headEnd = raw.indexOf("\r\n\r\n");
        if (headEnd < 0) {
            return false;
        }
        final String head = raw.substring(0, headEnd).toLowerCase(Locale.ROOT);
        final String body = raw.substring(headEnd + 4);
        if (head.contains("transfer-encoding: chunked")) {
            return body.endsWith("0\r\n\r\n");
        }
        for (String line : head.split("\r\n")) {
            if (line.startsWith("content-length:")) {
                return body.length() >= Integer.parseInt(line.substring("content-length:".length()).trim());
            }
        }
        return false;
    }

    private record ClientResponse(String head, String body, boolean bodyComplete, boolean connectionClosed, boolean timedOut) {}
}
