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
package io.gravitee.apim.core.log.model;

import java.util.Set;
import lombok.Builder;

/**
 * Which decisions to read: one kind, on some apis. Every other filter is optional, and an empty one does not narrow.
 *
 * @param matchedRuleEffects with {@code matchedRuleIds}, the effect one of those rules must have had in the decision.
 * @param matchedRuleNames rules by exact name; with {@code matchedRuleNamePrefixes}, rules whose name starts with one of
 *     those prefixes match too.
 * @param subjects who the decision was about.
 * @param resources what the decision was on.
 * @param reasonContains a fragment of a reason, whatever its case.
 * @param text one search box: the start of the request id, a fragment of a reason or a rule name, or one of
 *     {@code textApiIds}.
 */
@Builder
public record DecisionLogFilters(
    String decisionPointType,
    Set<String> apiIds,
    Long from,
    Long to,
    Set<String> phases,
    Set<String> decisionPointIds,
    Set<String> outcomes,
    Set<String> verdicts,
    Set<String> reasons,
    Set<String> requestIds,
    Set<String> conversationIds,
    Set<String> matchedRuleIds,
    Set<String> matchedRuleEffects,
    Set<String> matchedRuleNames,
    Set<String> matchedRuleNamePrefixes,
    Set<String> decisionPointVersions,
    Set<String> checkpoints,
    Set<String> callers,
    Set<String> actions,
    Set<String> statuses,
    Set<String> indeterminateCauses,
    Set<String> errorTypes,
    Set<EntityRef> subjects,
    Set<EntityRef> resources,
    String reasonContains,
    String text,
    Set<String> textApiIds
) {
    /**
     * A subject or a resource: an id of a type, any id of a type when the id is absent, or an id of any type when the type
     * is absent.
     */
    public record EntityRef(String type, String id) {}
}
