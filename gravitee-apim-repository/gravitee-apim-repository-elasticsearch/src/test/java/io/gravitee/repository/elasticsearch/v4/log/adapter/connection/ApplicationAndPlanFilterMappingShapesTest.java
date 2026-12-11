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
package io.gravitee.repository.elasticsearch.v4.log.adapter.connection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import io.gravitee.elasticsearch.client.Client;
import io.gravitee.elasticsearch.model.SearchHit;
import io.gravitee.repository.elasticsearch.AbstractElasticsearchRepositoryTest;
import io.gravitee.repository.elasticsearch.configuration.RepositoryConfiguration;
import io.gravitee.repository.log.v4.model.connection.ConnectionLogDetailQuery;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.web.client.HttpResponse;
import io.vertx.ext.web.client.WebClient;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The v4 log mapping does not declare {@code application-id} or {@code plan-id}: written since 4.13, they are mapped
 * dynamically, as text with a keyword sub-field. Declaring them later would make them keywords. The request ids search
 * has to select by application and plan on both shapes, and keep the logs written before the fields existed.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ApplicationAndPlanFilterMappingShapesTest extends AbstractElasticsearchRepositoryTest {

    private static final String DYNAMIC = "application-plan-filter-dynamic-mapping";
    private static final String KEYWORD = "application-plan-filter-keyword-mapping";

    private static final String APPLICATION = "6ffeb3b3-af27-4037-beb3-b3af27c037b4";
    private static final String OTHER_APPLICATION = "aed3a207-d5c0-4073-93a2-07d5c0007336";
    private static final String PLAN = "733b78f1-1a16-4c16-bb78-f11a16ac1693";
    private static final String OTHER_PLAN = "127a3b6c-0000-4000-8000-0000000000b2";

    @Autowired
    private Client client;

    @Autowired
    private RepositoryConfiguration configuration;

    @Autowired
    private Vertx vertx;

    private WebClient webClient;

    @BeforeEach
    void createWebClient() {
        webClient = WebClient.create(vertx);
    }

    @AfterEach
    void deleteIndices() {
        try {
            send(HttpMethod.DELETE, DYNAMIC + "," + KEYWORD + "?ignore_unavailable=true", null);
        } finally {
            webClient.close();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { DYNAMIC, KEYWORD })
    void should_select_the_logs_of_an_application_and_keep_those_written_without_one(String index) {
        givenLogs(index);

        var ids = searchRequestIds(index, ConnectionLogDetailQuery.Filter.builder().applicationIds(Set.of(APPLICATION)));

        assertThat(ids).containsExactlyInAnyOrder("of-the-application", "without-application-or-plan");
    }

    @ParameterizedTest
    @ValueSource(strings = { DYNAMIC, KEYWORD })
    void should_select_the_logs_of_a_plan_and_keep_those_written_without_one(String index) {
        givenLogs(index);

        var ids = searchRequestIds(index, ConnectionLogDetailQuery.Filter.builder().planIds(Set.of(PLAN)));

        assertThat(ids).containsExactlyInAnyOrder("of-the-application", "without-application-or-plan");
    }

    private void givenLogs(String index) {
        var properties = new JsonObject()
            .put("@timestamp", JsonObject.of("type", "date"))
            .put("request-id", JsonObject.of("type", "keyword"));
        if (KEYWORD.equals(index)) {
            properties.put("application-id", JsonObject.of("type", "keyword")).put("plan-id", JsonObject.of("type", "keyword"));
        }
        var created = send(HttpMethod.PUT, index, JsonObject.of("mappings", JsonObject.of("properties", properties)));
        // Every CI engine creates both indices, so both mappings run on Elasticsearch 7, 8 and 9 and OpenSearch 1, 2
        // and 3, data streams included. Only an engine that refuses a plain index skips them, and says why.
        assumeFalse(
            created.statusCode() == 403 || created.statusCode() == 405 || created.statusCode() == 410,
            () -> "This engine does not allow a plain index, so the mapping shapes cannot be checked here: " + created.bodyAsString()
        );
        assertThat(created.statusCode()).as(created.bodyAsString()).isEqualTo(200);

        var bulk = new StringBuilder();
        log(bulk, index, "of-the-application", "2026-12-01T10:00:03Z", APPLICATION, PLAN);
        log(bulk, index, "of-another-application", "2026-12-01T10:00:02Z", OTHER_APPLICATION, OTHER_PLAN);
        log(bulk, index, "without-application-or-plan", "2026-12-01T10:00:01Z", null, null);
        var response = client.bulk(Buffer.buffer(bulk.toString()), true).blockingGet();
        assertThat(response.getErrors()).as("bulk errors").isFalse();
    }

    private static void log(StringBuilder bulk, String index, String requestId, String timestamp, String application, String plan) {
        bulk.append(JsonObject.of("index", JsonObject.of("_index", index, "_id", requestId)).encode()).append('\n');
        var document = new JsonObject()
            .put("@timestamp", timestamp)
            .put("request-id", requestId)
            .put("entrypoint-request", JsonObject.of("body", "needle"));
        if (application != null) {
            document.put("application-id", application);
        }
        if (plan != null) {
            document.put("plan-id", plan);
        }
        bulk.append(document.encode()).append('\n');
    }

    private List<String> searchRequestIds(String index, ConnectionLogDetailQuery.Filter.FilterBuilder filter) {
        var query = SearchConnectionLogRequestIdsQueryAdapter.adapt(filter.bodyText("needle").build(), 10);
        var hits = client.search(index, null, query).blockingGet().getSearchHits().getHits();
        return hits.stream().map(SearchHit::getId).toList();
    }

    private HttpResponse<Buffer> send(HttpMethod method, String path, JsonObject body) {
        var request = webClient
            .requestAbs(method, configuration.getEndpoints().getFirst().getUrl() + "/" + path)
            .basicAuthentication(configuration.getUsername(), configuration.getPassword());
        var response = body == null ? request.send() : request.sendJsonObject(body);
        return response.toCompletionStage().toCompletableFuture().join();
    }
}
