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
package io.gravitee.repository.elasticsearch.v4.analytics.engine.adapter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.gravitee.elasticsearch.client.Client;
import io.gravitee.elasticsearch.index.IndexNameGenerator;
import io.gravitee.elasticsearch.model.Aggregation;
import io.gravitee.elasticsearch.model.SearchResponse;
import io.gravitee.repository.analytics.engine.api.metric.Measure;
import io.gravitee.repository.analytics.engine.api.metric.Metric;
import io.gravitee.repository.analytics.engine.api.query.AdditionalMetricField;
import io.gravitee.repository.analytics.engine.api.query.EndUser;
import io.gravitee.repository.analytics.engine.api.query.Facet;
import io.gravitee.repository.analytics.engine.api.query.FacetsQuery;
import io.gravitee.repository.analytics.engine.api.query.MetricMeasuresQuery;
import io.gravitee.repository.analytics.engine.api.result.FacetBucketResult;
import io.gravitee.repository.common.query.QueryContext;
import io.gravitee.repository.elasticsearch.configuration.RepositoryConfiguration;
import io.gravitee.repository.elasticsearch.v4.analytics.AnalyticsElasticsearchRepository;
import io.reactivex.rxjava3.core.Single;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class CompositeFacetsResponseAdapterTest extends AbstractQueryAdapterTest {

    private static final String INDEX = "gravitee-v4-metrics";
    private static final QueryContext CONTEXT = new QueryContext("DEFAULT", "DEFAULT");
    private static final AdditionalMetricField OFFERED = new AdditionalMetricField(
        AdditionalMetricField.ValueType.BOOL,
        "bool_tls_offered-pqc"
    );

    private final Client searchClient = mock(Client.class);
    private AnalyticsElasticsearchRepository repository;

    @BeforeEach
    void set_up() {
        var names = mock(IndexNameGenerator.class);
        when(names.getWildcardIndexName(any(), any(), any())).thenReturn(INDEX);
        repository = new AnalyticsElasticsearchRepository(mock(RepositoryConfiguration.class)) {
            {
                client = searchClient;
                indexNameGenerator = names;
            }
        };
    }

    @Test
    void should_merge_five_thousand_apps_and_rank_each_level_by_total_count_then_key() throws Exception {
        var tuples = new ArrayList<JsonNode>();
        for (int i = 10_000; i < 15_000; i++) {
            tuples.add(tuple("app-" + i, "api-a", false, i == 12_000 ? 14 : 4));
        }
        // The first page ends partway through this application. Its total of 15 must beat the next one's 14.
        tuples.addAll(
            2_000,
            List.of(tuple("app-11999", "api-b", false, 2), tuple("app-11999", "api-b", true, 5), tuple("app-11999", "api-c", false, 4))
        );
        var cursor = JSON.createObjectNode().put("f_0", "app-11999").put("f_1", "api-a").put("f_2", true);
        var nextCursor = tuples.get(3_999).get("key");
        when(searchClient.search(eq(INDEX), isNull(), anyString()))
            .thenReturn(page(tuples.subList(0, 2_000), cursor))
            .thenReturn(page(tuples.subList(2_000, 4_000), nextCursor))
            .thenReturn(page(tuples.subList(4_000, tuples.size()), null));

        var results = repository.searchHTTPFacets(CONTEXT, query(10_000)).metrics();

        var requests = ArgumentCaptor.forClass(String.class);
        verify(searchClient, times(3)).search(eq(INDEX), isNull(), requests.capture());
        var initial = JSON.readTree(requests.getAllValues().getFirst()).at("/aggs/facets/composite");
        assertThat(initial.path("size").asInt()).isEqualTo(2_000);
        assertThat(initial.has("after")).isFalse();
        assertThat(JSON.readTree(requests.getAllValues().get(1)).at("/aggs/facets/composite/after")).isEqualTo(cursor);
        assertThat(JSON.readTree(requests.getValue()).at("/aggs/facets/composite/after")).isEqualTo(nextCursor);
        assertThat(results)
            .singleElement()
            .satisfies(result -> {
                assertThat(result.metric()).isEqualTo(Metric.HTTP_REQUESTS);
                assertThat(result.buckets())
                    .hasSize(5_000)
                    .extracting(FacetBucketResult::key)
                    .startsWith("app-11999", "app-12000", "app-10000", "app-10001")
                    .endsWith("app-14999");
                var app = result.buckets().getFirst();
                assertThat(app.measures()).isNull();
                assertThat(app.buckets()).extracting(FacetBucketResult::key).containsExactly("api-b", "api-a", "api-c");
                var api = app.buckets().getFirst();
                assertThat(api.measures()).isNull();
                assertThat(api.buckets()).containsExactly(
                    FacetBucketResult.ofMeasures("true", Map.of(Measure.COUNT, 5.0)),
                    FacetBucketResult.ofMeasures("false", Map.of(Measure.COUNT, 2.0))
                );
            });
    }

    @Test
    void should_limit_only_outer_buckets_after_ranking_all_pages() {
        var first = IntStream.range(0, 12)
            .mapToObj(i -> tuple("app-" + i, "api", false, i + 1))
            .toList();
        var second = IntStream.range(0, 15)
            .mapToObj(i -> tuple("top", "api-" + i, true, 1))
            .toList();
        when(searchClient.search(eq(INDEX), isNull(), anyString()))
            .thenReturn(page(first, first.getLast().get("key")))
            .thenReturn(page(second, JSON.createObjectNode()));

        var apps = repository.searchHTTPFacets(CONTEXT, query(11)).metrics().getFirst().buckets();

        assertThat(apps).hasSize(11).extracting(FacetBucketResult::key).startsWith("top", "app-11").endsWith("app-2");
        assertThat(apps.getFirst().buckets()).hasSize(15);
        verify(searchClient, times(2)).search(eq(INDEX), isNull(), anyString());
    }

    @Test
    void should_stop_after_fifty_pages_even_without_a_limit() {
        var pages = IntStream.range(0, 50).iterator();
        when(searchClient.search(eq(INDEX), isNull(), anyString())).thenAnswer(invocation -> {
            var tuple = tuple("app-" + pages.nextInt(), "api", true, 1);
            return page(List.of(tuple), tuple.get("key"));
        });

        var apps = repository.searchHTTPFacets(CONTEXT, query(null)).metrics().getFirst().buckets();

        assertThat(apps).hasSize(50);
        verify(searchClient, times(50)).search(eq(INDEX), isNull(), anyString());
    }

    @Test
    void should_preserve_method_names_and_handle_an_empty_final_page() {
        var query = new FacetsQuery(buildTimeRange(), buildFilters(), query(null).metrics(), List.of(Facet.API, Facet.HTTP_METHOD));
        var tuple = JSON.createObjectNode().put("doc_count", 7);
        tuple.putObject("key").put("f_0", "api").put("f_1", 3);
        when(searchClient.search(eq(INDEX), isNull(), anyString()))
            .thenReturn(page(List.of(tuple), tuple.get("key")))
            .thenReturn(page(List.of(), null));

        var api = repository.searchHTTPFacets(CONTEXT, query).metrics().getFirst().buckets().getFirst();

        assertThat(api.buckets()).containsExactly(FacetBucketResult.ofMeasures("GET", Map.of(Measure.COUNT, 7.0)));
    }

    @Test
    void should_reject_an_invalid_count_instead_of_silently_ranking_it_as_zero() {
        when(searchClient.search(eq(INDEX), isNull(), anyString())).thenReturn(page(List.of(tuple("app", "api", true, -1)), null));

        assertThatThrownBy(() -> repository.searchHTTPFacets(CONTEXT, query(null)))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("document count");
    }

    @Test
    void should_reject_a_malformed_page_without_buckets() {
        when(searchClient.search(eq(INDEX), isNull(), anyString())).thenReturn(page(null, null));

        assertThatThrownBy(() -> repository.searchHTTPFacets(CONTEXT, query(null)))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("buckets");
    }

    @Test
    void should_fail_when_a_composite_page_times_out() {
        var tuple = tuple("app", "api", true, 4);
        var timeout = new SearchResponse();
        timeout.setTimedOut(true);
        when(searchClient.search(eq(INDEX), isNull(), anyString()))
            .thenReturn(page(List.of(tuple), tuple.get("key")))
            .thenReturn(Single.just(timeout));

        assertThatThrownBy(() -> repository.searchHTTPFacets(CONTEXT, query(null)))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("timed out");
    }

    @Test
    void should_fail_when_pagination_returns_a_repeated_cursor() {
        var tuple = tuple("app", "api", true, 4);
        when(searchClient.search(eq(INDEX), isNull(), anyString()))
            .thenReturn(page(List.of(tuple), tuple.get("key")))
            .thenReturn(page(List.of(tuple), tuple.get("key")));

        assertThatThrownBy(() -> repository.searchHTTPFacets(CONTEXT, query(null)))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("repeated cursor");
    }

    @Test
    void should_map_null_user_bucket_to_end_user_none() {
        var query = new FacetsQuery(buildTimeRange(), List.of(), query(null).metrics(), List.of(Facet.API, Facet.USER), 100);
        var anonymous = JSON.createObjectNode().put("doc_count", 9);
        anonymous.putObject("key").put("f_0", "api-1").putNull("f_1");
        var authenticated = JSON.createObjectNode().put("doc_count", 3);
        authenticated.putObject("key").put("f_0", "api-1").put("f_1", "alice");
        when(searchClient.search(eq(INDEX), isNull(), anyString())).thenReturn(page(List.of(anonymous, authenticated), null));

        var apiBucket = repository.searchHTTPFacets(CONTEXT, query).metrics().getFirst().buckets().getFirst();

        assertThat(apiBucket.key()).isEqualTo("api-1");
        assertThat(apiBucket.buckets()).containsExactly(
            FacetBucketResult.ofMeasures(EndUser.NONE, Map.of(Measure.COUNT, 9.0)),
            FacetBucketResult.ofMeasures("alice", Map.of(Measure.COUNT, 3.0))
        );
    }

    @Test
    void should_return_count_and_max_timestamp_across_paginated_composite_pages() throws Exception {
        var firstPage = List.of(
            tupleWithMax("app-a", "api-1", true, 3, 1_797_400_000_000L),
            tupleWithMax("app-a", "api-1", false, 2, 1_797_400_500_000L)
        );
        var secondPage = List.of(tupleWithMax("app-b", "api-2", true, 10, 1_797_401_000_000L));
        when(searchClient.search(eq(INDEX), isNull(), anyString()))
            .thenReturn(page(firstPage, firstPage.getLast().get("key")))
            .thenReturn(page(secondPage, null));

        var query = new FacetsQuery(
            buildTimeRange(),
            List.of(),
            List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT, Measure.MAX))),
            List.of(Facet.APPLICATION, Facet.API, OFFERED),
            1_000
        );

        var results = repository.searchHTTPFacets(CONTEXT, query).metrics();

        var requests = ArgumentCaptor.forClass(String.class);
        verify(searchClient, times(2)).search(eq(INDEX), isNull(), requests.capture());
        assertThat(JSON.readTree(requests.getAllValues().getFirst()).at("/aggs/facets/aggs/max_timestamp/max/field").asText()).isEqualTo(
            "@timestamp"
        );
        assertThat(results)
            .singleElement()
            .satisfies(result -> {
                assertThat(result.metric()).isEqualTo(Metric.HTTP_REQUESTS);
                assertThat(result.buckets()).extracting(FacetBucketResult::key).containsExactly("app-b", "app-a");
                var appBLeaf = result.buckets().getFirst().buckets().getFirst().buckets().getFirst();
                assertThat(appBLeaf).isEqualTo(
                    FacetBucketResult.ofMeasures("true", Map.of(Measure.COUNT, 10.0, Measure.MAX, 1_797_401_000_000.0))
                );
                var appALeaves = result.buckets().get(1).buckets().getFirst().buckets();
                assertThat(appALeaves).containsExactly(
                    FacetBucketResult.ofMeasures("true", Map.of(Measure.COUNT, 3.0, Measure.MAX, 1_797_400_000_000.0)),
                    FacetBucketResult.ofMeasures("false", Map.of(Measure.COUNT, 2.0, Measure.MAX, 1_797_400_500_000.0))
                );
            });
    }

    @Test
    void should_return_only_max_when_only_max_measure_requested() {
        var tuple = tupleWithMax("app-a", "api-1", true, 4, 1_797_402_000_000L);
        when(searchClient.search(eq(INDEX), isNull(), anyString())).thenReturn(page(List.of(tuple), null));

        var query = new FacetsQuery(
            buildTimeRange(),
            List.of(),
            List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.MAX))),
            List.of(Facet.APPLICATION, Facet.API, OFFERED),
            1_000
        );

        var leaf = repository
            .searchHTTPFacets(CONTEXT, query)
            .metrics()
            .getFirst()
            .buckets()
            .getFirst()
            .buckets()
            .getFirst()
            .buckets()
            .getFirst();

        assertThat(leaf).isEqualTo(FacetBucketResult.ofMeasures("true", Map.of(Measure.MAX, 1_797_402_000_000.0)));
    }

    @Test
    void should_handle_null_max_timestamp_value_and_reject_missing_max_timestamp_aggregation() {
        var withNullMax = tuple("app-a", "api-1", true, 4);
        ((ObjectNode) withNullMax).putObject("max_timestamp").putNull("value");
        when(searchClient.search(eq(INDEX), isNull(), anyString())).thenReturn(page(List.of(withNullMax), null));

        var query = new FacetsQuery(
            buildTimeRange(),
            List.of(),
            List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT, Measure.MAX))),
            List.of(Facet.APPLICATION, Facet.API, OFFERED),
            1_000
        );

        var leaf = repository
            .searchHTTPFacets(CONTEXT, query)
            .metrics()
            .getFirst()
            .buckets()
            .getFirst()
            .buckets()
            .getFirst()
            .buckets()
            .getFirst();
        assertThat(leaf.measures()).containsEntry(Measure.COUNT, 4.0).containsEntry(Measure.MAX, null);

        when(searchClient.search(eq(INDEX), isNull(), anyString())).thenReturn(page(List.of(tuple("app-a", "api-1", true, 4)), null));
        assertThatThrownBy(() -> repository.searchHTTPFacets(CONTEXT, query))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("max_timestamp");
    }

    @Test
    void should_paginate_composite_edge_facets_with_count_and_max_timestamp() {
        var tuple = JSON.createObjectNode().put("doc_count", 6);
        tuple.putObject("key").put("f_0", "openai").put("f_1", "device-1");
        tuple.putObject("max_timestamp").put("value", 1_797_403_000_000.0);
        when(searchClient.search(eq(INDEX), isNull(), anyString())).thenReturn(page(List.of(tuple), null));

        var query = new FacetsQuery(
            buildTimeRange(),
            List.of(),
            List.of(new MetricMeasuresQuery(Metric.EDGE_DETECTION_COUNT, Set.of(Measure.COUNT, Measure.MAX))),
            List.of(Facet.EDGE_PROVIDER, Facet.EDGE_CLIENT),
            1_000
        );

        var results = repository.searchEdgeFacets(CONTEXT, query).metrics();

        assertThat(results)
            .singleElement()
            .satisfies(result -> {
                assertThat(result.metric()).isEqualTo(Metric.EDGE_DETECTION_COUNT);
                var provider = result.buckets().getFirst();
                assertThat(provider.key()).isEqualTo("openai");
                assertThat(provider.buckets()).containsExactly(
                    FacetBucketResult.ofMeasures("device-1", Map.of(Measure.COUNT, 6.0, Measure.MAX, 1_797_403_000_000.0))
                );
            });
    }

    private FacetsQuery query(Integer limit) {
        return new FacetsQuery(
            buildTimeRange(),
            List.of(),
            List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT))),
            List.of(Facet.APPLICATION, Facet.API, OFFERED),
            limit
        );
    }

    private static JsonNode tuple(String app, String api, boolean offered, long count) {
        var tuple = JSON.createObjectNode().put("doc_count", count);
        tuple.putObject("key").put("f_0", app).put("f_1", api).put("f_2", offered);
        return tuple;
    }

    private static JsonNode tupleWithMax(String app, String api, boolean offered, long count, long maxTimestamp) {
        var tuple = JSON.createObjectNode().put("doc_count", count);
        tuple.putObject("key").put("f_0", app).put("f_1", api).put("f_2", offered);
        tuple.putObject("max_timestamp").put("value", (double) maxTimestamp);
        return tuple;
    }

    private static Single<SearchResponse> page(List<JsonNode> buckets, JsonNode afterKey) {
        var aggregation = new Aggregation();
        aggregation.setBuckets(buckets);
        aggregation.setAfterKey(afterKey);
        var response = new SearchResponse();
        response.setTimedOut(false);
        response.setAggregations(Map.of("facets", aggregation));
        return Single.just(response);
    }
}
