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

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.elasticsearch.model.SearchHit;
import io.gravitee.elasticsearch.model.SearchHits;
import io.gravitee.elasticsearch.model.SearchResponse;
import io.gravitee.elasticsearch.model.TotalHits;
import io.gravitee.repository.log.v4.model.decision.DecisionLog;
import java.util.List;
import java.util.Map;
import lombok.SneakyThrows;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class SearchDecisionLogsResponseAdapterTest {

    private static final int WINDOW = 10_000;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void returns_an_empty_page_when_the_search_had_no_hits() {
        var response = SearchDecisionLogsResponseAdapter.adapt(new SearchResponse(), WINDOW);

        assertThat(response.total()).isZero();
        assertThat(response.data()).isEmpty();
    }

    @Test
    void caps_the_total_to_the_rows_a_search_serves() {
        var response = SearchDecisionLogsResponseAdapter.adapt(responseOf("{ \"event-id\": \"evt-1\" }", 25_000L), WINDOW);

        assertThat(response.total()).isEqualTo(WINDOW);
        assertThat(response.data()).extracting(DecisionLog::eventId).containsExactly("evt-1");
    }

    @Test
    void flags_a_count_that_reached_the_window_as_a_lower_bound() {
        var response = SearchDecisionLogsResponseAdapter.adapt(responseOf("{ \"event-id\": \"evt-1\" }", WINDOW), WINDOW);

        assertThat(response.totalIsLowerBound()).isTrue();
    }

    @Test
    void keeps_a_count_below_the_window_exact() {
        var response = SearchDecisionLogsResponseAdapter.adapt(responseOf("{ \"event-id\": \"evt-1\" }", WINDOW - 1), WINDOW);

        assertThat(response.totalIsLowerBound()).isFalse();
    }

    @Test
    void finds_no_decision_when_the_lookup_came_back_without_hits() {
        var withoutHitList = new SearchResponse();
        withoutHitList.setSearchHits(new SearchHits());
        var withEmptyHitList = new SearchResponse();
        var emptyHits = new SearchHits();
        emptyHits.setHits(List.of());
        withEmptyHitList.setSearchHits(emptyHits);

        assertThat(SearchDecisionLogsResponseAdapter.adaptFirst(new SearchResponse())).isEmpty();
        assertThat(SearchDecisionLogsResponseAdapter.adaptFirst(withoutHitList)).isEmpty();
        assertThat(SearchDecisionLogsResponseAdapter.adaptFirst(withEmptyHitList)).isEmpty();
    }

    @Test
    void reads_every_field_the_decisions_stream_declares() {
        var decision = SearchDecisionLogsResponseAdapter.adaptFirst(
            responseOf(
                """
                {
                  "@timestamp": "2026-12-01T10:00:00.000Z", "org-id": "org-1", "env-id": "env-1", "gw-id": "gw-1",
                  "api-id": "api-1", "plan-id": "plan-1", "app-id": "app-1", "event-id": "evt-1", "case-id": "case-1",
                  "batch-id": "batch-1", "phase": "RESOLVED", "decision-point-type": "authz", "decision-point-id": "pdp-1",
                  "decision-point-version": "8", "checkpoint": "request", "caller": "pep", "subject-type": "User",
                  "subject-id": "alice", "actor-type": "agent", "actor-id": "bot", "action": "read", "resource-type": "Doc",
                  "resource-id": "d1", "args-hash": "h", "outcome": "ALLOW", "enforced": "ALLOW", "verdict": "PERMIT",
                  "indeterminate-cause": "NONE", "confidence": 0.9, "reasons": ["ok"], "transformed": true,
                  "transformation-type": "redact", "required-approver": "admin", "decider-type": "llm", "decider-id": "judge",
                  "channel": "http", "request-id": "req-1", "trace-id": "trace-1", "conversation-id": "conv-1",
                  "mission-id": "mission-1", "status": "success", "error-type": "none", "duration-nanos": 1000,
                  "waited-nanos": 10, "additional-metrics": { "int_authz_batch-index": 1 },
                  "matched-rules": [ { "id": "r1", "name": "allow", "version": "2", "effect": "PERMIT", "annotations": { "location": "body", "count": 2 } } ]
                }
                """,
                1L
            )
        ).orElseThrow();

        assertThat(decision).isEqualTo(
            DecisionLog.builder()
                .eventId("evt-1")
                .timestamp(1_796_119_200_000L)
                .organizationId("org-1")
                .environmentId("env-1")
                .gatewayId("gw-1")
                .apiId("api-1")
                .planId("plan-1")
                .applicationId("app-1")
                .caseId("case-1")
                .batchId("batch-1")
                .phase("RESOLVED")
                .decisionPointType("authz")
                .decisionPointId("pdp-1")
                .decisionPointVersion("8")
                .checkpoint("request")
                .caller("pep")
                .subjectType("User")
                .subjectId("alice")
                .actorType("agent")
                .actorId("bot")
                .action("read")
                .resourceType("Doc")
                .resourceId("d1")
                .argsHash("h")
                .outcome("ALLOW")
                .enforced("ALLOW")
                .verdict("PERMIT")
                .indeterminateCause("NONE")
                .confidence(0.9)
                .reasons(List.of("ok"))
                .matchedRules(
                    List.of(
                        DecisionLog.MatchedRule.builder()
                            .id("r1")
                            .name("allow")
                            .version("2")
                            .effect("PERMIT")
                            .annotations(Map.of("location", "body", "count", "2"))
                            .build()
                    )
                )
                .transformed(true)
                .transformationType("redact")
                .requiredApprover("admin")
                .deciderType("llm")
                .deciderId("judge")
                .channel("http")
                .requestId("req-1")
                .traceId("trace-1")
                .conversationId("conv-1")
                .missionId("mission-1")
                .status("success")
                .errorType("none")
                .durationNanos(1000L)
                .waitedNanos(10L)
                .additionalMetrics(Map.of("int_authz_batch-index", 1))
                .build()
        );
    }

    @Test
    void skips_a_matched_rule_that_is_not_an_object_and_reads_absent_fields_as_null() {
        var decision = SearchDecisionLogsResponseAdapter.adaptFirst(
            responseOf("{ \"event-id\": \"evt-1\", \"matched-rules\": [\"broken\", { \"id\": \"r1\" }] }", 1L)
        ).orElseThrow();

        assertThat(decision.matchedRules()).containsExactly(DecisionLog.MatchedRule.builder().id("r1").annotations(Map.of()).build());
        assertThat(decision.verdict()).isNull();
        assertThat(decision.confidence()).isNull();
        assertThat(decision.transformed()).isNull();
    }

    @SneakyThrows
    private SearchResponse responseOf(String source, long total) {
        var response = new SearchResponse();
        var hits = new SearchHits();
        var hit = new SearchHit();
        hit.setSource(objectMapper.readTree(source));
        hits.setHits(List.of(hit));
        hits.setTotal(new TotalHits(total));
        response.setSearchHits(hits);
        return response;
    }
}
