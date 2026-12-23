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
package io.gravitee.repository.elasticsearch.v4.shared;

import static io.gravitee.repository.elasticsearch.utils.ElasticsearchDsl.Keys.BOOL;
import static io.gravitee.repository.elasticsearch.utils.ElasticsearchDsl.Query.EXISTS;
import static io.gravitee.repository.elasticsearch.utils.ElasticsearchDsl.Query.MINIMUM_SHOULD_MATCH;
import static io.gravitee.repository.elasticsearch.utils.ElasticsearchDsl.Query.MUST_NOT;
import static io.gravitee.repository.elasticsearch.utils.ElasticsearchDsl.Query.PREFIX;
import static io.gravitee.repository.elasticsearch.utils.ElasticsearchDsl.Query.SHOULD;
import static io.gravitee.repository.elasticsearch.utils.ElasticsearchDsl.Query.TERM;
import static io.gravitee.repository.elasticsearch.utils.ElasticsearchDsl.Tokens.FIELD;

import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import java.util.List;

/**
 * Elasticsearch clauses shared by the analytics engine and the connection-log search.
 * A prefix is matched as typed: no leading slash and no trailing wildcard.
 */
public final class FieldClauses {

    private FieldClauses() {}

    public static JsonObject prefix(String field, String value) {
        return JsonObject.of(PREFIX, JsonObject.of(field, value));
    }

    /**
     * The clause for one endpoint match: a single prefix, or a should of prefixes and exact terms.
     * An exact term is how a host copied with only the default port also matches the bare host.
     */
    public static JsonObject endpointMatch(String field, List<String> prefixes, List<String> exact) {
        if (prefixes.size() == 1 && exact.isEmpty()) {
            return prefix(field, prefixes.getFirst());
        }
        var should = new JsonArray();
        prefixes.forEach(value -> should.add(prefix(field, value)));
        exact.forEach(value -> should.add(JsonObject.of(TERM, JsonObject.of(field, value))));
        return JsonObject.of(BOOL, JsonObject.of(SHOULD, should, MINIMUM_SHOULD_MATCH, 1));
    }

    public static JsonObject exists(String field) {
        return JsonObject.of(EXISTS, JsonObject.of(FIELD, field));
    }

    public static JsonObject missing(String field) {
        return JsonObject.of(BOOL, JsonObject.of(MUST_NOT, JsonArray.of(exists(field))));
    }
}
