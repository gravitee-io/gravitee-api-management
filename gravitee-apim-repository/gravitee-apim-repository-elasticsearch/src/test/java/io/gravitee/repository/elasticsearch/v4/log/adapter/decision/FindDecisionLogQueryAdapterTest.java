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

import io.gravitee.repository.common.query.QueryContext;
import io.gravitee.repository.log.v4.model.decision.DecisionLogLookup;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class FindDecisionLogQueryAdapterTest {

    @Test
    void reads_the_latest_phase_reported_of_one_decision_of_the_kind_by_its_event_within_the_api_and_the_environment() {
        var result = FindDecisionLogQueryAdapter.adapt(
            new QueryContext("org-1", "env-1"),
            DecisionLogLookup.builder().decisionPointType("authz").apiId("api-1").eventId("evt-1").build()
        );

        assertThatJson(result).isEqualTo(
            """
            {
              "query": {
                "bool": {
                  "filter": [
                    { "term": { "org-id": "org-1" } },
                    { "term": { "env-id": "env-1" } },
                    { "term": { "decision-point-type": "authz" } },
                    { "term": { "api-id": "api-1" } },
                    { "term": { "event-id": "evt-1" } }
                  ]
                }
              },
              "size": 1,
              "sort": [ { "@timestamp": { "order": "desc", "unmapped_type": "date" } } ]
            }
            """
        );
    }

    @Test
    void reads_the_phase_given() {
        var result = FindDecisionLogQueryAdapter.adapt(
            new QueryContext("org-1", "env-1"),
            DecisionLogLookup.builder().decisionPointType("authz").apiId("api-1").eventId("evt-1").phase("RESOLVED").build()
        );

        assertThatJson(result)
            .inPath("$.query.bool.filter")
            .isArray()
            .hasSize(6)
            .contains(json("{ \"term\": { \"phase\": \"RESOLVED\" } }"));
    }
}
