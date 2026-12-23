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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.elasticsearch.client.Client;
import io.gravitee.elasticsearch.index.IndexNameGenerator;
import io.gravitee.elasticsearch.model.SearchHits;
import io.gravitee.elasticsearch.model.SearchResponse;
import io.gravitee.elasticsearch.model.TotalHits;
import io.gravitee.elasticsearch.utils.Type;
import io.gravitee.repository.analytics.engine.api.query.ObservabilityEntrypoints;
import io.gravitee.repository.common.query.QueryContext;
import io.gravitee.repository.elasticsearch.configuration.RepositoryConfiguration;
import io.gravitee.repository.elasticsearch.v4.shared.EntrypointScopeClause;
import io.gravitee.repository.log.v4.model.connection.MetricsQuery;
import io.reactivex.rxjava3.core.Single;
import io.vertx.core.json.JsonObject;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class MetricsElasticsearchRepositorySyntheticTlsTest {

    private static final String V4_INDEX = "gravitee-v4-metrics-*";
    private static final String V2_INDEX = "gravitee-request-*";
    private static final QueryContext QUERY_CONTEXT = new QueryContext("org#1", "env#1");

    private Client client;
    private MetricsElasticsearchRepository repository;

    @BeforeEach
    void setUp() {
        client = mock(Client.class);
        var indexNames = mock(IndexNameGenerator.class);
        when(indexNames.getWildcardIndexName(any(), eq(Type.V4_METRICS), any())).thenReturn(V4_INDEX);
        when(indexNames.getWildcardIndexName(any(), eq(Type.REQUEST), any())).thenReturn(V2_INDEX);
        var configuration = mock(RepositoryConfiguration.class);
        when(configuration.getMaxResultWindow()).thenReturn(10_000);
        var mockClient = client;
        repository = new MetricsElasticsearchRepository(configuration) {
            {
                this.client = mockClient;
                this.indexNameGenerator = indexNames;
            }
        };
        var emptyResponse = new SearchResponse();
        var hits = new SearchHits();
        hits.setTotal(new TotalHits(0));
        hits.setHits(List.of());
        emptyResponse.setSearchHits(hits);
        when(client.search(anyString(), isNull(), anyString())).thenReturn(Single.just(emptyResponse));
    }

    @Test
    void should_exclude_webhook_tls_from_legacy_console_connection_logs_without_entrypoint_scope() {
        var query = MetricsQuery.builder().page(1).size(20).filter(MetricsQuery.Filter.builder().apiIds(Set.of("api-1")).build()).build();

        repository.searchMetrics(QUERY_CONTEXT, query, List.of(DefinitionVersion.V4));

        var captor = ArgumentCaptor.forClass(String.class);
        verify(client).search(eq(V4_INDEX), isNull(), captor.capture());
        var sent = new JsonObject(captor.getValue());
        assertThat(sent.getJsonObject("query").getJsonObject("bool").getJsonArray("filter")).containsExactly(
            EntrypointScopeClause.excluding(ObservabilityEntrypoints.SYNTHETIC_TLS_IDS)
        );
    }

    @Test
    void should_exclude_webhook_tls_from_v4_branch_of_mixed_v2_and_v4_console_logs() {
        var query = MetricsQuery.builder().page(1).size(20).filter(MetricsQuery.Filter.builder().build()).build();

        repository.searchMetrics(QUERY_CONTEXT, query, List.of(DefinitionVersion.V2, DefinitionVersion.V4));

        var v4Captor = ArgumentCaptor.forClass(String.class);
        var v2Captor = ArgumentCaptor.forClass(String.class);
        verify(client).search(eq(V4_INDEX), isNull(), v4Captor.capture());
        verify(client).search(eq(V2_INDEX), isNull(), v2Captor.capture());

        assertThat(new JsonObject(v4Captor.getValue()).getJsonObject("query")).isEqualTo(
            EntrypointScopeClause.excluding(ObservabilityEntrypoints.SYNTHETIC_TLS_IDS)
        );
        assertThat(new JsonObject(v2Captor.getValue()).getJsonObject("query")).isNull();
    }

    @Test
    void should_allow_webhook_tls_when_legacy_entrypoint_ids_explicitly_request_it() {
        var query = MetricsQuery.builder()
            .page(1)
            .size(20)
            .filter(MetricsQuery.Filter.builder().entrypointIds(Set.of(ObservabilityEntrypoints.WEBHOOK_TLS.id())).build())
            .build();

        repository.searchMetrics(QUERY_CONTEXT, query, List.of(DefinitionVersion.V4));

        var captor = ArgumentCaptor.forClass(String.class);
        verify(client).search(eq(V4_INDEX), isNull(), captor.capture());
        assertThat(captor.getValue()).doesNotContain("\"must_not\":[{\"terms\":{\"entrypoint-id\":[\"webhook-tls\"]");
    }

    @Test
    void should_defer_to_explicit_entrypoint_scope_for_gamma_logs_and_tls_queries() {
        var gammaLogsQuery = MetricsQuery.builder()
            .page(1)
            .size(20)
            .filter(
                MetricsQuery.Filter.builder()
                    .entrypointScope(MetricsQuery.Filter.EntrypointScope.excluding(ObservabilityEntrypoints.LOGS_EXCLUDED_IDS))
                    .build()
            )
            .build();

        repository.searchMetrics(QUERY_CONTEXT, gammaLogsQuery, List.of(DefinitionVersion.V4));

        var logsCaptor = ArgumentCaptor.forClass(String.class);
        verify(client).search(eq(V4_INDEX), isNull(), logsCaptor.capture());
        assertThat(logsCaptor.getValue()).contains("\"webhook-tls\"");

        var tlsQuery = MetricsQuery.builder()
            .page(1)
            .size(20)
            .filter(
                MetricsQuery.Filter.builder()
                    .entrypointScope(
                        MetricsQuery.Filter.EntrypointScope.exactly(List.of(ObservabilityEntrypoints.ALL_GATEWAY_ENTRYPOINTS_VALUE))
                    )
                    .build()
            )
            .build();

        repository.searchMetrics(QUERY_CONTEXT, tlsQuery, List.of(DefinitionVersion.V4));

        var allCaptor = ArgumentCaptor.forClass(String.class);
        verify(client, org.mockito.Mockito.times(2)).search(eq(V4_INDEX), isNull(), allCaptor.capture());
        var sentTlsQuery = allCaptor.getAllValues().get(1);
        assertThat(sentTlsQuery).contains(EntrypointScopeClause.tlsDefault().encode());
        assertThat(sentTlsQuery).doesNotContain(ObservabilityEntrypoints.WEBHOOK_TLS.id());
    }
}
