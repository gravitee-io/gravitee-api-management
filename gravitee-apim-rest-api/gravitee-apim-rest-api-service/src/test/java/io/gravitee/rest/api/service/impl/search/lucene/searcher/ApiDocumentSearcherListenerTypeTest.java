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
package io.gravitee.rest.api.service.impl.search.lucene.searcher;

import static org.assertj.core.api.Assertions.assertThat;

import fixtures.core.model.ApiFixtures;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.membership.model.PrimaryOwnerEntity;
import io.gravitee.apim.core.search.model.IndexableApi;
import io.gravitee.rest.api.model.api.ApiEntity;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.impl.search.lucene.transformer.IndexableApiDocumentTransformer;
import io.gravitee.rest.api.service.search.query.Query;
import io.gravitee.rest.api.service.search.query.QueryBuilder;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.lucene.analysis.standard.StandardAnalyzer;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.store.ByteBuffersDirectory;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ApiDocumentSearcherListenerTypeTest {

    private static final String ORGANIZATION_ID = "organization-id";
    private static final String ENVIRONMENT_ID = "environment-id";
    private static final PrimaryOwnerEntity PRIMARY_OWNER = new PrimaryOwnerEntity(
        "user-id",
        "john.doe@gravitee.io",
        "John Doe",
        PrimaryOwnerEntity.Type.USER
    );

    @Test
    void should_leave_out_the_apis_having_an_excluded_listener_type() throws Exception {
        var query = QueryBuilder.create(ApiEntity.class).addExcludedFilter("listener_type", List.of("MQTT")).build();

        assertThat(search(query)).containsExactlyInAnyOrder("kafka", "http", "v2");
    }

    @Test
    void should_find_only_the_apis_having_a_listener_of_an_included_type() throws Exception {
        var query = QueryBuilder.create(ApiEntity.class).setFilters(Map.of("listener_type", List.of("MQTT"))).build();

        assertThat(search(query)).containsExactly("mqtt");
    }

    @Test
    void should_find_every_api_without_a_listener_type_filter() throws Exception {
        var query = QueryBuilder.create(ApiEntity.class).build();

        assertThat(search(query)).containsExactlyInAnyOrder("kafka", "http", "mqtt", "v2");
    }

    private static Collection<String> search(Query<ApiEntity> query) throws Exception {
        try (
            var directory = new ByteBuffersDirectory();
            var analyzer = new StandardAnalyzer();
            var writer = new IndexWriter(directory, new IndexWriterConfig(analyzer))
        ) {
            var transformer = new IndexableApiDocumentTransformer();
            for (Api api : List.of(
                ApiFixtures.aNativeApi().toBuilder().id("kafka").build(),
                ApiFixtures.aProxyApiV4().toBuilder().id("http").build(),
                ApiFixtures.aNativeMqttApi().toBuilder().id("mqtt").build(),
                ApiFixtures.aProxyApiV2().toBuilder().id("v2").build()
            )) {
                writer.addDocument(transformer.transform(new IndexableApi(api, PRIMARY_OWNER, Map.of(), Set.of())));
            }
            writer.commit();

            return new ApiDocumentSearcher(writer).search(new ExecutionContext(ORGANIZATION_ID, ENVIRONMENT_ID), query).getDocuments();
        }
    }
}
