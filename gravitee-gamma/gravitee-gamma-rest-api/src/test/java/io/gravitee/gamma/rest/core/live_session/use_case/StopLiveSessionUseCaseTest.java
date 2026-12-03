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
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.aSecondCommand;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.anAuditInfo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.apim.core.audit.model.AuditEntity;
import io.gravitee.apim.core.exception.TechnicalDomainException;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.gamma.rest.core.live_session.LiveSessionFixture;
import io.gravitee.gamma.rest.core.live_session.exception.LiveSessionNotFoundException;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class StopLiveSessionUseCaseTest {

    private static final Instant STOP = NOW.plusSeconds(60);
    private static final String STARTER_ID = "starter-id";

    private final LiveSessionFixture fixture = new LiveSessionFixture();

    @BeforeEach
    void setUp() {
        givenNow(STOP);
    }

    @AfterAll
    static void tearDown() {
        TimeProvider.overrideClock(Clock.systemDefaultZone());
    }

    private static void givenNow(Instant now) {
        TimeProvider.overrideClock(Clock.fixed(now, ZoneOffset.UTC));
    }

    private void stop(String sessionId) {
        fixture.stopLiveSession.execute(new StopLiveSessionUseCase.Input(anAuditInfo(), sessionId));
    }

    /** Started at {@code NOW} for ten minutes by another user than the caller. */
    private LiveSession givenARunningSession() {
        return fixture.givenASession(session -> session.createdBy(STARTER_ID));
    }

    @Nested
    class Session {

        @Test
        void should_stop_a_running_session_now_in_the_name_of_the_caller() {
            // Given
            var running = givenARunningSession();

            // When
            stop(SESSION_ID);

            // Then
            assertThat(fixture.sessions.sessions()).containsExactly(running.toBuilder().stoppedAt(STOP).stoppedBy(USER_ID).build());
        }

        @Test
        void should_stop_at_the_millisecond_the_stores_keep() {
            // Given
            givenARunningSession();
            givenNow(STOP.plusNanos(999_999));

            // When
            stop(SESSION_ID);

            // Then
            assertThat(fixture.sessions.sessions()).extracting(LiveSession::stoppedAt).containsExactly(STOP);
        }

        @Test
        void should_stop_that_session_and_no_other() {
            // Given
            var other = fixture.givenASession(session -> session.id("other-session").apiId("another-api"));
            givenARunningSession();

            // When
            stop(SESSION_ID);

            // Then
            assertThat(fixture.sessions.sessions()).contains(other);
        }
    }

    @Nested
    class Withdrawal {

        @Test
        void should_withdraw_the_session_from_the_gateways() {
            // Given
            givenARunningSession();

            // When
            stop(SESSION_ID);

            // Then
            assertThat(fixture.overlay.withdrawn()).extracting(LiveSession::id).containsExactly(SESSION_ID);
        }
    }

    @Nested
    class Audit {

        @Test
        void should_audit_the_stop_on_the_api() {
            // Given
            givenARunningSession();

            // When
            stop(SESSION_ID);

            // Then
            assertThat(fixture.audits.storage())
                .singleElement()
                .satisfies(audit ->
                    assertSoftly(softly -> {
                        softly.assertThat(audit.getOrganizationId()).isEqualTo(ORGANIZATION_ID);
                        softly.assertThat(audit.getEnvironmentId()).isEqualTo(ENVIRONMENT_ID);
                        softly.assertThat(audit.getReferenceType()).isEqualTo(AuditEntity.AuditReferenceType.API);
                        softly.assertThat(audit.getReferenceId()).isEqualTo(API_ID);
                        softly.assertThat(audit.getEvent()).isEqualTo("LIVE_SESSION_STOPPED");
                        softly.assertThat(audit.getUser()).isEqualTo(USER_ID);
                        softly.assertThat(audit.getProperties()).isEqualTo(Map.of("LIVE_SESSION", SESSION_ID));
                        softly.assertThat(audit.getCreatedAt()).isEqualTo(STOP.atZone(ZoneOffset.UTC));
                    })
                );
        }

        /** Only the stop is added: the old value is the session before it, the new value the session after. */
        @Test
        void should_record_the_session_before_and_after_the_stop() throws Exception {
            // Given
            givenARunningSession();

            // When
            stop(SESSION_ID);

            // Then
            var patch = new ObjectMapper().readTree(fixture.audits.storage().getFirst().getPatch());
            var operations = patch.valueStream().toList();
            assertSoftly(softly -> {
                softly
                    .assertThat(operations)
                    .extracting(operation -> operation.path("op").asText())
                    .containsOnly("add");
                softly
                    .assertThat(operations)
                    .extracting(operation -> operation.path("path").asText())
                    .containsExactlyInAnyOrder("/stoppedAt", "/stoppedBy");
                softly.assertThat(added(patch, "/stoppedBy").asText()).isEqualTo(USER_ID);
            });
        }

        private static JsonNode added(JsonNode patch, String path) {
            for (var operation : patch) {
                if ("add".equals(operation.path("op").asText()) && path.equals(operation.path("path").asText())) {
                    return operation.path("value");
                }
            }
            throw new AssertionError("nothing added at " + path + " by " + patch);
        }
    }

    @Nested
    class EndedSession {

        static Stream<Arguments> endedSessions() {
            return Stream.of(
                Arguments.of(
                    "stopped",
                    (UnaryOperator<LiveSession.LiveSessionBuilder>) session -> session.stoppedAt(NOW.plusMillis(1)).stoppedBy(STARTER_ID)
                ),
                Arguments.of(
                    "expired",
                    (UnaryOperator<LiveSession.LiveSessionBuilder>) session -> session.createdAt(STOP.minusMillis(TEN_MINUTES))
                )
            );
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("endedSessions")
        void should_leave_an_ended_session_as_it_is(String state, UnaryOperator<LiveSession.LiveSessionBuilder> customizer) {
            // Given
            var ended = fixture.givenASession(customizer);

            // When
            stop(SESSION_ID);

            // Then
            assertSoftly(softly -> {
                softly.assertThat(fixture.sessions.sessions()).as("sessions").containsExactly(ended);
                softly.assertThat(fixture.overlay.withdrawn()).as("withdrawn").isEmpty();
                softly.assertThat(fixture.audits.storage()).as("audits").isEmpty();
            });
        }

        /** Two users stop it at once: the other request stores its stop between the read of this one and its write. */
        @Test
        void should_keep_a_stop_stored_since_the_read_and_not_audit_it_again() {
            // Given
            var running = givenARunningSession();
            fixture.sessions.stopMeanwhile(SESSION_ID, STOP.minusMillis(1), STARTER_ID);

            // When
            stop(SESSION_ID);

            // Then
            assertSoftly(softly -> {
                softly
                    .assertThat(fixture.sessions.sessions())
                    .as("sessions")
                    .containsExactly(running.toBuilder().stoppedAt(STOP.minusMillis(1)).stoppedBy(STARTER_ID).build());
                softly.assertThat(fixture.audits.storage()).as("audits").isEmpty();
                softly.assertThat(fixture.overlay.withdrawn()).as("withdrawn before the write, as on a retry").hasSize(1);
            });
        }
    }

    @Nested
    class Refusal {

        @Test
        void should_not_find_a_session_that_does_not_exist() {
            // When
            var failure = catchThrowable(() -> stop("unknown"));

            // Then
            assertThat(failure).isInstanceOf(LiveSessionNotFoundException.class).hasMessage("Live session 'unknown' not found");
            shouldHaveWrittenNothing();
        }

        @Test
        void should_not_find_a_session_of_another_environment() {
            // Given
            var other = fixture.givenASession(session -> session.environmentId("another-environment"));

            // When
            var failure = catchThrowable(() -> stop(SESSION_ID));

            // Then
            assertThat(failure).isInstanceOf(LiveSessionNotFoundException.class).hasMessage("Live session 'session-id' not found");
            assertThat(fixture.sessions.sessions()).containsExactly(other);
            shouldHaveWrittenNothing();
        }
    }

    @Nested
    class Failure {

        /** Withdrawn first: a stop the store keeps while the gateways still trace would refuse every retry. */
        @Test
        void should_leave_the_session_running_when_the_withdrawal_fails() {
            // Given
            var failure = new TechnicalManagementException("publication store unavailable");
            var running = givenARunningSession();
            fixture.overlay.failToWithdraw(failure);

            // When
            var thrown = catchThrowable(() -> stop(SESSION_ID));

            // Then
            assertThat(thrown).isSameAs(failure);
            assertThat(fixture.sessions.sessions()).containsExactly(running);
            shouldHaveWrittenNothing();
        }

        @Test
        void should_leave_the_session_running_when_the_stop_cannot_be_saved() {
            // Given
            var failure = new TechnicalDomainException("session store unavailable");
            var running = givenARunningSession();
            fixture.sessions.failToStop(failure);

            // When
            var thrown = catchThrowable(() -> stop(SESSION_ID));

            // Then
            assertThat(thrown).isSameAs(failure);
            assertSoftly(softly -> {
                softly.assertThat(fixture.sessions.sessions()).as("sessions").containsExactly(running);
                softly.assertThat(fixture.overlay.withdrawn()).as("withdrawn").hasSize(1);
                softly.assertThat(fixture.audits.storage()).as("audits").isEmpty();
            });
        }

        @Test
        void should_audit_nothing_for_a_session_deleted_before_its_stop_is_saved() {
            // Given
            var deleted = new LiveSessionNotFoundException(SESSION_ID);
            givenARunningSession();
            fixture.sessions.failToStop(deleted);

            // When
            var thrown = catchThrowable(() -> stop(SESSION_ID));

            // Then
            assertThat(thrown).isSameAs(deleted);
            assertThat(fixture.audits.storage()).isEmpty();
        }

        @Test
        void should_stop_the_session_on_a_retry_after_a_failed_withdrawal() {
            // Given
            givenARunningSession();
            fixture.overlay.failToWithdraw(new TechnicalManagementException("publication store unavailable"));
            catchThrowable(() -> stop(SESSION_ID));
            fixture.overlay.failToWithdraw(null);

            // When
            stop(SESSION_ID);

            // Then
            shouldHaveStoppedOnce();
        }

        @Test
        void should_stop_the_session_on_a_retry_after_a_failed_save() {
            // Given
            givenARunningSession();
            fixture.sessions.failToStop(new TechnicalDomainException("session store unavailable"));
            catchThrowable(() -> stop(SESSION_ID));
            fixture.sessions.failToStop(null);

            // When
            stop(SESSION_ID);

            // Then
            shouldHaveStoppedOnce();
            assertThat(fixture.overlay.withdrawn()).hasSize(2);
        }

        private void shouldHaveStoppedOnce() {
            assertSoftly(softly -> {
                softly.assertThat(fixture.sessions.sessions()).extracting(LiveSession::stoppedBy).as("stoppedBy").containsExactly(USER_ID);
                softly.assertThat(fixture.audits.storage()).as("audits").hasSize(1);
            });
        }
    }

    @Nested
    class Restart {

        @Test
        void should_start_a_new_session_on_the_api_once_the_first_is_stopped() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenAStartedSession();
            stop(SESSION_ID);

            // When
            var started = fixture.startLiveSession.execute(new StartLiveSessionUseCase.Input(anAuditInfo(), aSecondCommand())).session();

            // Then
            assertThat(started.session().id()).isEqualTo(SECOND_SESSION_ID);
        }
    }

    private void shouldHaveWrittenNothing() {
        assertSoftly(softly -> {
            softly
                .assertThat(fixture.sessions.sessions())
                .as("sessions")
                .allSatisfy(session -> assertThat(session.stoppedAt()).isNull());
            softly.assertThat(fixture.overlay.withdrawn()).as("withdrawn").isEmpty();
            softly.assertThat(fixture.audits.storage()).as("audits").isEmpty();
        });
    }
}
