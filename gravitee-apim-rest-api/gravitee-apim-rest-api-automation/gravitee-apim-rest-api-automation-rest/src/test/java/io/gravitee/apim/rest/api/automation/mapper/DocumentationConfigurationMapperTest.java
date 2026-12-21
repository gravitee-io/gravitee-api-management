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
package io.gravitee.apim.rest.api.automation.mapper;

import static fixtures.core.model.SwaggerUiConfigurationFixtures.aSwaggerUiConfigurationBuilder;
import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.apim.core.portal_page.model.OpenApiConfiguration;
import io.gravitee.apim.core.portal_page.model.RedocConfiguration;
import io.gravitee.apim.core.portal_page.model.SwaggerUiConfiguration;
import io.gravitee.apim.rest.api.automation.model.DocumentationConfiguration;
import io.gravitee.apim.rest.api.automation.model.DocumentationSwaggerConfiguration;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class DocumentationConfigurationMapperTest {

    @Test
    void should_map_nothing_when_no_configuration_is_declared() {
        assertThat(DocumentationConfigurationMapper.toDomainConfiguration(null)).isNull();
        assertThat(DocumentationConfigurationMapper.toWireConfiguration(null)).isNull();
    }

    @Test
    void should_keep_a_swagger_block_declared_with_the_redoc_viewer_for_the_domain_to_refuse() {
        var declared = new DocumentationConfiguration();
        declared.setViewer(DocumentationConfiguration.ViewerEnum.REDOC);
        declared.setSwagger(new DocumentationSwaggerConfiguration());

        var domain = DocumentationConfigurationMapper.toDomainConfiguration(declared);

        assertThat(domain.viewer()).isEqualTo(OpenApiConfiguration.Viewer.REDOC);
        assertThat(domain.declaresSwaggerSettings()).isTrue();
    }

    @Test
    void should_keep_a_missing_viewer_for_the_domain_to_refuse() {
        var domain = DocumentationConfigurationMapper.toDomainConfiguration(new DocumentationConfiguration());

        assertThat(domain.viewer()).isNull();
    }

    @Test
    void should_tell_a_declaration_without_a_swagger_block_from_one_with_default_settings() {
        var withoutBlock = new DocumentationConfiguration();
        withoutBlock.setViewer(DocumentationConfiguration.ViewerEnum.SWAGGER);
        var withDefaults = new DocumentationConfiguration();
        withDefaults.setViewer(DocumentationConfiguration.ViewerEnum.SWAGGER);
        withDefaults.setSwagger(new DocumentationSwaggerConfiguration());

        assertThat(DocumentationConfigurationMapper.toDomainConfiguration(withoutBlock).declaresSwaggerSettings()).isFalse();
        assertThat(DocumentationConfigurationMapper.toDomainConfiguration(withDefaults).declaresSwaggerSettings()).isTrue();
    }

    @Test
    void should_store_a_redoc_declaration_as_its_only_setting() {
        var declared = new DocumentationConfiguration();
        declared.setViewer(DocumentationConfiguration.ViewerEnum.REDOC);
        declared.setTryItURL("https://api.example.com");

        assertThat(DocumentationConfigurationMapper.toDomainConfiguration(declared).stored()).isEqualTo(
            new RedocConfiguration("https://api.example.com")
        );
    }

    @Test
    void should_store_every_swagger_setting_at_its_default_when_the_block_is_left_out() {
        var declared = new DocumentationConfiguration();
        declared.setViewer(DocumentationConfiguration.ViewerEnum.SWAGGER);

        assertThat(DocumentationConfigurationMapper.toDomainConfiguration(declared).stored()).isEqualTo(
            aSwaggerUiConfigurationBuilder().build()
        );
    }

    @Test
    void should_answer_a_read_with_every_swagger_setting_that_was_declared() {
        var declared = new DocumentationConfiguration();
        declared.setViewer(DocumentationConfiguration.ViewerEnum.SWAGGER);
        declared.setTryItURL("https://api.example.com");
        var swagger = new DocumentationSwaggerConfiguration();
        swagger.setTryIt(true);
        swagger.setTryItAnonymous(false);
        swagger.setUsePkce(true);
        swagger.setEntrypointsAsServers(false);
        swagger.setContextPathAsServerPath(true);
        swagger.setShowURL(false);
        swagger.setDisplayOperationId(true);
        swagger.setDocExpansion(DocumentationSwaggerConfiguration.DocExpansionEnum.FULL);
        swagger.setEnableFiltering(false);
        swagger.setMaxDisplayedTags(5);
        swagger.setShowExtensions(true);
        swagger.setShowCommonExtensions(false);
        swagger.setDisableSyntaxHighlight(true);
        declared.setSwagger(swagger);

        var readBack = DocumentationConfigurationMapper.toWireConfiguration(
            DocumentationConfigurationMapper.toDomainConfiguration(declared).stored()
        );

        assertThat(readBack).usingRecursiveComparison().isEqualTo(declared);
    }

    @Test
    void should_answer_a_read_of_a_redoc_page_without_a_swagger_block() {
        var readBack = DocumentationConfigurationMapper.toWireConfiguration(new RedocConfiguration("https://api.example.com"));

        assertThat(readBack.getViewer()).isEqualTo(DocumentationConfiguration.ViewerEnum.REDOC);
        assertThat(readBack.getTryItURL()).isEqualTo("https://api.example.com");
        assertThat(readBack.getSwagger()).isNull();
    }

    @Test
    void should_read_back_a_page_that_serves_the_entrypoints_as_servers() {
        var stored = new SwaggerUiConfiguration(false, "none", false, -1, false, false, false, false, false, false, "", false, true, false);

        var readBack = DocumentationConfigurationMapper.toWireConfiguration(stored);

        assertThat(readBack.getSwagger().getEntrypointsAsServers()).isTrue();
    }

    @Test
    void should_take_an_explicit_null_as_the_setting_being_absent() {
        var declared = new DocumentationConfiguration();
        declared.setViewer(DocumentationConfiguration.ViewerEnum.SWAGGER);
        declared.setTryItURL(null);
        var swagger = new DocumentationSwaggerConfiguration();
        swagger.setTryIt(null);
        swagger.setMaxDisplayedTags(null);
        swagger.setDocExpansion(null);
        declared.setSwagger(swagger);

        var domain = DocumentationConfigurationMapper.toDomainConfiguration(declared);

        assertThat(domain.tryItUrl()).isEmpty();
        assertThat(domain.swagger().tryIt()).isFalse();
        assertThat(domain.swagger().maxDisplayedTags()).isEqualTo(-1);
        assertThat(domain.swagger().docExpansion()).isEqualTo("none");
    }
}
