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
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.ENVIRONMENT_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.NOW;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.SESSION_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.TEN_MINUTES;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.USER_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.aLiveSession;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import io.gravitee.gamma.rest.core.live_session.exception.LiveSessionNotFoundException;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import io.gravitee.gamma.rest.core.live_session.model.LiveSessionSearchQuery;
import io.gravitee.gamma.rest.core.live_session.model.LiveSessionStatus;
import io.gravitee.gamma.rest.core.live_session.port.repository.LiveSessionRepository;
import java.time.Instant;
import java.util.Set;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The behaviour every {@link LiveSessionRepository} must honour, whatever store sits behind it. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
public abstract class LiveSessionRepositoryContractTest {

    protected abstract LiveSessionRepository repository();

    /** Changes the name of a stored session the way another request would, since the port has no rename. */
    protected abstract void renameInTheStore(String sessionId, String name) throws Exception;

    /** A session of ten minutes created at {@code NOW} has expired then, one created two milliseconds later still runs. */
    private static final Instant SEARCHED_AT = NOW.plusMillis(TEN_MINUTES + 1);

    private static LiveSessionSearchQuery.LiveSessionSearchQueryBuilder searched() {
        return LiveSessionSearchQuery.builder().apiId(API_ID).environmentId(ENVIRONMENT_ID).statuses(Set.of());
    }

    /**
     * At {@code SEARCHED_AT}: the newest runs, the one before was stopped while still within its longer duration, so only
     * its stop keeps it from running, and the oldest expired.
     */
    private void createOneSessionOfEachStatus() {
        repository().create(aLiveSession().id("expired").createdAt(NOW).build());
        repository().create(
            aLiveSession()
                .id("stopped")
                .createdAt(NOW.plusMillis(1))
                .duration(2 * TEN_MINUTES)
                .stoppedAt(NOW.plusMillis(1))
                .stoppedBy(USER_ID)
                .build()
        );
        repository().create(aLiveSession().id("running").createdAt(NOW.plusMillis(2)).build());
    }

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
    void should_find_a_session_of_the_environment_with_every_field() {
        // Given
        var session = aLiveSession()
            .filters(new LiveSession.Filters(Set.of("GET", "POST"), Set.of("/checkout"), Set.of(500, 503)))
            .stoppedAt(NOW.plusMillis(1))
            .stoppedBy(USER_ID)
            .build();
        repository().create(session);
        repository().create(aLiveSession().id("another-session").build());

        // When
        var found = repository().findByIdAndEnvironmentId(SESSION_ID, ENVIRONMENT_ID);

        // Then
        assertThat(found).contains(session);
    }

    @Test
    void should_find_no_session_for_an_unknown_id() {
        // Given
        repository().create(aLiveSession().build());

        // When
        var found = repository().findByIdAndEnvironmentId("unknown", ENVIRONMENT_ID);

        // Then
        assertThat(found).isEmpty();
    }

    @Test
    void should_find_no_session_of_another_environment() {
        // Given
        repository().create(aLiveSession().environmentId("another-environment").build());

        // When
        var found = repository().findByIdAndEnvironmentId(SESSION_ID, ENVIRONMENT_ID);

        // Then
        assertThat(found).isEmpty();
    }

    @Test
    void should_find_no_session_stored_without_an_environment() {
        // Given
        repository().create(aLiveSession().environmentId(null).build());

        // When
        var found = repository().findByIdAndEnvironmentId(SESSION_ID, ENVIRONMENT_ID);

        // Then
        assertThat(found).isEmpty();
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
    void should_list_the_sessions_of_the_api_newest_first() {
        // Given
        repository().create(aLiveSession().id("b").createdAt(NOW).build());
        repository().create(aLiveSession().id("a").createdAt(NOW.plusMillis(2)).build());
        repository().create(aLiveSession().id("c").createdAt(NOW.plusMillis(1)).build());

        // When
        var page = repository().findByApiId(API_ID, 1, 10);

        // Then
        assertThat(page.getContent()).extracting(LiveSession::id).containsExactly("a", "c", "b");
    }

    @Test
    void should_list_the_sessions_of_the_same_instant_by_descending_id() {
        // Given
        repository().create(aLiveSession().id("b").createdAt(NOW).build());
        repository().create(aLiveSession().id("c").createdAt(NOW).build());
        repository().create(aLiveSession().id("a").createdAt(NOW).build());

        // When
        var page = repository().findByApiId(API_ID, 1, 10);

        // Then
        assertThat(page.getContent()).extracting(LiveSession::id).containsExactly("c", "b", "a");
    }

    @Test
    void should_list_no_session_of_another_api() {
        // Given
        repository().create(aLiveSession().id("listed").build());
        repository().create(aLiveSession().id("of-another-api").apiId("another-api").build());

        // When
        var page = repository().findByApiId(API_ID, 1, 10);

        // Then
        assertThat(page.getContent()).extracting(LiveSession::id).containsExactly("listed");
        assertThat(page.getTotalElements()).isOne();
    }

    @ParameterizedTest(name = "page {0}")
    @CsvSource({ "1, 'c,b'", "2, 'a'", "3, ''" })
    void should_list_the_page_asked_for_and_count_every_session(int pageNumber, String expectedIds) {
        // Given
        repository().create(aLiveSession().id("a").createdAt(NOW).build());
        repository().create(aLiveSession().id("b").createdAt(NOW.plusMillis(1)).build());
        repository().create(aLiveSession().id("c").createdAt(NOW.plusMillis(2)).build());

        // When
        var page = repository().findByApiId(API_ID, pageNumber, 2);

        // Then
        assertThat(String.join(",", page.getContent().stream().map(LiveSession::id).toList())).isEqualTo(expectedIds);
        assertThat(page.getPageNumber()).isEqualTo(pageNumber);
        assertThat(page.getTotalElements()).isEqualTo(3);
    }

    @Test
    void should_list_an_empty_page_for_an_api_that_has_no_session() {
        // When
        var page = repository().findByApiId(API_ID, 1, 10);

        // Then
        assertThat(page.getContent()).isEmpty();
        assertThat(page.getTotalElements()).isZero();
    }

    @ParameterizedTest
    @CsvSource({ "RUNNING, running", "STOPPED, stopped", "EXPIRED, expired" })
    void should_search_the_sessions_of_one_status(LiveSessionStatus status, String expectedId) {
        // Given
        createOneSessionOfEachStatus();

        // When
        var page = repository().search(searched().statuses(Set.of(status)).now(SEARCHED_AT).build(), 1, 10);

        // Then
        assertThat(page.getContent()).extracting(LiveSession::id).containsExactly(expectedId);
    }

    @Test
    void should_search_every_session_but_the_running_ones_when_searching_the_stopped_and_expired_ones() {
        // Given
        createOneSessionOfEachStatus();

        // When
        var page = repository().search(
            searched().statuses(Set.of(LiveSessionStatus.STOPPED, LiveSessionStatus.EXPIRED)).now(SEARCHED_AT).build(),
            1,
            10
        );

        // Then
        assertThat(page.getContent()).extracting(LiveSession::id).containsExactly("stopped", "expired");
        assertThat(page.getTotalElements()).isEqualTo(2);
    }

    @Test
    void should_search_no_running_session_once_every_session_has_ended() {
        // Given
        createOneSessionOfEachStatus();

        // When
        var page = repository().search(
            searched().statuses(Set.of(LiveSessionStatus.RUNNING)).now(SEARCHED_AT.plusMillis(1)).build(),
            1,
            10
        );

        // Then
        assertThat(page.getContent()).isEmpty();
        assertThat(page.getTotalElements()).isZero();
    }

    @Test
    void should_search_every_session_within_its_duration_as_running() {
        // Given
        repository().create(aLiveSession().id("first").createdAt(NOW).build());
        repository().create(aLiveSession().id("second").createdAt(NOW.plusMillis(1)).build());

        // When
        var page = repository().search(searched().statuses(Set.of(LiveSessionStatus.RUNNING)).now(NOW.plusMillis(1)).build(), 1, 10);

        // Then
        assertThat(page.getContent()).extracting(LiveSession::id).containsExactly("second", "first");
    }

    @Test
    void should_search_the_sessions_created_by_one_user() {
        // Given
        repository().create(aLiveSession().id("mine").createdBy(USER_ID).build());
        repository().create(aLiveSession().id("theirs").createdBy("other-user").build());

        // When
        var page = repository().search(searched().createdBy(USER_ID).build(), 1, 10);

        // Then
        assertThat(page.getContent()).extracting(LiveSession::id).containsExactly("mine");
    }

    @Test
    void should_search_the_sessions_stopped_by_one_user() {
        // Given
        repository().create(aLiveSession().id("mine").stoppedAt(NOW).stoppedBy(USER_ID).build());
        repository().create(aLiveSession().id("theirs").stoppedAt(NOW).stoppedBy("other-user").build());

        // When
        var page = repository().search(searched().stoppedBy(USER_ID).build(), 1, 10);

        // Then
        assertThat(page.getContent()).extracting(LiveSession::id).containsExactly("mine");
    }

    @Test
    void should_search_the_sessions_whose_name_contains_the_text_ignoring_case() {
        // Given
        repository().create(aLiveSession().id("checkout").name("Slow checkout").build());
        repository().create(aLiveSession().id("login").name("Login").build());

        // When
        var page = repository().search(searched().q("CHECK").build(), 1, 10);

        // Then
        assertThat(page.getContent()).extracting(LiveSession::id).containsExactly("checkout");
    }

    @ParameterizedTest(name = "page {0}")
    @CsvSource({ "1, 'c,b'", "2, 'a'", "3, ''" })
    void should_search_the_page_asked_for_and_count_every_session_kept(int pageNumber, String expectedIds) {
        // Given
        repository().create(aLiveSession().id("a").createdAt(NOW.minusMillis(2)).build());
        repository().create(aLiveSession().id("b").createdAt(NOW.minusMillis(1)).build());
        repository().create(aLiveSession().id("c").createdAt(NOW).build());
        repository().create(aLiveSession().id("running").createdAt(NOW.plusMillis(3)).build());

        // When
        var page = repository().search(searched().statuses(Set.of(LiveSessionStatus.EXPIRED)).now(SEARCHED_AT).build(), pageNumber, 2);

        // Then
        assertThat(String.join(",", page.getContent().stream().map(LiveSession::id).toList())).isEqualTo(expectedIds);
        assertThat(page.getPageNumber()).isEqualTo(pageNumber);
        assertThat(page.getTotalElements()).isEqualTo(3);
    }

    @Test
    void should_search_without_filter_what_the_list_returns() {
        // Given
        repository().create(aLiveSession().id("b").createdAt(NOW).build());
        repository().create(aLiveSession().id("c").createdAt(NOW).build());
        repository().create(aLiveSession().id("a").createdAt(NOW.plusMillis(1)).build());

        // When
        var page = repository().search(searched().build(), 1, 10);

        // Then
        assertThat(page.getContent()).isEqualTo(repository().findByApiId(API_ID, 1, 10).getContent());
    }

    @Test
    void should_leave_the_sessions_of_another_api_out_of_the_search() {
        // Given
        repository().create(aLiveSession().id("searched").build());
        repository().create(aLiveSession().id("of-another-api").apiId("another-api").build());

        // When
        var page = repository().search(searched().build(), 1, 10);

        // Then
        assertThat(page.getContent()).extracting(LiveSession::id).containsExactly("searched");
        assertThat(page.getTotalElements()).isOne();
    }

    @Test
    void should_leave_the_sessions_of_the_same_api_in_another_environment_out_of_the_search() {
        // Given
        repository().create(aLiveSession().id("searched").build());
        repository().create(aLiveSession().id("of-another-environment").environmentId("another-environment").build());

        // When
        var page = repository().search(searched().build(), 1, 10);

        // Then
        assertThat(page.getContent()).extracting(LiveSession::id).containsExactly("searched");
        assertThat(page.getTotalElements()).isOne();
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

    @Test
    void should_delete_every_session_of_that_api_and_no_other() {
        // Given
        repository().create(aLiveSession().id("running").createdAt(NOW).build());
        repository().create(aLiveSession().id("stopped").createdAt(NOW.minusMillis(1)).stoppedAt(NOW).stoppedBy(USER_ID).build());
        repository().create(aLiveSession().id("of-another-api").apiId("another-api").build());

        // When
        repository().deleteByApiId(API_ID);

        // Then
        assertSoftly(softly -> {
            softly.assertThat(repository().findByApiId(API_ID, 1, 10).getContent()).as("sessions of the API").isEmpty();
            softly
                .assertThat(repository().findByApiId("another-api", 1, 10).getContent())
                .as("sessions of another API")
                .extracting(LiveSession::id)
                .containsExactly("of-another-api");
        });
    }

    @Test
    void should_accept_the_deletion_of_the_sessions_of_an_api_that_has_none() {
        // Given
        repository().create(aLiveSession().id("of-another-api").apiId("another-api").build());

        // When
        var failure = catchThrowable(() -> repository().deleteByApiId(API_ID));

        // Then
        assertThat(failure).isNull();
        assertThat(repository().findLatestByApiId("another-api")).isPresent();
    }

    @Test
    void should_save_the_stop_of_that_session_and_no_other() {
        // Given
        var other = repository().create(aLiveSession().id("other-session").build());
        var running = repository().create(aLiveSession().build());

        // When
        repository().stop(SESSION_ID, NOW.plusMillis(1), USER_ID);

        // Then
        assertSoftly(softly -> {
            softly
                .assertThat(repository().findByIdAndEnvironmentId(SESSION_ID, ENVIRONMENT_ID))
                .as("stopped")
                .contains(running.toBuilder().stoppedAt(NOW.plusMillis(1)).stoppedBy(USER_ID).build());
            softly.assertThat(repository().findByIdAndEnvironmentId("other-session", ENVIRONMENT_ID)).as("other").contains(other);
        });
    }

    @Test
    void should_keep_a_name_changed_in_the_store_after_the_read() throws Exception {
        // Given
        repository().create(aLiveSession().build());
        var read = repository().findByIdAndEnvironmentId(SESSION_ID, ENVIRONMENT_ID).orElseThrow();
        renameInTheStore(SESSION_ID, "Renamed meanwhile");

        // When
        repository().stop(read.id(), NOW.plusMillis(1), USER_ID);

        // Then
        assertThat(repository().findByIdAndEnvironmentId(SESSION_ID, ENVIRONMENT_ID)).contains(
            read.toBuilder().name("Renamed meanwhile").stoppedAt(NOW.plusMillis(1)).stoppedBy(USER_ID).build()
        );
    }

    @Test
    void should_say_it_stored_the_stop_of_a_running_session() {
        // Given
        repository().create(aLiveSession().build());

        // When
        var stopped = repository().stop(SESSION_ID, NOW.plusMillis(1), USER_ID);

        // Then
        assertThat(stopped).isTrue();
    }

    /** Stopped by another request between the read of this stop and its write. */
    @Test
    void should_keep_a_stop_already_stored_and_say_it_stored_nothing() {
        // Given
        var running = repository().create(aLiveSession().build());
        repository().stop(SESSION_ID, NOW.plusMillis(1), "first-user");

        // When
        var stopped = repository().stop(SESSION_ID, NOW.plusMillis(2), USER_ID);

        // Then
        assertThat(stopped).isFalse();
        assertThat(repository().findByIdAndEnvironmentId(SESSION_ID, ENVIRONMENT_ID)).contains(
            running.toBuilder().stoppedAt(NOW.plusMillis(1)).stoppedBy("first-user").build()
        );
    }

    /** Deleted between its read and its stop, by the deletion of its environment for one. */
    @Test
    void should_not_find_a_session_to_stop_that_does_not_exist() {
        // Given
        repository().create(aLiveSession().id("other-session").build());

        // When
        var failure = catchThrowable(() -> repository().stop(SESSION_ID, NOW, USER_ID));

        // Then
        assertThat(failure).isInstanceOf(LiveSessionNotFoundException.class).hasMessage("Live session 'session-id' not found");
        assertThat(repository().findByIdAndEnvironmentId(SESSION_ID, ENVIRONMENT_ID)).isEmpty();
    }

    @Test
    void should_answer_the_session_with_its_new_name() {
        // Given
        repository().create(aLiveSession().build());

        // When
        var renamed = repository().updateName(SESSION_ID, "Bug du header");

        // Then
        assertThat(renamed).isEqualTo(aLiveSession().name("Bug du header").build());
    }

    /** Only the name is written: a stop saved after the rename read the session stays. */
    @Test
    void should_keep_the_stop_of_a_session_when_writing_its_name() {
        // Given
        repository().create(aLiveSession().build());
        repository().stop(SESSION_ID, NOW.plusMillis(1), USER_ID);

        // When
        repository().updateName(SESSION_ID, "Bug du header");

        // Then
        assertThat(repository().findByIdAndEnvironmentId(SESSION_ID, ENVIRONMENT_ID)).contains(
            aLiveSession().name("Bug du header").stoppedAt(NOW.plusMillis(1)).stoppedBy(USER_ID).build()
        );
    }

    @Test
    void should_write_the_name_of_that_session_and_no_other() {
        // Given
        var other = repository().create(aLiveSession().id("other-session").build());
        repository().create(aLiveSession().build());

        // When
        repository().updateName(SESSION_ID, "Bug du header");

        // Then
        assertSoftly(softly -> {
            softly
                .assertThat(repository().findByIdAndEnvironmentId(SESSION_ID, ENVIRONMENT_ID))
                .as("renamed")
                .contains(aLiveSession().name("Bug du header").build());
            softly.assertThat(repository().findByIdAndEnvironmentId("other-session", ENVIRONMENT_ID)).as("other").contains(other);
        });
    }

    /** Deleted between its read and its rename, by the deletion of its environment for one. */
    @Test
    void should_not_find_a_session_to_rename_that_does_not_exist() {
        // Given
        repository().create(aLiveSession().id("other-session").build());

        // When
        var failure = catchThrowable(() -> repository().updateName(SESSION_ID, "Bug du header"));

        // Then
        assertThat(failure).isInstanceOf(LiveSessionNotFoundException.class).hasMessage("Live session 'session-id' not found");
        assertThat(repository().findByIdAndEnvironmentId(SESSION_ID, ENVIRONMENT_ID)).isEmpty();
    }
}
