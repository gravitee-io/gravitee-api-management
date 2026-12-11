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
package io.gravitee.gamma.rest.resources.live_session.dto;

import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.NOW;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.TEN_MINUTES;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.USER_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.aLiveSession;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.gravitee.apim.core.user.model.BaseUserEntity;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import io.gravitee.gamma.rest.core.live_session.model.LiveSessionWithUsers;
import java.time.Instant;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LiveSessionDtoTest {

    private static final BaseUserEntity CREATOR = BaseUserEntity.builder().id(USER_ID).firstname("Jane").lastname("Doe").build();
    private static final BaseUserEntity STOPPER = BaseUserEntity.builder().id("stopper-id").firstname("John").build();

    // writes the dates as numbers unless told otherwise, as the rest-api mapper does
    private final JsonMapper mapper = JsonMapper.builder()
        .addModule(new JavaTimeModule())
        .enable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
        .build();

    private JsonNode json(LiveSessionWithUsers session) {
        return json(session, NOW);
    }

    private JsonNode json(LiveSessionWithUsers session, Instant now) {
        return mapper.valueToTree(LiveSessionDto.from(session, now));
    }

    @Test
    void should_write_when_and_by_whom_a_session_was_stopped() {
        // Given
        var stopped = aLiveSession().stoppedAt(NOW.plusMillis(1)).stoppedBy("stopper-id").build();

        // When
        var json = json(new LiveSessionWithUsers(stopped, CREATOR, STOPPER));

        // Then
        assertSoftly(softly -> {
            softly.assertThat(json.get("createdAt").asText()).isEqualTo("2026-11-30T10:15:30.123Z");
            softly.assertThat(json.get("stoppedAt").asText()).isEqualTo("2026-11-30T10:15:30.124Z");
            softly.assertThat(json.get("createdBy")).hasToString("{\"id\":\"user-id\",\"displayName\":\"Jane Doe\"}");
            softly.assertThat(json.get("stoppedBy")).hasToString("{\"id\":\"stopper-id\",\"displayName\":\"John\"}");
        });
    }

    @Test
    void should_leave_out_the_stop_of_a_session_nobody_stopped() {
        // Given
        var running = aLiveSession().build();

        // When
        var json = json(new LiveSessionWithUsers(running, CREATOR, null));

        // Then
        assertThat(json.fieldNames()).toIterable().doesNotContain("stoppedAt", "stoppedBy");
    }

    @Test
    void should_write_the_filters_sorted() {
        // Given
        var filtered = aLiveSession()
            .filters(new LiveSession.Filters(Set.of("POST", "GET"), Set.of("/pets", "/orders", "/admin"), Set.of(502, 500)))
            .build();

        // When
        var json = json(new LiveSessionWithUsers(filtered, CREATOR, null));

        // Then
        assertThat(json.get("filters")).hasToString(
            "{'methods':['GET','POST'],'paths':['/admin','/orders','/pets'],'statuses':[500,502]}".replace('\'', '"')
        );
    }

    @Test
    void should_write_three_empty_lists_for_a_session_that_filters_nothing() {
        // Given
        var unfiltered = aLiveSession().filters(LiveSession.Filters.none()).build();

        // When
        var json = json(new LiveSessionWithUsers(unfiltered, CREATOR, null));

        // Then
        assertThat(json.get("filters")).hasToString("{\"methods\":[],\"paths\":[],\"statuses\":[]}");
    }

    @Test
    void should_leave_out_the_name_of_a_user_who_no_longer_exists() {
        // Given
        var unknown = BaseUserEntity.builder().id(USER_ID).build();

        // When
        var json = json(new LiveSessionWithUsers(aLiveSession().build(), unknown, null));

        // Then
        assertThat(json.get("createdBy")).hasToString("{\"id\":\"user-id\"}");
    }

    static Stream<Arguments> statuses() {
        return Stream.of(
            Arguments.of("RUNNING", NOW.plusMillis(TEN_MINUTES - 1), (UnaryOperator<LiveSession.LiveSessionBuilder>) session -> session),
            Arguments.of("EXPIRED", NOW.plusMillis(TEN_MINUTES), (UnaryOperator<LiveSession.LiveSessionBuilder>) session -> session),
            Arguments.of(
                "STOPPED",
                NOW.plusMillis(TEN_MINUTES - 1),
                (UnaryOperator<LiveSession.LiveSessionBuilder>) session -> session.stoppedAt(NOW.plusMillis(1)).stoppedBy("stopper-id")
            )
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("statuses")
    void should_write_the_status_of_the_session_at_the_instant_given(
        String expected,
        Instant now,
        UnaryOperator<LiveSession.LiveSessionBuilder> customizer
    ) {
        // Given
        var session = customizer.apply(aLiveSession()).build();

        // When
        var json = json(new LiveSessionWithUsers(session, CREATOR, null), now);

        // Then
        assertThat(json.get("status").asText()).isEqualTo(expected);
    }
}
