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
package io.gravitee.repository.elasticsearch.utils;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class OtelTimestampUtilsTest {

    /** The second of every timestamp below, written by the exporter as epoch milliseconds 1778515640168. */
    private static final long EPOCH_SECOND = 1778515640L;

    @ParameterizedTest
    @CsvSource({ "1778515640168.675208, 168675208", "1778515640168.95125, 168095125", "1778515640168.67, 168000067" })
    void should_read_the_digits_after_the_millisecond_as_nanoseconds(String timestamp, long nanoOfSecond) {
        // When
        Optional<Instant> instant = OtelTimestampUtils.parseInstant(timestamp);

        // Then
        assertThat(instant).contains(Instant.ofEpochSecond(EPOCH_SECOND, nanoOfSecond));
    }

    @Test
    void should_read_epoch_milliseconds_without_nanoseconds() {
        // When
        Optional<Instant> instant = OtelTimestampUtils.parseInstant("1778515640168");

        // Then
        assertThat(instant).contains(Instant.ofEpochSecond(EPOCH_SECOND, 168_000_000L));
    }

    @ParameterizedTest
    @ValueSource(strings = { "1778515640168.1000000", "1778515640168.-5" })
    void should_read_nothing_when_the_nanoseconds_are_not_below_a_millisecond(String timestamp) {
        // When
        Optional<Instant> instant = OtelTimestampUtils.parseInstant(timestamp);

        // Then
        assertThat(instant).isEmpty();
    }

    @Test
    void should_read_an_iso_8601_instant() {
        // When
        Optional<Instant> instant = OtelTimestampUtils.parseInstant("2026-05-11T16:07:20.168095125Z");

        // Then
        assertThat(instant).contains(Instant.ofEpochSecond(EPOCH_SECOND, 168_095_125L));
    }

    @Test
    void should_read_nothing_when_the_text_is_neither_an_iso_8601_instant_nor_a_number() {
        // When
        Optional<Instant> instant = OtelTimestampUtils.parseInstant("not-a-timestamp");

        // Then
        assertThat(instant).isEmpty();
    }
}
