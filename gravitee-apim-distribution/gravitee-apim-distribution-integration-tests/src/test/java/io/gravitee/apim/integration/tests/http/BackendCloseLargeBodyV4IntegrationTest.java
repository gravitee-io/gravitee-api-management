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
import static org.assertj.core.api.Assertions.catchThrowable;

import io.gravitee.apim.gateway.tests.sdk.AbstractGatewayTest;
import io.gravitee.apim.gateway.tests.sdk.annotations.DeployApi;
import io.gravitee.apim.gateway.tests.sdk.annotations.GatewayTest;
import io.gravitee.apim.gateway.tests.sdk.connector.EndpointBuilder;
import io.gravitee.apim.gateway.tests.sdk.connector.EntrypointBuilder;
import io.gravitee.common.http.MediaType;
import io.gravitee.definition.model.v4.Api;
import io.gravitee.gateway.api.http.HttpHeaderNames;
import io.gravitee.gateway.reactor.ReactableApi;
import io.gravitee.plugin.endpoint.EndpointConnectorPlugin;
import io.gravitee.plugin.endpoint.http.proxy.HttpProxyEndpointConnectorFactory;
import io.gravitee.plugin.entrypoint.EntrypointConnectorPlugin;
import io.gravitee.plugin.entrypoint.http.proxy.HttpProxyEntrypointConnectorFactory;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpMethod;
import io.vertx.rxjava3.core.http.HttpClient;
import io.vertx.rxjava3.core.http.HttpClientRequest;
import io.vertx.rxjava3.core.http.HttpClientResponse;
import io.vertx.rxjava3.core.http.HttpServer;
import io.vertx.rxjava3.core.http.HttpServerRequest;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@GatewayTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class BackendCloseLargeBodyV4IntegrationTest extends AbstractGatewayTest {

    private static final int BACKEND_BODY_SIZE = 9 * 1024 * 1024;
    private static final int ATTEMPTS = 5;
    private static final long ATTEMPT_TIMEOUT_SECONDS = 30;
    private static final byte[] BACKEND_BODY = patternedBody();
    private static final String KEEP_ALIVE_ON_PATH = "/keep-alive-on";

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
            backend.rxClose().blockingAwait(ATTEMPT_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        }
    }

    @Test
    @DeployApi("/apis/v4/http/connection/api-keep-alive-on.json")
    void should_deliver_every_response_when_the_backend_keeps_the_connection_open_with_keep_alive_on(HttpClient httpClient) {
        startBackend(this::respondInFull);

        assertCompleteBodyOnEveryAttempt(httpClient, KEEP_ALIVE_ON_PATH);
    }

    @Test
    @DeployApi("/apis/v4/http/connection/api-keep-alive-on.json")
    void should_fail_the_response_when_the_backend_closes_before_the_last_chunk_with_keep_alive_on(HttpClient httpClient) {
        startBackend(this::respondChunkedWithoutLastChunkThenClose);

        assertClientToldBodyIsIncomplete(catchThrowable(() -> getThroughGateway(httpClient, KEEP_ALIVE_ON_PATH)));
    }

    private void startBackend(Consumer<HttpServerRequest> handler) {
        backend = vertx.createHttpServer().requestHandler(handler::accept).rxListen(backendPort).blockingGet();
    }

    private void respondInFull(HttpServerRequest serverRequest) {
        serverRequest
            .response()
            .putHeader(HttpHeaderNames.CONTENT_TYPE, MediaType.APPLICATION_OCTET_STREAM)
            .putHeader(HttpHeaderNames.CONTENT_LENGTH, String.valueOf(BACKEND_BODY.length))
            .end(Buffer.buffer(BACKEND_BODY))
            .onErrorComplete()
            .subscribe();
    }

    private void respondChunkedWithoutLastChunkThenClose(HttpServerRequest serverRequest) {
        serverRequest
            .response()
            .setChunked(true)
            .putHeader(HttpHeaderNames.CONTENT_TYPE, MediaType.APPLICATION_OCTET_STREAM)
            .write(Buffer.buffer(BACKEND_BODY))
            .onErrorComplete()
            .subscribe(() -> serverRequest.connection().close().subscribe());
    }

    private void assertCompleteBodyOnEveryAttempt(HttpClient httpClient, String path) {
        for (int attempt = 1; attempt <= ATTEMPTS; attempt++) {
            final Buffer body = getThroughGateway(httpClient, path);

            assertThat(body.length()).as("body length on attempt %d", attempt).isEqualTo(BACKEND_BODY.length);
            assertThat(Arrays.mismatch(body.getBytes(), BACKEND_BODY)).as("first differing byte on attempt %d", attempt).isEqualTo(-1);
        }
    }

    private static void assertClientToldBodyIsIncomplete(Throwable failure) {
        assertThat(failure).as("client told the body is incomplete").isNotNull();
        assertThat(rootCauseOf(failure)).as("client left waiting for the rest of the body").isNotInstanceOf(TimeoutException.class);
    }

    private static Throwable rootCauseOf(Throwable failure) {
        Throwable root = failure;
        while (root.getCause() != null) {
            root = root.getCause();
        }
        return root;
    }

    private Buffer getThroughGateway(HttpClient httpClient, String path) {
        return httpClient
            .rxRequest(HttpMethod.GET, path)
            .flatMap(HttpClientRequest::rxSend)
            .doOnSuccess(response -> assertThat(response.statusCode()).isEqualTo(200))
            .flatMap(HttpClientResponse::rxBody)
            .timeout(ATTEMPT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .blockingGet();
    }

    private static byte[] patternedBody() {
        final byte[] body = new byte[BACKEND_BODY_SIZE];
        for (int i = 0; i < body.length; i++) {
            body[i] = (byte) (i % 251);
        }
        return body;
    }
}
