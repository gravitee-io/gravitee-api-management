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

import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.DEPLOYMENT_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.ENVIRONMENT_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.NOW;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.TEN_MINUTES;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.USER_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.aCommand;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.aCommandFiltering;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.aCommandNamed;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.aLiveSession;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import io.gravitee.common.utils.TimeProvider;
import io.gravitee.gamma.rest.core.live_session.exception.LiveSessionNameTooLongException;
import io.gravitee.gamma.rest.core.live_session.exception.LiveSessionNameWithControlCharactersException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LiveSessionTest {

    private static LiveSession start(NewLiveSessionCommand command, Instant now) {
        return LiveSession.start(command, ENVIRONMENT_ID, USER_ID, now, DEPLOYMENT_ID);
    }

    @Nested
    class Start {

        @Test
        void should_start_a_session_from_the_command() {
            // Given
            var command = aCommand();

            // When
            var session = start(command, NOW);

            // Then
            assertThat(session).isEqualTo(
                new LiveSession(
                    command.id(),
                    ENVIRONMENT_ID,
                    command.apiId(),
                    "Slow checkout",
                    USER_ID,
                    NOW,
                    TEN_MINUTES,
                    true,
                    DEPLOYMENT_ID,
                    new LiveSession.Filters(Set.of(), Set.of(), Set.of()),
                    null,
                    null
                )
            );
        }

        @ParameterizedTest
        @NullSource
        @ValueSource(strings = { "", "   ", "\n\t\r\n", "\u00a0\u2003", "\u200b", "\ufeff" })
        void should_name_a_session_from_its_start_when_no_name_is_left(String name) {
            // Given
            var command = aCommandNamed(name);

            // When
            var session = start(command, NOW);

            // Then
            assertThat(session.name()).isEqualTo("Session 2026-11-30 10:15 UTC");
        }

        @Test
        void should_start_a_session_with_the_filters_of_the_command_sorted_and_each_value_once() {
            // Given
            var command = aCommandFiltering(
                List.of("POST", "GET", "POST"),
                List.of("/pets", "/orders", "/admin", "/pets"),
                List.of(502, 500, 502)
            );

            // When
            var filters = start(command, NOW).filters();

            // Then
            assertSoftly(softly -> {
                softly.assertThat(filters.methods()).containsExactly("GET", "POST");
                softly.assertThat(filters.paths()).containsExactly("/admin", "/orders", "/pets");
                softly.assertThat(filters.statuses()).containsExactly(500, 502);
            });
        }

        @Test
        void should_keep_a_path_as_written() {
            // Given
            var command = aCommandFiltering(List.of(), List.of(" /Pets/ ", "/pets?id=1"), List.of());

            // When
            var filters = start(command, NOW).filters();

            // Then
            assertThat(filters.paths()).containsExactly(" /Pets/ ", "/pets?id=1");
        }

        static Stream<Arguments> commandsWithoutAFilter() {
            return Stream.of(
                Arguments.of("no filters", aCommand()),
                Arguments.of("filters without a list", aCommandFiltering(null, null, null)),
                Arguments.of("filters with empty lists", aCommandFiltering(List.of(), List.of(), List.of()))
            );
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("commandsWithoutAFilter")
        void should_start_a_session_that_filters_nothing(String caseName, NewLiveSessionCommand command) {
            // When
            var session = start(command, NOW);

            // Then
            assertThat(session.filters()).isEqualTo(LiveSession.Filters.none());
        }

        @Test
        void should_keep_the_given_name_once_cleaned() {
            // Given
            var command = aCommandNamed("  Slow\n checkout ");

            // When
            var session = start(command, NOW);

            // Then
            assertThat(session.name()).isEqualTo("Slow checkout");
        }
    }

    @Nested
    class Name {

        static Stream<Arguments> namesToClean() {
            return Stream.of(
                Arguments.of("nothing to clean", "Slow checkout"),
                Arguments.of("spaces around", "  Slow checkout  "),
                Arguments.of("several spaces", "Slow   checkout"),
                Arguments.of("a tab", "Slow\tcheckout"),
                Arguments.of("a line feed", "Slow\ncheckout"),
                Arguments.of("a carriage return and a line feed", "Slow\r\ncheckout"),
                Arguments.of("line feeds and spaces", "Slow \n\n checkout\n"),
                Arguments.of("a no-break space", "Slow\u00a0checkout"),
                Arguments.of("a line separator", "Slow\u2028checkout")
            );
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("namesToClean")
        void should_trim_and_turn_whitespace_into_one_space(String caseName, String name) {
            // When
            var normalized = LiveSession.normalizeName(name);

            // Then
            assertThat(normalized).isEqualTo("Slow checkout");
        }

        @ParameterizedTest
        @NullSource
        @ValueSource(strings = { "", " ", "\n" })
        void should_keep_nothing_of_a_blank_name(String name) {
            // When
            var normalized = LiveSession.normalizeName(name);

            // Then
            assertThat(normalized).isEmpty();
        }

        @Test
        void should_accept_256_characters() {
            // Given
            var name = "a".repeat(256);

            // When
            var normalized = LiveSession.normalizeName(name);

            // Then
            assertThat(normalized).isEqualTo(name);
        }

        @Test
        void should_refuse_257_characters_rather_than_cut_them() {
            // Given
            var name = "a".repeat(257);

            // When
            var refusal = catchThrowable(() -> LiveSession.normalizeName(name));

            // Then
            assertThat(refusal).isInstanceOf(LiveSessionNameTooLongException.class).hasMessageContaining("256");
        }

        @Test
        void should_count_the_characters_left_by_the_rule() {
            // Given
            var name = "  " + "a".repeat(127) + "  \n" + "b".repeat(128) + " ";

            // When
            var normalized = LiveSession.normalizeName(name);

            // Then
            assertThat(normalized).hasSize(256);
        }

        @Test
        void should_refuse_more_than_1024_characters_before_cleaning_them() {
            // Given
            var blank = " ".repeat(1025);

            // When
            var refusal = catchThrowable(() -> LiveSession.normalizeName(blank));

            // Then
            assertThat(refusal).isInstanceOf(LiveSessionNameTooLongException.class).hasMessageContaining("256");
        }

        @Test
        void should_accept_1024_characters_that_the_rule_brings_to_256() {
            // Given
            var name = " " + "a".repeat(128) + " ".repeat(768) + "b".repeat(127);

            // When
            var normalized = LiveSession.normalizeName(name);

            // Then
            assertThat(normalized).isEqualTo("a".repeat(128) + " " + "b".repeat(127));
        }

        static Stream<Arguments> namesWithAControlCharacter() {
            return Stream.of(
                Arguments.of("a null character", "Slow\u0000checkout"),
                Arguments.of("a start of heading", "Slow\u0001checkout"),
                Arguments.of("a delete character", "Slow\u007fcheckout")
            );
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("namesWithAControlCharacter")
        void should_refuse_a_control_character(String caseName, String name) {
            // When
            var refusal = catchThrowable(() -> LiveSession.normalizeName(name));

            // Then
            assertThat(refusal)
                .isInstanceOf(LiveSessionNameWithControlCharactersException.class)
                .hasMessage("The name of a live session must not contain control characters.");
        }

        static Stream<Arguments> namesWithHalfASurrogatePair() {
            return Stream.of(
                Arguments.of("a high surrogate alone", "a\ud800b"),
                Arguments.of("a low surrogate alone", "a\udc00b"),
                Arguments.of("a pair in the wrong order", "a\uDC1E\uD83Db")
            );
        }

        /** The stores would keep another character in its place: the SQL ones a question mark, MongoDB U+FFFD. */
        @ParameterizedTest(name = "{0}")
        @MethodSource("namesWithHalfASurrogatePair")
        void should_refuse_half_a_surrogate_pair_as_a_control_character(String caseName, String name) {
            // When
            var refusal = catchThrowable(() -> LiveSession.normalizeName(name));

            // Then
            assertThat(refusal)
                .isInstanceOf(LiveSessionNameWithControlCharactersException.class)
                .hasMessage("The name of a live session must not contain control characters.");
        }

        static Stream<Arguments> invisibleNames() {
            return Stream.of(
                Arguments.of("a zero-width space alone", "\u200b"),
                Arguments.of("a byte order mark alone", "\ufeff"),
                Arguments.of("invisible characters and spaces", " \u200b \ufeff ")
            );
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("invisibleNames")
        void should_keep_nothing_of_a_name_made_of_invisible_characters(String caseName, String name) {
            // When
            var normalized = LiveSession.normalizeName(name);

            // Then
            assertThat(normalized).isEmpty();
        }

        @Test
        void should_keep_the_joiners_of_an_emoji() {
            // Given
            var family = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67";

            // When
            var normalized = LiveSession.normalizeName(family);

            // Then
            assertThat(normalized).isEqualTo(family);
        }
    }

    @Nested
    class Window {

        private static final Instant END = NOW.plusMillis(TEN_MINUTES);

        @Test
        void should_expire_after_its_duration() {
            // Given
            var session = aLiveSession().build();

            // When
            var expiresAt = session.expiresAt();

            // Then
            assertThat(expiresAt).isEqualTo(END);
        }

        @Test
        void should_run_until_the_last_millisecond_of_its_duration() {
            // Given
            var session = aLiveSession().build();

            // When
            var running = session.isRunningAt(END.minusMillis(1));

            // Then
            assertThat(running).isTrue();
        }

        @Test
        void should_no_longer_run_at_the_end_of_its_duration() {
            // Given
            var session = aLiveSession().build();

            // When
            var running = session.isRunningAt(END);

            // Then
            assertThat(running).isFalse();
        }

        @Test
        void should_no_longer_run_once_stopped() {
            // Given
            var session = aLiveSession().stoppedAt(NOW.plusMillis(1)).stoppedBy(USER_ID).build();

            // When
            var running = session.isRunningAt(NOW.plusMillis(1));

            // Then
            assertThat(running).isFalse();
        }
    }

    @Nested
    class Status {

        private static final Instant END = NOW.plusMillis(TEN_MINUTES);

        @Test
        void should_be_stopped_once_stopped_before_the_end_of_its_duration() {
            // Given
            var session = aLiveSession().stoppedAt(NOW.plusMillis(1)).stoppedBy(USER_ID).build();

            // When
            var status = session.statusAt(NOW.plusMillis(1));

            // Then
            assertThat(status).isEqualTo(LiveSessionStatus.STOPPED);
        }

        @Test
        void should_stay_stopped_after_the_end_of_its_duration() {
            // Given
            var session = aLiveSession().stoppedAt(NOW.plusMillis(1)).stoppedBy(USER_ID).build();

            // When
            var status = session.statusAt(END.plusMillis(1));

            // Then
            assertThat(status).isEqualTo(LiveSessionStatus.STOPPED);
        }

        @Test
        void should_run_from_its_start() {
            // Given
            var session = aLiveSession().build();

            // When
            var status = session.statusAt(NOW);

            // Then
            assertThat(status).isEqualTo(LiveSessionStatus.RUNNING);
        }

        @Test
        void should_run_until_the_last_millisecond_of_its_duration() {
            // Given
            var session = aLiveSession().build();

            // When
            var status = session.statusAt(END.minusMillis(1));

            // Then
            assertThat(status).isEqualTo(LiveSessionStatus.RUNNING);
        }

        @Test
        void should_be_expired_at_the_exact_end_of_its_duration() {
            // Given
            var session = aLiveSession().build();

            // When
            var status = session.statusAt(END);

            // Then
            assertThat(status).isEqualTo(LiveSessionStatus.EXPIRED);
        }

        @Test
        void should_be_expired_after_the_end_of_its_duration() {
            // Given
            var session = aLiveSession().build();

            // When
            var status = session.statusAt(END.plusMillis(1));

            // Then
            assertThat(status).isEqualTo(LiveSessionStatus.EXPIRED);
        }
    }

    @Nested
    class FiltersOfASession {

        @Test
        void should_never_be_null() {
            // When
            var session = aLiveSession().filters(null).build();

            // Then
            assertThat(session.filters()).isEqualTo(LiveSession.Filters.none());
        }

        @Test
        void should_hold_three_sets_whatever_is_given() {
            // When
            var filters = new LiveSession.Filters(null, null, null);

            // Then
            assertThat(filters).isEqualTo(new LiveSession.Filters(Set.of(), Set.of(), Set.of()));
        }

        /** The order of a {@code Set.of} changes from one run of the JVM to the next: every reader gets this one instead. */
        @Test
        void should_hold_each_set_in_the_natural_order_of_its_values() {
            // When
            var filters = new LiveSession.Filters(
                new LinkedHashSet<>(List.of("PUT", "DELETE", "GET")),
                new LinkedHashSet<>(List.of("/pets", "/orders", "/admin", "/Pets")),
                new LinkedHashSet<>(List.of(503, 404, 500))
            );

            // Then
            assertSoftly(softly -> {
                softly.assertThat(filters.methods()).containsExactly("DELETE", "GET", "PUT");
                softly.assertThat(filters.paths()).containsExactly("/Pets", "/admin", "/orders", "/pets");
                softly.assertThat(filters.statuses()).containsExactly(404, 500, 503);
            });
        }

        @Test
        void should_not_let_a_set_be_changed() {
            // Given
            var methods = new HashSet<>(Set.of("GET"));
            var filters = new LiveSession.Filters(methods, Set.of("/pets"), Set.of(500));

            // When
            methods.add("POST");
            var refusal = catchThrowable(() -> filters.paths().add("/orders"));

            // Then
            assertSoftly(softly -> {
                softly.assertThat(filters.methods()).as("copied").containsExactly("GET");
                softly.assertThat(refusal).as("unmodifiable").isInstanceOf(UnsupportedOperationException.class);
            });
        }
    }

    @Nested
    class Now {

        @AfterEach
        void restoreTheClock() {
            TimeProvider.overrideClock(Clock.systemDefaultZone());
        }

        @Test
        void should_cut_the_current_instant_to_the_millisecond_the_stores_keep() {
            // Given
            TimeProvider.overrideClock(Clock.fixed(NOW.plusNanos(999_999), ZoneOffset.UTC));

            // When
            var now = LiveSession.now();

            // Then
            assertThat(now).isEqualTo(NOW);
        }
    }
}
