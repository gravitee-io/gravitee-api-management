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
package io.gravitee.repository.elasticsearch.v4.log;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.repository.common.query.QueryContext;
import io.gravitee.repository.elasticsearch.AbstractElasticsearchRepositoryTest;
import io.gravitee.repository.log.v4.model.connection.Metrics;
import io.gravitee.repository.log.v4.model.connection.MetricsQuery;
import io.gravitee.repository.log.v4.model.connection.MetricsQuery.Filter;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/**
 * Pages read up to a last row without counting, as the logs export reads them, on the eleven requests of the
 * "Entrypoint scope API" block of {@code freemarker-v4-analytics/v4-metrics.ftl} (one minute apart, so no two share a
 * millisecond across a page boundary).
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@TestPropertySource(properties = "reporters.elasticsearch.template_mapping.path=src/test/resources/freemarker-v4-analytics")
public class MetricsElasticsearchRepositoryExportWindowTest extends AbstractElasticsearchRepositoryTest {

    private static final String SCOPE_API = "entrypoint-scope-api-001";
    private static final int MATCHING_ROWS = 11;
    private static final List<DefinitionVersion> V4 = List.of(DefinitionVersion.V4);

    private final QueryContext queryContext = new QueryContext("org#1", "env#1");

    @Autowired
    private MetricsElasticsearchRepository metricsV4Repository;

    private MetricsQuery.MetricsQueryBuilder query() {
        return MetricsQuery.builder().filter(Filter.builder().apiIds(Set.of(SCOPE_API)).build());
    }

    private List<String> requestIds(MetricsQuery query) {
        return metricsV4Repository.searchMetrics(queryContext, query, V4).data().stream().map(Metrics::getRequestId).toList();
    }

    @Test
    void should_serve_the_rows_of_the_counted_search_page_by_page_up_to_the_last_row() {
        var counted = requestIds(query().page(1).size(100).build());
        assertThat(counted).hasSize(MATCHING_ROWS);

        var pages = IntStream.rangeClosed(1, 3)
            .mapToObj(page -> requestIds(query().page(page).size(4).maxRows(10).countTotal(false).build()))
            .toList();

        assertThat(pages).extracting(List::size).containsExactly(4, 4, 2);
        assertThat(pages.stream().flatMap(List::stream).toList()).isEqualTo(counted.subList(0, 10));
    }

    @Test
    void should_not_count_the_matches_when_the_total_is_not_asked() {
        var counted = metricsV4Repository.searchMetrics(queryContext, query().page(1).size(4).build(), V4);
        var uncounted = metricsV4Repository.searchMetrics(queryContext, query().page(1).size(4).countTotal(false).build(), V4);

        assertThat(counted.total()).isEqualTo(MATCHING_ROWS);
        assertThat(uncounted.total()).isZero();
        assertThat(uncounted.data()).isEqualTo(counted.data());
    }

    @Test
    void should_refuse_a_page_starting_at_the_last_row() {
        var pastTheLastRow = query().page(4).size(4).maxRows(10).countTotal(false).build();

        assertThatThrownBy(() -> metricsV4Repository.searchMetrics(queryContext, pastTheLastRow, V4)).isInstanceOf(
            IllegalArgumentException.class
        );
    }

    @ParameterizedTest
    @MethodSource("readingV2Documents")
    void should_refuse_a_cut_search_reading_v2_documents(List<DefinitionVersion> definitionVersions) {
        var cut = query().page(1).size(4).maxRows(10).countTotal(false).build();

        assertThatThrownBy(() -> metricsV4Repository.searchMetrics(queryContext, cut, definitionVersions))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageStartingWith("A search cut at a row reads v4 documents only");
    }

    private static Stream<List<DefinitionVersion>> readingV2Documents() {
        return Stream.of(List.of(DefinitionVersion.V2), List.of(DefinitionVersion.V2, DefinitionVersion.V4));
    }

    @Test
    void should_refuse_an_uncounted_search_reading_v2_and_v4_documents() {
        var uncounted = query().page(1).size(4).countTotal(false).build();

        assertThatThrownBy(() ->
            metricsV4Repository.searchMetrics(queryContext, uncounted, List.of(DefinitionVersion.V2, DefinitionVersion.V4))
        )
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageStartingWith("A search left uncounted reads v2 or v4 documents, not both");
    }

    @Test
    void should_report_the_configured_result_window() {
        // analytics.elasticsearch.index.max_result_window is not set by the test context: Elasticsearch's own default.
        assertThat(metricsV4Repository.maxResultWindow()).isEqualTo(10_000);
    }
}
