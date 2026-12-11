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

import io.gravitee.repository.elasticsearch.utils.ElasticsearchDsl.Aggs;
import io.gravitee.repository.elasticsearch.utils.ElasticsearchDsl.Keys;
import io.gravitee.repository.elasticsearch.utils.ElasticsearchDsl.Sort;
import io.gravitee.repository.elasticsearch.v4.shared.ConnectionEndFirst;
import io.gravitee.repository.log.v4.model.connection.ConnectionLogDetailQuery;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;

/**
 * Reads the request ids of the newest connection logs a filter selects, from doc values only: a log document holds
 * request and response bodies, and loading them for thousands of rows costs more than the search itself.
 */
public class SearchConnectionLogRequestIdsQueryAdapter {

    private static final String REQUEST_ID = "request-id";

    private SearchConnectionLogRequestIdsQueryAdapter() {}

    /**
     * @param limit the most ids to read; one more is counted, to tell whether others were left out
     */
    public static String adapt(ConnectionLogDetailQuery.Filter filter, int limit) {
        var search = new JsonObject()
            .put(Keys.FROM, 0)
            .put(Keys.SIZE, limit)
            .put(Keys.SOURCE, false)
            .put(Keys.TRACK_TOTAL_HITS, limit + 1)
            .put(Aggs.SORT, sort());
        var query = SearchConnectionLogDetailQueryAdapter.buildElasticQuery(filter);
        if (query != null) {
            search.put(Keys.QUERY, query);
        }
        return search.encode();
    }

    /**
     * The details search's order, then the request id: the client keeps a hit's sort values but not its doc value
     * fields, so the id is read from the last sort value. A v2 log has no {@code request-id}: its document id is the request id.
     * On v4 logs the request id also breaks timestamp ties, so the cut at the limit is the same on every call. A sort on it can keep
     * Elasticsearch from skipping non-competitive hits (APIM-15376): only payload searches pay it, and their body query
     * already reads every match.
     */
    private static JsonArray sort() {
        return JsonArray.of(
            JsonObject.of(Keys.TIMESTAMP, JsonObject.of(Aggs.ORDER, Sort.DESC)),
            ConnectionEndFirst.sort(),
            JsonObject.of(REQUEST_ID, JsonObject.of(Aggs.ORDER, Sort.DESC, Sort.UNMAPPED_TYPE, "keyword"))
        );
    }
}
