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

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.gravitee.apim.infra.query_service.parameters.ParameterQueryServiceLegacyWrapper;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.parameters.KeyScope;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.impl.ParameterServiceImpl;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.slf4j.LoggerFactory;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Runs the real parameter service on a configuration: the in-memory one answers null for a missing key, where the real
 * one answers the default of the key.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LiveSessionSettingsPortAdapterTest {

    private static final String KEY = "liveSessions.maxDuration";
    private static final long DEFAULT = 3_600_000;

    private final MockEnvironment configuration = new MockEnvironment();
    private final Logger logger = (Logger) LoggerFactory.getLogger(LiveSessionSettingsPortAdapter.class);
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
    private LiveSessionSettingsPortAdapter adapter;

    @BeforeEach
    void setUp() {
        GraviteeContext.getCurrentParameters().clear();
        var parameters = new ParameterServiceImpl();
        ReflectionTestUtils.setField(parameters, "environment", configuration);
        adapter = new LiveSessionSettingsPortAdapter(new ParameterQueryServiceLegacyWrapper(parameters));
        logs.start();
        logger.addAppender(logs);
    }

    @AfterEach
    void tearDown() {
        logger.detachAppender(logs);
        GraviteeContext.getCurrentParameters().clear();
    }

    @Test
    void should_be_an_hour_when_the_key_is_missing() {
        // When
        var maxDuration = adapter.maxDuration();

        // Then
        assertSoftly(softly -> {
            softly.assertThat(maxDuration).isEqualTo(DEFAULT);
            softly.assertThat(logs.list).as("a missing key is not a mistake").isEmpty();
        });
    }

    @ParameterizedTest
    @CsvSource({ "1800000", "28800000", "1", "' 1800000 '" })
    void should_be_the_configured_value_whether_below_or_above_an_hour(String value) {
        // Given
        configuration.setProperty(KEY, value);

        // When
        var maxDuration = adapter.maxDuration();

        // Then
        assertSoftly(softly -> {
            softly.assertThat(maxDuration).isEqualTo(Long.parseLong(value.trim()));
            softly.assertThat(logs.list).isEmpty();
        });
    }

    static Stream<Arguments> valuesThatCannotBeUsed() {
        return Stream.of(
            Arguments.of("an empty value", ""),
            Arguments.of("a blank value", "   "),
            Arguments.of("a text", "an hour"),
            Arguments.of("an ISO 8601 duration", "PT1H"),
            Arguments.of("a scientific notation", "3.6e+06"),
            Arguments.of("zero", "0"),
            Arguments.of("a negative number", "-1"),
            Arguments.of("more than the largest long", "9223372036854775808")
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("valuesThatCannotBeUsed")
    void should_fall_back_to_an_hour_and_warn_once_about_a_value_it_cannot_use(String caseName, String value) {
        // Given
        configuration.setProperty(KEY, value);

        // When
        var maxDuration = adapter.maxDuration();

        // Then
        assertThat(maxDuration).isEqualTo(DEFAULT);
        assertThat(logs.list)
            .singleElement()
            .satisfies(log -> {
                assertThat(log.getLevel()).isEqualTo(Level.WARN);
                assertThat(log.getFormattedMessage()).contains(KEY, "[" + value + "]", "3600000");
            });
    }

    /** Only the installation decides: no value of an organization or an environment can be read. */
    @Test
    void should_only_be_read_from_the_configuration_of_the_installation() {
        // When
        var scopes = Key.LIVE_SESSIONS_MAX_DURATION.scopes();

        // Then
        assertThat(scopes).containsExactly(KeyScope.SYSTEM);
    }

    @Nested
    class MaxPaths {

        private static final String MAX_PATHS = "liveSessions.maxPaths";

        @Test
        void should_be_fifty_when_the_key_is_missing() {
            // When
            var maxPaths = adapter.maxPaths();

            // Then
            assertSoftly(softly -> {
                softly.assertThat(maxPaths).isEqualTo(50);
                softly.assertThat(logs.list).as("a missing key is not a mistake").isEmpty();
            });
        }

        @ParameterizedTest
        @CsvSource({ "1, 1", "10, 10", "1000, 1000", "' 100 ', 100", "2147483647, 2147483647" })
        void should_be_the_configured_value_whether_below_or_above_fifty(String value, int expected) {
            // Given
            configuration.setProperty(MAX_PATHS, value);

            // When
            var maxPaths = adapter.maxPaths();

            // Then
            assertSoftly(softly -> {
                softly.assertThat(maxPaths).isEqualTo(expected);
                softly.assertThat(logs.list).isEmpty();
            });
        }

        static Stream<Arguments> maxPathsThatCannotBeUsed() {
            return Stream.of(
                Arguments.of("an empty value", ""),
                Arguments.of("a blank value", "   "),
                Arguments.of("a text", "fifty"),
                Arguments.of("a decimal number", "50.5"),
                Arguments.of("a scientific notation", "1e+03"),
                Arguments.of("zero", "0"),
                Arguments.of("a negative number", "-1"),
                Arguments.of("more than the largest int", "2147483648")
            );
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("maxPathsThatCannotBeUsed")
        void should_fall_back_to_fifty_and_warn_once_about_a_value_it_cannot_use(String caseName, String value) {
            // Given
            configuration.setProperty(MAX_PATHS, value);

            // When
            var maxPaths = adapter.maxPaths();

            // Then
            assertThat(maxPaths).isEqualTo(50);
            assertThat(logs.list)
                .singleElement()
                .satisfies(log -> {
                    assertThat(log.getLevel()).isEqualTo(Level.WARN);
                    assertThat(log.getFormattedMessage()).contains(MAX_PATHS, "[" + value + "]", "50");
                });
        }

        @Test
        void should_only_be_read_from_the_configuration_of_the_installation() {
            // When
            var scopes = Key.LIVE_SESSIONS_MAX_PATHS.scopes();

            // Then
            assertThat(scopes).containsExactly(KeyScope.SYSTEM);
        }
    }
}
