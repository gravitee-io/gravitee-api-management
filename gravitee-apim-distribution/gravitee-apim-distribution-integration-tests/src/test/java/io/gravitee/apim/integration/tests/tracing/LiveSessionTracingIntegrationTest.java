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
import static io.gravitee.apim.integration.tests.plan.PlanHelper.APPLICATION_ID;
import static io.gravitee.apim.integration.tests.plan.PlanHelper.PLAN_APIKEY_ID;
import static io.gravitee.apim.integration.tests.plan.PlanHelper.configurePlans;
import static io.gravitee.apim.integration.tests.plan.PlanHelper.createSubscription;
import static io.gravitee.gateway.reactive.api.policy.SecurityToken.TokenType.API_KEY;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import io.gravitee.apim.gateway.tests.sdk.AbstractGatewayTest;
import io.gravitee.apim.gateway.tests.sdk.annotations.DeployApi;
import io.gravitee.apim.gateway.tests.sdk.annotations.GatewayTest;
import io.gravitee.apim.gateway.tests.sdk.configuration.GatewayConfigurationBuilder;
import io.gravitee.apim.gateway.tests.sdk.connector.EndpointBuilder;
import io.gravitee.apim.gateway.tests.sdk.connector.EntrypointBuilder;
import io.gravitee.apim.gateway.tests.sdk.policy.PolicyBuilder;
import io.gravitee.apim.integration.tests.fake.LatencyPolicy;
import io.gravitee.definition.model.v4.Api;
import io.gravitee.definition.model.v4.analytics.tracing.MaskingType;
import io.gravitee.definition.model.v4.analytics.tracing.TracingMaskingStrategy;
import io.gravitee.definition.model.v4.analytics.tracing.TracingRedactionConfig;
import io.gravitee.definition.model.v4.analytics.tracing.TracingRedactionRule;
import io.gravitee.gateway.api.genericevent.GenericEvent;
import io.gravitee.gateway.api.service.ApiKey;
import io.gravitee.gateway.api.service.ApiKeyService;
import io.gravitee.gateway.api.service.SubscriptionService;
import io.gravitee.gateway.reactor.ReactableApi;
import io.gravitee.plugin.endpoint.EndpointConnectorPlugin;
import io.gravitee.plugin.endpoint.http.proxy.HttpProxyEndpointConnectorFactory;
import io.gravitee.plugin.entrypoint.EntrypointConnectorPlugin;
import io.gravitee.plugin.entrypoint.http.proxy.HttpProxyEntrypointConnectorFactory;
import io.gravitee.plugin.policy.PolicyPlugin;
import io.gravitee.policy.apikey.ApiKeyPolicy;
import io.gravitee.policy.apikey.ApiKeyPolicyInitializer;
import io.gravitee.policy.apikey.configuration.ApiKeyPolicyConfiguration;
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
import java.util.Optional;
import java.util.Set;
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
    private static final String API_KEY_API_ID = "my-api-key-api-v4";
    private static final String PROPAGATED_API_KEY_API_ID = "my-api-key-propagated-api-v4";
    private static final String API_KEY_VALUE = "fake-live-session-api-key";
    private static final String TOKEN_VALUE = "fake-live-session-token";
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
        policies.put(
            "api-key",
            PolicyBuilder.build("api-key", ApiKeyPolicy.class, ApiKeyPolicyConfiguration.class, ApiKeyPolicyInitializer.class)
        );
    }

    @Override
    public void configureApi(ReactableApi<?> api, Class<?> definitionClass) {
        if (api.getDefinition() instanceof Api apiDefinition && API_KEY_API_ID.equals(apiDefinition.getId())) {
            configurePlans(apiDefinition, Set.of("api-key"));
            var redaction = new TracingRedactionConfig();
            redaction.setRules(
                List.of(tokenRule("http.target"), tokenRule("gravitee.attribute.request.original-url"), tokenRule("http.url"))
            );
            apiDefinition.getAnalytics().getTracing().setRedaction(redaction);
        }
        if (api.getDefinition() instanceof Api apiDefinition && PROPAGATED_API_KEY_API_ID.equals(apiDefinition.getId())) {
            configurePlans(apiDefinition, Set.of("api-key"));
            apiDefinition.getPlans().getFirst().getSecurity().setConfiguration("{\"propagateApiKey\":true}");
        }
    }

    private static TracingRedactionRule tokenRule(String attribute) {
        var strategy = new TracingMaskingStrategy();
        strategy.setType(MaskingType.FULL);
        var rule = new TracingRedactionRule();
        rule.setAttributeNamePattern(attribute);
        rule.setMaskingStrategy(strategy);
        rule.setValuePattern("[?&]token=(?<redact>[^&#]+)");
        return rule;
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
    @DeployApi("/apis/v4/http/api-tracing-api-key.json")
    void should_mask_the_api_key_context_attribute_during_a_session(HttpClient httpClient) {
        // Given
        givenAnApiKeySubscription();
        wiremock.stubFor(post("/endpoint").willReturn(ok("response from backend")));
        var session = session("session-api-key", API_KEY_API_ID);
        deployGenericEvent(session);
        try {
            var since = nowMicros();

            // When
            httpClient
                .rxRequest(HttpMethod.POST, "/test-api-key")
                .flatMap(request -> request.putHeader("X-Gravitee-Api-Key", API_KEY_VALUE).rxSend("body request"))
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
                    var traces = tracesSince(API_KEY_API_ID, since);
                    assertThat(traces).hasSize(1);
                    var logs = logs(span(traces.getFirst(), POLICY_SPAN));
                    assertThat(fieldValues(logs, "gravitee.attribute.api-key")).isNotEmpty().containsOnly("[REDACTED]");
                    assertThat(traces.getFirst().encode()).doesNotContain(API_KEY_VALUE);
                });
        } finally {
            undeployGenericEvent(session);
        }
    }

    @Test
    @DeployApi("/apis/v4/http/api-tracing-api-key.json")
    void should_mask_the_api_key_and_a_query_parameter_masked_by_an_api_rule_in_the_url_attributes_during_a_session(HttpClient httpClient) {
        // Given
        givenAnApiKeySubscription();
        wiremock.stubFor(post(urlPathEqualTo("/endpoint")).willReturn(ok("response from backend")));
        var session = session("session-api-key-query", API_KEY_API_ID);
        deployGenericEvent(session);
        try {
            var since = nowMicros();

            // When
            httpClient
                .rxRequest(HttpMethod.POST, "/test-api-key?foo=bar&api-key=" + API_KEY_VALUE + "&token=" + TOKEN_VALUE)
                .flatMap(request -> request.rxSend("body request"))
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
                    var traces = tracesSince(API_KEY_API_ID, since);
                    assertThat(traces).hasSize(1);
                    assertThat(tagValues(traces.getFirst(), "http.target")).containsExactly(
                        "/test-api-key?foo=bar&api-key=[REDACTED]&token=[REDACTED]"
                    );
                    var logs = logs(span(traces.getFirst(), POLICY_SPAN));
                    assertThat(fieldValues(logs, "gravitee.attribute.request.original-url"))
                        .isNotEmpty()
                        .allSatisfy(url -> assertThat(url).endsWith("/test-api-key?foo=bar&api-key=[REDACTED]&token=[REDACTED]"));
                    assertThat(traces.getFirst().encode()).doesNotContain(API_KEY_VALUE).doesNotContain(TOKEN_VALUE);
                });
        } finally {
            undeployGenericEvent(session);
        }
    }

    @Test
    @DeployApi("/apis/v4/http/api-tracing-api-key-propagated.json")
    void should_mask_the_propagated_api_key_query_parameter_in_the_backend_url_during_a_session(HttpClient httpClient) {
        // Given
        givenAnApiKeySubscription(PROPAGATED_API_KEY_API_ID);
        wiremock.stubFor(post(urlPathEqualTo("/endpoint")).willReturn(ok("response from backend")));
        var session = session("session-api-key-propagated", PROPAGATED_API_KEY_API_ID);
        deployGenericEvent(session);
        try {
            var since = nowMicros();

            // When
            httpClient
                .rxRequest(HttpMethod.POST, "/test-api-key-propagated?foo=bar&api-key=" + API_KEY_VALUE)
                .flatMap(request -> request.rxSend("body request"))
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
                    var traces = tracesSince(PROPAGATED_API_KEY_API_ID, since);
                    assertThat(traces).hasSize(1);
                    assertThat(tagValues(traces.getFirst(), "http.url"))
                        .isNotEmpty()
                        .allSatisfy(url -> assertThat(url).endsWith("/endpoint?foo=bar&api-key=[REDACTED]"));
                    assertThat(traces.getFirst().encode()).doesNotContain(API_KEY_VALUE);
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

    private void givenAnApiKeySubscription() {
        givenAnApiKeySubscription(API_KEY_API_ID);
    }

    private void givenAnApiKeySubscription(String apiId) {
        var apiKey = new ApiKey();
        apiKey.setApi(apiId);
        apiKey.setApplication(APPLICATION_ID);
        apiKey.setSubscription("subscription-id");
        apiKey.setPlan(PLAN_APIKEY_ID);
        apiKey.setKey(API_KEY_VALUE);
        when(getBean(ApiKeyService.class).getByApiAndKey(any(), any())).thenReturn(Optional.of(apiKey));
        when(
            getBean(SubscriptionService.class).getByApiAndSecurityToken(
                eq(apiId),
                argThat(
                    securityToken ->
                        securityToken.getTokenType().equals(API_KEY.name()) && securityToken.getTokenValue().equals(API_KEY_VALUE)
                ),
                eq(PLAN_APIKEY_ID)
            )
        ).thenReturn(Optional.of(createSubscription(apiId, PLAN_APIKEY_ID, false)));
    }

    private static GenericEvent session(String id) {
        return session(id, API_ID);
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
            "{\"apiId\":\"" + apiId + "\"}"
        );
    }

    private static long nowMicros() {
        return ChronoUnit.MICROS.between(Instant.EPOCH, Instant.now());
    }

    private List<JsonObject> tracesSince(long startMicros) throws Exception {
        return tracesSince(API_ID, startMicros);
    }

    private List<JsonObject> tracesSince(String apiId, long startMicros) throws Exception {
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

    private static List<String> tagValues(JsonObject trace, String key) {
        return trace
            .getJsonArray("spans")
            .stream()
            .map(JsonObject.class::cast)
            .flatMap(span -> span.getJsonArray("tags").stream().map(JsonObject.class::cast))
            .filter(tag -> key.equals(tag.getString("key")))
            .map(tag -> tag.getString("value"))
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
