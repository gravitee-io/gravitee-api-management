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

import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.ok;
import static io.gravitee.apim.gateway.integration.tests.fake.FailingResponseBodyPolicy.BEFORE_HEAD;
import static io.gravitee.apim.gateway.integration.tests.fake.FailingResponseBodyPolicy.FAIL_HEADER;
import static io.gravitee.apim.gateway.integration.tests.fake.FailingResponseBodyPolicy.MID_BODY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.gravitee.apim.gateway.integration.tests.fake.FailingResponseBodyPolicy;
import io.gravitee.apim.gateway.tests.sdk.AbstractGatewayTest;
import io.gravitee.apim.gateway.tests.sdk.annotations.DeployApi;
import io.gravitee.apim.gateway.tests.sdk.annotations.GatewayTest;
import io.gravitee.apim.gateway.tests.sdk.connector.EndpointBuilder;
import io.gravitee.apim.gateway.tests.sdk.connector.EntrypointBuilder;
import io.gravitee.apim.gateway.tests.sdk.parameters.GatewayDynamicConfig;
import io.gravitee.apim.gateway.tests.sdk.policy.PolicyBuilder;
import io.gravitee.plugin.endpoint.EndpointConnectorPlugin;
import io.gravitee.plugin.endpoint.http.proxy.HttpProxyEndpointConnectorFactory;
import io.gravitee.plugin.entrypoint.EntrypointConnectorPlugin;
import io.gravitee.plugin.entrypoint.http.proxy.HttpProxyEntrypointConnectorFactory;
import io.gravitee.plugin.policy.PolicyPlugin;
import io.vertx.core.http.HttpClientOptions;
import io.vertx.core.http.HttpConnection;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.HttpVersion;
import io.vertx.core.http.PoolOptions;
import io.vertx.core.http.StreamResetException;
import io.vertx.rxjava3.core.http.HttpClient;
import io.vertx.rxjava3.core.http.HttpClientRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ParameterContext;

/**
 * End-to-end coverage, over HTTP/2 (cleartext, prior knowledge), of a response body that fails while the gateway sends
 * it: once the head is sent, only the stream is reset and the client connection keeps serving other requests; before
 * that, the client gets an error response.
 */
@GatewayTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@DeployApi("/apis/v4/http/api-failing-response-body.json")
class ResponseBodyFailureHttp2V4IntegrationTest extends AbstractGatewayTest {

    @Override
    public void configureEntrypoints(Map<String, EntrypointConnectorPlugin<?, ?>> entrypoints) {
        entrypoints.putIfAbsent("http-proxy", EntrypointBuilder.build("http-proxy", HttpProxyEntrypointConnectorFactory.class));
    }

    @Override
    public void configureEndpoints(Map<String, EndpointConnectorPlugin<?, ?>> endpoints) {
        endpoints.putIfAbsent("http-proxy", EndpointBuilder.build("http-proxy", HttpProxyEndpointConnectorFactory.class));
    }

    @Override
    public void configurePolicies(Map<String, PolicyPlugin> policies) {
        policies.put(
            FailingResponseBodyPolicy.POLICY_ID,
            PolicyBuilder.build(FailingResponseBodyPolicy.POLICY_ID, FailingResponseBodyPolicy.class)
        );
    }

    @Override
    protected void configureHttpClient(
        HttpClientOptions options,
        PoolOptions poolOptions,
        GatewayDynamicConfig.Config gatewayConfig,
        ParameterContext parameterContext
    ) {
        super.configureHttpClient(options, poolOptions, gatewayConfig, parameterContext);
        // Prior knowledge, single connection: every request below is a stream on the same client connection.
        options.setProtocolVersion(HttpVersion.HTTP_2);
        options.setHttp2ClearTextUpgrade(false);
        poolOptions.setHttp2MaxSize(1);
    }

    @BeforeEach
    void stubBackend() {
        wiremock.stubFor(get("/endpoint").willReturn(ok("response from backend")));
        FailingResponseBodyPolicy.TERMINATED.set(0);
    }

    @Test
    void should_reset_only_the_stream_when_body_fails_mid_send(HttpClient httpClient) {
        final List<HttpConnection> connections = new ArrayList<>();
        httpClient
            .rxRequest(HttpMethod.GET, "/test")
            .map(request -> request.putHeader(FAIL_HEADER, MID_BODY))
            .doOnSuccess(request -> connections.add(request.connection().getDelegate()))
            .flatMap(HttpClientRequest::rxSend)
            .flatMap(response -> {
                assertThat(response.version()).isEqualTo(HttpVersion.HTTP_2);
                assertThat(response.statusCode()).isEqualTo(200);
                return response.rxBody();
            })
            .test()
            .awaitDone(10, TimeUnit.SECONDS)
            .assertError(StreamResetException.class);
        awaitTerminateActions();

        httpClient
            .rxRequest(HttpMethod.GET, "/test")
            .doOnSuccess(request -> connections.add(request.connection().getDelegate()))
            .flatMap(HttpClientRequest::rxSend)
            .flatMap(response -> {
                assertThat(response.statusCode()).isEqualTo(200);
                return response.rxBody();
            })
            .test()
            .awaitDone(10, TimeUnit.SECONDS)
            .assertValue(body -> body.toString().equals("response from backend"));

        assertThat(connections.get(1)).as("the next request runs on the same connection").isSameAs(connections.get(0));
    }

    @Test
    void should_answer_an_error_when_body_fails_before_the_head_is_sent(HttpClient httpClient) {
        httpClient
            .rxRequest(HttpMethod.GET, "/test")
            .map(request -> request.putHeader(FAIL_HEADER, BEFORE_HEAD))
            .flatMap(HttpClientRequest::rxSend)
            .flatMap(response -> {
                assertThat(response.statusCode()).isEqualTo(500);
                return response.rxBody();
            })
            .test()
            .awaitDone(10, TimeUnit.SECONDS)
            .assertValue(body -> body.toString().equals("{\"message\":\"Internal Server Error\",\"http_status_code\":500}"));
    }

    private static void awaitTerminateActions() {
        await()
            .atMost(5, TimeUnit.SECONDS)
            .untilAsserted(() -> assertThat(FailingResponseBodyPolicy.TERMINATED).hasValue(1));
    }
}
