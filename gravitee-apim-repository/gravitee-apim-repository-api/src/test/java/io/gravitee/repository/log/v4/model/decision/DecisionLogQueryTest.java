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

import static io.gravitee.repository.log.v4.model.decision.DecisionLogQuery.MAX_RULE_NAME_PREFIXES;
import static io.gravitee.repository.log.v4.model.decision.DecisionLogQuery.MAX_SIZE;
import static io.gravitee.repository.log.v4.model.decision.DecisionLogQuery.MAX_TEXT_LENGTH;
import static io.gravitee.repository.log.v4.model.decision.DecisionLogQuery.MAX_TYPED_ENTITY_REFS;
import static io.gravitee.repository.log.v4.model.decision.DecisionLogQuery.MAX_VALUES;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.gravitee.repository.log.v4.model.decision.DecisionLogQuery.EntityRef;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.IntFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class DecisionLogQueryTest {

    @Test
    void accepts_a_query_on_a_kind_and_an_api() {
        assertThatCode(() -> routing().build().validate()).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    void refuses_a_query_without_a_kind(String kind) {
        assertThatThrownBy(() -> routing().decisionPointType(kind).build().validate())
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("decisionPointType must be given");
    }

    @Test
    void refuses_a_query_without_an_api() {
        assertThatThrownBy(() -> routing().apiIds(null).build().validate())
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("apiIds must not be empty");
        assertThatThrownBy(() -> routing().apiIds(Set.of()).build().validate())
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("apiIds must not be empty");
    }

    @Test
    void refuses_a_page_before_the_first() {
        assertThatThrownBy(() -> routing().page(0).build().validate())
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("page must be >= 1, was 0");
    }

    @Test
    void accepts_a_page_size_from_one_to_the_largest() {
        assertThatCode(() -> routing().size(1).build().validate()).doesNotThrowAnyException();
        assertThatCode(() -> routing().size(MAX_SIZE).build().validate()).doesNotThrowAnyException();
    }

    @Test
    void refuses_a_page_size_out_of_bounds() {
        assertThatThrownBy(() -> routing().size(0).build().validate())
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("size must be >= 1, was 0");
        assertThatThrownBy(() -> routing().size(MAX_SIZE + 1).build().validate())
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("size must be <= " + MAX_SIZE + ", was " + (MAX_SIZE + 1));
    }

    @Test
    void refuses_a_window_ending_before_it_starts() {
        assertThatCode(() -> routing().from(1L).to(1L).build().validate()).doesNotThrowAnyException();
        assertThatThrownBy(() -> routing().from(2L).to(1L).build().validate())
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("from must be <= to, was from=2 to=1");
    }

    @Test
    void refuses_rule_effects_without_the_rules_they_narrow() {
        assertThatThrownBy(() -> routing().matchedRuleEffects(Set.of("MATCHED")).build().validate())
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("matchedRuleEffects narrows matchedRuleIds, which must be given too");
    }

    @Test
    void accepts_as_many_values_in_a_filter_as_one_clause_holds() {
        assertThatCode(() -> routing().requestIds(values(MAX_VALUES)).build().validate()).doesNotThrowAnyException();
    }

    @Test
    void refuses_more_values_in_a_filter_than_one_clause_holds() {
        assertThatThrownBy(() -> routing().requestIds(values(MAX_VALUES + 1)).build().validate())
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("requestIds must hold <= " + MAX_VALUES + " values, was " + (MAX_VALUES + 1));
    }

    @Test
    void refuses_a_blank_value_in_a_filter() {
        var withBlank = new HashSet<>(Set.of("req-1", " "));

        assertThatThrownBy(() -> routing().conversationIds(withBlank).build().validate())
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("conversationIds must not hold a blank value");
    }

    @Test
    void refuses_a_blank_rule_name_prefix_that_would_match_every_rule() {
        assertThatThrownBy(() -> routing().matchedRuleNamePrefixes(Set.of("")).build().validate())
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("matchedRuleNamePrefixes must not hold a blank value");
    }

    @Test
    void refuses_more_rule_name_prefixes_than_a_query_matches_on() {
        assertThatCode(() ->
            routing().matchedRuleNamePrefixes(values(MAX_RULE_NAME_PREFIXES)).build().validate()
        ).doesNotThrowAnyException();
        assertThatThrownBy(() -> routing().matchedRuleNamePrefixes(values(MAX_RULE_NAME_PREFIXES + 1)).build().validate())
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("matchedRuleNamePrefixes must hold <= " + MAX_RULE_NAME_PREFIXES + " values, was " + (MAX_RULE_NAME_PREFIXES + 1));
    }

    @Test
    void counts_ids_of_any_type_as_values_of_one_clause() {
        var bareIds = refs(MAX_VALUES, i -> new EntityRef(null, "id-" + i));

        assertThatCode(() -> routing().subjects(bareIds).build().validate()).doesNotThrowAnyException();
    }

    @Test
    void refuses_more_ids_of_any_type_than_one_clause_holds() {
        var bareIds = refs(MAX_VALUES + 1, i -> new EntityRef(null, "id-" + i));

        assertThatThrownBy(() -> routing().resources(bareIds).build().validate())
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("resources must hold <= " + MAX_VALUES + " references, was " + (MAX_VALUES + 1));
    }

    @Test
    void accepts_as_many_typed_subjects_and_resources_as_a_query_matches_on() {
        int half = MAX_TYPED_ENTITY_REFS / 2;

        assertThatCode(() ->
            routing()
                .subjects(refs(half, i -> new EntityRef("User", "u-" + i)))
                .resources(refs(MAX_TYPED_ENTITY_REFS - half, i -> new EntityRef("Doc", null)))
                .build()
                .validate()
        ).doesNotThrowAnyException();
    }

    @Test
    void refuses_more_typed_subjects_and_resources_together_than_a_query_matches_on() {
        int half = MAX_TYPED_ENTITY_REFS / 2;

        assertThatThrownBy(() ->
            routing()
                .subjects(refs(half, i -> new EntityRef("User", "u-" + i)))
                .resources(refs(MAX_TYPED_ENTITY_REFS - half + 1, i -> new EntityRef("Doc", "d-" + i)))
                .build()
                .validate()
        )
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage(
                "subjects and resources with a type must be <= " + MAX_TYPED_ENTITY_REFS + " together, was " + (MAX_TYPED_ENTITY_REFS + 1)
            );
    }

    @Test
    void accepts_references_in_an_immutable_set() {
        assertThatCode(() -> routing().subjects(Set.of(new EntityRef("User", "alice"))).build().validate()).doesNotThrowAnyException();
    }

    @Test
    void refuses_a_null_reference() {
        var withNull = new HashSet<EntityRef>();
        withNull.add(null);

        assertThatThrownBy(() -> routing().subjects(withNull).build().validate())
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("subjects must not hold a null reference");
    }

    @Test
    void refuses_a_reference_without_a_type_or_an_id() {
        assertThatThrownBy(() -> new EntityRef(" ", null))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("an entity reference needs a type, an id or both");
    }

    @Test
    void accepts_a_text_and_a_reason_fragment_up_to_the_longest_searched() {
        var longest = "a".repeat(MAX_TEXT_LENGTH);

        assertThatCode(() -> routing().text("  " + longest + "  ").reasonContains(longest).build().validate()).doesNotThrowAnyException();
    }

    @Test
    void refuses_a_text_longer_than_the_longest_searched() {
        assertThatThrownBy(() -> routing().text("a".repeat(MAX_TEXT_LENGTH + 1)).build().validate())
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("text must be <= " + MAX_TEXT_LENGTH + " characters, was " + (MAX_TEXT_LENGTH + 1));
    }

    @Test
    void refuses_a_reason_fragment_longer_than_the_longest_searched() {
        assertThatThrownBy(() -> routing().reasonContains("a".repeat(MAX_TEXT_LENGTH + 1)).build().validate())
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("reasonContains must be <= " + MAX_TEXT_LENGTH + " characters, was " + (MAX_TEXT_LENGTH + 1));
    }

    private static DecisionLogQuery.DecisionLogQueryBuilder routing() {
        return DecisionLogQuery.builder().decisionPointType("routing").apiIds(Set.of("api-1"));
    }

    private static Set<String> values(int count) {
        return IntStream.range(0, count)
            .mapToObj(i -> "value-" + i)
            .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private static Set<EntityRef> refs(int count, IntFunction<EntityRef> ref) {
        return IntStream.range(0, count).mapToObj(ref).collect(Collectors.toCollection(LinkedHashSet::new));
    }
}
