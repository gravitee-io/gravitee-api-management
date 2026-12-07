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
package io.gravitee.gamma.rest.infra.adapter;

import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.API_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.NOW;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.SESSION_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.TEN_MINUTES;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.USER_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.anAuditInfo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import io.gravitee.apim.core.api.service_provider.ApiLifecycleListener;
import io.gravitee.apim.core.exception.TechnicalDomainException;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.gamma.rest.core.live_session.LiveSessionFixture;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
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
class LiveSessionsApiLifecycleListenerAdapterTest {

    private static final Instant DELETION = NOW.plusSeconds(60);
    private static final Instant STOP = NOW.plusSeconds(120);
    private static final String STARTER_ID = "starter-id";
    private static final String OTHER_API_ID = "another-api";

    private final LiveSessionFixture fixture = new LiveSessionFixture();
    private final ApiLifecycleListener listener = new LiveSessionsApiLifecycleListenerAdapter(fixture.sessions, fixture.endLiveSession);

    @BeforeEach
    void setUp() {
        TimeProvider.overrideClock(Clock.fixed(DELETION, ZoneOffset.UTC));
    }

    @AfterAll
    static void tearDown() {
        TimeProvider.overrideClock(Clock.systemDefaultZone());
    }

    private void deleteTheApi() {
        listener.onApiDeleted(API_ID, anAuditInfo());
    }

    /** Started at {@code NOW} for ten minutes by another user than the one deleting the API. */
    private LiveSession givenARunningSession() {
        return fixture.givenASession(session -> session.createdBy(STARTER_ID));
    }

    private LiveSession givenAnOlderStoppedSession() {
        return fixture.givenASession(session ->
            session.id("older-session").createdAt(NOW.minusSeconds(3600)).stoppedAt(NOW.minusSeconds(3000)).stoppedBy(STARTER_ID)
        );
    }

    private LiveSession givenASessionOfAnotherApi() {
        return fixture.givenASession(session -> session.id("session-of-another-api").apiId(OTHER_API_ID));
    }

    @Nested
    class RunningSession {

        @Test
        void should_withdraw_the_running_session_from_the_gateways_stopped_in_the_name_of_the_caller() {
            // Given
            givenARunningSession();

            // When
            deleteTheApi();

            // Then
            assertThat(fixture.overlay.withdrawn())
                .singleElement()
                .satisfies(withdrawn ->
                    assertSoftly(softly -> {
                        softly.assertThat(withdrawn.id()).isEqualTo(SESSION_ID);
                        softly.assertThat(withdrawn.stoppedAt()).isEqualTo(DELETION);
                        softly.assertThat(withdrawn.stoppedBy()).isEqualTo(USER_ID);
                    })
                );
        }

        /** The stop is audited only once stored, so this audit also says the stop was stored before the rows went. */
        @Test
        void should_audit_the_stop_once_and_no_deleted_session() {
            // Given
            givenARunningSession();
            givenAnOlderStoppedSession();

            // When
            deleteTheApi();

            // Then
            assertThat(fixture.audits.storage())
                .singleElement()
                .satisfies(audit ->
                    assertSoftly(softly -> {
                        softly.assertThat(audit.getReferenceId()).isEqualTo(API_ID);
                        softly.assertThat(audit.getEvent()).isEqualTo("LIVE_SESSION_STOPPED");
                        softly.assertThat(audit.getUser()).isEqualTo(USER_ID);
                    })
                );
        }

        @Test
        void should_delete_every_session_of_the_api_and_no_other() {
            // Given
            givenARunningSession();
            givenAnOlderStoppedSession();
            var other = givenASessionOfAnotherApi();

            // When
            deleteTheApi();

            // Then
            assertThat(fixture.sessions.sessions()).containsExactly(other);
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
                    (UnaryOperator<LiveSession.LiveSessionBuilder>) session -> session.createdAt(DELETION.minusMillis(TEN_MINUTES))
                )
            );
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("endedSessions")
        void should_only_delete_the_sessions_when_the_latest_has_ended(String state, UnaryOperator<LiveSession.LiveSessionBuilder> ended) {
            // Given
            fixture.givenASession(ended);
            givenAnOlderStoppedSession();
            var other = givenASessionOfAnotherApi();

            // When
            deleteTheApi();

            // Then
            assertSoftly(softly -> {
                softly.assertThat(fixture.sessions.sessions()).as("sessions").containsExactly(other);
                softly.assertThat(fixture.overlay.withdrawn()).as("withdrawn").isEmpty();
                softly.assertThat(fixture.audits.storage()).as("audits").isEmpty();
            });
        }

        @Test
        void should_write_nothing_for_an_api_without_sessions() {
            // Given
            var other = givenASessionOfAnotherApi();

            // When
            deleteTheApi();

            // Then
            assertSoftly(softly -> {
                softly.assertThat(fixture.sessions.sessions()).as("sessions").containsExactly(other);
                softly.assertThat(fixture.overlay.withdrawn()).as("withdrawn").isEmpty();
                softly.assertThat(fixture.audits.storage()).as("audits").isEmpty();
            });
        }
    }

    /** The API stops: its running session ends in the name of the user who stops it, and every session stays stored. */
    @Nested
    class StoppedApi {

        @BeforeEach
        void fixTheClockAtTheStop() {
            TimeProvider.overrideClock(Clock.fixed(STOP, ZoneOffset.UTC));
        }

        private void stopTheApi() {
            listener.onApiStopped(API_ID, anAuditInfo());
        }

        @Test
        void should_withdraw_the_running_session_from_the_gateways_stopped_in_the_name_of_the_caller() {
            // Given
            givenARunningSession();

            // When
            stopTheApi();

            // Then
            assertThat(fixture.overlay.withdrawn())
                .singleElement()
                .satisfies(withdrawn ->
                    assertSoftly(softly -> {
                        softly.assertThat(withdrawn.id()).isEqualTo(SESSION_ID);
                        softly.assertThat(withdrawn.stoppedAt()).isEqualTo(STOP);
                        softly.assertThat(withdrawn.stoppedBy()).isEqualTo(USER_ID);
                    })
                );
        }

        @Test
        void should_store_the_stop_of_the_running_session_and_keep_every_session() {
            // Given
            givenARunningSession();
            var older = givenAnOlderStoppedSession();
            var other = givenASessionOfAnotherApi();

            // When
            stopTheApi();

            // Then
            assertThat(fixture.sessions.sessions())
                .extracting(LiveSession::id, LiveSession::stoppedAt, LiveSession::stoppedBy)
                .containsExactlyInAnyOrder(
                    tuple(SESSION_ID, STOP, USER_ID),
                    tuple(older.id(), older.stoppedAt(), older.stoppedBy()),
                    tuple(other.id(), other.stoppedAt(), other.stoppedBy())
                );
        }

        @Test
        void should_audit_the_stop_once() {
            // Given
            givenARunningSession();
            givenAnOlderStoppedSession();

            // When
            stopTheApi();

            // Then
            assertThat(fixture.audits.storage())
                .singleElement()
                .satisfies(audit ->
                    assertSoftly(softly -> {
                        softly.assertThat(audit.getReferenceId()).isEqualTo(API_ID);
                        softly.assertThat(audit.getEvent()).isEqualTo("LIVE_SESSION_STOPPED");
                        softly.assertThat(audit.getUser()).isEqualTo(USER_ID);
                    })
                );
        }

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
        void should_write_nothing_when_the_latest_session_has_ended(String state, UnaryOperator<LiveSession.LiveSessionBuilder> ended) {
            // Given
            var latest = fixture.givenASession(ended);
            var older = givenAnOlderStoppedSession();

            // When
            stopTheApi();

            // Then
            assertSoftly(softly -> {
                softly.assertThat(fixture.sessions.sessions()).as("sessions").containsExactly(latest, older);
                softly.assertThat(fixture.overlay.withdrawn()).as("withdrawn").isEmpty();
                softly.assertThat(fixture.audits.storage()).as("audits").isEmpty();
            });
        }

        @Test
        void should_write_nothing_for_an_api_without_sessions() {
            // Given
            var other = givenASessionOfAnotherApi();

            // When
            stopTheApi();

            // Then
            assertSoftly(softly -> {
                softly.assertThat(fixture.sessions.sessions()).as("sessions").containsExactly(other);
                softly.assertThat(fixture.overlay.withdrawn()).as("withdrawn").isEmpty();
                softly.assertThat(fixture.audits.storage()).as("audits").isEmpty();
            });
        }
    }

    /** A failure fails the deletion of the API, which stays stored: the sessions stay too, so a replay finds them. */
    @Nested
    class Failure {

        @Test
        void should_keep_every_session_when_the_withdrawal_fails() {
            // Given
            var failure = new TechnicalManagementException("publication store unavailable");
            var running = givenARunningSession();
            var older = givenAnOlderStoppedSession();
            fixture.overlay.failToWithdraw(failure);

            // When
            var thrown = catchThrowable(() -> deleteTheApi());

            // Then
            assertThat(thrown).isSameAs(failure);
            assertThat(fixture.sessions.sessions()).containsExactly(running, older);
        }

        @Test
        void should_keep_the_stopped_sessions_when_their_deletion_fails() {
            // Given
            var failure = new TechnicalDomainException("session store unavailable");
            givenARunningSession();
            fixture.sessions.failToDelete(failure);

            // When
            var thrown = catchThrowable(() -> deleteTheApi());

            // Then
            assertThat(thrown).isSameAs(failure);
            assertThat(fixture.sessions.sessions()).extracting(LiveSession::stoppedBy).containsExactly(USER_ID);
        }

        @Test
        void should_delete_the_sessions_on_a_replay_after_a_failed_withdrawal() {
            // Given
            givenARunningSession();
            fixture.overlay.failToWithdraw(new TechnicalManagementException("publication store unavailable"));
            catchThrowable(() -> deleteTheApi());
            fixture.overlay.failToWithdraw(null);

            // When
            deleteTheApi();

            // Then
            assertSoftly(softly -> {
                softly.assertThat(fixture.sessions.sessions()).as("sessions").isEmpty();
                softly.assertThat(fixture.audits.storage()).as("audits").hasSize(1);
            });
        }
    }
}
