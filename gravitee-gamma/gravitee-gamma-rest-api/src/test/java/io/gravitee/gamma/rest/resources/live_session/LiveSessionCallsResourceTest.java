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
package io.gravitee.gamma.rest.resources.live_session;

import static io.gravitee.common.http.HttpStatusCode.BAD_REQUEST_400;
import static io.gravitee.common.http.HttpStatusCode.FORBIDDEN_403;
import static io.gravitee.common.http.HttpStatusCode.NOT_FOUND_404;
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.API_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.NOW;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.SECOND_SESSION_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.SESSION_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.TEN_MINUTES;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.USER_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.aCall;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.positionOf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import com.fasterxml.jackson.databind.JsonNode;
import io.gravitee.gamma.rest.core.tracing.model.LiveSessionCall;
import io.gravitee.rest.api.model.permissions.RolePermission;
import jakarta.ws.rs.client.WebTarget;
import jakarta.ws.rs.core.Response;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The acceptance criteria of FOUND-538. */
class LiveSessionCallsResourceTest extends AbstractLiveSessionResourceTest {

    private static final String NOT_A_POSITION =
        "is not the position of a call: <startedAt>_<id>, such as 2026-12-10T10:02:03.417Z_f57242c2a1da3ae1.";

    private Response calls(String sessionId, UnaryOperator<WebTarget> query) {
        return query.apply(rootTarget(sessionId).path("calls")).request().get();
    }

    private Response calls(UnaryOperator<WebTarget> query) {
        return calls(SESSION_ID, query);
    }

    private JsonNode page(UnaryOperator<WebTarget> query) {
        var response = calls(query);
        assertThat(response.getStatus()).isEqualTo(OK_200);
        return response.readEntity(JsonNode.class);
    }

    private JsonNode newest() {
        return page(target -> target);
    }

    private JsonNode from(String position) {
        return page(target -> target.queryParam("from", position));
    }

    private JsonNode from(String position, int perPage) {
        return page(target -> target.queryParam("from", position).queryParam("perPage", perPage));
    }

    private JsonNode before(String position) {
        return page(target -> target.queryParam("before", position));
    }

    private JsonNode before(String position, int perPage) {
        return page(target -> target.queryParam("before", position).queryParam("perPage", perPage));
    }

    private static List<String> ids(JsonNode page) {
        return StreamSupport.stream(page.get("data").spliterator(), false)
            .map(call -> call.get("id").asText())
            .toList();
    }

    private static List<String> idsOf(List<LiveSessionCall> calls) {
        return calls.stream().map(LiveSessionCall::id).toList();
    }

    private static String next(JsonNode page) {
        return page.at("/pagination/next").textValue();
    }

    private static String prev(JsonNode page) {
        return page.at("/pagination/prev").textValue();
    }

    private static void shouldRefuse(Response response, int status, String message) {
        assertThat(response.getStatus()).isEqualTo(status);
        var body = response.readEntity(JsonNode.class);
        assertSoftly(softly -> {
            softly.assertThat(body.path("message").asText()).isEqualTo(message);
            softly.assertThat(body.path("http_status").asInt()).isEqualTo(status);
        });
    }

    @Nested
    class Calls {

        @Test
        void should_answer_200_with_three_calls_newest_first_with_their_seven_fields_and_no_position() {
            // Given
            fixture.givenASession(session -> session);
            fixture.givenCalls(3);

            // When
            var response = calls(target -> target);

            // Then
            assertThat(response.getStatus()).isEqualTo(OK_200);
            assertThat(response.readEntity(JsonNode.class)).hasToString(
                ("{'data':[" +
                    "{'id':'0000000000000003','traceId':'00000000000000000000000000000003','method':'GET'," +
                    "'path':'/pets/3?verbose=true','status':200,'durationMs':3,'startedAt':'2026-11-30T10:15:30.126Z'}," +
                    "{'id':'0000000000000002','traceId':'00000000000000000000000000000002','method':'GET'," +
                    "'path':'/pets/2?verbose=true','status':200,'durationMs':2,'startedAt':'2026-11-30T10:15:30.125Z'}," +
                    "{'id':'0000000000000001','traceId':'00000000000000000000000000000001','method':'GET'," +
                    "'path':'/pets/1?verbose=true','status':200,'durationMs':1,'startedAt':'2026-11-30T10:15:30.124Z'}]," +
                    "'pagination':{'totalCount':3,'next':null,'prev':null}}").replace('\'', '"')
            );
        }

        @Test
        void should_answer_a_call_without_a_status_without_one() {
            // Given
            fixture.givenASession(session -> session);
            fixture.givenACall(aCall(1).status(null).build());

            // When
            var call = newest().at("/data/0");

            // Then
            assertSoftly(softly -> {
                softly.assertThat(call.has("status")).as("status").isFalse();
                softly.assertThat(call.path("id").asText()).isEqualTo("0000000000000001");
            });
        }

        /** The gateway leaves {@code http.target} out of a request whose target it cannot read, such as {@code ?status=a|b}. */
        @Test
        void should_answer_a_call_without_a_path_without_one() {
            // Given
            fixture.givenASession(session -> session);
            fixture.givenACall(aCall(1).path(null).build());

            // When
            var call = newest().at("/data/0");

            // Then
            assertSoftly(softly -> {
                softly.assertThat(call.has("path")).as("path").isFalse();
                softly.assertThat(call.path("method").asText()).isEqualTo("GET");
            });
        }

        @Test
        void should_answer_two_calls_sent_in_the_same_trace_as_two_rows_with_distinct_ids() {
            // Given
            fixture.givenASession(session -> session);
            fixture.givenACall(aCall(1).traceId("538a538a538a538a538a538a538a538a").build());
            fixture.givenACall(aCall(2).traceId("538a538a538a538a538a538a538a538a").build());

            // When
            var page = newest();

            // Then
            assertSoftly(softly -> {
                softly.assertThat(ids(page)).containsExactly("0000000000000002", "0000000000000001");
                softly.assertThat(page.get("data").findValuesAsText("traceId")).containsOnly("538a538a538a538a538a538a538a538a").hasSize(2);
            });
        }

        @Test
        void should_not_answer_the_calls_of_another_session_or_of_another_api() {
            // Given
            fixture.givenASession(session -> session);
            fixture.givenACall(aCall(1).build());
            fixture.givenACallOf("another-session", API_ID, aCall(2).build());
            fixture.givenACallOf(SESSION_ID, "another-api", aCall(3).build());

            // When
            var page = newest();

            // Then
            assertSoftly(softly -> {
                softly.assertThat(ids(page)).containsExactly("0000000000000001");
                softly.assertThat(page.at("/pagination/totalCount").asLong()).isEqualTo(1);
            });
        }

        @Test
        void should_answer_a_call_received_after_the_stop_and_before_the_end_of_the_session() {
            // Given
            fixture.givenASession(session -> session.stoppedAt(NOW.plusSeconds(60)).stoppedBy(USER_ID));
            fixture.givenACall(aCall(1).startedAt(NOW.plusSeconds(120)).build());

            // When
            var page = newest();

            // Then
            assertThat(ids(page)).containsExactly("0000000000000001");
        }

        /** What the response is after the trace retention purge, and with {@code repositories.otel-traces.type: none}. */
        @Test
        void should_answer_an_empty_page_without_positions_when_no_trace_is_left() {
            // Given
            fixture.givenASession(session -> session);

            // When
            var response = calls(target -> target);

            // Then
            assertThat(response.getStatus()).isEqualTo(OK_200);
            assertThat(response.readEntity(JsonNode.class)).hasToString(
                "{'data':[],'pagination':{'totalCount':0,'next':null,'prev':null}}".replace('\'', '"')
            );
        }
    }

    @Nested
    class Pages {

        @Test
        void should_answer_100_100_then_50_of_250_calls_passing_each_next_as_from_without_perPage() {
            // Given
            fixture.givenASession(session -> session);
            var calls = fixture.givenCalls(250);

            // When
            var pages = new ArrayList<JsonNode>();
            var page = newest();
            pages.add(page);
            while (next(page) != null) {
                page = from(next(page));
                pages.add(page);
            }

            // Then
            assertSoftly(softly -> {
                softly
                    .assertThat(pages)
                    .extracting(listed -> listed.get("data").size())
                    .containsExactly(100, 100, 50);
                softly
                    .assertThat(
                        pages
                            .stream()
                            .flatMap(listed -> ids(listed).stream())
                            .toList()
                    )
                    .containsExactlyElementsOf(idsOf(calls));
                softly
                    .assertThat(pages)
                    .extracting(listed -> listed.at("/pagination/totalCount").asLong())
                    .containsOnly(250L);
                softly.assertThat(prev(pages.getFirst())).as("prev of the first page").isNull();
            });
        }

        @Test
        void should_answer_the_100_newer_calls_in_the_order_of_the_list_passing_each_prev_as_before_from_the_third_page() {
            // Given
            fixture.givenASession(session -> session);
            var calls = fixture.givenCalls(250);
            var third = from(next(from(next(newest()))));

            // When
            var second = before(prev(third));
            var first = before(prev(second));

            // Then
            assertSoftly(softly -> {
                softly.assertThat(ids(second)).as("second page").containsExactlyElementsOf(idsOf(calls.subList(100, 200)));
                softly.assertThat(ids(first)).as("first page").containsExactlyElementsOf(idsOf(calls.subList(0, 100)));
                softly.assertThat(prev(first)).as("once the newest call is reached").isNull();
                softly.assertThat(next(first)).as("toward the older calls").isEqualTo(positionOf(calls.get(100)));
            });
        }

        @Test
        void should_answer_the_150th_to_the_249th_calls_from_the_150th_then_the_50th_to_the_149th_before_it() {
            // Given
            fixture.givenASession(session -> session);
            var calls = fixture.givenCalls(250);

            // When
            var opened = from(positionOf(calls.get(149)));
            var newer = before(prev(opened));

            // Then
            assertSoftly(softly -> {
                softly.assertThat(ids(opened)).as("150th to 249th").containsExactlyElementsOf(idsOf(calls.subList(149, 249)));
                softly.assertThat(next(opened)).as("the 250th").isEqualTo(positionOf(calls.get(249)));
                softly.assertThat(prev(opened)).as("the 150th").isEqualTo(positionOf(calls.get(149)));
                softly.assertThat(ids(newer)).as("50th to 149th").containsExactlyElementsOf(idsOf(calls.subList(49, 149)));
            });
        }

        /** Such as a position made by hand, or the one of a call purged since. */
        @Test
        void should_answer_200_before_a_position_that_names_no_call_with_it_as_next_then_404_from_it() {
            // Given
            fixture.givenASession(session -> session);
            var calls = fixture.givenCalls(3);
            var position = positionOf(calls.get(1).toBuilder().id("f57242c2a1da3ae1").build());

            // When
            var newer = before(position);
            var response = calls(target -> target.queryParam("from", next(newer)));

            // Then
            assertSoftly(softly -> {
                softly.assertThat(ids(newer)).containsExactlyElementsOf(idsOf(calls.subList(0, 1)));
                softly.assertThat(next(newer)).isEqualTo(position);
            });
            shouldRefuse(response, NOT_FOUND_404, "Live session call '" + position + "' not found");
        }

        @Test
        void should_answer_no_prev_from_the_newest_call() {
            // Given
            fixture.givenASession(session -> session);
            var calls = fixture.givenCalls(3);

            // When
            var opened = from(positionOf(calls.getFirst()));

            // Then
            assertSoftly(softly -> {
                softly.assertThat(ids(opened)).containsExactlyElementsOf(idsOf(calls));
                softly.assertThat(opened.at("/pagination/prev").isNull()).as("prev is null").isTrue();
            });
        }

        /** A client builds a position from a row, so it writes the start time as the row does, a whole second included. */
        @Test
        void should_write_a_position_as_a_client_builds_it_from_a_row() {
            // Given
            fixture.givenASession(session -> session);
            fixture.givenACall(aCall(1).startedAt(Instant.parse("2026-11-30T10:15:31.000Z")).build());
            fixture.givenACall(aCall(2).startedAt(Instant.parse("2026-11-30T10:15:32.500Z")).build());
            var first = page(target -> target.queryParam("perPage", 1));

            // When
            var row = from(next(first), 1).at("/data/0");

            // Then
            assertSoftly(softly -> {
                softly.assertThat(row.path("startedAt").asText()).isEqualTo("2026-11-30T10:15:31Z");
                softly.assertThat(next(first)).isEqualTo(row.path("startedAt").asText() + "_" + row.path("id").asText());
                softly.assertThat(prev(first)).isNull();
            });
        }

        /** A {@code date_nanos} mapping keeps start times finer than the millisecond. */
        @Test
        void should_answer_200_from_a_position_whose_start_time_is_finer_than_the_millisecond() {
            // Given
            fixture.givenASession(session -> session);
            fixture.givenACall(aCall(1).startedAt(Instant.parse("2026-11-30T10:15:31.000000001Z")).build());
            fixture.givenACall(aCall(2).startedAt(Instant.parse("2026-11-30T10:15:31.000000002Z")).build());
            var first = page(target -> target.queryParam("perPage", 1));

            // When
            var row = from(next(first), 1).at("/data/0");

            // Then
            assertSoftly(softly -> {
                softly.assertThat(row.path("startedAt").asText()).isEqualTo("2026-11-30T10:15:31.000000001Z");
                softly.assertThat(next(first)).isEqualTo(row.path("startedAt").asText() + "_" + row.path("id").asText());
            });
        }

        @Test
        void should_answer_once_each_two_calls_started_in_the_same_millisecond_when_a_page_ends_between_them() {
            // Given
            fixture.givenASession(session -> session);
            fixture.givenACall(aCall(1).build());
            fixture.givenACall(aCall(2).startedAt(NOW.plusMillis(3)).build());
            fixture.givenACall(aCall(3).build());
            var first = page(target -> target.queryParam("perPage", 1));

            // When
            var second = from(next(first), 1);
            var third = from(next(second), 1);
            var backToSecond = before(prev(third), 1);
            var backToFirst = before(prev(backToSecond), 1);

            // Then
            assertSoftly(softly -> {
                softly
                    .assertThat(List.of(first, second, third))
                    .flatExtracting(LiveSessionCallsResourceTest::ids)
                    .containsExactly("0000000000000003", "0000000000000002", "0000000000000001");
                softly
                    .assertThat(List.of(backToFirst, backToSecond))
                    .flatExtracting(LiveSessionCallsResourceTest::ids)
                    .containsExactly("0000000000000003", "0000000000000002");
            });
        }

        @Test
        void should_not_shift_the_following_pages_when_calls_arrive() {
            // Given
            fixture.givenASession(session -> session);
            var calls = fixture.givenCalls(5);
            var first = page(target -> target.queryParam("perPage", 2));
            fixture.givenACall(aCall(6).build());
            fixture.givenACall(aCall(7).build());

            // When
            var second = from(next(first), 2);

            // Then
            assertThat(ids(second)).containsExactlyElementsOf(idsOf(calls.subList(2, 4)));
        }
    }

    @Nested
    class Refusal {

        @ParameterizedTest
        @ValueSource(ints = { 0, 101 })
        void should_answer_400_for_a_page_size_out_of_its_bounds(int perPage) {
            // Given
            fixture.givenASession(session -> session);

            // When
            var response = calls(target -> target.queryParam("perPage", perPage));

            // Then
            shouldRefuse(response, BAD_REQUEST_400, "'perPage' must be between 1 and 100.");
        }

        @Test
        void should_answer_400_for_a_page_size_that_is_not_a_number() {
            // Given
            fixture.givenASession(session -> session);

            // When
            var response = calls(target -> target.queryParam("perPage", "abc"));

            // Then
            shouldRefuse(response, BAD_REQUEST_400, "Query parameter perPage does not have a valid format");
        }

        @ParameterizedTest
        @CsvSource(
            {
                "from, 0000000000000001",
                "from, 2026-11-30T10:15:30.124Z",
                "from, 2026-11-30T10:15:30.124Z_0000000000000001x",
                "before, yesterday_0000000000000001",
                "before, 2026-11-30T10:15:30.124Z_ABCDEF0000000001",
            }
        )
        void should_answer_400_for_a_position_that_is_not_one(String parameter, String position) {
            // Given
            fixture.givenASession(session -> session);
            fixture.givenCalls(1);

            // When
            var response = calls(target -> target.queryParam(parameter, position));

            // Then
            shouldRefuse(response, BAD_REQUEST_400, "'" + parameter + "' " + NOT_A_POSITION);
        }

        @Test
        void should_answer_400_for_the_position_of_a_call_of_another_session_outside_the_window() {
            // Given
            fixture.givenASession(session -> session);
            var anotherStart = NOW.plusMillis(2 * TEN_MINUTES);
            fixture.givenASession(session -> session.id(SECOND_SESSION_ID).createdAt(anotherStart));
            fixture.givenACallOf(SECOND_SESSION_ID, API_ID, aCall(1).startedAt(anotherStart.plusMillis(1)).build());
            var anotherPosition = calls(SECOND_SESSION_ID, target -> target)
                .readEntity(JsonNode.class)
                .at("/data/0");

            // When
            var response = calls(target ->
                target.queryParam("from", anotherPosition.path("startedAt").asText() + "_" + anotherPosition.path("id").asText())
            );

            // Then
            shouldRefuse(response, BAD_REQUEST_400, "'from' has a start time outside the live session.");
        }

        @ParameterizedTest
        @ValueSource(strings = { "from", "before" })
        void should_answer_400_for_a_position_beyond_the_year_9999(String parameter) {
            // Given
            fixture.givenASession(session -> session);

            // When
            var response = calls(target -> target.queryParam(parameter, "+12026-11-30T10:15:30.123Z_333f741d5866c4a4"));

            // Then
            shouldRefuse(response, BAD_REQUEST_400, "'" + parameter + "' has a start time outside the live session.");
        }

        @Test
        void should_answer_400_for_from_with_before() {
            // Given
            fixture.givenASession(session -> session);
            var call = fixture.givenCalls(1).getFirst();

            // When
            var response = calls(target -> target.queryParam("from", positionOf(call)).queryParam("before", positionOf(call)));

            // Then
            shouldRefuse(response, BAD_REQUEST_400, "'from' and 'before' cannot be used together.");
        }

        @Test
        void should_answer_404_for_an_unknown_session() {
            // When
            var response = calls("unknown", target -> target);

            // Then
            shouldRefuse(response, NOT_FOUND_404, "Live session 'unknown' not found");
        }

        /** The caller holds every permission, as an organization admin does. */
        @Test
        void should_answer_404_for_a_session_of_another_environment() {
            // Given
            fixture.givenASession(session -> session.environmentId("another-environment"));
            fixture.givenCalls(1);

            // When
            var response = calls(target -> target);

            // Then
            shouldRefuse(response, NOT_FOUND_404, "Live session 'session-id' not found");
        }

        @Test
        void should_answer_404_for_a_from_that_is_not_a_call_of_the_session() {
            // Given
            fixture.givenASession(session -> session);
            var call = fixture.givenCalls(3).get(1);
            var position = positionOf(call.toBuilder().id("f57242c2a1da3ae1").build());

            // When
            var response = calls(target -> target.queryParam("from", position));

            // Then
            shouldRefuse(response, NOT_FOUND_404, "Live session call '" + position + "' not found");
        }
    }

    @Nested
    class Access {

        private void givenTheCallerMayOnlyReadTheSessionsOf(String apiId) {
            givenOnlyReadPermission(RolePermission.API_LIVE_SESSION, apiId);
        }

        /** Nothing else is granted, {@code API_LOG[READ]} included. */
        @Test
        void should_answer_200_with_the_read_permission_on_the_live_sessions_of_the_api_only() {
            // Given
            fixture.givenASession(session -> session);
            fixture.givenCalls(1);
            givenTheCallerMayOnlyReadTheSessionsOf(API_ID);

            // When
            var response = calls(target -> target);

            // Then
            assertThat(response.getStatus()).isEqualTo(OK_200);
        }

        @Test
        void should_answer_403_with_the_read_permission_on_the_live_sessions_of_another_api_only() {
            // Given
            fixture.givenASession(session -> session);
            givenTheCallerMayOnlyReadTheSessionsOf("another-api");

            // When
            var response = calls(target -> target);

            // Then
            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
        }

        @Test
        void should_answer_403_with_the_log_permission_on_the_api_only() {
            // Given
            fixture.givenASession(session -> session);
            givenOnlyReadPermission(RolePermission.API_LOG, API_ID);

            // When
            var response = calls(target -> target);

            // Then
            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
        }

        /** {@code @Permissions} would check the API of the query, and let it stand for the one of the session. */
        @ParameterizedTest
        @ValueSource(strings = { "api", "apiId" })
        void should_not_let_the_api_of_the_query_stand_for_the_one_of_the_session(String parameter) {
            // Given
            fixture.givenASession(session -> session);
            givenTheCallerMayOnlyReadTheSessionsOf("allowed-api");

            // When
            var response = calls(target -> target.queryParam(parameter, "allowed-api"));

            // Then
            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
        }

        @Test
        void should_answer_404_for_an_unknown_session_before_looking_at_the_permission() {
            // Given
            givenTheCallerMayOnlyReadTheSessionsOf("another-api");

            // When
            var response = calls("unknown", target -> target);

            // Then
            assertThat(response.getStatus()).isEqualTo(NOT_FOUND_404);
        }

        @Test
        void should_answer_403_before_looking_at_the_page_size_and_the_positions() {
            // Given
            fixture.givenASession(session -> session);
            givenTheCallerMayOnlyReadTheSessionsOf("another-api");

            // When
            var response = calls(target -> target.queryParam("perPage", 101).queryParam("from", "not-a-position"));

            // Then
            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
        }
    }
}
