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
package io.gravitee.repository.log.v4.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.repository.common.query.QueryContext;
import io.gravitee.repository.log.v4.model.LogResponse;
import io.gravitee.repository.log.v4.model.connection.ConnectionLogDetail;
import io.gravitee.repository.log.v4.model.connection.ConnectionLogDetailQuery;
import io.gravitee.repository.log.v4.model.message.AggregatedMessageLog;
import io.gravitee.repository.log.v4.model.message.MessageLogQuery;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * A repository that predates the request ids search only implements the abstract methods, so the default method has
 * to give it the newest request ids from the details search.
 */
class LogRepositoryDefaultsTest {

    private static final QueryContext CONTEXT = new QueryContext("org", "env");
    private static final ConnectionLogDetailQuery.Filter FILTER = ConnectionLogDetailQuery.Filter.builder().bodyText("needle").build();

    @Test
    void should_return_the_request_ids_of_the_first_page_of_details_each_once() throws Exception {
        var repository = new DetailsOnlyRepository(3, List.of("newest", "middle", "newest", "oldest"));

        var requestIds = repository.searchConnectionLogRequestIds(CONTEXT, FILTER, List.of(DefinitionVersion.V4));

        assertThat(requestIds.requestIds()).containsExactly("newest", "middle", "oldest");
        assertThat(requestIds.complete()).isTrue();
        assertThat(repository.queries)
            .singleElement()
            .satisfies(query -> {
                assertThat(query.getFilter()).isSameAs(FILTER);
                assertThat(query.getPage()).isEqualTo(1);
                assertThat(query.getSize()).isEqualTo(LogRepository.DEFAULT_REQUEST_IDS_LIMIT);
            });
    }

    @Test
    void should_say_the_request_ids_are_not_every_match_when_the_details_count_more_than_the_page() throws Exception {
        var repository = new DetailsOnlyRepository(LogRepository.DEFAULT_REQUEST_IDS_LIMIT + 1, List.of("newest", "oldest"));

        var requestIds = repository.searchConnectionLogRequestIds(CONTEXT, FILTER, List.of(DefinitionVersion.V4));

        assertThat(requestIds.complete()).isFalse();
    }

    @Test
    void should_say_the_request_ids_are_every_match_when_the_details_count_exactly_the_page() throws Exception {
        var repository = new DetailsOnlyRepository(2, List.of("newest", "oldest"));

        var requestIds = repository.searchConnectionLogRequestIds(CONTEXT, FILTER, List.of(DefinitionVersion.V4));

        assertThat(requestIds.complete()).isTrue();
    }

    @Test
    void should_skip_a_log_written_without_a_request_id() throws Exception {
        var repository = new DetailsOnlyRepository(3, Arrays.asList("newest", null, "oldest"));

        var requestIds = repository.searchConnectionLogRequestIds(CONTEXT, FILTER, List.of(DefinitionVersion.V4));

        assertThat(requestIds.requestIds()).containsExactly("newest", "oldest");
    }

    private static class DetailsOnlyRepository implements LogRepository {

        private final long total;
        private final List<String> requestIds;
        private final List<ConnectionLogDetailQuery> queries = new ArrayList<>();

        DetailsOnlyRepository(long total, List<String> requestIds) {
            this.total = total;
            this.requestIds = requestIds;
        }

        @Override
        public Optional<ConnectionLogDetail> searchConnectionLogDetail(QueryContext queryContext, ConnectionLogDetailQuery query) {
            return Optional.empty();
        }

        @Override
        public LogResponse<ConnectionLogDetail> searchConnectionLogDetails(QueryContext queryContext, ConnectionLogDetailQuery query) {
            queries.add(query);
            return new LogResponse<>(
                total,
                requestIds
                    .stream()
                    .map(id -> ConnectionLogDetail.builder().requestId(id).build())
                    .toList()
            );
        }

        @Override
        public LogResponse<AggregatedMessageLog> searchAggregatedMessageLog(QueryContext queryContext, MessageLogQuery query) {
            return new LogResponse<>(0, List.of());
        }
    }
}
