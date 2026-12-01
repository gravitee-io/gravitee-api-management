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
package io.gravitee.repository.log.v4.model.decision;

import java.util.List;
import java.util.Map;
import lombok.Builder;

/**
 * One decision as the gateway reported it to the decisions data stream, whatever took it: every field the stream declares,
 * read as stored. What a field means is up to the kind of decision ({@link #decisionPointType}); this record does not
 * interpret it, so a new kind of decision is read without changing it.
 *
 * <p>A kind of decision carries what the stream does not declare in {@link #additionalMetrics}, keyed as the gateway wrote
 * them ({@code keyword_*}, {@code long_*}, {@code json_*}...).
 *
 * @author GraviteeSource Team
 */
@Builder
public record DecisionLog(
    String eventId,
    Long timestamp,
    String organizationId,
    String environmentId,
    String gatewayId,
    String apiId,
    String planId,
    String applicationId,
    String caseId,
    String batchId,
    String phase,
    String decisionPointType,
    String decisionPointId,
    String decisionPointVersion,
    String checkpoint,
    String caller,
    String subjectType,
    String subjectId,
    String actorType,
    String actorId,
    String action,
    String resourceType,
    String resourceId,
    String argsHash,
    String outcome,
    String enforced,
    String verdict,
    String indeterminateCause,
    Double confidence,
    List<String> reasons,
    List<MatchedRule> matchedRules,
    Boolean transformed,
    String transformationType,
    String requiredApprover,
    String deciderType,
    String deciderId,
    String channel,
    String requestId,
    String traceId,
    String conversationId,
    String missionId,
    String status,
    String errorType,
    Long durationNanos,
    Long waitedNanos,
    Map<String, Object> additionalMetrics
) {
    /**
     * A rule the decision names, in the order the gateway reported it.
     *
     * @param annotations what the kind of decision attached to the rule, as text.
     */
    @Builder
    public record MatchedRule(String id, String name, String version, String effect, Map<String, String> annotations) {}
}
