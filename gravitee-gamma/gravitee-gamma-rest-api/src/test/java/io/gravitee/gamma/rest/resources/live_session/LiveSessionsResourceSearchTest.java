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
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.SESSION_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.TEN_MINUTES;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.USER_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.aClockMovingAtEachReadFrom;
import static io.gravitee.gamma.rest.core.live_session.model.LiveSession.MAX_NAME_LENGTH;
import static jakarta.ws.rs.client.Entity.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.client.WebTarget;
import jakarta.ws.rs.core.Response;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class LiveSessionsResourceSearchTest extends AbstractLiveSessionResourceTest {

    private static final String MISSING_API = "'apiId' is required to read the live sessions of an API.";
    private static final String INVALID_STATUS = "A status of a live session must be one of RUNNING, STOPPED, EXPIRED.";
    private static final String OTHER_USER_ID = "other-user-id";

    private Response search(Map<String, Object> filters) {
        return search(target -> target, json(filters));
    }

    private Response search(int page, int perPage, Map<String, Object> filters) {
        return search(target -> target.queryParam("page", page).queryParam("perPage", perPage), json(filters));
    }

    private Response search(UnaryOperator<WebTarget> query, Entity<?> body) {
        return query.apply(rootTarget("_search")).request().post(body);
    }

    private static Map<String, Object> aSearch() {
        return new HashMap<>(Map.of("apiId", API_ID));
    }

    private static Map<String, Object> aSearchWith(String filter, Object value) {
        var search = aSearch();
        search.put(filter, value);
        return search;
    }

    private static List<String> ids(JsonNode body) {
        return StreamSupport.stream(body.get("data").spliterator(), false)
            .map(session -> session.get("id").asText())
            .toList();
    }

    private static void shouldRefuse(Response response, int status, String message) {
        assertThat(response.getStatus()).isEqualTo(status);
        var body = response.readEntity(JsonNode.class);
        assertSoftly(softly -> {
            softly.assertThat(body.path("message").asText()).isEqualTo(message);
            softly.assertThat(body.path("http_status").asInt()).isEqualTo(status);
        });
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
    class Sessions {

        @Test
        void should_answer_200_with_the_sessions_and_the_pagination() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenAUser(USER_ID, "Jane", "Doe");
            fixture.givenASession(session -> session.id("stopped").stoppedAt(NOW.plusMillis(1)).stoppedBy("unknown-user"));

            // When
            var response = search(aSearch());

            // Then
            assertThat(response.getStatus()).isEqualTo(OK_200);
            assertThat(response.readEntity(JsonNode.class)).hasToString(
                ("{'data':[{'id':'stopped','apiId':'api-id','name':'Slow checkout','createdBy':{'id':'user-id','displayName':'Jane Doe'}," +
                    "'createdAt':'2026-11-30T10:15:30.123Z','duration':600000,'includeBodies':true,'deploymentId':'deployment-id'," +
                    "'filters':{'methods':[],'paths':[],'statuses':[]},'stoppedAt':'2026-11-30T10:15:30.124Z','stoppedBy':{'id':'unknown-user'}," +
                    "'status':'STOPPED'}]," +
                    "'pagination':{'totalCount':1,'page':1,'perPage':10,'pageCount':1,'pageItemsCount':1}}").replace('\'', '"')
            );
        }

        @Test
        void should_answer_the_running_session_alone_for_the_running_status() {
            // Given
            fixture.givenADeployedApi();
            givenOneSessionOfEachStatus();

            // When
            var body = search(aSearchWith("statuses", List.of("RUNNING"))).readEntity(JsonNode.class);

            // Then
            assertThat(body.get("data").findValuesAsText("status")).containsExactly("RUNNING");
            assertThat(body.at("/pagination/totalCount").asLong()).isOne();
        }

        @Test
        void should_answer_an_empty_page_for_the_running_status_when_none_runs() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenASession(session -> session.stoppedAt(NOW).stoppedBy(USER_ID));

            // When
            var body = search(aSearchWith("statuses", List.of("RUNNING"))).readEntity(JsonNode.class);

            // Then
            assertThat(body).hasToString(
                "{\"data\":[],\"pagination\":{\"totalCount\":0,\"page\":1,\"perPage\":10,\"pageCount\":0,\"pageItemsCount\":0}}"
            );
        }

        /** Ten sessions ended one after the other, alternately stopped and expired, then one that runs. */
        @Test
        void should_answer_the_ended_sessions_on_one_page_counted_without_the_running_one() {
            // Given
            fixture.givenADeployedApi();
            IntStream.rangeClosed(1, 10).forEach(i ->
                fixture.givenASession(session -> {
                    var ended = session.id("ended-" + i).createdAt(NOW.minusMillis((11 - i) * TEN_MINUTES));
                    return i % 2 == 0 ? ended.stoppedAt(NOW.minusMillis((11 - i) * TEN_MINUTES - 1)).stoppedBy(USER_ID) : ended;
                })
            );
            fixture.givenASession(session -> session.id("running").createdAt(NOW));

            // When
            var body = search(1, 10, aSearchWith("statuses", List.of("STOPPED", "EXPIRED"))).readEntity(JsonNode.class);

            // Then
            assertThat(body.get("pagination")).hasToString(
                "{\"totalCount\":10,\"page\":1,\"perPage\":10,\"pageCount\":1,\"pageItemsCount\":10}"
            );
            assertThat(ids(body)).doesNotContain("running");
        }

        @ParameterizedTest(name = "{1} at {0} ms")
        @CsvSource({ "599999, RUNNING", "600000, EXPIRED" })
        void should_keep_a_session_by_its_status_at_the_instant_of_the_search_without_storing_it(long sinceStart, String status) {
            // Given
            fixture.givenADeployedApi();
            var session = fixture.givenASession(builder -> builder.createdAt(NOW));
            givenNow(NOW.plusMillis(sinceStart));

            // When
            var body = search(aSearchWith("statuses", List.of(status))).readEntity(JsonNode.class);

            // Then
            assertThat(body.get("data").findValuesAsText("status")).containsExactly(status);
            assertThat(fixture.sessions.sessions()).containsExactly(session);
        }

        /** The answer is built at the instant of the search: a second read of the clock would answer the session as expired. */
        @Test
        void should_answer_a_session_kept_as_running_as_running() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenASession(builder -> builder.createdAt(NOW));
            TimeProvider.overrideClock(aClockMovingAtEachReadFrom(NOW.plusMillis(TEN_MINUTES - 1)));

            // When
            var body = search(aSearchWith("statuses", List.of("RUNNING"))).readEntity(JsonNode.class);

            // Then
            assertThat(body.get("data").findValuesAsText("status")).containsExactly("RUNNING");
        }

        @ParameterizedTest(name = "{1} at {0} ms")
        @CsvSource({ "599999, RUNNING, 409", "600000, EXPIRED, 201" })
        void should_agree_with_the_start_on_whether_a_session_runs(long sinceStart, String status, int startStatus) {
            // Given
            fixture.givenADeployedApi();
            fixture.givenASession(builder -> builder.createdAt(NOW));
            givenNow(NOW.plusMillis(sinceStart));

            // When
            var found = search(aSearchWith("statuses", List.of(status))).readEntity(JsonNode.class);
            var start = start(aRequestWith("name", "Another session"));

            // Then
            assertSoftly(softly -> {
                softly.assertThat(ids(found)).as("kept by the filter").containsExactly(SESSION_ID);
                softly.assertThat(found.get("data").findValuesAsText("status")).as("answered").containsExactly(status);
                softly.assertThat(start.getStatus()).as("start").isEqualTo(startStatus);
            });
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
            var body = search(aSearchWith("q", "CHECK")).readEntity(JsonNode.class);

            // Then
            assertThat(ids(body)).containsExactly("checkout");
        }

        @Test
        void should_search_the_sessions_created_by_one_user() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenASession(session -> session.id("mine").createdBy(USER_ID));
            fixture.givenASession(session -> session.id("theirs").createdBy(OTHER_USER_ID));

            // When
            var body = search(aSearchWith("createdBy", USER_ID)).readEntity(JsonNode.class);

            // Then
            assertThat(ids(body)).containsExactly("mine");
        }

        @Test
        void should_search_the_sessions_stopped_by_one_user() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenASession(session -> session.id("mine").stoppedAt(NOW).stoppedBy(USER_ID));
            fixture.givenASession(session -> session.id("theirs").stoppedAt(NOW).stoppedBy(OTHER_USER_ID));

            // When
            var body = search(aSearchWith("stoppedBy", USER_ID)).readEntity(JsonNode.class);

            // Then
            assertThat(ids(body)).containsExactly("mine");
        }

        @Test
        void should_search_the_sessions_whose_name_creator_and_stopper_all_match() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenASession(session -> session.id("kept").name("Slow checkout").stoppedAt(NOW).stoppedBy(USER_ID));
            fixture.givenASession(session -> session.id("other-name").name("Login").stoppedAt(NOW).stoppedBy(USER_ID));
            fixture.givenASession(session -> session.id("other-creator").createdBy(OTHER_USER_ID).stoppedAt(NOW).stoppedBy(USER_ID));
            fixture.givenASession(session -> session.id("other-stopper").stoppedAt(NOW).stoppedBy(OTHER_USER_ID));
            var filters = aSearch();
            filters.putAll(Map.of("q", "checkout", "createdBy", USER_ID, "stoppedBy", USER_ID));

            // When
            var body = search(filters).readEntity(JsonNode.class);

            // Then
            assertThat(ids(body)).containsExactly("kept");
        }

        @Test
        void should_answer_without_filter_what_the_list_answers() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenSessions(3);
            var listed = rootTarget().queryParam("apiId", API_ID).queryParam("page", 2).queryParam("perPage", 2).request().get();

            // When
            var found = search(2, 2, aSearch());

            // Then
            assertThat(found.readEntity(JsonNode.class)).isEqualTo(listed.readEntity(JsonNode.class));
        }
    }

    @Nested
    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    class Refusal {

        static Stream<Arguments> invalidStatuses() {
            return Stream.of(
                Arguments.of("in lower case", List.of("running")),
                Arguments.of("a status of another rule", List.of("ENDED")),
                Arguments.of("an empty string", List.of("")),
                Arguments.of("a null", Arrays.asList((String) null))
            );
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("invalidStatuses")
        void should_answer_400_naming_the_three_statuses_for_an_unknown_one(String caseName, List<String> statuses) {
            // Given
            fixture.givenADeployedApi();

            // When
            var response = search(aSearchWith("statuses", statuses));

            // Then
            shouldRefuse(response, BAD_REQUEST_400, INVALID_STATUS);
        }

        @ParameterizedTest
        @ValueSource(strings = { "status", "query", "name" })
        void should_answer_400_for_an_unknown_key(String key) {
            // Given
            fixture.givenADeployedApi();

            // When
            var response = search(aSearchWith(key, "RUNNING"));

            // Then
            shouldRefuse(response, BAD_REQUEST_400, "Property [" + key + "] is not recognized as a valid property");
        }

        @ParameterizedTest
        @ValueSource(strings = { "apiId", "q", "createdBy", "stoppedBy" })
        void should_answer_400_for_an_operator_object_in_a_text_filter_without_searching(String filter) {
            // Given
            fixture.givenADeployedApi();

            // When
            var response = search(aSearchWith(filter, Map.of("$ne", "")));

            // Then
            assertThat(response.getStatus()).isEqualTo(BAD_REQUEST_400);
            assertThat(fixture.sessions.searches()).isEmpty();
        }

        @Test
        void should_answer_400_for_a_text_longer_than_the_longest_name() {
            // Given
            fixture.givenADeployedApi();

            // When
            var response = search(aSearchWith("q", "x".repeat(MAX_NAME_LENGTH + 1)));

            // Then
            shouldRefuse(response, BAD_REQUEST_400, "The text searched in the name of a live session must not exceed 256 characters.");
        }

        static Stream<Arguments> missingApis() {
            return Stream.of(
                Arguments.of("no body", json("")),
                Arguments.of("a null body", json("null")),
                Arguments.of("an empty object", json("{}")),
                Arguments.of("an empty apiId", json(Map.of("apiId", ""))),
                Arguments.of("a blank apiId", json(Map.of("apiId", " ")))
            );
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("missingApis")
        void should_answer_400_without_an_api(String caseName, Entity<?> body) {
            // Given
            fixture.givenADeployedApi();

            // When
            var response = search(target -> target, body);

            // Then
            shouldRefuse(response, BAD_REQUEST_400, MISSING_API);
        }

        static Stream<Arguments> invalidPaginations() {
            var page = "'page' must be at least 1.";
            var perPage = "'perPage' must be between 1 and 100.";
            var range = "The page is out of range: (page - 1) * perPage must not exceed 2147483647.";
            return Stream.of(
                Arguments.of("a page 0", 0, 10, page),
                Arguments.of("a negative page", -1, 10, page),
                Arguments.of("no item per page", 1, 0, perPage),
                Arguments.of("a negative page size", 1, -1, perPage),
                Arguments.of("a page size above the maximum", 1, 101, perPage),
                Arguments.of("an offset an int cannot hold", 21_474_838, 100, range)
            );
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("invalidPaginations")
        void should_answer_400_for_an_invalid_pagination(String caseName, int page, int perPage, String message) {
            // Given
            fixture.givenADeployedApi();

            // When
            var response = search(page, perPage, aSearch());

            // Then
            shouldRefuse(response, BAD_REQUEST_400, message);
        }

        @ParameterizedTest
        @CsvSource({ "page", "perPage" })
        void should_answer_400_for_a_number_that_is_not_one(String parameter) {
            // Given
            fixture.givenADeployedApi();

            // When
            var response = search(target -> target.queryParam(parameter, "abc"), json(aSearch()));

            // Then
            shouldRefuse(response, BAD_REQUEST_400, "Query parameter " + parameter + " does not have a valid format");
        }
    }

    @Nested
    class Access {

        private void givenTheCallerMayOnlyReadTheSessionsOf(String apiId) {
            givenOnlyReadPermission(RolePermission.API_LIVE_SESSION, apiId);
        }

        @Test
        void should_answer_200_with_the_read_permission_on_the_api() {
            // Given
            fixture.givenADeployedApi();
            givenTheCallerMayOnlyReadTheSessionsOf(API_ID);

            // When
            var response = search(aSearch());

            // Then
            assertThat(response.getStatus()).isEqualTo(OK_200);
        }

        @Test
        void should_answer_403_without_the_permission_on_the_api() {
            // Given
            fixture.givenADeployedApi();
            givenTheCallerMayOnlyReadTheSessionsOf("another-api");

            // When
            var response = search(aSearch());

            // Then
            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
        }

        @Test
        void should_answer_403_with_the_create_permission_only() {
            // Given
            fixture.givenADeployedApi();
            when(permissionService.hasPermission(any(), any(), any(), any())).thenReturn(false);
            when(
                permissionService.hasPermission(any(), eq(RolePermission.API_LIVE_SESSION), eq(API_ID), eq(RolePermissionAction.CREATE))
            ).thenReturn(true);

            // When
            var response = search(aSearch());

            // Then
            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
        }

        /** {@code @Permissions} would read an API of the query string, and let its sessions stand for those of the body. */
        @ParameterizedTest
        @ValueSource(strings = { "api", "apiId" })
        void should_not_let_an_api_of_the_url_open_the_one_of_the_body(String parameter) {
            // Given
            fixture.givenADeployedApi();
            givenTheCallerMayOnlyReadTheSessionsOf("allowed-api");

            // When
            var response = search(target -> target.queryParam(parameter, "allowed-api"), json(aSearch()));

            // Then
            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
        }

        @Test
        void should_answer_400_without_an_api_before_looking_at_the_permission() {
            // Given
            givenTheCallerMayOnlyReadTheSessionsOf("another-api");

            // When
            var response = search(Map.of("statuses", List.of("ENDED")));

            // Then
            shouldRefuse(response, BAD_REQUEST_400, MISSING_API);
        }

        @Test
        void should_answer_403_without_the_permission_before_looking_at_the_pagination() {
            // Given
            fixture.givenADeployedApi();
            givenTheCallerMayOnlyReadTheSessionsOf("another-api");

            // When
            var response = search(0, 0, aSearch());

            // Then
            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
        }

        @Test
        void should_answer_403_without_the_permission_before_looking_at_the_statuses() {
            // Given
            fixture.givenADeployedApi();
            givenTheCallerMayOnlyReadTheSessionsOf("another-api");

            // When
            var response = search(aSearchWith("statuses", List.of("ENDED")));

            // Then
            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
        }

        @Test
        void should_answer_403_without_the_permission_before_looking_for_the_api() {
            // Given
            fixture.givenADeployedApiOfAnotherEnvironment();
            givenTheCallerMayOnlyReadTheSessionsOf("another-api");

            // When
            var response = search(aSearch());

            // Then
            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
        }

        @Test
        void should_answer_400_for_the_pagination_before_looking_for_the_api() {
            // When
            var response = search(0, 10, Map.of("apiId", "unknown"));

            // Then
            assertThat(response.getStatus()).isEqualTo(BAD_REQUEST_400);
        }

        @Test
        void should_answer_400_for_the_statuses_before_looking_for_the_api() {
            // When
            var response = search(Map.of("apiId", "unknown", "statuses", List.of("ENDED")));

            // Then
            shouldRefuse(response, BAD_REQUEST_400, INVALID_STATUS);
        }

        @Test
        void should_answer_404_for_an_api_that_does_not_exist() {
            // When
            var response = search(Map.of("apiId", "unknown"));

            // Then
            assertThat(response.getStatus()).isEqualTo(NOT_FOUND_404);
        }

        @Test
        void should_answer_404_for_an_api_of_another_environment_even_with_every_permission() {
            // Given
            fixture.givenADeployedApiOfAnotherEnvironment();
            fixture.givenASession(session -> session);
            when(permissionService.hasPermission(any(), any(), any(), any())).thenReturn(true);

            // When
            var response = search(aSearch());

            // Then
            assertThat(response.getStatus()).isEqualTo(NOT_FOUND_404);
        }
    }
}
