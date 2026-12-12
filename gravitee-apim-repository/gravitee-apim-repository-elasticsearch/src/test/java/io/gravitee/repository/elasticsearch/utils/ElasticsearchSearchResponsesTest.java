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

import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.elasticsearch.model.SearchHit;
import io.gravitee.elasticsearch.model.SearchHits;
import io.gravitee.elasticsearch.model.SearchResponse;
import io.gravitee.elasticsearch.model.TotalHits;
import java.util.List;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ElasticsearchSearchResponsesTest {

    @Test
    void should_read_the_hits_of_a_response_in_their_order() {
        // Given
        SearchHit first = hit("first");
        SearchHit second = hit("second");
        SearchResponse response = responseWith(List.of(first, second), new TotalHits(2));

        // When
        List<SearchHit> hits = ElasticsearchSearchResponses.hits(response);

        // Then
        assertThat(hits).containsExactly(first, second);
    }

    @Test
    void should_read_no_hit_when_the_response_has_no_hits_section() {
        // Given
        SearchResponse response = new SearchResponse();

        // When
        List<SearchHit> hits = ElasticsearchSearchResponses.hits(response);

        // Then
        assertThat(hits).isEmpty();
    }

    @Test
    void should_read_no_hit_when_the_hits_section_has_no_hit_list() {
        // Given
        SearchResponse response = responseWith(null, new TotalHits(2));

        // When
        List<SearchHit> hits = ElasticsearchSearchResponses.hits(response);

        // Then
        assertThat(hits).isEmpty();
    }

    @Test
    void should_read_the_total_of_a_response_rather_than_count_its_hits() {
        // Given
        SearchResponse response = responseWith(List.of(hit("first")), new TotalHits(42));

        // When
        long total = ElasticsearchSearchResponses.total(response);

        // Then
        assertThat(total).isEqualTo(42L);
    }

    @Test
    void should_read_a_total_of_zero_when_the_response_has_no_hits_section() {
        // Given
        SearchResponse response = new SearchResponse();

        // When
        long total = ElasticsearchSearchResponses.total(response);

        // Then
        assertThat(total).isZero();
    }

    @Test
    void should_read_a_total_of_zero_when_the_hits_section_has_no_total() {
        // Given
        SearchResponse response = responseWith(List.of(hit("first")), null);

        // When
        long total = ElasticsearchSearchResponses.total(response);

        // Then
        assertThat(total).isZero();
    }

    private static SearchResponse responseWith(List<SearchHit> hits, TotalHits total) {
        SearchHits searchHits = new SearchHits();
        searchHits.setHits(hits);
        searchHits.setTotal(total);
        SearchResponse response = new SearchResponse();
        response.setSearchHits(searchHits);
        return response;
    }

    private static SearchHit hit(String id) {
        SearchHit hit = new SearchHit();
        hit.setId(id);
        return hit;
    }
}
