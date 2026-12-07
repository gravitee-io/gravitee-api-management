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
import static io.gravitee.common.http.HttpStatusCode.INTERNAL_SERVER_ERROR_500;
import static io.gravitee.common.http.HttpStatusCode.NOT_FOUND_404;
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.API_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.NOW;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.SESSION_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.TEN_MINUTES;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.USER_ID;
import static jakarta.ws.rs.client.Entity.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.apim.core.audit.model.AuditEntity;
import io.gravitee.apim.core.exception.TechnicalDomainException;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.exceptions.ApiNotFoundException;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.Response;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class UpdateLiveSessionResourceTest extends AbstractLiveSessionResourceTest {

    private static final Instant RENAME = NOW.plusSeconds(60);
    private static final String NEW_NAME = "Bug du header";
    private static final String MISSING_NAME = "The name of a live session is required.";

    @BeforeEach
    void renameAMinuteAfterTheStart() {
        givenNow(RENAME);
    }

    private Response rename(String sessionId, String name) {
        return rename(sessionId, json(aNameRequest(name)));
    }

    private Response rename(String sessionId, Entity<?> body) {
        return rootTarget(sessionId).request().put(body);
    }

    private static Map<String, Object> aNameRequest(String name) {
        var request = new HashMap<String, Object>();
        request.put("name", name);
        return request;
    }

    /** Started at {@code NOW} for ten minutes by {@code user-id}, another user than the caller, and named "Slow checkout". */
    private LiveSession givenARunningSession() {
        return fixture.givenASession(session -> session);
    }

    private void givenTheCallerMayOnlyUpdateTheSessionsOf(String apiId) {
        when(permissionService.hasPermission(any(), any(), any(), any())).thenReturn(false);
        when(
            permissionService.hasPermission(any(), eq(RolePermission.API_LIVE_SESSION), eq(apiId), eq(RolePermissionAction.UPDATE))
        ).thenReturn(true);
    }

    private void shouldHaveRenamedNothing(LiveSession session) {
        assertSoftly(softly -> {
            softly.assertThat(fixture.sessions.sessions()).as("sessions").containsExactly(session);
            softly.assertThat(fixture.audits.storage()).as("audits").isEmpty();
        });
    }

    private void shouldRefuse(Response response, String message, LiveSession session) {
        assertThat(response.getStatus()).isEqualTo(BAD_REQUEST_400);
        assertThat(response.readEntity(JsonNode.class).path("message").asText()).isEqualTo(message);
        shouldHaveRenamedNothing(session);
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
    class Rename {

        @Test
        void should_answer_200_with_the_renamed_session() {
            // Given
            fixture.givenAUser(USER_ID, "Jane", "Doe");
            givenARunningSession();

            // When
            var response = rename(SESSION_ID, NEW_NAME);

            // Then
            assertThat(response.getStatus()).isEqualTo(OK_200);
            assertThat(response.readEntity(JsonNode.class)).hasToString(
                ("{'id':'session-id','apiId':'api-id','name':'Bug du header','createdBy':{'id':'user-id','displayName':'Jane Doe'}," +
                    "'createdAt':'2026-11-30T10:15:30.123Z','duration':600000,'includeBodies':true,'deploymentId':'deployment-id'," +
                    "'filters':{'methods':[],'paths':[],'statuses':[]},'status':'RUNNING'}").replace('\'', '"')
            );
        }

        @Test
        void should_answer_the_filters_of_the_renamed_session() {
            // Given
            fixture.givenASession(session ->
                session.filters(new LiveSession.Filters(Set.of("GET"), Set.of("/pets", "/checkout"), Set.of()))
            );

            // When
            var body = rename(SESSION_ID, NEW_NAME).readEntity(JsonNode.class);

            // Then
            assertThat(body.get("filters")).hasToString(
                "{'methods':['GET'],'paths':['/checkout','/pets'],'statuses':[]}".replace('\'', '"')
            );
        }

        /** The permission check needs only the API of the session: the users are read for the answer alone. */
        @Test
        void should_read_the_users_once() {
            // Given
            fixture.givenASession(session -> session.stoppedAt(NOW).stoppedBy("stopper-id"));

            // When
            rename(SESSION_ID, NEW_NAME);

            // Then
            assertThat(fixture.userReads).hasSize(1);
        }

        /** The session was started by {@code user-id}: anyone who may update the sessions of the API renames it. */
        @Test
        void should_rename_a_session_another_user_started_and_change_nothing_else() {
            // Given
            var running = givenARunningSession();

            // When
            rename(SESSION_ID, NEW_NAME);

            // Then
            assertThat(fixture.sessions.sessions()).containsExactly(running.toBuilder().name(NEW_NAME).build());
        }

        @ParameterizedTest
        @ValueSource(strings = { "  Bug   du header ", "Bug\tdu\nheader", "\r\nBug du header\t" })
        void should_store_the_name_with_its_whitespace_collapsed_and_trimmed(String name) {
            // Given
            givenARunningSession();

            // When
            var response = rename(SESSION_ID, name);

            // Then
            assertThat(response.readEntity(JsonNode.class).path("name").asText()).isEqualTo(NEW_NAME);
            assertThat(fixture.sessions.sessions()).extracting(LiveSession::name).containsExactly(NEW_NAME);
        }

        @Test
        void should_accept_a_name_of_256_characters() {
            // Given
            givenARunningSession();

            // When
            var response = rename(SESSION_ID, "a".repeat(256));

            // Then
            assertThat(response.getStatus()).isEqualTo(OK_200);
            assertThat(fixture.sessions.sessions()).extracting(LiveSession::name).containsExactly("a".repeat(256));
        }

        @Test
        void should_accept_a_name_of_300_characters_that_the_rule_brings_to_256() {
            // Given
            givenARunningSession();

            // When
            var response = rename(SESSION_ID, "a".repeat(128) + " ".repeat(45) + "b".repeat(127));

            // Then
            assertThat(response.getStatus()).isEqualTo(OK_200);
            assertThat(fixture.sessions.sessions()).extracting(LiveSession::name).containsExactly("a".repeat(128) + " " + "b".repeat(127));
        }

        @Test
        void should_audit_the_rename_on_the_api_in_the_name_of_the_caller() throws Exception {
            // Given
            givenARunningSession();

            // When
            rename(SESSION_ID, NEW_NAME);

            // Then
            assertThat(fixture.audits.storage())
                .singleElement()
                .satisfies(audit ->
                    assertSoftly(softly -> {
                        softly.assertThat(audit.getReferenceType()).isEqualTo(AuditEntity.AuditReferenceType.API);
                        softly.assertThat(audit.getReferenceId()).isEqualTo(API_ID);
                        softly.assertThat(audit.getEvent()).isEqualTo("LIVE_SESSION_UPDATED");
                        softly.assertThat(audit.getUser()).isEqualTo(USER_NAME);
                        softly.assertThat(audit.getProperties()).isEqualTo(Map.of("LIVE_SESSION", SESSION_ID));
                        softly.assertThat(audit.getCreatedAt()).isEqualTo(RENAME.atZone(ZoneOffset.UTC));
                    })
                );
            var patch = new ObjectMapper().readTree(fixture.audits.storage().getFirst().getPatch());
            assertThat(patch).hasToString("[{\"op\":\"replace\",\"path\":\"/name\",\"value\":\"Bug du header\"}]");
        }

        @Test
        void should_read_the_new_name_back_from_the_session() {
            // Given
            givenARunningSession();
            rename(SESSION_ID, NEW_NAME);

            // When
            var body = rootTarget(SESSION_ID).request().get().readEntity(JsonNode.class);

            // Then
            assertThat(body.path("name").asText()).isEqualTo(NEW_NAME);
        }

        /** The gateways never read the name: they are not told. */
        @Test
        void should_tell_the_gateways_nothing() {
            // Given
            givenARunningSession();

            // When
            rename(SESSION_ID, NEW_NAME);

            // Then
            assertSoftly(softly -> {
                softly.assertThat(fixture.overlay.published()).as("published").isEmpty();
                softly.assertThat(fixture.overlay.withdrawn()).as("withdrawn").isEmpty();
            });
        }
    }

    @Nested
    class EndedSession {

        static Stream<Arguments> endedSessions() {
            return Stream.of(
                Arguments.of(
                    "stopped",
                    (UnaryOperator<LiveSession.LiveSessionBuilder>) session -> session.stoppedAt(NOW.plusMillis(1)).stoppedBy("stopper-id")
                ),
                Arguments.of(
                    "expired",
                    (UnaryOperator<LiveSession.LiveSessionBuilder>) session -> session.createdAt(RENAME.minusMillis(TEN_MINUTES))
                )
            );
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("endedSessions")
        void should_answer_200_and_rename_an_ended_session_without_changing_how_it_ended(
            String state,
            UnaryOperator<LiveSession.LiveSessionBuilder> customizer
        ) {
            // Given
            var ended = fixture.givenASession(customizer);

            // When
            var response = rename(SESSION_ID, NEW_NAME);

            // Then
            assertThat(response.getStatus()).isEqualTo(OK_200);
            assertSoftly(softly -> {
                softly.assertThat(fixture.sessions.sessions()).as("sessions").containsExactly(ended.toBuilder().name(NEW_NAME).build());
                softly.assertThat(fixture.overlay.published()).as("published").isEmpty();
                softly.assertThat(fixture.overlay.withdrawn()).as("withdrawn").isEmpty();
            });
        }

        @Test
        void should_answer_when_and_by_whom_a_renamed_session_was_stopped() {
            // Given
            fixture.givenAUser("stopper-id", "John", "Smith");
            fixture.givenASession(session -> session.stoppedAt(NOW.plusMillis(1)).stoppedBy("stopper-id"));

            // When
            var body = rename(SESSION_ID, NEW_NAME).readEntity(JsonNode.class);

            // Then
            assertSoftly(softly -> {
                softly.assertThat(body.path("stoppedAt").asText()).isEqualTo("2026-11-30T10:15:30.124Z");
                softly.assertThat(body.path("stoppedBy")).hasToString("{\"id\":\"stopper-id\",\"displayName\":\"John Smith\"}");
            });
        }

        @Test
        void should_keep_the_stop_of_a_session_renamed_after_its_stop() {
            // Given
            givenARunningSession();
            rootTarget(SESSION_ID).path("_stop").request().post(null);
            var stopped = fixture.sessions.sessions().getFirst();

            // When
            var response = rename(SESSION_ID, NEW_NAME);

            // Then
            assertThat(response.getStatus()).isEqualTo(OK_200);
            assertThat(fixture.sessions.sessions()).containsExactly(stopped.toBuilder().name(NEW_NAME).build());
        }
    }

    @Nested
    class SameName {

        @ParameterizedTest
        @ValueSource(strings = { "Slow checkout", "  Slow   checkout " })
        void should_answer_200_with_the_session_and_write_nothing_for_the_name_it_already_has(String name) {
            // Given
            var running = givenARunningSession();
            fixture.sessions.failToUpdateName(new TechnicalDomainException("no name should be written"));

            // When
            var response = rename(SESSION_ID, name);

            // Then
            assertThat(response.getStatus()).isEqualTo(OK_200);
            assertThat(response.readEntity(JsonNode.class).path("name").asText()).isEqualTo("Slow checkout");
            shouldHaveRenamedNothing(running);
        }
    }

    @Nested
    class InvalidName {

        static Stream<Arguments> bodiesWithoutAName() {
            return Stream.of(
                Arguments.of("no body", json("")),
                Arguments.of("a null body", json("null")),
                Arguments.of("no name", json("{}")),
                Arguments.of("a null name", json(aNameRequest(null))),
                Arguments.of("an empty name", json(aNameRequest(""))),
                Arguments.of("spaces", json(aNameRequest("   "))),
                Arguments.of("line breaks", json(aNameRequest("\n\r\t"))),
                Arguments.of("invisible characters", json(aNameRequest("\u200B\uFEFF")))
            );
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("bodiesWithoutAName")
        void should_answer_400_for_a_missing_or_blank_name(String caseName, Entity<?> body) {
            // Given
            var running = givenARunningSession();

            // When
            var response = rename(SESSION_ID, body);

            // Then
            shouldRefuse(response, MISSING_NAME, running);
        }

        @Test
        void should_answer_400_for_a_name_of_257_characters() {
            // Given
            var running = givenARunningSession();

            // When
            var response = rename(SESSION_ID, "a".repeat(257));

            // Then
            shouldRefuse(response, "The name of a live session must not exceed 256 characters.", running);
        }

        /** Refused before it is cleaned, though it would be three characters once cleaned. */
        @Test
        void should_answer_400_for_a_name_of_1025_characters() {
            // Given
            var running = givenARunningSession();

            // When
            var response = rename(SESSION_ID, "a" + " ".repeat(1023) + "b");

            // Then
            shouldRefuse(response, "The name of a live session must not exceed 256 characters.", running);
        }

        @Test
        void should_answer_400_for_a_name_with_half_a_surrogate_pair() {
            // Given
            var running = givenARunningSession();

            // When
            var response = rename(SESSION_ID, "a\ud800b");

            // Then
            shouldRefuse(response, "The name of a live session must not contain control characters.", running);
        }

        @Test
        void should_answer_400_for_a_name_with_a_control_character() {
            // Given
            var running = givenARunningSession();

            // When
            var response = rename(SESSION_ID, "Bug\u0000du header");

            // Then
            shouldRefuse(response, "The name of a live session must not contain control characters.", running);
        }

        @ParameterizedTest
        @ValueSource(strings = { "id", "apiId", "stoppedAt" })
        void should_answer_400_for_an_unknown_key(String key) {
            // Given
            var running = givenARunningSession();
            var request = aNameRequest(NEW_NAME);
            request.put(key, "value");

            // When
            var response = rename(SESSION_ID, json(request));

            // Then
            shouldRefuse(response, "Property [" + key + "] is not recognized as a valid property", running);
        }
    }

    @Nested
    class Refusal {

        @Test
        void should_answer_404_for_a_session_that_does_not_exist() {
            // When
            var response = rename("unknown", NEW_NAME);

            // Then
            shouldNotBeFound(response, "unknown");
        }

        /** The caller holds every permission, as an organization admin does. */
        @Test
        void should_answer_404_for_a_session_of_another_environment_even_with_every_permission() {
            // Given
            var other = fixture.givenASession(session -> session.environmentId("another-environment"));

            // When
            var response = rename(SESSION_ID, NEW_NAME);

            // Then
            shouldNotBeFound(response, SESSION_ID);
            shouldHaveRenamedNothing(other);
        }

        @Test
        void should_answer_404_for_a_session_that_does_not_exist_before_looking_at_the_permission() {
            // Given
            givenTheCallerMayOnlyUpdateTheSessionsOf("another-api");

            // When
            var response = rename("unknown", NEW_NAME);

            // Then
            shouldNotBeFound(response, "unknown");
        }

        @Test
        void should_answer_404_for_a_session_of_another_environment_before_looking_at_the_permission() {
            // Given
            fixture.givenASession(session -> session.environmentId("another-environment"));
            givenTheCallerMayOnlyUpdateTheSessionsOf("another-api");

            // When
            var response = rename(SESSION_ID, NEW_NAME);

            // Then
            shouldNotBeFound(response, SESSION_ID);
        }

        @Test
        void should_answer_404_for_a_session_that_does_not_exist_before_looking_at_the_name() {
            // When
            var response = rename("unknown", " ");

            // Then
            shouldNotBeFound(response, "unknown");
        }

        /** A caller who is not an organization administrator: the permission check does not find a deleted API. */
        @Test
        void should_answer_the_404_of_an_unknown_session_when_its_api_is_deleted() {
            // Given
            var ofADeletedApi = fixture.givenASession(session -> session.apiId("deleted-api"));
            when(permissionService.hasPermission(any(), any(), eq("deleted-api"), any())).thenThrow(
                new ApiNotFoundException("deleted-api")
            );
            var unknownSession = rename("unknown", NEW_NAME).readEntity(JsonNode.class).toString();

            // When
            var response = rename(SESSION_ID, NEW_NAME);

            // Then
            assertThat(response.getStatus()).isEqualTo(NOT_FOUND_404);
            var body = response.readEntity(JsonNode.class);
            assertSoftly(softly -> {
                softly.assertThat(body.path("message").asText()).isEqualTo("Live session '" + SESSION_ID + "' not found");
                softly.assertThat(body.path("http_status").asInt()).isEqualTo(NOT_FOUND_404);
                softly.assertThat(body.has("parameters")).as("parameters").isFalse();
                softly.assertThat(body.toString()).as("body").isEqualTo(unknownSession.replace("unknown", SESSION_ID));
                softly.assertThat(body.toString()).doesNotContain("deleted-api");
            });
            shouldHaveRenamedNothing(ofADeletedApi);
        }
    }

    @Nested
    class Access {

        @Test
        void should_answer_200_with_the_update_permission_on_the_api_of_the_session() {
            // Given
            givenARunningSession();
            givenTheCallerMayOnlyUpdateTheSessionsOf(API_ID);

            // When
            var response = rename(SESSION_ID, NEW_NAME);

            // Then
            assertThat(response.getStatus()).isEqualTo(OK_200);
            assertThat(fixture.sessions.sessions()).extracting(LiveSession::name).containsExactly(NEW_NAME);
        }

        @Test
        void should_answer_403_with_the_read_and_create_permissions_only() {
            // Given
            var running = givenARunningSession();
            when(permissionService.hasPermission(any(), any(), any(), any())).thenReturn(false);
            when(
                permissionService.hasPermission(any(), eq(RolePermission.API_LIVE_SESSION), eq(API_ID), eq(RolePermissionAction.READ))
            ).thenReturn(true);
            when(
                permissionService.hasPermission(any(), eq(RolePermission.API_LIVE_SESSION), eq(API_ID), eq(RolePermissionAction.CREATE))
            ).thenReturn(true);

            // When
            var response = rename(SESSION_ID, NEW_NAME);

            // Then
            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
            shouldHaveRenamedNothing(running);
        }

        @Test
        void should_answer_403_with_the_update_permission_on_another_api_only() {
            // Given
            var running = givenARunningSession();
            givenTheCallerMayOnlyUpdateTheSessionsOf("another-api");

            // When
            var response = rename(SESSION_ID, NEW_NAME);

            // Then
            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
            shouldHaveRenamedNothing(running);
        }

        /** {@code @Permissions} would check the API of the query, and let it stand for the one of the session. */
        @ParameterizedTest
        @ValueSource(strings = { "api", "apiId" })
        void should_not_let_the_api_of_the_query_stand_for_the_one_of_the_session(String parameter) {
            // Given
            var running = givenARunningSession();
            givenTheCallerMayOnlyUpdateTheSessionsOf("allowed-api");

            // When
            var response = rootTarget(SESSION_ID).queryParam(parameter, "allowed-api").request().put(json(aNameRequest(NEW_NAME)));

            // Then
            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
            shouldHaveRenamedNothing(running);
        }

        static Stream<Arguments> invalidNames() {
            return Stream.of(
                Arguments.of("no body", json("")),
                Arguments.of("a blank name", json(aNameRequest(" "))),
                Arguments.of("a name of 257 characters", json(aNameRequest("a".repeat(257))))
            );
        }

        /** Nothing about the name is told to a caller who may not rename the session. */
        @ParameterizedTest(name = "{0}")
        @MethodSource("invalidNames")
        void should_answer_403_before_looking_at_the_name(String caseName, Entity<?> body) {
            // Given
            var running = givenARunningSession();
            givenTheCallerMayOnlyUpdateTheSessionsOf("another-api");

            // When
            var response = rename(SESSION_ID, body);

            // Then
            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
            shouldHaveRenamedNothing(running);
        }
    }

    @Nested
    class Failure {

        @Test
        void should_answer_500_and_keep_the_name_when_it_cannot_be_saved() {
            // Given
            var running = givenARunningSession();
            fixture.sessions.failToUpdateName(new TechnicalDomainException("session store unavailable"));

            // When
            var response = rename(SESSION_ID, NEW_NAME);

            // Then
            assertThat(response.getStatus()).isEqualTo(INTERNAL_SERVER_ERROR_500);
            shouldHaveRenamedNothing(running);
        }
    }
}
