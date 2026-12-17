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

import io.gravitee.common.util.Version;
import io.gravitee.gateway.opentelemetry.TracerResourceAttributes;
import io.gravitee.node.api.Node;
import io.gravitee.node.api.opentelemetry.InstrumenterTracerFactory;
import io.gravitee.node.api.opentelemetry.Tracer;
import io.gravitee.node.api.opentelemetry.redaction.RedactionConfig;
import io.gravitee.node.opentelemetry.OpenTelemetryFactory;
import io.gravitee.node.opentelemetry.configuration.OpenTelemetryConfiguration;
import io.opentelemetry.sdk.resources.Resource;
import io.opentelemetry.sdk.trace.SpanProcessor;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import lombok.RequiredArgsConstructor;

/**
 * Creates the OpenTelemetry tracer of an API, identified by the gateway node and the API resource attributes.
 */
@RequiredArgsConstructor
final class ApiTracerCreator {

    /** OTel {@code gravitee.module} resource-attribute value of the V4 reactors of APIM. */
    static final String APIM_MODULE = "apim";
    /** OTel {@code gravitee.api.type} resource-attribute value of the V4 HTTP proxy APIs. */
    static final String V4_API_TYPE = "API_V4";

    private final Node node;
    private final OpenTelemetryFactory openTelemetryFactory;
    private final List<InstrumenterTracerFactory> instrumenterTracerFactories;

    /**
     * Live sessions are scoped to the V4 HTTP proxy APIs, the only ones whose reactor reads the runtime overlay
     * contributions, and need the gateway traces on.
     */
    static boolean supportsLiveSessions(final Api api, final OpenTelemetryConfiguration openTelemetryConfiguration) {
        return openTelemetryConfiguration.isTracesEnabled() && DefaultApiReactorFactory.isHttpProxy(api);
    }

    Tracer create(final Api api, final String apiType, final String module, final RedactionConfig redactionConfig) {
        return create(api, apiType, module, redactionConfig, Map.of());
    }

    Tracer create(
        final Api api,
        final String apiType,
        final String module,
        final RedactionConfig redactionConfig,
        final Map<String, String> additionalResourceAttributes
    ) {
        return create(api, apiType, module, redactionConfig, additionalResourceAttributes, UnaryOperator.identity());
    }

    /**
     * @param exportProcessorDecorator wraps the processor exporting the spans of the tracer, and returns the processor to
     * register in its place
     */
    Tracer create(
        final Api api,
        final String apiType,
        final String module,
        final RedactionConfig redactionConfig,
        final Map<String, String> additionalResourceAttributes,
        final UnaryOperator<SpanProcessor> exportProcessorDecorator
    ) {
        return openTelemetryFactory.createTracer(
            node.id(),
            node.application(),
            "gravitee",
            Version.RUNTIME_VERSION.MAJOR_VERSION,
            instrumenterTracerFactories,
            resourceAttributes(api, apiType, module, additionalResourceAttributes),
            redactionConfig,
            exportProcessorDecorator
        );
    }

    /**
     * The resource carried by the spans of the tracer created with the same arguments, for logs sent next to them.
     */
    Resource createResource(
        final Api api,
        final String apiType,
        final String module,
        final RedactionConfig redactionConfig,
        final Map<String, String> additionalResourceAttributes
    ) {
        return openTelemetryFactory.createResource(
            node.id(),
            node.application(),
            "gravitee",
            Version.RUNTIME_VERSION.MAJOR_VERSION,
            resourceAttributes(api, apiType, module, additionalResourceAttributes),
            redactionConfig
        );
    }

    private static Map<String, String> resourceAttributes(
        final Api api,
        final String apiType,
        final String module,
        final Map<String, String> additionalResourceAttributes
    ) {
        var resourceAttributes = new LinkedHashMap<>(
            TracerResourceAttributes.of(module, api.getId(), api.getName(), apiType, api.getOrganizationId(), api.getEnvironmentId())
        );
        resourceAttributes.putAll(additionalResourceAttributes);
        return resourceAttributes;
    }
}
