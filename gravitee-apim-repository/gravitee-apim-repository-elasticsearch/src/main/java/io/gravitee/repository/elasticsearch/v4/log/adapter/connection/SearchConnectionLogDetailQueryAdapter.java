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

import io.gravitee.common.http.HttpMethod;
import io.gravitee.repository.elasticsearch.utils.ElasticsearchDsl.Keys;
import io.gravitee.repository.elasticsearch.utils.ElasticsearchDsl.Query;
import io.gravitee.repository.elasticsearch.utils.ElasticsearchDsl.Tokens;
import io.gravitee.repository.elasticsearch.v4.shared.ConnectionEndFirst;
import io.gravitee.repository.log.v4.model.connection.ConnectionLogDetailQuery;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import org.apache.lucene.queryparser.flexible.standard.QueryParserUtil;
import org.springframework.util.CollectionUtils;

public class SearchConnectionLogDetailQueryAdapter {

    private static final String APPLICATION_ID = "application-id";
    private static final String PLAN_ID = "plan-id";
    private static final String KEYWORD_SUB_FIELD = ".keyword";

    private SearchConnectionLogDetailQueryAdapter() {}

    public static String adapt(ConnectionLogDetailQuery query) {
        var jsonContent = new HashMap<String, Object>();

        jsonContent.put("from", (query.getPage() - 1) * query.getSize());
        jsonContent.put("size", query.getSize());

        if (query.getProjectionFields() != null && !query.getProjectionFields().isEmpty()) {
            jsonContent.put("_source", query.getProjectionFields().toArray());
        }

        var esQuery = buildElasticQuery(query.getFilter());
        if (esQuery != null) {
            jsonContent.put("query", esQuery);
        }

        jsonContent.put("sort", JsonArray.of(JsonObject.of("@timestamp", JsonObject.of("order", "desc")), ConnectionEndFirst.sort()));

        return new JsonObject(jsonContent).encode();
    }

    static JsonObject buildElasticQuery(ConnectionLogDetailQuery.Filter filter) {
        if (filter == null) {
            return null;
        }

        var mustFilterList = new ArrayList<JsonObject>();

        addApisFilter(filter, mustFilterList);

        addRequestIdsFilter(filter, mustFilterList);

        addApplicationOrPlanFilter(APPLICATION_ID, filter.getApplicationIds(), mustFilterList);

        addApplicationOrPlanFilter(PLAN_ID, filter.getPlanIds(), mustFilterList);

        addFromAndToFilters(filter, mustFilterList);

        addHttpMethodsFilter(filter, mustFilterList);

        addStatusesFilter(filter, mustFilterList);

        addUriFilter(filter, mustFilterList);

        // Keep last in filter to minimize documents searched with wildcard
        addBodyTextFilter(filter, mustFilterList);

        if (!mustFilterList.isEmpty()) {
            return JsonObject.of("bool", JsonObject.of("must", JsonArray.of(mustFilterList.toArray())));
        }
        return null;
    }

    private static void addBodyTextFilter(ConnectionLogDetailQuery.Filter filter, ArrayList<JsonObject> mustFilterList) {
        if (filter.getBodyText() != null && !filter.getBodyText().isBlank()) {
            var bodyText = filter.getBodyText();
            var textToEscape = bodyText.endsWith("*") ? bodyText.substring(0, bodyText.length() - 1) : bodyText;
            var escapedBodyText = QueryParserUtil.escape(textToEscape);
            var searchTerm = "\\*.body:" + escapedBodyText + "*";
            mustFilterList.add(JsonObject.of("query_string", JsonObject.of("query", searchTerm)));
        }
    }

    private static void addApisFilter(ConnectionLogDetailQuery.Filter filter, ArrayList<JsonObject> mustFilterList) {
        if (!CollectionUtils.isEmpty(filter.getApiIds())) {
            mustFilterList.add(buildV2AndV4Terms("api", "api-id", filter.getApiIds()));
        }
    }

    private static void addFromAndToFilters(ConnectionLogDetailQuery.Filter filter, ArrayList<JsonObject> mustFilterList) {
        if (filter.getFrom() != null || filter.getTo() != null) {
            var timestampJsonObject = new JsonObject();
            if (filter.getFrom() != null) {
                timestampJsonObject.put("gte", filter.getFrom());
            }
            if (filter.getTo() != null) {
                timestampJsonObject.put("lte", new Date(filter.getTo()));
            }
            mustFilterList.add(JsonObject.of("range", JsonObject.of("@timestamp", timestampJsonObject)));
        }
    }

    private static void addHttpMethodsFilter(ConnectionLogDetailQuery.Filter filter, ArrayList<JsonObject> mustFilterList) {
        if (!CollectionUtils.isEmpty(filter.getMethods())) {
            mustFilterList.add(
                buildV2AndV4Matches(
                    "client-request.method",
                    "entrypoint-request.method",
                    filter.getMethods().stream().map(HttpMethod::name).toList()
                )
            );
        }
    }

    private static void addStatusesFilter(ConnectionLogDetailQuery.Filter filter, ArrayList<JsonObject> mustFilterList) {
        if (!CollectionUtils.isEmpty(filter.getStatuses())) {
            mustFilterList.add(buildV2AndV4Matches("client-response.status", "endpoint-response.status", filter.getStatuses()));
        }
    }

    private static void addRequestIdsFilter(ConnectionLogDetailQuery.Filter filter, ArrayList<JsonObject> mustFilterList) {
        if (!CollectionUtils.isEmpty(filter.getRequestIds())) {
            mustFilterList.add(buildV2AndV4Terms("_id", "request-id", filter.getRequestIds()));
        }
    }

    private static void addUriFilter(ConnectionLogDetailQuery.Filter filter, ArrayList<JsonObject> mustFilterList) {
        if (filter.getUri() != null && !filter.getUri().isBlank()) {
            mustFilterList.add(
                buildShould(
                    List.of(
                        JsonObject.of("match", JsonObject.of("client-request.uri", filter.getUri())),
                        JsonObject.of("match", JsonObject.of("entrypoint-request.uri", filter.getUri()))
                    )
                )
            );
        }
    }

    /**
     * A v4 log holds its application and plan since 4.13, in fields the mapping does not declare: mapped dynamically,
     * they are text with a keyword sub-field, and a later mapping may declare them keywords. Both are matched. A log
     * without the field (a v2 log, a v4 log written before 4.13) is kept: the metrics search filters it.
     *
     * <p>This only narrows the body matches the search reads. Those kept logs can still fill the most request ids the
     * search takes ahead of the application's or plan's own; the lower-bound flag on the count still reports that.
     */
    private static void addApplicationOrPlanFilter(String field, Collection<String> values, ArrayList<JsonObject> mustFilterList) {
        if (CollectionUtils.isEmpty(values)) {
            return;
        }
        mustFilterList.add(
            buildShould(
                List.of(
                    JsonObject.of(Tokens.TERMS, JsonObject.of(field + KEYWORD_SUB_FIELD, values.toArray())),
                    JsonObject.of(Tokens.TERMS, JsonObject.of(field, values.toArray())),
                    JsonObject.of(Keys.BOOL, JsonObject.of(Query.MUST_NOT, JsonObject.of(Query.EXISTS, JsonObject.of(Tokens.FIELD, field))))
                )
            )
        );
    }

    private static JsonObject buildV2AndV4Terms(String v2Field, String v4Field, Collection<?> value) {
        var terms = new ArrayList<JsonObject>();
        terms.add(JsonObject.of("terms", JsonObject.of(v2Field, value.toArray())));
        terms.add(JsonObject.of("terms", JsonObject.of(v4Field, value.toArray())));
        return buildShould(terms);
    }

    private static JsonObject buildV2AndV4Matches(String v2Field, String v4Field, Collection<?> value) {
        var matches = new ArrayList<JsonObject>();
        value.forEach(v -> {
            matches.add(JsonObject.of("match", JsonObject.of(v2Field, v)));
            matches.add(JsonObject.of("match", JsonObject.of(v4Field, v)));
        });
        return buildShould(matches);
    }

    private static JsonObject buildShould(List<JsonObject> terms) {
        return JsonObject.of("bool", JsonObject.of("should", JsonArray.of(terms.toArray())));
    }
}
