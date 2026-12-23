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
package io.gravitee.repository.elasticsearch.v4.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.elasticsearch.client.Client;
import io.gravitee.elasticsearch.index.IndexNameGenerator;
import io.gravitee.elasticsearch.model.Aggregation;
import io.gravitee.elasticsearch.model.SearchHits;
import io.gravitee.elasticsearch.model.SearchResponse;
import io.gravitee.elasticsearch.model.TotalHits;
import io.gravitee.repository.analytics.engine.api.metric.Measure;
import io.gravitee.repository.analytics.engine.api.metric.Metric;
import io.gravitee.repository.analytics.engine.api.query.Facet;
import io.gravitee.repository.analytics.engine.api.query.FacetsQuery;
import io.gravitee.repository.analytics.engine.api.query.Filter;
import io.gravitee.repository.analytics.engine.api.query.MetricMeasuresQuery;
import io.gravitee.repository.analytics.engine.api.query.ObservabilityEntrypoints;
import io.gravitee.repository.analytics.engine.api.query.TimeRange;
import io.gravitee.repository.common.query.QueryContext;
import io.gravitee.repository.elasticsearch.configuration.RepositoryConfiguration;
import io.gravitee.repository.elasticsearch.v4.shared.EntrypointScopeClause;
import io.gravitee.repository.log.v4.model.analytics.AverageConnectionDurationQuery;
import io.gravitee.repository.log.v4.model.analytics.GroupByQuery;
import io.gravitee.repository.log.v4.model.analytics.RequestsCountByEventQuery;
import io.gravitee.repository.log.v4.model.analytics.RequestsCountQuery;
import io.gravitee.repository.log.v4.model.analytics.ResponseStatusQueryCriteria;
import io.gravitee.repository.log.v4.model.analytics.SearchTermId;
import io.gravitee.repository.log.v4.model.analytics.StatsQuery;
import io.gravitee.repository.log.v4.model.analytics.TopFailedQueryCriteria;
import io.gravitee.repository.log.v4.model.analytics.TopHitsQueryCriteria;
import io.reactivex.rxjava3.core.Single;
import io.vertx.core.json.JsonObject;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class AnalyticsElasticsearchRepositorySyntheticTlsTest {

    private static final QueryContext QUERY_CONTEXT = new QueryContext("org#1", "env#1");
    private static final Instant FROM = Instant.parse("2026-12-01T00:00:00Z");
    private static final Instant TO = Instant.parse("2026-12-02T00:00:00Z");
    private static final JsonObject SYNTHETIC_TLS_EXCLUSION = EntrypointScopeClause.excluding(ObservabilityEntrypoints.SYNTHETIC_TLS_IDS);

    private Client client;
    private AnalyticsElasticsearchRepository repository;

    @BeforeEach
    void setUp() {
        client = mock(Client.class);
        var indexNames = mock(IndexNameGenerator.class);
        when(indexNames.getWildcardIndexName(any(), any(), any())).thenReturn("gravitee-v4-metrics-*");
        var configuration = mock(RepositoryConfiguration.class);
        var mockClient = client;
        repository = new AnalyticsElasticsearchRepository(configuration) {
            {
                this.client = mockClient;
                this.indexNameGenerator = indexNames;
            }
        };
        when(client.getFieldTypes(anyString(), anyString())).thenReturn(Single.just(List.of("keyword")));
        var emptyResponse = new SearchResponse();
        var hits = new SearchHits();
        hits.setTotal(new TotalHits(0));
        emptyResponse.setSearchHits(hits);
        emptyResponse.setAggregations(Map.of());
        when(client.search(anyString(), isNull(), anyString())).thenReturn(Single.just(emptyResponse));
    }

    @Test
    void should_exclude_webhook_tls_from_search_requests_count() {
        repository.searchRequestsCount(QUERY_CONTEXT, new RequestsCountQuery("api-1", FROM, TO));

        assertExcludesSyntheticTls(captureSearchQuery());
    }

    @Test
    void should_exclude_webhook_tls_from_search_average_connection_duration() {
        repository.searchAverageConnectionDuration(QUERY_CONTEXT, new AverageConnectionDurationQuery("api-1", FROM, TO));

        assertExcludesSyntheticTls(captureSearchQuery());
    }

    @Test
    void should_exclude_webhook_tls_from_search_response_status_ranges() {
        repository.searchResponseStatusRanges(
            QUERY_CONTEXT,
            ResponseStatusQueryCriteria.builder()
                .apiIds(List.of("api-1"))
                .definitionVersions(List.of(DefinitionVersion.V4))
                .from(FROM.toEpochMilli())
                .to(TO.toEpochMilli())
                .build()
        );

        assertExcludesSyntheticTls(captureSearchQuery());
    }

    @Test
    void should_exclude_webhook_tls_from_search_top_hits_api() {
        repository.searchTopHitsApi(QUERY_CONTEXT, new TopHitsQueryCriteria(List.of("api-1"), FROM.toEpochMilli(), TO.toEpochMilli()));

        assertExcludesSyntheticTls(captureSearchQuery());
    }

    @Test
    void should_exclude_webhook_tls_from_search_top_apps() {
        repository.searchTopApps(QUERY_CONTEXT, new TopHitsQueryCriteria(List.of("api-1"), FROM.toEpochMilli(), TO.toEpochMilli()));

        assertExcludesSyntheticTls(captureSearchQuery());
    }

    @Test
    void should_exclude_webhook_tls_from_search_top_failed_apis() {
        repository.searchTopFailedApis(QUERY_CONTEXT, new TopFailedQueryCriteria(List.of("api-1"), FROM.toEpochMilli(), TO.toEpochMilli()));

        assertExcludesSyntheticTls(captureSearchQuery());
    }

    @Test
    void should_exclude_webhook_tls_from_search_group_by() {
        repository.searchGroupBy(
            QUERY_CONTEXT,
            new GroupByQuery(
                new SearchTermId(SearchTermId.SearchTerm.API, "api-1"),
                "status",
                List.of(),
                Optional.empty(),
                new io.gravitee.repository.log.v4.model.analytics.TimeRange(FROM, TO),
                Optional.empty()
            )
        );

        assertExcludesSyntheticTls(captureSearchQuery());
    }

    @Test
    void should_exclude_webhook_tls_from_search_stats() {
        repository.searchStats(
            QUERY_CONTEXT,
            new StatsQuery(
                "gateway-response-time-ms",
                new SearchTermId(SearchTermId.SearchTerm.API, "api-1"),
                new io.gravitee.repository.log.v4.model.analytics.TimeRange(FROM, TO),
                Optional.empty()
            )
        );

        assertExcludesSyntheticTls(captureSearchQuery());
    }

    @Test
    void should_exclude_webhook_tls_from_search_requests_count_by_event() {
        repository.searchRequestsCountByEvent(
            QUERY_CONTEXT,
            new RequestsCountByEventQuery(
                new SearchTermId(SearchTermId.SearchTerm.API, "api-1"),
                new io.gravitee.repository.log.v4.model.analytics.TimeRange(FROM, TO),
                Optional.empty()
            )
        );

        assertExcludesSyntheticTls(captureSearchQuery());
    }

    @Test
    void should_keep_webhook_tls_in_scope_for_tls_default_analytics_engine_queries() {
        var agg = new Aggregation();
        agg.setBuckets(List.of());
        var facetsResponse = new SearchResponse();
        facetsResponse.setTimedOut(false);
        facetsResponse.setAggregations(Map.of("facets", agg, "HTTP_REQUESTS#API", agg));
        when(client.search(anyString(), isNull(), anyString())).thenReturn(Single.just(facetsResponse));

        var query = new FacetsQuery(
            new TimeRange(FROM, TO),
            List.of(new Filter(Filter.Name.ENTRYPOINT, Filter.Operator.EQ, ObservabilityEntrypoints.ALL_GATEWAY_ENTRYPOINTS_VALUE)),
            List.of(new MetricMeasuresQuery(Metric.HTTP_REQUESTS, Set.of(Measure.COUNT))),
            List.of(Facet.API)
        );

        repository.searchHTTPFacets(QUERY_CONTEXT, query);

        var sent = captureSearchQuery();
        assertThat(sent).contains(EntrypointScopeClause.tlsDefault().encode());
        assertThat(sent).doesNotContain(ObservabilityEntrypoints.WEBHOOK_TLS.id());
    }

    private String captureSearchQuery() {
        var captor = ArgumentCaptor.forClass(String.class);
        verify(client).search(anyString(), isNull(), captor.capture());
        return captor.getValue();
    }

    private static void assertExcludesSyntheticTls(String esQuery) {
        var root = new JsonObject(esQuery);
        var filter = root.getJsonObject("query").getJsonObject("bool").getJsonArray("filter");
        assertThat(filter).containsExactly(SYNTHETIC_TLS_EXCLUSION);
    }
}
