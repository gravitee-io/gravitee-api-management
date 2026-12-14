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
package io.gravitee.apim.reporter.common.formatter.elasticsearch;

import static io.gravitee.apim.reporter.common.formatter.Mappers.JSON;
import static io.gravitee.apim.reporter.common.formatter.Mappers.JSON_LINES;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import io.gravitee.apim.reporter.common.formatter.AbstractFormatterTest;
import io.gravitee.apim.reporter.common.formatter.Type;
import io.gravitee.node.api.Node;
import io.gravitee.reporter.api.Reportable;
import io.gravitee.reporter.api.monitor.Monitor;
import io.gravitee.reporter.api.v4.metric.Metrics;
import java.io.IOException;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * @author Antoine CORDIER (antoine.cordier at graviteesource.com)
 * @author GraviteeSource Team
 */
class ElasticsearchFormatterTest extends AbstractFormatterTest {

    private static final ObjectMapper STRICT_JSON = new ObjectMapper().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);

    private static final ObjectReader STRICT_JSON_LINES = STRICT_JSON.readerFor(JsonNode.class);

    @Override
    protected Type type() {
        return Type.ELASTICSEARCH;
    }

    @CsvSource(
        {
            "log, log.Log, log.json, elasticsearch/log.json",
            "metrics, http.Metrics, metrics.json, elasticsearch/metrics.json",
            "metrics with additional, http.Metrics, metrics-with-additional.json, elasticsearch/metrics-with-additional.json",
            "endpoint status, health.EndpointStatus, endpoint-status.json, elasticsearch/endpoint-status.json",
            "v4-log, v4.log.Log, v4/log.json, elasticsearch/v4/log.json",
            "v4 metrics, v4.metric.Metrics, v4/metrics.json, elasticsearch/v4/metrics.json",
            "v4 metrics with invalid remote address, v4.metric.Metrics, v4/metrics-with-invalid-remote-address.json, elasticsearch/v4/metrics-with-invalid-remote-address.json",
            "v4 metrics with null transaction id, v4.metric.Metrics, v4/metrics-with-null-transaction-id.json, elasticsearch/v4/metrics-with-null-transaction-id.json",
            "message metrics, v4.metric.MessageMetrics, v4/message-metrics.json, elasticsearch/v4/message-metrics.json",
            "message metrics with connection dimensions, v4.metric.MessageMetrics, v4/message-metrics-with-connection-dimensions.json, elasticsearch/v4/message-metrics-with-connection-dimensions.json",
            "message log, v4.log.MessageLog, v4/message-log.json, elasticsearch/v4/message-log.json",
            "v4 metrics with warnings, v4.metric.Metrics, v4/metrics-with-warnings.json, elasticsearch/v4/metrics-with-warnings.json",
            "v4 metrics with additional, v4.metric.Metrics, v4/metrics-with-additional.json, elasticsearch/v4/metrics-with-additional.json",
            "message metrics with additional, v4.metric.MessageMetrics, v4/message-metrics-with-additional.json, elasticsearch/v4/message-metrics-with-additional.json",
            "message metrics with apostrophe in json additional, v4.metric.MessageMetrics, v4/message-metrics-with-apostrophe-in-json-additional.json, elasticsearch/v4/message-metrics-with-apostrophe-in-json-additional.json",
            "api event metrics, v4.metric.event.ApiEventMetrics, v4/api-event-metrics.json, elasticsearch/v4/api-event-metrics.json",
            "application event metrics, v4.metric.event.ApplicationEventMetrics, v4/application-event-metrics.json, elasticsearch/v4/application-event-metrics.json",
            "topic event metrics, v4.metric.event.TopicEventMetrics, v4/topic-event-metrics.json, elasticsearch/v4/topic-event-metrics.json",
            "topic event metrics with null api, v4.metric.event.TopicEventMetrics, v4/topic-event-metrics-null-api.json, elasticsearch/v4/topic-event-metrics-null-api.json",
            "operation event metrics, v4.metric.event.OperationEventMetrics, v4/operation-event-metrics.json, elasticsearch/v4/operation-event-metrics.json",
            "decision report, v4.report.DecisionReport, v4/decision-report.json, elasticsearch/v4/decision-report.json",
            "decision report with quotes, v4.report.DecisionReport, v4/decision-report-with-quotes.json, elasticsearch/v4/decision-report-with-quotes.json",
        }
    )
    @ParameterizedTest(name = "{0}")
    void should_format(String testName, String className, String input, String output) throws IOException {
        var utcZone = ZoneId.of("UTC");

        try (var javaTime = mockStatic(ZoneId.class)) {
            javaTime.when(ZoneId::systemDefault).thenReturn(utcZone);

            resetFormatter();

            var given = readGiven(input, className);
            var expected = readExpected(output);

            assertThat(JSON.readTree(formatter.format(given).getBytes())).usingRecursiveComparison().isEqualTo(JSON.readTree(expected));
        }
    }

    @CsvSource(
        {
            "log, log.Log, log.json, elasticsearch/log.jsonl",
            "metrics, http.Metrics, metrics.json, elasticsearch/metrics.jsonl",
            "metrics with additional, http.Metrics, metrics-with-additional.json, elasticsearch/metrics-with-additional.jsonl",
            "endpoint status, health.EndpointStatus, endpoint-status.json, elasticsearch/endpoint-status.jsonl",
            "v4 log, v4.log.Log, v4/log.json, elasticsearch/v4/log.jsonl",
            "v4 metrics, v4.metric.Metrics, v4/metrics.json, elasticsearch/v4/metrics.jsonl",
            "v4 metrics with invalid remote address, v4.metric.Metrics, v4/metrics-with-invalid-remote-address.json, elasticsearch/v4/metrics-with-invalid-remote-address.jsonl",
            "v4 metrics with null transaction id, v4.metric.Metrics, v4/metrics-with-null-transaction-id.json, elasticsearch/v4/metrics-with-null-transaction-id.jsonl",
            "message metrics, v4.metric.MessageMetrics, v4/message-metrics.json, elasticsearch/v4/message-metrics.jsonl",
            "message log, v4.log.MessageLog, v4/message-log.json, elasticsearch/v4/message-log.jsonl",
            "api event metrics, v4.metric.event.ApiEventMetrics, v4/api-event-metrics.json, elasticsearch/v4/api-event-metrics.jsonl",
            "decision report, v4.report.DecisionReport, v4/decision-report.json, elasticsearch/v4/decision-report.jsonl",
            "application event metrics, v4.metric.event.ApplicationEventMetrics, v4/application-event-metrics.json, elasticsearch/v4/application-event-metrics.jsonl",
            "topic event metrics, v4.metric.event.TopicEventMetrics, v4/topic-event-metrics.json, elasticsearch/v4/topic-event-metrics.jsonl",
            "operation event metrics, v4.metric.event.OperationEventMetrics, v4/operation-event-metrics.json, elasticsearch/v4/operation-event-metrics.jsonl",
        }
    )
    @ParameterizedTest(name = "{0}")
    void should_format_with_options(String testName, String className, String input, String output) throws IOException {
        var utcZone = ZoneId.of("UTC");

        try (var javaTime = mockStatic(ZoneId.class)) {
            javaTime.when(ZoneId::systemDefault).thenReturn(utcZone);

            resetFormatter();

            Object indexName = "gravitee-" + className + "-2023.08.28";
            Object pipeline = "my-pipeline";

            var options = Map.of("index", indexName, "pipeline", pipeline);
            var given = readGiven(input, className);
            var expected = readExpected(output);

            assertThat(JSON_LINES.readLines(formatter.format(given, options).getBytes()))
                .usingRecursiveComparison()
                .isEqualTo(JSON_LINES.readLines(expected));
        }
    }

    static Stream<Arguments> every_reportable_of_every_elasticsearch_version() {
        var reportables = List.of(
            Arguments.of("log.Log", "log.json"),
            Arguments.of("http.Metrics", "metrics.json"),
            Arguments.of("http.Metrics", "metrics-with-additional.json"),
            Arguments.of("health.EndpointStatus", "endpoint-status.json"),
            Arguments.of("monitor.Monitor", "monitor.json"),
            Arguments.of("v4.log.Log", "v4/log.json"),
            Arguments.of("v4.metric.Metrics", "v4/metrics.json"),
            Arguments.of("v4.metric.Metrics", "v4/metrics-with-additional.json"),
            Arguments.of("v4.metric.Metrics", "v4/metrics-with-warnings.json"),
            Arguments.of("v4.metric.MessageMetrics", "v4/message-metrics-with-additional.json"),
            Arguments.of("v4.log.MessageLog", "v4/message-log.json"),
            Arguments.of("v4.metric.event.ApiEventMetrics", "v4/api-event-metrics.json"),
            Arguments.of("v4.metric.event.ApplicationEventMetrics", "v4/application-event-metrics.json"),
            Arguments.of("v4.metric.event.TopicEventMetrics", "v4/topic-event-metrics.json"),
            Arguments.of("v4.metric.event.OperationEventMetrics", "v4/operation-event-metrics.json"),
            Arguments.of("v4.metric.MessageMetrics", "v4/message-metrics-with-connection-dimensions.json"),
            Arguments.of("v4.report.DecisionReport", "v4/decision-report.json")
        );
        return Stream.of(7, 8, 9).flatMap(version ->
            Stream.of(false, true).flatMap(bulk ->
                reportables.stream().map(reportable -> Arguments.of(version, bulk, reportable.get()[0], reportable.get()[1]))
            )
        );
    }

    @MethodSource("every_reportable_of_every_elasticsearch_version")
    @ParameterizedTest(name = "es{0}x bulk={1} {3}")
    void should_escape_quotes_and_backslashes_in_every_string_field(int elasticsearchVersion, boolean bulk, String className, String input)
        throws IOException {
        Node node = when(mock(Node.class).id()).thenReturn(SpecialCharacterStrings.appendTo("gateway-id")).getMock();
        var versionedFormatter = new ElasticsearchFormatter<Reportable>(node, elasticsearchVersion);
        var reportable = SpecialCharacterStrings.appendTo(readGiven(input, className));
        Map<String, Object> options = bulk
            ? Map.of("index", SpecialCharacterStrings.appendTo("gravitee-index"), "pipeline", SpecialCharacterStrings.appendTo("pipeline"))
            : null;

        var lines = STRICT_JSON_LINES.<JsonNode>readValues(versionedFormatter.format(reportable, options).getBytes()).readAll();

        var strings = new ArrayList<String>();
        lines.forEach(line -> collectStrings(line, strings));
        assertThat(lines).hasSize(bulk ? 2 : 1);
        assertThat(strings)
            .doesNotContain("extra")
            .noneMatch(s -> s.contains("\\\""));
        // A message document id joins the correlation id and the connector type, so the marker can sit mid-value.
        assertThat(strings)
            .filteredOn(s -> s.contains("a\"b"))
            .isNotEmpty()
            .allMatch(s -> s.contains(SpecialCharacterStrings.MARK));
    }

    @Test
    void should_store_request_values_verbatim() throws IOException {
        var metrics = readGiven("v4/metrics.json", Metrics.class);
        metrics.setTransactionId("tx\"x");
        metrics.setClientIdentifier("ci\"x");
        metrics.setPathInfo("/raw\"x\\");
        metrics.setMappedPath("/raw\"x\\");

        var document = STRICT_JSON.readTree(formatter.format(metrics).getBytes());

        assertThat(document.get("transaction-id").asText()).isEqualTo("tx\"x");
        assertThat(document.get("client-identifier").asText()).isEqualTo("ci\"x");
        assertThat(document.get("path-info").asText()).isEqualTo("/raw\"x\\");
        assertThat(document.get("mapped-path").asText()).isEqualTo("/raw\"x\\");
    }

    private static void collectStrings(JsonNode node, List<String> strings) {
        if (node.isTextual()) {
            strings.add(node.asText());
        }
        node
            .properties()
            .forEach(field -> {
                strings.add(field.getKey());
                collectStrings(field.getValue(), strings);
            });
        if (node.isArray()) {
            node.forEach(element -> collectStrings(element, strings));
        }
    }

    @Test
    void should_format_monitor() throws IOException {
        var utcZone = ZoneId.of("UTC");

        try (var javaTime = mockStatic(ZoneId.class)) {
            javaTime.when(ZoneId::systemDefault).thenReturn(utcZone);

            resetFormatter();

            var given = readGiven("monitor.json", Monitor.class);
            var expected = readExpected("elasticsearch/monitor.json");

            assertThat(JSON.readTree(formatter.format(given).getBytes()))
                .usingRecursiveComparison()
                .ignoringFields("_children._id._value") // Ignored since it is randomly generated
                .ignoringFields("_children.hostname._value") // Ignored since it is statically initialized
                .isEqualTo(JSON.readTree(expected));
        }
    }

    @Test
    void should_format_monitor_with_options() throws IOException {
        var utcZone = ZoneId.of("UTC");

        try (var javaTime = mockStatic(ZoneId.class)) {
            javaTime.when(ZoneId::systemDefault).thenReturn(utcZone);

            resetFormatter();

            Object indexName = "gravitee-monitor-2023.08.28";
            Object pipeline = "my-pipeline";

            var options = Map.of("index", indexName, "pipeline", pipeline);
            var given = readGiven("monitor.json", Monitor.class);
            var expected = readExpected("elasticsearch/monitor.jsonl");

            assertThat(JSON_LINES.readLines(formatter.format(given, options).getBytes()))
                .usingRecursiveComparison()
                .ignoringFields("_children._id._value") // Ignored since it is randomly generated
                .ignoringFields("_children.hostname._value") // Ignored since it is statically initialized
                .isEqualTo(JSON_LINES.readLines(expected));
        }
    }
}
