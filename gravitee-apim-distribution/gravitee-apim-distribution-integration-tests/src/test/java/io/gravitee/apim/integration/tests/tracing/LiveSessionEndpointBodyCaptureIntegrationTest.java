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

import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.ok;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import io.gravitee.apim.gateway.tests.sdk.AbstractGatewayTest;
import io.gravitee.apim.gateway.tests.sdk.annotations.DeployApi;
import io.gravitee.apim.gateway.tests.sdk.annotations.GatewayTest;
import io.gravitee.apim.gateway.tests.sdk.configuration.GatewayConfigurationBuilder;
import io.gravitee.apim.gateway.tests.sdk.connector.EndpointBuilder;
import io.gravitee.apim.gateway.tests.sdk.connector.EntrypointBuilder;
import io.gravitee.gateway.api.genericevent.GenericEvent;
import io.gravitee.plugin.endpoint.EndpointConnectorPlugin;
import io.gravitee.plugin.endpoint.http.proxy.HttpProxyEndpointConnectorFactory;
import io.gravitee.plugin.entrypoint.EntrypointConnectorPlugin;
import io.gravitee.plugin.entrypoint.http.proxy.HttpProxyEntrypointConnectorFactory;
import io.gravitee.runtime.overlay.definition.tracing.TracingPayload;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.json.JsonObject;
import io.vertx.rxjava3.core.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * The bodies a live session captures at the endpoint invocation of an API whose flows run no policy: the request body on
 * the invoker span, the response body on the {@code Response phase} span. The gateway caps the captured bodies at
 * {@value #MAX_SIZE}.
 */
@GatewayTest
@DeployApi(
    {
        "/apis/v4/http/livesession/api-endpoint-body-capture.json",
        "/apis/v4/http/livesession/api-endpoint-body-capture-untraced.json",
        "/apis/v4/http/livesession/api-endpoint-body-capture-failover.json",
    }
)
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LiveSessionEndpointBodyCaptureIntegrationTest extends AbstractGatewayTest {

    private static final JaegerTestContainer container = new JaegerTestContainer();
    private static final OtlpHttpCollector logsCollector = new OtlpHttpCollector();

    private static final String MAX_SIZE = "1KB";
    private static final String API_ID = "my-endpoint-body-capture-api-v4";
    private static final String UNTRACED_API_ID = "my-endpoint-body-capture-untraced-api-v4";
    private static final String FAILOVER_API_ID = "my-endpoint-body-capture-failover-api-v4";
    private static final String FAILOVER_INVOKER_SPAN = "failover-invoker";
    private static final String INVOKER_SPAN = "endpoint-invoker";
    private static final String RESPONSE_PHASE_SPAN = "Response phase";
    private static final String EVENT_ENDPOINT_REQUEST = "gravitee.endpoint.request";
    private static final String EVENT_ENDPOINT_RESPONSE = "gravitee.endpoint.response";
    private static final String REQUEST_BODY_ID = "http.request.body.id";
    private static final String RESPONSE_BODY_ID = "http.response.body.id";
    private static final String BINARY = "http.body.binary";
    private static final String SIZE_DECLARED = "gravitee.live_session.body.size_declared";
    private static final String ORIGINAL_REQUEST = "{\"name\":\"original request\"}";
    private static final String BACKEND_RESPONSE = "{\"name\":\"response from backend\"}";

    @AfterAll
    static void stop() {
        container.stop();
        logsCollector.stop();
    }

    @BeforeEach
    void setUp() {
        wiremock.stubFor(WireMock.any(anyUrl()).willReturn(ok(BACKEND_RESPONSE).withHeader("Content-Type", "application/json")));
    }

    @Override
    protected void configureGateway(final GatewayConfigurationBuilder gatewayConfigurationBuilder) {
        container.start();
        logsCollector.start();
        gatewayConfigurationBuilder
            .set("services.opentelemetry.enabled", "true")
            .set("services.opentelemetry.exporter.endpoint", "http://localhost:" + container.getCollectorGrpcPort())
            .set("services.opentelemetry.exporter.protocol", "grpc")
            .set("services.opentelemetry.exporter.logsEndpoint", logsCollector.logsEndpoint())
            .set("services.opentelemetry.verbose", "true")
            .set("reporters.logging.max_size", MAX_SIZE);
    }

    @Override
    public void configureEntrypoints(Map<String, EntrypointConnectorPlugin<?, ?>> entrypoints) {
        entrypoints.putIfAbsent("http-proxy", EntrypointBuilder.build("http-proxy", HttpProxyEntrypointConnectorFactory.class));
    }

    @Override
    public void configureEndpoints(Map<String, EndpointConnectorPlugin<?, ?>> endpoints) {
        endpoints.putIfAbsent("http-proxy", EndpointBuilder.build("http-proxy", HttpProxyEndpointConnectorFactory.class));
    }

    @Test
    void should_capture_the_bodies_at_the_endpoint_invocation_of_an_api_without_policy(HttpClient httpClient) {
        // Given
        var since = nowMicros();
        var session = session("session-endpoint-body-capture", API_ID);
        deployGenericEvent(session);
        try {
            // When
            var received = send(httpClient, "/endpoint-body-capture", "application/json", ORIGINAL_REQUEST);

            // Then
            assertThat(received).isEqualTo(BACKEND_RESPONSE);
            wiremock.verify(postRequestedFor(urlPathEqualTo("/endpoint")).withRequestBody(equalTo(ORIGINAL_REQUEST)));
            await()
                .atMost(40, SECONDS)
                .untilAsserted(() -> {
                    var trace = singleTrace(API_ID, since);
                    assertThat(body(event(trace, INVOKER_SPAN, EVENT_ENDPOINT_REQUEST), REQUEST_BODY_ID)).isEqualTo(ORIGINAL_REQUEST);
                    assertThat(body(event(trace, RESPONSE_PHASE_SPAN, EVENT_ENDPOINT_RESPONSE), RESPONSE_BODY_ID)).isEqualTo(
                        BACKEND_RESPONSE
                    );
                });
        } finally {
            undeployGenericEvent(session);
        }
    }

    @Test
    void should_not_capture_a_request_body_above_the_max_size_and_still_send_it_in_full(HttpClient httpClient) {
        // Given
        var since = nowMicros();
        var largeBody = "{\"data\":\"" + "x".repeat(2048) + "\"}";
        var session = session("session-endpoint-body-capture-large-request", API_ID);
        deployGenericEvent(session);
        try {
            // When
            send(httpClient, "/endpoint-body-capture/large-request", "application/json", largeBody);

            // Then
            await()
                .atMost(40, SECONDS)
                .untilAsserted(() -> {
                    var trace = singleTrace(API_ID, since);
                    var event = event(trace, INVOKER_SPAN, EVENT_ENDPOINT_REQUEST);
                    assertThat(notCapturedReason(event, REQUEST_BODY_ID)).isEqualTo("max_size");
                    assertThat(logsCollector.bodyLog(event.get(REQUEST_BODY_ID)).attributes()).containsEntry(
                        SIZE_DECLARED,
                        String.valueOf(largeBody.length())
                    );
                });
            wiremock.verify(postRequestedFor(urlPathEqualTo("/endpoint/large-request")).withRequestBody(equalTo(largeBody)));
        } finally {
            undeployGenericEvent(session);
        }
    }

    @Test
    void should_mark_a_binary_request_body(HttpClient httpClient) {
        // Given
        var since = nowMicros();
        var session = session("session-endpoint-body-capture-binary", API_ID);
        deployGenericEvent(session);
        try {
            // When
            send(httpClient, "/endpoint-body-capture", "image/png", "not really a png");

            // Then
            await()
                .atMost(40, SECONDS)
                .untilAsserted(() -> {
                    var trace = singleTrace(API_ID, since);
                    assertThat(event(trace, INVOKER_SPAN, EVENT_ENDPOINT_REQUEST))
                        .containsEntry(BINARY, "true")
                        .doesNotContainKey(REQUEST_BODY_ID);
                });
        } finally {
            undeployGenericEvent(session);
        }
    }

    @Test
    void should_not_capture_a_response_body_above_the_max_size_and_still_return_it_in_full(HttpClient httpClient) {
        // Given
        var since = nowMicros();
        var largeResponse = "{\"data\":\"" + "y".repeat(2048) + "\"}";
        wiremock.stubFor(
            WireMock.any(urlPathEqualTo("/endpoint/large-response")).willReturn(
                ok(largeResponse).withHeader("Content-Type", "application/json")
            )
        );
        var session = session("session-endpoint-body-capture-large-response", API_ID);
        deployGenericEvent(session);
        try {
            // When
            var received = send(httpClient, "/endpoint-body-capture/large-response", "application/json", ORIGINAL_REQUEST);

            // Then
            assertThat(received).isEqualTo(largeResponse);
            await()
                .atMost(40, SECONDS)
                .untilAsserted(() -> {
                    var trace = singleTrace(API_ID, since);
                    var event = event(trace, RESPONSE_PHASE_SPAN, EVENT_ENDPOINT_RESPONSE);
                    assertThat(body(event, RESPONSE_BODY_ID)).isEmpty();
                    assertThat(notCapturedReason(event, RESPONSE_BODY_ID)).isEqualTo("max_size");
                });
        } finally {
            undeployGenericEvent(session);
        }
    }

    @Test
    void should_capture_the_bodies_of_an_api_without_policy_deployed_without_tracing(HttpClient httpClient) {
        // Given
        var since = nowMicros();
        var session = session("session-endpoint-body-capture-untraced", UNTRACED_API_ID);
        deployGenericEvent(session);
        try {
            // When
            var received = send(httpClient, "/endpoint-body-capture-untraced", "application/json", ORIGINAL_REQUEST);

            // Then
            assertThat(received).isEqualTo(BACKEND_RESPONSE);
            wiremock.verify(postRequestedFor(urlPathEqualTo("/endpoint")).withRequestBody(equalTo(ORIGINAL_REQUEST)));
            await()
                .atMost(40, SECONDS)
                .untilAsserted(() -> {
                    var trace = singleTrace(UNTRACED_API_ID, since);
                    assertThat(body(event(trace, INVOKER_SPAN, EVENT_ENDPOINT_REQUEST), REQUEST_BODY_ID)).isEqualTo(ORIGINAL_REQUEST);
                    assertThat(body(event(trace, RESPONSE_PHASE_SPAN, EVENT_ENDPOINT_RESPONSE), RESPONSE_BODY_ID)).isEqualTo(
                        BACKEND_RESPONSE
                    );
                });
        } finally {
            undeployGenericEvent(session);
        }
    }

    @Test
    void should_capture_the_request_body_on_the_failover_invoker_span_and_send_it_again_on_retry(HttpClient httpClient) {
        // Given
        var since = nowMicros();
        // The first call is slower than the failover slow call duration: the gateway retries.
        wiremock.stubFor(
            WireMock.any(urlPathEqualTo("/endpoint-failover"))
                .inScenario("failover")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(ok(BACKEND_RESPONSE).withHeader("Content-Type", "application/json").withFixedDelay(750))
                .willSetStateTo("retried")
        );
        wiremock.stubFor(
            WireMock.any(urlPathEqualTo("/endpoint-failover"))
                .inScenario("failover")
                .whenScenarioStateIs("retried")
                .willReturn(ok(BACKEND_RESPONSE).withHeader("Content-Type", "application/json"))
        );
        var session = session("session-endpoint-body-capture-failover", FAILOVER_API_ID);
        deployGenericEvent(session);
        try {
            // When
            var received = send(httpClient, "/endpoint-body-capture-failover", "application/json", ORIGINAL_REQUEST);

            // Then
            assertThat(received).isEqualTo(BACKEND_RESPONSE);
            wiremock.verify(2, postRequestedFor(urlPathEqualTo("/endpoint-failover")).withRequestBody(equalTo(ORIGINAL_REQUEST)));
            await()
                .atMost(40, SECONDS)
                .untilAsserted(() -> {
                    var trace = singleTrace(FAILOVER_API_ID, since);
                    assertThat(body(event(trace, FAILOVER_INVOKER_SPAN, EVENT_ENDPOINT_REQUEST), REQUEST_BODY_ID)).isEqualTo(
                        ORIGINAL_REQUEST
                    );
                    assertThat(body(event(trace, RESPONSE_PHASE_SPAN, EVENT_ENDPOINT_RESPONSE), RESPONSE_BODY_ID)).isEqualTo(
                        BACKEND_RESPONSE
                    );
                });
        } finally {
            undeployGenericEvent(session);
        }
    }

    private static String send(HttpClient httpClient, String path, String contentType, String body) {
        return httpClient
            .rxRequest(HttpMethod.POST, path)
            .flatMap(request -> request.putHeader("Content-Type", contentType).rxSend(body))
            .flatMap(response -> {
                assertThat(response.statusCode()).isEqualTo(200);
                return response.rxBody();
            })
            .map(Object::toString)
            .test()
            .awaitDone(30, SECONDS)
            .assertComplete()
            .assertNoErrors()
            .values()
            .get(0);
    }

    private static String body(Map<String, String> event, String idAttribute) {
        return logsCollector.bodyLog(event.get(idAttribute)).body();
    }

    private static String notCapturedReason(Map<String, String> event, String idAttribute) {
        return logsCollector.bodyLog(event.get(idAttribute)).attributes().get("gravitee.live_session.body.not_captured_reason");
    }

    private static GenericEvent session(String id, String apiId) {
        var now = Instant.now();
        return new GenericEvent(
            TracingPayload.KIND,
            id,
            "DEFAULT",
            "DEFAULT",
            now.plus(Duration.ofHours(1)),
            now,
            "{\"apiId\":\"" + apiId + "\",\"includeBodies\":true}"
        );
    }

    private static long nowMicros() {
        return ChronoUnit.MICROS.between(Instant.EPOCH, Instant.now());
    }

    private JsonObject singleTrace(String apiId, long startMicros) throws Exception {
        var response = container
            .client(vertx.getDelegate())
            .get("/api/traces")
            .addQueryParam("service", "gio-apim-gateway")
            .addQueryParam("tags", "{\"gravitee.api.id\":\"" + apiId + "\"}")
            .addQueryParam("start", String.valueOf(startMicros))
            .addQueryParam("limit", "100")
            .send()
            .toCompletionStage()
            .toCompletableFuture()
            .get();
        assertThat(response.statusCode()).isEqualTo(200);
        var data = response.bodyAsJsonObject().getJsonArray("data");
        assertThat(data).isNotNull().hasSize(1);
        return data.getJsonObject(0);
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
            .map(LiveSessionEndpointBodyCaptureIntegrationTest::fields)
            .filter(fields -> eventName.equals(fields.get("event")))
            .findFirst()
            .orElseThrow(() -> new AssertionError("No event " + eventName + " on span " + operationName));
    }
}
