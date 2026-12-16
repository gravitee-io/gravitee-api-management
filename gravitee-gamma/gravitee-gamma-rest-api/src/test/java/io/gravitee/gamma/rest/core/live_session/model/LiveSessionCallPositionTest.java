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
package io.gravitee.gamma.rest.core.live_session.model;

import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.aCall;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import io.gravitee.gamma.rest.core.live_session.exception.InvalidLiveSessionCallPositionException;
import java.time.Instant;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LiveSessionCallPositionTest {

    @Test
    void should_write_the_start_time_of_the_call_then_its_id() {
        // Given
        var call = aCall(1).id("f57242c2a1da3ae1").startedAt(Instant.parse("2026-12-10T10:02:03.417Z")).build();

        // When
        var position = LiveSessionCallPosition.of(call);

        // Then
        assertThat(position).hasToString("2026-12-10T10:02:03.417Z_f57242c2a1da3ae1");
    }

    /** As the JSON of a row writes it, which the resource tests check. */
    @Test
    void should_write_a_start_time_on_a_whole_second_without_decimals() {
        // Given
        var call = aCall(1).id("f57242c2a1da3ae1").startedAt(Instant.parse("2026-12-10T10:02:03.000Z")).build();

        // When
        var position = LiveSessionCallPosition.of(call);

        // Then
        assertThat(position).hasToString("2026-12-10T10:02:03Z_f57242c2a1da3ae1");
    }

    @ParameterizedTest
    @ValueSource(strings = { "2026-12-10T10:02:03.417Z", "2026-12-10T10:02:03.400Z", "2026-12-10T10:02:03Z" })
    void should_read_back_the_position_it_writes(String startedAt) {
        // Given
        var call = aCall(1).id("f57242c2a1da3ae1").startedAt(Instant.parse(startedAt)).build();
        var written = LiveSessionCallPosition.of(call).toString();

        // When
        var read = LiveSessionCallPosition.parse("from", written);

        // Then
        assertSoftly(softly -> {
            softly.assertThat(read).isEqualTo(LiveSessionCallPosition.of(call));
            softly.assertThat(read.names(call)).as("names the call").isTrue();
        });
    }

    @Test
    void should_read_a_start_time_written_with_fewer_decimals() {
        // When
        var read = LiveSessionCallPosition.parse("from", "2026-12-10T10:02:03.4Z_f57242c2a1da3ae1");

        // Then
        assertThat(read).isEqualTo(new LiveSessionCallPosition(Instant.parse("2026-12-10T10:02:03.400Z"), "f57242c2a1da3ae1"));
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "",
            "2026-12-10T10:02:03.417Z",
            "f57242c2a1da3ae1",
            "2026-12-10T10:02:03.417Z-f57242c2a1da3ae1",
            "2026-12-10T10:02:03.417Z_F57242C2A1DA3AE1",
            "2026-12-10T10:02:03.417Z_f57242c2a1da3ae",
            "2026-12-10T10:02:03.417Z_f57242c2a1da3ae12",
            "2026-12-10T10:02:03.417Z_g57242c2a1da3ae1",
            "2026-12-10T10:02:03.417_f57242c2a1da3ae1",
            "yesterday_f57242c2a1da3ae1",
            "2026-12-10T10:02:03.417Z_f57242c2a1da3ae1_f57242c2a1da3ae1",
        }
    )
    void should_refuse_a_value_that_is_not_a_position(String value) {
        // When
        var failure = catchThrowable(() -> LiveSessionCallPosition.parse("from", value));

        // Then
        assertThat(failure)
            .isInstanceOf(InvalidLiveSessionCallPositionException.class)
            .hasMessage("'from' is not the position of a call: <startedAt>_<id>, such as 2026-12-10T10:02:03.417Z_f57242c2a1da3ae1.");
    }

    /** A {@code date_nanos} mapping keeps start times finer than the millisecond. */
    @ParameterizedTest
    @ValueSource(strings = { "2026-12-10T10:02:03.417123Z", "2026-12-10T10:02:03.417123456Z" })
    void should_read_and_write_back_a_start_time_finer_than_the_millisecond(String startedAt) {
        // Given
        var value = startedAt + "_f57242c2a1da3ae1";

        // When
        var read = LiveSessionCallPosition.parse("before", value);

        // Then
        assertSoftly(softly -> {
            softly.assertThat(read.startedAt()).isEqualTo(Instant.parse(startedAt));
            softly.assertThat(read).hasToString(value);
        });
    }

    @Test
    void should_name_only_the_call_of_its_start_time_and_its_id() {
        // Given
        var call = aCall(1).id("f57242c2a1da3ae1").startedAt(Instant.parse("2026-12-10T10:02:03.417Z")).build();
        var position = LiveSessionCallPosition.parse("from", "2026-12-10T10:02:03.417Z_f57242c2a1da3ae1");

        // Then
        assertSoftly(softly -> {
            softly.assertThat(position.names(call)).isTrue();
            softly
                .assertThat(position.names(call.toBuilder().startedAt(call.startedAt().plusMillis(1)).build()))
                .as("other time")
                .isFalse();
            softly.assertThat(position.names(call.toBuilder().id("f57242c2a1da3ae2").build())).as("other id").isFalse();
        });
    }
}
