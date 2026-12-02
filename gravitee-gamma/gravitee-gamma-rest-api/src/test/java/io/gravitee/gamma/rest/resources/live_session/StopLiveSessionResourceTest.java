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

import static io.gravitee.common.http.HttpStatusCode.CREATED_201;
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
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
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

class StopLiveSessionResourceTest extends AbstractLiveSessionResourceTest {

    private static final Instant STOP = NOW.plusSeconds(60);

    @BeforeEach
    void stopAMinuteAfterTheStart() {
        givenNow(STOP);
    }

    private Response stop(String sessionId) {
        return rootTarget(sessionId).path("_stop").request().post(null);
    }

    /** Started at {@code NOW} for ten minutes by another user than the caller. */
    private LiveSession givenARunningSession() {
        return fixture.givenASession(session -> session);
    }

    private void givenTheCallerMayOnlyStopTheSessionsOf(String apiId) {
        when(permissionService.hasPermission(any(), any(), any(), any())).thenReturn(false);
        when(
            permissionService.hasPermission(any(), eq(RolePermission.API_LIVE_SESSION), eq(apiId), eq(RolePermissionAction.UPDATE))
        ).thenReturn(true);
    }

    private void shouldHaveStoppedNothing(LiveSession session) {
        assertSoftly(softly -> {
            softly.assertThat(fixture.sessions.sessions()).as("sessions").containsExactly(session);
            softly.assertThat(fixture.overlay.withdrawn()).as("withdrawn").isEmpty();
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
    class Stop {

        @Test
        void should_answer_204_without_a_body() {
            // Given
            givenARunningSession();

            // When
            var response = stop(SESSION_ID);

            // Then
            assertThat(response.getStatus()).isEqualTo(NO_CONTENT_204);
            assertThat(response.hasEntity()).isFalse();
        }

        /** The session was started by {@code user-id}: anyone who may stop the sessions of the API stops it. */
        @Test
        void should_stop_the_session_now_in_the_name_of_the_caller() {
            // Given
            var running = givenARunningSession();

            // When
            stop(SESSION_ID);

            // Then
            assertThat(fixture.sessions.sessions()).containsExactly(running.toBuilder().stoppedAt(STOP).stoppedBy(USER_NAME).build());
        }

        @Test
        void should_withdraw_the_session_from_the_gateways() {
            // Given
            givenARunningSession();

            // When
            stop(SESSION_ID);

            // Then
            assertThat(fixture.overlay.withdrawn()).extracting(LiveSession::id).containsExactly(SESSION_ID);
        }

        @Test
        void should_audit_the_stop_on_the_api_in_the_name_of_the_caller() {
            // Given
            givenARunningSession();

            // When
            stop(SESSION_ID);

            // Then
            assertThat(fixture.audits.storage())
                .singleElement()
                .satisfies(audit ->
                    assertSoftly(softly -> {
                        softly.assertThat(audit.getReferenceType()).isEqualTo(AuditEntity.AuditReferenceType.API);
                        softly.assertThat(audit.getReferenceId()).isEqualTo(API_ID);
                        softly.assertThat(audit.getEvent()).isEqualTo("LIVE_SESSION_STOPPED");
                        softly.assertThat(audit.getUser()).isEqualTo(USER_NAME);
                        softly.assertThat(audit.getProperties()).isEqualTo(Map.of("LIVE_SESSION", SESSION_ID));
                        softly.assertThat(audit.getCreatedAt()).isEqualTo(STOP.atZone(ZoneOffset.UTC));
                    })
                );
        }

        @Test
        void should_read_the_stop_back_from_the_session() {
            // Given
            fixture.givenAUser(USER_NAME, "John", "Smith");
            givenARunningSession();
            stop(SESSION_ID);

            // When
            var body = rootTarget(SESSION_ID).request().get().readEntity(JsonNode.class);

            // Then
            assertSoftly(softly -> {
                softly.assertThat(body.path("stoppedAt").asText()).isEqualTo(STOP.toString());
                softly.assertThat(body.path("stoppedBy")).hasToString("{\"id\":\"" + USER_NAME + "\",\"displayName\":\"John Smith\"}");
            });
        }

        @Test
        void should_let_a_new_session_start_on_the_api_once_the_first_is_stopped() {
            // Given
            fixture.givenADeployedApi();
            var first = start(aRequest()).readEntity(JsonNode.class).path("id").asText();
            stop(first);

            // When
            var response = start(aRequest());

            // Then
            assertThat(response.getStatus()).isEqualTo(CREATED_201);
        }
    }

    @Nested
    class EndedSession {

        static Stream<Arguments> endedSessions() {
            return Stream.of(
                Arguments.of(
                    "stopped",
                    (UnaryOperator<LiveSession.LiveSessionBuilder>) session -> session.stoppedAt(NOW.plusMillis(1)).stoppedBy(USER_ID)
                ),
                Arguments.of(
                    "expired",
                    (UnaryOperator<LiveSession.LiveSessionBuilder>) session -> session.createdAt(STOP.minusMillis(TEN_MINUTES))
                )
            );
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("endedSessions")
        void should_answer_204_and_leave_an_ended_session_as_it_is(String state, UnaryOperator<LiveSession.LiveSessionBuilder> customizer) {
            // Given
            var ended = fixture.givenASession(customizer);

            // When
            var response = stop(SESSION_ID);

            // Then
            assertThat(response.getStatus()).isEqualTo(NO_CONTENT_204);
            shouldHaveStoppedNothing(ended);
        }

        @Test
        void should_answer_204_to_a_second_stop_and_keep_the_first() {
            // Given
            givenARunningSession();
            stop(SESSION_ID);
            var stopped = fixture.sessions.sessions().getFirst();
            givenNow(STOP.plusSeconds(1));

            // When
            var response = stop(SESSION_ID);

            // Then
            assertThat(response.getStatus()).isEqualTo(NO_CONTENT_204);
            assertSoftly(softly -> {
                softly.assertThat(fixture.sessions.sessions()).as("sessions").containsExactly(stopped);
                softly.assertThat(fixture.overlay.withdrawn()).as("withdrawn").hasSize(1);
                softly.assertThat(fixture.audits.storage()).as("audits").hasSize(1);
            });
        }
    }

    @Nested
    class Refusal {

        @Test
        void should_answer_404_for_a_session_that_does_not_exist() {
            // When
            var response = stop("unknown");

            // Then
            shouldNotBeFound(response, "unknown");
        }

        /** The caller holds every permission, as an organization admin does. */
        @Test
        void should_answer_404_for_a_session_of_another_environment_even_with_every_permission() {
            // Given
            var other = fixture.givenASession(session -> session.environmentId("another-environment"));

            // When
            var response = stop(SESSION_ID);

            // Then
            shouldNotBeFound(response, SESSION_ID);
            shouldHaveStoppedNothing(other);
        }

        @Test
        void should_answer_404_for_a_session_that_does_not_exist_before_looking_at_the_permission() {
            // Given
            givenTheCallerMayOnlyStopTheSessionsOf("another-api");

            // When
            var response = stop("unknown");

            // Then
            shouldNotBeFound(response, "unknown");
        }

        @Test
        void should_answer_404_for_a_session_of_another_environment_before_looking_at_the_permission() {
            // Given
            fixture.givenASession(session -> session.environmentId("another-environment"));
            givenTheCallerMayOnlyStopTheSessionsOf("another-api");

            // When
            var response = stop(SESSION_ID);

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
            var unknownSession = stop("unknown").readEntity(JsonNode.class).toString();

            // When
            var response = stop(SESSION_ID);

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
            shouldHaveStoppedNothing(ofADeletedApi);
        }
    }

    @Nested
    class Access {

        @Test
        void should_answer_204_with_the_update_permission_on_the_api_of_the_session() {
            // Given
            givenARunningSession();
            givenTheCallerMayOnlyStopTheSessionsOf(API_ID);

            // When
            var response = stop(SESSION_ID);

            // Then
            assertThat(response.getStatus()).isEqualTo(NO_CONTENT_204);
            assertThat(fixture.sessions.sessions()).extracting(LiveSession::stoppedBy).containsExactly(USER_NAME);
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
            var response = stop(SESSION_ID);

            // Then
            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
            shouldHaveStoppedNothing(running);
        }

        @Test
        void should_answer_403_with_the_update_permission_on_another_api_only() {
            // Given
            var running = givenARunningSession();
            givenTheCallerMayOnlyStopTheSessionsOf("another-api");

            // When
            var response = stop(SESSION_ID);

            // Then
            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
            shouldHaveStoppedNothing(running);
        }

        /** {@code @Permissions} would check the API of the query, and let it stand for the one of the session. */
        @ParameterizedTest
        @ValueSource(strings = { "api", "apiId" })
        void should_not_let_the_api_of_the_query_stand_for_the_one_of_the_session(String parameter) {
            // Given
            var running = givenARunningSession();
            givenTheCallerMayOnlyStopTheSessionsOf("allowed-api");

            // When
            var response = rootTarget(SESSION_ID).path("_stop").queryParam(parameter, "allowed-api").request().post(null);

            // Then
            assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
            shouldHaveStoppedNothing(running);
        }
    }

    @Nested
    class Failure {

        @Test
        void should_answer_500_and_leave_the_session_running_when_the_withdrawal_fails() {
            // Given
            var running = givenARunningSession();
            fixture.overlay.failToWithdraw(new TechnicalManagementException("publication store unavailable"));

            // When
            var response = stop(SESSION_ID);

            // Then
            assertThat(response.getStatus()).isEqualTo(INTERNAL_SERVER_ERROR_500);
            shouldHaveStoppedNothing(running);
        }

        @Test
        void should_answer_500_and_leave_the_session_running_when_the_stop_cannot_be_saved() {
            // Given
            var running = givenARunningSession();
            fixture.sessions.failToUpdate(new TechnicalDomainException("session store unavailable"));

            // When
            var response = stop(SESSION_ID);

            // Then
            assertThat(response.getStatus()).isEqualTo(INTERNAL_SERVER_ERROR_500);
            assertSoftly(softly -> {
                softly.assertThat(fixture.sessions.sessions()).as("sessions").containsExactly(running);
                softly.assertThat(fixture.audits.storage()).as("audits").isEmpty();
            });
        }

        @Test
        void should_stop_the_session_on_a_second_stop_after_a_failure() {
            // Given
            givenARunningSession();
            fixture.sessions.failToUpdate(new TechnicalDomainException("session store unavailable"));
            stop(SESSION_ID);
            fixture.sessions.failToUpdate(null);

            // When
            var response = stop(SESSION_ID);

            // Then
            assertThat(response.getStatus()).isEqualTo(NO_CONTENT_204);
            assertThat(fixture.sessions.sessions()).extracting(LiveSession::stoppedAt).containsExactly(STOP);
        }
    }
}
