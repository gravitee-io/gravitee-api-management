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
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.ok;
import static com.github.tomakehurst.wiremock.client.WireMock.patch;
import static com.github.tomakehurst.wiremock.client.WireMock.put;
import static com.github.tomakehurst.wiremock.client.WireMock.serverError;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.gravitee.apim.gateway.tests.sdk.AbstractGatewayTest;
import io.gravitee.apim.gateway.tests.sdk.annotations.DeployOrganization;
import io.gravitee.apim.gateway.tests.sdk.annotations.GatewayTest;
import io.gravitee.apim.gateway.tests.sdk.configuration.GatewayConfigurationBuilder;
import io.gravitee.apim.gateway.tests.sdk.connector.EndpointBuilder;
import io.gravitee.apim.gateway.tests.sdk.connector.EntrypointBuilder;
import io.gravitee.apim.gateway.tests.sdk.policy.PolicyBuilder;
import io.gravitee.apim.integration.tests.fake.AddHeaderPolicy;
import io.gravitee.apim.integration.tests.fake.LatencyPolicy;
import io.gravitee.apim.integration.tests.fake.ThrowingPolicy;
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
import io.vertx.rxjava3.core.http.HttpClientRequest;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * A live session filtered on the status of a request that times out or fails: the request phase and the organization
 * response flow, which runs after the cut, are exported with the request wherever it was cut.
 */
@GatewayTest
@DeployOrganization(
    organization = "/organizations/organization-timeout.json",
    apis = { "/apis/v4/http/livesession/api-timeout.json", "/apis/v4/http/livesession/api-endpoint-timeout.json" }
)
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LiveSessionTimeoutIntegrationTest extends AbstractGatewayTest {

    private static final JaegerTestContainer container = new JaegerTestContainer();

    private static final String API_ID = "my-timeout-api-v4";
    private static final String ENDPOINT_TIMEOUT_API_ID = "my-endpoint-timeout-api-v4";
    private static final String REQUEST_PHASE_SPAN = "Request phase";
    private static final String ORGANIZATION_FLOW_SPAN = "RESPONSE flow (organization-all-/)";
    private static final String ORGANIZATION_STEP_SPAN = "RESPONSE policy-add-header";
    private static final String SESSION_ID = "session-timeout";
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
            .set("http.requestTimeout", "2000")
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
        policies.put("throwing", PolicyBuilder.build("throwing", ThrowingPolicy.class));
    }

    @BeforeEach
    void stubBackend() {
        wiremock.stubFor(any(anyUrl()).willReturn(ok("response from backend")));
        wiremock.stubFor(patch(anyUrl()).willReturn(ok().withFixedDelay(5_000)));
        wiremock.stubFor(put(anyUrl()).willReturn(serverError()));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        {
            "a request step, POST, REQUEST policy-latency",
            "the backend call, PATCH, endpoint-invoker",
            "a response step, GET, RESPONSE policy-latency",
        }
    )
    void should_export_the_request_phase_and_the_organization_response_flow_of_a_request_the_gateway_cuts_during(
        final String cut,
        final String method,
        final String cutSpan,
        final HttpClient httpClient
    ) {
        assertExportedWithTheOrganizationResponseFlow(httpClient, API_ID, method, "/test-timeout", 504, cutSpan);
    }

    @Test
    void should_export_the_request_phase_and_the_organization_response_flow_of_a_request_whose_endpoint_times_out(
        final HttpClient httpClient
    ) {
        assertExportedWithTheOrganizationResponseFlow(
            httpClient,
            ENDPOINT_TIMEOUT_API_ID,
            "PATCH",
            "/test-endpoint-timeout",
            504,
            "endpoint-invoker"
        );
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({ "the backend, PUT, endpoint-invoker", "an API step, DELETE, REQUEST policy-throwing-policy" })
    void should_export_the_request_phase_and_the_organization_response_flow_of_a_request_failed_by(
        final String origin,
        final String method,
        final String failedSpan,
        final HttpClient httpClient
    ) {
        assertExportedWithTheOrganizationResponseFlow(httpClient, API_ID, method, "/test-timeout", 500, failedSpan);
    }

    private void assertExportedWithTheOrganizationResponseFlow(
        final HttpClient httpClient,
        final String apiId,
        final String method,
        final String uri,
        final int status,
        final String interruptedSpan
    ) {
        // Given
        var session = session(apiId, List.of(status));
        deployGenericEvent(session);
        try {
            var since = nowMicros();

            // When
            assertThat(send(httpClient, HttpMethod.valueOf(method), uri)).isEqualTo(status);

            // Then
            await()
                .atMost(30, SECONDS)
                .untilAsserted(() -> {
                    var traces = sessionTracesSince(apiId, since);
                    assertThat(traces).hasSize(1);
                    assertThat(rootStatus(traces.getFirst())).isEqualTo(String.valueOf(status));
                    assertThat(operationNames(traces.getFirst())).contains(
                        REQUEST_PHASE_SPAN,
                        interruptedSpan,
                        ORGANIZATION_FLOW_SPAN,
                        ORGANIZATION_STEP_SPAN
                    );
                });
        } finally {
            undeployGenericEvent(session);
        }
    }

    private static int send(final HttpClient httpClient, final HttpMethod method, final String uri) {
        return httpClient
            .rxRequest(method, uri)
            .flatMap(HttpClientRequest::rxSend)
            .flatMap(response -> response.body().map(body -> response.statusCode()))
            .blockingGet();
    }

    private static GenericEvent session(final String apiId, final List<Integer> statuses) {
        var now = Instant.now();
        var payload = new JsonObject().put("apiId", apiId).put("statuses", statuses);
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

    private List<JsonObject> sessionTracesSince(final String apiId, final long startMicros) throws Exception {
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
