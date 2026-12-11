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
package io.gravitee.gamma.rest.resources.live_session;

import static io.gravitee.common.http.HttpStatusCode.UNAUTHORIZED_401;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.API_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.NOW;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.SESSION_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.USER_ID;
import static jakarta.ws.rs.client.Entity.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import jakarta.annotation.Priority;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.glassfish.jersey.server.ResourceConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/** A caller Spring Security let through without a Gravitee user behind it. */
class LiveSessionsResourceUnidentifiedCallerTest extends AbstractLiveSessionResourceTest {

    private static volatile Authentication caller;

    @Override
    protected void decorate(ResourceConfig resourceConfig) {
        super.decorate(resourceConfig);
        resourceConfig.register(UnidentifiedCallerFilter.class);
    }

    @AfterEach
    void forgetTheCaller() {
        caller = null;
    }

    static Stream<Arguments> unidentifiedCallers() {
        return Stream.of(
            Arguments.of("no authentication", null),
            Arguments.of("a principal that is not a user", new UsernamePasswordAuthenticationToken("anonymousUser", ""))
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("unidentifiedCallers")
    void should_answer_401_to_a_caller_who_is_not_a_user(String caseName, Authentication unidentified) {
        // Given
        fixture.givenADeployedApi();
        caller = unidentified;

        // When
        var response = start(aRequest());

        // Then
        assertThat(response.getStatus()).isEqualTo(UNAUTHORIZED_401);
        shouldHaveStartedNothing();
    }

    static Stream<Arguments> invalidBodies() {
        return Stream.of(
            Arguments.of("no body", json("")),
            Arguments.of("a null body", json("null")),
            Arguments.of("an empty object", json("{}")),
            Arguments.of("no apiId", json(aRequestWithout("apiId"))),
            Arguments.of("no duration", json(aRequestWithout("duration"))),
            Arguments.of("no includeBodies", json(aRequestWithout("includeBodies"))),
            Arguments.of("a name of 257 characters", json(aRequestWith("name", "a".repeat(257))))
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidBodies")
    void should_answer_401_before_looking_at_the_body(String caseName, Entity<?> body) {
        // Given
        fixture.givenADeployedApi();

        // When
        var response = start(body);

        // Then
        assertThat(response.getStatus()).isEqualTo(UNAUTHORIZED_401);
        shouldHaveStartedNothing();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("unidentifiedCallers")
    void should_answer_401_to_a_caller_who_is_not_a_user_and_lists(String caseName, Authentication unidentified) {
        // Given
        fixture.givenADeployedApi();
        caller = unidentified;

        // When
        var response = rootTarget().queryParam("apiId", API_ID).request().get();

        // Then
        assertThat(response.getStatus()).isEqualTo(UNAUTHORIZED_401);
    }

    static Stream<Arguments> invalidQueries() {
        return Stream.of(
            Arguments.of("no apiId", Map.of()),
            Arguments.of("an empty apiId", Map.of("apiId", "")),
            Arguments.of("an unknown API", Map.of("apiId", "unknown")),
            Arguments.of("a page 0", Map.of("apiId", API_ID, "page", "0")),
            Arguments.of("no item per page", Map.of("apiId", API_ID, "perPage", "0"))
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidQueries")
    void should_answer_401_before_looking_at_the_query(String caseName, Map<String, String> query) {
        // Given
        fixture.givenADeployedApi();
        var target = rootTarget();
        for (var parameter : query.entrySet()) {
            target = target.queryParam(parameter.getKey(), parameter.getValue());
        }

        // When
        var response = target.request().get();

        // Then
        assertThat(response.getStatus()).isEqualTo(UNAUTHORIZED_401);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("unidentifiedCallers")
    void should_answer_401_to_a_caller_who_is_not_a_user_and_searches(String caseName, Authentication unidentified) {
        // Given
        fixture.givenADeployedApi();
        caller = unidentified;

        // When
        var response = rootTarget("_search").request().post(json(Map.of("apiId", API_ID)));

        // Then
        assertThat(response.getStatus()).isEqualTo(UNAUTHORIZED_401);
    }

    static Stream<Arguments> invalidSearches() {
        return Stream.of(
            Arguments.of("no body", json("")),
            Arguments.of("an empty object", json("{}")),
            Arguments.of("an unknown API", json(Map.of("apiId", "unknown"))),
            Arguments.of("an unknown status", json(Map.of("apiId", API_ID, "statuses", List.of("ENDED"))))
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidSearches")
    void should_answer_401_before_looking_at_the_search(String caseName, Entity<?> body) {
        // Given
        fixture.givenADeployedApi();

        // When
        var response = rootTarget("_search").request().post(body);

        // Then
        assertThat(response.getStatus()).isEqualTo(UNAUTHORIZED_401);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("unidentifiedCallers")
    void should_answer_401_to_a_caller_who_is_not_a_user_and_reads_a_session(String caseName, Authentication unidentified) {
        // Given
        fixture.givenASession(session -> session);
        caller = unidentified;

        // When
        var response = rootTarget(SESSION_ID).request().get();

        // Then
        assertThat(response.getStatus()).isEqualTo(UNAUTHORIZED_401);
        assertThat(fixture.userReads).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("unidentifiedCallers")
    void should_answer_401_before_looking_for_the_session(String caseName, Authentication unidentified) {
        // Given
        caller = unidentified;

        // When
        var response = rootTarget("unknown").request().get();

        // Then
        assertThat(response.getStatus()).isEqualTo(UNAUTHORIZED_401);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("unidentifiedCallers")
    void should_answer_401_to_a_caller_who_is_not_a_user_and_stops_a_session(String caseName, Authentication unidentified) {
        // Given
        var running = fixture.givenASession(session -> session);
        caller = unidentified;

        // When
        var response = rootTarget(SESSION_ID).path("_stop").request().post(null);

        // Then
        assertThat(response.getStatus()).isEqualTo(UNAUTHORIZED_401);
        assertSoftly(softly -> {
            softly.assertThat(fixture.userReads).as("user reads").isEmpty();
            softly.assertThat(fixture.sessions.sessions()).as("sessions").containsExactly(running);
            softly.assertThat(fixture.overlay.withdrawn()).as("withdrawn").isEmpty();
            softly.assertThat(fixture.audits.storage()).as("audits").isEmpty();
        });
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("unidentifiedCallers")
    void should_answer_401_before_looking_for_the_session_to_stop(String caseName, Authentication unidentified) {
        // Given
        caller = unidentified;

        // When
        var response = rootTarget("unknown").path("_stop").request().post(null);

        // Then
        assertThat(response.getStatus()).isEqualTo(UNAUTHORIZED_401);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("unidentifiedCallers")
    void should_answer_401_to_a_caller_who_is_not_a_user_and_renames_a_session(String caseName, Authentication unidentified) {
        // Given
        var running = fixture.givenASession(session -> session);
        caller = unidentified;

        // When
        var response = rootTarget(SESSION_ID).request().put(json(Map.of("name", "Bug du header")));

        // Then
        assertThat(response.getStatus()).isEqualTo(UNAUTHORIZED_401);
        assertSoftly(softly -> {
            softly.assertThat(fixture.userReads).as("user reads").isEmpty();
            softly.assertThat(fixture.sessions.sessions()).as("sessions").containsExactly(running);
            softly.assertThat(fixture.audits.storage()).as("audits").isEmpty();
        });
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("unidentifiedCallers")
    void should_answer_401_before_looking_for_the_session_to_rename(String caseName, Authentication unidentified) {
        // Given
        caller = unidentified;

        // When
        var response = rootTarget("unknown").request().put(json(Map.of("name", "Bug du header")));

        // Then
        assertThat(response.getStatus()).isEqualTo(UNAUTHORIZED_401);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("unidentifiedCallers")
    void should_answer_401_to_a_caller_who_is_not_a_user_and_deletes_a_session(String caseName, Authentication unidentified) {
        // Given
        var stopped = fixture.givenASession(session -> session.stoppedAt(NOW.plusSeconds(1)).stoppedBy(USER_ID));
        caller = unidentified;

        // When
        var response = rootTarget(SESSION_ID).request().delete();

        // Then
        assertThat(response.getStatus()).isEqualTo(UNAUTHORIZED_401);
        assertSoftly(softly -> {
            softly.assertThat(fixture.userReads).as("user reads").isEmpty();
            softly.assertThat(fixture.sessions.sessions()).as("sessions").containsExactly(stopped);
            softly.assertThat(fixture.audits.storage()).as("audits").isEmpty();
        });
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("unidentifiedCallers")
    void should_answer_401_before_looking_for_the_session_to_delete(String caseName, Authentication unidentified) {
        // Given
        caller = unidentified;

        // When
        var response = rootTarget("unknown").request().delete();

        // Then
        assertThat(response.getStatus()).isEqualTo(UNAUTHORIZED_401);
    }

    static Stream<Arguments> invalidNames() {
        return Stream.of(
            Arguments.of("no body", json("")),
            Arguments.of("a null body", json("null")),
            Arguments.of("no name", json("{}")),
            Arguments.of("a blank name", json(Map.of("name", " "))),
            Arguments.of("a name of 257 characters", json(Map.of("name", "a".repeat(257))))
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidNames")
    void should_answer_401_before_looking_at_the_name(String caseName, Entity<?> body) {
        // Given
        var running = fixture.givenASession(session -> session);

        // When
        var response = rootTarget(SESSION_ID).request().put(body);

        // Then
        assertThat(response.getStatus()).isEqualTo(UNAUTHORIZED_401);
        assertThat(fixture.sessions.sessions()).containsExactly(running);
    }

    /** Runs after the filter that authenticates the caller of the other tests. */
    @Priority(20)
    public static class UnidentifiedCallerFilter implements ContainerRequestFilter {

        @Override
        public void filter(ContainerRequestContext requestContext) {
            SecurityContextHolder.clearContext();
            if (caller != null) {
                SecurityContextHolder.getContext().setAuthentication(caller);
            }
        }
    }
}
