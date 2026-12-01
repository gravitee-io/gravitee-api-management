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

import java.util.Objects;
import java.util.Set;
import lombok.Builder;
import lombok.Data;

/**
 * Decisions of one kind, on some apis, newest first. Every filter but the kind and the apis is optional, and an empty one
 * does not narrow.
 *
 * <p>A query over its limits is refused, never cut down: a caller with more to match on narrows its own query first.
 *
 * @author GraviteeSource Team
 */
@Data
@Builder
public class DecisionLogQuery {

    public static final int MAX_SIZE = 1_000;

    /** The most values one filter matches on: the values of a filter are one clause of the search, whatever their number. */
    public static final int MAX_VALUES = 1_024;

    /** The most rule name prefixes one query matches on: each one is a clause of its own, which walks the rule names. */
    public static final int MAX_RULE_NAME_PREFIXES = 128;

    /**
     * The most subjects and resources with a type one query matches on, together: each one is a clause of its own. Those
     * without a type are ids of any type, all in one clause, and count against {@link #MAX_VALUES} instead.
     */
    public static final int MAX_TYPED_ENTITY_REFS = 256;

    /** The longest text a query searches for: a fragment is matched anywhere in a value, which costs more as it grows. */
    public static final int MAX_TEXT_LENGTH = 256;

    /** The kind of decision, such as {@code guardrail}, {@code authz} or {@code routing}. */
    private String decisionPointType;

    private Set<String> apiIds;
    private Long from;
    private Long to;
    private Set<String> phases;
    private Set<String> decisionPointIds;
    private Set<String> outcomes;
    private Set<String> verdicts;
    private Set<String> reasons;
    private Set<String> requestIds;
    private Set<String> conversationIds;

    /** Decisions naming one of these rules; with {@link #matchedRuleEffects}, with one of these effects on that same rule. */
    private Set<String> matchedRuleIds;

    private Set<String> matchedRuleEffects;

    /** Decisions naming a rule by one of these names, or by a name starting with one of {@link #matchedRuleNamePrefixes}. */
    private Set<String> matchedRuleNames;

    private Set<String> matchedRuleNamePrefixes;

    private Set<String> decisionPointVersions;
    private Set<String> checkpoints;
    private Set<String> callers;
    private Set<String> actions;
    private Set<String> statuses;
    private Set<String> indeterminateCauses;
    private Set<String> errorTypes;

    /** Decisions about one of these subjects. */
    private Set<EntityRef> subjects;

    /** Decisions on one of these resources. */
    private Set<EntityRef> resources;

    /** Decisions with a reason containing this text, whatever its case; surrounding spaces are ignored. */
    private String reasonContains;

    /**
     * One search box: decisions whose request id starts with this text, or with a reason or a rule name containing it,
     * whatever its case, or on one of {@link #textApiIds}. These fields are the ones every kind of decision has.
     */
    private String text;

    /** The apis the {@link #text} names, resolved by the caller: a decision on one of them matches the text too. */
    private Set<String> textApiIds;

    @Builder.Default
    private int size = 20;

    @Builder.Default
    private int page = 1;

    /** @throws IllegalArgumentException naming the first filter the query cannot be searched with. */
    public void validate() {
        if (isBlank(decisionPointType)) {
            throw new IllegalArgumentException("decisionPointType must be given");
        }
        if (apiIds == null || apiIds.isEmpty()) {
            throw new IllegalArgumentException("apiIds must not be empty");
        }
        if (page < 1) {
            throw new IllegalArgumentException("page must be >= 1, was " + page);
        }
        if (size < 1) {
            throw new IllegalArgumentException("size must be >= 1, was " + size);
        }
        if (size > MAX_SIZE) {
            throw new IllegalArgumentException("size must be <= " + MAX_SIZE + ", was " + size);
        }
        if (from != null && to != null && from > to) {
            throw new IllegalArgumentException("from must be <= to, was from=" + from + " to=" + to);
        }
        if (matchedRuleEffects != null && !matchedRuleEffects.isEmpty() && (matchedRuleIds == null || matchedRuleIds.isEmpty())) {
            throw new IllegalArgumentException("matchedRuleEffects narrows matchedRuleIds, which must be given too");
        }
        checkValues("apiIds", apiIds, MAX_VALUES);
        checkValues("phases", phases, MAX_VALUES);
        checkValues("decisionPointIds", decisionPointIds, MAX_VALUES);
        checkValues("outcomes", outcomes, MAX_VALUES);
        checkValues("verdicts", verdicts, MAX_VALUES);
        checkValues("reasons", reasons, MAX_VALUES);
        checkValues("requestIds", requestIds, MAX_VALUES);
        checkValues("conversationIds", conversationIds, MAX_VALUES);
        checkValues("matchedRuleIds", matchedRuleIds, MAX_VALUES);
        checkValues("matchedRuleEffects", matchedRuleEffects, MAX_VALUES);
        checkValues("matchedRuleNames", matchedRuleNames, MAX_VALUES);
        checkValues("matchedRuleNamePrefixes", matchedRuleNamePrefixes, MAX_RULE_NAME_PREFIXES);
        checkValues("decisionPointVersions", decisionPointVersions, MAX_VALUES);
        checkValues("checkpoints", checkpoints, MAX_VALUES);
        checkValues("callers", callers, MAX_VALUES);
        checkValues("actions", actions, MAX_VALUES);
        checkValues("statuses", statuses, MAX_VALUES);
        checkValues("indeterminateCauses", indeterminateCauses, MAX_VALUES);
        checkValues("errorTypes", errorTypes, MAX_VALUES);
        checkValues("textApiIds", textApiIds, MAX_VALUES);
        checkEntityRefs();
        checkText("reasonContains", reasonContains);
        checkText("text", text);
    }

    /** A blank value would match nothing, or, as a prefix, every rule name: neither is what the caller asked for. */
    private static void checkValues(String filter, Set<String> values, int max) {
        if (values == null) {
            return;
        }
        if (values.size() > max) {
            throw new IllegalArgumentException(filter + " must hold <= " + max + " values, was " + values.size());
        }
        if (values.stream().anyMatch(DecisionLogQuery::isBlank)) {
            throw new IllegalArgumentException(filter + " must not hold a blank value");
        }
    }

    private void checkEntityRefs() {
        checkEntityRefs("subjects", subjects);
        checkEntityRefs("resources", resources);
        long typed = typed(subjects) + typed(resources);
        if (typed > MAX_TYPED_ENTITY_REFS) {
            throw new IllegalArgumentException(
                "subjects and resources with a type must be <= " + MAX_TYPED_ENTITY_REFS + " together, was " + typed
            );
        }
    }

    private static void checkEntityRefs(String filter, Set<EntityRef> refs) {
        if (refs == null) {
            return;
        }
        // Not contains(null): immutable sets refuse to be asked about null.
        if (refs.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(filter + " must not hold a null reference");
        }
        if (refs.size() > MAX_VALUES) {
            throw new IllegalArgumentException(filter + " must hold <= " + MAX_VALUES + " references, was " + refs.size());
        }
    }

    private static long typed(Set<EntityRef> refs) {
        return refs == null
            ? 0
            : refs
                .stream()
                .filter(ref -> !isBlank(ref.type()))
                .count();
    }

    private static void checkText(String filter, String value) {
        if (value != null && value.trim().length() > MAX_TEXT_LENGTH) {
            throw new IllegalArgumentException(filter + " must be <= " + MAX_TEXT_LENGTH + " characters, was " + value.trim().length());
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /**
     * A subject or a resource: an id of a type, any id of a type when the id is absent, or an id of any type when the type
     * is absent.
     */
    public record EntityRef(String type, String id) {
        public EntityRef {
            if (isBlank(type) && isBlank(id)) {
                throw new IllegalArgumentException("an entity reference needs a type, an id or both");
            }
        }
    }
}
