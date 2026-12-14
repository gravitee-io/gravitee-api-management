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
import io.gravitee.common.http.HttpMethod;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import io.gravitee.gamma.rest.core.live_session.model.LiveSessionStatus;
import io.gravitee.gamma.rest.core.live_session.use_case.ListLiveSessionCallsUseCase;
import io.gravitee.gamma.rest.core.tracing.model.SpanKind;
import io.gravitee.gamma.rest.core.tracing.model.SpanStatus;
import io.gravitee.gamma.rest.resources.dto.PaginatedResponseDto;
import io.gravitee.gamma.rest.resources.tracing.dto.PayloadLogDto;
import io.gravitee.gamma.rest.resources.tracing.dto.SpanDto;
import io.gravitee.gamma.rest.resources.tracing.dto.SpanEventDto;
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

/** The live sessions OpenAPI file is hand-written: these checks keep it in step with the records the endpoint uses. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LiveSessionsOpenApiSpecTest {

    private static final JsonNode SPEC = readSpec();
    private static final String LIST = "/paths/~1organizations~1{orgId}~1environments~1{envId}~1live-sessions/get";
    private static final String ONE_SESSION = "/paths/~1organizations~1{orgId}~1environments~1{envId}~1live-sessions~1{sessionId}";
    private static final String SEARCH = "/paths/~1organizations~1{orgId}~1environments~1{envId}~1live-sessions~1_search/post";
    private static final String STOP = "/paths/~1organizations~1{orgId}~1environments~1{envId}~1live-sessions~1{sessionId}~1_stop";
    private static final String CALLS = "/paths/~1organizations~1{orgId}~1environments~1{envId}~1live-sessions~1{sessionId}~1calls";
    private static final String ONE_CALL = CALLS + "~1{callId}";

    static Stream<Arguments> documentedRecords() {
        return Stream.of(
            Arguments.of("StartLiveSession", StartLiveSessionRequestDto.class),
            Arguments.of("LiveSession", LiveSessionDto.class),
            Arguments.of("LiveSessionsResponse", PaginatedResponseDto.class),
            Arguments.of("Pagination", PaginatedResponseDto.Pagination.class),
            Arguments.of("LiveSessionUser", LiveSessionDto.User.class),
            Arguments.of("LiveSessionConflict", LiveSessionConflictDto.class),
            Arguments.of("LiveSessionFilters", StartLiveSessionRequestDto.Filters.class),
            Arguments.of("SearchLiveSessions", SearchLiveSessionsRequestDto.class),
            Arguments.of("LiveSessionCallsResponse", LiveSessionCallsResponseDto.class),
            Arguments.of("LiveSessionCallsPagination", LiveSessionCallsResponseDto.Pagination.class),
            Arguments.of("LiveSessionCall", LiveSessionCallDto.class),
            Arguments.of("LiveSessionCallDetail", LiveSessionCallDetailDto.class),
            Arguments.of("Gateway", LiveSessionCallDetailDto.Gateway.class),
            Arguments.of("Span", SpanDto.class),
            Arguments.of("SpanEvent", SpanEventDto.class),
            Arguments.of("PayloadLog", PayloadLogDto.class)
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
    void should_document_the_values_of_the_status_of_a_session() {
        // When
        var values = texts(SPEC.at("/components/schemas/LiveSession/properties/status/enum"));

        // Then
        assertThat(values).containsExactlyElementsOf(Arrays.stream(LiveSessionStatus.values()).map(LiveSessionStatus::name).toList());
    }

    @Test
    void should_document_the_status_of_a_session_as_always_present_and_computed_by_the_server() {
        // When
        var session = SPEC.at("/components/schemas/LiveSession");

        // Then
        assertSoftly(softly -> {
            softly.assertThat(texts(session.path("required"))).as("always present").contains("status");
            softly.assertThat(session.at("/properties/status/readOnly").asBoolean()).as("read-only").isTrue();
            softly
                .assertThat(session.at("/properties/status/description").asText().replaceAll("\\s+", " "))
                .as("computed")
                .contains("Computed by the server", "never stored");
        });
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

    /** One schema for both: the filters a request sends and the ones a session carries are the same lists. */
    @Test
    void should_document_the_filters_of_the_request_and_of_the_session_with_one_schema() {
        // Given
        var carried = Arrays.stream(LiveSessionDto.Filters.class.getRecordComponents()).map(LiveSessionsOpenApiSpecTest::jsonName).toList();

        // When
        var schemas = SPEC.at("/components/schemas");

        // Then
        assertSoftly(softly -> {
            softly
                .assertThat(names(schemas.at("/LiveSessionFilters/properties")))
                .as("lists of a session")
                .containsExactlyElementsOf(carried);
            softly
                .assertThat(schemas.at("/StartLiveSession/properties/filters/$ref").asText())
                .as("request")
                .isEqualTo("#/components/schemas/LiveSessionFilters");
            softly
                .assertThat(schemas.at("/LiveSession/properties/filters/$ref").asText())
                .as("session")
                .isEqualTo("#/components/schemas/LiveSessionFilters");
            softly.assertThat(texts(schemas.at("/LiveSession/required"))).as("always carried by a session").contains("filters");
        });
    }

    @Test
    void should_document_what_the_filters_accept() {
        // When
        var filters = SPEC.at("/components/schemas/LiveSessionFilters");

        // Then
        assertSoftly(softly -> {
            softly.assertThat(filters.path("additionalProperties").asBoolean(true)).as("unknown keys").isFalse();
            softly.assertThat(filters.has("required")).as("each list optional in a request").isFalse();
            softly
                .assertThat(texts(filters.at("/properties/methods/items/enum")))
                .as("methods")
                .containsExactlyElementsOf(Arrays.stream(HttpMethod.values()).map(HttpMethod::name).toList());
            softly
                .assertThat(Stream.of("methods", "paths", "statuses").filter(list -> filters.at("/properties/" + list).has("uniqueItems")))
                .as("duplicates accepted, then kept once")
                .isEmpty();
            softly
                .assertThat(filters.path("description").asText().replaceAll("\\s+", " "))
                .as("duplicates")
                .contains("In each list, a value given twice is kept once");
            softly.assertThat(filters.at("/properties/paths/items/minLength").asInt()).as("shortest path").isEqualTo(1);
            softly
                .assertThat(filters.at("/properties/paths/items/maxLength").asInt())
                .as("longest path")
                .isEqualTo(LiveSession.Filters.MAX_PATH_LENGTH);
            softly.assertThat(filters.at("/properties/paths/maxItems").asInt()).as("most paths").isEqualTo(LiveSession.Filters.MAX_PATHS);
            softly
                .assertThat(filters.at("/properties/paths/description").asText().replaceAll("\\s+", " "))
                .as("most paths, counted as sent")
                .contains("at most 50 paths, a path given twice counting twice")
                .doesNotContain("liveSessions.maxPaths");
            softly
                .assertThat(filters.at("/properties/statuses/items/minimum").asInt())
                .as("lowest status")
                .isEqualTo(LiveSession.Filters.MIN_STATUS);
            softly
                .assertThat(filters.at("/properties/statuses/items/maximum").asInt())
                .as("highest status")
                .isEqualTo(LiveSession.Filters.MAX_STATUS);
        });
    }

    @Test
    void should_describe_the_body_capture() {
        // When
        var includeBodies = SPEC.at("/components/schemas/StartLiveSession/properties/includeBodies/description").asText();

        // Then
        assertThat(includeBodies.replaceAll("\\s+", " "))
            .startsWith("Whether the session captures the bodies of the calls.")
            .as("a body beyond the memory budget of the gateway")
            .contains("A body is skipped when the memory", "`http.body.not_captured` with the reason `budget`");
    }

    @Test
    void should_describe_the_refusals_of_the_filters() {
        // When
        var refusals = SPEC.at("/components/responses/BadRequest/description").asText();

        // Then
        assertThat(refusals).contains("method of the filters", "path of the filters", "Basic Multilingual Plane", "status of the filters");
        assertThat(refusals.replaceAll("\\s+", " "))
            .as("most paths")
            .contains("more than 50 paths")
            .doesNotContain("liveSessions.maxPaths");
        assertThat(refusals.replaceAll("\\s+", " "))
            .as("control characters in a path, apart from the name")
            .contains("path of the filters is blank, holds a control character");
    }

    @Test
    void should_document_that_a_path_holds_no_surrogate() {
        // When
        var path = SPEC.at("/components/schemas/LiveSessionFilters/properties/paths/items/description").asText();

        // Then
        assertThat(path).contains("Basic Multilingual Plane", "emoji", "surrogate");
    }

    @Test
    void should_document_that_a_path_holds_no_control_character() {
        // When
        var path = SPEC.at("/components/schemas/LiveSessionFilters/properties/paths/items/description").asText();

        // Then
        assertThat(path.replaceAll("\\s+", " ")).contains("no control character");
    }

    @Test
    void should_document_every_answer_of_the_start() {
        // When
        var responses = SPEC.at("/paths/~1organizations~1{orgId}~1environments~1{envId}~1live-sessions/post/responses");

        // Then
        assertThat(names(responses)).containsExactly("201", "400", "401", "403", "404", "409");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("alwaysPresentProperties")
    void should_require_the_properties_that_are_always_present(String schema, Class<? extends Record> type) {
        // Given
        var properties = Arrays.stream(type.getRecordComponents()).map(LiveSessionsOpenApiSpecTest::jsonName).toList();

        // When
        var required = texts(SPEC.at("/components/schemas/" + schema + "/required"));

        // Then
        assertThat(required).containsExactlyElementsOf(properties);
    }

    static Stream<Arguments> alwaysPresentProperties() {
        return Stream.of(
            Arguments.of("LiveSessionsResponse", PaginatedResponseDto.class),
            Arguments.of("Pagination", PaginatedResponseDto.Pagination.class),
            Arguments.of("LiveSessionCallsResponse", LiveSessionCallsResponseDto.class),
            Arguments.of("LiveSessionCallsPagination", LiveSessionCallsResponseDto.Pagination.class),
            Arguments.of("SpanEvent", SpanEventDto.class)
        );
    }

    @Test
    void should_document_every_answer_of_the_list() {
        // When
        var responses = SPEC.at(LIST + "/responses");

        // Then
        assertThat(names(responses)).containsExactly("200", "400", "401", "403", "404");
    }

    @Test
    void should_document_the_list_as_pages_of_sessions() {
        // When
        var response = SPEC.at(LIST + "/responses/200/content/application~1json/schema/$ref").asText();
        var items = SPEC.at("/components/schemas/LiveSessionsResponse/properties/data/items/$ref").asText();

        // Then
        assertThat(response).isEqualTo("#/components/schemas/LiveSessionsResponse");
        assertThat(items).isEqualTo("#/components/schemas/LiveSession");
    }

    @Test
    void should_document_the_parameters_of_the_list() {
        // When
        var operation = SPEC.at(LIST);
        var parameters = operation
            .path("parameters")
            .valueStream()
            .map(parameter -> SPEC.at(parameter.path("$ref").asText().substring(1)))
            .toList();

        // Then
        assertSoftly(softly -> {
            softly.assertThat(operation.path("operationId").asText()).isEqualTo("listLiveSessions");
            softly
                .assertThat(parameters)
                .extracting(parameter -> parameter.path("name").asText())
                .containsExactly("apiId", "page", "perPage");
            softly
                .assertThat(parameters)
                .extracting(parameter -> parameter.path("in").asText())
                .containsOnly("query");
            softly
                .assertThat(parameters)
                .extracting(parameter -> parameter.path("required").asBoolean())
                .containsExactly(true, false, false);
        });
    }

    @ParameterizedTest
    @CsvSource(
        textBlock = """
        pageParam,    1, , 1
        perPageParam, 1, 100, 10
        callsPerPageParam, 1, 100, 100
        """
    )
    void should_document_the_bounds_of_a_page(String parameter, int minimum, Integer maximum, int defaultValue) {
        // When
        var schema = SPEC.at("/components/parameters/" + parameter + "/schema");

        // Then
        assertSoftly(softly -> {
            softly.assertThat(schema.path("minimum").asInt()).as("minimum").isEqualTo(minimum);
            softly.assertThat(schema.has("maximum") ? schema.path("maximum").asInt() : null).as("maximum").isEqualTo(maximum);
            softly.assertThat(schema.path("default").asInt()).as("default").isEqualTo(defaultValue);
        });
    }

    @Test
    void should_document_every_answer_of_the_search() {
        // When
        var responses = SPEC.at(SEARCH + "/responses");

        // Then
        assertThat(names(responses)).containsExactly("200", "400", "401", "403", "404");
    }

    @Test
    void should_document_the_search_as_pages_of_sessions_found_from_a_body() {
        // When
        var operation = SPEC.at(SEARCH);

        // Then
        assertSoftly(softly -> {
            softly.assertThat(operation.path("operationId").asText()).isEqualTo("searchLiveSessions");
            softly.assertThat(operation.at("/requestBody/required").asBoolean()).as("body required").isTrue();
            softly
                .assertThat(operation.at("/requestBody/content/application~1json/schema/$ref").asText())
                .as("request body")
                .isEqualTo("#/components/schemas/SearchLiveSessions");
            softly
                .assertThat(operation.at("/responses/200/content/application~1json/schema/$ref").asText())
                .as("answer body")
                .isEqualTo("#/components/schemas/LiveSessionsResponse");
            softly.assertThat(operation.at("/responses/401/$ref").asText()).isEqualTo("#/components/responses/Unauthorized");
        });
    }

    @Test
    void should_document_the_page_of_the_search_in_the_query_string() {
        // When
        var parameters = SPEC.at(SEARCH + "/parameters")
            .valueStream()
            .map(parameter -> SPEC.at(parameter.path("$ref").asText().substring(1)))
            .toList();

        // Then
        assertSoftly(softly -> {
            softly
                .assertThat(parameters)
                .extracting(parameter -> parameter.path("name").asText())
                .containsExactly("page", "perPage");
            softly
                .assertThat(parameters)
                .extracting(parameter -> parameter.path("in").asText())
                .containsOnly("query");
        });
    }

    @Test
    void should_document_what_the_search_requires_and_refuses() {
        // When
        var search = SPEC.at("/components/schemas/SearchLiveSessions");

        // Then
        assertSoftly(softly -> {
            softly.assertThat(texts(search.path("required"))).as("required properties").containsExactly("apiId");
            softly.assertThat(search.path("additionalProperties").asBoolean(true)).as("unknown keys").isFalse();
        });
    }

    @Test
    void should_document_the_statuses_a_search_accepts() {
        // When
        var values = texts(SPEC.at("/components/schemas/SearchLiveSessions/properties/statuses/items/enum"));

        // Then
        assertThat(values).containsExactlyElementsOf(Arrays.stream(LiveSessionStatus.values()).map(LiveSessionStatus::name).toList());
    }

    @Test
    void should_document_the_text_of_a_search_as_literal() {
        // When
        var q = SPEC.at("/components/schemas/SearchLiveSessions/properties/q/description").asText();

        // Then
        assertThat(q.replaceAll("\\s+", " ")).contains("Literal text, not a pattern");
    }

    @Test
    void should_document_the_longest_text_of_a_search() {
        // When
        var maxLength = SPEC.at("/components/schemas/SearchLiveSessions/properties/q/maxLength").asInt();

        // Then
        assertThat(maxLength).isEqualTo(LiveSession.MAX_NAME_LENGTH);
    }

    @ParameterizedTest
    @CsvSource({ "400, statuses", "403, read the sessions", "404, No API" })
    void should_describe_the_refusals_of_the_search_in_the_operation(String status, String subject) {
        // When
        var response = SPEC.at(SEARCH + "/responses/" + status);

        // Then
        assertSoftly(softly -> {
            softly.assertThat(response.path("description").asText()).contains(subject);
            softly.assertThat(response.at("/content/application~1json/schema/$ref").asText()).isEqualTo("#/components/schemas/Error");
        });
    }

    @Test
    void should_document_every_answer_of_the_read() {
        // When
        var responses = SPEC.at(ONE_SESSION + "/get/responses");

        // Then
        assertThat(names(responses)).containsExactly("200", "401", "403", "404");
    }

    @Test
    void should_document_the_read_as_a_session() {
        // When
        var operation = SPEC.at(ONE_SESSION + "/get");

        // Then
        assertSoftly(softly -> {
            softly.assertThat(operation.path("operationId").asText()).isEqualTo("getLiveSession");
            softly
                .assertThat(operation.at("/responses/200/content/application~1json/schema/$ref").asText())
                .isEqualTo("#/components/schemas/LiveSession");
        });
    }

    @ParameterizedTest
    @CsvSource({ "403", "404" })
    void should_describe_the_refusals_of_the_read_in_the_operation(String status) {
        // When
        var response = SPEC.at(ONE_SESSION + "/get/responses/" + status);

        // Then
        assertSoftly(softly -> {
            softly.assertThat(response.path("description").asText()).contains("session");
            softly.assertThat(response.at("/content/application~1json/schema/$ref").asText()).isEqualTo("#/components/schemas/Error");
        });
    }

    @Test
    void should_document_the_parameters_of_the_read() {
        // When
        var parameters = SPEC.at(ONE_SESSION + "/parameters")
            .valueStream()
            .map(parameter -> SPEC.at(parameter.path("$ref").asText().substring(1)))
            .toList();

        // Then
        assertSoftly(softly -> {
            softly
                .assertThat(parameters)
                .extracting(parameter -> parameter.path("name").asText())
                .containsExactly("orgId", "envId", "sessionId");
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
    void should_document_every_answer_of_the_stop() {
        // When
        var responses = SPEC.at(STOP + "/post/responses");

        // Then
        assertThat(names(responses)).containsExactly("204", "401", "403", "404");
    }

    @Test
    void should_document_the_stop_without_a_body() {
        // When
        var operation = SPEC.at(STOP + "/post");

        // Then
        assertSoftly(softly -> {
            softly.assertThat(operation.path("operationId").asText()).isEqualTo("stopLiveSession");
            softly.assertThat(operation.has("requestBody")).as("request body").isFalse();
            softly.assertThat(operation.at("/responses/204").has("content")).as("answer body").isFalse();
            softly.assertThat(operation.at("/responses/401/$ref").asText()).isEqualTo("#/components/responses/Unauthorized");
        });
    }

    @ParameterizedTest
    @CsvSource({ "403", "404" })
    void should_describe_the_refusals_of_the_stop_in_the_operation(String status) {
        // When
        var response = SPEC.at(STOP + "/post/responses/" + status);

        // Then
        assertSoftly(softly -> {
            softly.assertThat(response.path("description").asText()).contains("session");
            softly.assertThat(response.at("/content/application~1json/schema/$ref").asText()).isEqualTo("#/components/schemas/Error");
        });
    }

    @Test
    void should_document_the_parameters_of_the_stop() {
        // When
        var parameters = SPEC.at(STOP + "/parameters")
            .valueStream()
            .map(parameter -> SPEC.at(parameter.path("$ref").asText().substring(1)))
            .toList();

        // Then
        assertSoftly(softly -> {
            softly
                .assertThat(parameters)
                .extracting(parameter -> parameter.path("name").asText())
                .containsExactly("orgId", "envId", "sessionId");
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
    void should_document_every_answer_of_the_update() {
        // When
        var responses = SPEC.at(ONE_SESSION + "/put/responses");

        // Then
        assertThat(names(responses)).containsExactly("200", "400", "401", "403", "404");
    }

    @Test
    void should_document_the_update_as_a_session_renamed_from_a_body() {
        // When
        var operation = SPEC.at(ONE_SESSION + "/put");

        // Then
        assertSoftly(softly -> {
            softly.assertThat(operation.path("operationId").asText()).isEqualTo("updateLiveSession");
            softly
                .assertThat(operation.at("/requestBody/content/application~1json/schema/$ref").asText())
                .as("request body")
                .isEqualTo("#/components/schemas/UpdateLiveSession");
            softly
                .assertThat(operation.at("/responses/200/content/application~1json/schema/$ref").asText())
                .as("answer body")
                .isEqualTo("#/components/schemas/LiveSession");
            softly.assertThat(operation.at("/responses/401/$ref").asText()).isEqualTo("#/components/responses/Unauthorized");
        });
    }

    @ParameterizedTest
    @CsvSource({ "400, name", "403, session", "404, session" })
    void should_describe_the_refusals_of_the_update_in_the_operation(String status, String subject) {
        // When
        var response = SPEC.at(ONE_SESSION + "/put/responses/" + status);

        // Then
        assertSoftly(softly -> {
            softly.assertThat(response.path("description").asText()).contains(subject);
            softly.assertThat(response.at("/content/application~1json/schema/$ref").asText()).isEqualTo("#/components/schemas/Error");
        });
    }

    @Test
    void should_document_the_parameters_of_the_update() {
        // When
        var operation = SPEC.at(ONE_SESSION + "/put");
        var parameters = SPEC.at(ONE_SESSION + "/parameters")
            .valueStream()
            .map(parameter -> SPEC.at(parameter.path("$ref").asText().substring(1)))
            .toList();

        // Then
        assertSoftly(softly -> {
            softly.assertThat(operation.has("parameters")).as("parameters of its own").isFalse();
            softly
                .assertThat(parameters)
                .extracting(parameter -> parameter.path("name").asText())
                .containsExactly("orgId", "envId", "sessionId");
            softly
                .assertThat(parameters)
                .extracting(parameter -> parameter.path("in").asText())
                .containsOnly("path");
        });
    }

    @Test
    void should_document_what_the_update_requires_and_refuses() {
        // Given
        var properties = Arrays.stream(UpdateLiveSessionRequestDto.class.getRecordComponents())
            .map(LiveSessionsOpenApiSpecTest::jsonName)
            .toList();

        // When
        var request = SPEC.at("/components/schemas/UpdateLiveSession");

        // Then
        assertSoftly(softly -> {
            softly.assertThat(names(request.path("properties"))).as("properties").containsExactlyElementsOf(properties);
            softly.assertThat(texts(request.path("required"))).as("required properties").containsExactly("name");
            softly.assertThat(request.path("additionalProperties").asBoolean(true)).as("unknown keys").isFalse();
            softly.assertThat(request.at("/properties/name/maxLength").asInt()).as("name").isEqualTo(LiveSession.MAX_NAME_LENGTH);
        });
    }

    @Test
    void should_document_every_answer_of_the_delete() {
        // When
        var responses = SPEC.at(ONE_SESSION + "/delete/responses");

        // Then
        assertThat(names(responses)).containsExactly("204", "401", "403", "404", "409");
    }

    @Test
    void should_document_the_delete_without_a_body() {
        // When
        var operation = SPEC.at(ONE_SESSION + "/delete");

        // Then
        assertSoftly(softly -> {
            softly.assertThat(operation.path("operationId").asText()).isEqualTo("deleteLiveSession");
            softly.assertThat(operation.has("requestBody")).as("request body").isFalse();
            softly.assertThat(operation.at("/responses/204").has("content")).as("answer body").isFalse();
            softly.assertThat(operation.at("/responses/401/$ref").asText()).isEqualTo("#/components/responses/Unauthorized");
        });
    }

    @ParameterizedTest
    @CsvSource({ "403, delete the sessions", "404, No session", "409, running" })
    void should_describe_the_refusals_of_the_delete_in_the_operation(String status, String subject) {
        // When
        var response = SPEC.at(ONE_SESSION + "/delete/responses/" + status);

        // Then
        assertSoftly(softly -> {
            softly.assertThat(response.path("description").asText()).contains(subject);
            softly.assertThat(response.at("/content/application~1json/schema/$ref").asText()).isEqualTo("#/components/schemas/Error");
        });
    }

    @Test
    void should_document_the_parameters_of_the_delete() {
        // When
        var operation = SPEC.at(ONE_SESSION + "/delete");
        var parameters = SPEC.at(ONE_SESSION + "/parameters")
            .valueStream()
            .map(parameter -> SPEC.at(parameter.path("$ref").asText().substring(1)))
            .toList();

        // Then
        assertSoftly(softly -> {
            softly.assertThat(operation.has("parameters")).as("parameters of its own").isFalse();
            softly
                .assertThat(parameters)
                .extracting(parameter -> parameter.path("name").asText())
                .containsExactly("orgId", "envId", "sessionId");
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
    void should_document_every_answer_of_the_call_list() {
        // When
        var responses = SPEC.at(CALLS + "/get/responses");

        // Then
        assertThat(names(responses)).containsExactly("200", "400", "401", "403", "404");
    }

    @Test
    void should_document_the_call_list_as_pages_of_calls() {
        // When
        var operation = SPEC.at(CALLS + "/get");

        // Then
        assertSoftly(softly -> {
            softly.assertThat(operation.path("operationId").asText()).isEqualTo("listLiveSessionCalls");
            softly
                .assertThat(operation.at("/responses/200/content/application~1json/schema/$ref").asText())
                .isEqualTo("#/components/schemas/LiveSessionCallsResponse");
            softly
                .assertThat(SPEC.at("/components/schemas/LiveSessionCallsResponse/properties/data/items/$ref").asText())
                .isEqualTo("#/components/schemas/LiveSessionCall");
            softly
                .assertThat(SPEC.at("/components/schemas/LiveSessionCallsResponse/properties/pagination/$ref").asText())
                .isEqualTo("#/components/schemas/LiveSessionCallsPagination");
            softly.assertThat(operation.at("/responses/401/$ref").asText()).isEqualTo("#/components/responses/Unauthorized");
        });
    }

    @Test
    void should_document_the_parameters_of_the_call_list() {
        // When
        var parameters = Stream.concat(SPEC.at(CALLS + "/parameters").valueStream(), SPEC.at(CALLS + "/get/parameters").valueStream())
            .map(parameter -> SPEC.at(parameter.path("$ref").asText().substring(1)))
            .toList();

        // Then
        assertSoftly(softly -> {
            softly
                .assertThat(parameters)
                .extracting(parameter -> parameter.path("name").asText())
                .containsExactly("orgId", "envId", "sessionId", "perPage", "from", "before");
            softly
                .assertThat(parameters)
                .extracting(parameter -> parameter.path("in").asText())
                .containsExactly("path", "path", "path", "query", "query", "query");
            softly
                .assertThat(parameters)
                .extracting(parameter -> parameter.path("required").asBoolean())
                .containsExactly(true, true, true, false, false, false);
        });
    }

    @Test
    void should_bound_the_calls_of_a_page_like_the_use_case() {
        // When
        var maximum = SPEC.at("/components/parameters/callsPerPageParam/schema/maximum").asInt();

        // Then
        assertThat(maximum).isEqualTo(ListLiveSessionCallsUseCase.MAX_PER_PAGE);
    }

    @Test
    void should_describe_the_position_of_a_call_as_built_from_its_row() {
        // When
        var position = SPEC.at("/components/schemas/LiveSessionCallPosition");

        // Then
        assertSoftly(softly -> {
            softly
                .assertThat(position.path("description").asText().replaceAll("\\s+", " "))
                .contains("`<startedAt>_<id>`: the `startedAt` of its row as written, an underscore, then its `id`.");
            softly.assertThat(position.path("example").asText()).isEqualTo("2026-12-10T10:02:03.417Z_f57242c2a1da3ae1");
            softly.assertThat("2026-12-10T10:02:03.417Z_f57242c2a1da3ae1").matches(position.path("pattern").asText());
        });
    }

    @ParameterizedTest
    @CsvSource({ "fromParam, before", "beforeParam, from" })
    void should_take_a_position_in_each_direction_never_both(String parameter, String other) {
        // When
        var description = SPEC.at("/components/parameters/" + parameter);

        // Then
        assertSoftly(softly -> {
            softly.assertThat(description.at("/schema/$ref").asText()).isEqualTo("#/components/schemas/LiveSessionCallPosition");
            softly.assertThat(description.path("description").asText().replaceAll("\\s+", " ")).contains("Not with `" + other + "`.");
        });
    }

    @ParameterizedTest
    @CsvSource({ "next, from", "prev, before" })
    void should_describe_each_position_of_the_pagination_as_null_when_nothing_lies_beyond(String property, String parameter) {
        // When
        var position = SPEC.at("/components/schemas/LiveSessionCallsPagination/properties/" + property);

        // Then
        assertSoftly(softly -> {
            softly.assertThat(position.path("type").asText()).as("type").isEqualTo("string");
            softly.assertThat(position.path("nullable").asBoolean()).as("nullable").isTrue();
            softly
                .assertThat(position.path("pattern").asText())
                .as("the pattern of a position")
                .isNotEmpty()
                .isEqualTo(SPEC.at("/components/schemas/LiveSessionCallPosition/pattern").asText());
            softly
                .assertThat(position.path("description").asText().replaceAll("\\s+", " "))
                .contains("to pass as `" + parameter + "`")
                .contains("Same format as `LiveSessionCallPosition`.");
        });
    }

    /** The gateway leaves the path out of a request target it cannot read, and a server span may carry no status. */
    @Test
    void should_require_every_property_of_a_call_but_its_path_and_its_status() {
        // Given
        var properties = Arrays.stream(LiveSessionCallDto.class.getRecordComponents())
            .map(LiveSessionsOpenApiSpecTest::jsonName)
            .filter(property -> !List.of("path", "status").contains(property))
            .toList();

        // When
        var required = texts(SPEC.at("/components/schemas/LiveSessionCall/required"));

        // Then
        assertThat(required).containsExactlyElementsOf(properties);
    }

    @Test
    void should_describe_when_a_call_has_no_path() {
        // When
        var path = SPEC.at("/components/schemas/LiveSessionCall/properties/path/description").asText().replaceAll("\\s+", " ");

        // Then
        assertThat(path).contains("Absent when the gateway could not read the request target.");
    }

    @ParameterizedTest
    @CsvSource({ "400, before", "403, session", "404, from" })
    void should_describe_the_refusals_of_the_call_list_in_the_operation(String status, String subject) {
        // When
        var response = SPEC.at(CALLS + "/get/responses/" + status);

        // Then
        assertSoftly(softly -> {
            softly.assertThat(response.path("description").asText()).contains(subject);
            softly.assertThat(response.at("/content/application~1json/schema/$ref").asText()).isEqualTo("#/components/schemas/Error");
        });
    }

    @Test
    void should_document_every_answer_of_the_read_of_a_call() {
        // When
        var responses = SPEC.at(ONE_CALL + "/get/responses");

        // Then
        assertThat(names(responses)).containsExactly("200", "401", "403", "404");
    }

    @Test
    void should_document_the_read_of_a_call_as_its_detail_with_the_spans_of_the_trace_explorer() {
        // When
        var operation = SPEC.at(ONE_CALL + "/get");
        var schemas = SPEC.at("/components/schemas");

        // Then
        assertSoftly(softly -> {
            softly.assertThat(operation.path("operationId").asText()).isEqualTo("getLiveSessionCall");
            softly
                .assertThat(operation.at("/responses/200/content/application~1json/schema/$ref").asText())
                .isEqualTo("#/components/schemas/LiveSessionCallDetail");
            softly.assertThat(operation.at("/responses/401/$ref").asText()).isEqualTo("#/components/responses/Unauthorized");
            softly
                .assertThat(schemas.at("/LiveSessionCallDetail/properties/spans/items/$ref").asText())
                .isEqualTo("#/components/schemas/Span");
            softly
                .assertThat(schemas.at("/LiveSessionCallDetail/properties/gateway/$ref").asText())
                .isEqualTo("#/components/schemas/Gateway");
            softly.assertThat(schemas.at("/Span/properties/events/items/$ref").asText()).isEqualTo("#/components/schemas/SpanEvent");
            softly.assertThat(schemas.at("/Span/properties/payloadLogs/items/$ref").asText()).isEqualTo("#/components/schemas/PayloadLog");
        });
    }

    @Test
    void should_document_the_parameters_of_the_read_of_a_call() {
        // When
        var operation = SPEC.at(ONE_CALL + "/get");
        var parameters = SPEC.at(ONE_CALL + "/parameters")
            .valueStream()
            .map(parameter -> SPEC.at(parameter.path("$ref").asText().substring(1)))
            .toList();

        // Then
        assertSoftly(softly -> {
            softly.assertThat(operation.has("parameters")).as("parameters of its own").isFalse();
            softly
                .assertThat(parameters)
                .extracting(parameter -> parameter.path("name").asText())
                .containsExactly("orgId", "envId", "sessionId", "callId");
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

    @ParameterizedTest
    @CsvSource({ "403, read the sessions", "404, No session", "404, `callId` is not the id of a call", "404, purged" })
    void should_describe_the_refusals_of_the_read_of_a_call_in_the_operation(String status, String subject) {
        // When
        var response = SPEC.at(ONE_CALL + "/get/responses/" + status);

        // Then
        assertSoftly(softly -> {
            softly.assertThat(response.path("description").asText().replaceAll("\\s+", " ")).contains(subject);
            softly.assertThat(response.at("/content/application~1json/schema/$ref").asText()).isEqualTo("#/components/schemas/Error");
        });
    }

    /** A server span may carry no service or operation, and no gateway field is sure to be on its resource. */
    @Test
    void should_require_every_property_of_a_call_detail_but_the_names_of_its_root() {
        // Given
        var properties = Arrays.stream(LiveSessionCallDetailDto.class.getRecordComponents())
            .map(LiveSessionsOpenApiSpecTest::jsonName)
            .filter(property -> !List.of("rootServiceName", "rootOperationName").contains(property))
            .toList();

        // When
        var schemas = SPEC.at("/components/schemas");

        // Then
        assertSoftly(softly -> {
            softly.assertThat(texts(schemas.at("/LiveSessionCallDetail/required"))).as("call").containsExactlyElementsOf(properties);
            softly.assertThat(schemas.at("/Gateway").has("required")).as("gateway").isFalse();
        });
    }

    /** The traces may hold a span without a name or without a service: the read gives it back without them. */
    @Test
    void should_require_every_property_of_a_span_but_its_parent_its_operation_and_its_service() {
        // Given
        var properties = Arrays.stream(SpanDto.class.getRecordComponents())
            .map(LiveSessionsOpenApiSpecTest::jsonName)
            .filter(property -> !List.of("parentSpanId", "operationName", "serviceName").contains(property))
            .toList();

        // When
        var required = texts(SPEC.at("/components/schemas/Span/required"));

        // Then
        assertThat(required).containsExactlyElementsOf(properties);
    }

    /** The logs may hold a record without a severity or without a body: the read gives it back without them. */
    @Test
    void should_require_every_property_of_a_payload_log_but_its_severity_and_its_body() {
        // Given
        var properties = Arrays.stream(PayloadLogDto.class.getRecordComponents())
            .map(LiveSessionsOpenApiSpecTest::jsonName)
            .filter(property -> !List.of("severity", "body").contains(property))
            .toList();

        // When
        var payloadLog = SPEC.at("/components/schemas/PayloadLog");

        // Then
        assertSoftly(softly -> {
            softly.assertThat(texts(payloadLog.path("required"))).as("required").containsExactlyElementsOf(properties);
            softly
                .assertThat(
                    Stream.of("severity", "body").map(property -> payloadLog.at("/properties/" + property + "/description").asText())
                )
                .as("absent")
                .containsOnly("Absent when the log carries none.");
        });
    }

    @Test
    void should_document_the_kinds_and_the_statuses_of_a_span_and_of_a_call() {
        // When
        var schemas = SPEC.at("/components/schemas");

        // Then
        assertSoftly(softly -> {
            softly
                .assertThat(texts(schemas.at("/SpanKind/enum")))
                .containsExactlyElementsOf(
                    Arrays.stream(SpanKind.values())
                        .map(kind -> kind.name().toLowerCase())
                        .toList()
                );
            softly
                .assertThat(texts(schemas.at("/SpanStatus/enum")))
                .containsExactlyElementsOf(
                    Arrays.stream(SpanStatus.values())
                        .map(status -> status.name().toLowerCase())
                        .toList()
                );
            softly
                .assertThat(texts(schemas.at("/LiveSessionCallDetail/properties/status/enum")))
                .as("status of the call")
                .containsExactlyElementsOf(
                    Arrays.stream(SpanStatus.values())
                        .map(status -> status.name().toLowerCase())
                        .toList()
                );
        });
    }

    @Test
    void should_guarantee_the_order_of_the_spans_finer_than_the_millisecond() {
        // When
        var spans = SPEC.at("/components/schemas/LiveSessionCallDetail/properties/spans/description").asText().replaceAll("\\s+", " ");

        // Then
        assertThat(spans).contains("sorted by their start", "finer than `startTimeEpochMs`", "The order is guaranteed.");
    }

    @Test
    void should_describe_what_the_purges_and_the_limits_of_the_searches_leave_of_a_call() {
        // When
        var description = SPEC.at(ONE_CALL + "/get/description").asText().replaceAll("\\s+", " ");
        var events = SPEC.at("/components/schemas/Span/properties/events/description").asText().replaceAll("\\s+", " ");

        // Then
        assertSoftly(softly -> {
            softly.assertThat(description).contains("once the logs are purged, the spans come without events");
            softly.assertThat(description).contains("once the traces are purged, the call answers 404");
            softly.assertThat(description).contains("at most 1000 spans", "at most 5000 records");
            softly.assertThat(description).contains("read in its time window", "its events from its start", "overlap it in time");
            softly.assertThat(events).contains("Empty once the logs are purged.");
        });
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
