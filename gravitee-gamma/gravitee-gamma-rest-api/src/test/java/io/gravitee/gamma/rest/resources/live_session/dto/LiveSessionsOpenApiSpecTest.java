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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** The live sessions OpenAPI file is hand-written: these checks keep it in step with the records the endpoint uses. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LiveSessionsOpenApiSpecTest {

    private static final JsonNode SPEC = readSpec();

    static Stream<Arguments> documentedRecords() {
        return Stream.of(
            Arguments.of("StartLiveSession", StartLiveSessionRequestDto.class),
            Arguments.of("LiveSession", LiveSessionDto.class),
            Arguments.of("LiveSessionUser", LiveSessionDto.User.class),
            Arguments.of("LiveSessionConflict", LiveSessionConflictDto.class)
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("documentedRecords")
    void should_document_the_properties_of_a_record(String schema, Class<? extends Record> type) {
        // Given
        var properties = Arrays.stream(type.getRecordComponents()).map(LiveSessionsOpenApiSpecTest::jsonName).toList();

        // When
        var documented = names(SPEC.at("/components/schemas/" + schema + "/properties"));

        // Then
        assertThat(documented).containsExactlyElementsOf(properties);
    }

    @Test
    void should_document_what_the_request_requires_and_refuses() {
        // When
        var request = SPEC.at("/components/schemas/StartLiveSession");

        // Then
        assertSoftly(softly -> {
            softly
                .assertThat(texts(request.path("required")))
                .as("required properties")
                .containsExactly("apiId", "duration", "includeBodies");
            softly.assertThat(request.path("additionalProperties").asBoolean(true)).as("unknown keys").isFalse();
            softly.assertThat(request.at("/properties/name/maxLength").asInt()).as("name").isEqualTo(LiveSession.MAX_NAME_LENGTH);
        });
    }

    @Test
    void should_document_every_answer_of_the_start() {
        // When
        var responses = SPEC.at("/paths/~1organizations~1{orgId}~1environments~1{envId}~1live-sessions/post/responses");

        // Then
        assertThat(names(responses)).containsExactly("201", "400", "401", "403", "404", "409");
    }

    @Test
    void should_be_listed_in_the_documentation() {
        // When
        var index = resource("/openapi/index.html");

        // Then
        assertThat(index).contains("href=\"live-sessions/\"");
    }

    @Test
    void should_have_a_page_that_reads_the_file() {
        // When
        var page = resource("/openapi/live-sessions/index.html");

        // Then
        assertThat(page).contains("apiDescriptionUrl=\"live-sessions.yaml\"");
    }

    private static String jsonName(RecordComponent component) {
        var property = component.getAccessor().getAnnotation(JsonProperty.class);
        return property == null ? component.getName() : property.value();
    }

    private static List<String> names(JsonNode object) {
        Iterable<String> names = object::fieldNames;
        return StreamSupport.stream(names.spliterator(), false).toList();
    }

    private static List<String> texts(JsonNode array) {
        return StreamSupport.stream(array.spliterator(), false).map(JsonNode::asText).toList();
    }

    private static String resource(String path) {
        try (var resource = LiveSessionsOpenApiSpecTest.class.getResourceAsStream(path)) {
            return new String(resource.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static JsonNode readSpec() {
        try (var spec = LiveSessionsOpenApiSpecTest.class.getResourceAsStream("/openapi/live-sessions/openapi-live-sessions.yaml")) {
            return new YAMLMapper().readTree(spec);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
