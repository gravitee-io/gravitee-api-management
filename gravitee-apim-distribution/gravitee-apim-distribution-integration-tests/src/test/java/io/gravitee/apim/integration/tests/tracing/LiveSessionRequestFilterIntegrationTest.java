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
package io.gravitee.apim.integration.tests.tracing;

import static com.github.tomakehurst.wiremock.client.WireMock.any;
import static com.github.tomakehurst.wiremock.client.WireMock.ok;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.gravitee.apim.gateway.tests.sdk.AbstractGatewayTest;
import io.gravitee.apim.gateway.tests.sdk.annotations.DeployApi;
import io.gravitee.apim.gateway.tests.sdk.annotations.GatewayTest;
import io.gravitee.apim.gateway.tests.sdk.configuration.GatewayConfigurationBuilder;
import io.gravitee.apim.gateway.tests.sdk.connector.EndpointBuilder;
import io.gravitee.apim.gateway.tests.sdk.connector.EntrypointBuilder;
import io.gravitee.apim.gateway.tests.sdk.policy.PolicyBuilder;
import io.gravitee.apim.integration.tests.fake.LatencyPolicy;
import io.gravitee.gateway.api.genericevent.GenericEvent;
import io.gravitee.plugin.endpoint.EndpointConnectorPlugin;
import io.gravitee.plugin.endpoint.http.proxy.HttpProxyEndpointConnectorFactory;
import io.gravitee.plugin.entrypoint.EntrypointConnectorPlugin;
import io.gravitee.plugin.entrypoint.http.proxy.HttpProxyEntrypointConnectorFactory;
import io.gravitee.plugin.policy.PolicyPlugin;
import io.gravitee.runtime.overlay.definition.tracing.TracingPayload;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.json.JsonObject;
import io.vertx.rxjava3.core.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * A live session filtered on methods and paths, on an API traced without verbose: the requests it selects are traced by
 * the session tracer in verbose mode, the others keep the deployed tracer.
 */
@GatewayTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LiveSessionRequestFilterIntegrationTest extends AbstractGatewayTest {

    private static final JaegerTestContainer container = new JaegerTestContainer();

    private static final String API_ID = "my-api-v4";
    private static final String POLICY_SPAN_SUFFIX = " policy-latency";
    private static final String SESSION_ID = "session-filtered";
    private static final String SESSION_ID_ATTRIBUTE = "gravitee.live_session.id";

    @AfterAll
    static void stop() {
        container.stop();
    }

    @Override
    protected void configureGateway(final GatewayConfigurationBuilder gatewayConfigurationBuilder) {
        container.start();
        gatewayConfigurationBuilder
            .set("services.opentelemetry.enabled", "true")
            .set("services.opentelemetry.exporter.endpoint", "http://localhost:" + container.getCollectorGrpcPort())
            .set("services.opentelemetry.exporter.protocol", "grpc");
    }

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
        policies.put("latency", PolicyBuilder.build("latency", LatencyPolicy.class, LatencyPolicy.LatencyConfiguration.class));
    }

    @ParameterizedTest
    @CsvSource({ "POST, /test/orders/42, true", "GET, /test/orders/42, false", "POST, /test/customers, false" })
    @DeployApi("/apis/v4/http/api-tracing.json")
    void should_trace_with_the_session_only_the_requests_matching_its_method_and_path(
        final HttpMethod method,
        final String uri,
        final boolean selected,
        final HttpClient httpClient
    ) {
        // Given
        wiremock.stubFor(any(urlPathMatching("/endpoint.*")).willReturn(ok("response from backend")));
        var session = session(List.of("POST"), List.of("/orders"));
        deployGenericEvent(session);
        try {
            var since = nowMicros();

            // When
            httpClient
                .rxRequest(method, uri)
                .flatMap(request -> request.rxSend())
                .flatMapPublisher(response -> {
                    assertThat(response.statusCode()).isEqualTo(200);
                    return response.toFlowable();
                })
                .test()
                .awaitDone(30, SECONDS)
                .assertComplete()
                .assertNoErrors();

            // Then
            await()
                .atMost(30, SECONDS)
                .untilAsserted(() -> {
                    var traces = tracesSince(since);
                    assertThat(traces).hasSize(1);
                    var trace = traces.getFirst();
                    if (selected) {
                        assertThat(sessionIds(trace)).isNotEmpty().containsOnly(SESSION_ID);
                        assertThat(policySpanLogs(trace)).isNotEmpty();
                    } else {
                        assertThat(sessionIds(trace)).isNotEmpty().allMatch(Objects::isNull);
                        assertThat(policySpanLogs(trace)).isEmpty();
                    }
                });
        } finally {
            undeployGenericEvent(session);
        }
    }

    private static GenericEvent session(List<String> methods, List<String> paths) {
        var now = Instant.now();
        var payload = new JsonObject().put("apiId", API_ID).put("methods", methods).put("paths", paths);
        return new GenericEvent(
            TracingPayload.KIND,
            SESSION_ID,
            "DEFAULT",
            "DEFAULT",
            now.plus(Duration.ofHours(1)),
            now,
            payload.encode()
        );
    }

    private static long nowMicros() {
        return ChronoUnit.MICROS.between(Instant.EPOCH, Instant.now());
    }

    private List<JsonObject> tracesSince(long startMicros) throws Exception {
        var response = container
            .client(vertx.getDelegate())
            .get("/api/traces")
            .addQueryParam("service", "gio-apim-gateway")
            .addQueryParam("tags", "{\"gravitee.api.id\":\"" + API_ID + "\"}")
            .addQueryParam("start", String.valueOf(startMicros))
            .addQueryParam("limit", "100")
            .send()
            .toCompletionStage()
            .toCompletableFuture()
            .get();
        assertThat(response.statusCode()).isEqualTo(200);
        var data = response.bodyAsJsonObject().getJsonArray("data");
        return data == null ? List.of() : data.stream().map(JsonObject.class::cast).toList();
    }

    private static List<JsonObject> policySpanLogs(JsonObject trace) {
        return trace
            .getJsonArray("spans")
            .stream()
            .map(JsonObject.class::cast)
            .filter(span -> span.getString("operationName").endsWith(POLICY_SPAN_SUFFIX))
            .flatMap(span -> {
                var logs = span.getJsonArray("logs");
                return logs == null ? Stream.<JsonObject>empty() : logs.stream().map(JsonObject.class::cast);
            })
            .toList();
    }

    private static List<String> sessionIds(JsonObject trace) {
        var processes = trace.getJsonObject("processes");
        return trace
            .getJsonArray("spans")
            .stream()
            .map(JsonObject.class::cast)
            .map(span ->
                processes
                    .getJsonObject(span.getString("processID"))
                    .getJsonArray("tags")
                    .stream()
                    .map(JsonObject.class::cast)
                    .filter(tag -> SESSION_ID_ATTRIBUTE.equals(tag.getString("key")))
                    .map(tag -> tag.getString("value"))
                    .findFirst()
                    .orElse(null)
            )
            .toList();
    }
}
