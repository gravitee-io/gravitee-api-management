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

import static io.gravitee.common.http.HttpStatusCode.CONFLICT_409;
import static io.gravitee.common.http.HttpStatusCode.FORBIDDEN_403;
import static io.gravitee.common.http.HttpStatusCode.INTERNAL_SERVER_ERROR_500;
import static io.gravitee.common.http.HttpStatusCode.NOT_FOUND_404;
import static io.gravitee.common.http.HttpStatusCode.NO_CONTENT_204;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.API_ID;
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
import io.gravitee.apim.core.audit.model.AuditEntity;
import io.gravitee.apim.core.exception.TechnicalDomainException;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.exceptions.ApiNotFoundException;
import jakarta.ws.rs.core.Response;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class DeleteLiveSessionResourceTest extends AbstractLiveSessionResourceTest {

    private static final Instant DELETION = NOW.plusMillis(TEN_MINUTES).plusSeconds(60);

    @BeforeEach
    void deleteAMinuteAfterTheExpiry() {
        givenNow(DELETION);
    }

    private Response delete(String sessionId) {
        return rootTarget(sessionId).request().delete();
    }

    /** Started at {@code NOW} by {@code user-id}, another user than the caller, and stopped a second later. */
    private LiveSession givenAStoppedSession() {
        return fixture.givenASession(session -> session.stoppedAt(NOW.plusSeconds(1)).stoppedBy(USER_ID));
    }

    /** Started a minute ago, for ten minutes. */
    private LiveSession givenARunningSession() {
        return fixture.givenASession(session -> session.createdAt(DELETION.minusSeconds(60)));
    }

    private void givenTheCallerMayOnlyDeleteTheSessionsOf(String apiId) {
        when(permissionService.hasPermission(any(), any(), any(), any())).thenReturn(false);
        when(
            permissionService.hasPermission(any(), eq(RolePermission.API_LIVE_SESSION), eq(apiId), eq(RolePermissionAction.DELETE))
        ).thenReturn(true);
    }

    private void shouldHaveDeletedNothing(LiveSession session) {
        assertSoftly(softly -> {
            softly.assertThat(fixture.sessions.sessions()).as("sessions").containsExactly(session);
            softly.assertThat(fixture.audits.storage()).as("audits").isEmpty();
        });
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
    class Delete {

        /** The permission check needs only the API of the session, and the answer has no body: no user is read. */
        @Test
        void should_read_no_user() {
            // Given
            fixture.givenASession(session -> session.stoppedAt(NOW.plusSeconds(1)).stoppedBy("stopper-id"));

            // When
            delete(SESSION_ID);

            // Then
            assertThat(fixture.userReads).isEmpty();
        }

        @Test
        void should_answer_204_without_a_body() {
            // Given
            givenAStoppedSession();

            // When
            var response = delete(SESSION_ID);

            // Then
            assertThat(response.getStatus()).isEqualTo(NO_CONTENT_204);
            assertThat(response.hasEntity()).isFalse();
        }

        /** The session was started by {@code user-id}: anyone who may delete the sessions of the API deletes it. */
        @Test
        void should_delete_a_session_another_user_started() {
            // Given
            givenAStoppedSession();

            // When
            delete(SESSION_ID);

            // Then
            assertThat(fixture.sessions.sessions()).isEmpty();
        }

        @Test
        void should_answer_404_to_a_read_of_the_deleted_session() {
            // Given
            givenAStoppedSession();
            delete(SESSION_ID);

            // When
            var response = rootTarget(SESSION_ID).request().get();

            // Then
            shouldNotBeFound(response, SESSION_ID);
        }

        @Test
        void should_no_longer_list_the_deleted_session() {
            // Given
            fixture.givenADeployedApi();
            var other = fixture.givenASession(session -> session.id("other-session").createdAt(NOW.minusSeconds(3600)));
            givenAStoppedSession();
            delete(SESSION_ID);

            // When
            var body = rootTarget().queryParam("apiId", API_ID).request().get().readEntity(JsonNode.class);

            // Then
            assertThat(
                body
                    .get("data")
                    .valueStream()
                    .map(session -> session.path("id").asText())
            ).containsExactly(other.id());
        }

        @Test
        void should_leave_the_other_sessions_and_the_event_of_the_session_as_they_are() {
            // Given
            var other = fixture.givenASession(session -> session.id("other-session").apiId("another-api"));
            givenAStoppedSession();

            // When
            delete(SESSION_ID);

            // Then
            assertSoftly(softly -> {
                softly.assertThat(fixture.sessions.sessions()).as("sessions").containsExactly(other);
                softly.assertThat(fixture.overlay.published()).as("published").isEmpty();
                softly.assertThat(fixture.overlay.withdrawn()).as("withdrawn").isEmpty();
            });
        }

        @Test
        void should_audit_the_deletion_on_the_api_in_the_name_of_the_caller() {
            // Given
            givenAStoppedSession();

            // When
            delete(SESSION_ID);

            // Then
            assertThat(fixture.audits.storage())
                .singleElement()
                .satisfies(audit ->
                    assertSoftly(softly -> {
                        softly.assertThat(audit.getReferenceType()).isEqualTo(AuditEntity.AuditReferenceType.API);
                        softly.assertThat(audit.getReferenceId()).isEqualTo(API_ID);
                        softly.assertThat(audit.getEvent()).isEqualTo("LIVE_SESSION_DELETED");
                        softly.assertThat(audit.getUser()).isEqualTo(USER_NAME);
                        softly.assertThat(audit.getProperties()).isEqualTo(Map.of("LIVE_SESSION", SESSION_ID));
                        softly.assertThat(audit.getCreatedAt()).isEqualTo(DELETION.atZone(ZoneOffset.UTC));
                    })
                );
        }
    }

    @Nested
    class ExpiredSession {

        static Stream<Arguments> expiredSessions() {
            return Stream.of(
                Arguments.of("expired", (UnaryOperator<LiveSession.LiveSessionBuilder>) session -> session),
                Arguments.of(
                    "expiring right now",
                    (UnaryOperator<LiveSession.LiveSessionBuilder>) session -> session.createdAt(DELETION.minusMillis(TEN_MINUTES))
                )
            );
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("expiredSessions")
        void should_answer_204_and_delete_an_expired_session(String state, UnaryOperator<LiveSession.LiveSessionBuilder> customizer) {
            // Given
            fixture.givenASession(customizer);

            // When
            var response = delete(SESSION_ID);

            // Then
            assertThat(response.getStatus()).isEqualTo(NO_CONTENT_204);
            assertThat(fixture.sessions.sessions()).isEmpty();
            assertThat(fixture.audits.storage()).extracting(AuditEntity::getEvent).containsExactly("LIVE_SESSION_DELETED");
        }
    }

    @Nested
    class RunningSession {

        @Test
        void should_answer_409_and_delete_nothing() {
            // Given
            var running = givenARunningSession();

            // When
            var response = delete(SESSION_ID);

            // Then
            assertThat(response.getStatus()).isEqualTo(CONFLICT_409);
            var body = response.readEntity(JsonNode.class);
            assertSoftly(softly -> {
                softly
                    .assertThat(body.path("message").asText())
                    .isEqualTo("Live session '" + SESSION_ID + "' is running. Stop it before deleting it.");
                softly.assertThat(body.path("http_status").asInt()).isEqualTo(CONFLICT_409);
            });
            shouldHaveDeletedNothing(running);
        }

        @Test
        void should_answer_204_once_the_session_is_stopped() {
            // Given
            givenARunningSession();
            assertThat(delete(SESSION_ID).getStatus()).as("delete while running").isEqualTo(CONFLICT_409);
            assertThat(rootTarget(SESSION_ID).path("_stop").request().post(null).getStatus()).as("stop").isEqualTo(NO_CONTENT_204);

            // When
            var response = delete(SESSION_ID);

            // Then
            assertThat(response.getStatus()).isEqualTo(NO_CONTENT_204);
            assertThat(fixture.sessions.sessions()).isEmpty();
        }
    }

    @Nested
    class Refusal {

        @Test
        void should_answer_404_for_a_session_that_does_not_exist() {
            // When
            var response = delete("unknown");

            // Then
            shouldNotBeFound(response, "unknown");
        }

        /** The caller holds every permission, as an organization admin does. */
        @Test
        void should_answer_404_for_a_session_of_another_environment_even_with_every_permission() {
            // Given
            var other = fixture.givenASession(session -> session.environmentId("another-environment").stoppedAt(NOW.plusSeconds(1)));

            // When
            var response = delete(SESSION_ID);

            // Then
            shouldNotBeFound(response, SESSION_ID);
            shouldHaveDeletedNothing(other);
        }

        @Test
        void should_answer_404_for_a_session_that_does_not_exist_before_looking_at_the_permission() {
            // Given
            givenTheCallerMayOnlyDeleteTheSessionsOf("another-api");

            // When
            var response = delete("unknown");

            // Then
            shouldNotBeFound(response, "unknown");
        }

        @Test
        void should_answer_404_for_a_session_of_another_environment_before_looking_at_the_permission() {
            // Given
            fixture.givenASession(session -> session.environmentId("another-environment"));
            givenTheCallerMayOnlyDeleteTheSessionsOf("another-api");

            // When
            var response = delete(SESSION_ID);

            // Then
            shouldNotBeFound(response, SESSION_ID);
        }

        /** A caller who is not an organization administrator: the permission check does not find a deleted API. */
        @Test
        void should_answer_the_404_of_an_unknown_session_when_its_api_is_deleted() {
            // Given
            var ofADeletedApi = fixture.givenASession(session -> session.apiId("deleted-api"));
            when(permissionService.hasPermission(any(), any(), eq("deleted-api"), any())).thenThrow(
                new ApiNotFoundException("deleted-api")
            );
            var unknownSession = delete("unknown").readEntity(JsonNode.class).toString();

            // When
            var response = delete(SESSION_ID);

            // Then
            assertThat(response.getStatus()).isEqualTo(NOT_FOUND_404);
            var body = response.readEntity(JsonNode.class);
            assertSoftly(softly -> {
                softly.assertThat(body.toString()).as("body").isEqualTo(unknownSession.replace("unknown", SESSION_ID));
                softly.assertThat(body.toString()).doesNotContain("deleted-api");
            });
            shouldHaveDeletedNothing(ofADeletedApi);
        }
    }

    @Nested
    class Access {

        @Test
        void should_answer_204_with_the_delete_permission_on_the_api_of_the_session() {
            // Given
            givenAStoppedSession();
            givenTheCallerMayOnlyDeleteTheSessionsOf(API_ID);

            // When
            var response = delete(SESSION_ID);

            // Then
            assertThat(response.getStatus()).isEqualTo(NO_CONTENT_204);
            assertThat(fixture.sessions.sessions()).isEmpty();
        }

        @Test
        void should_answer_403_with_the_read_create_and_update_permissions_only() {
            // Given
            var stopped = givenAStoppedSession();
            when(permissionService.hasPermission(any(), any(), any(), any())).thenReturn(false);
            for (var action : new RolePermissionAction[] {
                RolePermissionAction.READ,
                RolePermissionAction.CREATE,
                RolePermissionAction.UPDATE,
            }) {
                when(permissionService.hasPermission(any(), eq(RolePermission.API_LIVE_SESSION), eq(API_ID), eq(action))).thenReturn(true);
            }

            // When
            var response = delete(SESSION_ID);

            // Then
            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
            shouldHaveDeletedNothing(stopped);
        }

        @Test
        void should_answer_403_with_the_delete_permission_on_another_api_only() {
            // Given
            var stopped = givenAStoppedSession();
            givenTheCallerMayOnlyDeleteTheSessionsOf("another-api");

            // When
            var response = delete(SESSION_ID);

            // Then
            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
            shouldHaveDeletedNothing(stopped);
        }

        @Test
        void should_answer_403_before_telling_that_the_session_is_running() {
            // Given
            var running = givenARunningSession();
            givenTheCallerMayOnlyDeleteTheSessionsOf("another-api");

            // When
            var response = delete(SESSION_ID);

            // Then
            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
            shouldHaveDeletedNothing(running);
        }

        /** {@code @Permissions} would check the API of the query, and let it stand for the one of the session. */
        @ParameterizedTest
        @ValueSource(strings = { "api", "apiId" })
        void should_not_let_the_api_of_the_query_stand_for_the_one_of_the_session(String parameter) {
            // Given
            var stopped = givenAStoppedSession();
            givenTheCallerMayOnlyDeleteTheSessionsOf("allowed-api");

            // When
            var response = rootTarget(SESSION_ID).queryParam(parameter, "allowed-api").request().delete();

            // Then
            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
            shouldHaveDeletedNothing(stopped);
        }
    }

    @Nested
    class Failure {

        @Test
        void should_answer_500_and_audit_nothing_when_the_session_cannot_be_deleted() {
            // Given
            var stopped = givenAStoppedSession();
            fixture.sessions.failToDelete(new TechnicalDomainException("session store unavailable"));

            // When
            var response = delete(SESSION_ID);

            // Then
            assertThat(response.getStatus()).isEqualTo(INTERNAL_SERVER_ERROR_500);
            shouldHaveDeletedNothing(stopped);
        }
    }
}
