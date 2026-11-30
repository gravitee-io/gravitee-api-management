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
import io.gravitee.repository.management.model.LiveSession;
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
    private static final Date STOPPED_AT = new Date(1700000100456L);
    private static final String STOPPED_BY = "user-2";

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
    void should_delete_one_session_only() throws Exception {
        // When
        liveSessionRepository.delete("session-middle");

        // Then
        assertThat(liveSessionRepository.findAll())
            .extracting(LiveSession::getId)
            .containsExactlyInAnyOrder("session-oldest", "session-newest", "session-other-api", "session-other-environment");
    }

    @Test
    void should_delete_the_sessions_of_one_environment_only() throws Exception {
        // When
        liveSessionRepository.deleteByEnvironmentId("DEFAULT");

        // Then
        assertThat(liveSessionRepository.findAll()).extracting(LiveSession::getId).containsExactly("session-other-environment");
    }

    private void createSessionNewerThanTheFixture(String apiId) throws TechnicalException {
        liveSessionRepository.create(aSession().toBuilder().apiId(apiId).createdAt(new Date(1900000000000L)).build());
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
