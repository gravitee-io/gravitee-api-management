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

import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.ok;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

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
import io.gravitee.policy.transformheaders.TransformHeadersPolicy;
import io.gravitee.policy.transformheaders.configuration.TransformHeadersPolicyConfiguration;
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
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * A live session on an API deployed with analytics disabled: its requests are fully traced while the session lasts, and
 * not at all outside of it. A request sent without session before the session one is the sentinel proving that absence.
 */
@GatewayTest
@DeploySharedPolicyGroups({ "/sharedpolicygroups/spg-untraced-api.json" })
@DeployOrganization(organization = "/organizations/organization-untraced-api.json", apis = { "/apis/v4/http/api-untraced.json" })
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LiveSessionUntracedApiIntegrationTest extends AbstractGatewayTest {

    private static final JaegerTestContainer container = new JaegerTestContainer();

    private static final String API_ID = "my-untraced-api-v4";
    private static final String API_POLICY_SPAN = "REQUEST policy-latency";
    private static final String SHARED_POLICY_GROUP_SPAN = "REQUEST policy-shared-policy-group-policy";
    private static final String SHARED_POLICY_GROUP_INNER_POLICY_SPAN = "REQUEST policy-transform-headers";
    private static final String ORGANIZATION_POLICY_SPAN = "REQUEST policy-add-header";
    private static final String INVOKER_SPAN = "endpoint-invoker";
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
        policies.put("add-header", PolicyBuilder.build("add-header", AddHeaderPolicy.class));
        policies.put(
            "transform-headers",
            PolicyBuilder.build("transform-headers", TransformHeadersPolicy.class, TransformHeadersPolicyConfiguration.class)
        );
    }

    @Test
    void should_trace_the_requests_of_a_session_only(HttpClient httpClient) {
        // Given
        wiremock.stubFor(get("/endpoint").willReturn(ok("response from backend")));
        var since = nowMicros();
        sendRequest(httpClient);
        var session = session("session-untraced-api");

        // When
        deployGenericEvent(session);
        try {
            sendRequest(httpClient);

            // Then
            await()
                .during(6, SECONDS)
                .atMost(40, SECONDS)
                .untilAsserted(() -> {
                    var traces = tracesSince(since);
                    assertThat(traces).hasSize(1);
                    var trace = traces.getFirst();
                    assertThat(rootSpans(trace)).hasSize(1);
                    assertThat(operationNames(trace)).contains(
                        "Request phase",
                        "Response phase",
                        API_POLICY_SPAN,
                        SHARED_POLICY_GROUP_SPAN,
                        SHARED_POLICY_GROUP_INNER_POLICY_SPAN,
                        ORGANIZATION_POLICY_SPAN,
                        INVOKER_SPAN
                    );
                    assertThat(operationNames(trace))
                        .filteredOn(name -> name.startsWith("REQUEST flow ("))
                        .anyMatch(name -> name.contains("organization"))
                        .anyMatch(name -> name.contains("api"));
                    assertThat(operationNames(trace)).anyMatch(name -> name.startsWith("REQUEST Security ("));
                    assertThat(logs(span(trace, API_POLICY_SPAN))).isNotEmpty();
                    assertThat(sessionIds(trace)).isNotEmpty().containsOnly("session-untraced-api");
                });
        } finally {
            undeployGenericEvent(session);
        }
    }

    @Test
    void should_stop_tracing_once_the_session_ended(HttpClient httpClient) {
        // Given
        wiremock.stubFor(get("/endpoint").willReturn(ok("response from backend")));
        var first = session("session-untraced-api-first");
        deployGenericEvent(first);
        sendRequest(httpClient);
        undeployGenericEvent(first);
        var since = nowMicros();
        sendRequest(httpClient);
        var second = session("session-untraced-api-second");

        // When
        deployGenericEvent(second);
        try {
            sendRequest(httpClient);

            // Then
            await()
                .during(6, SECONDS)
                .atMost(40, SECONDS)
                .untilAsserted(() -> {
                    var traces = tracesSince(since);
                    assertThat(traces).hasSize(1);
                    assertThat(operationNames(traces.getFirst())).contains(API_POLICY_SPAN);
                });
        } finally {
            undeployGenericEvent(second);
        }
    }

    private static void sendRequest(HttpClient httpClient) {
        httpClient
            .rxRequest(HttpMethod.GET, "/untraced")
            .flatMap(request -> request.rxSend())
            .flatMapPublisher(response -> {
                assertThat(response.statusCode()).isEqualTo(200);
                return response.toFlowable();
            })
            .test()
            .awaitDone(30, SECONDS)
            .assertComplete()
            .assertNoErrors();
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

    private static List<JsonObject> spans(JsonObject trace) {
        return trace.getJsonArray("spans").stream().map(JsonObject.class::cast).toList();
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

    private static List<String> operationNames(JsonObject trace) {
        return spans(trace)
            .stream()
            .map(span -> span.getString("operationName"))
            .toList();
    }

    private static List<JsonObject> rootSpans(JsonObject trace) {
        return spans(trace)
            .stream()
            .filter(span -> span.getJsonArray("references") == null || span.getJsonArray("references").isEmpty())
            .toList();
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
}
