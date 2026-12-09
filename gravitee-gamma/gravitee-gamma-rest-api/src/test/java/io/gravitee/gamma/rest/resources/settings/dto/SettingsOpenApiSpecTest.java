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
package io.gravitee.gamma.rest.resources.settings.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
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
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

/** The settings OpenAPI file is hand-written: these checks keep it in step with the records the endpoint uses. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class SettingsOpenApiSpecTest {

    private static final JsonNode SPEC = readSpec();
    private static final String SETTINGS = "/paths/~1organizations~1{orgId}~1settings";

    static Stream<Arguments> documentedRecords() {
        return Stream.of(
            Arguments.of("Settings", SettingsDto.class),
            Arguments.of("OtelSettings", SettingsDto.Otel.class),
            Arguments.of("LiveSessionsSettings", SettingsDto.LiveSessions.class)
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("documentedRecords")
    void should_document_the_properties_of_a_record(String schema, Class<? extends Record> type) {
        // Given
        var properties = Arrays.stream(type.getRecordComponents()).map(SettingsOpenApiSpecTest::jsonName).toList();

        // When
        var documented = names(SPEC.at("/components/schemas/" + schema + "/properties"));

        // Then
        assertThat(documented).containsExactlyElementsOf(properties);
    }

    /** Every property is a primitive or a group always built, so none is ever left out of the answer. */
    @ParameterizedTest(name = "{0}")
    @MethodSource("documentedRecords")
    void should_require_the_properties_that_are_always_present(String schema, Class<? extends Record> type) {
        // Given
        var properties = Arrays.stream(type.getRecordComponents()).map(SettingsOpenApiSpecTest::jsonName).toList();

        // When
        var required = texts(SPEC.at("/components/schemas/" + schema + "/required"));

        // Then
        assertThat(required).containsExactlyElementsOf(properties);
    }

    @ParameterizedTest
    @CsvSource(
        textBlock = """
        Settings,             otel,          ,        '#/components/schemas/OtelSettings'
        Settings,             liveSessions,  ,        '#/components/schemas/LiveSessionsSettings'
        OtelSettings,         traceStorage,  boolean,
        OtelSettings,         logStorage,    boolean,
        LiveSessionsSettings, maxDuration,   integer,
        """
    )
    void should_document_the_type_of_a_property(String schema, String property, String type, String reference) {
        // When
        var documented = SPEC.at("/components/schemas/" + schema + "/properties/" + property);

        // Then
        assertSoftly(softly -> {
            softly.assertThat(documented.has("type") ? documented.path("type").asText() : null).as("type").isEqualTo(type);
            softly.assertThat(documented.has("$ref") ? documented.path("$ref").asText() : null).as("reference").isEqualTo(reference);
        });
    }

    @Test
    void should_document_the_longest_session_in_milliseconds_on_64_bits() {
        // When
        var maxDuration = SPEC.at("/components/schemas/LiveSessionsSettings/properties/maxDuration");

        // Then
        assertSoftly(softly -> {
            softly.assertThat(maxDuration.path("format").asText()).isEqualTo("int64");
            softly.assertThat(maxDuration.path("description").asText()).contains("milliseconds");
        });
    }

    @Test
    void should_document_every_answer_of_the_read() {
        // When
        var responses = SPEC.at(SETTINGS + "/get/responses");

        // Then
        assertThat(names(responses)).containsExactly("200", "401", "403");
    }

    @Test
    void should_document_the_read_as_the_settings() {
        // When
        var operation = SPEC.at(SETTINGS + "/get");

        // Then
        assertSoftly(softly -> {
            softly.assertThat(operation.path("operationId").asText()).isEqualTo("getSettings");
            softly
                .assertThat(operation.at("/responses/200/content/application~1json/schema/$ref").asText())
                .isEqualTo("#/components/schemas/Settings");
            softly.assertThat(operation.at("/responses/401/$ref").asText()).isEqualTo("#/components/responses/Unauthorized");
        });
    }

    @Test
    void should_describe_the_refusal_of_the_read_in_the_operation() {
        // When
        var response = SPEC.at(SETTINGS + "/get/responses/403");

        // Then
        assertSoftly(softly -> {
            softly.assertThat(response.path("description").asText()).contains("no role in this organization", "does not exist");
            softly.assertThat(response.at("/content/application~1json/schema/$ref").asText()).isEqualTo("#/components/schemas/Error");
        });
    }

    @Test
    void should_document_the_parameters_of_the_read() {
        // When
        var operation = SPEC.at(SETTINGS + "/get");
        var parameters = SPEC.at(SETTINGS + "/parameters")
            .valueStream()
            .map(parameter -> SPEC.at(parameter.path("$ref").asText().substring(1)))
            .toList();

        // Then
        assertSoftly(softly -> {
            softly.assertThat(operation.has("parameters")).as("parameters of its own").isFalse();
            softly
                .assertThat(parameters)
                .extracting(parameter -> parameter.path("name").asText())
                .containsExactly("orgId");
            softly
                .assertThat(parameters)
                .extracting(parameter -> parameter.path("in").asText())
                .containsOnly("path");
            softly
                .assertThat(parameters)
                .extracting(parameter -> parameter.path("required").asBoolean())
                .containsOnly(true);
        });
    }

    @Test
    void should_be_listed_in_the_documentation() {
        // When
        var index = resource("/openapi/index.html");

        // Then
        assertThat(index).contains("href=\"settings/\"");
    }

    @Test
    void should_have_a_page_that_reads_the_file() {
        // When
        var page = resource("/openapi/settings/index.html");

        // Then
        assertThat(page).contains("apiDescriptionUrl=\"settings.yaml\"");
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
        try (var resource = SettingsOpenApiSpecTest.class.getResourceAsStream(path)) {
            return new String(resource.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static JsonNode readSpec() {
        try (var spec = SettingsOpenApiSpecTest.class.getResourceAsStream("/openapi/settings/openapi-settings.yaml")) {
            return new YAMLMapper().readTree(spec);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
