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
package io.gravitee.apim.gateway.integration.tests.websocket.v4;

import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.apim.gateway.tests.sdk.annotations.DeployApi;
import io.gravitee.apim.gateway.tests.sdk.annotations.GatewayTest;
import io.gravitee.apim.gateway.tests.sdk.parameters.GatewayDynamicConfig;
import io.gravitee.definition.model.v4.Api;
import io.gravitee.gateway.reactor.ReactableApi;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.net.NetClient;
import io.vertx.core.net.NetClientOptions;
import io.vertx.junit5.VertxTestContext;
import io.vertx.rxjava3.core.Vertx;
import io.vertx.rxjava3.core.http.WebSocketClient;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/**
 * A raw socket is required: the Vert.x WebSocket client fails on the same {@code java.net.URI} parse as the gateway's
 * backend client, so it cannot be the one sending the illegal query (APIM-17021).
 */
@GatewayTest
public class WebsocketIllegalQueryTest extends AbstractWebsocketV4GatewayTest {

    private static final int TIMEOUT_SECONDS = 10;
    private static final String ILLEGAL_UPGRADE =
        "GET /test?api-version=< HTTP/1.1\r\n" +
        "Host: localhost\r\n" +
        "Upgrade: websocket\r\n" +
        "Connection: Upgrade\r\n" +
        "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n" +
        "Sec-WebSocket-Version: 13\r\n" +
        "\r\n";

    @Override
    public void configureApi(ReactableApi<?> api, Class<?> definitionClass) {
        super.configureApi(api, definitionClass);
        if (isV4Api(definitionClass)) {
            // One slot: without the fix, a single malformed upgrade holds it and the valid upgrade never completes.
            updateEndpoints((Api) api.getDefinition(), endpoint ->
                endpoint.setSharedConfigurationOverride(
                    "{\"http\":{\"connectTimeout\":3000,\"readTimeout\":60000,\"maxConcurrentConnections\":1}}"
                )
            );
        }
    }

    @Test
    @DeployApi({ "/apis/v4/http/api.json" })
    public void websocket_illegal_query_is_rejected_and_a_later_upgrade_succeeds(
        VertxTestContext testContext,
        WebSocketClient webSocketClient,
        Vertx vertx,
        GatewayDynamicConfig.Config gatewayConfig
    ) throws Throwable {
        for (int attempt = 0; attempt < 3; attempt++) {
            assertThat(sendUpgrade(vertx, gatewayConfig.httpPort())).startsWith("HTTP/1.1 400");
        }

        webSocketClient
            .connect("/test")
            .doOnSuccess(webSocket -> webSocket.close().subscribe())
            .doOnError(testContext::failNow)
            .test()
            .awaitDone(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .assertComplete();
        testContext.completeNow();
    }

    private static String sendUpgrade(Vertx vertx, int port) throws Exception {
        final CompletableFuture<String> response = new CompletableFuture<>();
        final NetClient client = vertx.getDelegate().createNetClient(new NetClientOptions());
        client
            .connect(port, "localhost")
            .onComplete(connection -> {
                if (connection.failed()) {
                    response.completeExceptionally(connection.cause());
                    return;
                }
                final Buffer received = Buffer.buffer();
                connection
                    .result()
                    .handler(chunk -> {
                        received.appendBuffer(chunk);
                        if (received.toString().contains("\r\n\r\n")) {
                            response.complete(received.toString());
                            connection.result().close();
                        }
                    })
                    .exceptionHandler(response::completeExceptionally)
                    .write(ILLEGAL_UPGRADE);
            });
        try {
            return response.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } finally {
            client.close();
        }
    }
}
