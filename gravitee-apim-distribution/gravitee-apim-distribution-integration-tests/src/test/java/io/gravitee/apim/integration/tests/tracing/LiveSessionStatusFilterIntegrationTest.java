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
import static com.github.tomakehurst.wiremock.client.WireMock.notFound;
import static com.github.tomakehurst.wiremock.client.WireMock.ok;
import static com.github.tomakehurst.wiremock.client.WireMock.serverError;
import static com.github.tomakehurst.wiremock.client.WireMock.serviceUnavailable;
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
import io.vertx.core.http.HttpMethod;
import io.vertx.core.json.JsonObject;
import io.vertx.rxjava3.core.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * A live session filtered on response statuses: the requests it selects are exported with all their session spans when
 * their response status is listed, and not at all otherwise.
 *
 * <p>Nothing being exported cannot be awaited, so each test sends the requests the session drops before the one it
 * keeps, waits for that one to be stored, then sends a second kept request: a request wrongly kept, exported no later than
 * the first kept one, is stored before the second is even sent, so the final count does not depend on the order in which
 * Jaeger stores traces.</p>
 */
@GatewayTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LiveSessionStatusFilterIntegrationTest extends AbstractGatewayTest {

    private static final JaegerTestContainer container = new JaegerTestContainer();

    private static final String API_ID = "my-api-v4";
    private static final String POLICY_SPAN = "REQUEST policy-latency";
    private static final String ENDPOINT_SPAN = "endpoint-invoker";
    private static final String SESSION_ID = "session-statuses";
    private static final String SESSION_ID_ATTRIBUTE = "gravitee.live_session.id";
    private static final String RESPONSE_STATUS_ATTRIBUTE = "http.response.status_code";
    private static final String OLD_RESPONSE_STATUS_ATTRIBUTE = "http.status_code";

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

    @BeforeEach
    void stubBackend() {
        wiremock.stubFor(any(urlPathEqualTo("/endpoint/ok")).willReturn(ok("response from backend")));
        wiremock.stubFor(any(urlPathEqualTo("/endpoint/fail")).willReturn(serverError()));
        wiremock.stubFor(any(urlPathEqualTo("/endpoint/missing")).willReturn(notFound()));
        wiremock.stubFor(any(urlPathEqualTo("/endpoint/slow")).willReturn(serviceUnavailable().withFixedDelay(1_000)));
    }

    @Test
    @DeployApi("/apis/v4/http/api-tracing.json")
    void should_export_only_the_request_whose_status_is_listed_with_all_its_session_spans(final HttpClient httpClient) {
        // Given
        var session = session(List.of(), List.of(500));
        deployGenericEvent(session);
        try {
            var since = nowMicros();

            // When
            assertThat(send(httpClient, HttpMethod.POST, "/test/ok", Map.of())).isEqualTo(200);
            assertThat(send(httpClient, HttpMethod.POST, "/test/fail", Map.of())).isEqualTo(500);

            awaitFirstSessionTrace(since);
            assertThat(send(httpClient, HttpMethod.POST, "/test/fail", Map.of())).isEqualTo(500);

            // Then
            await()
                .atMost(30, SECONDS)
                .untilAsserted(() -> {
                    var traces = sessionTracesSince(since);
                    assertThat(traces).hasSize(2);
                    assertThat(traces).extracting(LiveSessionStatusFilterIntegrationTest::rootStatus).containsOnly("500");
                    assertThat(traces).allSatisfy(trace -> assertThat(operationNames(trace)).contains(POLICY_SPAN, ENDPOINT_SPAN));
                });
        } finally {
            undeployGenericEvent(session);
        }
    }

    @Test
    @DeployApi("/apis/v4/http/api-tracing.json")
    void should_export_every_request_of_a_session_without_statuses(final HttpClient httpClient) {
        // Given
        var session = session(List.of(), List.of());
        deployGenericEvent(session);
        try {
            var since = nowMicros();

            // When
            assertThat(send(httpClient, HttpMethod.POST, "/test/ok", Map.of())).isEqualTo(200);
            assertThat(send(httpClient, HttpMethod.POST, "/test/fail", Map.of())).isEqualTo(500);

            // Then
            await()
                .atMost(30, SECONDS)
                .untilAsserted(() ->
                    assertThat(sessionTracesSince(since))
                        .extracting(LiveSessionStatusFilterIntegrationTest::rootStatus)
                        .containsExactlyInAnyOrder("200", "500")
                );
        } finally {
            undeployGenericEvent(session);
        }
    }

    @Test
    @DeployApi("/apis/v4/http/api-tracing.json")
    void should_export_only_the_request_matching_both_the_request_filter_and_the_statuses(final HttpClient httpClient) {
        // Given
        var session = session(List.of("GET"), List.of(404));
        deployGenericEvent(session);
        try {
            var since = nowMicros();

            // When
            assertThat(send(httpClient, HttpMethod.POST, "/test/missing", Map.of())).isEqualTo(404);
            assertThat(send(httpClient, HttpMethod.GET, "/test/ok", Map.of())).isEqualTo(200);
            assertThat(send(httpClient, HttpMethod.GET, "/test/missing", Map.of())).isEqualTo(404);

            awaitFirstSessionTrace(since);
            assertThat(send(httpClient, HttpMethod.GET, "/test/missing", Map.of())).isEqualTo(404);

            // Then
            await()
                .atMost(30, SECONDS)
                .untilAsserted(() -> {
                    var traces = sessionTracesSince(since);
                    assertThat(traces).hasSize(2);
                    assertThat(traces).allSatisfy(trace -> {
                        assertThat(rootSpan(trace).getString("operationName")).isEqualTo("GET /test");
                        assertThat(rootStatus(trace)).isEqualTo("404");
                    });
                });
        } finally {
            undeployGenericEvent(session);
        }
    }

    @Test
    @DeployApi("/apis/v4/http/api-tracing.json")
    void should_export_a_listed_request_whose_root_has_a_remote_parent(final HttpClient httpClient) {
        // Given
        var traceId = "0af7651916cd43dd8448eb211c80319c";
        var session = session(List.of(), List.of(500));
        deployGenericEvent(session);
        try {
            var since = nowMicros();

            // When
            var status = send(httpClient, HttpMethod.POST, "/test/fail", Map.of("traceparent", "00-" + traceId + "-b7ad6b7169203331-01"));

            // Then
            assertThat(status).isEqualTo(500);
            await()
                .atMost(30, SECONDS)
                .untilAsserted(() -> {
                    var traces = sessionTracesSince(since);
                    assertThat(traces).hasSize(1);
                    assertThat(traces.getFirst().getString("traceID")).isEqualTo(traceId);
                    assertThat(rootStatus(traces.getFirst())).isEqualTo("500");
                    assertThat(operationNames(traces.getFirst())).contains(POLICY_SPAN, ENDPOINT_SPAN);
                });
        } finally {
            undeployGenericEvent(session);
        }
    }

    @Test
    @DeployApi("/apis/v4/http/api-tracing.json")
    void should_report_status_499_for_a_request_its_client_aborted(final HttpClient httpClient) {
        // Given
        var session = session(List.of(), List.of(499));
        deployGenericEvent(session);
        try {
            var since = nowMicros();

            // When
            httpClient
                .rxRequest(HttpMethod.GET, "/test/slow")
                .flatMap(request -> request.idleTimeout(200).rxSend())
                .ignoreElement()
                .onErrorComplete()
                .blockingAwait();

            // Then
            await()
                .atMost(30, SECONDS)
                .untilAsserted(() -> {
                    var traces = sessionTracesSince(since);
                    assertThat(traces).hasSize(1);
                    assertThat(rootStatus(traces.getFirst())).isEqualTo("499");
                });
        } finally {
            undeployGenericEvent(session);
        }
    }

    private void awaitFirstSessionTrace(final long since) {
        await()
            .atMost(30, SECONDS)
            .untilAsserted(() -> assertThat(sessionTracesSince(since)).isNotEmpty());
    }

    private static int send(final HttpClient httpClient, final HttpMethod method, final String uri, final Map<String, String> headers) {
        return httpClient
            .rxRequest(method, uri)
            .flatMap(request -> {
                headers.forEach(request::putHeader);
                return request.rxSend();
            })
            .flatMap(response -> response.body().map(body -> response.statusCode()))
            .blockingGet();
    }

    private static GenericEvent session(final List<String> methods, final List<Integer> statuses) {
        var now = Instant.now();
        var payload = new JsonObject().put("apiId", API_ID).put("methods", methods).put("statuses", statuses);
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

    private List<JsonObject> sessionTracesSince(final long startMicros) throws Exception {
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
        return data == null
            ? List.of()
            : data
                .stream()
                .map(JsonObject.class::cast)
                .filter(trace -> sessionIds(trace).contains(SESSION_ID))
                .toList();
    }

    private static List<String> operationNames(final JsonObject trace) {
        return spans(trace)
            .stream()
            .map(span -> span.getString("operationName"))
            .toList();
    }

    private static JsonObject rootSpan(final JsonObject trace) {
        var serverSpans = spans(trace)
            .stream()
            .filter(span -> "server".equals(tag(span, "span.kind")))
            .toList();
        assertThat(serverSpans).as("spans with kind=server in trace %s", trace.getString("traceID")).hasSize(1);
        return serverSpans.getFirst();
    }

    private static String rootStatus(final JsonObject trace) {
        var root = rootSpan(trace);
        var status = tag(root, RESPONSE_STATUS_ATTRIBUTE);
        return status != null ? status : tag(root, OLD_RESPONSE_STATUS_ATTRIBUTE);
    }

    private static List<JsonObject> spans(final JsonObject trace) {
        return trace.getJsonArray("spans").stream().map(JsonObject.class::cast).toList();
    }

    private static String tag(final JsonObject span, final String key) {
        var tags = span.getJsonArray("tags");
        if (tags == null) {
            return null;
        }
        return tags
            .stream()
            .map(JsonObject.class::cast)
            .filter(tag -> key.equals(tag.getString("key")))
            .map(tag -> String.valueOf(tag.getValue("value")))
            .findFirst()
            .orElse(null);
    }

    private static List<String> sessionIds(final JsonObject trace) {
        var processes = trace.getJsonObject("processes");
        return spans(trace)
            .stream()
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
