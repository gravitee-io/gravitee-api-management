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
import io.gravitee.apim.core.exception.TechnicalDomainException;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.gamma.rest.core.live_session.LiveSessionFixture;
import io.gravitee.gamma.rest.core.live_session.exception.LiveSessionNameTooLongException;
import io.gravitee.gamma.rest.core.live_session.exception.LiveSessionNameWithControlCharactersException;
import io.gravitee.gamma.rest.core.live_session.exception.LiveSessionNotFoundException;
import io.gravitee.gamma.rest.core.live_session.exception.MissingLiveSessionNameException;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import io.gravitee.gamma.rest.core.live_session.model.UpdateLiveSessionCommand;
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
import org.junit.jupiter.params.provider.ValueSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class UpdateLiveSessionUseCaseTest {

    private static final Instant RENAME = NOW.plusSeconds(60);
    private static final String STARTER_ID = "starter-id";
    private static final String NEW_NAME = "Bug du header";

    private final LiveSessionFixture fixture = new LiveSessionFixture();

    @BeforeEach
    void setUp() {
        givenNow(RENAME);
    }

    @AfterAll
    static void tearDown() {
        TimeProvider.overrideClock(Clock.systemDefaultZone());
    }

    private static void givenNow(Instant now) {
        TimeProvider.overrideClock(Clock.fixed(now, ZoneOffset.UTC));
    }

    private UpdateLiveSessionUseCase.Output rename(String sessionId, String name) {
        return fixture.updateLiveSession.execute(
            new UpdateLiveSessionUseCase.Input(anAuditInfo(), sessionId, new UpdateLiveSessionCommand(name))
        );
    }

    /** Started at {@code NOW} for ten minutes by another user than the caller, and named "Slow checkout". */
    private LiveSession givenARunningSession() {
        return fixture.givenASession(session -> session.createdBy(STARTER_ID));
    }

    private static LiveSession stopped(LiveSession session) {
        return session.toBuilder().stoppedAt(NOW.plusMillis(1)).stoppedBy(USER_ID).build();
    }

    @Nested
    class Name {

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
            rename(SESSION_ID, name);

            // Then
            assertThat(fixture.sessions.sessions()).extracting(LiveSession::name).containsExactly(NEW_NAME);
        }

        @Test
        void should_rename_that_session_and_no_other() {
            // Given
            var other = fixture.givenASession(session -> session.id("other-session"));
            givenARunningSession();

            // When
            rename(SESSION_ID, NEW_NAME);

            // Then
            assertThat(fixture.sessions.sessions()).contains(other);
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
                    (UnaryOperator<LiveSession.LiveSessionBuilder>) session -> session.createdAt(RENAME.minusMillis(TEN_MINUTES))
                )
            );
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("endedSessions")
        void should_rename_an_ended_session_and_keep_how_it_ended(String state, UnaryOperator<LiveSession.LiveSessionBuilder> customizer) {
            // Given
            var ended = fixture.givenASession(customizer);

            // When
            rename(SESSION_ID, NEW_NAME);

            // Then
            assertThat(fixture.sessions.sessions()).containsExactly(ended.toBuilder().name(NEW_NAME).build());
        }
    }

    @Nested
    class Answer {

        @Test
        void should_answer_the_session_with_its_new_name() {
            // Given
            var running = givenARunningSession();

            // When
            var output = rename(SESSION_ID, NEW_NAME);

            // Then
            assertThat(output.session().session()).isEqualTo(running.toBuilder().name(NEW_NAME).build());
        }

        @Test
        void should_name_the_creator_and_the_stopper_of_the_session() {
            // Given
            fixture.givenAUser(STARTER_ID, "Jane", "Doe");
            fixture.givenAUser(USER_ID, "John", "Smith");
            fixture.givenASession(session -> session.createdBy(STARTER_ID).stoppedAt(NOW.plusMillis(1)).stoppedBy(USER_ID));

            // When
            var output = rename(SESSION_ID, NEW_NAME);

            // Then
            assertSoftly(softly -> {
                softly.assertThat(output.session().createdBy().displayName()).isEqualTo("Jane Doe");
                softly.assertThat(output.session().stoppedBy().displayName()).isEqualTo("John Smith");
            });
        }

        /** A stop saved between the read of the session and its rename is kept, and answered. */
        @Test
        void should_answer_the_session_the_store_holds_after_the_rename() {
            // Given
            var running = givenARunningSession();
            fixture.sessions.beforeTheNextNameUpdate(() -> fixture.sessions.stop(SESSION_ID, NOW.plusMillis(1), USER_ID));

            // When
            var output = rename(SESSION_ID, NEW_NAME);

            // Then
            var expected = stopped(running).toBuilder().name(NEW_NAME).build();
            assertThat(output.session().session()).isEqualTo(expected);
            assertThat(fixture.sessions.sessions()).containsExactly(expected);
        }
    }

    @Nested
    class SameName {

        @ParameterizedTest
        @ValueSource(strings = { "Slow checkout", "  Slow   checkout " })
        void should_answer_the_session_and_write_nothing_for_the_name_it_already_has(String name) {
            // Given
            var running = givenARunningSession();
            fixture.sessions.failToUpdateName(new TechnicalDomainException("no name should be written"));

            // When
            var output = rename(SESSION_ID, name);

            // Then
            assertSoftly(softly -> {
                softly.assertThat(output.session().session()).as("answer").isEqualTo(running);
                softly.assertThat(fixture.sessions.sessions()).as("sessions").containsExactly(running);
                softly.assertThat(fixture.audits.storage()).as("audits").isEmpty();
            });
        }
    }

    @Nested
    class Audit {

        @Test
        void should_audit_the_rename_on_the_api() {
            // Given
            givenARunningSession();

            // When
            rename(SESSION_ID, NEW_NAME);

            // Then
            assertThat(fixture.audits.storage())
                .singleElement()
                .satisfies(audit ->
                    assertSoftly(softly -> {
                        softly.assertThat(audit.getOrganizationId()).isEqualTo(ORGANIZATION_ID);
                        softly.assertThat(audit.getEnvironmentId()).isEqualTo(ENVIRONMENT_ID);
                        softly.assertThat(audit.getReferenceType()).isEqualTo(AuditEntity.AuditReferenceType.API);
                        softly.assertThat(audit.getReferenceId()).isEqualTo(API_ID);
                        softly.assertThat(audit.getEvent()).isEqualTo("LIVE_SESSION_UPDATED");
                        softly.assertThat(audit.getUser()).isEqualTo(USER_ID);
                        softly.assertThat(audit.getProperties()).isEqualTo(Map.of("LIVE_SESSION", SESSION_ID));
                        softly.assertThat(audit.getCreatedAt()).isEqualTo(RENAME.atZone(ZoneOffset.UTC));
                    })
                );
        }

        @Test
        void should_audit_at_the_millisecond_the_stores_keep() {
            // Given
            givenARunningSession();
            givenNow(RENAME.plusNanos(999_999));

            // When
            rename(SESSION_ID, NEW_NAME);

            // Then
            assertThat(fixture.audits.storage()).extracting(AuditEntity::getCreatedAt).containsExactly(RENAME.atZone(ZoneOffset.UTC));
        }

        @Test
        void should_record_the_new_name_only() throws Exception {
            // Given
            givenARunningSession();

            // When
            rename(SESSION_ID, NEW_NAME);

            // Then
            shouldHaveRecordedTheNewNameOnly();
        }

        /** The stop is recorded by its own audit: the rename records the session it read, with its new name. */
        @Test
        void should_record_the_new_name_only_when_a_stop_is_saved_meanwhile() throws Exception {
            // Given
            givenARunningSession();
            fixture.sessions.beforeTheNextNameUpdate(() -> fixture.sessions.stop(SESSION_ID, NOW.plusMillis(1), USER_ID));

            // When
            rename(SESSION_ID, NEW_NAME);

            // Then
            shouldHaveRecordedTheNewNameOnly();
        }

        private void shouldHaveRecordedTheNewNameOnly() throws Exception {
            var patch = new ObjectMapper().readTree(fixture.audits.storage().getFirst().getPatch());
            assertThat(patch.valueStream().toList())
                .singleElement()
                .satisfies(operation ->
                    assertSoftly(softly -> {
                        softly.assertThat(operation.path("op").asText()).isEqualTo("replace");
                        softly.assertThat(operation.path("path").asText()).isEqualTo("/name");
                        softly.assertThat(operation.path("value").asText()).isEqualTo(NEW_NAME);
                    })
                );
        }
    }

    @Nested
    class Refusal {

        @Test
        void should_not_find_a_session_that_does_not_exist() {
            // When
            var failure = catchThrowable(() -> rename("unknown", NEW_NAME));

            // Then
            assertThat(failure).isInstanceOf(LiveSessionNotFoundException.class).hasMessage("Live session 'unknown' not found");
            assertThat(fixture.audits.storage()).isEmpty();
        }

        @Test
        void should_not_find_a_session_of_another_environment() {
            // Given
            var other = fixture.givenASession(session -> session.environmentId("another-environment"));

            // When
            var failure = catchThrowable(() -> rename(SESSION_ID, NEW_NAME));

            // Then
            assertThat(failure).isInstanceOf(LiveSessionNotFoundException.class).hasMessage("Live session 'session-id' not found");
            shouldHaveWrittenNothing(other);
        }

        @Test
        void should_look_for_the_session_before_checking_the_name() {
            // When
            var failure = catchThrowable(() -> rename("unknown", " "));

            // Then
            assertThat(failure).isInstanceOf(LiveSessionNotFoundException.class);
        }

        static Stream<Arguments> refusedNames() {
            return Stream.of(
                Arguments.of("missing", null, MissingLiveSessionNameException.class),
                Arguments.of("blank", " \n\t", MissingLiveSessionNameException.class),
                Arguments.of("longer than 256 characters", "a".repeat(257), LiveSessionNameTooLongException.class),
                Arguments.of("with a control character", "Bug\u0007 du header", LiveSessionNameWithControlCharactersException.class)
            );
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("refusedNames")
        void should_refuse_a_name_and_write_nothing(String caseName, String name, Class<? extends Throwable> expectedRefusal) {
            // Given
            var running = givenARunningSession();

            // When
            var failure = catchThrowable(() -> rename(SESSION_ID, name));

            // Then
            assertThat(failure).isInstanceOf(expectedRefusal);
            shouldHaveWrittenNothing(running);
        }

        private void shouldHaveWrittenNothing(LiveSession stored) {
            assertSoftly(softly -> {
                softly.assertThat(fixture.sessions.sessions()).as("sessions").containsExactly(stored);
                softly.assertThat(fixture.audits.storage()).as("audits").isEmpty();
            });
        }
    }

    @Nested
    class Failure {

        @Test
        void should_audit_nothing_when_the_name_cannot_be_saved() {
            // Given
            var failure = new TechnicalDomainException("session store unavailable");
            var running = givenARunningSession();
            fixture.sessions.failToUpdateName(failure);

            // When
            var thrown = catchThrowable(() -> rename(SESSION_ID, NEW_NAME));

            // Then
            assertThat(thrown).isSameAs(failure);
            assertSoftly(softly -> {
                softly.assertThat(fixture.sessions.sessions()).as("sessions").containsExactly(running);
                softly.assertThat(fixture.audits.storage()).as("audits").isEmpty();
            });
        }

        @Test
        void should_audit_nothing_for_a_session_deleted_before_its_name_is_saved() {
            // Given
            var deleted = new LiveSessionNotFoundException(SESSION_ID);
            givenARunningSession();
            fixture.sessions.failToUpdateName(deleted);

            // When
            var thrown = catchThrowable(() -> rename(SESSION_ID, NEW_NAME));

            // Then
            assertThat(thrown).isSameAs(deleted);
            assertThat(fixture.audits.storage()).isEmpty();
        }
    }
}
