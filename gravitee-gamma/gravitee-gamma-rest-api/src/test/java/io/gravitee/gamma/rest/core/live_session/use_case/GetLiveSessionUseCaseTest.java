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

import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.ENVIRONMENT_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.NOW;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.SESSION_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.TEN_MINUTES;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.USER_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import io.gravitee.gamma.rest.core.live_session.LiveSessionFixture;
import io.gravitee.gamma.rest.core.live_session.exception.LiveSessionNotFoundException;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import io.gravitee.gamma.rest.core.live_session.model.LiveSessionWithUsers;
import java.util.List;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class GetLiveSessionUseCaseTest {

    private static final String OTHER_USER_ID = "other-user-id";

    private final LiveSessionFixture fixture = new LiveSessionFixture();

    private LiveSessionWithUsers get(String sessionId) {
        return fixture.getLiveSession.execute(new GetLiveSessionUseCase.Input(ENVIRONMENT_ID, sessionId)).session();
    }

    @Nested
    class Session {

        static Stream<Arguments> sessions() {
            return Stream.of(
                Arguments.of("running", (UnaryOperator<LiveSession.LiveSessionBuilder>) session -> session.createdAt(NOW)),
                Arguments.of(
                    "stopped",
                    (UnaryOperator<LiveSession.LiveSessionBuilder>) session -> session.stoppedAt(NOW.plusMillis(1)).stoppedBy(USER_ID)
                ),
                Arguments.of(
                    "expired",
                    (UnaryOperator<LiveSession.LiveSessionBuilder>) session -> session.createdAt(NOW.minusMillis(2 * TEN_MINUTES))
                )
            );
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("sessions")
        void should_read_a_session_whatever_its_state(String state, UnaryOperator<LiveSession.LiveSessionBuilder> customizer) {
            // Given
            fixture.givenADeployedApi();
            var stored = fixture.givenASession(customizer);

            // When
            var read = get(SESSION_ID);

            // Then
            assertThat(read.session()).isEqualTo(stored);
        }

        @Test
        void should_read_that_session_among_those_of_its_api() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenSessions(3);

            // When
            var read = get("session-2");

            // Then
            assertThat(read.session().id()).isEqualTo("session-2");
        }

        @Test
        void should_read_a_session_whose_api_is_not_stored() {
            // Given
            var stored = fixture.givenASession(session -> session);

            // When
            var read = get(SESSION_ID);

            // Then
            assertThat(read.session()).isEqualTo(stored);
        }
    }

    @Nested
    class Users {

        @Test
        void should_name_the_creator_and_the_stopper_of_the_session() {
            // Given
            fixture.givenAUser(USER_ID, "Jane", "Doe");
            fixture.givenAUser(OTHER_USER_ID, "John", "Smith");
            fixture.givenASession(session -> session.stoppedAt(NOW).stoppedBy(OTHER_USER_ID));

            // When
            var read = get(SESSION_ID);

            // Then
            assertSoftly(softly -> {
                softly.assertThat(read.createdBy().displayName()).isEqualTo("Jane Doe");
                softly.assertThat(read.stoppedBy().displayName()).isEqualTo("John Smith");
            });
        }

        @Test
        void should_name_no_stopper_for_a_session_never_stopped() {
            // Given
            fixture.givenASession(session -> session);

            // When
            var read = get(SESSION_ID);

            // Then
            assertThat(read.stoppedBy()).isNull();
        }

        @Test
        void should_keep_only_the_id_of_a_user_without_a_row() {
            // Given
            fixture.givenASession(session -> session);

            // When
            var read = get(SESSION_ID);

            // Then
            assertSoftly(softly -> {
                softly.assertThat(read.createdBy().getId()).isEqualTo(USER_ID);
                softly.assertThat(read.createdBy().displayName()).isNull();
            });
        }

        @Test
        void should_keep_the_name_of_a_deleted_user() {
            // Given
            fixture.givenADeletedUser(USER_ID, "Jane", "Doe");
            fixture.givenASession(session -> session);

            // When
            var read = get(SESSION_ID);

            // Then
            assertThat(read.createdBy().displayName()).isEqualTo("Jane Doe");
        }

        @Test
        void should_read_the_users_once() {
            // Given
            fixture.givenASession(session -> session.stoppedAt(NOW).stoppedBy(OTHER_USER_ID));

            // When
            get(SESSION_ID);

            // Then
            assertThat(fixture.userReads).containsExactly(List.of(USER_ID, OTHER_USER_ID));
        }
    }

    @Nested
    class Refusal {

        @Test
        void should_not_find_a_session_that_does_not_exist() {
            // When
            var failure = catchThrowable(() -> get("unknown"));

            // Then
            assertThat(failure).isInstanceOf(LiveSessionNotFoundException.class).hasMessage("Live session 'unknown' not found");
        }

        @Test
        void should_not_find_a_session_of_another_environment() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenASession(session -> session.environmentId("another-environment"));

            // When
            var failure = catchThrowable(() -> get(SESSION_ID));

            // Then
            assertThat(failure).isInstanceOf(LiveSessionNotFoundException.class).hasMessage("Live session 'session-id' not found");
        }

        @Test
        void should_not_read_the_users_of_a_session_of_another_environment() {
            // Given
            fixture.givenASession(session -> session.environmentId("another-environment"));

            // When
            catchThrowable(() -> get(SESSION_ID));

            // Then
            assertThat(fixture.userReads).isEmpty();
        }
    }
}
