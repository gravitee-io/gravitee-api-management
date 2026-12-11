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

import static net.javacrumbs.jsonunit.assertj.JsonAssertions.assertThatJson;

import io.gravitee.repository.log.v4.model.connection.ConnectionLogDetailQuery;
import io.vertx.core.json.JsonObject;
import java.util.Set;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class SearchConnectionLogRequestIdsQueryAdapterTest {

    @Test
    void should_read_the_newest_logs_up_to_the_limit_without_their_source_and_count_one_more() {
        var result = SearchConnectionLogRequestIdsQueryAdapter.adapt(ConnectionLogDetailQuery.Filter.builder().build(), 10_000);

        assertThatJson(result).isEqualTo(
            """
            {
              "from": 0,
              "size": 10000,
              "_source": false,
              "track_total_hits": 10001,
              "sort": [
                { "@timestamp": { "order": "desc" } },
                { "request-ended": { "order": "desc", "unmapped_type": "boolean" } },
                { "request-id": { "order": "desc", "unmapped_type": "keyword" } }
              ]
            }
            """
        );
    }

    @Test
    void should_select_the_logs_the_details_search_selects() {
        var filter = ConnectionLogDetailQuery.Filter.builder().apiIds(Set.of("api-1")).from(1L).to(2L).bodyText("needle").build();

        var result = SearchConnectionLogRequestIdsQueryAdapter.adapt(filter, 3);

        var detailsSearch = new JsonObject(
            SearchConnectionLogDetailQueryAdapter.adapt(ConnectionLogDetailQuery.builder().filter(filter).build())
        );
        assertThatJson(result).node("query").isEqualTo(detailsSearch.getJsonObject("query").encode());
    }
}
