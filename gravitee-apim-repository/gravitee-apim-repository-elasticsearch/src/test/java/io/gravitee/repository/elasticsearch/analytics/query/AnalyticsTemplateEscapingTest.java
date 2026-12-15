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
package io.gravitee.repository.elasticsearch.analytics.query;

import static io.gravitee.repository.analytics.query.DateRangeBuilder.lastDay;
import static io.gravitee.repository.analytics.query.IntervalBuilder.hours;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import freemarker.template.Configuration;
import freemarker.template.Template;
import io.gravitee.repository.analytics.query.AbstractQuery;
import io.gravitee.repository.analytics.query.AggregationType;
import io.gravitee.repository.analytics.query.Order;
import io.gravitee.repository.analytics.query.QueryBuilders;
import io.gravitee.repository.analytics.query.SortBuilder;
import io.gravitee.repository.analytics.query.SortType;
import io.gravitee.repository.analytics.query.count.CountQueryBuilder;
import java.io.StringWriter;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The caller's query and field names stay JSON string values in the four analytics templates, whatever characters they hold, and the
 * filter on the root (the caller's application or API) is kept. The query keeps its legacy contract: the Console and the Portal send it
 * already escaped for JSON.
 */
class AnalyticsTemplateEscapingTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String ROOT_FIELD = "application";
    private static final String ROOT_ID = "my\"application";

    private static Configuration configuration;

    @BeforeAll
    static void loadTemplates() {
        configuration = new Configuration(Configuration.VERSION_2_3_23);
        configuration.setClassLoaderForTemplateLoading(AnalyticsTemplateEscapingTest.class.getClassLoader(), "/freemarker");
        configuration.setDefaultEncoding("UTF-8");
        // As FreeMarkerComponent: timestamps must render as plain numbers whatever the JVM locale.
        configuration.setNumberFormat("computer");
    }

    static Stream<Arguments> queries() {
        return Stream.of(
            Arguments.of("bare quotes", "path:\"/a b\"", "path:\"/a b\""),
            Arguments.of("quotes escaped for JSON, as the Console sends them", "path:\\\"\\\\/a\\\"", "path:\"\\/a\""),
            Arguments.of("trailing backslash", "path:a\\", "path:a\\"),
            Arguments.of("control characters", "status:200\nAND\tpath:a\u0001", "status:200\nAND\tpath:a\u0001"),
            Arguments.of("backslash before a control character", "path:a\\\n", "path:a\\\n")
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("queries")
    void should_keep_the_query_a_string_and_the_root_filter_in_a_count(String description, String query, String expected) throws Exception {
        var count = CountQueryBuilder.query().query(query).root(ROOT_FIELD, ROOT_ID).build();

        assertQueryAndRoot(render("analytics/count.ftl", count), expected);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("queries")
    void should_keep_the_query_a_string_and_the_root_filter_in_stats(String description, String query, String expected) throws Exception {
        var stats = QueryBuilders.stats()
            .field("response-time")
            .timeRange(lastDay(), hours(1))
            .query(query)
            .root(ROOT_FIELD, ROOT_ID)
            .build();

        assertQueryAndRoot(render("analytics/stats.ftl", stats), expected);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("queries")
    void should_keep_the_query_a_string_and_the_root_filter_in_a_group_by(String description, String query, String expected)
        throws Exception {
        var groupBy = QueryBuilders.groupBy().field("status").timeRange(lastDay(), hours(1)).query(query).root(ROOT_FIELD, ROOT_ID).build();

        assertQueryAndRoot(render("analytics/groupBy.ftl", groupBy), expected);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("queries")
    void should_keep_the_query_a_string_and_the_root_filter_in_a_date_histogram(String description, String query, String expected)
        throws Exception {
        var dateHistogram = QueryBuilders.dateHistogram().timeRange(lastDay(), hours(1)).query(query).root(ROOT_FIELD, ROOT_ID).build();

        assertQueryAndRoot(render("analytics/dateHistogram.ftl", dateHistogram), expected);
    }

    @Test
    void should_keep_field_names_strings_in_a_group_by() throws Exception {
        var groupBy = QueryBuilders.groupBy()
            .field("my\"field")
            .timeRange(lastDay(), hours(1))
            .terms(Map.of("api\"name", Set.of("api\"1")))
            .sort(SortBuilder.on("sort\"field", Order.DESC, SortType.AVG))
            .root(ROOT_FIELD, ROOT_ID)
            .build();

        JsonNode request = MAPPER.readTree(render("analytics/groupBy.ftl", groupBy));

        JsonNode aggregation = request.get("aggregations").get("by_my\"field");
        assertThat(aggregation.get("terms").get("field").asText()).isEqualTo("my\"field");
        assertThat(aggregation.get("terms").get("order").has("sort\"field")).isTrue();
        assertThat(request.toString()).contains("\"api\\\"name\":[\"api\\\"1\"]");
    }

    @Test
    void should_keep_field_names_strings_in_stats_and_date_histogram() throws Exception {
        var stats = QueryBuilders.stats().field("my\"field").timeRange(lastDay(), hours(1)).root(ROOT_FIELD, ROOT_ID).build();
        var dateHistogram = QueryBuilders.dateHistogram()
            .timeRange(lastDay(), hours(1))
            .aggregation(AggregationType.FIELD, "my\"field")
            .aggregation(AggregationType.AVG, "my\"field")
            .root(ROOT_FIELD, ROOT_ID)
            .build();

        JsonNode statsRequest = MAPPER.readTree(render("analytics/stats.ftl", stats));
        JsonNode histogramRequest = MAPPER.readTree(render("analytics/dateHistogram.ftl", dateHistogram));

        assertThat(statsRequest.get("aggregations").get("by_my\"field").get("stats").get("field").asText()).isEqualTo("my\"field");
        JsonNode histogramAggregations = histogramRequest.get("aggregations").get("by_date").get("aggregations");
        assertThat(histogramAggregations.get("by_my\"field").get("terms").get("field").asText()).isEqualTo("my\"field");
        assertThat(histogramAggregations.get("avg_my\"field").get("avg").get("field").asText()).isEqualTo("my\"field");
    }

    private static void assertQueryAndRoot(String rendered, String expectedQuery) throws Exception {
        JsonNode filters = MAPPER.readTree(rendered).get("query").get("bool").get("filter");

        assertThat(filters.findValues("query_string"))
            .singleElement()
            .satisfies(queryString -> assertThat(queryString.get("query").asText()).isEqualTo(expectedQuery));
        assertThat(filters.findValues("term"))
            .singleElement()
            .satisfies(term -> assertThat(term.get(ROOT_FIELD).asText()).isEqualTo(ROOT_ID));
    }

    private static String render(String templateName, AbstractQuery<?> query) throws Exception {
        Template template = configuration.getTemplate(templateName);
        Map<String, Object> data = new HashMap<>(AbstractElasticsearchQueryCommand.templateData(query));
        data.put("roundedFrom", 0L);
        data.put("roundedTo", 1L);
        StringWriter writer = new StringWriter();
        template.process(data, writer);
        return writer.toString();
    }
}
