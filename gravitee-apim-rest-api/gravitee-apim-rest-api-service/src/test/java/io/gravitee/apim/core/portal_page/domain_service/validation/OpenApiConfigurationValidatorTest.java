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
package io.gravitee.apim.core.portal_page.domain_service.validation;

import static fixtures.core.model.SwaggerUiConfigurationFixtures.aSwaggerSettingsBuilder;
import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.apim.core.portal_page.model.DeclaredOpenApiConfiguration;
import io.gravitee.apim.core.portal_page.model.OpenApiConfiguration;
import io.gravitee.apim.core.portal_page.model.PortalPageContentType;
import io.gravitee.apim.core.validation.Validator;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class OpenApiConfigurationValidatorTest {

    @Test
    void should_accept_a_page_that_declares_nothing() {
        assertThat(OpenApiConfigurationValidator.validate(null, PortalPageContentType.OPENAPI)).isEmpty();
    }

    @Test
    void should_refuse_a_configuration_without_a_viewer() {
        var declared = new DeclaredOpenApiConfiguration(null, "", null);

        assertThat(messages(declared, PortalPageContentType.OPENAPI)).containsExactly("configuration.openapi.viewer must not be null");
    }

    @Test
    void should_report_the_missing_viewer_alone_so_the_later_rules_do_not_read_it() {
        var declared = new DeclaredOpenApiConfiguration(null, "not a url", aSwaggerSettingsBuilder().entrypointsAsServers(true).build());

        assertThat(messages(declared, PortalPageContentType.OPENAPI)).hasSize(1);
    }

    @Test
    void should_refuse_a_configuration_on_a_page_that_is_not_openapi() {
        var declared = new DeclaredOpenApiConfiguration(OpenApiConfiguration.Viewer.REDOC, "", null);

        assertThat(messages(declared, PortalPageContentType.GRAVITEE_MARKDOWN)).containsExactly(
            "configuration.openapi is only supported on an OPENAPI page (was: GRAVITEE_MARKDOWN)"
        );
    }

    @Test
    void should_refuse_a_swagger_block_under_the_redoc_viewer() {
        var declared = new DeclaredOpenApiConfiguration(OpenApiConfiguration.Viewer.REDOC, "", aSwaggerSettingsBuilder().build());

        assertThat(messages(declared, PortalPageContentType.OPENAPI)).containsExactly(
            "configuration.openapi.swagger is not accepted with configuration.openapi.viewer REDOC: remove it to use the REDOC viewer"
        );
    }

    @Test
    void should_refuse_a_try_it_url_that_is_not_an_http_url() {
        var declared = new DeclaredOpenApiConfiguration(OpenApiConfiguration.Viewer.SWAGGER, "/my-api", null);

        assertThat(messages(declared, PortalPageContentType.OPENAPI)).containsExactly(
            "configuration.openapi.tryItURL must be empty, or an http or https URL with a host (was: /my-api)"
        );
    }

    @Test
    void should_refuse_a_try_it_url_declared_with_entrypoints_as_servers() {
        var declared = new DeclaredOpenApiConfiguration(
            OpenApiConfiguration.Viewer.SWAGGER,
            "https://api.example.com",
            aSwaggerSettingsBuilder().entrypointsAsServers(true).build()
        );

        assertThat(messages(declared, PortalPageContentType.OPENAPI)).containsExactly(
            "configuration.openapi.tryItURL must be empty when configuration.openapi.swagger.entrypointsAsServers is true"
        );
    }

    @Test
    void should_accept_entrypoints_as_servers_without_a_try_it_url() {
        var declared = new DeclaredOpenApiConfiguration(
            OpenApiConfiguration.Viewer.SWAGGER,
            "",
            aSwaggerSettingsBuilder().entrypointsAsServers(true).build()
        );

        assertThat(messages(declared, PortalPageContentType.OPENAPI)).isEmpty();
    }

    private static java.util.List<String> messages(DeclaredOpenApiConfiguration declared, PortalPageContentType type) {
        return OpenApiConfigurationValidator.validate(declared, type).stream().map(Validator.Error::getMessage).toList();
    }
}
