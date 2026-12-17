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

import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.definition.model.v4.Api;
import io.gravitee.definition.model.v4.analytics.Analytics;
import io.gravitee.gateway.api.buffer.Buffer;
import io.gravitee.gateway.api.http.HttpHeaderNames;
import io.gravitee.gateway.env.GatewayConfiguration;
import io.gravitee.gateway.reactive.api.ListenerType;
import io.gravitee.gateway.reactive.api.context.ContextAttributes;
import io.gravitee.gateway.reactive.api.context.InternalContextAttributes;
import io.gravitee.gateway.reactive.api.context.TlsSession;
import io.gravitee.gateway.reactive.core.context.HttpExecutionContextInternal;
import io.gravitee.gateway.reactive.core.context.HttpRequestInternal;
import io.gravitee.gateway.reactive.core.processor.Processor;
import io.gravitee.gateway.reactive.core.tls.TlsCapturePolicy;
import io.gravitee.gateway.reactive.core.tls.TlsCaptureRegistry;
import io.gravitee.gateway.reactive.core.tls.TlsMetrics;
import io.gravitee.gateway.reactor.ReactableApi;
import io.gravitee.reporter.api.v4.metric.Metrics;
import io.gravitee.reporter.api.v4.metric.NoopMetrics;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.Flowable;

/**
 * @author Guillaume LAMIRAND (guillaume.lamirand at graviteesource.com)
 * @author GraviteeSource Team
 */
public class MetricsProcessor implements Processor {

    private final GatewayConfiguration gatewayConfiguration;
    private final boolean notFoundAnalyticsEnabled;
    private final TlsCaptureRegistry tlsCaptureRegistry;

    public MetricsProcessor(final GatewayConfiguration gatewayConfiguration) {
        this(gatewayConfiguration, false, TlsCaptureRegistry.disabled());
    }

    public MetricsProcessor(final GatewayConfiguration gatewayConfiguration, final boolean notFoundAnalyticsEnabled) {
        this(gatewayConfiguration, notFoundAnalyticsEnabled, TlsCaptureRegistry.disabled());
    }

    public MetricsProcessor(
        final GatewayConfiguration gatewayConfiguration,
        final boolean notFoundAnalyticsEnabled,
        final TlsCaptureRegistry tlsCaptureRegistry
    ) {
        this.gatewayConfiguration = gatewayConfiguration;
        this.notFoundAnalyticsEnabled = notFoundAnalyticsEnabled;
        this.tlsCaptureRegistry = tlsCaptureRegistry != null ? tlsCaptureRegistry : TlsCaptureRegistry.disabled();
    }

    @Override
    public String getId() {
        return "processor-metrics";
    }

    @Override
    public Completable execute(final HttpExecutionContextInternal ctx) {
        return Completable.fromRunnable(() -> prepareMetrics(ctx, isAnalyticsEnabled(ctx)));
    }

    private void prepareMetrics(final HttpExecutionContextInternal ctx, final boolean enabled) {
        Metrics.MetricsBuilder<?, ?> metricsBuilder = Metrics.builder();
        if (enabled) {
            final ListenerType listenerType = ctx.getInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_LISTENER_TYPE);
            HttpRequestInternal request = ctx.request();
            if (request != null) {
                // VertxTcpRequest.remoteAddress() includes ":port", while Elasticsearch maps remote-address as type "ip".
                // Strip any IPv6 "%zone" scope suffix consistently with VertxTcpRequest.localAddress().
                final String remoteAddress = listenerType == ListenerType.TCP && request.originalHost() != null
                    ? stripIpv6Zone(request.originalHost())
                    : request.remoteAddress();
                metricsBuilder
                    .timestamp(request.timestamp())
                    // Monotonic counterpart of the timestamp, taken when the request arrived: durations are derived
                    // from it, the wall clock being reserved for indexing.
                    .requestStartNs(request.timestampNs())
                    .requestId(request.id())
                    .transactionId(request.transactionId())
                    .clientIdentifier(request.clientIdentifier())
                    .httpMethod(request.method())
                    .localAddress(request.localAddress())
                    .remoteAddress(remoteAddress)
                    .host(request.host())
                    .uri(request.uri())
                    .pathInfo(request.pathInfo());

                // The context falls back to a NoOpTracer when tracing is off: its trace id is empty, and an
                // empty string indexed as a correlation key correlates nothing.
                var tracer = ctx.getTracer();
                String traceId = tracer.traceId();
                if (traceId != null && !traceId.isEmpty()) {
                    // This processor runs in the pre-processor chain, where the only open span is the one the
                    // dispatcher created, so the reported span id is always the request's root span — never a
                    // policy or endpoint span opened later on.
                    metricsBuilder.traceId(traceId).spanId(tracer.spanId());
                }

                if (request.headers() != null) {
                    metricsBuilder.userAgent(request.headers().get(HttpHeaderNames.USER_AGENT));
                }

                Flowable<Buffer> chunks = request.chunks();
                if (chunks != null) {
                    request.chunks(
                        request
                            .chunks()
                            .doOnNext(buffer ->
                                ctx.metrics().setRequestContentLength(ctx.metrics().getRequestContentLength() + buffer.length())
                            )
                    );
                }
            } else {
                metricsBuilder.timestamp(System.currentTimeMillis());
            }

            // Set gateway tenant
            gatewayConfiguration.tenant().ifPresent(metricsBuilder::tenant);

            // Set gateway zone
            gatewayConfiguration.zone().ifPresent(metricsBuilder::zone);
            final Metrics metrics = metricsBuilder.enabled(true).build();
            final String environmentId = resolveEnvironmentId(ctx);
            ctx.setInternalAttribute(TlsCaptureRegistry.CONTEXT_ATTRIBUTE, tlsCaptureRegistry);
            if (environmentId != null && !environmentId.isBlank()) {
                ctx.setInternalAttribute(TlsCapturePolicy.ENVIRONMENT_ATTRIBUTE, environmentId);
            }
            final TlsCapturePolicy tlsCapturePolicy = tlsCaptureRegistry.policyFor(environmentId);
            ctx.setInternalAttribute(TlsCapturePolicy.CONTEXT_ATTRIBUTE, tlsCapturePolicy);
            if (request != null && tlsCapturePolicy.enabled() && listenerType != ListenerType.SUBSCRIPTION) {
                final TlsSession tlsSession = request.tlsSession();
                if (tlsSession != null && tlsSession.isSSLConnection()) {
                    TlsMetrics.inbound(metrics, tlsSession, tlsCapturePolicy.includeCertificateMetadata());
                } else if (tlsCapturePolicy.includePlainHttp() && listenerType != ListenerType.TCP) {
                    TlsMetrics.inboundPlainHttp(metrics);
                }
            }
            ctx.metrics(metrics);
        } else {
            ctx.metrics(new NoopMetrics());
        }
    }

    private boolean isAnalyticsEnabled(final HttpExecutionContextInternal ctx) {
        ReactableApi<?> reactableApi = ctx.getInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_REACTABLE_API);
        if (reactableApi != null) {
            DefinitionVersion definitionVersion = reactableApi.getDefinitionVersion();
            if (definitionVersion == DefinitionVersion.V2) {
                return true;
            } else if (definitionVersion == DefinitionVersion.V4) {
                Api apiV4 = (Api) reactableApi.getDefinition();
                Analytics analytics = apiV4.getAnalytics();
                return analytics != null && analytics.isEnabled();
            }
        }
        return notFoundAnalyticsEnabled;
    }

    private static String stripIpv6Zone(final String host) {
        final int zoneIndex = host.indexOf('%');
        return zoneIndex != -1 ? host.substring(0, zoneIndex) : host;
    }

    private String resolveEnvironmentId(final HttpExecutionContextInternal ctx) {
        String environmentId = ctx.getAttribute(ContextAttributes.ATTR_ENVIRONMENT);
        if (environmentId != null && !environmentId.isBlank()) {
            return environmentId;
        }
        ReactableApi<?> reactableApi = ctx.getInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_REACTABLE_API);
        return reactableApi != null ? reactableApi.getEnvironmentId() : null;
    }
}
