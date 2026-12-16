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
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.ORGANIZATION_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.SECOND_SESSION_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.SESSION_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.TEN_MINUTES;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.USER_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.aCall;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.positionOf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import io.gravitee.gamma.rest.core.live_session.LiveSessionFixture;
import io.gravitee.gamma.rest.core.live_session.exception.InvalidLiveSessionCallPositionException;
import io.gravitee.gamma.rest.core.live_session.exception.InvalidLiveSessionPaginationException;
import io.gravitee.gamma.rest.core.live_session.exception.LiveSessionCallNotFoundException;
import io.gravitee.gamma.rest.core.live_session.exception.LiveSessionNotFoundException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ListLiveSessionCallsUseCaseTest {

    private final LiveSessionFixture fixture = new LiveSessionFixture();

    private ListLiveSessionCallsUseCase.Output list(String sessionId, String from, String before, int perPage) {
        return fixture.listLiveSessionCalls.execute(
            new ListLiveSessionCallsUseCase.Input(ORGANIZATION_ID, ENVIRONMENT_ID, sessionId, from, before, perPage)
        );
    }

    private ListLiveSessionCallsUseCase.Output newest(int perPage) {
        return list(SESSION_ID, null, null, perPage);
    }

    private ListLiveSessionCallsUseCase.Output from(String position, int perPage) {
        return list(SESSION_ID, position, null, perPage);
    }

    private ListLiveSessionCallsUseCase.Output before(String position, int perPage) {
        return list(SESSION_ID, null, position, perPage);
    }

    @Nested
    class Calls {

        @Test
        void should_list_the_calls_of_the_session_newest_first() {
            // Given
            fixture.givenASession(session -> session);
            var calls = fixture.givenCalls(3);

            // When
            var page = newest(100);

            // Then
            assertThat(page).isEqualTo(new ListLiveSessionCallsUseCase.Output(calls, 3, null, null));
        }

        @Test
        void should_list_a_call_received_after_the_stop_and_before_the_end_of_the_session() {
            // Given
            fixture.givenASession(session -> session.stoppedAt(NOW.plusSeconds(60)).stoppedBy(USER_ID));
            var call = fixture.givenACall(aCall(1).startedAt(NOW.plusSeconds(120)).build());

            // When
            var page = newest(100);

            // Then
            assertThat(page.calls()).containsExactly(call);
        }

        @Test
        void should_list_the_calls_started_at_both_ends_of_the_session() {
            // Given
            fixture.givenASession(session -> session);
            var last = fixture.givenACall(aCall(2).startedAt(NOW.plusMillis(TEN_MINUTES)).build());
            var first = fixture.givenACall(aCall(1).startedAt(NOW).build());

            // When
            var page = newest(100);

            // Then
            assertThat(page.calls()).containsExactly(last, first);
        }

        @Test
        void should_not_list_the_calls_started_outside_the_session() {
            // Given
            fixture.givenASession(session -> session);
            fixture.givenACall(aCall(1).startedAt(NOW.minusMillis(1)).build());
            fixture.givenACall(aCall(2).startedAt(NOW.plusMillis(TEN_MINUTES + 1)).build());

            // When
            var page = newest(100);

            // Then
            assertThat(page).isEqualTo(new ListLiveSessionCallsUseCase.Output(List.of(), 0, null, null));
        }

        @Test
        void should_not_list_the_calls_of_another_session_or_of_another_api() {
            // Given
            fixture.givenASession(session -> session);
            var call = fixture.givenACall(aCall(1).build());
            fixture.givenACallOf("another-session", API_ID, aCall(2).build());
            fixture.givenACallOf(SESSION_ID, "another-api", aCall(3).build());

            // When
            var page = newest(100);

            // Then
            assertSoftly(softly -> {
                softly.assertThat(page.calls()).containsExactly(call);
                softly.assertThat(page.totalCount()).isEqualTo(1);
            });
        }

        @ParameterizedTest
        @CsvSource({ "another-organization, environment-id", "organization-id, another-environment" })
        void should_not_list_the_calls_of_another_organization_or_of_another_environment(String organizationId, String environmentId) {
            // Given
            fixture.givenASession(session -> session);
            fixture.givenACallOf(organizationId, environmentId, SESSION_ID, API_ID, aCall(1).build());

            // When
            var page = newest(100);

            // Then
            assertThat(page).isEqualTo(new ListLiveSessionCallsUseCase.Output(List.of(), 0, null, null));
        }

        @Test
        void should_list_two_calls_of_one_trace_as_two_calls() {
            // Given
            fixture.givenASession(session -> session);
            var second = fixture.givenACall(aCall(2).traceId("538a538a538a538a538a538a538a538a").build());
            var first = fixture.givenACall(aCall(1).traceId("538a538a538a538a538a538a538a538a").build());

            // When
            var page = newest(100);

            // Then
            assertThat(page.calls()).containsExactly(second, first);
        }
    }

    @Nested
    class Pages {

        @Test
        void should_page_through_the_calls_passing_each_next_as_from() {
            // Given
            fixture.givenASession(session -> session);
            var calls = fixture.givenCalls(250);

            // When
            var pages = new ArrayList<ListLiveSessionCallsUseCase.Output>();
            var page = newest(100);
            pages.add(page);
            while (page.next() != null) {
                page = from(page.next(), 100);
                pages.add(page);
            }

            // Then
            assertSoftly(softly -> {
                softly
                    .assertThat(pages)
                    .extracting(listed -> listed.calls().size())
                    .containsExactly(100, 100, 50);
                softly.assertThat(pages).flatExtracting(ListLiveSessionCallsUseCase.Output::calls).containsExactlyElementsOf(calls);
                softly.assertThat(pages).extracting(ListLiveSessionCallsUseCase.Output::totalCount).containsOnly(250L);
                softly
                    .assertThat(pages)
                    .extracting(ListLiveSessionCallsUseCase.Output::next)
                    .containsExactly(positionOf(calls.get(100)), positionOf(calls.get(200)), null);
                softly
                    .assertThat(pages)
                    .extracting(ListLiveSessionCallsUseCase.Output::prev)
                    .containsExactly(null, positionOf(calls.get(100)), positionOf(calls.get(200)));
            });
        }

        @Test
        void should_page_back_passing_each_prev_as_before_from_the_third_page() {
            // Given
            fixture.givenASession(session -> session);
            var calls = fixture.givenCalls(250);
            var third = from(from(newest(100).next(), 100).next(), 100);

            // When
            var second = before(third.prev(), 100);
            var first = before(second.prev(), 100);

            // Then
            assertSoftly(softly -> {
                softly.assertThat(second.calls()).as("second page").containsExactlyElementsOf(calls.subList(100, 200));
                softly.assertThat(second.next()).as("next of the second page").isEqualTo(positionOf(calls.get(200)));
                softly.assertThat(second.prev()).as("prev of the second page").isEqualTo(positionOf(calls.get(100)));
                softly.assertThat(first.calls()).as("first page").containsExactlyElementsOf(calls.subList(0, 100));
                softly.assertThat(first.next()).as("next of the first page").isEqualTo(positionOf(calls.get(100)));
                softly.assertThat(first.prev()).as("once the newest call is reached").isNull();
                softly.assertThat(first.totalCount()).isEqualTo(250);
            });
        }

        @Test
        void should_open_on_the_150th_call_then_page_back_from_it() {
            // Given
            fixture.givenASession(session -> session);
            var calls = fixture.givenCalls(250);

            // When
            var opened = from(positionOf(calls.get(149)), 100);
            var newer = before(opened.prev(), 100);

            // Then
            assertSoftly(softly -> {
                softly.assertThat(opened.calls()).as("150th to 249th").containsExactlyElementsOf(calls.subList(149, 249));
                softly.assertThat(opened.next()).as("the 250th").isEqualTo(positionOf(calls.get(249)));
                softly.assertThat(opened.prev()).as("the 150th").isEqualTo(positionOf(calls.get(149)));
                softly.assertThat(newer.calls()).as("50th to 149th").containsExactlyElementsOf(calls.subList(49, 149));
            });
        }

        @Test
        void should_open_on_the_newest_call_without_prev() {
            // Given
            fixture.givenASession(session -> session);
            var calls = fixture.givenCalls(3);

            // When
            var opened = from(positionOf(calls.getFirst()), 100);

            // Then
            assertThat(opened).isEqualTo(new ListLiveSessionCallsUseCase.Output(calls, 3, null, null));
        }

        @Test
        void should_open_on_a_call_that_shares_its_millisecond_with_a_newer_one() {
            // Given
            fixture.givenASession(session -> session);
            var older = fixture.givenACall(aCall(2).startedAt(NOW.plusMillis(3)).build());
            var newer = fixture.givenACall(aCall(3).build());

            // When
            var opened = from(positionOf(older), 100);

            // Then
            assertThat(opened).isEqualTo(new ListLiveSessionCallsUseCase.Output(List.of(older), 2, null, positionOf(older)));
            assertThat(before(opened.prev(), 100).calls()).containsExactly(newer);
        }

        @Test
        void should_keep_two_calls_started_in_the_same_millisecond_on_both_sides_of_a_page_end() {
            // Given
            fixture.givenASession(session -> session);
            var oldest = fixture.givenACall(aCall(1).build());
            var sameMillisecond = fixture.givenACall(aCall(2).startedAt(NOW.plusMillis(3)).build());
            var newest = fixture.givenACall(aCall(3).build());

            // When
            var first = newest(1);
            var second = from(first.next(), 1);
            var third = from(second.next(), 1);
            var backToSecond = before(third.prev(), 1);
            var backToFirst = before(backToSecond.prev(), 1);

            // Then
            assertSoftly(softly -> {
                softly
                    .assertThat(List.of(first, second, third))
                    .flatExtracting(ListLiveSessionCallsUseCase.Output::calls)
                    .containsExactly(newest, sameMillisecond, oldest);
                softly
                    .assertThat(List.of(backToFirst, backToSecond))
                    .flatExtracting(ListLiveSessionCallsUseCase.Output::calls)
                    .containsExactly(newest, sameMillisecond);
                softly.assertThat(third.next()).as("beyond the oldest call").isNull();
                softly.assertThat(backToFirst.prev()).as("beyond the newest call").isNull();
            });
        }

        /** A {@code date_nanos} mapping keeps start times finer than the millisecond. */
        @Test
        void should_page_through_calls_whose_start_times_are_finer_than_the_millisecond() {
            // Given
            fixture.givenASession(session -> session);
            var older = fixture.givenACall(aCall(2).startedAt(NOW.plusNanos(1_000_001)).build());
            var newer = fixture.givenACall(aCall(1).startedAt(NOW.plusNanos(1_000_002)).build());

            // When
            var first = newest(1);
            var second = from(first.next(), 1);
            var backToFirst = before(second.prev(), 1);

            // Then
            assertSoftly(softly -> {
                softly.assertThat(first.next()).isEqualTo("2026-11-30T10:15:30.124000001Z_0000000000000002");
                softly.assertThat(first.calls()).containsExactly(newer);
                softly.assertThat(second.calls()).containsExactly(older);
                softly.assertThat(backToFirst.calls()).containsExactly(newer);
            });
        }

        @Test
        void should_not_shift_the_next_pages_when_calls_arrive() {
            // Given
            fixture.givenASession(session -> session);
            var calls = fixture.givenCalls(5);
            var first = newest(2);
            fixture.givenACall(aCall(6).build());
            fixture.givenACall(aCall(7).build());

            // When
            var second = from(first.next(), 2);

            // Then
            assertSoftly(softly -> {
                softly.assertThat(second.calls()).containsExactlyElementsOf(calls.subList(2, 4));
                softly.assertThat(second.totalCount()).as("the calls of the session at that time").isEqualTo(7);
            });
        }

        @Test
        void should_answer_an_empty_page_without_positions_when_no_trace_is_left() {
            // Given
            fixture.givenASession(session -> session);

            // When
            var page = newest(100);

            // Then
            assertThat(page).isEqualTo(new ListLiveSessionCallsUseCase.Output(List.of(), 0, null, null));
        }

        /** The positions of the calls started at both ends of the session lie at the ends of its window. */
        @Test
        void should_page_through_the_calls_started_at_both_ends_of_the_session() {
            // Given
            fixture.givenASession(session -> session);
            var last = fixture.givenACall(aCall(3).startedAt(NOW.plusMillis(TEN_MINUTES)).build());
            var middle = fixture.givenACall(aCall(2).build());
            var first = fixture.givenACall(aCall(1).startedAt(NOW).build());
            var second = from(newest(1).next(), 1);
            var third = from(second.next(), 1);

            // When
            var backToSecond = before(third.prev(), 1);
            var backToFirst = before(backToSecond.prev(), 1);

            // Then
            assertSoftly(softly -> {
                softly
                    .assertThat(List.of(second, third))
                    .flatExtracting(ListLiveSessionCallsUseCase.Output::calls)
                    .containsExactly(middle, first);
                softly.assertThat(backToFirst.calls()).containsExactly(last);
            });
        }

        @Test
        void should_open_a_page_on_the_call_started_at_the_end_of_the_session() {
            // Given
            fixture.givenASession(session -> session);
            var last = fixture.givenACall(aCall(2).startedAt(NOW.plusMillis(TEN_MINUTES)).build());
            var older = fixture.givenACall(aCall(1).build());

            // When
            var page = from(positionOf(last), 100);

            // Then
            assertThat(page.calls()).containsExactly(last, older);
        }

        @ParameterizedTest
        @ValueSource(ints = { 1, 100 })
        void should_accept_a_page_size_within_its_bounds(int perPage) {
            // Given
            fixture.givenASession(session -> session);
            fixture.givenCalls(101);

            // When
            var page = newest(perPage);

            // Then
            assertThat(page.calls()).hasSize(perPage);
        }
    }

    @Nested
    class Refusal {

        @ParameterizedTest
        @ValueSource(ints = { -1, 0, 101 })
        void should_refuse_a_page_size_out_of_its_bounds(int perPage) {
            // Given
            fixture.givenASession(session -> session);

            // When
            var failure = catchThrowable(() -> newest(perPage));

            // Then
            assertThat(failure)
                .isInstanceOf(InvalidLiveSessionPaginationException.class)
                .hasMessage("'perPage' must be between 1 and 100.");
        }

        @Test
        void should_refuse_from_with_before() {
            // Given
            fixture.givenASession(session -> session);
            var call = fixture.givenACall(aCall(1).build());

            // When
            var failure = catchThrowable(() -> list(SESSION_ID, positionOf(call), positionOf(call), 100));

            // Then
            assertThat(failure)
                .isInstanceOf(InvalidLiveSessionCallPositionException.class)
                .hasMessage("'from' and 'before' cannot be used together.");
        }

        @Test
        void should_refuse_a_from_that_is_not_a_position() {
            // Given
            fixture.givenASession(session -> session);

            // When
            var failure = catchThrowable(() -> from("0000000000000001", 100));

            // Then
            assertThat(failure)
                .isInstanceOf(InvalidLiveSessionCallPositionException.class)
                .hasMessageStartingWith("'from' is not the position of a call");
        }

        @Test
        void should_refuse_a_before_that_is_not_a_position() {
            // Given
            fixture.givenASession(session -> session);

            // When
            var failure = catchThrowable(() -> before("0000000000000001", 100));

            // Then
            assertThat(failure)
                .isInstanceOf(InvalidLiveSessionCallPositionException.class)
                .hasMessageStartingWith("'before' is not the position of a call");
        }

        @Test
        void should_refuse_the_position_of_a_call_of_another_session_outside_the_window() {
            // Given
            fixture.givenASession(session -> session);
            fixture.givenCalls(2);
            var anotherStart = NOW.plusMillis(2 * TEN_MINUTES);
            fixture.givenASession(session -> session.id(SECOND_SESSION_ID).createdAt(anotherStart));
            var anotherCall = fixture.givenACallOf(SECOND_SESSION_ID, API_ID, aCall(1).startedAt(anotherStart.plusMillis(1)).build());

            // When
            var failure = catchThrowable(() -> from(positionOf(anotherCall), 100));

            // Then
            assertThat(failure)
                .isInstanceOf(InvalidLiveSessionCallPositionException.class)
                .hasMessage("'from' has a start time outside the live session.");
        }

        @ParameterizedTest
        @CsvSource({ "+12026-11-30T10:15:30.123Z_333f741d5866c4a4, ", ", +12026-11-30T10:15:30.123Z_333f741d5866c4a4" })
        void should_refuse_a_position_beyond_the_year_9999(String from, String before) {
            // Given
            fixture.givenASession(session -> session);

            // When
            var failure = catchThrowable(() -> list(SESSION_ID, from, before, 100));

            // Then
            assertThat(failure)
                .isInstanceOf(InvalidLiveSessionCallPositionException.class)
                .hasMessageEndingWith("outside the live session.");
        }

        @Test
        void should_not_find_a_from_whose_id_is_not_the_one_of_the_call_at_its_time() {
            // Given
            fixture.givenASession(session -> session);
            var call = fixture.givenCalls(3).get(1);

            // When
            var failure = catchThrowable(() -> from(positionOf(call.toBuilder().id("f57242c2a1da3ae1").build()), 100));

            // Then
            assertThat(failure).isInstanceOf(LiveSessionCallNotFoundException.class);
        }

        @Test
        void should_not_find_a_from_whose_time_is_not_the_one_of_its_call() {
            // Given
            fixture.givenASession(session -> session);
            var call = fixture.givenCalls(3).get(1);
            var moved = call.toBuilder().startedAt(call.startedAt().plusMillis(100)).build();

            // When
            var failure = catchThrowable(() -> from(positionOf(moved), 100));

            // Then
            assertThat(failure)
                .isInstanceOf(LiveSessionCallNotFoundException.class)
                .hasMessage("Live session call '" + positionOf(moved) + "' not found");
        }

        @Test
        void should_not_find_a_from_naming_a_call_of_another_session_within_the_window() {
            // Given
            fixture.givenASession(session -> session);
            fixture.givenCalls(3);
            var anotherCall = fixture.givenACallOf(SECOND_SESSION_ID, API_ID, aCall(9).build());

            // When
            var failure = catchThrowable(() -> from(positionOf(anotherCall), 100));

            // Then
            assertThat(failure).isInstanceOf(LiveSessionCallNotFoundException.class);
        }

        @Test
        void should_not_find_a_from_whose_call_is_gone() {
            // Given
            fixture.givenASession(session -> session);
            fixture.givenCalls(3);
            var first = newest(2);
            fixture.tracing.reset();

            // When
            var failure = catchThrowable(() -> from(first.next(), 2));

            // Then
            assertThat(failure).isInstanceOf(LiveSessionCallNotFoundException.class);
        }

        @Test
        void should_not_find_a_session_that_does_not_exist() {
            // When
            var failure = catchThrowable(() -> newest(100));

            // Then
            assertThat(failure).isInstanceOf(LiveSessionNotFoundException.class).hasMessage("Live session 'session-id' not found");
        }

        @Test
        void should_not_find_a_session_of_another_environment() {
            // Given
            fixture.givenASession(session -> session.environmentId("another-environment"));
            fixture.givenCalls(1);

            // When
            var failure = catchThrowable(() -> newest(100));

            // Then
            assertThat(failure).isInstanceOf(LiveSessionNotFoundException.class);
        }

        @Test
        void should_not_find_a_session_that_does_not_exist_before_looking_at_the_page() {
            // When
            var failure = catchThrowable(() -> list(SESSION_ID, "not a position", "not a position", 101));

            // Then
            assertThat(failure).isInstanceOf(LiveSessionNotFoundException.class);
        }
    }
}
