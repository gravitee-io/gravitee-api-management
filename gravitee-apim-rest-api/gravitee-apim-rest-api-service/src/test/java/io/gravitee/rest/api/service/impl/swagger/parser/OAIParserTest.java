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
package io.gravitee.rest.api.service.impl.swagger.parser;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import io.gravitee.rest.api.service.exceptions.SwaggerDescriptorException;
import io.gravitee.rest.api.service.swagger.OAIDescriptor;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.parser.core.models.ParseOptions;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

@WireMockTest
class OAIParserTest {

    @TempDir
    Path tempDir;

    private Path schemaDocument;
    private String schemaUrl;

    @BeforeEach
    void setUp(WireMockRuntimeInfo wm) throws Exception {
        schemaDocument = tempDir.resolve("pet.yml");
        Files.writeString(schemaDocument, "type: object\nproperties:\n  name: {type: string}\n");
        wm
            .getWireMock()
            .register(
                get(urlEqualTo("/schemas/pet.json")).willReturn(
                    aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"type\":\"object\",\"properties\":{\"name\":{\"type\":\"string\"}}}")
                )
            );
        schemaUrl = wm.getHttpBaseUrl() + "/schemas/pet.json";
    }

    static Stream<Arguments> external_references() {
        return Stream.of("3.0.3", "3.1.0").flatMap(version ->
            Stream.of(
                "{documentUri}",
                "{documentUri}#/properties",
                "{documentPath}",
                "./pet.yml",
                "pet.yml#/properties",
                "{schemaUrl}"
            ).map(ref -> Arguments.of(version, ref))
        );
    }

    @ParameterizedTest(name = "OpenAPI {0}, $ref {1}")
    @MethodSource("external_references")
    void should_reject_external_reference_when_resolving_inline_descriptor(String version, String ref, WireMockRuntimeInfo wm) {
        String resolvedRef = ref
            .replace("{documentUri}", schemaDocument.toUri().toString())
            .replace("{documentPath}", schemaDocument.toAbsolutePath().toString())
            .replace("{schemaUrl}", schemaUrl);

        assertThatThrownBy(() -> new OAIParser().parse(openApi(version, resolvedRef), resolveFully()))
            .isInstanceOf(SwaggerDescriptorException.class)
            .hasMessageContaining("External references are not supported");
        assertThat(wm.getWireMock().find(anyRequestedFor(anyUrl()))).isEmpty();
    }

    @Test
    void should_reject_external_reference_when_resolving_swagger_2_descriptor() {
        var swagger = """
            swagger: '2.0'
            info: {title: test, version: '1'}
            paths:
              /test:
                post:
                  parameters:
                    - in: body
                      name: body
                      schema:
                        $ref: '%s'
                  responses:
                    '200': {description: ok}
            """.formatted(schemaDocument.toUri());

        assertThatThrownBy(() -> new OAIParser().parse(swagger, resolveFully())).isInstanceOf(SwaggerDescriptorException.class);
    }

    @Test
    void should_reject_external_reference_of_descriptor_fetched_from_url(WireMockRuntimeInfo wm) {
        wm
            .getWireMock()
            .register(get(urlEqualTo("/openapi.yml")).willReturn(aResponse().withStatus(200).withBody(openApi("3.1.0", schemaUrl))));

        assertThatThrownBy(() -> new OAIParser().parse(wm.getHttpBaseUrl() + "/openapi.yml", resolveFully()))
            .isInstanceOf(SwaggerDescriptorException.class)
            .hasMessageContaining("External references are not supported");
        assertThat(wm.getWireMock().find(anyRequestedFor(urlEqualTo("/schemas/pet.json")))).isEmpty();
    }

    @Test
    void should_resolve_descriptor_fetched_from_url(WireMockRuntimeInfo wm) {
        wm
            .getWireMock()
            .register(
                get(urlEqualTo("/openapi.yml")).willReturn(
                    aResponse().withStatus(200).withBody(openApi("3.0.3", "#/components/schemas/Pet"))
                )
            );

        OAIDescriptor descriptor = new OAIParser().parse(wm.getHttpBaseUrl() + "/openapi.yml", resolveFully());

        assertThat(requestBodySchema(descriptor).getProperties()).containsKey("name");
    }

    @ParameterizedTest
    @ValueSource(strings = { "3.0.3", "3.1.0" })
    void should_resolve_internal_reference(String version) {
        OAIDescriptor descriptor = new OAIParser().parse(openApi(version, "#/components/schemas/Pet"), resolveFully());

        assertThat(requestBodySchema(descriptor).getProperties()).containsKey("name");
    }

    @Test
    void should_resolve_bare_model_name_in_openapi_30() {
        OAIDescriptor descriptor = new OAIParser().parse(openApi("3.0.3", "Pet"), resolveFully());

        assertThat(requestBodySchema(descriptor).getProperties()).containsKey("name");
    }

    @Test
    void should_reject_reference_with_leading_whitespace() {
        assertThatThrownBy(() -> new OAIParser().parse(openApi("3.0.3", " #/components/schemas/Pet"), resolveFully()))
            .isInstanceOf(SwaggerDescriptorException.class)
            .hasMessageContaining("External references are not supported");
    }

    @Test
    void should_report_http_status_when_descriptor_url_cannot_be_fetched(WireMockRuntimeInfo wm) {
        wm.getWireMock().register(get(urlEqualTo("/missing.yml")).willReturn(aResponse().withStatus(404)));

        assertThatThrownBy(() -> new OAIParser().parse(wm.getHttpBaseUrl() + "/missing.yml", resolveFully()))
            .isInstanceOf(SwaggerDescriptorException.class)
            .hasMessage("Unable to fetch the descriptor (HTTP 404)");
    }

    @Test
    void should_reject_bare_name_in_openapi_31() {
        assertThatThrownBy(() -> new OAIParser().parse(openApi("3.1.0", "Pet"), resolveFully()))
            .isInstanceOf(SwaggerDescriptorException.class)
            .hasMessageContaining("External references are not supported");
    }

    @Test
    void should_reject_non_http_location_when_resolving() {
        Path descriptor = tempDir.resolve("openapi.yml");
        assertThatThrownBy(() -> {
            Files.writeString(descriptor, openApi("3.0.3", "#/components/schemas/Pet"));
            new OAIParser().parse(descriptor.toUri().toString(), resolveFully());
        }).isInstanceOf(SwaggerDescriptorException.class);
        assertThatThrownBy(() -> new OAIParser().parse(descriptor.toAbsolutePath().toString(), resolveFully())).isInstanceOf(
            SwaggerDescriptorException.class
        );
    }

    @Test
    void should_keep_external_reference_unresolved_when_not_resolving(WireMockRuntimeInfo wm) {
        OAIDescriptor descriptor = new OAIParser().parse(openApi("3.1.0", schemaUrl), new ParseOptions());

        assertThat(requestBodySchema(descriptor).get$ref()).isEqualTo(schemaUrl);
        assertThat(wm.getWireMock().find(anyRequestedFor(anyUrl()))).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("parse_options")
    void should_reject_swagger_12_resource_listing(ParseOptions options) {
        String listing = """
            {"swaggerVersion": "1.2", "apiVersion": "1", "info": {"title": "test"}, "apis": [{"path": "/pet"}]}
            """;

        assertThatThrownBy(() -> new OAIParser().parse(listing, options))
            .isInstanceOf(SwaggerDescriptorException.class)
            .hasMessageContaining("Swagger 1.x resource listings are not supported");
    }

    static Stream<ParseOptions> parse_options() {
        return Stream.of(null, new ParseOptions(), resolveFully());
    }

    @Test
    void should_not_follow_redirect_when_fetching_descriptor(WireMockRuntimeInfo wm) {
        wm
            .getWireMock()
            .register(
                get(urlEqualTo("/moved")).willReturn(
                    aResponse().withStatus(302).withHeader("Location", wm.getHttpBaseUrl() + "/openapi.yml")
                )
            );
        wm
            .getWireMock()
            .register(get(urlEqualTo("/openapi.yml")).willReturn(aResponse().withStatus(200).withBody(openApi("3.0.3", "Pet"))));

        assertThatThrownBy(() -> new OAIParser().parse(wm.getHttpBaseUrl() + "/moved", resolveFully())).isInstanceOf(
            SwaggerDescriptorException.class
        );
        assertThat(wm.getWireMock().find(anyRequestedFor(urlEqualTo("/openapi.yml")))).isEmpty();
    }

    private static ParseOptions resolveFully() {
        var options = new ParseOptions();
        options.setResolveFully(true);
        return options;
    }

    private static Schema<?> requestBodySchema(OAIDescriptor descriptor) {
        return descriptor
            .getSpecification()
            .getPaths()
            .get("/test")
            .getPost()
            .getRequestBody()
            .getContent()
            .get("application/json")
            .getSchema();
    }

    private static String openApi(String version, String ref) {
        return """
        openapi: %s
        info: {title: test, version: '1'}
        paths:
          /test:
            post:
              requestBody:
                content:
                  application/json:
                    schema:
                      $ref: '%s'
              responses:
                '200': {description: ok}
        components:
          schemas:
            Pet:
              type: object
              properties:
                name: {type: string}
        """.formatted(version, ref);
    }
}
