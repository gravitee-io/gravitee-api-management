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
package io.gravitee.repository.noop.log.v4;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.gravitee.repository.common.query.QueryContext;
import io.gravitee.repository.log.v4.model.decision.DecisionLogLookup;
import io.gravitee.repository.log.v4.model.decision.DecisionLogQuery;
import java.util.Set;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class NoOpMetricsRepositoryDecisionLogsTest {

    private static final QueryContext QUERY_CONTEXT = new QueryContext("org-1", "env-1");

    private final NoOpMetricsRepository repository = new NoOpMetricsRepository();

    @Test
    void reads_no_decision() {
        var result = repository.searchDecisionLogs(
            QUERY_CONTEXT,
            DecisionLogQuery.builder().decisionPointType("routing").apiIds(Set.of("api-1")).build()
        );

        assertThat(result.total()).isZero();
        assertThat(result.data()).isEmpty();
    }

    @Test
    void refuses_the_queries_every_repository_refuses() {
        var query = DecisionLogQuery.builder().apiIds(Set.of("api-1")).build();

        assertThatThrownBy(() -> repository.searchDecisionLogs(QUERY_CONTEXT, query))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("decisionPointType must be given");
    }

    @Test
    void finds_no_decision() {
        var lookup = DecisionLogLookup.builder().decisionPointType("routing").apiId("api-1").eventId("evt-1").build();

        assertThat(repository.findDecisionLog(QUERY_CONTEXT, lookup)).isEmpty();
    }
}
