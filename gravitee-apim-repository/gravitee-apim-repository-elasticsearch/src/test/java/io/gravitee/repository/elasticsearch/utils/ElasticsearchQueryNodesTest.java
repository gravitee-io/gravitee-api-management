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

import static io.gravitee.repository.elasticsearch.utils.ElasticsearchQueryNodes.array;
import static io.gravitee.repository.elasticsearch.utils.ElasticsearchQueryNodes.boolFilter;
import static io.gravitee.repository.elasticsearch.utils.ElasticsearchQueryNodes.obj;
import static io.gravitee.repository.elasticsearch.utils.ElasticsearchQueryNodes.range;
import static io.gravitee.repository.elasticsearch.utils.ElasticsearchQueryNodes.term;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ElasticsearchQueryNodesTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final String SPAN_ID = "c0ffee0000000006";

    @Test
    void should_build_a_term_clause() throws Exception {
        // When
        ObjectNode term = term("span_id", SPAN_ID);

        // Then
        assertThat(term).isEqualTo(
            MAPPER.readTree(
                """
                { "term": { "span_id": "c0ffee0000000006" } }"""
            )
        );
    }

    @Test
    void should_build_a_range_clause() throws Exception {
        // Given
        ObjectNode bounds = JSON.objectNode().put("gt", SPAN_ID);

        // When
        ObjectNode range = range("span_id", bounds);

        // Then
        assertThat(range).isEqualTo(
            MAPPER.readTree(
                """
                { "range": { "span_id": { "gt": "c0ffee0000000006" } } }"""
            )
        );
    }

    @Test
    void should_build_a_bool_filter() throws Exception {
        // Given
        ArrayNode filters = JSON.arrayNode().add(term("kind", "Server")).add(term("span_id", SPAN_ID));

        // When
        ObjectNode boolFilter = boolFilter(filters);

        // Then
        assertThat(boolFilter).isEqualTo(
            MAPPER.readTree(
                """
                { "bool": { "filter": [ { "term": { "kind": "Server" } }, { "term": { "span_id": "c0ffee0000000006" } } ] } }"""
            )
        );
    }

    @Test
    void should_build_an_object_of_one_entry() {
        // When
        ObjectNode obj = obj("span_id", JSON.textNode(SPAN_ID));

        // Then
        assertThat(obj.toString()).isEqualTo("{\"span_id\":\"c0ffee0000000006\"}");
    }

    @Test
    void should_build_an_object_of_two_entries_in_their_order() {
        // When
        ObjectNode obj = obj("should", JSON.arrayNode(), "minimum_should_match", JSON.numberNode(1));

        // Then
        assertThat(obj.toString()).isEqualTo("{\"should\":[],\"minimum_should_match\":1}");
    }

    @Test
    void should_build_an_array_of_its_items_in_their_order() {
        // Given
        JsonNode first = JSON.textNode("2026-05-01T10:05:00.123Z");
        JsonNode second = JSON.textNode(SPAN_ID);

        // When
        ArrayNode array = array(first, second);

        // Then
        assertThat(array.toString()).isEqualTo("[\"2026-05-01T10:05:00.123Z\",\"c0ffee0000000006\"]");
    }
}
