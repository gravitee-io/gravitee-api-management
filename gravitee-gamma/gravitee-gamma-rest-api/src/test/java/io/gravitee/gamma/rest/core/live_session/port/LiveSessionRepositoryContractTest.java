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
package io.gravitee.gamma.rest.core.live_session.port;

import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.API_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.NOW;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.USER_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.aLiveSession;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import io.gravitee.gamma.rest.core.live_session.port.repository.LiveSessionRepository;
import java.util.Set;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/** The behaviour every {@link LiveSessionRepository} must honour, whatever store sits behind it. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
public abstract class LiveSessionRepositoryContractTest {

    protected abstract LiveSessionRepository repository();

    @Test
    void should_answer_the_created_session_as_it_was_given() {
        // Given
        var session = aLiveSession().build();

        // When
        var created = repository().create(session);

        // Then
        assertThat(created).isEqualTo(session);
    }

    @Test
    void should_read_back_every_field_of_a_session() {
        // Given
        var session = aLiveSession()
            .filters(new LiveSession.Filters(Set.of("GET", "POST"), Set.of("/checkout"), Set.of(500, 503)))
            .stoppedAt(NOW.plusMillis(1))
            .stoppedBy(USER_ID)
            .build();
        repository().create(session);

        // When
        var latest = repository().findLatestByApiId(API_ID);

        // Then
        assertThat(latest).contains(session);
    }

    @Test
    void should_read_back_three_empty_sets_for_a_session_without_filters() {
        // Given
        repository().create(aLiveSession().filters(LiveSession.Filters.none()).build());

        // When
        var latest = repository().findLatestByApiId(API_ID);

        // Then
        assertThat(latest).get().extracting(LiveSession::filters).isEqualTo(new LiveSession.Filters(Set.of(), Set.of(), Set.of()));
    }

    @Test
    void should_find_the_newest_session_of_the_api() {
        // Given
        repository().create(aLiveSession().id("newest").createdAt(NOW).build());
        repository().create(aLiveSession().id("older").createdAt(NOW.minusMillis(1)).build());
        repository().create(aLiveSession().id("of-another-api").apiId("another-api").createdAt(NOW.plusMillis(1)).build());

        // When
        var latest = repository().findLatestByApiId(API_ID);

        // Then
        assertThat(latest).get().extracting(LiveSession::id).isEqualTo("newest");
    }

    @Test
    void should_find_no_session_for_an_api_that_has_none() {
        // When
        var latest = repository().findLatestByApiId(API_ID);

        // Then
        assertThat(latest).isEmpty();
    }

    @Test
    void should_delete_that_session_and_no_other() {
        // Given
        repository().create(aLiveSession().id("kept").createdAt(NOW.minusMillis(1)).build());
        repository().create(aLiveSession().id("deleted").createdAt(NOW).build());

        // When
        repository().delete("deleted");

        // Then
        assertThat(repository().findLatestByApiId(API_ID)).get().extracting(LiveSession::id).isEqualTo("kept");
    }

    @Test
    void should_accept_the_deletion_of_a_session_that_does_not_exist() {
        // When
        var failure = catchThrowable(() -> repository().delete("unknown"));

        // Then
        assertThat(failure).isNull();
    }
}
