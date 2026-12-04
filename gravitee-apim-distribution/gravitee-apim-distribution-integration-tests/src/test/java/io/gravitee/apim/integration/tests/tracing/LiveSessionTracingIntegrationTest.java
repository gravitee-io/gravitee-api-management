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

import static com.github.tomakehurst.wiremock.client.WireMock.ok;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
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
import io.reactivex.rxjava3.subscribers.TestSubscriber;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.json.JsonObject;
import io.vertx.rxjava3.core.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * A live session on an API traced without verbose: its requests are traced in verbose mode by the session tracer, with
 * the credential headers masked, and only while the session lasts.
 */
@GatewayTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LiveSessionTracingIntegrationTest extends AbstractGatewayTest {

    private static final JaegerTestContainer container = new JaegerTestContainer();

    private static final String API_ID = "my-api-v4";
    private static final String POLICY_SPAN = "REQUEST policy-latency";
    private static final String SECRET_TOKEN = "my-secret-token";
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

    @Test
    @DeployApi("/apis/v4/http/api-tracing.json")
    void should_trace_without_verbose_events_outside_a_session(HttpClient httpClient) {
        // Given
        wiremock.stubFor(post("/endpoint").willReturn(ok("response from backend")));
        var since = nowMicros();

        // When
        sendRequest(httpClient).awaitDone(30, SECONDS).assertComplete().assertNoErrors();

        // Then
        await()
            .atMost(30, SECONDS)
            .untilAsserted(() -> {
                var traces = tracesSince(since);
                assertThat(traces).hasSize(1);
                assertThat(logs(span(traces.getFirst(), POLICY_SPAN))).isEmpty();
                assertThat(sessionIds(traces.getFirst())).isNotEmpty().allMatch(Objects::isNull);
            });
    }

    @Test
    @DeployApi("/apis/v4/http/api-tracing.json")
    void should_trace_with_verbose_events_and_masked_credentials_during_a_session(HttpClient httpClient) {
        // Given
        wiremock.stubFor(post("/endpoint").willReturn(ok("response from backend")));
        var session = session("session-verbose");
        deployGenericEvent(session);
        try {
            var since = nowMicros();

            // When
            sendRequest(httpClient).awaitDone(30, SECONDS).assertComplete().assertNoErrors();

            // Then
            await()
                .atMost(30, SECONDS)
                .untilAsserted(() -> {
                    var traces = tracesSince(since);
                    assertThat(traces).hasSize(1);
                    var logs = logs(span(traces.getFirst(), POLICY_SPAN));
                    assertThat(logs).isNotEmpty();
                    assertThat(fieldValues(logs, "http.request.header.authorization")).isNotEmpty().containsOnly("[REDACTED]");
                    assertThat(traces.getFirst().encode()).doesNotContain(SECRET_TOKEN);
                    assertThat(sessionIds(traces.getFirst())).isNotEmpty().containsOnly("session-verbose");
                });
        } finally {
            undeployGenericEvent(session);
        }
    }

    @Test
    @DeployApi("/apis/v4/http/api-tracing.json")
    void should_complete_a_request_in_flight_when_its_session_ends(HttpClient httpClient) {
        // Given
        wiremock.stubFor(post("/endpoint").willReturn(ok("response from backend")));
        var session = session("session-in-flight");
        deployGenericEvent(session);
        var inFlight = sendRequest(httpClient);
        // Past the backend call, the response phase still holds the request in the latency policy.
        await()
            .atMost(30, SECONDS)
            .until(() -> !wiremock.findAll(postRequestedFor(urlPathEqualTo("/endpoint"))).isEmpty());

        // When
        undeployGenericEvent(session);

        // Then
        inFlight
            .awaitDone(30, SECONDS)
            .assertComplete()
            .assertNoErrors()
            .assertValue(body -> body.toString().equals("response from backend"));
    }

    @Test
    @DeployApi("/apis/v4/http/api-tracing.json")
    void should_trace_without_verbose_events_once_the_session_ended(HttpClient httpClient) {
        // Given
        wiremock.stubFor(post("/endpoint").willReturn(ok("response from backend")));
        var session = session("session-ended");
        deployGenericEvent(session);
        sendRequest(httpClient).awaitDone(30, SECONDS).assertComplete().assertNoErrors();
        undeployGenericEvent(session);
        var since = nowMicros();

        // When
        sendRequest(httpClient).awaitDone(30, SECONDS).assertComplete().assertNoErrors();

        // Then
        await()
            .atMost(30, SECONDS)
            .untilAsserted(() -> {
                var traces = tracesSince(since);
                assertThat(traces).hasSize(1);
                assertThat(logs(span(traces.getFirst(), POLICY_SPAN))).isEmpty();
                assertThat(sessionIds(traces.getFirst())).isNotEmpty().allMatch(Objects::isNull);
            });
    }

    private static TestSubscriber<Buffer> sendRequest(HttpClient httpClient) {
        return httpClient
            .rxRequest(HttpMethod.POST, "/test")
            .flatMap(request -> request.putHeader("Authorization", "Bearer " + SECRET_TOKEN).rxSend("body request"))
            .flatMapPublisher(response -> {
                assertThat(response.statusCode()).isEqualTo(200);
                return response.toFlowable();
            })
            .test();
    }

    private static GenericEvent session(String id) {
        var now = Instant.now();
        return new GenericEvent(
            TracingPayload.KIND,
            id,
            "DEFAULT",
            "DEFAULT",
            now.plus(Duration.ofHours(1)),
            now,
            "{\"apiId\":\"" + API_ID + "\"}"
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

    private static JsonObject span(JsonObject trace, String operationName) {
        return trace
            .getJsonArray("spans")
            .stream()
            .map(JsonObject.class::cast)
            .filter(span -> operationName.equals(span.getString("operationName")))
            .findFirst()
            .orElseThrow(() -> new AssertionError("No span " + operationName + " in trace " + trace.getString("traceID")));
    }

    private static List<JsonObject> logs(JsonObject span) {
        var logs = span.getJsonArray("logs");
        return logs == null ? List.of() : logs.stream().map(JsonObject.class::cast).toList();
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

    private static List<String> fieldValues(List<JsonObject> logs, String key) {
        return logs
            .stream()
            .flatMap(log -> log.getJsonArray("fields").stream().map(JsonObject.class::cast))
            .filter(field -> key.equalsIgnoreCase(field.getString("key")))
            .map(field -> String.valueOf(field.getValue("value")))
            .toList();
    }
}
