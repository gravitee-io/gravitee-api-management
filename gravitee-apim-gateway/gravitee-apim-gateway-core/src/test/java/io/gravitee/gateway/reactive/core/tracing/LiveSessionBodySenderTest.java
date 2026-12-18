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
package io.gravitee.gateway.reactive.core.tracing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.gravitee.gateway.api.buffer.Buffer;
import io.gravitee.node.api.opentelemetry.redaction.MaskingStrategy;
import io.gravitee.node.api.opentelemetry.redaction.RedactionConfig;
import io.gravitee.node.api.opentelemetry.redaction.RedactionRule;
import io.gravitee.node.opentelemetry.OpenTelemetryFactory;
import io.gravitee.node.opentelemetry.configuration.OpenTelemetryConfiguration;
import io.gravitee.node.opentelemetry.exporter.LogRecordExporterFactory;
import io.gravitee.node.opentelemetry.exporter.SpanExporterFactory;
import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.logs.data.LogRecordData;
import io.opentelemetry.sdk.logs.export.LogRecordExporter;
import io.opentelemetry.sdk.resources.Resource;
import io.vertx.core.Vertx;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;

/**
 * With the exporter and the redactor of gravitee-node, and a collector that only answers when told to.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LiveSessionBodySenderTest {

    private static final String TRACE_ID = "0af7651916cd43dd8448eb211c80319c";
    private static final String SPAN_ID = "b7ad6b7169203331";
    private static final int KB = 1024;
    private static final int MAX_SIZE = 20 * KB;
    // 50 KB of messages being sent, 10 KB of logs of given up bodies, 40 KB of bodies
    private static final long LIMIT = 100 * KB;
    private static final long IDLE = 60 * KB;
    private static final String ID = "gravitee.live_session.body.id";
    private static final String SIZE = "gravitee.live_session.body.size";
    private static final String REASON = "gravitee.live_session.body.not_captured_reason";
    private static final String DECLARED_SIZE = "gravitee.live_session.body.size_declared";

    private final OtlpLogCollector collector = new OtlpLogCollector();
    private final LiveSessionBodyBudget budget = new LiveSessionBodyBudget(LIMIT);
    private Vertx vertx;
    private OpenTelemetryFactory openTelemetryFactory;
    private LiveSessionBodySender cut;

    @BeforeEach
    void setUp() throws Exception {
        collector.start();
        vertx = Vertx.vertx();
        var environment = new MockEnvironment();
        var configuration = OpenTelemetryConfiguration.builder()
            .environment(environment)
            .tracesEnabled(true)
            .logsEndpoint(collector.endpoint())
            .compression("none")
            .timeout(500)
            .build();
        openTelemetryFactory = new OpenTelemetryFactory(
            configuration,
            new SpanExporterFactory(configuration, vertx),
            new LogRecordExporterFactory(configuration, vertx)
        );
        cut = new LiveSessionBodySender(openTelemetryFactory.createLogRecordExporter(), budget, MAX_SIZE);
    }

    @AfterEach
    void tearDown() {
        cut.stop();
        vertx.close().toCompletionStage().toCompletableFuture().join();
        collector.stop();
    }

    @Nested
    class Log {

        @Test
        void should_link_the_body_to_its_span_and_to_its_session() {
            // Given
            collector.answerAll(200);

            // When
            send("body-1", "{\"made\":\"up\"}");

            // Then
            var log = onlyLog();
            assertThat(log.body()).isEqualTo("{\"made\":\"up\"}");
            assertThat(log.traceId()).isEqualTo(TRACE_ID);
            assertThat(log.spanId()).isEqualTo(SPAN_ID);
            assertThat(log.resource()).containsEntry("gravitee.live_session.id", "session-1").containsEntry("service.name", "gateway");
            assertThat(log.attributes()).containsExactlyInAnyOrderEntriesOf(
                Map.of(
                    ID,
                    "body-1",
                    "gravitee.live_session.body.side",
                    "response",
                    SIZE,
                    "13",
                    "gravitee.api.id",
                    "api-1",
                    "gravitee.env.id",
                    "env-1"
                )
            );
        }

        @Test
        void should_read_the_body_with_its_charset() {
            // Given
            collector.answerAll(200);
            var body = cut.newBody();
            body.add(Buffer.buffer("déjà".getBytes(StandardCharsets.ISO_8859_1)));

            // When
            cut.send(log("body-1", null, StandardCharsets.ISO_8859_1, RedactionConfig.EMPTY), body);

            // Then
            assertThat(onlyLog().body()).isEqualTo("déjà");
        }

        @Test
        void should_keep_a_character_cut_between_two_chunks() {
            // Given
            collector.answerAll(200);
            byte[] euro = "€".getBytes(StandardCharsets.UTF_8);
            var body = cut.newBody();
            body.add(Buffer.buffer(new byte[] { euro[0] }));
            body.add(Buffer.buffer(new byte[] { euro[1], euro[2] }));

            // When
            cut.send(log("body-1"), body);

            // Then
            assertThat(onlyLog().body()).isEqualTo("€");
        }

        @Test
        void should_send_an_empty_body_without_a_reason() {
            // Given
            collector.answerAll(200);

            // When
            cut.send(log("body-1"), cut.newBody());

            // Then
            var log = onlyLog();
            assertThat(log.body()).isEmpty();
            assertThat(log.attributes()).containsEntry(SIZE, "0").doesNotContainKeys(REASON, DECLARED_SIZE);
        }

        @Test
        void should_not_tell_the_declared_size_of_a_body_that_is_sent() {
            // Given
            collector.answerAll(200);
            var body = cut.newBody();
            body.add(Buffer.buffer("whole"));

            // When
            cut.send(log("body-1", 5L, StandardCharsets.UTF_8, RedactionConfig.EMPTY), body);

            // Then
            assertThat(onlyLog().attributes()).doesNotContainKey(DECLARED_SIZE);
        }
    }

    @Nested
    class Budget {

        @ParameterizedTest
        @ValueSource(ints = { 200, 400 })
        void should_give_the_bytes_back_once_the_collector_has_answered(final int status) {
            // Given
            send("body-1", "a".repeat(10_000));
            await().until(() -> collector.messages().size() == 1);
            assertThat(budget.reserved()).isGreaterThanOrEqualTo(IDLE + 10_000);

            // When
            collector.answerAll(status);

            // Then
            awaitIdle();
        }

        @Test
        void should_give_the_bytes_back_when_the_collector_never_answers() {
            // When
            send("body-1", "a".repeat(10_000));

            // Then
            await().until(() -> !collector.messages().isEmpty());
            assertThat(budget.reserved()).isGreaterThanOrEqualTo(IDLE + 10_000);
            await()
                .atMost(Duration.ofSeconds(30))
                .until(() -> budget.reserved() == IDLE);
        }

        @Test
        void should_give_up_a_body_that_does_not_fit_and_say_so_while_the_collector_is_silent() {
            // Given
            send("body-1", "a".repeat(19 * KB));
            send("body-2", "a".repeat(19 * KB));

            // When
            var body = cut.newBody();
            body.add(Buffer.buffer("b".repeat(10 * KB)));
            cut.send(log("body-3", 10L * KB, StandardCharsets.UTF_8, RedactionConfig.EMPTY), body);

            // Then
            assertThat(budget.reserved()).isLessThanOrEqualTo(LIMIT);
            collector.answerAll(200);
            awaitIdle();
            var log = logOf("body-3");
            assertThat(log.body()).isEmpty();
            assertThat(log.attributes()).containsEntry(REASON, "budget").containsEntry(DECLARED_SIZE, "10240");
        }

        @Test
        void should_give_back_what_a_body_holds_as_soon_as_it_is_given_up() {
            // Given
            var body = cut.newBody();
            body.add(Buffer.buffer("a".repeat(15 * KB)));
            assertThat(budget.reserved()).isGreaterThanOrEqualTo(IDLE + 15 * KB);

            // When
            body.add(Buffer.buffer("a".repeat(6 * KB)));

            // Then
            assertThat(budget.reserved()).isEqualTo(IDLE);
        }

        @Test
        void should_count_what_the_chunks_take_besides_their_content() {
            // Given
            collector.answerAll(200);
            var body = cut.newBody();

            // When: 10 KB of content that take far more than the 40 KB left once each byte is held apart
            for (int i = 0; i < 10 * KB; i++) {
                body.add(Buffer.buffer("a"));
            }
            cut.send(log("body-1"), body);

            // Then
            assertThat(onlyLog().attributes()).containsEntry(REASON, "budget").containsEntry(SIZE, "10240");
            awaitIdle();
        }

        @Test
        void should_send_nothing_and_give_the_bytes_back_when_a_body_is_dropped() {
            // Given
            collector.answerAll(200);
            var dropped = cut.newBody();
            dropped.add(Buffer.buffer("dropped"));

            // When
            dropped.drop();
            cut.send(log("dropped"), dropped);
            send("body-1", "sent");

            // Then
            awaitIdle();
            assertThat(collector.logs()).extracting(OtlpLogCollector.Log::body).containsExactly("sent");
        }

        @Test
        void should_lose_the_logs_of_given_up_bodies_beyond_their_share() {
            // Given
            assertThat(budget.tryReserve(LIMIT - IDLE)).isTrue();

            // When
            for (int i = 0; i < 50; i++) {
                var body = cut.newBody();
                body.add(Buffer.buffer("a"));
                cut.send(log("body-" + i), body);
            }

            // Then
            assertThat(budget.reserved()).isEqualTo(LIMIT);
            collector.answerAll(200);
            await().untilAsserted(() -> assertThat(collector.logs()).hasSize(10));
            assertThat(collector.logs()).allSatisfy(log -> assertThat(log.attribute(REASON)).isEqualTo("budget"));
        }

        @Test
        void should_send_a_body_of_exactly_the_max_size_with_the_minimum_budget() {
            // Given
            var minimum = LiveSessionBodyBudget.fromConfiguration("1KB", MAX_SIZE);
            var sender = new LiveSessionBodySender(openTelemetryFactory.createLogRecordExporter(), minimum, MAX_SIZE);
            collector.answerAll(200);
            // The JVM holds this text on two bytes per character
            String text = "€" + "a".repeat(MAX_SIZE - 3);
            var body = sender.newBody();
            body.add(Buffer.buffer(text));

            // When
            sender.send(log("body-1"), body);

            // Then
            assertThat(onlyLog().body()).isEqualTo(text);
            sender.stop();
        }
    }

    @Nested
    class MaxSize {

        @Test
        void should_give_up_a_body_above_the_max_size_and_tell_the_size_seen() {
            // Given
            collector.answerAll(200);
            var body = cut.newBody();
            body.add(Buffer.buffer("a".repeat(MAX_SIZE)));
            body.add(Buffer.buffer("a"));
            body.add(Buffer.buffer("a"));

            // When
            cut.send(log("body-1"), body);

            // Then
            var log = onlyLog();
            assertThat(log.body()).isEmpty();
            assertThat(log.attributes())
                .containsEntry(REASON, "max_size")
                .containsEntry(SIZE, String.valueOf(MAX_SIZE + 2))
                .doesNotContainKey(DECLARED_SIZE);
            awaitIdle();
        }

        @Test
        void should_keep_the_first_reason() {
            // Given
            collector.answerAll(200);
            var body = cut.newBody();
            body.add(Buffer.buffer("a".repeat(MAX_SIZE + 1)));
            body.giveUp(LiveSessionBody.INTERRUPTED);

            // When
            cut.send(log("body-1"), body);

            // Then
            assertThat(onlyLog().attribute(REASON)).isEqualTo("max_size");
        }
    }

    @Nested
    class Redaction {

        @Test
        void should_mask_a_secret_cut_between_two_chunks() {
            // Given
            collector.answerAll(200);
            var rules = rules("http.response.body", "\"password\":\"(?<redact>[^\"]+)\"");
            var body = cut.newBody();
            body.add(Buffer.buffer("{\"password\":\"made-"));
            body.add(Buffer.buffer("up\"}"));

            // When
            cut.send(log("body-1", null, StandardCharsets.UTF_8, rules), body);

            // Then
            assertThat(onlyLog().body()).isEqualTo("{\"password\":\"[REDACTED]\"}");
            awaitIdle();
        }

        @Test
        void should_not_apply_the_rules_of_the_request_to_the_response() {
            // Given
            collector.answerAll(200);
            var body = cut.newBody();
            body.add(Buffer.buffer("made-up"));

            // When
            cut.send(log("body-1", null, StandardCharsets.UTF_8, rules("http.request.body", null)), body);

            // Then
            assertThat(onlyLog().body()).isEqualTo("made-up");
        }

        @Test
        void should_mask_the_whole_body_with_a_rule_without_value_pattern() {
            // Given
            collector.answerAll(200);
            var body = cut.newBody();
            body.add(Buffer.buffer("{\"password\":"));
            body.add(Buffer.buffer("\"made-up\"}"));

            // When
            cut.send(log("body-1", LiveSessionBodyLog.Side.RESPONSE, rules("http.response.body", null)), body);

            // Then
            assertThat(onlyLog().body()).isEqualTo("[REDACTED]");
            awaitIdle();
        }

        @Test
        void should_mask_a_request_body_with_the_rules_of_the_request() {
            // Given
            collector.answerAll(200);
            var rules = rules("http.request.body", "\"password\":\"(?<redact>[^\"]+)\"");
            var body = cut.newBody();
            body.add(Buffer.buffer("{\"password\":\"made-up\"}"));

            // When
            cut.send(log("body-1", LiveSessionBodyLog.Side.REQUEST, rules), body);

            // Then
            assertThat(onlyLog().body()).isEqualTo("{\"password\":\"[REDACTED]\"}");
            awaitIdle();
        }

        @Test
        void should_not_apply_the_rules_of_the_response_to_the_request() {
            // Given
            collector.answerAll(200);
            var body = cut.newBody();
            body.add(Buffer.buffer("made-up"));

            // When
            cut.send(log("body-1", LiveSessionBodyLog.Side.REQUEST, rules("http.response.body", null)), body);

            // Then
            assertThat(onlyLog().body()).isEqualTo("made-up");
        }

        @Test
        void should_not_send_a_body_a_rule_fails_on() {
            // Given: a repeated group exhausts the stack on a long value
            collector.answerAll(200);
            var body = cut.newBody();
            body.add(Buffer.buffer("xy".repeat(MAX_SIZE / 2)));

            // When
            cut.send(log("body-1", null, StandardCharsets.UTF_8, rules("http.response.body", "(?<redact>(x|y)+)z")), body);

            // Then
            var log = onlyLog();
            assertThat(log.body()).isEmpty();
            assertThat(log.attribute(REASON)).isEqualTo("redaction_failed");
            awaitIdle();
        }

        @Test
        void should_not_send_a_body_a_rule_takes_too_long_on() {
            // Given: the back reference keeps the JDK from remembering the paths it already tried
            collector.answerAll(200);
            var body = cut.newBody();
            body.add(Buffer.buffer("a".repeat(60) + "!"));

            // When
            cut.send(log("body-1", null, StandardCharsets.UTF_8, rules("http.response.body", "^(?<redact>(a+)+)b\\2$")), body);

            // Then
            var log = onlyLog();
            assertThat(log.body()).isEmpty();
            assertThat(log.attribute(REASON)).isEqualTo("redaction_timeout");
            awaitIdle();
        }
    }

    @Nested
    class Messages {

        @Test
        void should_send_at_most_two_messages_at_once_within_their_share() {
            // Given: the first body leaves alone, the others wait for a free message
            for (int i = 0; i < 12; i++) {
                send("body-" + i, "a".repeat(2 * KB));
            }

            // When
            await().until(() -> collector.messages().size() == 2);

            // Then
            await()
                .during(Duration.ofMillis(200))
                .until(() -> collector.messages().size() == 2);
            assertThat(collector.messages()).allSatisfy(message -> assertThat(message.size()).isLessThanOrEqualTo((int) LIMIT / 4));
            collector.answerAll(200);
            awaitIdle();
            assertThat(collector.logs()).hasSize(12);
        }

        @Test
        void should_group_the_small_bodies() {
            // When
            for (int i = 0; i < 12; i++) {
                send("body-" + i, "small");
            }
            await().until(() -> collector.messages().size() == 2);
            collector.answerAll(200);

            // Then
            awaitIdle();
            assertThat(collector.logs()).hasSize(12);
            assertThat(collector.messages()).hasSizeLessThan(12);
        }
    }

    @Nested
    class OutOfMemory {

        @Test
        void should_go_on_after_exports_that_fail_with_an_error() {
            // Given: as many errors as messages sent at once
            collector.answerAll(200);
            var errors = new AtomicInteger(2);
            var exporter = openTelemetryFactory.createLogRecordExporter();
            var budget = new LiveSessionBodyBudget(LIMIT);
            var sender = new LiveSessionBodySender(
                new LogRecordExporter() {
                    @Override
                    public CompletableResultCode export(final Collection<LogRecordData> logs) {
                        if (errors.getAndDecrement() > 0) {
                            throw new OutOfMemoryError("made up");
                        }
                        return exporter.export(logs);
                    }

                    @Override
                    public CompletableResultCode flush() {
                        return exporter.flush();
                    }

                    @Override
                    public CompletableResultCode shutdown() {
                        return exporter.shutdown();
                    }
                },
                budget,
                MAX_SIZE
            );
            long idle = budget.reserved();
            try {
                // When
                for (int i = 1; i <= 2; i++) {
                    var body = sender.newBody();
                    body.add(Buffer.buffer("a".repeat(15 * KB)));
                    sender.send(log("failed-" + i), body);
                }
                await().until(() -> errors.get() == 0 && budget.reserved() == idle);
                var body = sender.newBody();
                body.add(Buffer.buffer("a".repeat(15 * KB)));
                sender.send(log("sent"), body);

                // Then
                assertThat(onlyLog().body()).isEqualTo("a".repeat(15 * KB));
                await().until(() -> budget.reserved() == idle);
            } finally {
                sender.stop();
            }
        }

        @Test
        void should_give_the_bytes_back_when_the_redaction_fails_with_an_error() {
            // Given
            collector.answerAll(200);
            var origin = new LiveSessionBodyLog.Origin(
                Resource.empty(),
                (name, value) -> {
                    throw new OutOfMemoryError("made up");
                },
                "api-1",
                "env-1"
            );
            var body = cut.newBody();
            body.add(Buffer.buffer("a".repeat(10 * KB)));

            // When
            cut.send(
                new LiveSessionBodyLog(origin, "body-1", LiveSessionBodyLog.Side.RESPONSE, TRACE_ID, SPAN_ID, StandardCharsets.UTF_8, null),
                body
            );
            send("body-2", "sent");

            // Then
            assertThat(onlyLog().body()).isEqualTo("sent");
            awaitIdle();
        }
    }

    @Nested
    class Stop {

        @Test
        void should_drop_what_waits_and_give_its_bytes_back() {
            // Given
            for (int i = 0; i < 6; i++) {
                send("body-" + i, "a".repeat(5 * KB));
            }
            await().until(() -> !collector.messages().isEmpty());

            // When
            cut.stop();

            // Then
            awaitIdle();
            assertThat(collector.logs()).hasSizeLessThan(6);
        }

        @Test
        void should_give_the_bytes_of_a_body_sent_after_it_back() {
            // Given
            cut.stop();

            // When
            send("body-1", "late");

            // Then
            awaitIdle();
            assertThat(collector.messages()).isEmpty();
        }
    }

    private void send(final String id, final String content) {
        var body = cut.newBody();
        body.add(Buffer.buffer(content));
        cut.send(log(id), body);
    }

    private LiveSessionBodyLog log(final String id) {
        return log(id, null, StandardCharsets.UTF_8, RedactionConfig.EMPTY);
    }

    private LiveSessionBodyLog log(final String id, final Long declaredSize, final Charset charset, final RedactionConfig rules) {
        return log(id, LiveSessionBodyLog.Side.RESPONSE, declaredSize, charset, rules);
    }

    private LiveSessionBodyLog log(final String id, final LiveSessionBodyLog.Side side, final RedactionConfig rules) {
        return log(id, side, null, StandardCharsets.UTF_8, rules);
    }

    private LiveSessionBodyLog log(
        final String id,
        final LiveSessionBodyLog.Side side,
        final Long declaredSize,
        final Charset charset,
        final RedactionConfig rules
    ) {
        var resource = openTelemetryFactory.createResource(
            "instance",
            "gateway",
            "gravitee",
            "1",
            Map.of("gravitee.live_session.id", "session-1"),
            rules
        );
        var origin = new LiveSessionBodyLog.Origin(resource, openTelemetryFactory.createRedactor(rules), "api-1", "env-1");
        return new LiveSessionBodyLog(origin, id, side, TRACE_ID, SPAN_ID, charset, declaredSize);
    }

    private static RedactionConfig rules(final String name, final String valuePattern) {
        return new RedactionConfig(List.of(new RedactionRule(name, MaskingStrategy.DEFAULT, valuePattern)));
    }

    private OtlpLogCollector.Log onlyLog() {
        await().untilAsserted(() -> assertThat(collector.logs()).hasSize(1));
        return collector.logs().get(0);
    }

    private OtlpLogCollector.Log logOf(final String id) {
        return collector
            .logs()
            .stream()
            .filter(log -> id.equals(log.attribute(ID)))
            .findFirst()
            .orElseThrow();
    }

    private void awaitIdle() {
        await().untilAsserted(() -> assertThat(budget.reserved()).isEqualTo(IDLE));
    }
}
