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
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.SESSION_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.TEN_MINUTES;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.USER_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.anAuditInfo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.apim.core.audit.model.AuditEntity;
import io.gravitee.apim.core.exception.ConflictDomainException;
import io.gravitee.apim.core.exception.TechnicalDomainException;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.gamma.rest.core.live_session.LiveSessionFixture;
import io.gravitee.gamma.rest.core.live_session.exception.LiveSessionNotFoundException;
import io.gravitee.gamma.rest.core.live_session.exception.LiveSessionStillRunningException;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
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
class DeleteLiveSessionUseCaseTest {

    private static final Instant DELETION = NOW.plusMillis(TEN_MINUTES).plusSeconds(60);
    private static final String STARTER_ID = "starter-id";

    private final LiveSessionFixture fixture = new LiveSessionFixture();

    @BeforeEach
    void setUp() {
        givenNow(DELETION);
    }

    @AfterAll
    static void tearDown() {
        TimeProvider.overrideClock(Clock.systemDefaultZone());
    }

    private static void givenNow(Instant now) {
        TimeProvider.overrideClock(Clock.fixed(now, ZoneOffset.UTC));
    }

    private void delete(String sessionId) {
        fixture.deleteLiveSession.execute(new DeleteLiveSessionUseCase.Input(anAuditInfo(), sessionId));
    }

    /** Started at {@code NOW} by another user than the caller, and stopped a second later. */
    private LiveSession givenAStoppedSession() {
        return fixture.givenASession(session -> session.createdBy(STARTER_ID).stoppedAt(NOW.plusSeconds(1)).stoppedBy(STARTER_ID));
    }

    @Nested
    class EndedSession {

        static Stream<Arguments> endedSessions() {
            return Stream.of(
                Arguments.of(
                    "stopped",
                    (UnaryOperator<LiveSession.LiveSessionBuilder>) session -> session.stoppedAt(NOW.plusSeconds(1)).stoppedBy(STARTER_ID)
                ),
                Arguments.of("expired", (UnaryOperator<LiveSession.LiveSessionBuilder>) session -> session),
                Arguments.of(
                    "expiring right now",
                    (UnaryOperator<LiveSession.LiveSessionBuilder>) session -> session.createdAt(DELETION.minusMillis(TEN_MINUTES))
                )
            );
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("endedSessions")
        void should_delete_an_ended_session(String state, UnaryOperator<LiveSession.LiveSessionBuilder> customizer) {
            // Given
            fixture.givenASession(session -> customizer.apply(session.createdBy(STARTER_ID)));

            // When
            delete(SESSION_ID);

            // Then
            assertThat(fixture.sessions.sessions()).isEmpty();
        }

        @Test
        void should_delete_that_session_and_no_other() {
            // Given
            var other = fixture.givenASession(session -> session.id("other-session").apiId("another-api"));
            var sameApi = fixture.givenASession(session -> session.id("older-session").createdAt(NOW.minusSeconds(3600)));
            givenAStoppedSession();

            // When
            delete(SESSION_ID);

            // Then
            assertThat(fixture.sessions.sessions()).containsExactly(other, sameApi);
        }

        @Test
        void should_leave_the_event_of_the_session_to_the_gateways() {
            // Given
            givenAStoppedSession();

            // When
            delete(SESSION_ID);

            // Then
            assertSoftly(softly -> {
                softly.assertThat(fixture.overlay.published()).as("published").isEmpty();
                softly.assertThat(fixture.overlay.withdrawn()).as("withdrawn").isEmpty();
            });
        }
    }

    @Nested
    class Audit {

        @Test
        void should_audit_the_deletion_on_the_api() {
            // Given
            givenAStoppedSession();

            // When
            delete(SESSION_ID);

            // Then
            assertThat(fixture.audits.storage())
                .singleElement()
                .satisfies(audit ->
                    assertSoftly(softly -> {
                        softly.assertThat(audit.getOrganizationId()).isEqualTo(ORGANIZATION_ID);
                        softly.assertThat(audit.getEnvironmentId()).isEqualTo(ENVIRONMENT_ID);
                        softly.assertThat(audit.getReferenceType()).isEqualTo(AuditEntity.AuditReferenceType.API);
                        softly.assertThat(audit.getReferenceId()).isEqualTo(API_ID);
                        softly.assertThat(audit.getEvent()).isEqualTo("LIVE_SESSION_DELETED");
                        softly.assertThat(audit.getUser()).isEqualTo(USER_ID);
                        softly.assertThat(audit.getProperties()).isEqualTo(Map.of("LIVE_SESSION", SESSION_ID));
                        softly.assertThat(audit.getCreatedAt()).isEqualTo(DELETION.atZone(ZoneOffset.UTC));
                    })
                );
        }

        @Test
        void should_audit_the_deletion_at_the_millisecond_the_stores_keep() {
            // Given
            givenAStoppedSession();
            givenNow(DELETION.plusNanos(999_999));

            // When
            delete(SESSION_ID);

            // Then
            assertThat(fixture.audits.storage())
                .singleElement()
                .extracting(AuditEntity::getCreatedAt)
                .isEqualTo(DELETION.atZone(ZoneOffset.UTC));
        }

        /** The old value is the session deleted, and there is no new value: every field of the session is removed. */
        @Test
        void should_record_the_session_deleted_as_the_old_value() throws Exception {
            // Given
            givenAStoppedSession();

            // When
            delete(SESSION_ID);

            // Then
            var patch = new ObjectMapper().readTree(fixture.audits.storage().getFirst().getPatch());
            var operations = patch.valueStream().toList();
            assertSoftly(softly -> {
                softly
                    .assertThat(operations)
                    .extracting(operation -> operation.path("op").asText())
                    .containsOnly("remove");
                softly
                    .assertThat(operations)
                    .extracting(operation -> operation.path("path").asText())
                    .contains("/id", "/apiId", "/name", "/createdBy", "/stoppedAt", "/stoppedBy");
            });
        }
    }

    @Nested
    class RunningSession {

        @Test
        void should_refuse_to_delete_a_running_session() {
            // Given
            var running = fixture.givenASession(session -> session.createdAt(DELETION.minusSeconds(60)));

            // When
            var failure = catchThrowable(() -> delete(SESSION_ID));

            // Then
            assertThat(failure)
                .isInstanceOf(LiveSessionStillRunningException.class)
                .isInstanceOf(ConflictDomainException.class)
                .hasMessage("Live session 'session-id' is running. Stop it before deleting it.");
            assertThat(fixture.sessions.sessions()).containsExactly(running);
            shouldHaveAuditedNothing();
        }

        @Test
        void should_delete_a_session_once_it_is_stopped() {
            // Given
            fixture.givenASession(session -> session.createdAt(DELETION.minusSeconds(60)));
            catchThrowable(() -> delete(SESSION_ID));
            fixture.stopLiveSession.execute(new StopLiveSessionUseCase.Input(anAuditInfo(), SESSION_ID));

            // When
            delete(SESSION_ID);

            // Then
            assertThat(fixture.sessions.sessions()).isEmpty();
            assertThat(fixture.audits.storage())
                .extracting(AuditEntity::getEvent)
                .containsExactly("LIVE_SESSION_STOPPED", "LIVE_SESSION_DELETED");
        }
    }

    @Nested
    class Refusal {

        @Test
        void should_not_find_a_session_that_does_not_exist() {
            // When
            var failure = catchThrowable(() -> delete("unknown"));

            // Then
            assertThat(failure).isInstanceOf(LiveSessionNotFoundException.class).hasMessage("Live session 'unknown' not found");
            shouldHaveAuditedNothing();
        }

        @Test
        void should_not_find_a_session_of_another_environment() {
            // Given
            var other = fixture.givenASession(session -> session.environmentId("another-environment").stoppedAt(NOW.plusSeconds(1)));

            // When
            var failure = catchThrowable(() -> delete(SESSION_ID));

            // Then
            assertThat(failure).isInstanceOf(LiveSessionNotFoundException.class).hasMessage("Live session 'session-id' not found");
            assertThat(fixture.sessions.sessions()).containsExactly(other);
            shouldHaveAuditedNothing();
        }
    }

    @Nested
    class Failure {

        @Test
        void should_audit_nothing_when_the_session_cannot_be_deleted() {
            // Given
            var failure = new TechnicalDomainException("session store unavailable");
            var stopped = givenAStoppedSession();
            fixture.sessions.failToDelete(failure);

            // When
            var thrown = catchThrowable(() -> delete(SESSION_ID));

            // Then
            assertThat(thrown).isSameAs(failure);
            assertThat(fixture.sessions.sessions()).containsExactly(stopped);
            shouldHaveAuditedNothing();
        }
    }

    private void shouldHaveAuditedNothing() {
        assertThat(fixture.audits.storage()).as("audits").isEmpty();
    }
}
