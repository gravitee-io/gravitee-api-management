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

import io.gravitee.common.http.GraviteeHttpHeader;
import io.gravitee.gateway.api.runtimeoverlay.RuntimeOverlay;
import io.gravitee.gateway.api.runtimeoverlay.RuntimeOverlayKind;
import io.gravitee.gateway.handlers.api.runtimeoverlay.RuntimeOverlayContribution;
import io.gravitee.gateway.handlers.api.runtimeoverlay.RuntimeOverlayContributor;
import io.gravitee.gateway.handlers.api.runtimeoverlay.RuntimeOverlayKinds;
import io.gravitee.gateway.opentelemetry.TracingContext;
import io.gravitee.gateway.reactive.api.context.InternalContextAttributes;
import io.gravitee.node.api.Node;
import io.gravitee.node.api.opentelemetry.InstrumenterTracerFactory;
import io.gravitee.node.api.opentelemetry.redaction.MaskingStrategy;
import io.gravitee.node.api.opentelemetry.redaction.RedactionConfig;
import io.gravitee.node.api.opentelemetry.redaction.RedactionRule;
import io.gravitee.node.opentelemetry.OpenTelemetryFactory;
import io.gravitee.node.opentelemetry.configuration.OpenTelemetryConfiguration;
import io.gravitee.runtime.overlay.definition.tracing.TracingPayload;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Traces every request of an API under a live session, in verbose mode, with a tracer dedicated to the session.
 *
 * <p>The session forces verbose even when the gateway keeps it off, so the credentials carried by the verbose events
 * (credential headers, and the raw tokens the JWT and OAuth2 policies copy into context attributes) are always fully
 * masked. The session rules come before the API rules, as the first matching rule wins: a broad partial API rule cannot
 * unmask them.</p>
 *
 * <p>Known limitations:</p>
 * <ul>
 *     <li>the gateway rules ({@code services.opentelemetry.redactionRules}) still come first, as gravitee-node puts them
 *     ahead: a broad partial gateway rule wins over the session rules;</li>
 *     <li>other credentials stay in clear: an API key sent as a query parameter, API key headers declared by plans,
 *     other custom headers, and context attributes other than the policy tokens;</li>
 *     <li>the API processor chain spans are not added, as they are wired only for APIs deployed verbose;</li>
 *     <li>gravitee-node also applies the redaction rules to the resource attributes, so a rule with a short name such
 *     as {@code id} masks the session id, and the traces of the session can no longer be found by it.</li>
 * </ul>
 */
public class TracingRuntimeOverlayContributor implements RuntimeOverlayContributor<TracingPayload, Api> {

    /**
     * Resource attribute of the session tracer, carried by every span of a request captured by the session: the key
     * to search the traces of a live session by its id.
     */
    public static final String LIVE_SESSION_ID_ATTRIBUTE = "gravitee.live_session.id";

    private static final String REQUEST_HEADER = "http.request.header.";
    private static final String RESPONSE_HEADER = "http.response.header.";
    private static final List<String> POLICY_TOKEN_ATTRIBUTES = List.of("jwt.token", "oauth.token", "oauth.access_token");

    private final ApiTracerCreator apiTracerCreator;
    private final OpenTelemetryConfiguration openTelemetryConfiguration;
    private final RedactionConfig sessionRedaction;

    public TracingRuntimeOverlayContributor(
        final Node node,
        final OpenTelemetryFactory openTelemetryFactory,
        final List<InstrumenterTracerFactory> instrumenterTracerFactories,
        final OpenTelemetryConfiguration openTelemetryConfiguration,
        final String apiKeyHeader
    ) {
        this.apiTracerCreator = new ApiTracerCreator(node, openTelemetryFactory, instrumenterTracerFactories);
        this.openTelemetryConfiguration = openTelemetryConfiguration;
        this.sessionRedaction = sessionRedaction(apiKeyHeader);
    }

    private static RedactionConfig sessionRedaction(final String apiKeyHeader) {
        var requestHeaders = Stream.of(
            "authorization",
            "proxy-authorization",
            "cookie",
            GraviteeHttpHeader.X_GRAVITEE_API_KEY,
            apiKeyHeader
        ).map(header -> REQUEST_HEADER + header);
        var responseHeaders = Stream.of(RESPONSE_HEADER + "set-cookie");
        return new RedactionConfig(
            Stream.of(requestHeaders, responseHeaders, POLICY_TOKEN_ATTRIBUTES.stream())
                .flatMap(patterns -> patterns)
                .map(pattern -> new RedactionRule(pattern, MaskingStrategy.DEFAULT))
                .toList()
        );
    }

    @Override
    public RuntimeOverlayKind<TracingPayload> kind() {
        return RuntimeOverlayKinds.TRACING;
    }

    @Override
    public Class<Api> apiType() {
        return Api.class;
    }

    @Override
    public Optional<RuntimeOverlayContribution> contribute(final RuntimeOverlay<TracingPayload> overlay, final Api api) {
        // The registry asks every v4 API, but only the HTTP proxy reactor reads a contribution: no session tracer for others
        if (!ApiTracerCreator.supportsLiveSessions(api, openTelemetryConfiguration)) {
            return Optional.empty();
        }
        var tracer = apiTracerCreator.create(
            api,
            ApiTracerCreator.V4_API_TYPE,
            ApiTracerCreator.APIM_MODULE,
            sessionRedaction.mergeWith(TracingRedactionMapper.toRedactionConfig(api)),
            Map.of(LIVE_SESSION_ID_ATTRIBUTE, overlay.id())
        );
        var tracingContext = new TracingContext(tracer, true, true);
        try {
            tracingContext.start();
        } catch (Exception e) {
            var failure = new IllegalStateException("Unable to start the tracer of live session [" + overlay.id() + "]", e);
            try {
                tracer.stop();
            } catch (Exception stopFailure) {
                failure.addSuppressed(stopFailure);
            }
            throw failure;
        }
        return Optional.of(
            new RuntimeOverlayContribution(
                tracingContext,
                Map.of(
                    InternalContextAttributes.ATTR_INTERNAL_TRACING_ENABLED,
                    true,
                    InternalContextAttributes.ATTR_INTERNAL_TRACING_VERBOSE_ENABLED,
                    true
                )
            )
        );
    }

    @Override
    public void release(final RuntimeOverlayContribution contribution) {
        try {
            contribution.tracingContext().stop();
        } catch (Exception e) {
            throw new IllegalStateException("Unable to stop the tracer of a live session", e);
        }
    }
}
