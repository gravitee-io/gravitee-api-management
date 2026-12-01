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
package io.gravitee.gamma.rest.core.live_session.domain_service;

import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.NOW;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.USER_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.aLiveSession;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import io.gravitee.gamma.rest.core.live_session.LiveSessionFixture;
import io.gravitee.gamma.rest.core.live_session.model.LiveSessionWithUsers;
import java.util.List;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LiveSessionUsersDomainServiceTest {

    private static final String OTHER_USER_ID = "other-user-id";

    private final LiveSessionFixture fixture = new LiveSessionFixture();

    @Test
    void should_name_the_users_of_a_stopped_session() {
        // Given
        fixture.givenAUser(USER_ID, "Jane", "Doe");
        fixture.givenAUser(OTHER_USER_ID, "John", "Smith");
        var session = aLiveSession().stoppedAt(NOW).stoppedBy(OTHER_USER_ID).build();

        // When
        var named = fixture.liveSessionUsers.withUsers(session);

        // Then
        assertSoftly(softly -> {
            softly.assertThat(named.session()).isEqualTo(session);
            softly.assertThat(named.createdBy().displayName()).isEqualTo("Jane Doe");
            softly.assertThat(named.stoppedBy().displayName()).isEqualTo("John Smith");
        });
    }

    @Test
    void should_name_no_stopper_when_nobody_stopped_the_session() {
        // Given
        fixture.givenAUser(USER_ID, "Jane", "Doe");
        var session = aLiveSession().build();

        // When
        var named = fixture.liveSessionUsers.withUsers(session);

        // Then
        assertSoftly(softly -> {
            softly.assertThat(named.createdBy().displayName()).isEqualTo("Jane Doe");
            softly.assertThat(named.stoppedBy()).isNull();
        });
    }

    @Test
    void should_keep_the_name_of_a_deleted_user() {
        // Given
        fixture.givenADeletedUser(USER_ID, "Jane", "Doe");
        var session = aLiveSession().build();

        // When
        var named = fixture.liveSessionUsers.withUsers(session);

        // Then
        assertSoftly(softly -> {
            softly.assertThat(named.createdBy().getId()).isEqualTo(USER_ID);
            softly.assertThat(named.createdBy().displayName()).isEqualTo("Jane Doe");
        });
    }

    @Test
    void should_keep_the_id_of_a_user_who_no_longer_exists() {
        // Given
        var session = aLiveSession().build();

        // When
        var named = fixture.liveSessionUsers.withUsers(session);

        // Then
        assertSoftly(softly -> {
            softly.assertThat(named.createdBy().getId()).isEqualTo(USER_ID);
            softly.assertThat(named.createdBy().displayName()).isNull();
        });
    }

    @Nested
    class WithSeveralSessions {

        @Test
        void should_name_the_users_of_each_session_in_the_order_given() {
            // Given
            fixture.givenAUser(USER_ID, "Jane", "Doe");
            fixture.givenAUser(OTHER_USER_ID, "John", "Smith");
            var running = aLiveSession().id("running").createdBy(OTHER_USER_ID).build();
            var stopped = aLiveSession().id("stopped").stoppedAt(NOW).stoppedBy(OTHER_USER_ID).build();

            // When
            var named = fixture.liveSessionUsers.withUsers(List.of(running, stopped));

            // Then
            assertSoftly(softly -> {
                softly.assertThat(named).extracting(LiveSessionWithUsers::session).containsExactly(running, stopped);
                softly.assertThat(named.getFirst().createdBy().displayName()).isEqualTo("John Smith");
                softly.assertThat(named.getFirst().stoppedBy()).isNull();
                softly.assertThat(named.getLast().createdBy().displayName()).isEqualTo("Jane Doe");
                softly.assertThat(named.getLast().stoppedBy().displayName()).isEqualTo("John Smith");
            });
        }

        @Test
        void should_keep_the_id_of_a_user_who_no_longer_exists() {
            // Given
            var session = aLiveSession().build();

            // When
            var named = fixture.liveSessionUsers.withUsers(List.of(session));

            // Then
            assertSoftly(softly -> {
                softly.assertThat(named.getFirst().createdBy().getId()).isEqualTo(USER_ID);
                softly.assertThat(named.getFirst().createdBy().displayName()).isNull();
            });
        }

        @Test
        void should_read_every_user_once_and_in_one_query() {
            // Given
            var running = aLiveSession().createdBy(USER_ID).build();
            var stopped = aLiveSession().createdBy(USER_ID).stoppedAt(NOW).stoppedBy(OTHER_USER_ID).build();

            // When
            fixture.liveSessionUsers.withUsers(List.of(running, stopped));

            // Then
            assertThat(fixture.userReads).containsExactly(List.of(USER_ID, OTHER_USER_ID));
        }

        @Test
        void should_answer_an_empty_list_for_no_session() {
            // When
            var named = fixture.liveSessionUsers.withUsers(List.of());

            // Then
            assertThat(named).isEmpty();
        }
    }
}
