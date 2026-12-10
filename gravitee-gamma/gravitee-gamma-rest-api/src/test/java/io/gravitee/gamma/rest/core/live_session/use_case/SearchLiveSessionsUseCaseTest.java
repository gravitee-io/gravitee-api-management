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
package io.gravitee.gamma.rest.core.live_session.use_case;

import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.API_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.ENVIRONMENT_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.NOW;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.SESSION_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.TEN_MINUTES;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.USER_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.aClockMovingAtEachReadFrom;
import static io.gravitee.gamma.rest.core.live_session.model.LiveSession.MAX_NAME_LENGTH;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import io.gravitee.apim.core.api.exception.ApiNotFoundException;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.gamma.rest.core.live_session.LiveSessionFixture;
import io.gravitee.gamma.rest.core.live_session.exception.InvalidLiveSessionPaginationException;
import io.gravitee.gamma.rest.core.live_session.exception.InvalidLiveSessionStatusException;
import io.gravitee.gamma.rest.core.live_session.exception.LiveSessionSearchTextTooLongException;
import io.gravitee.gamma.rest.core.live_session.model.LiveSessionStatus;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.function.UnaryOperator;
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
import org.junit.jupiter.params.provider.ValueSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class SearchLiveSessionsUseCaseTest {

    private static final String OTHER_USER_ID = "other-user-id";
    private static final String INVALID_STATUS = "A status of a live session must be one of RUNNING, STOPPED, EXPIRED.";

    private final LiveSessionFixture fixture = new LiveSessionFixture();

    @BeforeEach
    void searchAtNow() {
        givenNow(NOW);
    }

    @AfterEach
    void restoreTheClock() {
        TimeProvider.overrideClock(Clock.systemDefaultZone());
    }

    private static void givenNow(Instant now) {
        TimeProvider.overrideClock(Clock.fixed(now, ZoneOffset.UTC));
    }

    private SearchLiveSessionsUseCase.Output search(UnaryOperator<SearchLiveSessionsUseCase.Input.InputBuilder> customizer) {
        var defaults = SearchLiveSessionsUseCase.Input.builder().environmentId(ENVIRONMENT_ID).apiId(API_ID).page(1).perPage(10);
        return fixture.searchLiveSessions.execute(customizer.apply(defaults).build());
    }

    private SearchLiveSessionsUseCase.Output searchStatuses(String... statuses) {
        return search(input -> input.statuses(List.of(statuses)));
    }

    private static List<String> ids(SearchLiveSessionsUseCase.Output found) {
        return found
            .page()
            .getContent()
            .stream()
            .map(session -> session.session().id())
            .toList();
    }

    /** Started one after the other: the newest runs, the one before was stopped, the oldest expired. */
    private void givenOneSessionOfEachStatus() {
        fixture.givenASession(session -> session.id("expired").createdAt(NOW.minusMillis(3 * TEN_MINUTES)));
        fixture.givenASession(session ->
            session.id("stopped").createdAt(NOW.minusMillis(2 * TEN_MINUTES)).stoppedAt(NOW.minusMillis(TEN_MINUTES)).stoppedBy(USER_ID)
        );
        fixture.givenASession(session -> session.id("running").createdAt(NOW));
    }

    @Nested
    class Statuses {

        @ParameterizedTest
        @CsvSource({ "RUNNING, running", "STOPPED, stopped", "EXPIRED, expired" })
        void should_search_the_sessions_of_one_status(String status, String expectedId) {
            // Given
            fixture.givenADeployedApi();
            givenOneSessionOfEachStatus();

            // When
            var found = searchStatuses(status);

            // Then
            assertThat(ids(found)).containsExactly(expectedId);
        }

        @Test
        void should_search_every_session_but_the_running_one_with_the_stopped_and_expired_statuses() {
            // Given
            fixture.givenADeployedApi();
            givenOneSessionOfEachStatus();

            // When
            var found = searchStatuses("STOPPED", "EXPIRED");

            // Then
            assertThat(ids(found)).containsExactly("stopped", "expired");
            assertThat(found.page().getTotalElements()).isEqualTo(2);
        }

        @Test
        void should_search_no_running_session_when_the_only_one_is_stopped() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenASession(session -> session.stoppedAt(NOW).stoppedBy(USER_ID));

            // When
            var found = searchStatuses("RUNNING");

            // Then
            assertThat(found.page().getContent()).isEmpty();
            assertThat(found.page().getTotalElements()).isZero();
        }

        @ParameterizedTest(name = "{1} at {0} ms")
        @CsvSource({ "599999, RUNNING", "600000, EXPIRED" })
        void should_keep_a_session_by_its_status_at_the_instant_of_the_search(long sinceStart, LiveSessionStatus status) {
            // Given
            fixture.givenADeployedApi();
            fixture.givenASession(session -> session.createdAt(NOW));
            givenNow(NOW.plusMillis(sinceStart));

            // When
            var found = searchStatuses(status.name());

            // Then
            assertThat(ids(found)).containsExactly(SESSION_ID);
            assertThat(found.page().getContent().getFirst().session().statusAt(found.now())).isEqualTo(status);
        }

        /** The search reads the clock once: a second read would answer the session it kept as running as expired. */
        @Test
        void should_answer_a_session_kept_as_running_with_the_instant_it_was_kept_at() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenASession(session -> session.createdAt(NOW));
            TimeProvider.overrideClock(aClockMovingAtEachReadFrom(NOW.plusMillis(TEN_MINUTES - 1)));

            // When
            var found = searchStatuses("RUNNING");

            // Then
            assertThat(ids(found)).containsExactly(SESSION_ID);
            assertThat(found.page().getContent().getFirst().session().statusAt(found.now())).isEqualTo(LiveSessionStatus.RUNNING);
        }

        @Test
        void should_search_every_session_with_an_empty_list_of_statuses() {
            // Given
            fixture.givenADeployedApi();
            givenOneSessionOfEachStatus();

            // When
            var found = search(input -> input.statuses(List.of()));

            // Then
            assertThat(ids(found)).containsExactly("running", "stopped", "expired");
        }

        @Test
        void should_answer_the_instant_of_the_search_cut_to_the_millisecond() {
            // Given
            fixture.givenADeployedApi();
            givenNow(NOW.plusNanos(999_999));

            // When
            var found = search(input -> input);

            // Then
            assertThat(found.now()).isEqualTo(NOW);
        }

        static Stream<Arguments> invalidStatuses() {
            return Stream.of(
                Arguments.of("in lower case", List.of("running")),
                Arguments.of("a status of another rule", List.of("ENDED")),
                Arguments.of("an empty string", List.of("")),
                Arguments.of("a status with a space", List.of(" RUNNING")),
                Arguments.of("a null", Arrays.asList((String) null)),
                Arguments.of("a valid one then an invalid one", List.of("RUNNING", "ENDED"))
            );
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("invalidStatuses")
        void should_refuse_a_status_that_is_not_one_of_the_three(String caseName, List<String> statuses) {
            // Given
            fixture.givenADeployedApi();

            // When
            var failure = catchThrowable(() -> search(input -> input.statuses(statuses)));

            // Then
            assertThat(failure).isInstanceOf(InvalidLiveSessionStatusException.class).hasMessage(INVALID_STATUS);
        }
    }

    @Nested
    class Filters {

        @Test
        void should_search_the_sessions_whose_name_contains_the_text_ignoring_case() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenASession(session -> session.id("checkout").name("Slow checkout"));
            fixture.givenASession(session -> session.id("login").name("Login"));

            // When
            var found = search(input -> input.q("CHECK"));

            // Then
            assertThat(ids(found)).containsExactly("checkout");
        }

        @Test
        void should_search_the_text_as_typed_without_trimming_it() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenASession(session -> session.name("Slow checkout"));

            // When
            var found = search(input -> input.q("checkout "));

            // Then
            assertThat(found.page().getContent()).isEmpty();
        }

        @Test
        void should_search_a_text_as_long_as_the_longest_name() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenASession(session -> session.name("x".repeat(MAX_NAME_LENGTH)));

            // When
            var found = search(input -> input.q("x".repeat(MAX_NAME_LENGTH)));

            // Then
            assertThat(ids(found)).containsExactly(SESSION_ID);
        }

        @Test
        void should_search_the_sessions_created_by_one_user() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenASession(session -> session.id("mine").createdBy(USER_ID));
            fixture.givenASession(session -> session.id("theirs").createdBy(OTHER_USER_ID));

            // When
            var found = search(input -> input.createdBy(USER_ID));

            // Then
            assertThat(ids(found)).containsExactly("mine");
        }

        @Test
        void should_search_the_sessions_stopped_by_one_user() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenASession(session -> session.id("mine").stoppedAt(NOW).stoppedBy(USER_ID));
            fixture.givenASession(session -> session.id("theirs").stoppedAt(NOW).stoppedBy(OTHER_USER_ID));

            // When
            var found = search(input -> input.stoppedBy(USER_ID));

            // Then
            assertThat(ids(found)).containsExactly("mine");
        }

        @Test
        void should_search_the_sessions_that_match_every_filter() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenASession(session -> session.id("kept").createdAt(NOW.minusMillis(TEN_MINUTES)).name("Slow checkout"));
            fixture.givenASession(session -> session.id("other-name").createdAt(NOW.minusMillis(2 * TEN_MINUTES)).name("Login"));
            fixture.givenASession(session ->
                session.id("other-creator").createdAt(NOW.minusMillis(3 * TEN_MINUTES)).name("Slow checkout").createdBy(OTHER_USER_ID)
            );

            // When
            var found = search(input -> input.statuses(List.of("EXPIRED")).q("checkout").createdBy(USER_ID));

            // Then
            assertThat(ids(found)).containsExactly("kept");
        }

        @ParameterizedTest
        @ValueSource(strings = { "", " " })
        void should_keep_every_session_for_blank_filters(String blank) {
            // Given
            fixture.givenADeployedApi();
            fixture.givenASession(session -> session.stoppedAt(NOW).stoppedBy(USER_ID));

            // When
            var found = search(input -> input.q(blank).createdBy(blank).stoppedBy(blank));

            // Then
            assertThat(ids(found)).containsExactly(SESSION_ID);
        }

        /** A name without a space: a blank text that reached the store would match no session. */
        @Test
        void should_keep_a_session_whose_name_has_no_space_for_a_blank_text() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenASession(session -> session.name("Login"));

            // When
            var found = search(input -> input.q(" "));

            // Then
            assertThat(ids(found)).containsExactly(SESSION_ID);
        }

        @Test
        void should_keep_every_session_for_a_blank_text_longer_than_the_longest_name() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenASession(session -> session);

            // When
            var found = search(input -> input.q(" ".repeat(MAX_NAME_LENGTH + 1)));

            // Then
            assertThat(ids(found)).containsExactly(SESSION_ID);
        }

        @Test
        void should_search_without_filter_what_the_list_returns() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenSessions(12);

            var listed = fixture.listLiveSessions.execute(new ListLiveSessionsUseCase.Input(ENVIRONMENT_ID, API_ID, 2, 5)).page();

            // When
            var found = search(input -> input.page(2).perPage(5));

            // Then
            assertThat(ids(found)).containsExactlyElementsOf(
                listed
                    .getContent()
                    .stream()
                    .map(session -> session.session().id())
                    .toList()
            );
            assertThat(found.page().getTotalElements()).isEqualTo(listed.getTotalElements());
        }

        @Test
        void should_leave_the_sessions_of_another_api_out() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenASession(session -> session.id("searched"));
            fixture.givenASession(session -> session.id("of-another-api").apiId("another-api"));

            // When
            var found = search(input -> input);

            // Then
            assertThat(ids(found)).containsExactly("searched");
            assertThat(found.page().getTotalElements()).isOne();
        }

        @Test
        void should_search_the_sessions_of_the_api_in_the_environment_of_the_request_only() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenASession(session -> session.id("searched"));
            fixture.givenASession(session -> session.id("of-another-environment").environmentId("another-environment"));

            // When
            var found = search(input -> input);

            // Then
            assertThat(ids(found)).containsExactly("searched");
            assertThat(found.page().getTotalElements()).isOne();
        }
    }

    @Nested
    class Pages {

        @ParameterizedTest(name = "page {0}")
        @CsvSource({ "1, 10", "2, 2", "3, 0" })
        void should_search_the_page_asked_for_and_count_every_session_kept(int page, int expectedSize) {
            // Given
            fixture.givenADeployedApi();
            fixture.givenSessions(12);

            // When
            var found = search(input -> input.page(page));

            // Then
            assertThat(found.page().getContent()).hasSize(expectedSize);
            assertThat(found.page().getPageNumber()).isEqualTo(page);
            assertThat(found.page().getTotalElements()).isEqualTo(12);
        }

        static Stream<Arguments> invalidPaginations() {
            var page = "'page' must be at least 1.";
            var perPage = "'perPage' must be between 1 and 100.";
            return Stream.of(
                Arguments.of("a page 0", 0, 10, page),
                Arguments.of("no item per page", 1, 0, perPage),
                Arguments.of("a page size above the maximum", 1, 101, perPage),
                Arguments.of(
                    "an offset an int cannot hold",
                    21_474_838,
                    100,
                    "The page is out of range: (page - 1) * perPage must not exceed 2147483647."
                )
            );
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("invalidPaginations")
        void should_refuse_an_invalid_pagination(String caseName, int page, int perPage, String message) {
            // Given
            fixture.givenADeployedApi();

            // When
            var failure = catchThrowable(() -> search(input -> input.page(page).perPage(perPage)));

            // Then
            assertThat(failure).isInstanceOf(InvalidLiveSessionPaginationException.class).hasMessage(message);
        }
    }

    @Nested
    class Users {

        @Test
        void should_name_the_creator_and_the_stopper_of_a_session() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenAUser(USER_ID, "Jane", "Doe");
            fixture.givenAUser(OTHER_USER_ID, "John", "Smith");
            fixture.givenASession(session -> session.stoppedAt(NOW).stoppedBy(OTHER_USER_ID));

            // When
            var found = search(input -> input)
                .page()
                .getContent()
                .getFirst();

            // Then
            assertSoftly(softly -> {
                softly.assertThat(found.createdBy().displayName()).isEqualTo("Jane Doe");
                softly.assertThat(found.stoppedBy().displayName()).isEqualTo("John Smith");
            });
        }
    }

    @Nested
    class Refusal {

        @Test
        void should_refuse_an_api_that_does_not_exist() {
            // When
            var failure = catchThrowable(() -> search(input -> input.apiId("unknown")));

            // Then
            assertThat(failure).isInstanceOf(ApiNotFoundException.class);
        }

        @Test
        void should_refuse_an_api_of_another_environment() {
            // Given
            fixture.givenADeployedApiOfAnotherEnvironment();
            fixture.givenASession(session -> session);

            // When
            var failure = catchThrowable(() -> search(input -> input));

            // Then
            assertThat(failure).isInstanceOf(ApiNotFoundException.class);
        }

        @Test
        void should_check_the_pagination_before_the_api() {
            // When
            var failure = catchThrowable(() -> search(input -> input.apiId("unknown").page(0)));

            // Then
            assertThat(failure).isInstanceOf(InvalidLiveSessionPaginationException.class);
        }

        @Test
        void should_check_the_statuses_before_the_api() {
            // When
            var failure = catchThrowable(() -> search(input -> input.apiId("unknown").statuses(List.of("ENDED"))));

            // Then
            assertThat(failure).isInstanceOf(InvalidLiveSessionStatusException.class);
        }

        @Test
        void should_refuse_a_text_longer_than_the_longest_name() {
            // Given
            fixture.givenADeployedApi();

            // When
            var failure = catchThrowable(() -> search(input -> input.q("x".repeat(MAX_NAME_LENGTH + 1))));

            // Then
            assertThat(failure)
                .isInstanceOf(LiveSessionSearchTextTooLongException.class)
                .hasMessage("The text searched in the name of a live session must not exceed 256 characters.");
        }

        @Test
        void should_check_the_text_before_the_api() {
            // When
            var failure = catchThrowable(() -> search(input -> input.apiId("unknown").q("x".repeat(MAX_NAME_LENGTH + 1))));

            // Then
            assertThat(failure).isInstanceOf(LiveSessionSearchTextTooLongException.class);
        }
    }
}
