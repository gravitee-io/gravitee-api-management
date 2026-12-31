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
package io.gravitee.gamma.rest.core.observability.logs.model;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.Builder;

/**
 * Merged log detail combining enriched metadata from the {@code v4-metrics} index and HTTP
 * payloads (headers + body) from the {@code v4-log} index. Returned by
 * {@code GET /observability/logs/{requestId}?apiId=}.
 *
 * <p>Fields mirror the union of today's two per-API management-v2 detail endpoints
 * ({@code /apis/{apiId}/logs/{requestId}} and {@code /apis/{apiId}/analytics/{requestId}}) so the
 * frontend can drop the dual-fetch workaround and load the full record in a single lazy call.
 *
 * @author GraviteeSource Team
 */
@Builder
public record LogDetail(
    // Identifiers
    String requestId,
    String apiId,
    /** Name of the log's API, read from the same API definition as {@link #apiType}. */
    String apiName,
    /**
     * Api type of the log's API, read by id from the API definition and scoped to the environment,
     * rather than from the document — the connection indices do not store it.
     *
     * <p>Present so a client can pick the right rendering for the row it opened: a Kafka connection
     * and a Message API connection ask different questions of the same endpoint, and without this
     * the client would have to carry the type from the list row it came from, which a direct link
     * to the detail does not have.
     */
    String apiType,
    String transactionId,
    String traceId,
    String clientIdentifier,
    Instant timestamp,
    Boolean requestEnded,
    // Enriched metadata (v4-metrics)
    String method,
    String uri,
    Integer status,
    String endpoint,
    /** Entrypoint plugin id that served the request, as on the log search rows. */
    String entrypointId,
    String host,
    /** MCP method of an MCP request, hoisted from additional-metrics as on the log search rows. */
    String mcpMethod,
    String apiProductId,
    /** Name of the API Product, or "Standalone API" when the request did not go through one, as on the log search rows. */
    String apiProductName,
    String subscriptionId,
    String planId,
    String planName,
    String applicationId,
    String applicationName,
    String gateway,
    String gatewayHostname,
    String gatewayIp,
    /** Tenant the handling gateway was started with. Absent when that gateway has none. */
    String tenant,
    String remoteAddress,
    String user,
    Long requestContentLength,
    Long responseContentLength,
    Long gatewayLatency,
    Long gatewayResponseTime,
    Long endpointResponseTime,
    String message,
    String errorKey,
    String errorComponentName,
    String errorComponentType,
    List<LogEntryWarning> warnings,
    /** Additional metrics of the request; empty, never null, when it carries none. */
    Map<String, Object> additionalMetrics,
    /**
     * Custom metrics of the request, keyed by name without the {@code custom.} prefix, in document order; empty, never
     * null, when it carries none.
     */
    Map<String, String> customMetrics,
    // Native Kafka fields, hoisted from additional-metrics; failureOrigin is derived, not stored.
    String connectionStatus,
    FailureOrigin failureOrigin,
    String clientId,
    /** Client library advertised at the handshake; the literal "unknown" when the client advertises none. */
    String clientSoftwareName,
    String clientSoftwareVersion,
    String principal,
    /** Credential the connection authenticated with; top-level in the document, not hoisted. */
    String securityType,
    String securityToken,
    String brokerId,
    Long connectionDurationMs,
    // HTTP payloads (v4-log)
    HttpPayload entrypointRequest,
    HttpPayload entrypointResponse,
    HttpPayload endpointRequest,
    HttpPayload endpointResponse
) {
    public LogDetail {
        additionalMetrics = additionalMetrics == null ? Map.of() : additionalMetrics;
        customMetrics = customMetrics == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(customMetrics));
    }
}
