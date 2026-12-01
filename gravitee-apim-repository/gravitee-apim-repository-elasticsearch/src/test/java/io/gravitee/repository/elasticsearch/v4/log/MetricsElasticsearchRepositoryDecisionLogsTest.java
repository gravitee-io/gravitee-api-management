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
package io.gravitee.repository.elasticsearch.v4.log;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import io.gravitee.repository.analytics.AnalyticsException;
import io.gravitee.repository.common.query.QueryContext;
import io.gravitee.repository.elasticsearch.AbstractElasticsearchRepositoryTest;
import io.gravitee.repository.elasticsearch.TimeProvider;
import io.gravitee.repository.elasticsearch.configuration.RepositoryConfiguration;
import io.gravitee.repository.log.v4.model.decision.DecisionLog;
import io.gravitee.repository.log.v4.model.decision.DecisionLogLookup;
import io.gravitee.repository.log.v4.model.decision.DecisionLogQuery;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Runs the decision search against a real Elasticsearch, on decisions of several kinds, so the query is checked against the
 * mapping the index template actually produces.
 */
public class MetricsElasticsearchRepositoryDecisionLogsTest extends AbstractElasticsearchRepositoryTest {

    private static final String LLM_API_ID = "llm-api-001";
    private static final String GUARDRAIL_API_ID = "guardrail-api-001";
    private static final String PHASES_API_ID = "llm-api-phases";

    private final QueryContext queryContext = new QueryContext("org#1", "env#1");

    @Autowired
    private MetricsElasticsearchRepository metricsV4Repository;

    @Autowired
    private RepositoryConfiguration configuration;

    @Test
    void should_read_the_decisions_of_a_kind_newest_first() throws AnalyticsException {
        var result = metricsV4Repository.searchDecisionLogs(queryContext, routing().build());

        assertThat(result.total()).isEqualTo(4);
        assertThat(result.data()).extracting(DecisionLog::eventId).containsExactly("rt-001", "rt-002", "rt-003", "rt-004");
    }

    @Test
    void should_read_a_decision_as_reported() throws AnalyticsException {
        var decision = metricsV4Repository
            .searchDecisionLogs(queryContext, routing().requestIds(Set.of("req-r-1")).build())
            .data()
            .getFirst();

        assertThat(decision.decisionPointType()).isEqualTo("routing");
        assertThat(decision.decisionPointId()).isEqualTo("routed");
        assertThat(decision.verdict()).isEqualTo("gpt-4o");
        assertThat(decision.reasons()).containsExactly("RULE");
        assertThat(decision.conversationId()).isEqualTo("conv-1");
        assertThat(decision.durationNanos()).isEqualTo(1_640_000_000L);
        assertThat(decision.matchedRules())
            .extracting(DecisionLog.MatchedRule::id, DecisionLog.MatchedRule::effect)
            .containsExactly(tuple("rule-private", "NOT_MATCHED"), tuple("rule-urgent", "MATCHED"));
        assertThat(decision.additionalMetrics()).containsKey("json_aihub_routing");
    }

    @Test
    void should_read_another_kind_with_the_same_search() throws AnalyticsException {
        var result = metricsV4Repository.searchDecisionLogs(
            queryContext,
            DecisionLogQuery.builder().decisionPointType("guardrail").apiIds(Set.of(GUARDRAIL_API_ID)).build()
        );

        assertThat(result.total()).isEqualTo(5);
        assertThat(result.data()).extracting(DecisionLog::decisionPointType).containsOnly("guardrail");
    }

    @Test
    void should_narrow_on_the_decision_point() throws AnalyticsException {
        var result = metricsV4Repository.searchDecisionLogs(queryContext, routing().decisionPointIds(Set.of("other")).build());

        assertThat(result.data()).extracting(DecisionLog::eventId).containsExactly("rt-003");
    }

    @Test
    void should_narrow_on_the_reason() throws AnalyticsException {
        var result = metricsV4Repository.searchDecisionLogs(queryContext, routing().reasons(Set.of("NO_MATCH")).build());

        assertThat(result.data()).extracting(DecisionLog::eventId).containsExactly("rt-002");
    }

    @Test
    void should_narrow_on_a_rule_with_its_effect_on_that_same_rule() throws AnalyticsException {
        var result = metricsV4Repository.searchDecisionLogs(
            queryContext,
            routing().matchedRuleIds(Set.of("rule-urgent")).matchedRuleEffects(Set.of("MATCHED")).build()
        );

        assertThat(result.data()).extracting(DecisionLog::eventId).containsExactly("rt-001");
    }

    @Test
    void should_narrow_on_a_rule_whatever_its_effect() throws AnalyticsException {
        var result = metricsV4Repository.searchDecisionLogs(queryContext, routing().matchedRuleIds(Set.of("rule-urgent")).build());

        assertThat(result.data()).extracting(DecisionLog::eventId).containsExactly("rt-001", "rt-002");
    }

    @Test
    void should_narrow_on_the_conversation() throws AnalyticsException {
        var result = metricsV4Repository.searchDecisionLogs(queryContext, routing().conversationIds(Set.of("conv-1")).build());

        assertThat(result.data()).extracting(DecisionLog::eventId).containsExactly("rt-001", "rt-004");
    }

    @Test
    void should_narrow_on_the_checkpoint() throws AnalyticsException {
        var result = metricsV4Repository.searchDecisionLogs(queryContext, routing().checkpoints(Set.of("response")).build());

        assertThat(result.data()).extracting(DecisionLog::eventId).containsExactly("rt-004");
    }

    @Test
    void should_narrow_on_a_phase_before_the_decision_is_resolved() throws AnalyticsException {
        var result = metricsV4Repository.searchDecisionLogs(queryContext, routing().phases(Set.of("REQUESTED")).build());

        assertThat(result.data()).extracting(DecisionLog::eventId).containsExactly("rt-004");
    }

    @Test
    void should_narrow_on_a_window_closed_on_both_sides() throws AnalyticsException {
        var now = TimeProvider.now();
        var result = metricsV4Repository.searchDecisionLogs(
            queryContext,
            routing().from(now.minusSeconds(90).toEpochMilli()).to(now.minusSeconds(30).toEpochMilli()).build()
        );

        assertThat(result.total()).isEqualTo(1);
        assertThat(result.data()).extracting(DecisionLog::eventId).containsExactly("rt-002");
    }

    @Test
    void should_refuse_a_query_without_a_kind_as_the_callers_error() {
        var query = DecisionLogQuery.builder().apiIds(Set.of(LLM_API_ID)).build();

        assertThatThrownBy(() -> metricsV4Repository.searchDecisionLogs(queryContext, query))
            .isExactlyInstanceOf(IllegalArgumentException.class)
            .hasMessage("decisionPointType must be given");
    }

    @Test
    void should_refuse_a_page_past_the_result_window_as_the_callers_error() {
        int size = 100;
        int lastPage = configuration.getMaxResultWindow() / size;

        assertThatThrownBy(() -> metricsV4Repository.searchDecisionLogs(queryContext, routing().page(lastPage + 1).size(size).build()))
            .isExactlyInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("Page " + (lastPage + 1) + " of " + size);
    }

    @Test
    void should_serve_the_last_page_that_fits_in_the_result_window() throws AnalyticsException {
        int size = 100;
        int lastPage = configuration.getMaxResultWindow() / size;

        var result = metricsV4Repository.searchDecisionLogs(queryContext, routing().page(lastPage).size(size).build());

        assertThat(result.total()).isEqualTo(4);
        assertThat(result.data()).isEmpty();
    }

    @Test
    void should_find_a_decision_whatever_its_phase() throws AnalyticsException {
        var decision = metricsV4Repository.findDecisionLog(
            queryContext,
            DecisionLogLookup.builder().decisionPointType("routing").apiId(LLM_API_ID).eventId("rt-004").build()
        );

        assertThat(decision).map(DecisionLog::phase).contains("REQUESTED");
    }

    @Test
    void should_find_the_latest_phase_reported_of_a_decision_when_no_phase_is_asked() throws AnalyticsException {
        var decision = metricsV4Repository.findDecisionLog(
            queryContext,
            DecisionLogLookup.builder().decisionPointType("routing").apiId(PHASES_API_ID).eventId("rt-phased").build()
        );

        assertThat(decision).map(DecisionLog::phase).contains("RESOLVED");
    }

    @Test
    void should_find_the_phase_asked_of_a_decision() throws AnalyticsException {
        var decision = metricsV4Repository.findDecisionLog(
            queryContext,
            DecisionLogLookup.builder().decisionPointType("routing").apiId(PHASES_API_ID).eventId("rt-phased").phase("REQUESTED").build()
        );

        assertThat(decision).map(DecisionLog::phase).contains("REQUESTED");
    }

    @Test
    void should_not_find_a_decision_of_another_kind() throws AnalyticsException {
        var decision = metricsV4Repository.findDecisionLog(
            queryContext,
            DecisionLogLookup.builder().decisionPointType("guardrail").apiId(LLM_API_ID).eventId("rt-001").build()
        );

        assertThat(decision).isEmpty();
    }

    @Test
    void should_not_read_another_environment() throws AnalyticsException {
        var result = metricsV4Repository.searchDecisionLogs(new QueryContext("org#1", "env#2"), routing().build());

        assertThat(result.total()).isZero();
    }

    private static DecisionLogQuery.DecisionLogQueryBuilder routing() {
        return DecisionLogQuery.builder().decisionPointType("routing").apiIds(Set.of(LLM_API_ID));
    }
}
