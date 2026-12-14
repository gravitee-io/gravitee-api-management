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

import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.ok;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.core.Options;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import io.gravitee.apim.gateway.tests.sdk.AbstractGatewayTest;
import io.gravitee.apim.gateway.tests.sdk.annotations.DeployOrganization;
import io.gravitee.apim.gateway.tests.sdk.annotations.DeploySharedPolicyGroups;
import io.gravitee.apim.gateway.tests.sdk.annotations.GatewayTest;
import io.gravitee.apim.gateway.tests.sdk.configuration.GatewayConfigurationBuilder;
import io.gravitee.apim.gateway.tests.sdk.connector.EndpointBuilder;
import io.gravitee.apim.gateway.tests.sdk.connector.EntrypointBuilder;
import io.gravitee.apim.gateway.tests.sdk.policy.PolicyBuilder;
import io.gravitee.apim.integration.tests.fake.AddHeaderPolicy;
import io.gravitee.apim.integration.tests.fake.LatencyPolicy;
import io.gravitee.gateway.api.genericevent.GenericEvent;
import io.gravitee.plugin.endpoint.EndpointConnectorPlugin;
import io.gravitee.plugin.endpoint.http.proxy.HttpProxyEndpointConnectorFactory;
import io.gravitee.plugin.entrypoint.EntrypointConnectorPlugin;
import io.gravitee.plugin.entrypoint.http.proxy.HttpProxyEntrypointConnectorFactory;
import io.gravitee.plugin.policy.PolicyPlugin;
import io.gravitee.policy.assigncontent.AssignContentPolicy;
import io.gravitee.policy.assigncontent.configuration.AssignContentPolicyConfiguration;
import io.gravitee.policy.transformheaders.TransformHeadersPolicy;
import io.gravitee.policy.transformheaders.configuration.TransformHeadersPolicyConfiguration;
import io.gravitee.runtime.overlay.definition.tracing.TracingPayload;
import io.reactivex.rxjava3.observers.TestObserver;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.rxjava3.core.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * The live session body budget of the gateway, shared by every captured request: a request body that does not fit while
 * another request holds its reservation is not captured, and is captured again once that request has ended.
 * <p>
 * Each request body is 30% of the budget, and reading one to capture it reserves twice its size (the body and its text),
 * so a second body does not fit while the first request is in flight. The 100-byte responses fit in what is left.
 */
@GatewayTest
@DeploySharedPolicyGroups({ "/sharedpolicygroups/spg-body-capture.json" })
@DeployOrganization(
    organization = "/organizations/organization-body-capture.json",
    apis = { "/apis/v4/http/livesession/api-body-capture.json" }
)
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LiveSessionBodyBudgetIntegrationTest extends AbstractGatewayTest {

    private static final JaegerTestContainer container = new JaegerTestContainer();

    private static final long BUDGET = 1024 * 1024;
    private static final long MAX_SIZE_KB = BUDGET / 2 / 1024;
    private static final String API_ID = "my-body-capture-api-v4";
    private static final String ORGANIZATION_POLICY_SPAN = "REQUEST policy-add-header";
    private static final String REQUEST_LATENCY_SPAN = "REQUEST policy-latency";
    private static final String INVOKER_SPAN = "endpoint-invoker";
    private static final String RESPONSE_PHASE_SPAN = "Response phase";
    private static final String EVENT_PRE = "gravitee.policy.pre";
    private static final String EVENT_POST = "gravitee.policy.post";
    private static final String EVENT_ENDPOINT_REQUEST = "gravitee.endpoint.request";
    private static final String EVENT_ENDPOINT_RESPONSE = "gravitee.endpoint.response";
    private static final String REQUEST_BODY = "http.request.body";
    private static final String RESPONSE_BODY = "http.response.body";
    private static final String NOT_CAPTURED = "http.body.not_captured";
    private static final String NOT_CAPTURED_REASON = "http.body.not_captured_reason";
    private static final String SLOW_PATH = "/plain/slow";
    private static final String REFUSED_PATH = "/plain/refused";
    private static final String CAPTURED_AGAIN_PATH = "/plain/captured-again";
    private static final String BACKEND_RESPONSE = "{\"data\":\"" + "r".repeat(89) + "\"}";
    private static final String REQUEST_BODY_CONTENT = jsonOfLength((int) ((BUDGET * 3) / 10));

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
            .set("services.opentelemetry.exporter.protocol", "grpc")
            .set("services.opentelemetry.verbose", "true")
            .set("services.opentelemetry.liveSessions.bodies.maxMemory", BUDGET / 1024 + "KB")
            .set("reporters.logging.max_size", MAX_SIZE_KB + "KB");
    }

    @Override
    protected void configureWireMock(final WireMockConfiguration configuration) {
        // A response without Content-Length is not captured: the backend must neither chunk nor gzip its responses.
        configuration.useChunkedTransferEncoding(Options.ChunkedEncodingPolicy.NEVER).gzipDisabled(true);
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
        policies.put("add-header", PolicyBuilder.build("add-header", AddHeaderPolicy.class));
        policies.put(
            "transform-headers",
            PolicyBuilder.build("transform-headers", TransformHeadersPolicy.class, TransformHeadersPolicyConfiguration.class)
        );
        policies.put(
            "assign-content",
            PolicyBuilder.build("assign-content", AssignContentPolicy.class, AssignContentPolicyConfiguration.class)
        );
    }

    @Test
    void should_not_capture_a_body_beyond_the_budget_and_capture_again_once_the_budget_is_released(HttpClient httpClient) {
        // Given
        assertThat(2L * REQUEST_BODY_CONTENT.length() + 2L * BACKEND_RESPONSE.length()).isLessThanOrEqualTo(BUDGET);
        assertThat(4L * REQUEST_BODY_CONTENT.length()).isGreaterThan(BUDGET);
        wiremock.stubFor(
            WireMock.any(urlPathEqualTo("/endpoint" + SLOW_PATH)).willReturn(
                ok(BACKEND_RESPONSE).withHeader("Content-Type", "application/json").withFixedDelay(2000)
            )
        );
        wiremock.stubFor(
            WireMock.any(urlPathEqualTo("/endpoint" + REFUSED_PATH)).willReturn(
                ok(BACKEND_RESPONSE).withHeader("Content-Type", "application/json")
            )
        );
        wiremock.stubFor(
            WireMock.any(urlPathEqualTo("/endpoint" + CAPTURED_AGAIN_PATH)).willReturn(
                ok(BACKEND_RESPONSE).withHeader("Content-Type", "application/json")
            )
        );
        var since = nowMicros();
        var session = session("session-body-budget");
        deployGenericEvent(session);
        try {
            // The slow call holds its reservation while the backend waits to answer.
            TestObserver<String> slowCall = send(httpClient, SLOW_PATH);
            await()
                .atMost(30, SECONDS)
                .untilAsserted(() -> assertThat(wiremock.findAll(postRequestedFor(urlPathEqualTo("/endpoint" + SLOW_PATH)))).hasSize(1));

            // When
            var refused = send(httpClient, REFUSED_PATH).awaitDone(30, SECONDS).assertComplete().values().get(0);

            // Then
            assertThat(refused).isEqualTo(BACKEND_RESPONSE);
            wiremock.verify(postRequestedFor(urlPathEqualTo("/endpoint" + REFUSED_PATH)).withRequestBody(equalTo(REQUEST_BODY_CONTENT)));
            await()
                .atMost(40, SECONDS)
                .untilAsserted(() -> {
                    var trace = trace(since, REFUSED_PATH);
                    List.of(
                        event(trace, ORGANIZATION_POLICY_SPAN, EVENT_PRE),
                        event(trace, ORGANIZATION_POLICY_SPAN, EVENT_POST),
                        event(trace, REQUEST_LATENCY_SPAN, EVENT_PRE),
                        event(trace, REQUEST_LATENCY_SPAN, EVENT_POST),
                        event(trace, INVOKER_SPAN, EVENT_ENDPOINT_REQUEST)
                    ).forEach(event ->
                        assertThat(event)
                            .containsEntry(NOT_CAPTURED, "true")
                            .containsEntry(NOT_CAPTURED_REASON, "budget")
                            .doesNotContainKey(REQUEST_BODY)
                    );
                    assertThat(event(trace, RESPONSE_PHASE_SPAN, EVENT_ENDPOINT_RESPONSE)).containsEntry(RESPONSE_BODY, BACKEND_RESPONSE);
                });

            // When
            assertThat(slowCall.awaitDone(30, SECONDS).assertComplete().values()).containsExactly(BACKEND_RESPONSE);
            await()
                .atMost(40, SECONDS)
                .untilAsserted(() -> trace(since, SLOW_PATH));
            send(httpClient, CAPTURED_AGAIN_PATH).awaitDone(30, SECONDS).assertComplete();

            // Then
            await()
                .atMost(40, SECONDS)
                .untilAsserted(() -> {
                    var trace = trace(since, CAPTURED_AGAIN_PATH);
                    assertThat(event(trace, ORGANIZATION_POLICY_SPAN, EVENT_PRE).get(REQUEST_BODY)).isEqualTo(REQUEST_BODY_CONTENT);
                    assertThat(event(trace, ORGANIZATION_POLICY_SPAN, EVENT_PRE)).doesNotContainKey(NOT_CAPTURED);
                    assertThat(event(trace, RESPONSE_PHASE_SPAN, EVENT_ENDPOINT_RESPONSE)).containsEntry(RESPONSE_BODY, BACKEND_RESPONSE);
                });
        } finally {
            undeployGenericEvent(session);
        }
    }

    private static String jsonOfLength(final int length) {
        return "{\"data\":\"" + "x".repeat(length - 12) + "\"}";
    }

    private static TestObserver<String> send(HttpClient httpClient, String path) {
        return httpClient
            .rxRequest(HttpMethod.POST, "/body-capture" + path)
            .flatMap(request -> request.putHeader("Content-Type", "application/json").rxSend(REQUEST_BODY_CONTENT))
            .flatMap(response -> {
                assertThat(response.statusCode()).isEqualTo(200);
                return response.rxBody();
            })
            .map(Object::toString)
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
            "{\"apiId\":\"" + API_ID + "\",\"includeBodies\":true}"
        );
    }

    private static long nowMicros() {
        return ChronoUnit.MICROS.between(Instant.EPOCH, Instant.now());
    }

    /**
     * The trace of the request sent to {@code path}: one of its spans carries the path in a tag.
     */
    private JsonObject trace(long startMicros, String path) throws Exception {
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
        var traces = response
            .bodyAsJsonObject()
            .getJsonArray("data")
            .stream()
            .map(JsonObject.class::cast)
            .filter(trace ->
                spans(trace)
                    .stream()
                    .anyMatch(span -> hasTagEndingWith(span, path))
            )
            .toList();
        assertThat(traces).hasSize(1);
        return traces.getFirst();
    }

    private static boolean hasTagEndingWith(JsonObject span, String suffix) {
        JsonArray tags = span.getJsonArray("tags");
        return (
            tags != null &&
            tags
                .stream()
                .map(JsonObject.class::cast)
                .anyMatch(tag -> tag.getValue("value") instanceof String value && value.endsWith(suffix))
        );
    }

    private static List<JsonObject> spans(JsonObject trace) {
        return trace.getJsonArray("spans").stream().map(JsonObject.class::cast).toList();
    }

    private static JsonObject span(JsonObject trace, String operationName) {
        return spans(trace)
            .stream()
            .filter(span -> operationName.equals(span.getString("operationName")))
            .findFirst()
            .orElseThrow(() -> new AssertionError("No span " + operationName + " in trace " + trace.getString("traceID")));
    }

    private static List<JsonObject> logs(JsonObject span) {
        var logs = span.getJsonArray("logs");
        return logs == null ? List.of() : logs.stream().map(JsonObject.class::cast).toList();
    }

    private static Map<String, String> fields(JsonObject log) {
        var fields = new LinkedHashMap<String, String>();
        log
            .getJsonArray("fields")
            .stream()
            .map(JsonObject.class::cast)
            .forEach(field -> fields.put(field.getString("key"), String.valueOf(field.getValue("value"))));
        return fields;
    }

    private static Map<String, String> event(JsonObject trace, String operationName, String eventName) {
        return logs(span(trace, operationName))
            .stream()
            .map(LiveSessionBodyBudgetIntegrationTest::fields)
            .filter(fields -> eventName.equals(fields.get("event")))
            .findFirst()
            .orElseThrow(() -> new AssertionError("No event " + eventName + " on span " + operationName));
    }
}
