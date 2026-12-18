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

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.gravitee.apim.gateway.tests.sdk.AbstractGatewayTest;
import io.gravitee.apim.gateway.tests.sdk.annotations.DeployApi;
import io.gravitee.apim.gateway.tests.sdk.annotations.GatewayTest;
import io.gravitee.apim.gateway.tests.sdk.configuration.GatewayConfigurationBuilder;
import io.gravitee.apim.gateway.tests.sdk.connector.EndpointBuilder;
import io.gravitee.apim.gateway.tests.sdk.connector.EntrypointBuilder;
import io.gravitee.apim.gateway.tests.sdk.parameters.GatewayDynamicConfig;
import io.gravitee.apim.gateway.tests.sdk.policy.PolicyBuilder;
import io.gravitee.apim.integration.tests.fake.LiveSessionBodyPolicies;
import io.gravitee.apim.integration.tests.tracing.OtlpHttpCollector.LogRecord;
import io.gravitee.apim.integration.tests.tracing.OtlpHttpCollector.Span;
import io.gravitee.definition.model.v4.Api;
import io.gravitee.gateway.api.genericevent.GenericEvent;
import io.gravitee.gateway.reactor.ReactableApi;
import io.gravitee.plugin.endpoint.EndpointConnectorPlugin;
import io.gravitee.plugin.endpoint.http.proxy.HttpProxyEndpointConnectorFactory;
import io.gravitee.plugin.entrypoint.EntrypointConnectorPlugin;
import io.gravitee.plugin.entrypoint.http.proxy.HttpProxyEntrypointConnectorFactory;
import io.gravitee.plugin.policy.PolicyPlugin;
import io.gravitee.runtime.overlay.definition.tracing.TracingPayload;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpClient;
import io.vertx.core.http.HttpClientResponse;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.HttpServer;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * A gateway whose live sessions send each body as one log, in front of a backend that answers in two chunks.
 */
@GatewayTest
@DeployApi(
    {
        "/apis/v4/http/livesession/api-live-session-bodies.json",
        "/apis/v4/http/livesession/api-live-session-bodies-redacted.json",
        "/apis/v4/http/livesession/api-live-session-bodies-redaction-failing.json",
        "/apis/v4/http/livesession/api-live-session-bodies-on-500.json",
    }
)
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LiveSessionBodyLogsIntegrationTest extends AbstractGatewayTest {

    private static final OtlpHttpCollector COLLECTOR = new OtlpHttpCollector();
    private static final List<String> REQUEST_CHUNKS = List.of("{\"from\":", "\"the client\"}");
    private static final List<String> RESPONSE_CHUNKS = List.of("{\"answer\":", "\"from the backend\"}");
    private static final String REASON = "gravitee.live_session.body.not_captured_reason";
    private static final String HEADERS_ONLY = "headers-only";

    // The instance is shared by the tests: startBackend creates these again for each of them.
    private Vertx vertxForTest;
    private HttpClient client;
    private final List<GenericEvent> sessions = List.of(
        session("live-session-bodies", ""),
        session("live-session-bodies-redacted", ""),
        session("live-session-bodies-redaction-failing", ""),
        session("live-session-bodies-on-500", ",\"statuses\":[500]")
    );
    private HttpServer backend;
    private static int backendPort;
    private CompletableFuture<Void> backendGotFirstChunk;
    private CompletableFuture<Void> clientGotFirstChunk;
    private CompletableFuture<String> backendGot;
    private boolean backendWaitsForTheClient;

    @Override
    protected void configureGateway(final GatewayConfigurationBuilder configuration) {
        COLLECTOR.start();
        configuration
            .set("services.opentelemetry.enabled", "true")
            .set("services.opentelemetry.exporter.endpoint", "http://localhost:" + COLLECTOR.port())
            .set("services.opentelemetry.exporter.logsEndpoint", COLLECTOR.logsEndpoint())
            .set("services.opentelemetry.exporter.protocol", "http/protobuf");
    }

    @Override
    public void configureApi(final ReactableApi<?> api, final Class<?> definitionClass) {
        if (api.getDefinition() instanceof Api definition) {
            if (backendPort == 0) {
                backendPort = getAvailablePort();
            }
            updateEndpointsPort(definition, backendPort);
        }
    }

    @Override
    public void configureEntrypoints(final Map<String, EntrypointConnectorPlugin<?, ?>> entrypoints) {
        entrypoints.putIfAbsent("http-proxy", EntrypointBuilder.build("http-proxy", HttpProxyEntrypointConnectorFactory.class));
    }

    @Override
    public void configureEndpoints(final Map<String, EndpointConnectorPlugin<?, ?>> endpoints) {
        endpoints.putIfAbsent("http-proxy", EndpointBuilder.build("http-proxy", HttpProxyEndpointConnectorFactory.class));
    }

    @Override
    public void configurePolicies(final Map<String, PolicyPlugin> policies) {
        policies.put("headers-only", PolicyBuilder.build("headers-only", LiveSessionBodyPolicies.HeadersOnly.class));
        policies.put("read-body", PolicyBuilder.build("read-body", LiveSessionBodyPolicies.ReadBody.class));
        policies.put("change-body", PolicyBuilder.build("change-body", LiveSessionBodyPolicies.ChangeBody.class));
        policies.put("change-on-chunks", PolicyBuilder.build("change-on-chunks", LiveSessionBodyPolicies.ChangeOnChunks.class));
        policies.put("change-stream", PolicyBuilder.build("change-stream", LiveSessionBodyPolicies.ChangeStream.class));
    }

    @BeforeEach
    void startBackend() throws Exception {
        COLLECTOR.spans.clear();
        COLLECTOR.logs.clear();
        vertxForTest = Vertx.vertx();
        client = vertxForTest.createHttpClient();
        backendGotFirstChunk = new CompletableFuture<>();
        clientGotFirstChunk = new CompletableFuture<>();
        backendGot = new CompletableFuture<>();
        backendWaitsForTheClient = false;
        backend = vertxForTest
            .createHttpServer()
            .requestHandler(request -> {
                var received = Buffer.buffer();
                request.handler(chunk -> {
                    received.appendBuffer(chunk);
                    backendGotFirstChunk.complete(null);
                });
                request.endHandler(end -> {
                    backendGot.complete(received.toString());
                    var response = request
                        .response()
                        .setStatusCode(request.path().endsWith("/fail") ? 500 : 200)
                        .setChunked(true)
                        .putHeader("Content-Type", "application/json");
                    response.write(RESPONSE_CHUNKS.get(0));
                    if (backendWaitsForTheClient) {
                        clientGotFirstChunk.thenRun(() -> response.end(RESPONSE_CHUNKS.get(1)));
                    } else {
                        response.end(RESPONSE_CHUNKS.get(1));
                    }
                });
            })
            .listen(backendPort)
            .toCompletionStage()
            .toCompletableFuture()
            .get(10, TimeUnit.SECONDS);
        sessions.forEach(this::deployGenericEvent);
    }

    @AfterEach
    void stopBackend() {
        sessions.forEach(this::undeployGenericEvent);
        vertxForTest.close().toCompletionStage().toCompletableFuture().join();
    }

    @AfterAll
    static void stopCollector() {
        COLLECTOR.stop();
    }

    @ParameterizedTest
    @ValueSource(strings = { "headers-only", "read-body" })
    void should_send_once_a_body_the_policy_does_not_change(final String policy, final GatewayDynamicConfig.HttpConfig gateway)
        throws Exception {
        // When
        String received = call(gateway, policy, false);

        // Then
        String request = String.join("", REQUEST_CHUNKS);
        String response = String.join("", RESPONSE_CHUNKS);
        assertThat(backendGot).isCompletedWithValue(request);
        assertThat(received).isEqualTo(response);
        awaitTrace(2);

        String requestId = bodyId("REQUEST policy-" + policy, "gravitee.policy.pre", "request");
        assertThat(bodyId("REQUEST policy-" + policy, "gravitee.policy.post", "request")).isEqualTo(requestId);
        assertThat(bodyId("endpoint-invoker", "gravitee.endpoint.request", "request")).isEqualTo(requestId);
        assertBody(requestId, request, "REQUEST policy-" + policy);

        String responseId = bodyId("Response phase", "gravitee.endpoint.response", "response");
        assertThat(bodyId("RESPONSE policy-" + policy, "gravitee.policy.pre", "response")).isEqualTo(responseId);
        assertThat(bodyId("RESPONSE policy-" + policy, "gravitee.policy.post", "response")).isEqualTo(responseId);
        assertBody(responseId, response, "Response phase");
    }

    @ParameterizedTest
    @ValueSource(strings = { "change-body", "change-on-chunks", "change-stream" })
    void should_send_the_body_before_and_after_the_policy_that_changes_it(
        final String policy,
        final GatewayDynamicConfig.HttpConfig gateway
    ) throws Exception {
        // When
        String received = call(gateway, policy, false);

        // Then
        String request = String.join("", REQUEST_CHUNKS);
        String response = String.join("", RESPONSE_CHUNKS);
        assertThat(backendGot).isCompletedWithValue(request.toUpperCase(Locale.ROOT));
        assertThat(received).isEqualTo(response.toUpperCase(Locale.ROOT));
        awaitTrace(4);

        assertBody(bodyId("REQUEST policy-" + policy, "gravitee.policy.pre", "request"), request, "REQUEST policy-" + policy);
        String requestId = bodyId("REQUEST policy-" + policy, "gravitee.policy.post", "request");
        assertBody(requestId, request.toUpperCase(Locale.ROOT), "REQUEST policy-" + policy);
        assertThat(bodyId("endpoint-invoker", "gravitee.endpoint.request", "request")).isEqualTo(requestId);

        String backendId = bodyId("Response phase", "gravitee.endpoint.response", "response");
        assertBody(backendId, response, "Response phase");
        assertThat(bodyId("RESPONSE policy-" + policy, "gravitee.policy.pre", "response")).isEqualTo(backendId);
        assertBody(
            bodyId("RESPONSE policy-" + policy, "gravitee.policy.post", "response"),
            response.toUpperCase(Locale.ROOT),
            "RESPONSE policy-" + policy
        );
    }

    /**
     * Each side only goes on once the other end has its first chunk: a gateway that buffers never answers.
     */
    @ParameterizedTest
    @ValueSource(strings = { "headers-only", "change-stream" })
    void should_keep_streaming_both_ways(final String policy, final GatewayDynamicConfig.HttpConfig gateway) throws Exception {
        backendWaitsForTheClient = true;

        String received = call(gateway, policy, true);

        assertThat(received).isEqualToIgnoringCase(String.join("", RESPONSE_CHUNKS));
        assertThat(backendGot.join()).isEqualToIgnoringCase(String.join("", REQUEST_CHUNKS));
        awaitTrace("change-stream".equals(policy) ? 4 : 2);
    }

    @Test
    void should_mask_a_secret_that_spans_two_chunks(final GatewayDynamicConfig.HttpConfig gateway) throws Exception {
        // When
        String received = callPath(gateway, "/bodies-redacted/headers-only", false);

        // Then
        assertThat(received).isEqualTo(String.join("", RESPONSE_CHUNKS));
        assertThat(backendGot).isCompletedWithValue(String.join("", REQUEST_CHUNKS));
        awaitTrace(2);
        assertBody(
            bodyId("REQUEST policy-" + HEADERS_ONLY, "gravitee.policy.pre", "request"),
            "{\"from\":\"[REDACTED]\"}",
            "REQUEST policy-" + HEADERS_ONLY
        );
        assertBody(bodyId("Response phase", "gravitee.endpoint.response", "response"), "{\"answer\":\"[REDACTED]\"}", "Response phase");
    }

    @Test
    void should_not_send_a_body_a_rule_fails_on_and_leave_the_call_alone(final GatewayDynamicConfig.HttpConfig gateway) throws Exception {
        // Given: the repeated group of the rule exhausts the stack
        String request = "xy".repeat(100_000);

        // When
        String received = callPath(gateway, "/bodies-redaction-failing/headers-only", Map.of(), request);

        // Then
        assertThat(received).isEqualTo(String.join("", RESPONSE_CHUNKS));
        assertThat(backendGot).isCompletedWithValue(request);
        awaitTrace(2);
        var log = COLLECTOR.bodyLog(bodyId("endpoint-invoker", "gravitee.endpoint.request", "request"));
        assertThat(log.body()).isEmpty();
        assertThat(log.attributes()).containsEntry(REASON, "redaction_failed");
    }

    /**
     * Nothing being sent cannot be awaited: the call to drop goes first, then one to keep.
     */
    @Test
    void should_send_only_the_bodies_of_the_calls_whose_status_is_listed(final GatewayDynamicConfig.HttpConfig gateway) throws Exception {
        // When
        callPath(gateway, "/bodies-on-500/headers-only", Map.of(), "dropped");
        callPath(gateway, "/bodies-on-500/headers-only/fail", Map.of(), "kept");

        // Then
        awaitTrace(2);
        assertThat(COLLECTOR.logs).extracting(LogRecord::body).containsExactlyInAnyOrder("kept", String.join("", RESPONSE_CHUNKS));
        assertBody(bodyId("REQUEST policy-" + HEADERS_ONLY, "gravitee.policy.pre", "request"), "kept", "REQUEST policy-" + HEADERS_ONLY);
    }

    @Test
    void should_send_no_body_for_a_call_that_is_not_sampled(final GatewayDynamicConfig.HttpConfig gateway) throws Exception {
        // When
        callPath(
            gateway,
            "/bodies/headers-only",
            Map.of("traceparent", "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-00"),
            "not sampled"
        );
        callPath(gateway, "/bodies/headers-only", Map.of(), "sampled");

        // Then
        awaitTrace(2);
        assertThat(COLLECTOR.logs).extracting(LogRecord::body).containsExactlyInAnyOrder("sampled", String.join("", RESPONSE_CHUNKS));
    }

    @Test
    void should_say_the_body_of_an_aborted_call_was_interrupted(final GatewayDynamicConfig.HttpConfig gateway) {
        // Given: the backend never ends its answer
        backendWaitsForTheClient = true;
        var gotFirstChunk = new CompletableFuture<Void>();

        // When
        client
            .request(HttpMethod.POST, gateway.httpPort(), "localhost", "/bodies/headers-only")
            .compose(request -> request.putHeader("Content-Type", "application/json").send("request"))
            .onSuccess(response ->
                response.handler(chunk -> {
                    gotFirstChunk.complete(null);
                    response.request().connection().close();
                })
            );

        // Then
        assertThat(gotFirstChunk).succeedsWithin(Duration.ofSeconds(10));
        awaitTrace(2);
        var log = COLLECTOR.bodyLog(bodyId("Response phase", "gravitee.endpoint.response", "response"));
        assertThat(log.body()).isEmpty();
        assertThat(log.attributes()).containsEntry(REASON, "interrupted");
    }

    private static GenericEvent session(final String apiId, final String filters) {
        return new GenericEvent(
            TracingPayload.KIND,
            "session-" + apiId,
            "DEFAULT",
            "DEFAULT",
            Instant.now().plus(Duration.ofHours(1)),
            Instant.now(),
            "{\"apiId\":\"" + apiId + "\",\"includeBodies\":true" + filters + "}"
        );
    }

    private String call(final GatewayDynamicConfig.HttpConfig gateway, final String policy, final boolean clientWaitsForTheBackend)
        throws Exception {
        return callPath(gateway, "/bodies/" + policy, clientWaitsForTheBackend);
    }

    private String callPath(final GatewayDynamicConfig.HttpConfig gateway, final String path, final boolean clientWaitsForTheBackend)
        throws Exception {
        return client
            .request(HttpMethod.POST, gateway.httpPort(), "localhost", path)
            .compose(request -> {
                request.setChunked(true).putHeader("Content-Type", "application/json");
                request.write(REQUEST_CHUNKS.get(0));
                if (clientWaitsForTheBackend) {
                    backendGotFirstChunk.thenRun(() -> request.end(REQUEST_CHUNKS.get(1)));
                } else {
                    request.end(REQUEST_CHUNKS.get(1));
                }
                return request.response();
            })
            .compose((HttpClientResponse response) -> {
                assertThat(response.statusCode()).isEqualTo(200);
                var received = Buffer.buffer();
                response.handler(chunk -> {
                    received.appendBuffer(chunk);
                    clientGotFirstChunk.complete(null);
                });
                return response.end().map(end -> received.toString());
            })
            .toCompletionStage()
            .toCompletableFuture()
            .get(10, TimeUnit.SECONDS);
    }

    private String callPath(
        final GatewayDynamicConfig.HttpConfig gateway,
        final String path,
        final Map<String, String> headers,
        final String body
    ) throws Exception {
        return client
            .request(HttpMethod.POST, gateway.httpPort(), "localhost", path)
            .compose(request -> {
                request.putHeader("Content-Type", "application/json");
                headers.forEach(request::putHeader);
                return request.send(body);
            })
            .compose(HttpClientResponse::body)
            .map(Buffer::toString)
            .toCompletionStage()
            .toCompletableFuture()
            .get(10, TimeUnit.SECONDS);
    }

    private static void awaitTrace(final int expectedLogs) {
        await()
            .atMost(30, TimeUnit.SECONDS)
            .untilAsserted(() -> {
                assertThat(COLLECTOR.logs).hasSizeGreaterThanOrEqualTo(expectedLogs);
                assertThat(COLLECTOR.spans).extracting(Span::name).contains("Response phase", "endpoint-invoker");
            });
        // A body sent twice could come in a later message
        await()
            .during(Duration.ofSeconds(1))
            .atMost(5, TimeUnit.SECONDS)
            .untilAsserted(() -> assertThat(COLLECTOR.logs).hasSize(expectedLogs));
        assertThat(COLLECTOR.spans)
            .flatExtracting(Span::events)
            .allSatisfy(event -> assertThat(event.attributes()).doesNotContainKeys("http.request.body", "http.response.body"));
    }

    private static Span span(final String name) {
        return COLLECTOR.spans
            .stream()
            .filter(span -> span.name().equals(name))
            .findFirst()
            .orElseThrow(() -> new AssertionError("No span " + name + " in " + COLLECTOR.spans.stream().map(Span::name).toList()));
    }

    private static String bodyId(final String span, final String event, final String side) {
        return span(span)
            .events()
            .stream()
            .filter(candidate -> candidate.name().equals(event))
            .map(candidate -> candidate.attributes().get("http." + side + ".body.id"))
            .findFirst()
            .orElseThrow(() -> new AssertionError("No event " + event + " on " + span));
    }

    private static void assertBody(final String bodyId, final String content, final String spanName) {
        LogRecord log = COLLECTOR.bodyLog(bodyId);
        assertThat(log.body()).isEqualTo(content);
        assertThat(log.attributes()).containsKey("gravitee.api.id").doesNotContainKey(REASON);
        assertThat(log.spanId()).isEqualTo(span(spanName).spanId());
        assertThat(log.traceId()).isEqualTo(span(spanName).traceId());
    }
}
