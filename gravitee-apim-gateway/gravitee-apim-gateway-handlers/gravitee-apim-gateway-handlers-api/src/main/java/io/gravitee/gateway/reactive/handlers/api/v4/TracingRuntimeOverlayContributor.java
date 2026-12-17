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
import io.gravitee.gateway.core.logging.LoggableContentType;
import io.gravitee.gateway.handlers.api.runtimeoverlay.RuntimeOverlayContribution;
import io.gravitee.gateway.handlers.api.runtimeoverlay.RuntimeOverlayContributor;
import io.gravitee.gateway.handlers.api.runtimeoverlay.RuntimeOverlayKinds;
import io.gravitee.gateway.opentelemetry.TracingContext;
import io.gravitee.gateway.reactive.api.context.InternalContextAttributes;
import io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCaptureSettings;
import io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyCaptureSettings.RequestSelection;
import io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyLog;
import io.gravitee.gateway.reactive.core.tracing.LiveSessionBodySender;
import io.gravitee.node.api.Node;
import io.gravitee.node.api.opentelemetry.InstrumenterTracerFactory;
import io.gravitee.node.api.opentelemetry.redaction.MaskingStrategy;
import io.gravitee.node.api.opentelemetry.redaction.RedactionConfig;
import io.gravitee.node.api.opentelemetry.redaction.RedactionRule;
import io.gravitee.node.opentelemetry.OpenTelemetryFactory;
import io.gravitee.node.opentelemetry.configuration.OpenTelemetryConfiguration;
import io.gravitee.runtime.overlay.definition.tracing.TracingPayload;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.sdk.trace.ReadableSpan;
import io.opentelemetry.sdk.trace.SpanProcessor;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import lombok.CustomLog;
import org.jspecify.annotations.Nullable;

/**
 * Traces the requests of an API selected by the filters of a live session, in verbose mode, with a tracer dedicated to
 * the session.
 *
 * <p>The session forces verbose even when the gateway keeps it off, so the credentials carried by the verbose events
 * (credential headers, and the raw tokens and API key the JWT, OAuth2 and API key policies copy into context
 * attributes) are always fully masked, as is the value of the API key query parameter in the URL attributes, the
 * backend URL included when a plan propagates the API key. The session rules come before the API rules, and
 * gravitee-node applies the matching rules in order: a rule masking the whole value ends the chain, and a rule masking
 * only part of it hands the masked value to the next rule, so a broad partial API rule cannot unmask them.</p>
 *
 * <p>Known limitations:</p>
 * <ul>
 *     <li>a request whose response status the session does not list is captured, then dropped when it ends: it still pays
 *     the whole verbose capture, bodies included, and is traced nowhere, not even by the tracing of the API, as the session
 *     tracer replaced it for that request;</li>
 *     <li>a request its client aborts reports the status 499;</li>
 *     <li>a session filtered on statuses holds at most {@value #MAX_PENDING_SPANS} spans until their request ends: a
 *     request beyond, or starting while the payload logging memory pressure guard is active, is dropped;</li>
 *     <li>the gateway rules ({@code services.opentelemetry.redactionRules}) still come first, as gravitee-node puts them
 *     ahead: a broad gateway rule with a partial masking strategy masks the whole value and ends the chain, so it wins over
 *     the session rules;</li>
 *     <li>other credentials stay in clear: an API key query parameter whose name is percent-encoded, API key headers
 *     declared by plans, other custom headers, and context attributes other than the policy credentials;</li>
 *     <li>the request and response bodies are not masked by default: credentials they carry (a login form, the
 *     {@code client_secret} sent to a proxied token endpoint) are sent in clear in their logs, unless a gateway or API
 *     redaction rule masks {@code http.request.body} or {@code http.response.body};</li>
 *     <li>the bodies are sent in their own logs, not in the spans, so a session captures none when
 *     {@code services.opentelemetry.exporter.logsEndpoint} is not set;</li>
 *     <li>the bodies held by a gateway for all its live sessions are bounded by
 *     {@code services.opentelemetry.liveSessions.bodies.maxMemory}, until the collector has accepted or refused them: a body
 *     that does not fit is given up, which happens to every new one while a collector does not answer. A session filtered
 *     on statuses holds the bodies of a request until it ends, so it reaches the bound sooner. Only the short-lived copies
 *     made to decode and redact the body being sent are not counted;</li>
 *     <li>a single thread redacts and sends the bodies of all the sessions: a slow rule, stopped after one second per body,
 *     delays the bodies of the other sessions;</li>
 *     <li>a rule with a short name such as {@code id} also masks the body ids in the events, and the logs of the bodies can no
 *     longer be matched with them;</li>
 *     <li>the API processor chain spans are not added, as they are wired only for APIs deployed verbose;</li>
 *     <li>gravitee-node also applies the redaction rules to the resource attributes, so a rule with a short name such
 *     as {@code id} masks the session id, and the traces of the session can no longer be found by it.</li>
 * </ul>
 */
@CustomLog
public class TracingRuntimeOverlayContributor implements RuntimeOverlayContributor<TracingPayload, Api> {

    /**
     * Resource attribute of the session tracer, carried by every span of a request captured by the session: the key
     * to search the traces of a live session by its id.
     */
    public static final String LIVE_SESSION_ID_ATTRIBUTE = "gravitee.live_session.id";

    private static final String REQUEST_HEADER = "http.request.header.";
    private static final String RESPONSE_HEADER = "http.response.header.";
    private static final List<String> POLICY_CREDENTIAL_ATTRIBUTES = List.of(
        "jwt.token",
        "oauth.token",
        "oauth.access_token",
        "gravitee.attribute.api-key"
    );
    private static final List<String> URL_ATTRIBUTES = List.of(
        "http.target",
        "gravitee.attribute.request.original-url",
        "http.url",
        "url.query",
        "url.full"
    );
    static final int MAX_PENDING_SPANS = 10_000;
    private static final AttributeKey<Long> RESPONSE_STATUS = AttributeKey.longKey("http.response.status_code");
    // The OpenTelemetry instrumentation of gravitee-node only writes the stable key when otel.semconv-stability.opt-in asks for it
    private static final AttributeKey<Long> OLD_RESPONSE_STATUS = AttributeKey.longKey("http.status_code");

    private final ApiTracerCreator apiTracerCreator;
    private final OpenTelemetryConfiguration openTelemetryConfiguration;
    private final RedactionConfig sessionRedaction;
    private final OpenTelemetryFactory openTelemetryFactory;
    private final @Nullable LiveSessionBodySender bodySender;
    private final LoggableContentType loggableContentType;
    private final BooleanSupplier memoryPressureGuardActive;

    public TracingRuntimeOverlayContributor(
        final Node node,
        final OpenTelemetryFactory openTelemetryFactory,
        final List<InstrumenterTracerFactory> instrumenterTracerFactories,
        final OpenTelemetryConfiguration openTelemetryConfiguration,
        final String apiKeyHeader,
        final String apiKeyQueryParameter,
        final String reportersLoggingExcludedResponseTypes,
        final @Nullable LiveSessionBodySender bodySender,
        final BooleanSupplier memoryPressureGuardActive
    ) {
        this.apiTracerCreator = new ApiTracerCreator(node, openTelemetryFactory, instrumenterTracerFactories);
        this.openTelemetryConfiguration = openTelemetryConfiguration;
        this.sessionRedaction = sessionRedaction(apiKeyHeader, apiKeyQueryParameter);
        this.openTelemetryFactory = openTelemetryFactory;
        this.bodySender = bodySender;
        this.loggableContentType = new LoggableContentType();
        this.loggableContentType.setExcludedResponseTypes(reportersLoggingExcludedResponseTypes);
        this.memoryPressureGuardActive = memoryPressureGuardActive;
    }

    private static RedactionConfig sessionRedaction(final String apiKeyHeader, final String apiKeyQueryParameter) {
        var requestHeaders = Stream.of(
            "authorization",
            "proxy-authorization",
            "cookie",
            GraviteeHttpHeader.X_GRAVITEE_API_KEY,
            apiKeyHeader
        ).map(header -> REQUEST_HEADER + header);
        var responseHeaders = Stream.of(RESPONSE_HEADER + "set-cookie");
        var credentialRules = Stream.of(requestHeaders, responseHeaders, POLICY_CREDENTIAL_ATTRIBUTES.stream())
            .flatMap(patterns -> patterns)
            .map(pattern -> new RedactionRule(pattern, MaskingStrategy.DEFAULT));
        var apiKeyValue = apiKeyQueryParameterValue(apiKeyQueryParameter);
        var urlRules = URL_ATTRIBUTES.stream().map(attribute -> new RedactionRule(attribute, MaskingStrategy.DEFAULT, apiKeyValue));
        return new RedactionConfig(Stream.concat(credentialRules, urlRules).toList());
    }

    /**
     * Matches the value of the API key query parameter, for gravitee-node to mask only its {@code redact} group and keep
     * the rest of the URL. The name is matched ignoring case and after any leading {@code =}, as the gateway reads it and
     * the reporters mask it. The start of the value counts as a separator, as {@code url.query} has no leading {@code ?}.
     */
    private static String apiKeyQueryParameterValue(final String apiKeyQueryParameter) {
        return "(?i)(?:^|[?&;])=*" + Pattern.quote(apiKeyQueryParameter) + "=(?<redact>[^&;#]+)";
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
        var requestFilter = LiveSessionRequestFilter.of(overlay.payload());
        var redactionConfig = sessionRedaction.mergeWith(TracingRedactionMapper.toRedactionConfig(api));
        var sessionAttributes = Map.of(LIVE_SESSION_ID_ATTRIBUTE, overlay.id());
        // Filled when the tracer is created, before any request
        var selector = new AtomicReference<RequestSelectingSpanProcessor>();
        RequestSelection bodySelection = requestFilter.hasStatuses() ? (spanId, bodies) -> selector.get().await(spanId, bodies) : null;
        var internalAttributes = internalAttributes(overlay, api, redactionConfig, sessionAttributes, bodySelection);
        var tracer = apiTracerCreator.create(
            api,
            ApiTracerCreator.V4_API_TYPE,
            ApiTracerCreator.APIM_MODULE,
            redactionConfig,
            sessionAttributes,
            exportProcessorDecorator(requestFilter, selector)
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
            new RuntimeOverlayContribution(tracingContext, internalAttributes, request ->
                requestFilter.selects(request.method(), request.uri())
            )
        );
    }

    private UnaryOperator<SpanProcessor> exportProcessorDecorator(
        final LiveSessionRequestFilter requestFilter,
        final AtomicReference<RequestSelectingSpanProcessor> selector
    ) {
        if (!requestFilter.hasStatuses()) {
            return UnaryOperator.identity();
        }
        return exportProcessor -> {
            selector.set(
                new RequestSelectingSpanProcessor(
                    exportProcessor,
                    root -> requestFilter.selectsStatus(responseStatus(root)),
                    MAX_PENDING_SPANS,
                    memoryPressureGuardActive
                )
            );
            return selector.get();
        };
    }

    private static Long responseStatus(final ReadableSpan root) {
        var status = root.getAttribute(RESPONSE_STATUS);
        return status != null ? status : root.getAttribute(OLD_RESPONSE_STATUS);
    }

    private Map<String, Object> internalAttributes(
        final RuntimeOverlay<TracingPayload> overlay,
        final Api api,
        final RedactionConfig redactionConfig,
        final Map<String, String> sessionAttributes,
        final @Nullable RequestSelection bodySelection
    ) {
        var tracing = Map.<String, Object>of(
            InternalContextAttributes.ATTR_INTERNAL_TRACING_ENABLED,
            true,
            InternalContextAttributes.ATTR_INTERNAL_TRACING_VERBOSE_ENABLED,
            true
        );
        if (!overlay.payload().includeBodies()) {
            return tracing;
        }
        var attributes = new HashMap<>(tracing);
        if (bodySender == null) {
            log.warn(
                "Live session [{}] captures no body: {} is missing or invalid",
                overlay.id(),
                LiveSessionBodySenderFactory.LOGS_ENDPOINT_PROPERTY
            );
        }
        attributes.put(
            LiveSessionBodyCaptureSettings.ATTR_INTERNAL_LIVE_SESSION_BODY_CAPTURE,
            new LiveSessionBodyCaptureSettings(
                loggableContentType,
                memoryPressureGuardActive,
                bodySender == null ? null : bodyDestination(api, redactionConfig, sessionAttributes, bodySelection)
            )
        );
        return Map.copyOf(attributes);
    }

    private LiveSessionBodyCaptureSettings.Destination bodyDestination(
        final Api api,
        final RedactionConfig redactionConfig,
        final Map<String, String> sessionAttributes,
        final @Nullable RequestSelection bodySelection
    ) {
        var origin = new LiveSessionBodyLog.Origin(
            apiTracerCreator.createResource(
                api,
                ApiTracerCreator.V4_API_TYPE,
                ApiTracerCreator.APIM_MODULE,
                redactionConfig,
                sessionAttributes
            ),
            openTelemetryFactory.createRedactor(redactionConfig),
            api.getId(),
            api.getEnvironmentId()
        );
        return new LiveSessionBodyCaptureSettings.Destination(bodySender, origin, bodySelection);
    }

    @Override
    public void release(final RuntimeOverlayContribution contribution) {
        endBodyCapture(contribution);
        try {
            contribution.tracingContext().stop();
        } catch (Exception e) {
            throw new IllegalStateException("Unable to stop the tracer of a live session", e);
        }
    }

    private static void endBodyCapture(final RuntimeOverlayContribution contribution) {
        var capture = contribution.internalAttributes().get(LiveSessionBodyCaptureSettings.ATTR_INTERNAL_LIVE_SESSION_BODY_CAPTURE);
        if (capture instanceof LiveSessionBodyCaptureSettings settings && settings.destination() != null) {
            settings.destination().endSession();
        }
    }
}
