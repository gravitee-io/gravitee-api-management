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
import static io.gravitee.common.http.HttpStatusCode.CONFLICT_409;
import static io.gravitee.common.http.HttpStatusCode.CREATED_201;
import static io.gravitee.common.http.HttpStatusCode.FORBIDDEN_403;
import static io.gravitee.common.http.HttpStatusCode.INTERNAL_SERVER_ERROR_500;
import static io.gravitee.common.http.HttpStatusCode.NOT_FOUND_404;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.API_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.DEPLOYMENT_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.NOW;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.TEN_MINUTES;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.USER_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.aClockMovingAtEachReadFrom;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.paths;
import static jakarta.ws.rs.client.Entity.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import fixtures.core.model.ApiFixtures;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.exceptions.ApiNotFoundException;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.Response;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class LiveSessionsResourceTest extends AbstractLiveSessionResourceTest {

    private static String missing(String field) {
        return "Field '" + field + "' is required to start a live session.";
    }

    private void shouldRefuse(Response response, String message) {
        assertThat(response.getStatus()).isEqualTo(BAD_REQUEST_400);
        assertThat(response.readEntity(JsonNode.class).path("message").asText()).isEqualTo(message);
        shouldHaveStartedNothing();
    }

    @Nested
    class StartLiveSession {

        @Test
        void should_answer_201_with_the_session() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenAUser(USER_NAME, "Jane", "Doe");

            // When
            var response = start(aRequest());

            // Then
            assertThat(response.getStatus()).isEqualTo(CREATED_201);
            var stored = fixture.sessions.sessions().getFirst();
            assertThat(response.readEntity(JsonNode.class)).hasToString(
                ("{'id':'%s','apiId':'%s','name':'Slow checkout','createdBy':{'id':'%s','displayName':'Jane Doe'}," +
                    "'createdAt':'2026-11-30T10:15:30.123Z','duration':600000,'includeBodies':true,'deploymentId':'%s'," +
                    "'filters':{'methods':[],'paths':[],'statuses':[]},'status':'RUNNING'}").formatted(
                    stored.id(),
                    API_ID,
                    USER_NAME,
                    DEPLOYMENT_ID
                ).replace('\'', '"')
            );
        }

        @Test
        void should_locate_the_session() {
            // Given
            fixture.givenADeployedApi();

            // When
            var response = start(aRequest());

            // Then
            assertThat(response.getLocation().getPath()).endsWith(contextPath() + "/" + fixture.sessions.sessions().getFirst().id());
        }

        @Test
        void should_start_the_session_in_the_name_of_the_caller() {
            // Given
            fixture.givenADeployedApi();

            // When
            start(aRequest());

            // Then
            assertSoftly(softly -> {
                var session = fixture.sessions.sessions().getFirst();
                softly.assertThat(session.createdBy()).isEqualTo(USER_NAME);
                softly.assertThat(session.deploymentId()).isEqualTo(DEPLOYMENT_ID);
                softly.assertThat(fixture.overlay.published()).containsExactly(session);
                softly.assertThat(fixture.audits.storage()).extracting("user").containsExactly(USER_NAME);
            });
        }

        @Test
        void should_give_each_session_an_id_of_its_own() {
            // Given
            fixture.givenADeployedApi();
            start(aRequestWith("duration", 1));
            givenNow(NOW.plusMillis(1));

            // When
            start(aRequest());

            // Then
            assertThat(fixture.sessions.sessions()).hasSize(2).extracting("id").doesNotHaveDuplicates();
        }

        @Test
        void should_keep_the_id_of_a_creator_who_no_longer_exists() {
            // Given
            fixture.givenADeployedApi();

            // When
            var body = start(aRequest()).readEntity(JsonNode.class);

            // Then
            assertThat(body.get("createdBy")).hasToString("{\"id\":\"" + USER_NAME + "\"}");
        }

        @Test
        void should_name_a_session_without_a_name() {
            // Given
            fixture.givenADeployedApi();

            // When
            var body = start(aRequestWithout("name")).readEntity(JsonNode.class);

            // Then
            assertThat(body.get("name").asText()).isEqualTo("Session 2026-11-30 10:15 UTC");
        }

        @Test
        void should_return_the_filters_but_not_the_environment() {
            // Given
            fixture.givenADeployedApi();

            // When
            var body = start(aRequest()).readEntity(JsonNode.class);

            // Then
            assertThat(body.fieldNames()).toIterable().contains("filters").doesNotContain("environmentId");
        }

        @Test
        void should_answer_201_with_the_filters_sorted_and_each_value_once() {
            // Given
            fixture.givenADeployedApi();

            // When
            var response = start(
                aRequestFiltering(
                    Map.of(
                        "methods",
                        List.of("POST", "GET", "POST"),
                        "paths",
                        List.of("/pets", "/orders", "/admin", "/pets"),
                        "statuses",
                        List.of(502, 500)
                    )
                )
            );

            // Then
            assertThat(response.getStatus()).isEqualTo(CREATED_201);
            assertThat(response.readEntity(JsonNode.class).get("filters")).hasToString(
                "{'methods':['GET','POST'],'paths':['/admin','/orders','/pets'],'statuses':[500,502]}".replace('\'', '"')
            );
        }

        @Test
        void should_keep_a_path_as_written() {
            // Given
            fixture.givenADeployedApi();

            // When
            var body = start(aRequestFiltering("paths", List.of(" /Pets/ "))).readEntity(JsonNode.class);

            // Then
            assertThat(body.at("/filters/paths")).hasToString("[\" /Pets/ \"]");
        }

        static Stream<Arguments> requestsThatFilterNothing() {
            return Stream.of(
                Arguments.of("no filters", aRequest()),
                Arguments.of("null filters", aRequestWith("filters", null)),
                Arguments.of("empty filters", aRequestFiltering(Map.of())),
                Arguments.of("empty lists", aRequestFiltering(Map.of("methods", List.of(), "paths", List.of(), "statuses", List.of()))),
                Arguments.of("a null list", aRequestFiltering("methods", null))
            );
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("requestsThatFilterNothing")
        void should_answer_three_empty_lists_for_a_session_that_filters_nothing(String caseName, Map<String, Object> request) {
            // Given
            fixture.givenADeployedApi();

            // When
            var response = start(request);

            // Then
            assertThat(response.getStatus()).isEqualTo(CREATED_201);
            assertThat(response.readEntity(JsonNode.class).get("filters")).hasToString("{\"methods\":[],\"paths\":[],\"statuses\":[]}");
            assertThat(fixture.sessions.sessions().getFirst().filters()).isEqualTo(LiveSession.Filters.none());
        }
    }

    @Nested
    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    class Refusal {

        static Stream<Arguments> requestsWithoutARequiredField() {
            return Stream.of(
                Arguments.of("no body", json(""), "apiId"),
                Arguments.of("a null body", json("null"), "apiId"),
                Arguments.of("an empty object", json("{}"), "apiId"),
                Arguments.of("no apiId", json(aRequestWithout("apiId")), "apiId"),
                Arguments.of("a null apiId", json(aRequestWith("apiId", null)), "apiId"),
                Arguments.of("an empty apiId", json(aRequestWith("apiId", "")), "apiId"),
                Arguments.of("a blank apiId", json(aRequestWith("apiId", " ")), "apiId"),
                Arguments.of("no includeBodies", json(aRequestWithout("includeBodies")), "includeBodies"),
                Arguments.of("a null includeBodies", json(aRequestWith("includeBodies", null)), "includeBodies")
            );
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("requestsWithoutARequiredField")
        void should_answer_400_naming_the_required_field_that_is_missing(String caseName, Entity<?> body, String field) {
            // Given
            fixture.givenADeployedApi();

            // When
            var response = start(body);

            // Then
            shouldRefuse(response, missing(field));
        }

        static Stream<Arguments> requestsWithAnInvalidDuration() {
            return Stream.of(
                Arguments.of("no duration", aRequestWithout("duration")),
                Arguments.of("a null duration", aRequestWith("duration", null)),
                Arguments.of("zero", aRequestWith("duration", 0)),
                Arguments.of("a negative duration", aRequestWith("duration", -1)),
                Arguments.of("more than the maximum", aRequestWith("duration", 3_600_001))
            );
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("requestsWithAnInvalidDuration")
        void should_answer_400_with_the_maximum_for_an_invalid_duration(String caseName, Map<String, Object> request) {
            // Given
            fixture.givenADeployedApi();

            // When
            var response = start(request);

            // Then
            shouldRefuse(response, "The duration of a live session must be between 1 and 3600000 milliseconds.");
        }

        @ParameterizedTest
        @ValueSource(strings = { "an hour", "9223372036854775808" })
        void should_answer_400_for_a_duration_that_is_not_a_long(String duration) {
            // Given
            fixture.givenADeployedApi();

            // When
            var response = start(aRequestWith("duration", duration));

            // Then
            shouldRefuse(
                response,
                "Cannot deserialize value of type `java.lang.Long` from String \"" + duration + "\": not a valid `java.lang.Long` value"
            );
        }

        @ParameterizedTest
        @ValueSource(strings = { "id", "createdBy", "environmentId" })
        void should_answer_400_for_an_unknown_key(String key) {
            // Given
            fixture.givenADeployedApi();

            // When
            var response = start(aRequestWith(key, Map.of()));

            // Then
            shouldRefuse(response, "Property [" + key + "] is not recognized as a valid property");
        }

        @ParameterizedTest
        @ValueSource(strings = { "method", "pathPrefixes", "keepStatuses", "includeBodies" })
        void should_answer_400_for_an_unknown_key_of_the_filters(String key) {
            // Given
            fixture.givenADeployedApi();

            // When
            var response = start(aRequestFiltering(key, List.of()));

            // Then
            shouldRefuse(response, "Property [" + key + "] is not recognized as a valid property");
        }

        static Stream<Arguments> filtersOfAWrongJsonType() {
            return Stream.of(
                Arguments.of("methods as a string", aRequestWith("filters", Map.of("methods", "GET"))),
                Arguments.of("a status that is not a number", aRequestWith("filters", Map.of("statuses", List.of("abc")))),
                Arguments.of("filters as a list", aRequestWith("filters", List.of()))
            );
        }

        /** Refused by Jackson while it reads the body, so the message is its own. */
        @ParameterizedTest(name = "{0}")
        @MethodSource("filtersOfAWrongJsonType")
        void should_answer_400_for_filters_of_a_wrong_json_type(String caseName, Map<String, Object> request) {
            // Given
            fixture.givenADeployedApi();

            // When
            var response = start(request);

            // Then
            assertThat(response.getStatus()).isEqualTo(BAD_REQUEST_400);
        }

        static Stream<Arguments> requestsWithInvalidFilters() {
            var unknownMethod =
                "A method of the filters of a live session must be one of CONNECT, DELETE, GET, HEAD, OPTIONS, PATCH, POST, PUT, TRACE, OTHER.";
            var blankPath = "A path of the filters of a live session must not be blank.";
            var surrogatePath =
                "A path of the filters of a live session must not contain a character outside the Basic Multilingual Plane, such as an emoji, nor half of a surrogate pair.";
            var statusOutOfRange = "A status of the filters of a live session must be between 100 and 599.";
            return Stream.of(
                Arguments.of("a method in lower case", aRequestFiltering("methods", List.of("get")), unknownMethod),
                Arguments.of("a method the Management API does not name", aRequestFiltering("methods", List.of("PROPFIND")), unknownMethod),
                Arguments.of("a null method", aRequestFiltering("methods", Arrays.asList("GET", null)), unknownMethod),
                Arguments.of("an empty path", aRequestFiltering("paths", List.of("")), blankPath),
                Arguments.of("a blank path", aRequestFiltering("paths", List.of("  ")), blankPath),
                Arguments.of("a null path", aRequestFiltering("paths", Arrays.asList("/pets", null)), blankPath),
                Arguments.of("a path with an emoji", aRequestFiltering("paths", List.of("/\uD83D\uDC1E")), surrogatePath),
                Arguments.of("a path with half a surrogate pair", aRequestFiltering("paths", List.of("/a\ud800b")), surrogatePath),
                Arguments.of(
                    "a path with a line break",
                    aRequestFiltering("paths", List.of("/pets\n/orders")),
                    "A path of the filters of a live session must not contain control characters."
                ),
                Arguments.of(
                    "a path of 257 characters",
                    aRequestFiltering("paths", List.of("/" + "a".repeat(256))),
                    "A path of the filters of a live session must not exceed 256 characters."
                ),
                Arguments.of(
                    "51 paths",
                    aRequestFiltering("paths", paths(51)),
                    "The filters of a live session must not hold more than 50 paths."
                ),
                Arguments.of("a status below 100", aRequestFiltering("statuses", List.of(99)), statusOutOfRange),
                Arguments.of("a status above 599", aRequestFiltering("statuses", List.of(600)), statusOutOfRange),
                Arguments.of("a null status", aRequestFiltering("statuses", Arrays.asList(500, null)), statusOutOfRange)
            );
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("requestsWithInvalidFilters")
        void should_answer_400_naming_the_rule_of_the_filters_it_breaks(String caseName, Map<String, Object> request, String message) {
            // Given
            fixture.givenADeployedApi();

            // When
            var response = start(request);

            // Then
            shouldRefuse(response, message);
        }

        @Test
        void should_answer_400_for_a_name_of_257_characters() {
            // Given
            fixture.givenADeployedApi();

            // When
            var response = start(aRequestWith("name", "a".repeat(257)));

            // Then
            shouldRefuse(response, "The name of a live session must not exceed 256 characters.");
        }

        @Test
        void should_answer_400_for_a_name_with_a_null_character() {
            // Given
            fixture.givenADeployedApi();

            // When
            var response = start(aRequestWith("name", "Slow\u0000checkout"));

            // Then
            shouldRefuse(response, "The name of a live session must not contain control characters.");
        }

        @Test
        void should_answer_400_for_a_name_with_half_a_surrogate_pair() {
            // Given
            fixture.givenADeployedApi();

            // When
            var response = start(aRequestWith("name", "a\ud800b"));

            // Then
            shouldRefuse(response, "The name of a live session must not contain control characters.");
        }

        static Stream<Arguments> apisThatCannotRunASession() {
            return Stream.of(
                Arguments.of("a V2 API", ApiFixtures.aProxyApiV2(), "it is not a V4 API."),
                Arguments.of(
                    "a stopped API",
                    ApiFixtures.aProxyApiV4().toBuilder().lifecycleState(Api.LifecycleState.STOPPED).build(),
                    "it is not started."
                )
            );
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("apisThatCannotRunASession")
        void should_answer_400_for_an_api_that_cannot_run_a_session(String caseName, Api api, String reason) {
            // Given
            fixture.givenADeployedApi(ignored -> api);

            // When
            var response = start(aRequest());

            // Then
            shouldRefuse(response, "API 'api-id' cannot run a live session: " + reason);
        }

        @Test
        void should_answer_500_and_keep_no_session_when_the_publication_fails() {
            // Given
            fixture.givenADeployedApi();
            fixture.overlay.failToPublish(new TechnicalManagementException("publication store unavailable"));

            // When
            var response = start(aRequest());

            // Then
            assertThat(response.getStatus()).isEqualTo(INTERNAL_SERVER_ERROR_500);
            shouldHaveStartedNothing();
        }
    }

    @Nested
    class Access {

        private void givenTheCallerMayOnlyStartASessionOn(String apiId) {
            when(permissionService.hasPermission(any(), any(), any(), any())).thenReturn(false);
            when(
                permissionService.hasPermission(any(), eq(RolePermission.API_LIVE_SESSION), eq(apiId), eq(RolePermissionAction.CREATE))
            ).thenReturn(true);
        }

        /** An organization administrator, for one. */
        private void givenTheCallerHasEveryPermission() {
            when(permissionService.hasPermission(any(), any(), any(), any())).thenReturn(true);
        }

        private void givenTheCallerIsNoOrganizationAdministrator(String unknownApiId) {
            // the real service reads the membership of such a caller on the API, and that read throws for an unknown API
            when(permissionService.hasPermission(any(), any(), eq(unknownApiId), any())).thenThrow(new ApiNotFoundException(unknownApiId));
        }

        @Test
        void should_answer_403_without_the_permission_on_the_api() {
            // Given
            fixture.givenADeployedApi();
            givenTheCallerMayOnlyStartASessionOn("another-api");

            // When
            var response = start(aRequest());

            // Then
            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
            shouldHaveStartedNothing();
        }

        static Stream<Arguments> requestsTheUseCaseRefuses() {
            return Stream.of(
                Arguments.of("no duration", aRequestWithout("duration")),
                Arguments.of("a negative duration", aRequestWith("duration", -1)),
                Arguments.of("more than the maximum", aRequestWith("duration", 3_600_001)),
                Arguments.of("no includeBodies", aRequestWithout("includeBodies")),
                Arguments.of("a name of 257 characters", aRequestWith("name", "a".repeat(257))),
                Arguments.of("a method in lower case", aRequestFiltering("methods", List.of("get"))),
                Arguments.of("a blank path", aRequestFiltering("paths", List.of(" "))),
                Arguments.of("a path with an emoji", aRequestFiltering("paths", List.of("/\uD83D\uDC1E"))),
                Arguments.of("51 paths", aRequestFiltering("paths", paths(51))),
                Arguments.of("a status of 600", aRequestFiltering("statuses", List.of(600)))
            );
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("requestsTheUseCaseRefuses")
        void should_answer_403_without_the_permission_before_looking_at_the_rest_of_the_request(
            String caseName,
            Map<String, Object> request
        ) {
            // Given
            fixture.givenADeployedApi();
            givenTheCallerMayOnlyStartASessionOn("another-api");

            // When
            var response = start(request);

            // Then
            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
            shouldHaveStartedNothing();
        }

        @Test
        void should_answer_400_without_an_api_before_looking_at_the_permission() {
            // Given
            givenTheCallerMayOnlyStartASessionOn("another-api");

            // When
            var response = start(aRequestWithout("apiId"));

            // Then
            shouldRefuse(response, missing("apiId"));
        }

        @Test
        void should_answer_403_with_the_read_permission_only() {
            // Given
            fixture.givenADeployedApi();
            givenOnlyReadPermission(RolePermission.API_LIVE_SESSION, API_ID);

            // When
            var response = start(aRequest());

            // Then
            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
            shouldHaveStartedNothing();
        }

        @Test
        void should_answer_201_with_the_permission_on_the_api() {
            // Given
            fixture.givenADeployedApi();
            givenTheCallerMayOnlyStartASessionOn(API_ID);

            // When
            var response = start(aRequest());

            // Then
            assertThat(response.getStatus()).isEqualTo(CREATED_201);
        }

        /** The permission is the one on the API of the body, whatever the URL names. */
        @Test
        void should_not_let_an_api_of_the_url_open_the_one_of_the_body() {
            // Given
            fixture.givenADeployedApi();
            givenTheCallerMayOnlyStartASessionOn("allowed-api");

            // When
            var response = rootTarget().queryParam("apiId", "allowed-api").request().post(json(aRequest()));

            // Then
            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
            shouldHaveStartedNothing();
        }

        @Test
        void should_not_let_an_api_of_the_url_close_the_one_of_the_body() {
            // Given
            fixture.givenADeployedApi();
            givenTheCallerMayOnlyStartASessionOn(API_ID);

            // When
            var response = rootTarget().queryParam("apiId", "forbidden-api").request().post(json(aRequest()));

            // Then
            assertThat(response.getStatus()).isEqualTo(CREATED_201);
            assertThat(fixture.sessions.sessions()).extracting("apiId").containsExactly(API_ID);
        }

        @Test
        void should_not_take_the_api_of_the_url_for_the_one_the_body_lacks() {
            // Given
            fixture.givenADeployedApi();

            // When
            var response = rootTarget().queryParam("apiId", API_ID).request().post(json(aRequestWithout("apiId")));

            // Then
            shouldRefuse(response, missing("apiId"));
        }

        @Test
        void should_answer_404_for_an_api_of_another_environment_even_with_every_permission() {
            // Given
            fixture.givenADeployedApiOfAnotherEnvironment();
            givenTheCallerHasEveryPermission();

            // When
            var response = start(aRequest());

            // Then
            assertThat(response.getStatus()).isEqualTo(NOT_FOUND_404);
            shouldHaveStartedNothing();
        }

        @Test
        void should_answer_404_for_an_unknown_api_to_a_caller_who_is_no_organization_administrator() {
            // Given
            givenTheCallerIsNoOrganizationAdministrator("unknown");

            // When
            var response = start(aRequestWith("apiId", "unknown"));

            // Then
            assertThat(response.getStatus()).isEqualTo(NOT_FOUND_404);
            shouldHaveStartedNothing();
        }

        @Test
        void should_answer_404_for_an_api_that_does_not_exist() {
            // When
            var response = start(aRequestWith("apiId", "unknown"));

            // Then
            assertThat(response.getStatus()).isEqualTo(NOT_FOUND_404);
        }
    }

    @Nested
    class Conflict {

        @Test
        void should_answer_409_with_the_running_session() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenAUser(USER_ID, "Jane", "Doe");
            fixture.givenAStartedSession();

            // When
            var response = start(aRequest());

            // Then
            assertThat(response.getStatus()).isEqualTo(CONFLICT_409);
            assertThat(response.readEntity(JsonNode.class)).hasToString(
                ("{'message':'A live session is already running on API \\u0027api-id\\u0027.','http_status':409,'session':" +
                    "{'id':'session-id','apiId':'api-id','name':'Slow checkout','createdBy':{'id':'user-id','displayName':'Jane Doe'}," +
                    "'createdAt':'2026-11-30T10:15:30.123Z','duration':600000,'includeBodies':true,'deploymentId':'deployment-id'," +
                    "'filters':{'methods':[],'paths':[],'statuses':[]},'status':'RUNNING'}}").replace('\'', '"').replace("\\u0027", "'")
            );
        }

        @Test
        void should_answer_409_with_the_filters_of_the_running_session() {
            // Given
            fixture.givenADeployedApi();
            start(aRequestFiltering(Map.of("methods", List.of("POST", "GET"), "statuses", List.of(502, 500))));

            // When
            var response = start(aRequest());

            // Then
            assertThat(response.getStatus()).isEqualTo(CONFLICT_409);
            assertThat(response.readEntity(JsonNode.class).at("/session/filters")).hasToString(
                "{'methods':['GET','POST'],'paths':[],'statuses':[500,502]}".replace('\'', '"')
            );
        }

        @Test
        void should_answer_the_same_session_as_the_start_did() {
            // Given
            fixture.givenADeployedApi();
            var started = start(aRequest()).readEntity(JsonNode.class);

            // When
            var refused = start(aRequest()).readEntity(JsonNode.class);

            // Then
            assertThat(refused.get("session")).isEqualTo(started);
        }

        @Test
        void should_answer_201_at_the_end_of_the_first_session() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenAStartedSession();
            givenNow(NOW.plusMillis(TEN_MINUTES));

            // When
            var response = start(aRequest());

            // Then
            assertThat(response.getStatus()).isEqualTo(CREATED_201);
        }

        @Test
        void should_answer_409_one_millisecond_before_the_end_of_the_first_session() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenAStartedSession();
            givenNow(NOW.plusMillis(TEN_MINUTES - 1));

            // When
            var response = start(aRequest());

            // Then
            assertThat(response.getStatus()).isEqualTo(CONFLICT_409);
        }

        /** The clock passes the end of the running session between the decision of the conflict and its answer. */
        @Test
        void should_answer_the_running_session_with_the_status_it_had_when_the_conflict_was_decided() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenAStartedSession();
            TimeProvider.overrideClock(aClockMovingAtEachReadFrom(NOW.plusMillis(TEN_MINUTES - 1)));

            // When
            var response = start(aRequest());

            // Then
            assertThat(response.getStatus()).isEqualTo(CONFLICT_409);
            assertThat(response.readEntity(JsonNode.class).at("/session/status").asText()).isEqualTo("RUNNING");
        }

        @Test
        void should_answer_201_once_the_first_session_is_stopped() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenASession(session -> session.stoppedAt(NOW).stoppedBy(USER_ID));

            // When
            var response = start(aRequest());

            // Then
            assertThat(response.getStatus()).isEqualTo(CREATED_201);
        }
    }
}
