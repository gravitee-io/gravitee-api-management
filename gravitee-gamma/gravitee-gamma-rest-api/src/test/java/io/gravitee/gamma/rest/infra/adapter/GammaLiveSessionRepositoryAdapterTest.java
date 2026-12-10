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
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.DEPLOYMENT_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.ENVIRONMENT_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.NOW;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.SESSION_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.TEN_MINUTES;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.USER_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.aLiveSession;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import io.gravitee.apim.core.exception.TechnicalDomainException;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession.Filters;
import io.gravitee.gamma.rest.core.live_session.model.LiveSessionSearchQuery;
import io.gravitee.gamma.rest.core.live_session.port.LiveSessionRepositoryContractTest;
import io.gravitee.gamma.rest.core.live_session.port.repository.LiveSessionRepository;
import io.gravitee.gamma.rest.infra.adapter.inmemory.InMemoryLiveSessionSpi;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.model.LiveSession;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class GammaLiveSessionRepositoryAdapterTest extends LiveSessionRepositoryContractTest {

    private static final long ONE_HOUR = 3_600_000;

    private final InMemoryLiveSessionSpi spi = new InMemoryLiveSessionSpi();
    private final LiveSessionRepository adapter = new GammaLiveSessionRepositoryAdapter(spi);

    @Override
    protected LiveSessionRepository repository() {
        return adapter;
    }

    @Override
    protected void renameInTheStore(String sessionId, String name) throws Exception {
        spi.update(spi.findById(sessionId).orElseThrow().toBuilder().name(name).build());
    }

    @Test
    void should_store_every_field_of_a_new_session() throws Exception {
        // Given
        var session = aLiveSession().build();

        // When
        adapter.create(session);

        // Then
        assertThat(spi.findAll()).containsExactly(
            LiveSession.builder()
                .id(SESSION_ID)
                .environmentId(ENVIRONMENT_ID)
                .apiId(API_ID)
                .name("Slow checkout")
                .createdBy(USER_ID)
                .createdAt(Date.from(NOW))
                .duration(TEN_MINUTES)
                .endsAt(Date.from(NOW.plusMillis(TEN_MINUTES)))
                .includeBodies(true)
                .deploymentId(DEPLOYMENT_ID)
                .filters(LiveSession.Filters.builder().methods(Set.of()).paths(Set.of()).statuses(Set.of()).build())
                .build()
        );
    }

    @Test
    void should_store_the_end_of_a_new_session_as_its_start_plus_its_duration() throws Exception {
        // Given
        var session = aLiveSession().createdAt(NOW).duration(ONE_HOUR).build();

        // When
        adapter.create(session);

        // Then
        assertThat(spi.findById(SESSION_ID)).get().extracting(LiveSession::getEndsAt).isEqualTo(Date.from(NOW.plusMillis(ONE_HOUR)));
    }

    @Test
    void should_store_the_stop_of_a_session() throws Exception {
        // Given
        adapter.create(aLiveSession().build());

        // When
        adapter.stop(SESSION_ID, NOW.plusMillis(1), USER_ID);

        // Then
        assertThat(spi.findById(SESSION_ID))
            .get()
            .satisfies(row ->
                assertSoftly(softly -> {
                    softly.assertThat(row.getStoppedAt()).isEqualTo(Date.from(NOW.plusMillis(1)));
                    softly.assertThat(row.getStoppedBy()).isEqualTo(USER_ID);
                })
            );
    }

    static Stream<Arguments> storedFilters() {
        return Stream.of(
            Arguments.of("no filters", null, new Filters(Set.of(), Set.of(), Set.of())),
            Arguments.of(
                "methods only",
                LiveSession.Filters.builder().methods(Set.of("GET")).build(),
                new Filters(Set.of("GET"), Set.of(), Set.of())
            )
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("storedFilters")
    void should_read_three_sets_whatever_filters_are_stored(String caseName, LiveSession.Filters stored, Filters expected)
        throws Exception {
        // Given
        spi.create(LiveSession.builder().id(SESSION_ID).apiId(API_ID).createdAt(Date.from(NOW)).filters(stored).build());

        // When
        var latest = adapter.findLatestByApiId(API_ID);

        // Then
        assertThat(latest).get().extracting("filters").isEqualTo(expected);
    }

    /** The stores keep sets in no order of their own: the JSON column of the SQL stores and MongoDB. */
    @Test
    void should_read_the_filters_sorted_whatever_order_they_are_stored_in() throws Exception {
        // Given
        spi.create(
            LiveSession.builder()
                .id(SESSION_ID)
                .apiId(API_ID)
                .createdAt(Date.from(NOW))
                .filters(
                    LiveSession.Filters.builder()
                        .methods(new LinkedHashSet<>(List.of("POST", "GET")))
                        .paths(new LinkedHashSet<>(List.of("/pets", "/orders", "/admin")))
                        .statuses(new LinkedHashSet<>(List.of(502, 500)))
                        .build()
                )
                .build()
        );

        // When
        var filters = adapter.findLatestByApiId(API_ID).orElseThrow().filters();

        // Then
        assertSoftly(softly -> {
            softly.assertThat(filters.methods()).containsExactly("GET", "POST");
            softly.assertThat(filters.paths()).containsExactly("/admin", "/orders", "/pets");
            softly.assertThat(filters.statuses()).containsExactly(500, 502);
        });
    }

    @Nested
    class WhenTheStoreFails {

        private final TechnicalException failure = new TechnicalException("store unavailable");

        @Test
        void should_report_a_session_it_cannot_create() {
            // Given
            spi.failWith(failure);

            // When
            var thrown = catchThrowable(() -> adapter.create(aLiveSession().build()));

            // Then
            shouldReport(thrown, SESSION_ID);
        }

        @Test
        void should_report_a_session_it_cannot_find_by_its_id() {
            // Given
            spi.failWith(failure);

            // When
            var thrown = catchThrowable(() -> adapter.findByIdAndEnvironmentId(SESSION_ID, ENVIRONMENT_ID));

            // Then
            shouldReport(thrown, SESSION_ID);
        }

        @Test
        void should_report_a_session_it_cannot_find() {
            // Given
            spi.failWith(failure);

            // When
            var thrown = catchThrowable(() -> adapter.findLatestByApiId(API_ID));

            // Then
            shouldReport(thrown, API_ID);
        }

        @Test
        void should_report_the_sessions_it_cannot_list() {
            // Given
            spi.failWith(failure);

            // When
            var thrown = catchThrowable(() -> adapter.findByApiId(API_ID, 1, 10));

            // Then
            shouldReport(thrown, API_ID);
        }

        @Test
        void should_report_the_sessions_it_cannot_search() {
            // Given
            spi.failWith(failure);

            // When
            var thrown = catchThrowable(() -> adapter.search(LiveSessionSearchQuery.builder().apiId(API_ID).build(), 1, 10));

            // Then
            shouldReport(thrown, API_ID);
        }

        @Test
        void should_report_a_session_it_cannot_stop() {
            // Given
            spi.failWith(failure);

            // When
            var thrown = catchThrowable(() -> adapter.stop(SESSION_ID, NOW, USER_ID));

            // Then
            shouldReport(thrown, SESSION_ID);
        }

        @Test
        void should_report_a_session_it_cannot_rename() {
            // Given
            spi.failWith(failure);

            // When
            var thrown = catchThrowable(() -> adapter.updateName(SESSION_ID, "Bug du header"));

            // Then
            shouldReport(thrown, SESSION_ID);
        }

        @Test
        void should_report_a_session_it_cannot_delete() {
            // Given
            spi.failWith(failure);

            // When
            var thrown = catchThrowable(() -> adapter.delete(SESSION_ID));

            // Then
            shouldReport(thrown, SESSION_ID);
        }

        @Test
        void should_report_the_sessions_of_an_api_it_cannot_delete() {
            // Given
            spi.failWith(failure);

            // When
            var thrown = catchThrowable(() -> adapter.deleteByApiId(API_ID));

            // Then
            shouldReport(thrown, API_ID);
        }

        private void shouldReport(Throwable thrown, String id) {
            assertThat(thrown).isInstanceOf(TechnicalDomainException.class).hasMessageContaining(id).hasCause(failure);
        }
    }
}
