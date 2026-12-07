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

import io.gravitee.elasticsearch.model.SearchHit;
import io.gravitee.elasticsearch.model.SearchResponse;
import io.gravitee.elasticsearch.utils.Type;
import io.gravitee.repository.log.v4.model.connection.ConnectionLogRequestIds;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;

public class SearchConnectionLogRequestIdsResponseAdapter {

    private SearchConnectionLogRequestIdsResponseAdapter() {}

    /**
     * @param limit the most ids the search read, as given to {@link SearchConnectionLogRequestIdsQueryAdapter#adapt}
     */
    public static ConnectionLogRequestIds adapt(SearchResponse response, int limit) {
        var hits = response.getSearchHits();
        if (hits == null || hits.getHits() == null) {
            return ConnectionLogRequestIds.NONE;
        }
        var requestIds = new LinkedHashSet<String>();
        hits
            .getHits()
            .stream()
            .map(SearchConnectionLogRequestIdsResponseAdapter::requestId)
            .filter(Objects::nonNull)
            .forEach(requestIds::add);
        var total = hits.getTotal() == null ? 0 : hits.getTotal().getValue();
        return new ConnectionLogRequestIds(List.copyOf(requestIds), total <= limit);
    }

    /** Null for a v4 log written without a request id: no metrics row can match it. */
    private static String requestId(SearchHit hit) {
        if (hit.getIndex() != null && hit.getIndex().contains(Type.V4_LOG.getType())) {
            var sort = hit.getSort() == null || hit.getSort().isEmpty() ? null : hit.getSort().getLast();
            return sort == null ? null : sort.getS();
        }
        return hit.getId();
    }
}
