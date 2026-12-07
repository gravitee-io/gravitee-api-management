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
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.TEN_MINUTES;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.USER_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import jakarta.ws.rs.client.WebTarget;
import jakarta.ws.rs.core.Response;
import java.util.List;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

class LiveSessionsResourceListTest extends AbstractLiveSessionResourceTest {

    private static final String MISSING_API = "'apiId' is required to list the live sessions of an API.";

    private Response list(UnaryOperator<WebTarget> query) {
        return query.apply(rootTarget()).request().get();
    }

    private Response listSessions() {
        return list(target -> target.queryParam("apiId", API_ID));
    }

    private Response listSessions(int page, int perPage) {
        return list(target -> target.queryParam("apiId", API_ID).queryParam("page", page).queryParam("perPage", perPage));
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

    @Nested
    class Sessions {

        @Test
        void should_answer_200_with_the_sessions_and_the_pagination() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenAUser(USER_ID, "Jane", "Doe");
            fixture.givenASession(session -> session.id("stopped").stoppedAt(NOW.plusMillis(1)).stoppedBy("unknown-user"));

            // When
            var response = listSessions();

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
        void should_list_the_running_session_first_then_the_stopped_and_the_expired_ones() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenASession(session -> session.id("expired").createdAt(NOW.minusMillis(3 * TEN_MINUTES)));
            fixture.givenASession(session -> session.id("running").createdAt(NOW));
            fixture.givenASession(session ->
                session.id("stopped").createdAt(NOW.minusMillis(2 * TEN_MINUTES)).stoppedAt(NOW.minusMillis(TEN_MINUTES)).stoppedBy(USER_ID)
            );

            // When
            var body = listSessions().readEntity(JsonNode.class);

            // Then
            assertThat(ids(body)).containsExactly("running", "stopped", "expired");
            assertThat(body.get("data").findValuesAsText("stoppedAt")).containsExactly("2026-11-30T10:05:30.123Z");
            assertThat(body.at("/data/1").has("stoppedAt")).isTrue();
        }

        @Test
        void should_answer_the_status_of_each_session_at_the_instant_of_the_list() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenASession(session -> session.id("expired").createdAt(NOW.minusMillis(3 * TEN_MINUTES)));
            fixture.givenASession(session -> session.id("running").createdAt(NOW));
            fixture.givenASession(session ->
                session.id("stopped").createdAt(NOW.minusMillis(2 * TEN_MINUTES)).stoppedAt(NOW.minusMillis(TEN_MINUTES)).stoppedBy(USER_ID)
            );

            // When
            var body = listSessions().readEntity(JsonNode.class);

            // Then
            assertThat(body.get("data").findValuesAsText("status")).containsExactly("RUNNING", "STOPPED", "EXPIRED");
        }

        @Test
        void should_list_the_filters_of_a_session_sorted() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenASession(session -> session.filters(new LiveSession.Filters(Set.of(), Set.of(), Set.of(504, 500, 502))));

            // When
            var body = listSessions().readEntity(JsonNode.class);

            // Then
            assertThat(body.at("/data/0/filters")).hasToString("{\"methods\":[],\"paths\":[],\"statuses\":[500,502,504]}");
        }

        @Test
        void should_list_a_session_the_start_answered() {
            // Given
            fixture.givenADeployedApi();
            var started = start(aRequest()).readEntity(JsonNode.class);

            // When
            var body = listSessions().readEntity(JsonNode.class);

            // Then
            assertThat(body.at("/data/0")).isEqualTo(started);
        }

        @Test
        void should_not_list_the_sessions_of_another_api() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenASession(session -> session.id("listed"));
            fixture.givenASession(session -> session.id("of-another-api").apiId("another-api"));

            // When
            var body = listSessions().readEntity(JsonNode.class);

            // Then
            assertThat(ids(body)).containsExactly("listed");
            assertThat(body.at("/pagination/totalCount").asInt()).isOne();
        }

        @Test
        void should_keep_the_name_of_a_deleted_user() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenADeletedUser(USER_ID, "Jane", "Doe");
            fixture.givenASession(session -> session);

            // When
            var body = listSessions().readEntity(JsonNode.class);

            // Then
            assertThat(body.at("/data/0/createdBy")).hasToString("{\"id\":\"user-id\",\"displayName\":\"Jane Doe\"}");
        }

        @Test
        void should_read_the_users_of_the_page_once() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenSessions(12);

            // When
            listSessions();

            // Then
            assertThat(fixture.userReads).hasSize(1);
        }
    }

    @Nested
    class Pages {

        @ParameterizedTest(name = "page {0}")
        @CsvSource({ "1, 10", "2, 2", "3, 0" })
        void should_answer_the_page_asked_for_and_the_true_total(int page, int expectedSize) {
            // Given
            fixture.givenADeployedApi();
            fixture.givenSessions(12);

            // When
            var response = listSessions(page, 10);

            // Then
            assertThat(response.getStatus()).isEqualTo(OK_200);
            var body = response.readEntity(JsonNode.class);
            assertThat(body.get("data")).hasSize(expectedSize);
            assertThat(body.get("pagination")).hasToString(
                "{\"totalCount\":12,\"page\":%d,\"perPage\":10,\"pageCount\":2,\"pageItemsCount\":%d}".formatted(page, expectedSize)
            );
        }

        @Test
        void should_answer_ten_sessions_of_the_first_page_by_default() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenSessions(12);

            // When
            var body = listSessions().readEntity(JsonNode.class);

            // Then
            assertThat(body.get("data")).hasSize(10);
            assertThat(body.at("/pagination/page").asInt()).isOne();
            assertThat(body.at("/pagination/perPage").asInt()).isEqualTo(10);
        }

        @Test
        void should_answer_the_latest_session_only_when_asked_for_one() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenSessions(12);

            // When
            var body = listSessions(1, 1).readEntity(JsonNode.class);

            // Then
            assertThat(ids(body)).containsExactly("session-12");
        }

        @Test
        void should_answer_an_empty_page_for_an_api_without_session() {
            // Given
            fixture.givenADeployedApi();

            // When
            var body = listSessions().readEntity(JsonNode.class);

            // Then
            assertThat(body).hasToString(
                "{\"data\":[],\"pagination\":{\"totalCount\":0,\"page\":1,\"perPage\":10,\"pageCount\":0,\"pageItemsCount\":0}}"
            );
        }
    }

    @Nested
    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    class Refusal {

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
            var response = listSessions(page, perPage);

            // Then
            shouldRefuse(response, BAD_REQUEST_400, message);
        }

        static Stream<Arguments> missingApis() {
            return Stream.of(
                Arguments.of("no apiId", (UnaryOperator<WebTarget>) target -> target),
                Arguments.of("an empty apiId", (UnaryOperator<WebTarget>) target -> target.queryParam("apiId", "")),
                Arguments.of("a blank apiId", (UnaryOperator<WebTarget>) target -> target.queryParam("apiId", "%20")),
                Arguments.of("the api parameter only", (UnaryOperator<WebTarget>) target -> target.queryParam("api", API_ID))
            );
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("missingApis")
        void should_answer_400_without_an_api(String caseName, UnaryOperator<WebTarget> query) {
            // Given
            fixture.givenADeployedApi();

            // When
            var response = list(query);

            // Then
            shouldRefuse(response, BAD_REQUEST_400, MISSING_API);
        }

        @ParameterizedTest
        @CsvSource({ "page", "perPage" })
        void should_answer_400_for_a_number_that_is_not_one(String parameter) {
            // Given
            fixture.givenADeployedApi();

            // When
            var response = list(target -> target.queryParam("apiId", API_ID).queryParam(parameter, "abc"));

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
            var response = listSessions();

            // Then
            assertThat(response.getStatus()).isEqualTo(OK_200);
        }

        @Test
        void should_answer_403_without_the_permission_on_the_api() {
            // Given
            fixture.givenADeployedApi();
            givenTheCallerMayOnlyReadTheSessionsOf("another-api");

            // When
            var response = listSessions();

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
            var response = listSessions();

            // Then
            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
        }

        /** {@code @Permissions} would look at {@code api} first, and let its sessions stand for those of {@code apiId}. */
        @Test
        void should_not_let_the_api_parameter_open_the_one_of_apiId() {
            // Given
            fixture.givenADeployedApi();
            givenTheCallerMayOnlyReadTheSessionsOf("allowed-api");

            // When
            var response = list(target -> target.queryParam("api", "allowed-api").queryParam("apiId", API_ID));

            // Then
            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
        }

        @Test
        void should_answer_400_without_an_api_before_looking_at_the_permission() {
            // Given
            givenTheCallerMayOnlyReadTheSessionsOf("another-api");

            // When
            var response = list(target -> target.queryParam("page", 0));

            // Then
            shouldRefuse(response, BAD_REQUEST_400, MISSING_API);
        }

        @Test
        void should_answer_403_without_the_permission_before_looking_at_the_pagination() {
            // Given
            fixture.givenADeployedApi();
            givenTheCallerMayOnlyReadTheSessionsOf("another-api");

            // When
            var response = listSessions(0, 0);

            // Then
            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
        }

        @Test
        void should_answer_403_without_the_permission_before_looking_for_the_api() {
            // Given
            fixture.givenADeployedApiOfAnotherEnvironment();
            givenTheCallerMayOnlyReadTheSessionsOf("another-api");

            // When
            var response = listSessions();

            // Then
            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
        }

        @Test
        void should_answer_400_for_the_pagination_before_looking_for_the_api() {
            // When
            var response = list(target -> target.queryParam("apiId", "unknown").queryParam("page", 0));

            // Then
            assertThat(response.getStatus()).isEqualTo(BAD_REQUEST_400);
        }

        @Test
        void should_answer_404_for_an_api_that_does_not_exist() {
            // When
            var response = list(target -> target.queryParam("apiId", "unknown"));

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
            var response = listSessions();

            // Then
            assertThat(response.getStatus()).isEqualTo(NOT_FOUND_404);
        }
    }
}
