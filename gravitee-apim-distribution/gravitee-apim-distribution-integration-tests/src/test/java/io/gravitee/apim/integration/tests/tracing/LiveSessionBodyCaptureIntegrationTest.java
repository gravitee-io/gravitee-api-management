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
import io.gravitee.apim.gateway.tests.sdk.AbstractGatewayTest;
import io.gravitee.apim.gateway.tests.sdk.annotations.DeployOrganization;
import io.gravitee.apim.gateway.tests.sdk.annotations.DeploySharedPolicyGroups;
import io.gravitee.apim.gateway.tests.sdk.annotations.GatewayTest;
import io.gravitee.apim.gateway.tests.sdk.configuration.GatewayConfigurationBuilder;
import io.gravitee.apim.gateway.tests.sdk.connector.EndpointBuilder;
import io.gravitee.apim.gateway.tests.sdk.connector.EntrypointBuilder;
import io.gravitee.apim.gateway.tests.sdk.policy.PolicyBuilder;
import io.gravitee.apim.gateway.tests.sdk.reporter.FakeReporter;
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
import io.gravitee.reporter.api.v4.log.Log;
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
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * The bodies a live session captures around each policy, on the API, organization and shared policy group policies.
 * The gateway caps the captured bodies at {@value #MAX_SIZE}.
 */
@GatewayTest
@DeploySharedPolicyGroups({ "/sharedpolicygroups/spg-body-capture.json" })
@DeployOrganization(
    organization = "/organizations/organization-body-capture.json",
    apis = { "/apis/v4/http/livesession/api-body-capture.json", "/apis/v4/http/livesession/api-body-capture-untraced.json" }
)
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LiveSessionBodyCaptureIntegrationTest extends AbstractGatewayTest {

    private static final JaegerTestContainer container = new JaegerTestContainer();
    private static final OtlpHttpCollector logsCollector = new OtlpHttpCollector();

    private static final String MAX_SIZE = "1KB";
    private static final String API_ID = "my-body-capture-api-v4";
    private static final String UNTRACED_API_ID = "my-body-capture-untraced-api-v4";
    private static final String ORGANIZATION_POLICY_SPAN = "REQUEST policy-add-header";
    private static final String SHARED_POLICY_GROUP_SPAN = "REQUEST policy-shared-policy-group-policy";
    private static final String SHARED_POLICY_GROUP_INNER_POLICY_SPAN = "REQUEST policy-transform-headers";
    private static final String REQUEST_REWRITE_SPAN = "REQUEST policy-assign-content";
    private static final String REQUEST_LATENCY_SPAN = "REQUEST policy-latency";
    private static final String RESPONSE_REWRITE_SPAN = "RESPONSE policy-assign-content";
    private static final String RESPONSE_LATENCY_SPAN = "RESPONSE policy-latency";
    private static final String EVENT_PRE = "gravitee.policy.pre";
    private static final String EVENT_POST = "gravitee.policy.post";
    private static final String INVOKER_SPAN = "endpoint-invoker";
    private static final String RESPONSE_PHASE_SPAN = "Response phase";
    private static final String EVENT_ENDPOINT_REQUEST = "gravitee.endpoint.request";
    private static final String EVENT_ENDPOINT_RESPONSE = "gravitee.endpoint.response";
    private static final String REQUEST_BODY_ID = "http.request.body.id";
    private static final String RESPONSE_BODY_ID = "http.response.body.id";
    private static final String BINARY = "http.body.binary";
    private static final String NOT_CAPTURED = "http.body.not_captured";
    private static final List<String> BODY_ATTRIBUTES = List.of(REQUEST_BODY_ID, RESPONSE_BODY_ID, BINARY, NOT_CAPTURED);
    private static final String ORIGINAL_REQUEST = "{\"name\":\"original request\"}";
    private static final String BACKEND_RESPONSE = "{\"name\":\"response from backend\"}";

    private final List<Log> reportedLogs = new CopyOnWriteArrayList<>();

    @AfterAll
    static void stop() {
        container.stop();
        logsCollector.stop();
    }

    @BeforeEach
    void setUp() {
        wiremock.stubFor(WireMock.any(anyUrl()).willReturn(ok(BACKEND_RESPONSE).withHeader("Content-Type", "application/json")));
        reportedLogs.clear();
        getBean(FakeReporter.class).setReportableHandler(reportable -> {
            if (reportable instanceof Log log) {
                reportedLogs.add(log);
            }
        });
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
    void should_capture_no_body_outside_a_session(HttpClient httpClient) {
        // Given
        var since = nowMicros();

        // When
        send(httpClient, HttpMethod.POST, "/body-capture/rewrite", "application/json", ORIGINAL_REQUEST);

        // Then
        await()
            .atMost(40, SECONDS)
            .untilAsserted(() -> {
                var trace = singleTrace(API_ID, since);
                assertThat(logs(span(trace, ORGANIZATION_POLICY_SPAN))).hasSize(2);
                assertThat(logs(span(trace, REQUEST_REWRITE_SPAN))).hasSize(2);
                assertThat(logs(span(trace, RESPONSE_REWRITE_SPAN))).hasSize(2);
                assertThat(spans(trace)).allSatisfy(span ->
                    assertThat(logs(span)).allSatisfy(log -> assertThat(fields(log)).doesNotContainKeys(bodyAttributes()))
                );
                assertNoEndpointEvent(trace);
            });
    }

    @Test
    void should_capture_no_body_during_a_session_without_bodies(HttpClient httpClient) {
        // Given
        var since = nowMicros();
        var session = session("session-body-capture-off", API_ID, false);
        deployGenericEvent(session);
        try {
            // When
            send(httpClient, HttpMethod.POST, "/body-capture/rewrite", "application/json", ORIGINAL_REQUEST);

            // Then
            await()
                .atMost(40, SECONDS)
                .untilAsserted(() -> {
                    var trace = singleTrace(API_ID, since);
                    assertThat(logs(span(trace, ORGANIZATION_POLICY_SPAN))).hasSize(2);
                    assertThat(logs(span(trace, REQUEST_REWRITE_SPAN))).hasSize(2);
                    assertThat(logs(span(trace, RESPONSE_REWRITE_SPAN))).hasSize(2);
                    assertThat(spans(trace)).allSatisfy(span ->
                        assertThat(logs(span)).allSatisfy(log -> assertThat(fields(log)).doesNotContainKeys(bodyAttributes()))
                    );
                    assertNoEndpointEvent(trace);
                });
        } finally {
            undeployGenericEvent(session);
        }
    }

    @Test
    void should_capture_the_bodies_around_each_policy_during_a_session(HttpClient httpClient) {
        // Given
        var since = nowMicros();
        var session = session("session-body-capture", API_ID);
        deployGenericEvent(session);
        try {
            // When
            send(httpClient, HttpMethod.POST, "/body-capture/rewrite", "application/json", ORIGINAL_REQUEST);

            // Then
            await()
                .atMost(40, SECONDS)
                .untilAsserted(() -> {
                    var trace = singleTrace(API_ID, since);

                    var original = event(trace, ORGANIZATION_POLICY_SPAN, EVENT_PRE).get(REQUEST_BODY_ID);
                    assertThat(
                        List.of(
                            event(trace, ORGANIZATION_POLICY_SPAN, EVENT_POST),
                            event(trace, SHARED_POLICY_GROUP_SPAN, EVENT_PRE),
                            event(trace, SHARED_POLICY_GROUP_INNER_POLICY_SPAN, EVENT_PRE),
                            event(trace, SHARED_POLICY_GROUP_INNER_POLICY_SPAN, EVENT_POST),
                            event(trace, SHARED_POLICY_GROUP_SPAN, EVENT_POST),
                            event(trace, REQUEST_REWRITE_SPAN, EVENT_PRE)
                        )
                    ).allSatisfy(event -> assertThat(event).containsEntry(REQUEST_BODY_ID, original));
                    var rewritten = event(trace, REQUEST_REWRITE_SPAN, EVENT_POST).get(REQUEST_BODY_ID);
                    assertThat(event(trace, REQUEST_LATENCY_SPAN, EVENT_PRE)).containsEntry(REQUEST_BODY_ID, rewritten);
                    assertThat(event(trace, INVOKER_SPAN, EVENT_ENDPOINT_REQUEST)).containsEntry(REQUEST_BODY_ID, rewritten);

                    var backend = event(trace, RESPONSE_PHASE_SPAN, EVENT_ENDPOINT_RESPONSE).get(RESPONSE_BODY_ID);
                    assertThat(event(trace, RESPONSE_REWRITE_SPAN, EVENT_PRE)).containsEntry(RESPONSE_BODY_ID, backend);
                    var returned = event(trace, RESPONSE_REWRITE_SPAN, EVENT_POST).get(RESPONSE_BODY_ID);
                    assertThat(event(trace, RESPONSE_LATENCY_SPAN, EVENT_PRE)).containsEntry(RESPONSE_BODY_ID, returned);

                    assertThat(logsCollector.bodyLog(original).body()).isEqualTo(ORIGINAL_REQUEST);
                    assertThat(logsCollector.bodyLog(rewritten).body()).isEqualTo("rewritten request");
                    assertThat(logsCollector.bodyLog(backend).body()).isEqualTo(BACKEND_RESPONSE);
                    assertThat(logsCollector.bodyLog(returned).body()).isEqualTo("rewritten response");
                });
            await()
                .atMost(30, SECONDS)
                .untilAsserted(() ->
                    assertThat(reportedLogs)
                        .filteredOn(log -> API_ID.equals(log.getApiId()))
                        .singleElement()
                        .satisfies(log -> assertThat(log.getEndpointRequest().getBody()).isEqualTo("rewritten request"))
                );
            wiremock.verify(postRequestedFor(urlPathEqualTo("/endpoint/rewrite")).withRequestBody(equalTo("rewritten request")));
        } finally {
            undeployGenericEvent(session);
        }
    }

    @Test
    void should_not_capture_a_body_above_the_max_size_and_still_send_it_in_full(HttpClient httpClient) {
        // Given
        var since = nowMicros();
        var largeBody = "{\"data\":\"" + "x".repeat(2048) + "\"}";
        var session = session("session-body-capture-large", API_ID);
        deployGenericEvent(session);
        try {
            // When
            send(httpClient, HttpMethod.POST, "/body-capture/plain", "application/json", largeBody);

            // Then
            await()
                .atMost(40, SECONDS)
                .untilAsserted(() -> {
                    var trace = singleTrace(API_ID, since);
                    assertThat(body(event(trace, ORGANIZATION_POLICY_SPAN, EVENT_PRE), REQUEST_BODY_ID)).isEmpty();
                    assertThat(notCapturedReason(event(trace, REQUEST_LATENCY_SPAN, EVENT_POST), REQUEST_BODY_ID)).isEqualTo("max_size");
                });
            wiremock.verify(postRequestedFor(urlPathEqualTo("/endpoint/plain")).withRequestBody(equalTo(largeBody)));
        } finally {
            undeployGenericEvent(session);
        }
    }

    @Test
    void should_mark_a_binary_body_during_a_session(HttpClient httpClient) {
        // Given
        var since = nowMicros();
        var session = session("session-body-capture-binary", API_ID);
        deployGenericEvent(session);
        try {
            // When
            send(httpClient, HttpMethod.POST, "/body-capture/plain", "image/png", "not really a png");

            // Then
            await()
                .atMost(40, SECONDS)
                .untilAsserted(() -> {
                    var trace = singleTrace(API_ID, since);
                    assertThat(event(trace, ORGANIZATION_POLICY_SPAN, EVENT_PRE))
                        .containsEntry(BINARY, "true")
                        .doesNotContainKey(REQUEST_BODY_ID);
                    assertThat(event(trace, REQUEST_LATENCY_SPAN, EVENT_POST))
                        .containsEntry(BINARY, "true")
                        .doesNotContainKey(REQUEST_BODY_ID);
                });
        } finally {
            undeployGenericEvent(session);
        }
    }

    @Test
    void should_capture_nothing_for_a_request_without_body_during_a_session(HttpClient httpClient) {
        // Given
        var since = nowMicros();
        var session = session("session-body-capture-get", API_ID);
        deployGenericEvent(session);
        try {
            // When
            send(httpClient, HttpMethod.GET, "/body-capture/plain", null, null);

            // Then
            await()
                .atMost(40, SECONDS)
                .untilAsserted(() -> {
                    var trace = singleTrace(API_ID, since);
                    assertThat(logs(span(trace, ORGANIZATION_POLICY_SPAN))).hasSize(2);
                    assertThat(logs(span(trace, REQUEST_LATENCY_SPAN))).hasSize(2);
                    assertThat(List.of(span(trace, ORGANIZATION_POLICY_SPAN), span(trace, REQUEST_LATENCY_SPAN))).allSatisfy(span ->
                        assertThat(logs(span)).allSatisfy(log -> assertThat(fields(log)).doesNotContainKeys(bodyAttributes()))
                    );
                });
        } finally {
            undeployGenericEvent(session);
        }
    }

    @Test
    void should_capture_the_bodies_of_an_api_deployed_without_tracing_during_a_session(HttpClient httpClient) {
        // Given
        var since = nowMicros();
        var session = session("session-body-capture-untraced", UNTRACED_API_ID);
        deployGenericEvent(session);
        try {
            // When
            send(httpClient, HttpMethod.POST, "/body-capture-untraced", "application/json", ORIGINAL_REQUEST);

            // Then
            await()
                .atMost(40, SECONDS)
                .untilAsserted(() -> {
                    var trace = singleTrace(UNTRACED_API_ID, since);
                    assertThat(body(event(trace, ORGANIZATION_POLICY_SPAN, EVENT_PRE), REQUEST_BODY_ID)).isEqualTo(ORIGINAL_REQUEST);
                    assertThat(body(event(trace, REQUEST_LATENCY_SPAN, EVENT_PRE), REQUEST_BODY_ID)).isEqualTo(ORIGINAL_REQUEST);
                });
        } finally {
            undeployGenericEvent(session);
        }
    }

    private static void send(HttpClient httpClient, HttpMethod method, String path, String contentType, String body) {
        httpClient
            .rxRequest(method, path)
            .flatMap(request -> {
                if (body == null) {
                    return request.rxSend();
                }
                return request.putHeader("Content-Type", contentType).rxSend(body);
            })
            .flatMapPublisher(response -> {
                assertThat(response.statusCode()).isEqualTo(200);
                return response.toFlowable();
            })
            .test()
            .awaitDone(30, SECONDS)
            .assertComplete()
            .assertNoErrors();
    }

    private static void assertNoEndpointEvent(JsonObject trace) {
        assertThat(spans(trace)).allSatisfy(span ->
            assertThat(logs(span)).allSatisfy(log ->
                assertThat(fields(log).get("event")).isNotIn(EVENT_ENDPOINT_REQUEST, EVENT_ENDPOINT_RESPONSE)
            )
        );
    }

    private static String body(Map<String, String> event, String idAttribute) {
        return logsCollector.bodyLog(event.get(idAttribute)).body();
    }

    private static String notCapturedReason(Map<String, String> event, String idAttribute) {
        return logsCollector.bodyLog(event.get(idAttribute)).attributes().get("gravitee.live_session.body.not_captured_reason");
    }

    private static GenericEvent session(String id, String apiId) {
        return session(id, apiId, true);
    }

    private static GenericEvent session(String id, String apiId, boolean includeBodies) {
        var now = Instant.now();
        return new GenericEvent(
            TracingPayload.KIND,
            id,
            "DEFAULT",
            "DEFAULT",
            now.plus(Duration.ofHours(1)),
            now,
            "{\"apiId\":\"" + apiId + "\",\"includeBodies\":" + includeBodies + "}"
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
            .map(LiveSessionBodyCaptureIntegrationTest::fields)
            .filter(fields -> eventName.equals(fields.get("event")))
            .findFirst()
            .orElseThrow(() -> new AssertionError("No event " + eventName + " on span " + operationName));
    }

    private static String[] bodyAttributes() {
        return BODY_ATTRIBUTES.toArray(String[]::new);
    }
}
