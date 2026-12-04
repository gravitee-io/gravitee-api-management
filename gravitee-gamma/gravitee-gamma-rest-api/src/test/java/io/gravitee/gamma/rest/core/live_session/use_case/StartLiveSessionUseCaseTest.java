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
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.DEPLOYMENT_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.ENVIRONMENT_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.NOW;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.ORGANIZATION_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.SECOND_SESSION_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.SESSION_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.TEN_MINUTES;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.USER_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.aCommand;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.aCommandFiltering;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.aCommandLasting;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.aCommandNamed;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.aSecondCommand;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.anAuditInfo;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.paths;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.apim.core.api.exception.ApiNotFoundException;
import io.gravitee.apim.core.audit.model.AuditEntity;
import io.gravitee.apim.core.exception.TechnicalDomainException;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.gamma.rest.core.live_session.LiveSessionFixture;
import io.gravitee.gamma.rest.core.live_session.exception.InvalidLiveSessionDurationException;
import io.gravitee.gamma.rest.core.live_session.exception.InvalidLiveSessionFiltersException;
import io.gravitee.gamma.rest.core.live_session.exception.LiveSessionAlreadyRunningException;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import io.gravitee.gamma.rest.core.live_session.model.LiveSessionWithUsers;
import io.gravitee.gamma.rest.core.live_session.model.NewLiveSessionCommand;
import io.gravitee.rest.api.service.exceptions.InvalidDataException;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
class StartLiveSessionUseCaseTest {

    private final LiveSessionFixture fixture = new LiveSessionFixture();

    @BeforeEach
    void setUp() {
        givenNow(NOW);
    }

    @AfterAll
    static void tearDown() {
        TimeProvider.overrideClock(Clock.systemDefaultZone());
    }

    private static void givenNow(Instant now) {
        TimeProvider.overrideClock(Clock.fixed(now, ZoneOffset.UTC));
    }

    private LiveSessionWithUsers start(NewLiveSessionCommand command) {
        return fixture.startLiveSession.execute(new StartLiveSessionUseCase.Input(anAuditInfo(), command)).session();
    }

    @Nested
    class Session {

        @Test
        void should_store_the_session() {
            // Given
            fixture.givenADeployedApi();

            // When
            start(aCommand());

            // Then
            assertThat(fixture.sessions.sessions()).containsExactly(
                new LiveSession(
                    SESSION_ID,
                    ENVIRONMENT_ID,
                    API_ID,
                    "Slow checkout",
                    USER_ID,
                    NOW,
                    TEN_MINUTES,
                    true,
                    DEPLOYMENT_ID,
                    new LiveSession.Filters(Set.of(), Set.of(), Set.of()),
                    null,
                    null
                )
            );
        }

        @Test
        void should_answer_the_stored_session_with_its_creator() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenAUser(USER_ID, "Jane", "Doe");

            // When
            var started = start(aCommand());

            // Then
            assertSoftly(softly -> {
                softly.assertThat(fixture.sessions.sessions()).containsExactly(started.session());
                softly.assertThat(started.createdBy().getId()).isEqualTo(USER_ID);
                softly.assertThat(started.createdBy().displayName()).isEqualTo("Jane Doe");
                softly.assertThat(started.stoppedBy()).isNull();
            });
        }

        @Test
        void should_name_a_session_without_a_name_from_its_start() {
            // Given
            fixture.givenADeployedApi();

            // When
            var started = start(aCommandNamed(null));

            // Then
            assertThat(started.session().name()).isEqualTo("Session 2026-11-30 10:15 UTC");
        }

        @Test
        void should_store_the_name_the_rule_leaves() {
            // Given
            fixture.givenADeployedApi();

            // When
            start(aCommandNamed("  Slow\ncheckout "));

            // Then
            assertThat(fixture.sessions.sessions()).extracting(LiveSession::name).containsExactly("Slow checkout");
        }

        @Test
        void should_start_a_session_longer_than_an_hour_when_the_installation_allows_it() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenAMaxDuration(28_800_000);

            // When
            var started = start(aCommandLasting(28_800_000L));

            // Then
            assertThat(started.session().expiresAt()).isEqualTo(NOW.plusSeconds(8 * 3600));
        }

        @Test
        void should_answer_the_start_as_the_stores_keep_it() {
            // Given
            givenNow(Instant.parse("2026-11-30T10:15:30.123999Z"));
            fixture.givenADeployedApi();

            // When
            var started = start(aCommand());

            // Then
            assertThat(started.session().createdAt()).isEqualTo(Instant.parse("2026-11-30T10:15:30.123Z"));
        }

        @Test
        void should_store_the_filters_sorted_with_each_value_once() {
            // Given
            fixture.givenADeployedApi();

            // When
            var started = start(
                aCommandFiltering(List.of("POST", "GET"), List.of("/pets", "/orders", "/admin", "/pets"), List.of(502, 500))
            );

            // Then
            var stored = fixture.sessions.sessions().getFirst().filters();
            assertSoftly(softly -> {
                softly.assertThat(stored.methods()).containsExactly("GET", "POST");
                softly.assertThat(stored.paths()).containsExactly("/admin", "/orders", "/pets");
                softly.assertThat(stored.statuses()).containsExactly(500, 502);
                softly.assertThat(started.session().filters()).as("answered").isEqualTo(stored);
            });
        }

        @Test
        void should_store_no_filter_for_empty_filters() {
            // Given
            fixture.givenADeployedApi();

            // When
            start(aCommandFiltering(List.of(), null, List.of()));

            // Then
            assertThat(fixture.sessions.sessions().getFirst().filters()).isEqualTo(LiveSession.Filters.none());
        }
    }

    @Nested
    class Publication {

        @Test
        void should_publish_the_stored_session() {
            // Given
            fixture.givenADeployedApi();

            // When
            var started = start(aCommand());

            // Then
            assertThat(fixture.overlay.published()).containsExactly(started.session());
        }

        /** The other order would leave the gateways tracing for a session that does not exist. */
        @Test
        void should_publish_nothing_when_the_session_cannot_be_stored() {
            // Given
            var failure = new TechnicalDomainException("session store unavailable");
            fixture.givenADeployedApi();
            fixture.sessions.failToCreate(failure);

            // When
            var thrown = catchThrowable(() -> start(aCommand()));

            // Then
            assertThat(thrown).isSameAs(failure);
            shouldHaveWrittenNothing();
        }

        static Stream<Arguments> publicationFailures() {
            return Stream.of(
                Arguments.of("a domain failure", new TechnicalDomainException("publication store unavailable")),
                Arguments.of(
                    "a technical failure, which does not roll back",
                    new TechnicalManagementException("publication store unavailable")
                ),
                Arguments.of("invalid data, which does not roll back", new InvalidDataException("not a valid event")),
                Arguments.of("an unexpected failure", new IllegalStateException("unexpected"))
            );
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("publicationFailures")
        void should_leave_nothing_behind_when_the_publication_fails(String caseName, RuntimeException failure) {
            // Given
            fixture.givenADeployedApi();
            fixture.overlay.failToPublish(failure);

            // When
            var thrown = catchThrowable(() -> start(aCommand()));

            // Then
            assertThat(thrown).isSameAs(failure);
            shouldHaveWrittenNothing();
        }

        @Test
        void should_accept_a_retry_after_a_failed_publication() {
            // Given
            fixture.givenADeployedApi();
            fixture.overlay.failToPublish(new TechnicalManagementException("publication store unavailable"));
            var firstAttempt = catchThrowable(() -> start(aCommand()));
            fixture.overlay.failToPublish(null);

            // When
            var started = start(aCommand());

            // Then
            assertThat(firstAttempt).isInstanceOf(TechnicalManagementException.class);
            assertThat(fixture.sessions.sessions()).containsExactly(started.session());
        }

        @Test
        void should_report_the_failed_publication_even_when_the_session_cannot_be_deleted() {
            // Given
            var publicationFailure = new TechnicalManagementException("publication store unavailable");
            var deletionFailure = new TechnicalDomainException("session store unavailable");
            fixture.givenADeployedApi();
            fixture.overlay.failToPublish(publicationFailure);
            fixture.sessions.failToDelete(deletionFailure);

            // When
            var thrown = catchThrowable(() -> start(aCommand()));

            // Then
            assertThat(thrown).isSameAs(publicationFailure).hasSuppressedException(deletionFailure);
            assertThat(fixture.audits.storage()).isEmpty();
        }
    }

    @Nested
    class Audit {

        @Test
        void should_audit_the_start_on_the_api() {
            // Given
            fixture.givenADeployedApi();

            // When
            start(aCommand());

            // Then
            assertThat(fixture.audits.storage())
                .singleElement()
                .satisfies(audit ->
                    assertSoftly(softly -> {
                        softly.assertThat(audit.getOrganizationId()).isEqualTo(ORGANIZATION_ID);
                        softly.assertThat(audit.getEnvironmentId()).isEqualTo(ENVIRONMENT_ID);
                        softly.assertThat(audit.getReferenceType()).isEqualTo(AuditEntity.AuditReferenceType.API);
                        softly.assertThat(audit.getReferenceId()).isEqualTo(API_ID);
                        softly.assertThat(audit.getEvent()).isEqualTo("LIVE_SESSION_CREATED");
                        softly.assertThat(audit.getUser()).isEqualTo(USER_ID);
                        softly.assertThat(audit.getProperties()).isEqualTo(Map.of("LIVE_SESSION", SESSION_ID));
                        softly.assertThat(audit.getCreatedAt()).isEqualTo(NOW.atZone(ZoneOffset.UTC));
                    })
                );
        }

        @Test
        void should_record_the_session_as_the_new_value() throws Exception {
            // Given
            fixture.givenADeployedApi();

            // When
            start(aCommand());

            // Then
            var patch = new ObjectMapper().readTree(fixture.audits.storage().getFirst().getPatch());
            assertSoftly(softly -> {
                softly.assertThat(added(patch, "/id").asText()).isEqualTo(SESSION_ID);
                softly.assertThat(added(patch, "/apiId").asText()).isEqualTo(API_ID);
                softly.assertThat(added(patch, "/name").asText()).isEqualTo("Slow checkout");
                softly.assertThat(added(patch, "/createdBy").asText()).isEqualTo(USER_ID);
                softly.assertThat(added(patch, "/duration").asLong()).isEqualTo(TEN_MINUTES);
                softly.assertThat(added(patch, "/includeBodies").asBoolean()).isTrue();
                softly.assertThat(added(patch, "/deploymentId").asText()).isEqualTo(DEPLOYMENT_ID);
            });
        }

        @Test
        void should_record_the_filters_of_the_session_sorted() throws Exception {
            // Given
            fixture.givenADeployedApi();

            // When
            start(aCommandFiltering(List.of("POST", "GET"), List.of("/pets", "/admin"), List.of(502, 500)));

            // Then
            var patch = new ObjectMapper().readTree(fixture.audits.storage().getFirst().getPatch());
            assertThat(added(patch, "/filters")).hasToString(
                "{\"methods\":[\"GET\",\"POST\"],\"paths\":[\"/admin\",\"/pets\"],\"statuses\":[500,502]}"
            );
        }

        private static JsonNode added(JsonNode patch, String path) {
            for (var operation : patch) {
                if ("add".equals(operation.path("op").asText()) && path.equals(operation.path("path").asText())) {
                    return operation.path("value");
                }
            }
            throw new AssertionError("nothing added at " + path + " by " + patch);
        }
    }

    @Nested
    class Refusal {

        @Test
        void should_write_nothing_for_a_request_it_refuses() {
            // Given
            fixture.givenADeployedApi();

            // When
            var refusal = catchThrowable(() -> start(aCommandLasting(0L)));

            // Then
            assertThat(refusal).isInstanceOf(InvalidLiveSessionDurationException.class);
            shouldHaveWrittenNothing();
        }

        @Test
        void should_write_nothing_for_filters_it_refuses() {
            // Given
            fixture.givenADeployedApi();

            // When
            var refusal = catchThrowable(() -> start(aCommandFiltering(null, paths(51), null)));

            // Then
            assertThat(refusal).isInstanceOf(InvalidLiveSessionFiltersException.class);
            shouldHaveWrittenNothing();
        }

        @Test
        void should_write_nothing_for_an_api_of_another_environment() {
            // Given
            fixture.givenADeployedApiOfAnotherEnvironment();

            // When
            var refusal = catchThrowable(() -> start(aCommand()));

            // Then
            assertThat(refusal).isInstanceOf(ApiNotFoundException.class);
            shouldHaveWrittenNothing();
        }

        @Test
        void should_write_nothing_more_for_an_api_that_already_runs_a_session() {
            // Given
            fixture.givenADeployedApi();
            var running = fixture.givenAStartedSession();

            // When
            var refusal = catchThrowable(() -> start(aSecondCommand()));

            // Then
            assertThat(refusal).isInstanceOf(LiveSessionAlreadyRunningException.class);
            assertSoftly(softly -> {
                softly.assertThat(fixture.sessions.sessions()).containsExactly(running);
                softly.assertThat(fixture.overlay.published()).containsExactly(running);
                softly
                    .assertThat(fixture.audits.storage())
                    .extracting(AuditEntity::getProperties)
                    .containsExactly(Map.of("LIVE_SESSION", SESSION_ID));
            });
        }

        @Test
        void should_write_nothing_when_the_users_of_the_answer_cannot_be_read() {
            // Given
            var failure = new TechnicalDomainException("user store unavailable");
            fixture.givenADeployedApi();
            fixture.failToReadTheUsers(failure);

            // When
            var thrown = catchThrowable(() -> start(aCommand()));

            // Then
            assertThat(thrown).isSameAs(failure);
            shouldHaveWrittenNothing();
        }

        @Test
        void should_start_a_second_session_at_the_end_of_the_first() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenAStartedSession();
            givenNow(NOW.plusMillis(TEN_MINUTES));

            // When
            var started = start(aSecondCommand());

            // Then
            assertThat(started.session().id()).isEqualTo(SECOND_SESSION_ID);
        }

        @Test
        void should_start_a_second_session_once_the_first_is_stopped() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenASession(session -> session.stoppedAt(NOW.plusMillis(1)).stoppedBy(USER_ID));
            givenNow(NOW.plusMillis(2));

            // When
            var started = start(aSecondCommand());

            // Then
            assertThat(started.session().id()).isEqualTo(SECOND_SESSION_ID);
        }
    }

    private void shouldHaveWrittenNothing() {
        assertSoftly(softly -> {
            softly.assertThat(fixture.sessions.sessions()).as("sessions").isEmpty();
            softly.assertThat(fixture.overlay.published()).as("published").isEmpty();
            softly.assertThat(fixture.audits.storage()).as("audits").isEmpty();
        });
    }
}
