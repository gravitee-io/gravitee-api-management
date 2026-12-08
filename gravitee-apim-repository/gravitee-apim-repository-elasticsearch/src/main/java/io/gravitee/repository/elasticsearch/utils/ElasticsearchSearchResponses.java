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
package io.gravitee.repository.elasticsearch.utils;

import io.gravitee.elasticsearch.model.SearchHit;
import io.gravitee.elasticsearch.model.SearchHits;
import io.gravitee.elasticsearch.model.SearchResponse;
import java.util.List;

/**
 * Reads the hits section of an Elasticsearch search response, which the client leaves null, in whole or in part, when
 * the response has none, so that a parser does not repeat the null checks. Meant for the new response parsers of this
 * module.
 *
 * @author GraviteeSource Team
 */
public final class ElasticsearchSearchResponses {

    private ElasticsearchSearchResponses() {}

    /** The {@code hits.hits} of the response, in their order; empty when the response has none. */
    public static List<SearchHit> hits(SearchResponse response) {
        SearchHits searchHits = response.getSearchHits();
        return searchHits != null && searchHits.getHits() != null ? searchHits.getHits() : List.of();
    }

    /** The {@code hits.total} of the response; 0 when the response has none. */
    public static long total(SearchResponse response) {
        SearchHits searchHits = response.getSearchHits();
        return searchHits != null && searchHits.getTotal() != null ? searchHits.getTotal().getValue() : 0L;
    }
}
