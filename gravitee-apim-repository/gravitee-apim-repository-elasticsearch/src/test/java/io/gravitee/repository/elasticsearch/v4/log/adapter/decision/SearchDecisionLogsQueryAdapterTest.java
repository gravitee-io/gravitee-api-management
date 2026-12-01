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

import static net.javacrumbs.jsonunit.assertj.JsonAssertions.assertThatJson;
import static net.javacrumbs.jsonunit.assertj.JsonAssertions.json;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.gravitee.repository.common.query.QueryContext;
import io.gravitee.repository.log.v4.model.decision.DecisionLogQuery;
import io.gravitee.repository.log.v4.model.decision.DecisionLogQuery.EntityRef;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class SearchDecisionLogsQueryAdapterTest {

    private static final QueryContext QUERY_CONTEXT = new QueryContext("org-1", "env-1");
    private static final int WINDOW = 10_000;

    @Test
    void reads_the_decisions_of_the_kind_on_the_apis_newest_first() {
        var result = SearchDecisionLogsQueryAdapter.adapt(QUERY_CONTEXT, routing().page(3).size(10).build(), WINDOW);

        assertThatJson(result).isEqualTo(
            """
            {
              "query": {
                "bool": {
                  "filter": [
                    { "term": { "org-id": "org-1" } },
                    { "term": { "env-id": "env-1" } },
                    { "term": { "decision-point-type": "routing" } },
                    { "terms": { "api-id": ["api-1"] } }
                  ]
                }
              },
              "from": 20,
              "size": 10,
              "track_total_hits": 10000,
              "sort": [
                { "@timestamp": { "order": "desc", "unmapped_type": "date" } },
                { "event-id": { "order": "asc", "unmapped_type": "keyword" } }
              ]
            }
            """
        );
    }

    @Test
    void narrows_on_every_field_given() {
        var result = SearchDecisionLogsQueryAdapter.adapt(
            QUERY_CONTEXT,
            routing()
                .phases(Set.of("RESOLVED"))
                .decisionPointIds(Set.of("routed"))
                .outcomes(Set.of("ALLOW"))
                .verdicts(Set.of("gpt-4o"))
                .reasons(Set.of("RULE"))
                .requestIds(Set.of("req-1"))
                .conversationIds(Set.of("conv-1"))
                .from(1000L)
                .to(2000L)
                .build(),
            WINDOW
        );

        assertThatJson(result)
            .inPath("$.query.bool.filter")
            .isArray()
            .hasSize(12)
            .contains(json("{ \"terms\": { \"phase\": [\"RESOLVED\"] } }"))
            .contains(json("{ \"terms\": { \"decision-point-id\": [\"routed\"] } }"))
            .contains(json("{ \"terms\": { \"outcome\": [\"ALLOW\"] } }"))
            .contains(json("{ \"terms\": { \"verdict\": [\"gpt-4o\"] } }"))
            .contains(json("{ \"terms\": { \"reasons\": [\"RULE\"] } }"))
            .contains(json("{ \"terms\": { \"request-id\": [\"req-1\"] } }"))
            .contains(json("{ \"terms\": { \"conversation-id\": [\"conv-1\"] } }"))
            .contains(json("{ \"range\": { \"@timestamp\": { \"gte\": 1000, \"lte\": 2000 } } }"));
    }

    @Test
    void holds_the_rule_and_its_effect_on_the_same_nested_rule() {
        var result = SearchDecisionLogsQueryAdapter.adapt(
            QUERY_CONTEXT,
            routing().matchedRuleIds(Set.of("rule-urgent")).matchedRuleEffects(Set.of("MATCHED")).build(),
            WINDOW
        );

        assertThatJson(result)
            .inPath("$.query.bool.filter")
            .isArray()
            .contains(
                json(
                    """
                    { "nested": {
                        "path": "matched-rules",
                        "ignore_unmapped": true,
                        "query": { "bool": { "filter": [
                          { "terms": { "matched-rules.id": ["rule-urgent"] } },
                          { "terms": { "matched-rules.effect": ["MATCHED"] } }
                        ] } }
                    } }
                    """
                )
            );
    }

    @Test
    void narrows_on_the_fields_every_kind_of_decision_reports() {
        var result = SearchDecisionLogsQueryAdapter.adapt(
            QUERY_CONTEXT,
            routing()
                .decisionPointVersions(Set.of("8"))
                .checkpoints(Set.of("request"))
                .callers(Set.of("pep"))
                .actions(Set.of("read"))
                .statuses(Set.of("error"))
                .indeterminateCauses(Set.of("ERROR"))
                .errorTypes(Set.of("evaluation_timeout"))
                .build(),
            WINDOW
        );

        assertThatJson(result)
            .inPath("$.query.bool.filter")
            .isArray()
            .hasSize(11)
            .contains(json("{ \"terms\": { \"decision-point-version\": [\"8\"] } }"))
            .contains(json("{ \"terms\": { \"checkpoint\": [\"request\"] } }"))
            .contains(json("{ \"terms\": { \"caller\": [\"pep\"] } }"))
            .contains(json("{ \"terms\": { \"action\": [\"read\"] } }"))
            .contains(json("{ \"terms\": { \"status\": [\"error\"] } }"))
            .contains(json("{ \"terms\": { \"indeterminate-cause\": [\"ERROR\"] } }"))
            .contains(json("{ \"terms\": { \"error-type\": [\"evaluation_timeout\"] } }"));
    }

    @Test
    void matches_a_rule_by_its_exact_name_or_the_start_of_it() {
        var result = SearchDecisionLogsQueryAdapter.adapt(
            QUERY_CONTEXT,
            routing().matchedRuleNames(Set.of("Urgent")).matchedRuleNamePrefixes(Set.of("Personal")).build(),
            WINDOW
        );

        assertThatJson(result)
            .inPath("$.query.bool.filter")
            .isArray()
            .contains(
                json(
                    """
                    { "nested": {
                        "path": "matched-rules",
                        "ignore_unmapped": true,
                        "query": { "bool": {
                          "should": [
                            { "terms": { "matched-rules.name": ["Urgent"] } },
                            { "prefix": { "matched-rules.name": "Personal" } }
                          ],
                          "minimum_should_match": 1
                        } }
                    } }
                    """
                )
            );
    }

    @Test
    void matches_a_rule_name_exactly_when_no_prefix_is_given() {
        var result = SearchDecisionLogsQueryAdapter.adapt(QUERY_CONTEXT, routing().matchedRuleNames(Set.of("Urgent")).build(), WINDOW);

        assertThatJson(result)
            .inPath("$.query.bool.filter")
            .isArray()
            .contains(
                json(
                    """
                    { "nested": {
                        "path": "matched-rules",
                        "ignore_unmapped": true,
                        "query": { "bool": {
                          "should": [ { "terms": { "matched-rules.name": ["Urgent"] } } ],
                          "minimum_should_match": 1
                        } }
                    } }
                    """
                )
            );
    }

    @Test
    void matches_a_subject_by_type_and_id_by_type_only_or_by_id_only() {
        var result = SearchDecisionLogsQueryAdapter.adapt(
            QUERY_CONTEXT,
            routing()
                .subjects(
                    new LinkedHashSet<>(List.of(new EntityRef("User", "alice"), new EntityRef("Agent", null), new EntityRef(null, "bob")))
                )
                .build(),
            WINDOW
        );

        assertThatJson(result)
            .inPath("$.query.bool.filter")
            .isArray()
            .contains(
                json(
                    """
                    { "bool": {
                        "should": [
                          { "bool": { "filter": [ { "term": { "subject-type": "User" } }, { "term": { "subject-id": "alice" } } ] } },
                          { "term": { "subject-type": "Agent" } },
                          { "terms": { "subject-id": ["bob"] } }
                        ],
                        "minimum_should_match": 1
                    } }
                    """
                )
            );
    }

    @Test
    void matches_a_single_resource_without_a_disjunction() {
        var result = SearchDecisionLogsQueryAdapter.adapt(
            QUERY_CONTEXT,
            routing().resources(Set.of(new EntityRef(null, "d1"))).build(),
            WINDOW
        );

        assertThatJson(result).inPath("$.query.bool.filter").isArray().contains(json("{ \"terms\": { \"resource-id\": [\"d1\"] } }"));
    }

    @Test
    void reads_no_notation_in_a_reference() {
        var result = SearchDecisionLogsQueryAdapter.adapt(
            QUERY_CONTEXT,
            routing().subjects(Set.of(new EntityRef(null, "User::alice"))).build(),
            WINDOW
        );

        assertThatJson(result)
            .inPath("$.query.bool.filter")
            .isArray()
            .contains(json("{ \"terms\": { \"subject-id\": [\"User::alice\"] } }"));
    }

    @Test
    void matches_a_fragment_of_a_reason_with_its_wildcards_escaped() {
        var result = SearchDecisionLogsQueryAdapter.adapt(QUERY_CONTEXT, routing().reasonContains("a*b?").build(), WINDOW);

        assertThatJson(result)
            .inPath("$.query.bool.filter")
            .isArray()
            .contains(json("{ \"wildcard\": { \"reasons\": { \"value\": \"*a\\\\*b\\\\?*\", \"case_insensitive\": true } } }"));
    }

    @Test
    void matches_a_fragment_of_a_reason_without_its_surrounding_spaces() {
        var result = SearchDecisionLogsQueryAdapter.adapt(QUERY_CONTEXT, routing().reasonContains("  applicable ").build(), WINDOW);

        assertThatJson(result)
            .inPath("$.query.bool.filter")
            .isArray()
            .contains(json("{ \"wildcard\": { \"reasons\": { \"value\": \"*applicable*\", \"case_insensitive\": true } } }"));
    }

    @Test
    void matches_the_text_on_the_request_a_reason_a_rule_or_an_api() {
        var result = SearchDecisionLogsQueryAdapter.adapt(
            QUERY_CONTEXT,
            routing().text("  phone ").textApiIds(Set.of("api-2")).build(),
            WINDOW
        );

        assertThatJson(result)
            .inPath("$.query.bool.filter")
            .isArray()
            .contains(
                json(
                    """
                    { "bool": {
                        "should": [
                          { "prefix": { "request-id": { "value": "phone", "case_insensitive": true } } },
                          { "wildcard": { "reasons": { "value": "*phone*", "case_insensitive": true } } },
                          { "nested": {
                              "path": "matched-rules",
                              "ignore_unmapped": true,
                              "query": { "wildcard": { "matched-rules.name": { "value": "*phone*", "case_insensitive": true } } }
                          } },
                          { "terms": { "api-id": ["api-2"] } }
                        ],
                        "minimum_should_match": 1
                    } }
                    """
                )
            );
    }

    @Test
    void leaves_out_a_blank_text_and_a_blank_reason() {
        var result = SearchDecisionLogsQueryAdapter.adapt(QUERY_CONTEXT, routing().text(" ").reasonContains("").build(), WINDOW);

        assertThatJson(result).inPath("$.query.bool.filter").isArray().hasSize(4);
    }

    @Test
    void matches_the_text_with_its_wildcards_escaped() {
        var result = SearchDecisionLogsQueryAdapter.adapt(QUERY_CONTEXT, routing().text("a*b?").build(), WINDOW);

        assertThatJson(result)
            .inPath("$.query.bool.filter")
            .isArray()
            .contains(
                json(
                    """
                    { "bool": {
                        "should": [
                          { "prefix": { "request-id": { "value": "a*b?", "case_insensitive": true } } },
                          { "wildcard": { "reasons": { "value": "*a\\\\*b\\\\?*", "case_insensitive": true } } },
                          { "nested": {
                              "path": "matched-rules",
                              "ignore_unmapped": true,
                              "query": { "wildcard": { "matched-rules.name": { "value": "*a\\\\*b\\\\?*", "case_insensitive": true } } }
                          } }
                        ],
                        "minimum_should_match": 1
                    } }
                    """
                )
            );
    }

    @Test
    void accepts_the_last_page_that_fits_in_the_result_window() {
        assertThatCode(() ->
            SearchDecisionLogsQueryAdapter.adapt(QUERY_CONTEXT, routing().page(10).size(1_000).build(), WINDOW)
        ).doesNotThrowAnyException();
    }

    @Test
    void refuses_a_page_past_the_result_window() {
        assertThatThrownBy(() -> SearchDecisionLogsQueryAdapter.adapt(QUERY_CONTEXT, routing().page(11).size(1_000).build(), WINDOW))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("Page 11 of 1000");
    }

    private static DecisionLogQuery.DecisionLogQueryBuilder routing() {
        return DecisionLogQuery.builder().decisionPointType("routing").apiIds(Set.of("api-1"));
    }
}
