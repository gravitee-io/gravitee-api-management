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
package io.gravitee.repository.elasticsearch.v4.log.adapter.decision;

import static io.gravitee.repository.elasticsearch.utils.JsonNodeUtils.asLongOrNull;
import static io.gravitee.repository.elasticsearch.utils.JsonNodeUtils.asMapOrNull;
import static io.gravitee.repository.elasticsearch.utils.JsonNodeUtils.asTextList;
import static io.gravitee.repository.elasticsearch.utils.JsonNodeUtils.asTextOrNull;
import static io.gravitee.repository.elasticsearch.utils.JsonNodeUtils.epochMillisOrNull;

import com.fasterxml.jackson.databind.JsonNode;
import io.gravitee.repository.log.v4.model.decision.DecisionLog;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads a decisions document as stored, whatever kind of decision it is.
 *
 * @author GraviteeSource Team
 */
final class DecisionLogSourceMapper {

    private DecisionLogSourceMapper() {}

    static DecisionLog from(JsonNode source) {
        return DecisionLog.builder()
            .eventId(text(source, DecisionLogFields.EVENT_ID))
            .timestamp(epochMillisOrNull(text(source, DecisionLogFields.TIMESTAMP)))
            .organizationId(text(source, DecisionLogFields.ORG_ID))
            .environmentId(text(source, DecisionLogFields.ENV_ID))
            .gatewayId(text(source, DecisionLogFields.GATEWAY_ID))
            .apiId(text(source, DecisionLogFields.API_ID))
            .planId(text(source, DecisionLogFields.PLAN_ID))
            .applicationId(text(source, DecisionLogFields.APP_ID))
            .caseId(text(source, DecisionLogFields.CASE_ID))
            .batchId(text(source, DecisionLogFields.BATCH_ID))
            .phase(text(source, DecisionLogFields.PHASE))
            .decisionPointType(text(source, DecisionLogFields.DECISION_POINT_TYPE))
            .decisionPointId(text(source, DecisionLogFields.DECISION_POINT_ID))
            .decisionPointVersion(text(source, DecisionLogFields.DECISION_POINT_VERSION))
            .checkpoint(text(source, DecisionLogFields.CHECKPOINT))
            .caller(text(source, DecisionLogFields.CALLER))
            .subjectType(text(source, DecisionLogFields.SUBJECT_TYPE))
            .subjectId(text(source, DecisionLogFields.SUBJECT_ID))
            .actorType(text(source, DecisionLogFields.ACTOR_TYPE))
            .actorId(text(source, DecisionLogFields.ACTOR_ID))
            .action(text(source, DecisionLogFields.ACTION))
            .resourceType(text(source, DecisionLogFields.RESOURCE_TYPE))
            .resourceId(text(source, DecisionLogFields.RESOURCE_ID))
            .argsHash(text(source, DecisionLogFields.ARGS_HASH))
            .outcome(text(source, DecisionLogFields.OUTCOME))
            .enforced(text(source, DecisionLogFields.ENFORCED))
            .verdict(text(source, DecisionLogFields.VERDICT))
            .indeterminateCause(text(source, DecisionLogFields.INDETERMINATE_CAUSE))
            .confidence(number(source.get(DecisionLogFields.CONFIDENCE)))
            .reasons(asTextList(source.get(DecisionLogFields.REASONS)))
            .matchedRules(matchedRules(source.get(DecisionLogFields.MATCHED_RULES)))
            .transformed(bool(source.get(DecisionLogFields.TRANSFORMED)))
            .transformationType(text(source, DecisionLogFields.TRANSFORMATION_TYPE))
            .requiredApprover(text(source, DecisionLogFields.REQUIRED_APPROVER))
            .deciderType(text(source, DecisionLogFields.DECIDER_TYPE))
            .deciderId(text(source, DecisionLogFields.DECIDER_ID))
            .channel(text(source, DecisionLogFields.CHANNEL))
            .requestId(text(source, DecisionLogFields.REQUEST_ID))
            .traceId(text(source, DecisionLogFields.TRACE_ID))
            .conversationId(text(source, DecisionLogFields.CONVERSATION_ID))
            .missionId(text(source, DecisionLogFields.MISSION_ID))
            .status(text(source, DecisionLogFields.STATUS))
            .errorType(text(source, DecisionLogFields.ERROR_TYPE))
            .durationNanos(asLongOrNull(source.get(DecisionLogFields.DURATION_NANOS)))
            .waitedNanos(asLongOrNull(source.get(DecisionLogFields.WAITED_NANOS)))
            .additionalMetrics(asMapOrNull(source.get(DecisionLogFields.ADDITIONAL_METRICS)))
            .build();
    }

    private static String text(JsonNode source, String field) {
        return asTextOrNull(source.get(field));
    }

    private static Double number(JsonNode node) {
        return node == null || !node.isNumber() ? null : node.asDouble();
    }

    private static Boolean bool(JsonNode node) {
        return node == null || !node.isBoolean() ? null : node.asBoolean();
    }

    /** In the order reported; a rule that is not an object is skipped, an annotation that is not text is read as text. */
    private static List<DecisionLog.MatchedRule> matchedRules(JsonNode node) {
        if (node == null || !node.isArray()) {
            return List.of();
        }
        var rules = new ArrayList<DecisionLog.MatchedRule>(node.size());
        node.forEach(rule -> {
            if (!rule.isObject()) {
                return;
            }
            rules.add(
                DecisionLog.MatchedRule.builder()
                    .id(text(rule, DecisionLogFields.MATCHED_RULE_ID))
                    .name(text(rule, DecisionLogFields.MATCHED_RULE_NAME))
                    .version(text(rule, DecisionLogFields.MATCHED_RULE_VERSION))
                    .effect(text(rule, DecisionLogFields.MATCHED_RULE_EFFECT))
                    .annotations(annotations(rule.get(DecisionLogFields.MATCHED_RULE_ANNOTATIONS)))
                    .build()
            );
        });
        return rules;
    }

    private static Map<String, String> annotations(JsonNode node) {
        if (node == null || !node.isObject()) {
            return Map.of();
        }
        var annotations = new LinkedHashMap<String, String>();
        node
            .fields()
            .forEachRemaining(entry ->
                annotations.put(entry.getKey(), entry.getValue().isTextual() ? entry.getValue().asText() : entry.getValue().toString())
            );
        return annotations;
    }
}
