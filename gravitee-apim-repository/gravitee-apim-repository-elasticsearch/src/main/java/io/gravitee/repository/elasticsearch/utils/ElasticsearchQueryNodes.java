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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.gravitee.repository.elasticsearch.utils.ElasticsearchDsl.Keys;
import io.gravitee.repository.elasticsearch.utils.ElasticsearchDsl.Query;
import java.util.List;

/**
 * Builds pieces of the Elasticsearch Query DSL as Jackson nodes, so that a builder reads close to the JSON it sends.
 * Meant for the new query builders of this module.
 *
 * @author GraviteeSource Team
 */
public final class ElasticsearchQueryNodes {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

    private ElasticsearchQueryNodes() {}

    /** {@code {"term": {field: value}}} */
    public static ObjectNode term(String field, String value) {
        return obj(Query.TERM, JSON.objectNode().put(field, value));
    }

    /** {@code {"range": {field: bounds}}} */
    public static ObjectNode range(String field, ObjectNode bounds) {
        return obj(Query.RANGE, obj(field, bounds));
    }

    /** {@code {"bool": {"filter": filters}}} */
    public static ObjectNode boolFilter(ArrayNode filters) {
        return obj(Keys.BOOL, obj(Keys.FILTER, filters));
    }

    /** {@code {key: value}} */
    public static ObjectNode obj(String key, JsonNode value) {
        ObjectNode node = JSON.objectNode();
        node.set(key, value);
        return node;
    }

    /** {@code {key1: value1, key2: value2}}, in that order */
    public static ObjectNode obj(String key1, JsonNode value1, String key2, JsonNode value2) {
        ObjectNode node = obj(key1, value1);
        node.set(key2, value2);
        return node;
    }

    /** {@code [items...]}, in their order */
    public static ArrayNode array(JsonNode... items) {
        return JSON.arrayNode().addAll(List.of(items));
    }
}
