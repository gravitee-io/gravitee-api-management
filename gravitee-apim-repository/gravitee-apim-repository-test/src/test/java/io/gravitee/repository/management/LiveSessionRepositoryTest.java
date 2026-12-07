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
package io.gravitee.repository.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.search.Pageable;
import io.gravitee.repository.management.api.search.builder.PageableBuilder;
import io.gravitee.repository.management.model.LiveSession;
import java.util.ArrayList;
import java.util.Date;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LiveSessionRepositoryTest extends AbstractManagementRepositoryTest {

    private static final long LONGER_THAN_AN_INT = Integer.MAX_VALUE + 1L;
    private static final String LISTED_API = "api-listed";
    private static final long CREATED_AT = 1700000000123L;
    private static final Date STOPPED_AT = new Date(1700000100456L);
    private static final String STOPPED_BY = "user-2";
    private static final String NAME_WITH_AN_EMOJI = "Bug \uD83D\uDC1E header";

    private static final LiveSession.Filters THREE_FILTERS = LiveSession.Filters.builder()
        .methods(Set.of("GET", "POST"))
        .paths(Set.of("/orders", "/carts"))
        .statuses(Set.of(404, 503))
        .build();

    @Override
    protected String getTestCasesPath() {
        return "/data/live-session-tests/";
    }

    @Test
    void should_create_a_session_with_every_field() throws Exception {
        // Given
        var session = stopped(aSession().toBuilder().filters(THREE_FILTERS).build());

        // When
        var created = liveSessionRepository.create(session);

        // Then
        assertThat(created).isEqualTo(session);
        assertThat(liveSessionRepository.findById("session-new")).hasValue(session);
    }

    @Test
    void should_create_a_session_without_the_stop_fields() throws Exception {
        // Given
        var session = aSession();

        // When
        var created = liveSessionRepository.create(session);

        // Then
        assertThat(created).isEqualTo(session);
        assertThat(liveSessionRepository.findById("session-new")).hasValueSatisfying(found -> {
            assertThat(found).isEqualTo(session);
            assertThat(found.getStoppedAt()).isNull();
            assertThat(found.getStoppedBy()).isNull();
        });
    }

    @Test
    void should_create_a_session_whose_name_has_an_emoji() throws Exception {
        // Given
        var session = aSession().toBuilder().name(NAME_WITH_AN_EMOJI).build();

        // When
        var created = liveSessionRepository.create(session);

        // Then
        assertThat(created).isEqualTo(session);
        assertThat(liveSessionRepository.findById("session-new")).hasValue(session);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("filters")
    void should_create_a_session_with_its_filters(String caseName, LiveSession.Filters filters) throws Exception {
        // Given
        var session = aSession().toBuilder().filters(filters).build();

        // When
        var created = liveSessionRepository.create(session);

        // Then
        assertThat(created).isEqualTo(session);
        assertThat(liveSessionRepository.findById("session-new")).hasValue(session);
    }

    private static Stream<Arguments> filters() {
        return Stream.of(
            Arguments.of("statuses only", LiveSession.Filters.builder().statuses(Set.of(500)).build()),
            Arguments.of("an empty set of methods", THREE_FILTERS.toBuilder().methods(Set.of()).build()),
            Arguments.of("three empty sets", LiveSession.Filters.builder().methods(Set.of()).paths(Set.of()).statuses(Set.of()).build()),
            Arguments.of("filters that have no set", LiveSession.Filters.builder().build()),
            Arguments.of("no filters", null)
        );
    }

    @Test
    void should_refuse_a_second_session_with_the_same_id_and_keep_the_first() throws Exception {
        // Given
        var sameId = aSession().toBuilder().id("session-newest").build();

        // When
        var failure = catchThrowable(() -> liveSessionRepository.create(sameId));

        // Then
        assertThat(failure).isInstanceOf(TechnicalException.class);
        assertThat(liveSessionRepository.findById("session-newest")).get().extracting(LiveSession::getName).isEqualTo("Slow responses");
    }

    @Test
    void should_read_every_field_of_a_stored_session() throws Exception {
        // When
        var found = liveSessionRepository.findById("session-oldest");

        // Then
        assertThat(found).hasValue(
            LiveSession.builder()
                .id("session-oldest")
                .environmentId("DEFAULT")
                .apiId("api-1")
                .name("Checkout errors")
                .createdBy("user-1")
                .createdAt(new Date(1600000000000L))
                .duration(900000L)
                .includeBodies(true)
                .deploymentId("deployment-1")
                .filters(THREE_FILTERS)
                .stoppedAt(new Date(1600000300000L))
                .stoppedBy("user-2")
                .build()
        );
    }

    @Test
    void should_find_all_sessions() throws Exception {
        // When
        var all = liveSessionRepository.findAll();

        // Then
        assertThat(all)
            .extracting(LiveSession::getId)
            .containsExactlyInAnyOrder(
                "session-oldest",
                "session-newest",
                "session-middle",
                "session-other-api",
                "session-other-environment"
            );
    }

    @Test
    void should_find_the_newest_session_of_an_api() throws Exception {
        // When
        var latest = liveSessionRepository.findLatestByApiId("api-1");

        // Then
        assertThat(latest).get().extracting(LiveSession::getId).isEqualTo("session-newest");
    }

    @Test
    void should_find_the_newest_session_of_an_api_even_when_it_is_stopped() throws Exception {
        // Given
        var running = liveSessionRepository.findById("session-newest").orElseThrow();
        var stopped = stopped(running);
        liveSessionRepository.update(stopped);

        // When
        var latest = liveSessionRepository.findLatestByApiId("api-1");

        // Then
        assertThat(latest).hasValue(stopped);
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({ "api-1, session-newest", "api-2, session-other-api" })
    void should_find_the_newest_session_of_an_api_when_another_api_has_a_newer_one(String apiId, String expectedSessionId)
        throws Exception {
        // Given
        createSessionNewerThanTheFixture("api-without-fixture");

        // When
        var latest = liveSessionRepository.findLatestByApiId(apiId);

        // Then
        assertThat(latest).get().extracting(LiveSession::getId).isEqualTo(expectedSessionId);
    }

    @Test
    void should_find_no_latest_session_for_an_api_without_session() throws Exception {
        // When
        var latest = liveSessionRepository.findLatestByApiId("api-without-session");

        // Then
        assertThat(latest).isEmpty();
    }

    @Test
    void should_list_the_sessions_of_an_api_newest_first() throws Exception {
        // Given
        createListedSession("session-b", CREATED_AT);
        createListedSession("session-a", CREATED_AT + 2);
        createListedSession("session-c", CREATED_AT + 1);

        // When
        var page = liveSessionRepository.findByApiId(LISTED_API, page(0, 10));

        // Then
        assertThat(page.getContent()).extracting(LiveSession::getId).containsExactly("session-a", "session-c", "session-b");
    }

    @Test
    void should_list_every_field_of_a_session() throws Exception {
        // Given
        var session = stopped(aSession().toBuilder().apiId(LISTED_API).filters(THREE_FILTERS).build());
        liveSessionRepository.create(session);

        // When
        var page = liveSessionRepository.findByApiId(LISTED_API, page(0, 10));

        // Then
        assertThat(page.getContent()).containsExactly(session);
    }

    @Test
    void should_list_the_sessions_of_the_same_instant_by_descending_id_without_repeating_nor_skipping_any() throws Exception {
        // Given
        createListedSession("session-b", CREATED_AT);
        createListedSession("session-e", CREATED_AT);
        createListedSession("session-a", CREATED_AT);
        createListedSession("session-d", CREATED_AT);
        createListedSession("session-c", CREATED_AT);

        // When
        var ids = new ArrayList<String>();
        for (int pageNumber = 0; pageNumber < 3; pageNumber++) {
            liveSessionRepository
                .findByApiId(LISTED_API, page(pageNumber, 2))
                .getContent()
                .forEach(session -> ids.add(session.getId()));
        }

        // Then
        assertThat(ids).containsExactly("session-e", "session-d", "session-c", "session-b", "session-a");
    }

    @Test
    void should_leave_the_sessions_of_another_api_out_of_the_list() throws Exception {
        // Given
        createListedSession("session-listed", CREATED_AT);
        createSessionNewerThanTheFixture("another-api");

        // When
        var page = liveSessionRepository.findByApiId(LISTED_API, page(0, 10));

        // Then
        assertThat(page.getContent()).extracting(LiveSession::getId).containsExactly("session-listed");
        assertThat(page.getTotalElements()).isOne();
    }

    @ParameterizedTest(name = "page {0}")
    @CsvSource({ "0, 2", "1, 1", "2, 0" })
    void should_count_the_sessions_of_the_api_on_every_page(int pageNumber, int expectedSize) throws Exception {
        // Given
        createListedSession("session-a", CREATED_AT);
        createListedSession("session-b", CREATED_AT);
        createListedSession("session-c", CREATED_AT);

        // When
        var page = liveSessionRepository.findByApiId(LISTED_API, page(pageNumber, 2));

        // Then
        assertThat(page.getContent()).hasSize(expectedSize);
        assertThat(page.getPageElements()).isEqualTo(expectedSize);
        assertThat(page.getTotalElements()).isEqualTo(3);
    }

    @Test
    void should_list_no_session_for_an_api_without_session() throws Exception {
        // When
        var page = liveSessionRepository.findByApiId("api-without-session", page(0, 10));

        // Then
        assertThat(page.getContent()).isEmpty();
        assertThat(page.getTotalElements()).isZero();
    }

    @Test
    void should_set_the_stop_fields_of_a_session() throws Exception {
        // Given
        var running = liveSessionRepository.findById("session-newest").orElseThrow();
        var stopped = stopped(running);

        // When
        var updated = liveSessionRepository.update(stopped);

        // Then
        assertThat(updated).isEqualTo(stopped);
        assertThat(liveSessionRepository.findById("session-newest")).hasValue(stopped);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("changes")
    void should_update_a_session_and_keep_its_filters(String caseName, UnaryOperator<LiveSession> change) throws Exception {
        // Given
        var session = aSession().toBuilder().filters(THREE_FILTERS).build();
        liveSessionRepository.create(session);
        var stored = liveSessionRepository.findById("session-new").orElseThrow();

        // When
        var updated = liveSessionRepository.update(change.apply(stored));

        // Then
        var expected = change.apply(session);
        assertThat(updated).isEqualTo(expected);
        assertThat(liveSessionRepository.findById("session-new")).hasValue(expected);
    }

    private static Stream<Arguments> changes() {
        UnaryOperator<LiveSession> rename = session -> session.toBuilder().name("Renamed").build();
        UnaryOperator<LiveSession> stop = LiveSessionRepositoryTest::stopped;
        return Stream.of(Arguments.of("renamed", rename), Arguments.of("stopped", stop));
    }

    @Test
    void should_update_one_session_only() throws Exception {
        // Given
        var untouched = liveSessionRepository.findById("session-middle").orElseThrow();
        var renamed = liveSessionRepository.findById("session-newest").orElseThrow().toBuilder().name("Renamed").build();

        // When
        liveSessionRepository.update(renamed);

        // Then
        assertThat(liveSessionRepository.findById("session-newest")).hasValue(renamed);
        assertThat(liveSessionRepository.findById("session-middle")).hasValue(untouched);
    }

    @Test
    void should_refuse_to_update_a_missing_session_and_create_nothing() throws Exception {
        // Given
        var missing = aSession();

        // When
        var failure = catchThrowable(() -> liveSessionRepository.update(missing));

        // Then
        assertThat(failure).isInstanceOf(IllegalStateException.class);
        assertThat(liveSessionRepository.findById("session-new")).isEmpty();
    }

    @Test
    void should_refuse_to_update_null() {
        // When
        var failure = catchThrowable(() -> liveSessionRepository.update(null));

        // Then
        assertThat(failure).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void should_stop_a_session_by_setting_its_two_stop_fields() throws Exception {
        // Given
        var running = liveSessionRepository.findById("session-newest").orElseThrow();

        // When
        liveSessionRepository.stop("session-newest", STOPPED_AT, STOPPED_BY);

        // Then
        assertThat(liveSessionRepository.findById("session-newest")).hasValue(stopped(running));
    }

    @Test
    void should_keep_a_name_stored_after_the_read_of_the_stop() throws Exception {
        // Given
        var read = liveSessionRepository.findById("session-newest").orElseThrow();
        var renamed = read.toBuilder().name("Renamed").build();
        liveSessionRepository.update(renamed);

        // When
        liveSessionRepository.stop(read.getId(), STOPPED_AT, STOPPED_BY);

        // Then
        assertThat(liveSessionRepository.findById("session-newest")).hasValue(stopped(renamed));
    }

    @Test
    void should_stop_one_session_only() throws Exception {
        // Given
        var others = liveSessionRepository
            .findAll()
            .stream()
            .filter(session -> !session.getId().equals("session-newest"))
            .toList();

        // When
        liveSessionRepository.stop("session-newest", STOPPED_AT, STOPPED_BY);

        // Then
        assertThat(liveSessionRepository.findAll()).hasSize(others.size() + 1).containsAll(others);
    }

    @Test
    void should_say_it_stopped_a_running_session() throws Exception {
        // When
        var stopped = liveSessionRepository.stop("session-newest", STOPPED_AT, STOPPED_BY);

        // Then
        assertThat(stopped).isTrue();
    }

    @Test
    void should_keep_a_stop_already_stored_and_say_it_stopped_nothing() throws Exception {
        // Given
        var stoppedBefore = liveSessionRepository.findById("session-oldest").orElseThrow();

        // When
        var stopped = liveSessionRepository.stop("session-oldest", STOPPED_AT, "user-3");

        // Then
        assertThat(stopped).isFalse();
        assertThat(liveSessionRepository.findById("session-oldest")).hasValue(stoppedBefore);
    }

    @Test
    void should_refuse_to_stop_a_missing_session_and_create_nothing() throws Exception {
        // Given
        var countBefore = liveSessionRepository.findAll().size();

        // When
        var failure = catchThrowable(() -> liveSessionRepository.stop("session-missing", STOPPED_AT, STOPPED_BY));

        // Then
        assertThat(failure).isInstanceOf(IllegalStateException.class);
        assertThat(liveSessionRepository.findById("session-missing")).isEmpty();
        assertThat(liveSessionRepository.findAll()).hasSize(countBefore);
    }

    @Test
    void should_update_only_the_name_of_a_session() throws Exception {
        // Given
        var running = liveSessionRepository.findById("session-newest").orElseThrow();

        // When
        var updated = liveSessionRepository.updateName("session-newest", "Renamed");

        // Then
        var expected = running.toBuilder().name("Renamed").build();
        assertThat(updated).isEqualTo(expected);
        assertThat(liveSessionRepository.findById("session-newest")).hasValue(expected);
    }

    @Test
    void should_keep_the_stop_fields_and_every_other_field_of_a_stopped_session_when_updating_its_name() throws Exception {
        // Given
        var stopped = liveSessionRepository.findById("session-oldest").orElseThrow();

        // When
        var updated = liveSessionRepository.updateName("session-oldest", "Renamed");

        // Then
        var expected = stopped.toBuilder().name("Renamed").build();
        assertThat(updated).isEqualTo(expected);
        assertThat(liveSessionRepository.findById("session-oldest")).hasValueSatisfying(found -> {
            assertThat(found).isEqualTo(expected);
            assertThat(found.getStoppedAt()).isEqualTo(new Date(1600000300000L));
            assertThat(found.getStoppedBy()).isEqualTo("user-2");
            assertThat(found.getFilters()).isEqualTo(THREE_FILTERS);
        });
    }

    @Test
    void should_update_the_name_of_a_session_to_a_name_with_an_emoji() throws Exception {
        // Given
        var running = liveSessionRepository.findById("session-newest").orElseThrow();

        // When
        var updated = liveSessionRepository.updateName("session-newest", NAME_WITH_AN_EMOJI);

        // Then
        var expected = running.toBuilder().name(NAME_WITH_AN_EMOJI).build();
        assertThat(updated).isEqualTo(expected);
        assertThat(liveSessionRepository.findById("session-newest")).hasValue(expected);
    }

    @Test
    void should_update_the_name_of_one_session_only() throws Exception {
        // Given
        var untouched = liveSessionRepository.findById("session-middle").orElseThrow();

        // When
        liveSessionRepository.updateName("session-newest", "Renamed");

        // Then
        assertThat(liveSessionRepository.findById("session-middle")).hasValue(untouched);
    }

    @Test
    void should_refuse_to_update_the_name_of_a_missing_session_and_create_nothing() throws Exception {
        // When
        var failure = catchThrowable(() -> liveSessionRepository.updateName("session-new", "Renamed"));

        // Then
        assertThat(failure).isInstanceOf(IllegalStateException.class);
        assertThat(liveSessionRepository.findById("session-new")).isEmpty();
    }

    @Test
    void should_delete_one_session_only() throws Exception {
        // When
        liveSessionRepository.delete("session-middle");

        // Then
        assertThat(liveSessionRepository.findAll())
            .extracting(LiveSession::getId)
            .containsExactlyInAnyOrder("session-oldest", "session-newest", "session-other-api", "session-other-environment");
    }

    /** Two deletes of the same session at once: the second finds nothing to delete, and must not fail. */
    @Test
    void should_delete_a_missing_session_without_failing_and_leave_the_others_as_they_were() throws Exception {
        // Given
        var stored = liveSessionRepository.findAll();

        // When
        var failure = catchThrowable(() -> liveSessionRepository.delete("session-missing"));

        // Then
        assertThat(failure).isNull();
        assertThat(liveSessionRepository.findAll()).containsExactlyInAnyOrderElementsOf(stored);
    }

    @Test
    void should_delete_the_sessions_of_one_environment_only() throws Exception {
        // When
        liveSessionRepository.deleteByEnvironmentId("DEFAULT");

        // Then
        assertThat(liveSessionRepository.findAll()).extracting(LiveSession::getId).containsExactly("session-other-environment");
    }

    @Test
    void should_delete_the_sessions_of_one_api_only() throws Exception {
        // When
        liveSessionRepository.deleteByApiId("api-1");

        // Then
        assertThat(liveSessionRepository.findAll())
            .extracting(LiveSession::getId)
            .containsExactlyInAnyOrder("session-other-api", "session-other-environment");
    }

    @Test
    void should_delete_the_sessions_of_an_api_without_sessions_without_failing() throws Exception {
        // Given
        var stored = liveSessionRepository.findAll();

        // When
        var failure = catchThrowable(() -> liveSessionRepository.deleteByApiId("api-without-sessions"));

        // Then
        assertThat(failure).isNull();
        assertThat(liveSessionRepository.findAll()).containsExactlyInAnyOrderElementsOf(stored);
    }

    private void createSessionNewerThanTheFixture(String apiId) throws TechnicalException {
        liveSessionRepository.create(aSession().toBuilder().apiId(apiId).createdAt(new Date(1900000000000L)).build());
    }

    private void createListedSession(String id, long createdAt) throws TechnicalException {
        liveSessionRepository.create(aSession().toBuilder().id(id).apiId(LISTED_API).createdAt(new Date(createdAt)).build());
    }

    private static Pageable page(int pageNumber, int pageSize) {
        return new PageableBuilder().pageNumber(pageNumber).pageSize(pageSize).build();
    }

    private static LiveSession stopped(LiveSession session) {
        return session.toBuilder().stoppedAt(STOPPED_AT).stoppedBy(STOPPED_BY).build();
    }

    private static LiveSession aSession() {
        return LiveSession.builder()
            .id("session-new")
            .environmentId("DEFAULT")
            .apiId("api-1")
            .name("n".repeat(256))
            .createdBy("user-1")
            .createdAt(new Date(1700000000123L))
            .duration(LONGER_THAN_AN_INT)
            .includeBodies(true)
            .deploymentId("deployment-3")
            .build();
    }
}
