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
package io.gravitee.gateway.reactive.reactor.processor.metrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.gravitee.definition.model.v4.Api;
import io.gravitee.definition.model.v4.analytics.Analytics;
import io.gravitee.gateway.env.GatewayConfiguration;
import io.gravitee.gateway.reactive.api.ListenerType;
import io.gravitee.gateway.reactive.api.context.InternalContextAttributes;
import io.gravitee.gateway.reactive.api.context.TlsSession;
import io.gravitee.gateway.reactive.api.tracing.Tracer;
import io.gravitee.gateway.reactive.core.tls.DefaultTlsCaptureRegistry;
import io.gravitee.gateway.reactive.core.tls.TlsCapturePolicy;
import io.gravitee.gateway.reactive.core.tls.TlsCaptureRegistry;
import io.gravitee.gateway.reactive.reactor.processor.AbstractProcessorTest;
import io.gravitee.gateway.reactor.ReactableApi;
import io.gravitee.node.vertx.ssl.TlsHandshakeInfo;
import io.gravitee.reporter.api.v4.metric.Metrics;
import io.gravitee.reporter.api.v4.metric.NoopMetrics;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import javax.net.ssl.SSLPeerUnverifiedException;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * @author Guillaume LAMIRAND (guillaume.lamirand at graviteesource.com)
 * @author GraviteeSource Team
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@ExtendWith(MockitoExtension.class)
class MetricsProcessorTest extends AbstractProcessorTest {

    @Mock
    private ReactableApi reactableApi;

    @Mock
    private GatewayConfiguration gatewayConfiguration;

    private MetricsProcessor metricsProcessor;

    @Nested
    class ApiV4 {

        @Test
        void should_enabled_metrics_when_api_v4_is_found_and_analytics_are_enabled() {
            // Given
            Api api = new Api();
            api.setAnalytics(new Analytics());
            when(reactableApi.getDefinitionVersion()).thenReturn(api.getDefinitionVersion());
            when(reactableApi.getDefinition()).thenReturn(api);
            ctx.setInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_REACTABLE_API, reactableApi);
            metricsProcessor = new MetricsProcessor(gatewayConfiguration, true);

            // When
            metricsProcessor.execute(ctx).test().assertComplete();

            // Then
            Metrics metrics = ctx.metrics();
            assertThat(metrics.isEnabled()).isTrue();
        }

        @Test
        void should_record_the_tls_key_exchange_of_the_client_connection() throws Exception {
            // Given
            Api api = new Api();
            api.setAnalytics(new Analytics());
            when(reactableApi.getDefinitionVersion()).thenReturn(api.getDefinitionVersion());
            when(reactableApi.getDefinition()).thenReturn(api);
            ctx.setInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_REACTABLE_API, reactableApi);
            final TlsSession tlsSession = mock(TlsSession.class);
            when(tlsSession.isSSLConnection()).thenReturn(true);
            when(tlsSession.getProtocol()).thenReturn("TLSv1.3");
            when(tlsSession.getPeerCertificates()).thenThrow(new SSLPeerUnverifiedException("no client certificate"));
            when(tlsSession.getValue(TlsHandshakeInfo.SESSION_KEY)).thenReturn(
                new TlsHandshakeInfo(List.of("X25519MLKEM768", "x25519"), List.of("X25519MLKEM768"), "X25519MLKEM768", false, null)
            );
            when(mockRequest.tlsSession()).thenReturn(tlsSession);
            metricsProcessor = new MetricsProcessor(gatewayConfiguration, true, TlsCaptureRegistry.alwaysEnabled());

            // When
            metricsProcessor.execute(ctx).test().assertComplete();

            // Then
            assertThat(ctx.metrics().keywordAdditionalMetrics())
                .containsEntry("keyword_tls_protocol", "TLSv1.3")
                .containsEntry("keyword_tls_group", "X25519MLKEM768")
                .containsEntry("keyword_tls_pqc-readiness", "ready");
        }

        @Test
        void should_fail_closed_when_constructed_without_tls_capture_registry() throws Exception {
            Api api = new Api();
            api.setAnalytics(new Analytics());
            when(reactableApi.getDefinitionVersion()).thenReturn(api.getDefinitionVersion());
            when(reactableApi.getDefinition()).thenReturn(api);
            ctx.setInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_REACTABLE_API, reactableApi);
            metricsProcessor = new MetricsProcessor(gatewayConfiguration, true);

            metricsProcessor.execute(ctx).test().assertComplete();

            assertThat(ctx.metrics().keywordAdditionalMetrics()).isNullOrEmpty();
            assertThat(ctx.metrics().boolAdditionalMetrics()).isNullOrEmpty();
            assertThat((TlsCapturePolicy) ctx.getInternalAttribute(TlsCapturePolicy.CONTEXT_ATTRIBUTE)).isEqualTo(
                TlsCapturePolicy.DISABLED
            );
        }

        @Test
        void should_record_plain_http_metric_on_a_plain_http_connection() {
            // Given
            Api api = new Api();
            api.setAnalytics(new Analytics());
            when(reactableApi.getDefinitionVersion()).thenReturn(api.getDefinitionVersion());
            when(reactableApi.getDefinition()).thenReturn(api);
            ctx.setInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_REACTABLE_API, reactableApi);
            final TlsSession tlsSession = mock(TlsSession.class);
            when(tlsSession.isSSLConnection()).thenReturn(false);
            when(mockRequest.tlsSession()).thenReturn(tlsSession);
            metricsProcessor = new MetricsProcessor(gatewayConfiguration, true, TlsCaptureRegistry.alwaysEnabled());

            // When
            metricsProcessor.execute(ctx).test().assertComplete();

            // Then
            assertThat(ctx.metrics().keywordAdditionalMetrics())
                .containsEntry("keyword_tls_protocol", "HTTP")
                .containsEntry("keyword_tls_pqc-readiness", "not-ready");
            assertThat(ctx.metrics().boolAdditionalMetrics()).containsEntry("bool_tls_offered-pqc", false);
        }

        @Test
        void should_skip_tls_metrics_when_capture_policy_is_disabled_for_environment() throws Exception {
            Api api = new Api();
            api.setAnalytics(new Analytics());
            when(reactableApi.getDefinitionVersion()).thenReturn(api.getDefinitionVersion());
            when(reactableApi.getDefinition()).thenReturn(api);
            when(reactableApi.getEnvironmentId()).thenReturn("env-off");
            ctx.setInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_REACTABLE_API, reactableApi);
            metricsProcessor = new MetricsProcessor(gatewayConfiguration, true, TlsCaptureRegistry.disabled());

            metricsProcessor.execute(ctx).test().assertComplete();

            assertThat(ctx.metrics().keywordAdditionalMetrics()).isNullOrEmpty();
            assertThat(ctx.metrics().boolAdditionalMetrics()).isNullOrEmpty();
            assertThat((TlsCapturePolicy) ctx.getInternalAttribute(TlsCapturePolicy.CONTEXT_ATTRIBUTE)).isEqualTo(
                TlsCapturePolicy.DISABLED
            );
        }

        @Test
        void should_skip_plain_http_metrics_when_plain_http_capture_is_disabled() {
            Api api = new Api();
            api.setAnalytics(new Analytics());
            when(reactableApi.getDefinitionVersion()).thenReturn(api.getDefinitionVersion());
            when(reactableApi.getDefinition()).thenReturn(api);
            when(reactableApi.getEnvironmentId()).thenReturn("DEFAULT");
            ctx.setInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_REACTABLE_API, reactableApi);
            final TlsSession tlsSession = mock(TlsSession.class);
            when(tlsSession.isSSLConnection()).thenReturn(false);
            when(mockRequest.tlsSession()).thenReturn(tlsSession);
            var registry = new DefaultTlsCaptureRegistry(Clock.systemUTC(), true, TlsCapturePolicy.DISABLED);
            registry.upsert("DEFAULT", new TlsCapturePolicy(true, false, true, null));
            metricsProcessor = new MetricsProcessor(gatewayConfiguration, true, registry);

            metricsProcessor.execute(ctx).test().assertComplete();

            assertThat(ctx.metrics().keywordAdditionalMetrics()).isNullOrEmpty();
            assertThat(ctx.metrics().boolAdditionalMetrics()).isNullOrEmpty();
        }

        @Test
        void should_strip_ipv6_zone_on_tcp_remote_address_and_record_inbound_tls() throws Exception {
            Api api = new Api();
            api.setAnalytics(new Analytics());
            when(reactableApi.getDefinitionVersion()).thenReturn(api.getDefinitionVersion());
            when(reactableApi.getDefinition()).thenReturn(api);
            ctx.setInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_REACTABLE_API, reactableApi);
            ctx.setInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_LISTENER_TYPE, ListenerType.TCP);
            final TlsSession tlsSession = mock(TlsSession.class);
            when(tlsSession.isSSLConnection()).thenReturn(true);
            when(tlsSession.getProtocol()).thenReturn("TLSv1.3");
            when(tlsSession.getPeerCertificates()).thenThrow(new SSLPeerUnverifiedException("no client certificate"));
            when(mockRequest.tlsSession()).thenReturn(tlsSession);
            when(mockRequest.originalHost()).thenReturn("fe80::1%eth0");
            metricsProcessor = new MetricsProcessor(gatewayConfiguration, true, TlsCaptureRegistry.alwaysEnabled());

            metricsProcessor.execute(ctx).test().assertComplete();

            assertThat(ctx.metrics().getRemoteAddress()).isEqualTo("fe80::1");
            assertThat(ctx.metrics().keywordAdditionalMetrics()).containsEntry("keyword_tls_protocol", "TLSv1.3");
        }

        @Test
        void should_not_record_plain_http_for_tcp_listener_without_tls_session() {
            Api api = new Api();
            api.setAnalytics(new Analytics());
            when(reactableApi.getDefinitionVersion()).thenReturn(api.getDefinitionVersion());
            when(reactableApi.getDefinition()).thenReturn(api);
            ctx.setInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_REACTABLE_API, reactableApi);
            ctx.setInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_LISTENER_TYPE, ListenerType.TCP);
            final TlsSession tlsSession = mock(TlsSession.class);
            when(tlsSession.isSSLConnection()).thenReturn(false);
            when(mockRequest.tlsSession()).thenReturn(tlsSession);
            when(mockRequest.originalHost()).thenReturn("192.0.2.10");
            metricsProcessor = new MetricsProcessor(gatewayConfiguration, true, TlsCaptureRegistry.alwaysEnabled());

            metricsProcessor.execute(ctx).test().assertComplete();

            assertThat(ctx.metrics().getRemoteAddress()).isEqualTo("192.0.2.10");
            assertThat(ctx.metrics().keywordAdditionalMetrics()).isNullOrEmpty();
            assertThat(ctx.metrics().boolAdditionalMetrics()).isNullOrEmpty();
        }

        @Test
        void should_not_record_inbound_plain_http_for_subscription_listener() {
            Api api = new Api();
            api.setAnalytics(new Analytics());
            when(reactableApi.getDefinitionVersion()).thenReturn(api.getDefinitionVersion());
            when(reactableApi.getDefinition()).thenReturn(api);
            ctx.setInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_REACTABLE_API, reactableApi);
            ctx.setInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_LISTENER_TYPE, ListenerType.SUBSCRIPTION);
            metricsProcessor = new MetricsProcessor(gatewayConfiguration, true, TlsCaptureRegistry.alwaysEnabled());

            metricsProcessor.execute(ctx).test().assertComplete();

            assertThat(ctx.metrics().keywordAdditionalMetrics()).isNullOrEmpty();
            assertThat(ctx.metrics().boolAdditionalMetrics()).isNullOrEmpty();
        }

        @Test
        void should_carry_over_the_request_monotonic_origin() {
            // Given
            Api api = new Api();
            api.setAnalytics(new Analytics());
            when(reactableApi.getDefinitionVersion()).thenReturn(api.getDefinitionVersion());
            when(reactableApi.getDefinition()).thenReturn(api);
            ctx.setInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_REACTABLE_API, reactableApi);
            final long requestTimestampNs = System.nanoTime();
            when(mockRequest.timestampNs()).thenReturn(requestTimestampNs);
            metricsProcessor = new MetricsProcessor(gatewayConfiguration, true);

            // When
            metricsProcessor.execute(ctx).test().assertComplete();

            // Then: this is the single seam that turns the monotonic path on. Drop it and the response time processor
            // silently falls back to the wall clock, leaving every *-ns field at -1 with nothing failing.
            assertThat(ctx.metrics().getRequestStartNs()).isEqualTo(requestTimestampNs);
        }

        @Test
        void should_return_noop_metrics_when_api_v4_is_found_and_analytics_are_disabled() {
            // Given
            Api api = new Api();
            Analytics analytics = new Analytics();
            analytics.setEnabled(false);
            api.setAnalytics(analytics);
            when(reactableApi.getDefinitionVersion()).thenReturn(api.getDefinitionVersion());
            when(reactableApi.getDefinition()).thenReturn(api);
            ctx.setInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_REACTABLE_API, reactableApi);
            metricsProcessor = new MetricsProcessor(gatewayConfiguration, true);

            // When
            metricsProcessor.execute(ctx).test().assertComplete();

            // Then
            Metrics metrics = ctx.metrics();
            assertThat(metrics.isEnabled()).isFalse();
            assertThat(metrics).isInstanceOf(NoopMetrics.class);
        }

        @Test
        void should_set_tenant_and_zone() {
            // Given
            Api api = new Api();
            api.setAnalytics(new Analytics());
            when(reactableApi.getDefinitionVersion()).thenReturn(api.getDefinitionVersion());
            when(reactableApi.getDefinition()).thenReturn(api);
            ctx.setInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_REACTABLE_API, reactableApi);
            metricsProcessor = new MetricsProcessor(gatewayConfiguration, true);

            when(gatewayConfiguration.tenant()).thenReturn(Optional.of("TENANT"));
            when(gatewayConfiguration.zone()).thenReturn(Optional.of("ZONE"));

            // When
            metricsProcessor.execute(ctx).test().assertComplete();

            // Then
            Metrics metrics = ctx.metrics();
            assertThat(metrics.getTenant()).isEqualTo("TENANT");
            assertThat(metrics.getZone()).isEqualTo("ZONE");
        }

        @Test
        void should_not_set_tenant_and_zone_when_analytics_are_disabled() {
            // Given
            Api api = new Api();
            Analytics analytics = new Analytics();
            analytics.setEnabled(false);
            api.setAnalytics(analytics);
            when(reactableApi.getDefinitionVersion()).thenReturn(api.getDefinitionVersion());
            when(reactableApi.getDefinition()).thenReturn(api);
            ctx.setInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_REACTABLE_API, reactableApi);
            metricsProcessor = new MetricsProcessor(gatewayConfiguration, true);

            // When
            metricsProcessor.execute(ctx).test().assertComplete();

            // Then
            Metrics metrics = ctx.metrics();
            assertThat(metrics.getTenant()).isNull();
            assertThat(metrics.getZone()).isNull();
        }

        @Test
        void should_set_trace_id_and_span_id_from_tracer() {
            // Given
            Api api = new Api();
            api.setAnalytics(new Analytics());
            when(reactableApi.getDefinitionVersion()).thenReturn(api.getDefinitionVersion());
            when(reactableApi.getDefinition()).thenReturn(api);
            ctx.setInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_REACTABLE_API, reactableApi);
            Tracer mockTracer = mock(Tracer.class);
            when(mockTracer.traceId()).thenReturn("4bf92f3577b34da6a3ce929d0e0e4736");
            when(mockTracer.spanId()).thenReturn("00f067aa0ba902b7");
            ctx.tracer(mockTracer);
            metricsProcessor = new MetricsProcessor(gatewayConfiguration, true);

            // When
            metricsProcessor.execute(ctx).test().assertComplete();

            // Then
            Metrics metrics = ctx.metrics();
            assertThat(metrics.getTraceId()).isEqualTo("4bf92f3577b34da6a3ce929d0e0e4736");
            assertThat(metrics.getSpanId()).isEqualTo("00f067aa0ba902b7");
        }

        @Test
        void should_not_set_trace_id_and_span_id_when_tracing_is_disabled() {
            // Given
            Api api = new Api();
            api.setAnalytics(new Analytics());
            when(reactableApi.getDefinitionVersion()).thenReturn(api.getDefinitionVersion());
            when(reactableApi.getDefinition()).thenReturn(api);
            ctx.setInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_REACTABLE_API, reactableApi);
            Tracer noopTracer = mock(Tracer.class);
            when(noopTracer.traceId()).thenReturn("");
            ctx.tracer(noopTracer);
            metricsProcessor = new MetricsProcessor(gatewayConfiguration, true);

            // When
            metricsProcessor.execute(ctx).test().assertComplete();

            // Then
            Metrics metrics = ctx.metrics();
            assertThat(metrics.getTraceId()).isNull();
            assertThat(metrics.getSpanId()).isNull();
        }
    }

    @Nested
    class ApiV2 {

        @Test
        void should_enabled_metrics_when_api_v2_is_found_and_analytics_are_enabled() {
            // Given
            io.gravitee.definition.model.Api api = new io.gravitee.definition.model.Api();
            when(reactableApi.getDefinitionVersion()).thenReturn(api.getDefinitionVersion());
            ctx.setInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_REACTABLE_API, reactableApi);
            metricsProcessor = new MetricsProcessor(gatewayConfiguration, true);

            // When
            metricsProcessor.execute(ctx).test().assertComplete();

            // Then
            Metrics metrics = ctx.metrics();
            assertThat(metrics.isEnabled()).isTrue();
        }

        @Test
        void should_set_tenant_and_zone() {
            // Given
            io.gravitee.definition.model.Api api = new io.gravitee.definition.model.Api();
            when(reactableApi.getDefinitionVersion()).thenReturn(api.getDefinitionVersion());
            ctx.setInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_REACTABLE_API, reactableApi);
            metricsProcessor = new MetricsProcessor(gatewayConfiguration, true);

            when(gatewayConfiguration.tenant()).thenReturn(Optional.of("TENANT"));
            when(gatewayConfiguration.zone()).thenReturn(Optional.of("ZONE"));

            // When
            metricsProcessor.execute(ctx).test().assertComplete();

            // Then
            Metrics metrics = ctx.metrics();
            assertThat(metrics.getTenant()).isEqualTo("TENANT");
            assertThat(metrics.getZone()).isEqualTo("ZONE");
        }
    }

    @Nested
    class NotFoundApi {

        @Test
        void should_enabled_metrics_when_no_api_found_and_analytics_are_enabled() {
            // Given
            metricsProcessor = new MetricsProcessor(gatewayConfiguration, true);

            // When
            metricsProcessor.execute(ctx).test().assertComplete();

            // Then
            Metrics metrics = ctx.metrics();
            assertThat(metrics.isEnabled()).isTrue();
        }

        @Test
        void should_return_noop_metrics_when_no_api_found_and_analytics_are_disabled() {
            // Given
            metricsProcessor = new MetricsProcessor(gatewayConfiguration, false);

            // When
            metricsProcessor.execute(ctx).test().assertComplete();

            // Then
            Metrics metrics = ctx.metrics();
            assertThat(metrics.isEnabled()).isFalse();
            assertThat(metrics).isInstanceOf(NoopMetrics.class);
        }

        @Test
        void should_set_tenant_and_zone() {
            // Given
            metricsProcessor = new MetricsProcessor(gatewayConfiguration, true);

            when(gatewayConfiguration.tenant()).thenReturn(Optional.of("TENANT"));
            when(gatewayConfiguration.zone()).thenReturn(Optional.of("ZONE"));

            // When
            metricsProcessor.execute(ctx).test().assertComplete();

            // Then
            Metrics metrics = ctx.metrics();
            assertThat(metrics.getTenant()).isEqualTo("TENANT");
            assertThat(metrics.getZone()).isEqualTo("ZONE");
        }
    }
}
