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
import static com.github.tomakehurst.wiremock.client.WireMock.ok;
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
import io.gravitee.apim.integration.tests.fake.AddHeaderPolicy;
import io.gravitee.apim.integration.tests.fake.LatencyPolicy;
import io.gravitee.apim.integration.tests.fake.ReadBodyThenInterruptPolicy;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * The step name on every policy span, and the identity of the shared policy group on the span of its step, for the API,
 * organization and shared policy group policies.
 */
@GatewayTest
@DeploySharedPolicyGroups({ "/sharedpolicygroups/spg-step-identity.json", "/sharedpolicygroups/spg-step-identity-rejecting.json" })
@DeployOrganization(
    organization = "/organizations/organization-step-identity.json",
    apis = {
        "/apis/v4/http/livesession/api-step-identity.json",
        "/apis/v4/http/livesession/api-step-identity-untraced.json",
        "/apis/v4/http/livesession/api-step-identity-rejecting.json",
        "/apis/v4/http/livesession/api-step-identity-skipped.json",
    }
)
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class PolicySpanIdentityIntegrationTest extends AbstractGatewayTest {

    private static final JaegerTestContainer container = new JaegerTestContainer();

    private static final String API_ID = "my-step-identity-api-v4";
    private static final String UNTRACED_API_ID = "my-step-identity-untraced-api-v4";
    private static final String REJECTING_API_ID = "my-step-identity-rejecting-api-v4";
    private static final String SKIPPED_API_ID = "my-step-identity-skipped-api-v4";
    private static final String ORGANIZATION_POLICY_SPAN = "REQUEST policy-add-header";
    private static final String SHARED_POLICY_GROUP_SPAN = "REQUEST policy-shared-policy-group-policy";
    private static final String SHARED_POLICY_GROUP_INNER_POLICY_SPAN = "REQUEST policy-transform-headers";
    private static final String API_POLICY_SPAN = "REQUEST policy-latency";
    private static final String POLICY_NAME = "gravitee.policy.name";
    private static final String POLICY_DESCRIPTION = "gravitee.policy.description";
    private static final String SHARED_POLICY_GROUP_ID = "gravitee.shared_policy_group.id";
    private static final String SHARED_POLICY_GROUP_NAME = "gravitee.shared_policy_group.name";
    private static final String SHARED_POLICY_GROUP_VERSION = "gravitee.shared_policy_group.version";

    @AfterAll
    static void stop() {
        container.stop();
    }

    @BeforeEach
    void setUp() {
        wiremock.stubFor(WireMock.any(anyUrl()).willReturn(ok("response from backend")));
    }

    @Override
    protected void configureGateway(final GatewayConfigurationBuilder gatewayConfigurationBuilder) {
        container.start();
        gatewayConfigurationBuilder
            .set("services.opentelemetry.enabled", "true")
            .set("services.opentelemetry.exporter.endpoint", "http://localhost:" + container.getCollectorGrpcPort())
            .set("services.opentelemetry.exporter.protocol", "grpc")
            .set("services.opentelemetry.verbose", "true");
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
        policies.put("read-body-then-interrupt", PolicyBuilder.build("read-body-then-interrupt", ReadBodyThenInterruptPolicy.class));
        policies.put(
            "transform-headers",
            PolicyBuilder.build("transform-headers", TransformHeadersPolicy.class, TransformHeadersPolicyConfiguration.class)
        );
    }

    @Test
    void should_identify_each_step_without_its_description_when_the_tracing_is_not_verbose(HttpClient httpClient) {
        // Given
        var since = nowMicros();

        // When
        send(httpClient, "/step-identity");

        // Then
        await()
            .atMost(40, SECONDS)
            .untilAsserted(() -> {
                var trace = singleTrace(API_ID, since);
                assertStepIdentity(trace);
                assertThat(spans(trace)).allSatisfy(span -> assertThat(tags(span)).doesNotContainKey(POLICY_DESCRIPTION));
            });
    }

    @Test
    void should_identify_each_step_with_its_description_during_a_session(HttpClient httpClient) {
        // Given
        var since = nowMicros();
        var session = session("session-step-identity", API_ID);
        deployGenericEvent(session);
        try {
            // When
            send(httpClient, "/step-identity");

            // Then
            await()
                .atMost(40, SECONDS)
                .untilAsserted(() -> {
                    var trace = singleTrace(API_ID, since);
                    assertStepIdentity(trace);
                    assertThat(tags(span(trace, SHARED_POLICY_GROUP_SPAN))).containsEntry(POLICY_DESCRIPTION, "Checks the caller");
                    assertThat(tags(span(trace, API_POLICY_SPAN))).containsEntry(POLICY_DESCRIPTION, "Slows the call down");
                });
        } finally {
            undeployGenericEvent(session);
        }
    }

    @Test
    void should_identify_each_step_of_an_api_deployed_without_tracing_during_a_session(HttpClient httpClient) {
        // Given
        var since = nowMicros();
        var session = session("session-step-identity-untraced", UNTRACED_API_ID);
        deployGenericEvent(session);
        try {
            // When
            send(httpClient, "/step-identity-untraced");

            // Then
            await()
                .atMost(40, SECONDS)
                .untilAsserted(() -> assertStepIdentity(singleTrace(UNTRACED_API_ID, since)));
        } finally {
            undeployGenericEvent(session);
        }
    }

    @Test
    void should_identify_a_shared_policy_group_that_rejects_the_call(HttpClient httpClient) {
        // Given
        var since = nowMicros();

        // When
        send(httpClient, "/step-identity-rejecting", 400);

        // Then
        await()
            .atMost(40, SECONDS)
            .untilAsserted(() -> {
                var trace = singleTrace(REJECTING_API_ID, since);
                assertThat(tags(span(trace, SHARED_POLICY_GROUP_SPAN)))
                    .containsEntry(POLICY_NAME, "Run the rejecting checks")
                    .containsEntry(SHARED_POLICY_GROUP_ID, "spg-step-identity-rejecting")
                    .containsEntry(SHARED_POLICY_GROUP_NAME, "Rejecting checks")
                    .containsEntry(SHARED_POLICY_GROUP_VERSION, "1");
                assertThat(tags(span(trace, "REQUEST policy-read-body-then-interrupt"))).containsEntry(POLICY_NAME, "Reject the call");
            });
    }

    @Test
    void should_identify_a_shared_policy_group_skipped_by_its_condition(HttpClient httpClient) {
        // Given
        var since = nowMicros();

        // When
        send(httpClient, "/step-identity-skipped");

        // Then
        await()
            .atMost(40, SECONDS)
            .untilAsserted(() -> {
                var trace = singleTrace(SKIPPED_API_ID, since);
                assertThat(tags(span(trace, SHARED_POLICY_GROUP_SPAN)))
                    .containsEntry(POLICY_NAME, "Run the security checks on demand")
                    .containsEntry("gravitee.policy.trigger.executed", "false")
                    .containsEntry(SHARED_POLICY_GROUP_ID, "spg-step-identity")
                    .containsEntry(SHARED_POLICY_GROUP_NAME, "Security checks")
                    .containsEntry(SHARED_POLICY_GROUP_VERSION, "3");
                assertThat(spans(trace)).noneSatisfy(span ->
                    assertThat(span.getString("operationName")).isEqualTo(SHARED_POLICY_GROUP_INNER_POLICY_SPAN)
                );
            });
    }

    private static void assertStepIdentity(JsonObject trace) {
        assertThat(tags(span(trace, ORGANIZATION_POLICY_SPAN))).containsEntry(POLICY_NAME, "Add the organization header");
        assertThat(tags(span(trace, SHARED_POLICY_GROUP_SPAN)))
            .containsEntry(POLICY_NAME, "Run the security checks")
            .containsEntry(SHARED_POLICY_GROUP_ID, "spg-step-identity")
            .containsEntry(SHARED_POLICY_GROUP_NAME, "Security checks")
            .containsEntry(SHARED_POLICY_GROUP_VERSION, "3");
        var innerPolicySpan = span(trace, SHARED_POLICY_GROUP_INNER_POLICY_SPAN);
        assertThat(tags(innerPolicySpan))
            .containsEntry(POLICY_NAME, "Add the group header")
            .doesNotContainKeys(SHARED_POLICY_GROUP_ID, SHARED_POLICY_GROUP_NAME, SHARED_POLICY_GROUP_VERSION);
        assertThat(parentSpanId(innerPolicySpan)).isEqualTo(span(trace, SHARED_POLICY_GROUP_SPAN).getString("spanID"));
        assertThat(tags(span(trace, API_POLICY_SPAN)))
            .containsEntry(POLICY_NAME, "Wait a little")
            .doesNotContainKeys(SHARED_POLICY_GROUP_ID, SHARED_POLICY_GROUP_NAME, SHARED_POLICY_GROUP_VERSION);
    }

    private static void send(HttpClient httpClient, String path) {
        send(httpClient, path, 200);
    }

    private static void send(HttpClient httpClient, String path, int expectedStatus) {
        httpClient
            .rxRequest(HttpMethod.GET, path)
            .flatMap(request -> request.rxSend())
            .flatMapPublisher(response -> {
                assertThat(response.statusCode()).isEqualTo(expectedStatus);
                return response.toFlowable();
            })
            .test()
            .awaitDone(30, SECONDS)
            .assertComplete()
            .assertNoErrors();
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
            "{\"apiId\":\"" + apiId + "\",\"includeBodies\":false}"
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

    private static Map<String, String> tags(JsonObject span) {
        var tags = new LinkedHashMap<String, String>();
        var array = span.getJsonArray("tags");
        if (array != null) {
            array
                .stream()
                .map(JsonObject.class::cast)
                .forEach(tag -> tags.put(tag.getString("key"), String.valueOf(tag.getValue("value"))));
        }
        return tags;
    }

    private static String parentSpanId(JsonObject span) {
        return span
            .getJsonArray("references")
            .stream()
            .map(JsonObject.class::cast)
            .filter(reference -> "CHILD_OF".equals(reference.getString("refType")))
            .map(reference -> reference.getString("spanID"))
            .findFirst()
            .orElseThrow(() -> new AssertionError("No parent for span " + span.getString("operationName")));
    }
}
