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
package io.gravitee.rest.api.model.settings;

import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.rest.api.model.parameters.Key;
import java.util.OptionalLong;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LiveSessionsTest {

    @Test
    void should_default_to_the_default_of_the_setting() {
        // When
        var defaultMaxDuration = LiveSessions.DEFAULT_MAX_DURATION;

        // Then
        assertThat(defaultMaxDuration).isEqualTo(3_600_000L).isEqualTo(Long.parseLong(Key.LIVE_SESSIONS_MAX_DURATION.defaultValue()));
    }

    @ParameterizedTest
    @CsvSource({ "1800000", "28800000", "1", "' 1800000 '" })
    void should_use_a_whole_number_of_milliseconds_above_zero(String configured) {
        // When
        var maxDuration = LiveSessions.usableMaxDuration(configured);

        // Then
        assertThat(maxDuration).hasValue(Long.parseLong(configured.trim()));
    }

    static Stream<Arguments> valuesThatCannotBeUsed() {
        return Stream.of(
            Arguments.of("no value", null),
            Arguments.of("an empty value", ""),
            Arguments.of("a blank value", "   "),
            Arguments.of("a text", "toto"),
            Arguments.of("an ISO 8601 duration", "PT1H"),
            Arguments.of("a scientific notation", "3.6e+06"),
            Arguments.of("zero", "0"),
            Arguments.of("a negative number", "-1"),
            Arguments.of("more than the largest long", "9223372036854775808")
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("valuesThatCannotBeUsed")
    void should_not_use_a_value_that_is_not_a_whole_number_of_milliseconds_above_zero(String caseName, String configured) {
        // When
        OptionalLong maxDuration = LiveSessions.usableMaxDuration(configured);

        // Then
        assertThat(maxDuration).isEmpty();
    }
}
