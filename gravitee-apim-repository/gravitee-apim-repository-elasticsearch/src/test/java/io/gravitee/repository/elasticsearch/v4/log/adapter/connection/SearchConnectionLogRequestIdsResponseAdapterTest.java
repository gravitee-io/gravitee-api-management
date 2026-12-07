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
package io.gravitee.repository.elasticsearch.v4.log.adapter.connection;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.elasticsearch.model.SearchResponse;
import io.gravitee.repository.log.v4.model.connection.ConnectionLogRequestIds;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class SearchConnectionLogRequestIdsResponseAdapterTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void should_read_a_v4_id_from_the_last_sort_value_and_a_v2_id_from_the_document_id_each_once_in_order() throws Exception {
        var response = response(
            """
            {
              "hits": {
                "total": { "value": 4, "relation": "eq" },
                "hits": [
                  { "_index": "gravitee-v4-log-2026.12.01", "_id": "doc-1", "sort": [1796158195000, 1, "request-3"] },
                  { "_index": "gravitee-log-2026.12.01", "_id": "request-2", "sort": [1796158190000, 1, null] },
                  { "_index": "gravitee-v4-log-2026.12.01", "_id": "doc-2", "sort": [1796158185000, 0, "request-3"] },
                  { "_index": "gravitee-v4-log-2026.12.01", "_id": "doc-3", "sort": [1796158180000, 1, "request-1"] }
                ]
              }
            }
            """
        );

        var result = SearchConnectionLogRequestIdsResponseAdapter.adapt(response, 4);

        assertThat(result.requestIds()).containsExactly("request-3", "request-2", "request-1");
        assertThat(result.complete()).isTrue();
    }

    @Test
    void should_skip_a_v4_log_written_without_a_request_id() throws Exception {
        var response = response(
            """
            {
              "hits": {
                "total": { "value": 2, "relation": "eq" },
                "hits": [
                  { "_index": "gravitee-v4-log-2026.12.01", "_id": "doc-1", "sort": [1796158195000, 1, null] },
                  { "_index": "gravitee-v4-log-2026.12.01", "_id": "doc-2", "sort": [1796158190000, 1, "request-1"] }
                ]
              }
            }
            """
        );

        var result = SearchConnectionLogRequestIdsResponseAdapter.adapt(response, 2);

        assertThat(result.requestIds()).containsExactly("request-1");
        assertThat(result.complete()).isTrue();
    }

    @Test
    void should_say_others_were_left_out_when_more_logs_match_than_the_limit() throws Exception {
        var response = response(
            """
            {
              "hits": {
                "total": { "value": 2, "relation": "gte" },
                "hits": [ { "_index": "gravitee-v4-log-2026.12.01", "_id": "doc-1", "sort": [1796158195000, 1, "request-1"] } ]
              }
            }
            """
        );

        var result = SearchConnectionLogRequestIdsResponseAdapter.adapt(response, 1);

        assertThat(result.requestIds()).containsExactly("request-1");
        assertThat(result.complete()).isFalse();
    }

    @Test
    void should_return_none_without_hits() {
        assertThat(SearchConnectionLogRequestIdsResponseAdapter.adapt(new SearchResponse(), 10)).isEqualTo(ConnectionLogRequestIds.NONE);
    }

    private SearchResponse response(String json) throws Exception {
        return objectMapper.readValue(json, SearchResponse.class);
    }
}
