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
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.USER_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import io.gravitee.gamma.rest.core.live_session.LiveSessionFixture;
import io.gravitee.gamma.rest.core.live_session.exception.LiveSessionNotFoundException;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class FindLiveSessionUseCaseTest {

    private final LiveSessionFixture fixture = new LiveSessionFixture();

    private LiveSession find(String sessionId) {
        return fixture.findLiveSession.execute(new FindLiveSessionUseCase.Input(ENVIRONMENT_ID, sessionId)).session();
    }

    @Nested
    class Session {

        @Test
        void should_read_the_session_as_it_is_stored() {
            // Given
            var stored = fixture.givenASession(session -> session.stoppedAt(NOW).stoppedBy(USER_ID));

            // When
            var found = find(SESSION_ID);

            // Then
            assertThat(found).isEqualTo(stored);
        }

        @Test
        void should_read_that_session_among_those_of_its_api() {
            // Given
            fixture.givenSessions(3);

            // When
            var found = find("session-2");

            // Then
            assertThat(found.id()).isEqualTo("session-2");
        }

        @Test
        void should_read_no_users() {
            // Given
            fixture.givenASession(session -> session.stoppedAt(NOW).stoppedBy(USER_ID));

            // When
            find(SESSION_ID);

            // Then
            assertThat(fixture.userReads).isEmpty();
        }
    }

    @Nested
    class Refusal {

        @Test
        void should_not_find_a_session_that_does_not_exist() {
            // When
            var failure = catchThrowable(() -> find("unknown"));

            // Then
            assertThat(failure).isInstanceOf(LiveSessionNotFoundException.class).hasMessage("Live session 'unknown' not found");
        }

        @Test
        void should_not_find_a_session_of_another_environment() {
            // Given
            fixture.givenASession(session -> session.environmentId("another-environment"));

            // When
            var failure = catchThrowable(() -> find(SESSION_ID));

            // Then
            assertThat(failure).isInstanceOf(LiveSessionNotFoundException.class).hasMessage("Live session 'session-id' not found");
        }
    }
}
