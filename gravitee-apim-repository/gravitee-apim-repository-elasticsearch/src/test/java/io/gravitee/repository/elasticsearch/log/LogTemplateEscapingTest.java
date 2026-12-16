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
package io.gravitee.repository.elasticsearch.log;

import static io.gravitee.repository.analytics.query.DateRangeBuilder.lastDay;
import static io.gravitee.repository.analytics.query.IntervalBuilder.hours;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import freemarker.template.Configuration;
import io.gravitee.repository.analytics.query.AggregationType;
import io.gravitee.repository.analytics.query.Order;
import io.gravitee.repository.analytics.query.SortBuilder;
import io.gravitee.repository.analytics.query.tabular.TabularQuery;
import io.gravitee.repository.analytics.query.tabular.TabularQueryBuilder;
import io.gravitee.repository.healthcheck.query.AbstractQuery;
import io.gravitee.repository.healthcheck.query.DateHistogramQuery;
import io.gravitee.repository.healthcheck.query.QueryBuilders;
import io.gravitee.repository.healthcheck.query.availability.AvailabilityQuery;
import io.gravitee.repository.healthcheck.query.responsetime.AverageResponseTimeQuery;
import java.io.StringWriter;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Caller values stay JSON string values in the log and health-check templates: the request keeps a single sort key, a single root term
 * and its own top-level keys, whatever characters the values hold.
 */
class LogTemplateEscapingTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String INJECTION = "a\":{\"order\":\"asc\"}}],\"docvalue_fields\":[\"security-token\"],\"x\":[{\"b";

    private static Configuration configuration;

    @BeforeAll
    static void loadTemplates() {
        configuration = new Configuration(Configuration.VERSION_2_3_23);
        configuration.setClassLoaderForTemplateLoading(LogTemplateEscapingTest.class.getClassLoader(), "/freemarker");
        configuration.setDefaultEncoding("UTF-8");
        configuration.setNumberFormat("computer");
    }

    @Test
    void should_keep_the_sort_field_a_single_key_of_the_log_search() throws Exception {
        TabularQuery query = TabularQueryBuilder.query()
            .timeRange(lastDay(), hours(1))
            .page(1)
            .size(10)
            .sort(SortBuilder.on(INJECTION, Order.ASC, null))
            .build();

        JsonNode request = MAPPER.readTree(renderLog(query));

        assertThat(request.has("docvalue_fields")).isFalse();
        assertThat(request.get("sort"))
            .singleElement()
            .satisfies(sort -> assertThat(sort.has(INJECTION)).isTrue());
    }

    @Test
    void should_keep_the_root_and_the_terms_strings_in_the_log_search() throws Exception {
        TabularQuery query = TabularQueryBuilder.query()
            .timeRange(lastDay(), hours(1))
            .page(1)
            .size(10)
            .root("api", INJECTION)
            .terms(Map.of("plan\"id", Set.of(INJECTION)))
            .build();

        JsonNode request = MAPPER.readTree(renderLog(query));

        assertThat(request.has("docvalue_fields")).isFalse();
        JsonNode filters = request.get("query").get("bool").get("filter");
        assertThat(filters.findValues("term"))
            .singleElement()
            .satisfies(term -> assertThat(term.get("api").asText()).isEqualTo(INJECTION));
        assertThat(filters.findValues("terms"))
            .singleElement()
            .satisfies(terms ->
                assertThat(terms.get("plan\"id"))
                    .singleElement()
                    .satisfies(v -> assertThat(v.asText()).isEqualTo(INJECTION))
            );
    }

    @Test
    void should_escape_slashes_for_lucene_when_the_filter_ends_with_a_backslash() throws Exception {
        String filter = "path:/a/\\";
        TabularQuery query = TabularQueryBuilder.query().timeRange(lastDay(), hours(1)).page(1).size(10).query(filter).build();

        JsonNode request = MAPPER.readTree(ElasticLogRepository.safeEscapeReplacement(renderLog(query), filter));

        assertThat(request.findValue("query_string").get("query").asText()).isEqualTo("path:\\/a\\/\\\\");
    }

    @Test
    void should_keep_the_request_id_a_string_in_the_log_detail() throws Exception {
        JsonNode request = MAPPER.readTree(render("log/logById.ftl", Map.of("requestId", INJECTION)));

        assertThat(request.has("docvalue_fields")).isFalse();
        assertThat(request.get("query").get("term").get("_id").asText()).isEqualTo(INJECTION);
    }

    @Test
    void should_keep_the_id_a_string_in_the_health_check_log() throws Exception {
        JsonNode request = MAPPER.readTree(render("healthcheck/log.ftl", Map.of("id", INJECTION)));

        assertThat(request.has("docvalue_fields")).isFalse();
        assertThat(request.findValue("_id").asText()).isEqualTo(INJECTION);
    }

    @Test
    void should_keep_the_api_a_string_in_the_health_check_queries() throws Exception {
        Map<String, AbstractQuery<?>> queries = Map.of(
            "healthcheck/avg-availability.ftl",
            QueryBuilders.availability().api(INJECTION).field(AvailabilityQuery.Field.ENDPOINT).build(),
            "healthcheck/avg-response-time.ftl",
            QueryBuilders.responseTime().api(INJECTION).field(AverageResponseTimeQuery.Field.ENDPOINT).build(),
            "healthcheck/logs.ftl",
            QueryBuilders.logs().api(INJECTION).page(1).size(10).build()
        );

        for (Map.Entry<String, AbstractQuery<?>> entry : queries.entrySet()) {
            JsonNode request = MAPPER.readTree(render(entry.getKey(), Map.of("query", entry.getValue())));

            assertThat(request.has("docvalue_fields")).as(entry.getKey()).isFalse();
            assertThat(request.findValue("term").get("api").asText()).as(entry.getKey()).isEqualTo(INJECTION);
        }
    }

    @Test
    void should_keep_the_api_and_the_aggregation_field_strings_in_the_health_check_histogram() throws Exception {
        DateHistogramQuery query = QueryBuilders.dateHistogram()
            .api(INJECTION)
            .timeRange(lastDay(), hours(1))
            .aggregation(AggregationType.FIELD, INJECTION)
            .build();

        JsonNode request = MAPPER.readTree(
            render("healthcheck/avg-date-histogram.ftl", Map.of("query", query, "roundedFrom", 0L, "roundedTo", 1L))
        );

        assertThat(request.has("docvalue_fields")).isFalse();
        assertThat(request.findValue("term").get("api").get("value").asText()).isEqualTo(INJECTION);
        JsonNode aggregation = request.get("aggregations").get("by_date").get("aggregations").get("by_" + INJECTION);
        assertThat(aggregation.get("terms").get("field").asText()).isEqualTo(INJECTION);
    }

    @Test
    void should_keep_the_gateway_a_string_in_the_monitoring_request() throws Exception {
        JsonNode request = MAPPER.readTree(render("monitor/monitoringRequest.ftl", Map.of("gateway", INJECTION)));

        assertThat(request.has("docvalue_fields")).isFalse();
        assertThat(request.findValue("term").get("gateway").asText()).isEqualTo(INJECTION);
    }

    private static String renderLog(TabularQuery query) throws Exception {
        return render("log/log.ftl", ElasticLogRepository.templateData(query));
    }

    private static String render(String templateName, Map<String, Object> data) throws Exception {
        StringWriter writer = new StringWriter();
        configuration.getTemplate(templateName).process(data, writer);
        return writer.toString();
    }
}
