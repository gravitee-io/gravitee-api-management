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
package io.gravitee.gamma.rest.resources.observability.logs.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.gravitee.gamma.rest.core.observability.logs.model.AuthzDecision;
import io.gravitee.gamma.rest.core.observability.logs.model.GuardrailDecision;
import io.gravitee.gamma.rest.core.observability.logs.model.LogEntry;
import io.gravitee.gamma.rest.core.observability.logs.model.LogEntryWarning;
import java.util.List;
import java.util.Map;

/**
 * Wire shape for one light log row returned by {@code POST /observability/logs/search}. Null
 * fields are omitted from the JSON to keep the payload lean.
 *
 * <p>{@code timestampEpochMs} is emitted as a plain JSON number (ms since epoch) so the consumer can
 * pass it directly to {@code new Date(value)} without parsing. The numeric field type bypasses
 * Jackson's {@code Instant} handling entirely — the parent rest-api ObjectMapper has
 * {@code WRITE_DATES_AS_TIMESTAMPS} enabled, which would otherwise serialise Instant as a fractional
 * {@code <epoch_seconds>.<nanos>} value that JS code misinterprets as milliseconds. Kept as a boxed
 * {@code Long} so a missing timestamp is omitted (via {@code NON_NULL}) rather than serialised as
 * {@code 0} (which the UI would render as 1970). Mirrors the {@code startTimeEpochMs} convention of
 * {@link io.gravitee.gamma.rest.resources.tracing.dto.TraceSummaryDto}.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record LogEntryDto(
    String apiId,
    String apiName,
    String apiType,
    Long timestampEpochMs,
    String requestId,
    String method,
    String clientIdentifier,
    String planId,
    String planName,
    String applicationId,
    String applicationName,
    String transactionId,
    String traceId,
    Integer status,
    Boolean requestEnded,
    Integer gatewayResponseTime,
    String gateway,
    String gatewayHostname,
    String uri,
    String endpoint,
    String entrypointId,
    String host,
    String subscriptionId,
    String user,
    String message,
    String errorKey,
    String errorComponentName,
    String errorComponentType,
    List<WarningDto> warnings,
    Map<String, Object> additionalMetrics,
    Map<String, String> customMetrics,
    String mcpMethod,
    String apiProductId,
    String apiProductName,
    String connectionStatus,
    String failureOrigin,
    String clientId,
    String clientSoftwareName,
    String clientSoftwareVersion,
    String principal,
    String brokerId,
    Long connectionDurationMs,
    AuthzDecisionDto authz,
    GuardrailDecisionDto guardrail
) {
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record WarningDto(String componentType, String componentName, String key, String message) {
        public static WarningDto from(LogEntryWarning w) {
            return new WarningDto(w.componentType(), w.componentName(), w.key(), w.message());
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record GuardrailDecisionDto(
        String eventId,
        String guardrailId,
        String revision,
        String checkpoint,
        String outcome,
        String enforced,
        String transformationType,
        String verdict,
        List<StepDto> steps,
        List<FindingDto> findings,
        Long durationNanos
    ) {
        public static GuardrailDecisionDto from(GuardrailDecision guardrail) {
            return new GuardrailDecisionDto(
                guardrail.eventId(),
                guardrail.guardrailId(),
                guardrail.revision(),
                guardrail.checkpoint(),
                guardrail.outcome(),
                guardrail.enforced(),
                guardrail.transformationType(),
                guardrail.verdict(),
                guardrail.steps() != null ? guardrail.steps().stream().map(StepDto::from).toList() : null,
                guardrail.findings() != null ? guardrail.findings().stream().map(FindingDto::from).toList() : null,
                guardrail.durationNanos()
            );
        }

        @JsonInclude(JsonInclude.Include.NON_NULL)
        public record StepDto(String guardrailPolicy, String verdict, String reason) {
            public static StepDto from(GuardrailDecision.Step step) {
                return new StepDto(step.guardrailPolicy(), step.verdict(), step.reason());
            }
        }

        @JsonInclude(JsonInclude.Include.NON_NULL)
        public record FindingDto(String guardrailPolicy, String rule, String location, String effect) {
            public static FindingDto from(GuardrailDecision.Finding finding) {
                return new FindingDto(finding.guardrailPolicy(), finding.rule(), finding.location(), finding.effect());
            }
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record AuthzDecisionDto(
        String eventId,
        String decision,
        String outcome,
        String enforced,
        String indeterminateCause,
        String status,
        String caller,
        String targetPdpId,
        String policyGeneration,
        List<MatchedRuleDto> matchedRules,
        List<String> reasons,
        String subjectType,
        String subjectId,
        String action,
        String resourceType,
        String resourceId,
        String batchId,
        Integer batchIndex,
        Integer batchSize,
        Long durationNanos,
        String errorType
    ) {
        public static AuthzDecisionDto from(AuthzDecision authz) {
            return new AuthzDecisionDto(
                authz.eventId(),
                authz.decision(),
                authz.outcome(),
                authz.enforced(),
                authz.indeterminateCause(),
                authz.status(),
                authz.caller(),
                authz.targetPdpId(),
                authz.policyGeneration(),
                authz.matchedRules() != null ? authz.matchedRules().stream().map(MatchedRuleDto::from).toList() : null,
                authz.reasons(),
                authz.subjectType(),
                authz.subjectId(),
                authz.action(),
                authz.resourceType(),
                authz.resourceId(),
                authz.batchId(),
                authz.batchIndex(),
                authz.batchSize(),
                authz.durationNanos(),
                authz.errorType()
            );
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record MatchedRuleDto(String id, String name, String version, String effect) {
        public static MatchedRuleDto from(AuthzDecision.MatchedRule rule) {
            return new MatchedRuleDto(rule.id(), rule.name(), rule.version(), rule.effect());
        }
    }

    public static LogEntryDto from(LogEntry entry) {
        return new LogEntryDto(
            entry.apiId(),
            entry.apiName(),
            entry.apiType(),
            entry.timestamp() != null ? entry.timestamp().toEpochMilli() : null,
            entry.requestId(),
            entry.method(),
            entry.clientIdentifier(),
            entry.planId(),
            entry.planName(),
            entry.applicationId(),
            entry.applicationName(),
            entry.transactionId(),
            entry.traceId(),
            entry.status(),
            entry.requestEnded(),
            entry.gatewayResponseTime(),
            entry.gateway(),
            entry.gatewayHostname(),
            entry.uri(),
            entry.endpoint(),
            entry.entrypointId(),
            entry.host(),
            entry.subscriptionId(),
            entry.user(),
            entry.message(),
            entry.errorKey(),
            entry.errorComponentName(),
            entry.errorComponentType(),
            entry.warnings() != null ? entry.warnings().stream().map(WarningDto::from).toList() : null,
            entry.additionalMetrics(),
            entry.customMetrics(),
            entry.mcpMethod(),
            entry.apiProductId(),
            entry.apiProductName(),
            entry.connectionStatus(),
            entry.failureOrigin() != null ? entry.failureOrigin().name() : null,
            entry.clientId(),
            entry.clientSoftwareName(),
            entry.clientSoftwareVersion(),
            entry.principal(),
            entry.brokerId(),
            entry.connectionDurationMs(),
            entry.authz() != null ? AuthzDecisionDto.from(entry.authz()) : null,
            entry.guardrail() != null ? GuardrailDecisionDto.from(entry.guardrail()) : null
        );
    }
}
