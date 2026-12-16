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
import static io.gravitee.apim.gateway.integration.tests.fake.FailingResponseBodyPolicy.CONTENT_LENGTH;
import static io.gravitee.apim.gateway.integration.tests.fake.FailingResponseBodyPolicy.FAIL_HEADER;
import static io.gravitee.apim.gateway.integration.tests.fake.FailingResponseBodyPolicy.FRAMING_HEADER;
import static io.gravitee.apim.gateway.integration.tests.fake.FailingResponseBodyPolicy.MID_BODY;
import static io.gravitee.apim.gateway.integration.tests.fake.FailingResponseBodyPolicy.PARTIAL_BODY;
import static java.util.stream.Collectors.joining;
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
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * End-to-end coverage, over HTTP/1.1, of a response body that fails while the gateway sends it. Once the head is sent,
 * the client must see its connection closed, so it knows the body is incomplete, instead of a truncated body framed as
 * complete or a wait for bytes that will never come; before that, the client must get an error response instead of
 * the status prepared for the body. The client is a raw socket, so the test observes the connection itself.
 */
@GatewayTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@DeployApi("/apis/v4/http/api-failing-response-body.json")
class ResponseBodyFailureV4IntegrationTest extends AbstractGatewayTest {

    private static final int CLIENT_READ_TIMEOUT_MS = 10_000;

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

    @BeforeEach
    void stubBackend() {
        wiremock.stubFor(get("/endpoint").willReturn(ok("response from backend")));
        FailingResponseBodyPolicy.TERMINATED.set(0);
    }

    @Test
    void should_close_client_connection_when_chunked_body_fails_mid_send(GatewayDynamicConfig.HttpConfig gateway) throws Exception {
        final RawHttpResponse response = call(gateway, FAIL_HEADER + ": " + MID_BODY);

        assertThat(response.head()).startsWith("HTTP/1.1 200").containsIgnoringCase("transfer-encoding: chunked");
        assertClientToldBodyIsIncomplete(response);
    }

    @Test
    void should_close_client_connection_when_body_fails_before_announced_content_length(GatewayDynamicConfig.HttpConfig gateway)
        throws Exception {
        final RawHttpResponse response = call(gateway, FAIL_HEADER + ": " + MID_BODY, FRAMING_HEADER + ": " + CONTENT_LENGTH);

        assertThat(response.head()).startsWith("HTTP/1.1 200").containsIgnoringCase("content-length: 1000");
        assertClientToldBodyIsIncomplete(response);
    }

    @Test
    void should_answer_an_error_when_chunked_body_fails_before_the_head_is_sent(GatewayDynamicConfig.HttpConfig gateway) throws Exception {
        assertErrorResponse(call(gateway, FAIL_HEADER + ": " + BEFORE_HEAD));
    }

    @Test
    void should_answer_an_error_when_body_with_announced_length_fails_before_the_head_is_sent(GatewayDynamicConfig.HttpConfig gateway)
        throws Exception {
        assertErrorResponse(call(gateway, FAIL_HEADER + ": " + BEFORE_HEAD, FRAMING_HEADER + ": " + CONTENT_LENGTH));
    }

    @Test
    void should_pass_the_body_through_when_it_does_not_fail(GatewayDynamicConfig.HttpConfig gateway) throws Exception {
        final RawHttpResponse response = call(gateway);

        assertThat(response.head()).startsWith("HTTP/1.1 200");
        assertThat(response.bodyComplete()).isTrue();
        assertThat(response.body()).contains("response from backend");
    }

    private static void assertClientToldBodyIsIncomplete(RawHttpResponse response) {
        // The policies' actions on terminate still run once the response is reset.
        await()
            .atMost(5, TimeUnit.SECONDS)
            .untilAsserted(() -> assertThat(FailingResponseBodyPolicy.TERMINATED).hasValue(1));
        assertThat(response.body()).contains(PARTIAL_BODY);
        assertThat(response.timedOut()).as("client left waiting for the rest of the body").isFalse();
        assertThat(response.bodyComplete()).as("truncated body framed as complete").isFalse();
        assertThat(response.connectionClosed()).isTrue();
    }

    private static void assertErrorResponse(RawHttpResponse response) {
        assertThat(response.timedOut()).as("client left waiting for a response").isFalse();
        assertThat(response.head()).startsWith("HTTP/1.1 500 Internal Server Error").doesNotContainIgnoringCase("content-length: 1000");
        assertThat(response.bodyComplete()).isTrue();
        assertThat(response.body()).contains("{\"message\":\"Internal Server Error\",\"http_status_code\":500}");
    }

    private static RawHttpResponse call(GatewayDynamicConfig.HttpConfig gateway, String... headers) throws Exception {
        try (Socket client = new Socket("localhost", gateway.httpPort())) {
            client.setSoTimeout(CLIENT_READ_TIMEOUT_MS);
            final String request =
                "GET /test HTTP/1.1\r\nHost: localhost\r\n" +
                Arrays.stream(headers)
                    .map(header -> header + "\r\n")
                    .collect(joining()) +
                "\r\n";
            client.getOutputStream().write(request.getBytes(StandardCharsets.US_ASCII));
            client.getOutputStream().flush();
            return RawHttpResponse.read(client.getInputStream());
        }
    }
}
