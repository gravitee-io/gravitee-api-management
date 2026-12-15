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
import io.gravitee.repository.analytics.query.Order;
import io.gravitee.repository.analytics.query.SortBuilder;
import io.gravitee.repository.analytics.query.tabular.TabularQuery;
import io.gravitee.repository.analytics.query.tabular.TabularQueryBuilder;
import io.gravitee.repository.elasticsearch.utils.JsonStringFragment;
import java.io.StringWriter;
import java.util.HashMap;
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
        configuration = new Configuration(Configuration.VERSION_2_3_32);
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

    private static String renderLog(TabularQuery query) throws Exception {
        Map<String, Object> data = new HashMap<>();
        data.put("query", query);
        if (query.query() != null) {
            data.put("filter", JsonStringFragment.escape(query.query().filter()));
        }
        return render("log/log.ftl", data);
    }

    private static String render(String templateName, Map<String, Object> data) throws Exception {
        StringWriter writer = new StringWriter();
        configuration.getTemplate(templateName).process(data, writer);
        return writer.toString();
    }
}
