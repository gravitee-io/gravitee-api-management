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
package io.gravitee.gateway.reactive.handlers.api.v4;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.gravitee.definition.model.v4.ApiType;
import io.gravitee.definition.model.v4.analytics.Analytics;
import io.gravitee.definition.model.v4.analytics.tracing.Tracing;
import io.gravitee.definition.model.v4.listener.Listener;
import io.gravitee.definition.model.v4.listener.http.HttpListener;
import io.gravitee.definition.model.v4.listener.tcp.TcpListener;
import io.gravitee.node.opentelemetry.configuration.OpenTelemetryConfiguration;
import java.util.List;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ApiTracerCreatorTest {

    private final OpenTelemetryConfiguration openTelemetryConfiguration = mock(OpenTelemetryConfiguration.class);

    @Nested
    class SupportsLiveSessions {

        @Test
        void should_support_an_http_proxy_api_when_gateway_traces_are_on() {
            // Given
            when(openTelemetryConfiguration.isTracesEnabled()).thenReturn(true);

            // When / Then
            assertThat(
                ApiTracerCreator.supportsLiveSessions(api(ApiType.PROXY, new HttpListener(), false), openTelemetryConfiguration)
            ).isTrue();
            assertThat(
                ApiTracerCreator.supportsLiveSessions(api(ApiType.PROXY, new HttpListener(), true), openTelemetryConfiguration)
            ).isTrue();
        }

        @Test
        void should_not_support_an_http_proxy_api_when_gateway_traces_are_off() {
            // Given
            when(openTelemetryConfiguration.isTracesEnabled()).thenReturn(false);

            // When / Then
            assertThat(
                ApiTracerCreator.supportsLiveSessions(api(ApiType.PROXY, new HttpListener(), false), openTelemetryConfiguration)
            ).isFalse();
        }

        @Test
        void should_not_support_an_api_of_another_type() {
            // Given
            when(openTelemetryConfiguration.isTracesEnabled()).thenReturn(true);

            // When / Then
            assertThat(
                ApiTracerCreator.supportsLiveSessions(api(ApiType.LLM_PROXY, new HttpListener(), false), openTelemetryConfiguration)
            ).isFalse();
            assertThat(
                ApiTracerCreator.supportsLiveSessions(api(ApiType.MESSAGE, new HttpListener(), false), openTelemetryConfiguration)
            ).isFalse();
        }

        @Test
        void should_not_support_a_proxy_api_without_http_listener() {
            // Given
            when(openTelemetryConfiguration.isTracesEnabled()).thenReturn(true);

            // When / Then
            assertThat(
                ApiTracerCreator.supportsLiveSessions(api(ApiType.PROXY, new TcpListener(), false), openTelemetryConfiguration)
            ).isFalse();
        }
    }

    static Api api(final ApiType type, final Listener listener, final boolean traced) {
        var tracing = new Tracing();
        tracing.setEnabled(traced);
        var analytics = new Analytics();
        analytics.setEnabled(true);
        analytics.setTracing(tracing);
        var definition = new io.gravitee.definition.model.v4.Api();
        definition.setId("api-1");
        definition.setType(type);
        definition.setListeners(List.of(listener));
        definition.setAnalytics(analytics);
        return new Api(definition);
    }
}
