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
package io.gravitee.gamma.rest.infra.adapter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;

/** The repository types as {@code gravitee.yml} and the environment variables name them. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class OtelStoragePortAdapterTest {

    private final MockEnvironment configuration = new MockEnvironment();
    private final OtelStoragePortAdapter adapter = new OtelStoragePortAdapter(configuration);

    @Test
    void should_read_nothing_when_both_types_are_none() {
        // Given
        configuration.setProperty("repositories.otel-traces.type", "none");
        configuration.setProperty("repositories.otel-logs.type", "none");

        // When
        var traceStorage = adapter.traceStorage();
        var logStorage = adapter.logStorage();

        // Then
        assertSoftly(softly -> {
            softly.assertThat(traceStorage).as("traces").isFalse();
            softly.assertThat(logStorage).as("logs").isFalse();
        });
    }

    @Test
    void should_read_both_when_both_types_are_elasticsearch() {
        // Given
        configuration.setProperty("repositories.otel-traces.type", "elasticsearch");
        configuration.setProperty("repositories.otel-logs.type", "elasticsearch");

        // When
        var traceStorage = adapter.traceStorage();
        var logStorage = adapter.logStorage();

        // Then
        assertSoftly(softly -> {
            softly.assertThat(traceStorage).as("traces").isTrue();
            softly.assertThat(logStorage).as("logs").isTrue();
        });
    }

    @Test
    void should_read_the_traces_only_when_only_their_type_is_elasticsearch() {
        // Given
        configuration.setProperty("repositories.otel-traces.type", "elasticsearch");
        configuration.setProperty("repositories.otel-logs.type", "none");

        // When
        var traceStorage = adapter.traceStorage();
        var logStorage = adapter.logStorage();

        // Then
        assertSoftly(softly -> {
            softly.assertThat(traceStorage).as("traces").isTrue();
            softly.assertThat(logStorage).as("logs").isFalse();
        });
    }

    @Test
    void should_read_the_logs_only_when_only_their_type_is_elasticsearch() {
        // Given
        configuration.setProperty("repositories.otel-traces.type", "none");
        configuration.setProperty("repositories.otel-logs.type", "elasticsearch");

        // When
        var traceStorage = adapter.traceStorage();
        var logStorage = adapter.logStorage();

        // Then
        assertSoftly(softly -> {
            softly.assertThat(traceStorage).as("traces").isFalse();
            softly.assertThat(logStorage).as("logs").isTrue();
        });
    }

    /** No type loads no repository, so reads would fail. */
    @Test
    void should_read_nothing_when_no_type_is_configured() {
        // When
        var traceStorage = adapter.traceStorage();
        var logStorage = adapter.logStorage();

        // Then
        assertSoftly(softly -> {
            softly.assertThat(traceStorage).as("traces").isFalse();
            softly.assertThat(logStorage).as("logs").isFalse();
        });
    }

    /** A {@code type:} with no value: the loader loads nothing for it, and does not look at the other key. */
    @ParameterizedTest
    @ValueSource(strings = { "otel-traces", "otel-logs" })
    void should_read_nothing_when_the_legacy_key_is_empty(String scope) {
        // Given
        configuration.setProperty(scope + ".type", "");
        configuration.setProperty("repositories." + scope + ".type", "elasticsearch");

        // When
        var storage = storageOf(scope);

        // Then
        assertThat(storage).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = { "otel-traces", "otel-logs" })
    void should_read_nothing_when_the_repositories_key_is_empty(String scope) {
        // Given
        configuration.setProperty("repositories." + scope + ".type", "");

        // When
        var storage = storageOf(scope);

        // Then
        assertThat(storage).isFalse();
    }

    /** As the repository loader: an environment variable such as {@code gravitee_oteltraces_type} sets the legacy key. */
    @ParameterizedTest
    @ValueSource(strings = { "otel-traces", "otel-logs" })
    void should_read_the_legacy_key_alone(String scope) {
        // Given
        configuration.setProperty(scope + ".type", "elasticsearch");

        // When
        var storage = storageOf(scope);

        // Then
        assertThat(storage).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = { "otel-traces", "otel-logs" })
    void should_prefer_the_legacy_key_that_turns_the_storage_off(String scope) {
        // Given
        configuration.setProperty(scope + ".type", "none");
        configuration.setProperty("repositories." + scope + ".type", "elasticsearch");

        // When
        var storage = storageOf(scope);

        // Then
        assertThat(storage).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = { "otel-traces", "otel-logs" })
    void should_prefer_the_legacy_key_that_turns_the_storage_on(String scope) {
        // Given
        configuration.setProperty(scope + ".type", "elasticsearch");
        configuration.setProperty("repositories." + scope + ".type", "none");

        // When
        var storage = storageOf(scope);

        // Then
        assertThat(storage).isTrue();
    }

    private boolean storageOf(String scope) {
        return "otel-traces".equals(scope) ? adapter.traceStorage() : adapter.logStorage();
    }
}
