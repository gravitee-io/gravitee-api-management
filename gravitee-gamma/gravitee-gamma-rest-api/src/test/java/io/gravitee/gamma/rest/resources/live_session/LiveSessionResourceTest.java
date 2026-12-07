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

import static io.gravitee.common.http.HttpStatusCode.FORBIDDEN_403;
import static io.gravitee.common.http.HttpStatusCode.NOT_FOUND_404;
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.API_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.ENVIRONMENT_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.NOW;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.SESSION_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.TEN_MINUTES;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.USER_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import io.gravitee.rest.api.model.EnvironmentEntity;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.exceptions.ApiNotFoundException;
import jakarta.ws.rs.core.Response;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class LiveSessionResourceTest extends AbstractLiveSessionResourceTest {

    private static final String ANOTHER_ENVIRONMENT = "another-environment";

    private String environmentOfTheUrl = ENVIRONMENT_ID;

    @Override
    protected String contextPath() {
        return "/organizations/" + ORGANIZATION + "/environments/" + environmentOfTheUrl + "/live-sessions";
    }

    @AfterEach
    void resetTheUrl() {
        environmentOfTheUrl = ENVIRONMENT_ID;
    }

    private Response get(String sessionId) {
        return rootTarget(sessionId).request().get();
    }

    private void givenTheCallerMayOnlyReadTheSessionsOf(String apiId) {
        givenOnlyReadPermission(RolePermission.API_LIVE_SESSION, apiId);
    }

    private static void shouldNotBeFound(Response response, String sessionId) {
        assertThat(response.getStatus()).isEqualTo(NOT_FOUND_404);
        var body = response.readEntity(JsonNode.class);
        assertSoftly(softly -> {
            softly.assertThat(body.path("message").asText()).isEqualTo("Live session '" + sessionId + "' not found");
            softly.assertThat(body.path("http_status").asInt()).isEqualTo(NOT_FOUND_404);
        });
    }

    @Nested
    class Session {

        @Test
        void should_answer_200_with_a_session_never_stopped() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenAUser(USER_ID, "Jane", "Doe");
            fixture.givenASession(session -> session);

            // When
            var response = get(SESSION_ID);

            // Then
            assertThat(response.getStatus()).isEqualTo(OK_200);
            assertThat(response.readEntity(JsonNode.class)).hasToString(
                ("{'id':'session-id','apiId':'api-id','name':'Slow checkout','createdBy':{'id':'user-id','displayName':'Jane Doe'}," +
                    "'createdAt':'2026-11-30T10:15:30.123Z','duration':600000,'includeBodies':true,'deploymentId':'deployment-id'," +
                    "'filters':{'methods':[],'paths':[],'statuses':[]},'status':'RUNNING'}").replace('\'', '"')
            );
        }

        @Test
        void should_answer_when_and_by_whom_a_session_was_stopped() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenAUser("stopper-id", "John", "Smith");
            fixture.givenASession(session -> session.stoppedAt(NOW.plusMillis(1)).stoppedBy("stopper-id"));

            // When
            var body = get(SESSION_ID).readEntity(JsonNode.class);

            // Then
            assertSoftly(softly -> {
                softly.assertThat(body.path("stoppedAt").asText()).isEqualTo("2026-11-30T10:15:30.124Z");
                softly.assertThat(body.path("stoppedBy")).hasToString("{\"id\":\"stopper-id\",\"displayName\":\"John Smith\"}");
            });
        }

        @Test
        void should_answer_200_with_an_expired_session() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenASession(session -> session.createdAt(NOW.minusMillis(2 * TEN_MINUTES)));

            // When
            var response = get(SESSION_ID);

            // Then
            assertThat(response.getStatus()).isEqualTo(OK_200);
            assertThat(response.readEntity(JsonNode.class).path("id").asText()).isEqualTo(SESSION_ID);
        }

        @Test
        void should_answer_a_session_as_expired_from_the_end_of_its_duration_without_storing_anything() {
            // Given
            var session = fixture.givenASession(builder -> builder);
            givenNow(NOW.plusMillis(TEN_MINUTES));

            // When
            var body = get(SESSION_ID).readEntity(JsonNode.class);

            // Then
            assertThat(body.path("status").asText()).isEqualTo("EXPIRED");
            assertThat(fixture.sessions.sessions()).containsExactly(session);
        }

        @Test
        void should_answer_the_filters_sorted_and_keep_the_environment_out_of_the_body() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenASession(session ->
                session.filters(new LiveSession.Filters(Set.of("POST", "GET"), Set.of("/pets", "/checkout"), Set.of(503, 500)))
            );

            // When
            var body = get(SESSION_ID).readEntity(JsonNode.class);

            // Then
            assertSoftly(softly -> {
                softly.assertThat(body.path("id").asText()).isEqualTo(SESSION_ID);
                softly.assertThat(body.has("environmentId")).as("environmentId").isFalse();
                softly
                    .assertThat(body.get("filters"))
                    .as("filters")
                    .hasToString("{'methods':['GET','POST'],'paths':['/checkout','/pets'],'statuses':[500,503]}".replace('\'', '"'));
            });
        }

        @Test
        void should_answer_at_the_location_of_the_start_with_the_body_of_the_start() {
            // Given
            fixture.givenADeployedApi();
            var started = start(aRequest());
            var location = started.getLocation().getPath();

            // When
            var response = rootTarget(location.substring(location.indexOf(contextPath()) + contextPath().length())).request().get();

            // Then
            assertThat(response.getStatus()).isEqualTo(OK_200);
            assertThat(response.readEntity(JsonNode.class)).isEqualTo(started.readEntity(JsonNode.class));
        }

        @Test
        void should_answer_the_item_of_the_list() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenAUser(USER_ID, "Jane", "Doe");
            fixture.givenASession(session -> session.stoppedAt(NOW.plusMillis(1)).stoppedBy("unknown-user"));
            var listed = rootTarget().queryParam("apiId", API_ID).request().get().readEntity(JsonNode.class);

            // When
            var body = get(SESSION_ID).readEntity(JsonNode.class);

            // Then
            assertThat(body).isEqualTo(listed.at("/data/0"));
        }

        @Test
        void should_answer_200_when_the_api_of_the_session_is_not_stored() {
            // Given
            fixture.givenASession(session -> session);

            // When
            var response = get(SESSION_ID);

            // Then
            assertThat(response.getStatus()).isEqualTo(OK_200);
        }

        /** The context holds the canonical id, which is the one a session is stored with. */
        @Test
        void should_answer_200_when_the_url_names_the_environment_by_its_hrid() {
            // Given
            var environment = new EnvironmentEntity();
            environment.setId(ENVIRONMENT_ID);
            when(environmentService.findByOrgAndIdOrHrid(ORGANIZATION, "environment-hrid")).thenReturn(environment);
            environmentOfTheUrl = "environment-hrid";
            fixture.givenASession(session -> session);

            // When
            var response = get(SESSION_ID);

            // Then
            assertThat(response.getStatus()).isEqualTo(OK_200);
        }
    }

    @Nested
    class Users {

        @Test
        void should_keep_only_the_id_of_a_user_without_a_row() {
            // Given
            fixture.givenASession(session -> session);

            // When
            var body = get(SESSION_ID).readEntity(JsonNode.class);

            // Then
            assertThat(body.path("createdBy")).hasToString("{\"id\":\"user-id\"}");
        }

        @Test
        void should_keep_the_name_of_a_deleted_user() {
            // Given
            fixture.givenADeletedUser(USER_ID, "Jane", "Doe");
            fixture.givenASession(session -> session);

            // When
            var body = get(SESSION_ID).readEntity(JsonNode.class);

            // Then
            assertThat(body.path("createdBy")).hasToString("{\"id\":\"user-id\",\"displayName\":\"Jane Doe\"}");
        }

        @Test
        void should_read_the_users_once() {
            // Given
            fixture.givenASession(session -> session.stoppedAt(NOW).stoppedBy("stopper-id"));

            // When
            get(SESSION_ID);

            // Then
            assertThat(fixture.userReads).hasSize(1);
        }
    }

    @Nested
    class Refusal {

        @Test
        void should_answer_404_for_a_session_that_does_not_exist() {
            // When
            var response = get("unknown");

            // Then
            shouldNotBeFound(response, "unknown");
        }

        /** The caller holds every permission, as an organization admin does. */
        @Test
        void should_answer_404_for_a_session_of_another_environment_even_with_every_permission() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenASession(session -> session.environmentId(ANOTHER_ENVIRONMENT));

            // When
            var response = get(SESSION_ID);

            // Then
            shouldNotBeFound(response, SESSION_ID);
        }

        @Test
        void should_answer_404_for_a_session_that_does_not_exist_before_looking_at_the_permission() {
            // Given
            givenTheCallerMayOnlyReadTheSessionsOf("another-api");

            // When
            var response = get("unknown");

            // Then
            shouldNotBeFound(response, "unknown");
        }

        @Test
        void should_answer_404_for_a_session_of_another_environment_before_looking_at_the_permission() {
            // Given
            fixture.givenASession(session -> session.environmentId(ANOTHER_ENVIRONMENT));
            givenTheCallerMayOnlyReadTheSessionsOf("another-api");

            // When
            var response = get(SESSION_ID);

            // Then
            shouldNotBeFound(response, SESSION_ID);
        }

        /** A caller who is not an organization administrator: the permission check does not find a deleted API. */
        @Test
        void should_answer_the_404_of_an_unknown_session_when_its_api_is_deleted() {
            // Given
            fixture.givenASession(session -> session.apiId("deleted-api"));
            when(permissionService.hasPermission(any(), any(), eq("deleted-api"), any())).thenThrow(
                new ApiNotFoundException("deleted-api")
            );
            var unknownSession = get("unknown").readEntity(JsonNode.class).toString();

            // When
            var response = get(SESSION_ID);

            // Then
            assertThat(response.getStatus()).isEqualTo(NOT_FOUND_404);
            var body = response.readEntity(JsonNode.class);
            assertSoftly(softly -> {
                softly.assertThat(body.path("message").asText()).isEqualTo("Live session 'session-id' not found");
                softly.assertThat(body.path("http_status").asInt()).isEqualTo(NOT_FOUND_404);
                softly.assertThat(body.has("parameters")).as("parameters").isFalse();
                softly.assertThat(body.toString()).as("body").isEqualTo(unknownSession.replace("unknown", SESSION_ID));
                softly.assertThat(body.toString()).doesNotContain("deleted-api");
            });
        }
    }

    @Nested
    class Access {

        @Test
        void should_answer_200_with_the_read_permission_on_the_api_of_the_session() {
            // Given
            fixture.givenASession(session -> session);
            givenTheCallerMayOnlyReadTheSessionsOf(API_ID);

            // When
            var response = get(SESSION_ID);

            // Then
            assertThat(response.getStatus()).isEqualTo(OK_200);
        }

        @Test
        void should_answer_403_with_the_read_permission_on_another_api_only() {
            // Given
            fixture.givenASession(session -> session);
            givenTheCallerMayOnlyReadTheSessionsOf("another-api");

            // When
            var response = get(SESSION_ID);

            // Then
            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
        }

        @Test
        void should_answer_403_with_the_create_permission_only() {
            // Given
            fixture.givenASession(session -> session);
            when(permissionService.hasPermission(any(), any(), any(), any())).thenReturn(false);
            when(
                permissionService.hasPermission(any(), eq(RolePermission.API_LIVE_SESSION), eq(API_ID), eq(RolePermissionAction.CREATE))
            ).thenReturn(true);

            // When
            var response = get(SESSION_ID);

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
            var response = rootTarget(SESSION_ID).queryParam(parameter, "allowed-api").request().get();

            // Then
            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
        }
    }
}
