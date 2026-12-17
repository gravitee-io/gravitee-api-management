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
package io.gravitee.gateway.reactive.handlers.api.v4;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import io.gravitee.gateway.reactive.core.tracing.LiveSessionBodySender;
import io.gravitee.node.opentelemetry.OpenTelemetryFactory;
import io.gravitee.node.opentelemetry.configuration.OpenTelemetryConfiguration;
import io.gravitee.node.opentelemetry.exporter.LogRecordExporterFactory;
import io.gravitee.node.opentelemetry.exporter.SpanExporterFactory;
import io.vertx.core.Vertx;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LiveSessionBodySenderFactoryTest {

    private static final String LOGS_ENDPOINT = "http://localhost:4318/v1/logs";

    private final Vertx vertx = Vertx.vertx();

    @AfterEach
    void tearDown() {
        vertx.close().toCompletionStage().toCompletableFuture().join();
    }

    @Test
    void should_create_a_sender_when_the_traces_are_on_and_the_logs_endpoint_is_set() {
        // When
        var sender = create(true, LOGS_ENDPOINT);

        // Then
        assertThat(sender).isNotNull();
        sender.stop();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = { "", " ", "not an url", "localhost:4318" })
    void should_create_no_sender_without_a_usable_logs_endpoint(final String logsEndpoint) {
        assertThat(create(true, logsEndpoint)).isNull();
    }

    @Test
    void should_create_no_sender_when_the_traces_are_off() {
        assertThat(create(false, LOGS_ENDPOINT)).isNull();
    }

    @ParameterizedTest
    @CsvSource({ "512KB, 524288", "2, 2097152", "0, 0" })
    void should_read_the_max_size_of_the_payload_logging(final String maxSize, final int expectedBytes) {
        assertThat(LiveSessionBodySenderFactory.bodyMaxSize(maxSize)).isEqualTo(expectedBytes);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = { "-1", "not-a-size", "3000MB", "4GB" })
    void should_fall_back_to_1_mb_when_the_max_size_is_absent_unlimited_or_unusable(final String maxSize) {
        assertThat(LiveSessionBodySenderFactory.bodyMaxSize(maxSize)).isEqualTo(1_048_576);
    }

    private LiveSessionBodySender create(final boolean tracesEnabled, final String logsEndpoint) {
        var environment = new MockEnvironment();
        // As gravitee-node does when the property is absent
        String effectiveEndpoint = "http://localhost:3100/otlp/v1/logs";
        if (logsEndpoint != null) {
            environment.setProperty(LiveSessionBodySenderFactory.LOGS_ENDPOINT_PROPERTY, logsEndpoint);
            effectiveEndpoint = logsEndpoint;
        }
        var configuration = OpenTelemetryConfiguration.builder()
            .environment(environment)
            .tracesEnabled(tracesEnabled)
            .logsEndpoint(effectiveEndpoint)
            .compression("none")
            .build();
        var factory = new OpenTelemetryFactory(
            configuration,
            mock(SpanExporterFactory.class),
            new LogRecordExporterFactory(configuration, vertx)
        );
        return LiveSessionBodySenderFactory.create(environment, configuration, factory);
    }
}
