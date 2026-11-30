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
package io.gravitee.apim.integration.tests.runtimeoverlay;

import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.ok;
import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.apim.gateway.tests.sdk.AbstractGatewayTest;
import io.gravitee.apim.gateway.tests.sdk.annotations.DeployApi;
import io.gravitee.apim.gateway.tests.sdk.annotations.GatewayTest;
import io.gravitee.apim.gateway.tests.sdk.connector.EndpointBuilder;
import io.gravitee.apim.gateway.tests.sdk.connector.EntrypointBuilder;
import io.gravitee.apim.gateway.tests.sdk.policy.PolicyBuilder;
import io.gravitee.apim.integration.tests.fake.RuntimeOverlaysToHeaderPolicy;
import io.gravitee.gateway.api.genericevent.GenericEvent;
import io.gravitee.plugin.endpoint.EndpointConnectorPlugin;
import io.gravitee.plugin.endpoint.http.proxy.HttpProxyEndpointConnectorFactory;
import io.gravitee.plugin.entrypoint.EntrypointConnectorPlugin;
import io.gravitee.plugin.entrypoint.http.proxy.HttpProxyEntrypointConnectorFactory;
import io.gravitee.plugin.policy.PolicyPlugin;
import io.gravitee.runtime.overlay.definition.tracing.TracingPayload;
import io.vertx.core.http.HttpMethod;
import io.vertx.rxjava3.core.http.HttpClient;
import io.vertx.rxjava3.core.http.HttpClientRequest;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * Runtime overlays published, updated and removed from a test reach the requests of a deployed API, read by a policy
 * through the {@link io.gravitee.gateway.api.runtimeoverlay.RuntimeOverlayRegistry} port as a plugin would.
 */
@GatewayTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@DeployApi({ "/apis/v4/http/runtimeoverlay/api-runtime-overlay-1.json", "/apis/v4/http/runtimeoverlay/api-runtime-overlay-2.json" })
class RuntimeOverlayOnRequestsIntegrationTest extends AbstractGatewayTest {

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
        policies.putIfAbsent(
            RuntimeOverlaysToHeaderPolicy.ID,
            PolicyBuilder.build(RuntimeOverlaysToHeaderPolicy.ID, RuntimeOverlaysToHeaderPolicy.class)
        );
    }

    @BeforeEach
    void stub_backend() {
        wiremock.stubFor(get(anyUrl()).willReturn(ok("response from backend")));
    }

    @Test
    void should_expose_no_overlay_when_none_is_published(HttpClient client) {
        // When
        var overlays = activeOverlaysSeenBy(client, "/runtime-overlay-1");

        // Then
        assertThat(overlays).isNull();
    }

    @Test
    void should_expose_a_published_overlay_to_the_requests_of_its_api(HttpClient client) {
        // Given
        deployGenericEvent(tracing("session-published", "api-runtime-overlay-1", Instant.now()));

        // When
        var onTargetedApi = activeOverlaysSeenBy(client, "/runtime-overlay-1");
        var onOtherApi = activeOverlaysSeenBy(client, "/runtime-overlay-2");

        // Then
        assertThat(onTargetedApi).isEqualTo("session-published");
        assertThat(onOtherApi).isNull();
    }

    @Test
    void should_move_an_overlay_updated_with_another_api(HttpClient client) {
        // Given
        var publishedAt = Instant.now();
        deployGenericEvent(tracing("session-moved", "api-runtime-overlay-1", publishedAt));
        assertThat(activeOverlaysSeenBy(client, "/runtime-overlay-1")).isEqualTo("session-moved");

        // When
        deployGenericEvent(tracing("session-moved", "api-runtime-overlay-2", publishedAt.plusSeconds(1)));

        // Then
        assertThat(activeOverlaysSeenBy(client, "/runtime-overlay-1")).isNull();
        assertThat(activeOverlaysSeenBy(client, "/runtime-overlay-2")).isEqualTo("session-moved");
    }

    @Test
    void should_stop_exposing_a_removed_overlay(HttpClient client) {
        // Given
        var event = tracing("session-removed", "api-runtime-overlay-1", Instant.now());
        deployGenericEvent(event);
        assertThat(activeOverlaysSeenBy(client, "/runtime-overlay-1")).isEqualTo("session-removed");

        // When
        undeployGenericEvent(event);

        // Then
        assertThat(activeOverlaysSeenBy(client, "/runtime-overlay-1")).isNull();
    }

    private static GenericEvent tracing(String id, String apiId, Instant updatedAt) {
        return new GenericEvent(
            TracingPayload.KIND,
            id,
            "DEFAULT",
            "DEFAULT",
            updatedAt.plus(Duration.ofHours(1)),
            updatedAt,
            "{\"apiId\":\"" + apiId + "\"}"
        );
    }

    private static String activeOverlaysSeenBy(HttpClient client, String path) {
        var response = client
            .rxRequest(HttpMethod.GET, path)
            .flatMap(HttpClientRequest::rxSend)
            .map(r -> new SeenResponse(r.statusCode(), Optional.ofNullable(r.getHeader(RuntimeOverlaysToHeaderPolicy.HEADER_NAME))))
            .test()
            .awaitDone(10, TimeUnit.SECONDS)
            .assertComplete()
            .values()
            .get(0);

        assertThat(response.status()).isEqualTo(200);
        return response.overlays().orElse(null);
    }

    private record SeenResponse(int status, Optional<String> overlays) {}
}
