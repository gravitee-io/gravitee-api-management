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

import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.API_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.DEPLOYMENT_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.ENVIRONMENT_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.NOW;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.SESSION_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.TEN_MINUTES;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.USER_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.aCommand;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.aCommandFiltering;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.aCommandIncludingBodies;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.aCommandLasting;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.aCommandNamed;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.paths;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import fixtures.core.model.ApiFixtures;
import io.gravitee.apim.core.api.exception.ApiNotFoundException;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.event.model.Event;
import io.gravitee.definition.model.v4.ApiType;
import io.gravitee.gamma.rest.core.live_session.LiveSessionFixture;
import io.gravitee.gamma.rest.core.live_session.exception.ApiCannotRunLiveSessionException;
import io.gravitee.gamma.rest.core.live_session.exception.InvalidLiveSessionDurationException;
import io.gravitee.gamma.rest.core.live_session.exception.InvalidLiveSessionFiltersException;
import io.gravitee.gamma.rest.core.live_session.exception.LiveSessionAlreadyRunningException;
import io.gravitee.gamma.rest.core.live_session.exception.LiveSessionNameTooLongException;
import io.gravitee.gamma.rest.core.live_session.exception.LiveSessionNameWithControlCharactersException;
import io.gravitee.gamma.rest.core.live_session.exception.MissingLiveSessionFieldException;
import io.gravitee.gamma.rest.core.live_session.exception.MissingLiveSessionNameException;
import io.gravitee.gamma.rest.core.live_session.model.NewLiveSessionCommand;
import io.gravitee.rest.api.model.EventType;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ValidateLiveSessionDomainServiceTest {

    private final LiveSessionFixture fixture = new LiveSessionFixture();

    private String validate(NewLiveSessionCommand command) {
        return validateAt(command, NOW);
    }

    private String validateAt(NewLiveSessionCommand command, Instant now) {
        return fixture.validateLiveSession.validateStart(command, ENVIRONMENT_ID, now);
    }

    @Nested
    class Request {

        @ParameterizedTest
        @NullSource
        @ValueSource(longs = { 0, -1, 3_600_001 })
        void should_refuse_a_duration_that_is_missing_not_positive_or_above_the_maximum(Long duration) {
            // Given
            fixture.givenADeployedApi();

            // When
            var refusal = catchThrowable(() -> validate(aCommandLasting(duration)));

            // Then
            assertThat(refusal).isInstanceOf(InvalidLiveSessionDurationException.class).hasMessageContaining("3600000");
        }

        @ParameterizedTest
        @ValueSource(longs = { 1, 3_600_000 })
        void should_accept_a_duration_up_to_the_maximum(long duration) {
            // Given
            fixture.givenADeployedApi();

            // When
            var deploymentId = validate(aCommandLasting(duration));

            // Then
            assertThat(deploymentId).isEqualTo(DEPLOYMENT_ID);
        }

        @ParameterizedTest
        @ValueSource(longs = { 1_800_000, 28_800_000 })
        void should_accept_the_maximum_of_the_installation(long maxDuration) {
            // Given
            fixture.givenAMaxDuration(maxDuration);
            fixture.givenADeployedApi();

            // When
            var deploymentId = validate(aCommandLasting(maxDuration));

            // Then
            assertThat(deploymentId).isEqualTo(DEPLOYMENT_ID);
        }

        @ParameterizedTest
        @ValueSource(longs = { 1_800_000, 28_800_000 })
        void should_refuse_more_than_the_maximum_of_the_installation(long maxDuration) {
            // Given
            fixture.givenAMaxDuration(maxDuration);
            fixture.givenADeployedApi();

            // When
            var refusal = catchThrowable(() -> validate(aCommandLasting(maxDuration + 1)));

            // Then
            assertThat(refusal).isInstanceOf(InvalidLiveSessionDurationException.class).hasMessageContaining(String.valueOf(maxDuration));
        }

        @Test
        void should_refuse_a_request_that_does_not_say_whether_to_include_the_bodies() {
            // Given
            fixture.givenADeployedApi();

            // When
            var refusal = catchThrowable(() -> validate(aCommandIncludingBodies(null)));

            // Then
            assertThat(refusal)
                .isInstanceOf(MissingLiveSessionFieldException.class)
                .hasMessage("Field 'includeBodies' is required to start a live session.");
        }

        @ParameterizedTest
        @ValueSource(booleans = { true, false })
        void should_accept_a_session_with_or_without_the_bodies(boolean includeBodies) {
            // Given
            fixture.givenADeployedApi();

            // When
            var deploymentId = validate(aCommandIncludingBodies(includeBodies));

            // Then
            assertThat(deploymentId).isEqualTo(DEPLOYMENT_ID);
        }

        @Test
        void should_accept_a_name_of_256_characters() {
            // Given
            fixture.givenADeployedApi();

            // When
            var deploymentId = validate(aCommandNamed("a".repeat(256)));

            // Then
            assertThat(deploymentId).isEqualTo(DEPLOYMENT_ID);
        }

        @Test
        void should_refuse_a_name_of_257_characters() {
            // Given
            fixture.givenADeployedApi();

            // When
            var refusal = catchThrowable(() -> validate(aCommandNamed("a".repeat(257))));

            // Then
            assertThat(refusal).isInstanceOf(LiveSessionNameTooLongException.class);
        }

        static Stream<Arguments> invalidRequests() {
            return Stream.of(
                Arguments.of("duration", aCommandLasting(0L), InvalidLiveSessionDurationException.class),
                Arguments.of("includeBodies", aCommandIncludingBodies(null), MissingLiveSessionFieldException.class),
                Arguments.of("name", aCommandNamed("a".repeat(257)), LiveSessionNameTooLongException.class),
                Arguments.of("filters", aCommandFiltering(List.of("get"), null, null), InvalidLiveSessionFiltersException.class)
            );
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("invalidRequests")
        void should_be_refused_before_looking_for_the_api(
            String field,
            NewLiveSessionCommand command,
            Class<? extends Throwable> expectedRefusal
        ) {
            // When
            var refusal = catchThrowable(() -> validate(command));

            // Then
            assertThat(refusal).isInstanceOf(expectedRefusal);
        }
    }

    @Nested
    class Filters {

        private static final String SURROGATE_PATH =
            "A path of the filters of a live session must not contain a character outside the Basic Multilingual Plane, such as an emoji, nor half of a surrogate pair.";

        private static final String TOO_MANY_PATHS = "The filters of a live session must not hold more than 50 paths.";

        private static final String UNKNOWN_METHOD =
            "A method of the filters of a live session must be one of CONNECT, DELETE, GET, HEAD, OPTIONS, PATCH, POST, PUT, TRACE, OTHER.";

        private void shouldBeRefused(NewLiveSessionCommand command, String message) {
            var refusal = catchThrowable(() -> validate(command));
            assertThat(refusal).isInstanceOf(InvalidLiveSessionFiltersException.class).hasMessage(message);
        }

        static Stream<Arguments> commandsWithoutAFilter() {
            return Stream.of(
                Arguments.of("no filters", aCommand()),
                Arguments.of("filters without a list", aCommandFiltering(null, null, null)),
                Arguments.of("filters with empty lists", aCommandFiltering(List.of(), List.of(), List.of()))
            );
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("commandsWithoutAFilter")
        void should_accept_a_session_that_filters_nothing(String caseName, NewLiveSessionCommand command) {
            // Given
            fixture.givenADeployedApi();

            // When
            var deploymentId = validate(command);

            // Then
            assertThat(deploymentId).isEqualTo(DEPLOYMENT_ID);
        }

        @Test
        void should_accept_every_method_of_the_management_api() {
            // Given
            fixture.givenADeployedApi();

            // When
            var deploymentId = validate(
                aCommandFiltering(
                    List.of("CONNECT", "DELETE", "GET", "HEAD", "OPTIONS", "PATCH", "POST", "PUT", "TRACE", "OTHER"),
                    null,
                    null
                )
            );

            // Then
            assertThat(deploymentId).isEqualTo(DEPLOYMENT_ID);
        }

        @ParameterizedTest
        @NullSource
        @ValueSource(strings = { "get", "Get", "PROPFIND", "", " GET", "GET " })
        void should_refuse_a_method_the_management_api_does_not_name(String method) {
            // Given
            fixture.givenADeployedApi();

            // Then
            shouldBeRefused(aCommandFiltering(Arrays.asList("GET", method), null, null), UNKNOWN_METHOD);
        }

        @Test
        void should_accept_a_path_of_256_characters_kept_as_written() {
            // Given
            fixture.givenADeployedApi();

            // When
            var deploymentId = validate(aCommandFiltering(null, List.of(" " + "a".repeat(254) + " ", "/"), null));

            // Then
            assertThat(deploymentId).isEqualTo(DEPLOYMENT_ID);
        }

        @ParameterizedTest
        @NullSource
        @ValueSource(strings = { "", " ", "\t", "\n \r" })
        void should_refuse_a_blank_path(String path) {
            // Given
            fixture.givenADeployedApi();

            // Then
            shouldBeRefused(
                aCommandFiltering(null, Arrays.asList("/pets", path), null),
                "A path of the filters of a live session must not be blank."
            );
        }

        static Stream<Arguments> pathsHoldingASurrogate() {
            return Stream.of(
                Arguments.of("an emoji", "/\uD83D\uDC1E"),
                Arguments.of("a high surrogate alone", "/a\ud800b"),
                Arguments.of("a low surrogate alone", "/a\udc00b"),
                Arguments.of("200 emoji, so 400 UTF-16 units", "\uD83D\uDC1E".repeat(200))
            );
        }

        /** The SQL stores keep the filters and the event payload in utf8mb3 on MySQL and MariaDB, which holds no surrogate. */
        @ParameterizedTest(name = "{0}")
        @MethodSource("pathsHoldingASurrogate")
        void should_refuse_a_path_holding_a_surrogate(String caseName, String path) {
            // Given
            fixture.givenADeployedApi();

            // Then
            shouldBeRefused(aCommandFiltering(null, List.of("/pets", path), null), SURROGATE_PATH);
        }

        static Stream<Arguments> pathsHoldingAControlCharacter() {
            return Stream.of(
                Arguments.of("a line break", "/pets\n/orders"),
                Arguments.of("a tab", "/pets\t"),
                Arguments.of("a NUL", "/pets\0"),
                Arguments.of("a DEL", "/pets\u007F"),
                Arguments.of("a next line, U+0085", "/pets\u0085")
            );
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("pathsHoldingAControlCharacter")
        void should_refuse_a_path_holding_a_control_character(String caseName, String path) {
            // Given
            fixture.givenADeployedApi();

            // Then
            shouldBeRefused(
                aCommandFiltering(null, List.of("/pets", path), null),
                "A path of the filters of a live session must not contain control characters."
            );
        }

        @Test
        void should_refuse_a_path_of_257_characters() {
            // Given
            fixture.givenADeployedApi();

            // Then
            shouldBeRefused(
                aCommandFiltering(null, List.of("/" + "a".repeat(256)), null),
                "A path of the filters of a live session must not exceed 256 characters."
            );
        }

        @Test
        void should_accept_fifty_paths() {
            // Given
            fixture.givenADeployedApi();

            // When
            var deploymentId = validate(aCommandFiltering(null, paths(50), null));

            // Then
            assertThat(deploymentId).isEqualTo(DEPLOYMENT_ID);
        }

        @Test
        void should_refuse_fifty_one_paths() {
            // Given
            fixture.givenADeployedApi();

            // Then
            shouldBeRefused(aCommandFiltering(null, paths(51), null), TOO_MANY_PATHS);
        }

        @Test
        void should_count_the_paths_as_sent_a_path_given_twice_included() {
            // Given
            fixture.givenADeployedApi();
            var paths = new ArrayList<>(paths(50));
            paths.add(paths.getFirst());

            // Then
            shouldBeRefused(aCommandFiltering(null, paths, null), TOO_MANY_PATHS);
        }

        @ParameterizedTest
        @ValueSource(ints = { 100, 200, 404, 599 })
        void should_accept_a_status_from_100_to_599(int status) {
            // Given
            fixture.givenADeployedApi();

            // When
            var deploymentId = validate(aCommandFiltering(null, null, List.of(status)));

            // Then
            assertThat(deploymentId).isEqualTo(DEPLOYMENT_ID);
        }

        @ParameterizedTest
        @NullSource
        @ValueSource(ints = { -1, 0, 99, 600, 1000 })
        void should_refuse_a_status_out_of_100_to_599(Integer status) {
            // Given
            fixture.givenADeployedApi();

            // Then
            shouldBeRefused(
                aCommandFiltering(null, null, Arrays.asList(500, status)),
                "A status of the filters of a live session must be between 100 and 599."
            );
        }

        @Test
        void should_be_checked_after_whether_to_include_the_bodies() {
            // Given
            var command = new NewLiveSessionCommand(
                SESSION_ID,
                API_ID,
                "Slow checkout",
                TEN_MINUTES,
                null,
                new NewLiveSessionCommand.Filters(List.of("get"), null, null)
            );

            // When
            var refusal = catchThrowable(() -> validate(command));

            // Then
            assertThat(refusal).isInstanceOf(MissingLiveSessionFieldException.class);
        }
    }

    @Nested
    class ApiOfTheSession {

        @Test
        void should_not_find_an_api_that_does_not_exist() {
            // When
            var refusal = catchThrowable(() -> validate(aCommand()));

            // Then
            assertThat(refusal).isInstanceOf(ApiNotFoundException.class);
        }

        @Test
        void should_not_find_an_api_of_another_environment() {
            // Given
            fixture.givenADeployedApiOfAnotherEnvironment();

            // When
            var refusal = catchThrowable(() -> validate(aCommand()));

            // Then
            assertThat(refusal).isInstanceOf(ApiNotFoundException.class);
        }

        @Test
        void should_refuse_a_v2_api() {
            // Given
            fixture.givenADeployedApi(api -> ApiFixtures.aProxyApiV2());

            // When
            var refusal = catchThrowable(() -> validate(aCommand()));

            // Then
            shouldBeRefused(refusal, "it is not a V4 API.");
        }

        static Stream<Arguments> apisThatAreNotHttpProxies() {
            var otherTypes = EnumSet.complementOf(EnumSet.of(ApiType.PROXY))
                .stream()
                .map(type -> Arguments.of(type.name(), anApiOf(type)));
            return Stream.concat(otherTypes, Stream.of(Arguments.of("TCP proxy", ApiFixtures.aTcpApiV4())));
        }

        // no default: a type added to the enum does not compile until it has an API here
        private static Api anApiOf(ApiType type) {
            return switch (type) {
                case MESSAGE -> ApiFixtures.aMessageApiV4();
                case NATIVE -> ApiFixtures.aNativeApi();
                case LLM_PROXY -> ApiFixtures.aLLMProxyApiV4();
                case MCP_PROXY -> ApiFixtures.aMCPProxyApiV4();
                case A2A_PROXY -> ApiFixtures.anA2AProxyApiV4();
                case AUTHZ, EDGE, PROXY -> ApiFixtures.aProxyApiV4().toBuilder().type(type).build();
            };
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("apisThatAreNotHttpProxies")
        void should_refuse_a_v4_api_that_is_not_an_http_proxy(String caseName, Api api) {
            // Given
            fixture.givenADeployedApi(ignored -> api);

            // When
            var refusal = catchThrowable(() -> validate(aCommand()));

            // Then
            shouldBeRefused(refusal, "it is not an HTTP proxy API.");
        }

        @Test
        void should_refuse_an_api_never_deployed() {
            // Given
            fixture.givenAnApi(ApiFixtures.aProxyApiV4().toBuilder().lifecycleState(Api.LifecycleState.STOPPED).deployedAt(null).build());

            // When
            var refusal = catchThrowable(() -> validate(aCommand()));

            // Then
            shouldBeRefused(refusal, "it is not deployed.");
        }

        /** Deploying a stopped API writes a PUBLISH_API row, which the gateways load disabled. */
        @Test
        void should_refuse_a_stopped_api_even_with_a_deployment() {
            // Given
            fixture.givenADeployedApi(api -> api.toBuilder().lifecycleState(Api.LifecycleState.STOPPED).build());

            // When
            var refusal = catchThrowable(() -> validate(aCommand()));

            // Then
            shouldBeRefused(refusal, "it is not started.");
        }

        @Test
        void should_refuse_a_started_api_without_a_deployment() {
            // Given
            fixture.givenAnApi(ApiFixtures.aProxyApiV4());

            // When
            var refusal = catchThrowable(() -> validate(aCommand()));

            // Then
            shouldBeRefused(refusal, "it is not deployed.");
        }

        @ParameterizedTest
        @EnumSource(value = EventType.class, mode = EnumSource.Mode.EXCLUDE, names = { "PUBLISH_API", "START_API" })
        void should_refuse_a_started_api_whose_last_event_is_no_deployment(EventType type) {
            // Given
            fixture.givenAnApi(ApiFixtures.aProxyApiV4());
            fixture.givenADeployment(type);

            // When
            var refusal = catchThrowable(() -> validate(aCommand()));

            // Then
            shouldBeRefused(refusal, "it is not deployed.");
        }

        @Test
        void should_refuse_a_started_api_whose_deployment_cannot_be_identified() {
            // Given
            fixture.givenAnApi(ApiFixtures.aProxyApiV4());
            fixture.givenADeployment(EventType.PUBLISH_API, Map.of(Event.EventProperties.API_ID, API_ID));

            // When
            var refusal = catchThrowable(() -> validate(aCommand()));

            // Then
            shouldBeRefused(refusal, "it is not deployed.");
        }

        /** Only the row says what the gateways run: the date of the last deployment does not refuse a started API. */
        @Test
        void should_accept_a_started_api_with_a_deployment_and_no_deployment_date() {
            // Given
            fixture.givenADeployedApi(api -> api.toBuilder().deployedAt(null).build());

            // When
            var deploymentId = validate(aCommand());

            // Then
            assertThat(deploymentId).isEqualTo(DEPLOYMENT_ID);
        }

        /** The row has the id of the API: the deployment is the event the row copies. */
        @ParameterizedTest
        @EnumSource(value = EventType.class, names = { "PUBLISH_API", "START_API" })
        void should_answer_the_deployment_the_gateways_run(EventType type) {
            // Given
            fixture.givenAnApi(ApiFixtures.aProxyApiV4());
            fixture.givenADeployment(type);

            // When
            var deploymentId = validate(aCommand());

            // Then
            assertThat(deploymentId).isEqualTo(DEPLOYMENT_ID);
        }

        private static void shouldBeRefused(Throwable refusal, String reason) {
            assertThat(refusal)
                .isInstanceOf(ApiCannotRunLiveSessionException.class)
                .hasMessage("API 'api-id' cannot run a live session: " + reason);
        }
    }

    @Nested
    class RunningSession {

        private static final Instant END = NOW.plusMillis(TEN_MINUTES);

        @Test
        void should_refuse_a_second_session_with_the_running_one() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenAUser(USER_ID, "Jane", "Doe");
            var running = fixture.givenASession(session -> session);

            // When
            var refusal = catchThrowableOfType(LiveSessionAlreadyRunningException.class, () -> validateAt(aCommand(), NOW.plusMillis(1)));

            // Then
            assertThat(refusal).hasMessageContaining(API_ID);
            assertThat(refusal.getRunning().session()).isEqualTo(running);
            assertThat(refusal.getRunning().createdBy().displayName()).isEqualTo("Jane Doe");
        }

        @Test
        void should_refuse_a_second_session_until_the_last_millisecond_of_the_first() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenASession(session -> session);

            // When
            var refusal = catchThrowable(() -> validateAt(aCommand(), END.minusMillis(1)));

            // Then
            assertThat(refusal).isInstanceOf(LiveSessionAlreadyRunningException.class);
        }

        @Test
        void should_accept_a_session_at_the_end_of_the_previous_one() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenASession(session -> session);

            // When
            var deploymentId = validateAt(aCommand(), END);

            // Then
            assertThat(deploymentId).isEqualTo(DEPLOYMENT_ID);
        }

        @Test
        void should_accept_a_session_after_the_previous_one_is_stopped() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenASession(session -> session.stoppedAt(NOW.plusMillis(1)).stoppedBy(USER_ID));

            // When
            var deploymentId = validateAt(aCommand(), NOW.plusMillis(1));

            // Then
            assertThat(deploymentId).isEqualTo(DEPLOYMENT_ID);
        }

        @Test
        void should_ignore_the_session_of_another_api() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenASession(session -> session.apiId("another-api"));

            // When
            var deploymentId = validate(aCommand());

            // Then
            assertThat(deploymentId).isEqualTo(DEPLOYMENT_ID);
        }

        @Test
        void should_come_after_the_api() {
            // Given
            fixture.givenASession(session -> session);

            // When
            var refusal = catchThrowable(() -> validate(aCommand()));

            // Then
            assertThat(refusal).isInstanceOf(ApiNotFoundException.class);
        }
    }

    /** The name a session is renamed to: the rule of the start, except that it may not be left out. */
    @Nested
    class NewName {

        @ParameterizedTest
        @ValueSource(strings = { "  Bug   du header ", "Bug\tdu\nheader", "\r\nBug du\u00A0header\t" })
        void should_keep_the_name_with_its_whitespace_collapsed_and_trimmed(String name) {
            // When
            var kept = fixture.validateLiveSession.validateNewName(name);

            // Then
            assertThat(kept).isEqualTo("Bug du header");
        }

        @ParameterizedTest
        @NullSource
        @ValueSource(strings = { "", "   ", "\n\t\r", "\u200B\uFEFF", " \u200B " })
        void should_refuse_a_missing_or_blank_name(String name) {
            // When
            var refusal = catchThrowable(() -> fixture.validateLiveSession.validateNewName(name));

            // Then
            assertThat(refusal).isInstanceOf(MissingLiveSessionNameException.class).hasMessage("The name of a live session is required.");
        }

        @Test
        void should_accept_a_name_of_256_characters_once_collapsed() {
            // When
            var kept = fixture.validateLiveSession.validateNewName("  " + "a".repeat(256) + "  ");

            // Then
            assertThat(kept).isEqualTo("a".repeat(256));
        }

        @Test
        void should_refuse_a_name_of_257_characters() {
            // When
            var refusal = catchThrowable(() -> fixture.validateLiveSession.validateNewName("a".repeat(257)));

            // Then
            assertThat(refusal)
                .isInstanceOf(LiveSessionNameTooLongException.class)
                .hasMessage("The name of a live session must not exceed 256 characters.");
        }

        @Test
        void should_refuse_a_name_with_a_control_character() {
            // When
            var refusal = catchThrowable(() -> fixture.validateLiveSession.validateNewName("Bug\u0000du header"));

            // Then
            assertThat(refusal)
                .isInstanceOf(LiveSessionNameWithControlCharactersException.class)
                .hasMessage("The name of a live session must not contain control characters.");
        }
    }
}
