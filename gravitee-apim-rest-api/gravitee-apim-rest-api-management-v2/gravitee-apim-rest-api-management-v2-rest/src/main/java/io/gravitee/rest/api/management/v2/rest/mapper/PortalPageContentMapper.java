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
package io.gravitee.rest.api.management.v2.rest.mapper;

import io.gravitee.apim.core.portal_page.model.AsyncApiPageContent;
import io.gravitee.apim.core.portal_page.model.GraviteeConfiguration;
import io.gravitee.apim.core.portal_page.model.GraviteeMarkdownPageContent;
import io.gravitee.apim.core.portal_page.model.OpenApiConfiguration;
import io.gravitee.apim.core.portal_page.model.OpenApiPageContent;
import io.gravitee.apim.core.portal_page.model.PortalPageContent;
import io.gravitee.apim.core.portal_page.model.RapiDocConfiguration;
import io.gravitee.apim.core.portal_page.model.RedocConfiguration;
import io.gravitee.apim.core.portal_page.model.ScalarConfiguration;
import io.gravitee.apim.core.portal_page.model.StoplightConfiguration;
import io.gravitee.apim.core.portal_page.model.SwaggerUiConfiguration;
import io.gravitee.apim.core.portal_page.model.UpdatePortalPageContent;
import io.gravitee.rest.api.management.v2.rest.model.BasePortalPageOpenApiConfiguration;
import io.gravitee.rest.api.management.v2.rest.model.PortalPageGraviteeConfiguration;
import io.gravitee.rest.api.management.v2.rest.model.PortalPageOpenApiConfiguration;
import io.gravitee.rest.api.management.v2.rest.model.PortalPageRapiDocConfiguration;
import io.gravitee.rest.api.management.v2.rest.model.PortalPageRedocConfiguration;
import io.gravitee.rest.api.management.v2.rest.model.PortalPageScalarConfiguration;
import io.gravitee.rest.api.management.v2.rest.model.PortalPageStoplightConfiguration;
import io.gravitee.rest.api.management.v2.rest.model.PortalPageSwaggerConfiguration;
import jakarta.validation.constraints.NotNull;
import java.util.Objects;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.factory.Mappers;

@Mapper
public interface PortalPageContentMapper {
    PortalPageContentMapper INSTANCE = Mappers.getMapper(PortalPageContentMapper.class);

    default io.gravitee.rest.api.management.v2.rest.model.PortalPageContent map(PortalPageContent<?> portalPageContent) {
        return switch (portalPageContent) {
            case GraviteeMarkdownPageContent markdownContent -> map(markdownContent);
            case OpenApiPageContent openApiContent -> map(openApiContent);
            case AsyncApiPageContent asyncApiContent -> map(asyncApiContent);
        };
    }

    default String map(io.gravitee.apim.core.portal_page.model.PortalPageContentId id) {
        return id.json();
    }

    @Mapping(target = "type", constant = "GRAVITEE_MARKDOWN")
    @Mapping(target = "content", expression = "java(markdownContent.getContent().value())")
    @Mapping(target = "configuration", ignore = true)
    io.gravitee.rest.api.management.v2.rest.model.PortalPageContent map(GraviteeMarkdownPageContent markdownContent);

    @Mapping(target = "type", constant = "OPENAPI")
    @Mapping(target = "content", expression = "java(openApiContent.getContent().value())")
    @Mapping(target = "configuration", expression = "java(configurationToDto(openApiContent.getViewerSettings()))")
    io.gravitee.rest.api.management.v2.rest.model.PortalPageContent map(OpenApiPageContent openApiContent);

    @Mapping(target = "type", constant = "ASYNCAPI")
    @Mapping(target = "content", expression = "java(asyncApiContent.getContent().value())")
    @Mapping(target = "configuration", ignore = true)
    io.gravitee.rest.api.management.v2.rest.model.PortalPageContent map(AsyncApiPageContent asyncApiContent);

    @Mapping(target = "configuration", expression = "java(mapToConfiguration(portalPageContent.getConfiguration()))")
    UpdatePortalPageContent map(io.gravitee.rest.api.management.v2.rest.model.UpdatePortalPageContent portalPageContent);

    default PortalPageOpenApiConfiguration configurationToDto(OpenApiConfiguration configuration) {
        if (configuration == null) {
            return null;
        }
        return switch (configuration) {
            case SwaggerUiConfiguration cfg -> new PortalPageOpenApiConfiguration(mapToDto(cfg));
            case RedocConfiguration cfg -> new PortalPageOpenApiConfiguration(mapRedocToDto(cfg));
            case ScalarConfiguration cfg -> new PortalPageOpenApiConfiguration(mapScalarToDto(cfg));
            case RapiDocConfiguration cfg -> new PortalPageOpenApiConfiguration(mapRapiDocToDto(cfg));
            case GraviteeConfiguration cfg -> new PortalPageOpenApiConfiguration(mapGraviteeToDto(cfg));
            case StoplightConfiguration cfg -> new PortalPageOpenApiConfiguration(mapStoplightToDto(cfg));
        };
    }

    default OpenApiConfiguration mapToConfiguration(PortalPageOpenApiConfiguration configuration) {
        if (configuration == null || configuration.getActualInstance() == null) {
            return null;
        }
        return switch (configuration.getActualInstance()) {
            case PortalPageRedocConfiguration redoc -> new RedocConfiguration(
                Objects.requireNonNullElse(redoc.getTryItURL(), ""),
                Objects.requireNonNullElse(redoc.getShowEndpointsAsSubmenu(), false),
                Objects.requireNonNullElse(redoc.getGroupEndpointsByPath(), true)
            );
            case PortalPageScalarConfiguration scalar -> new ScalarConfiguration(
                Objects.requireNonNullElse(scalar.getTryItURL(), ""),
                Objects.requireNonNullElse(scalar.getShowEndpointsAsSubmenu(), false),
                Objects.requireNonNullElse(scalar.getGroupEndpointsByPath(), true)
            );
            case PortalPageRapiDocConfiguration rapidoc -> new RapiDocConfiguration(
                Objects.requireNonNullElse(rapidoc.getTryItURL(), ""),
                Objects.requireNonNullElse(rapidoc.getShowEndpointsAsSubmenu(), false),
                Objects.requireNonNullElse(rapidoc.getGroupEndpointsByPath(), true)
            );
            case PortalPageGraviteeConfiguration gravitee -> new GraviteeConfiguration(
                Objects.requireNonNullElse(gravitee.getTryItURL(), ""),
                Objects.requireNonNullElse(gravitee.getShowEndpointsAsSubmenu(), false),
                Objects.requireNonNullElse(gravitee.getGroupEndpointsByPath(), true)
            );
            case PortalPageStoplightConfiguration stoplight -> new StoplightConfiguration(
                Objects.requireNonNullElse(stoplight.getTryItURL(), ""),
                Objects.requireNonNullElse(stoplight.getShowEndpointsAsSubmenu(), false),
                Objects.requireNonNullElse(stoplight.getGroupEndpointsByPath(), true)
            );
            case PortalPageSwaggerConfiguration swagger -> new SwaggerUiConfiguration(
                Objects.requireNonNullElse(swagger.getDisplayOperationId(), false),
                mapDocExpansion(swagger.getDocExpansion()),
                Objects.requireNonNullElse(swagger.getEnableFiltering(), false),
                Objects.requireNonNullElse(swagger.getMaxDisplayedTags(), -1),
                Objects.requireNonNullElse(swagger.getShowCommonExtensions(), false),
                Objects.requireNonNullElse(swagger.getShowExtensions(), false),
                Objects.requireNonNullElse(swagger.getShowURL(), false),
                Objects.requireNonNullElse(swagger.getTryIt(), false),
                Objects.requireNonNullElse(swagger.getDisableSyntaxHighlight(), false),
                Objects.requireNonNullElse(swagger.getTryItAnonymous(), false),
                Objects.requireNonNullElse(swagger.getTryItURL(), ""),
                Objects.requireNonNullElse(swagger.getUsePkce(), false),
                Objects.requireNonNullElse(swagger.getEntrypointsAsServers(), false),
                Objects.requireNonNullElse(swagger.getContextPathAsServerPath(), false),
                Objects.requireNonNullElse(swagger.getShowEndpointsAsSubmenu(), false),
                Objects.requireNonNullElse(swagger.getGroupEndpointsByPath(), true)
            );
            default -> throw new IllegalStateException("Cannot map configuration to OpenApi configuration");
        };
    }

    private static PortalPageSwaggerConfiguration.DocExpansionEnum mapDocExpansion(@NotNull String value) {
        return PortalPageSwaggerConfiguration.DocExpansionEnum.fromValue(value);
    }

    private static String mapDocExpansion(@NotNull PortalPageSwaggerConfiguration.DocExpansionEnum value) {
        return value.getValue();
    }

    private static PortalPageSwaggerConfiguration mapToDto(SwaggerUiConfiguration cfg) {
        var configuration = new PortalPageSwaggerConfiguration()
            .displayOperationId(cfg.displayOperationId())
            .docExpansion(mapDocExpansion(cfg.docExpansion()))
            .enableFiltering(cfg.enableFiltering())
            .maxDisplayedTags(cfg.maxDisplayedTags())
            .showCommonExtensions(cfg.showCommonExtensions())
            .showExtensions(cfg.showExtensions())
            .showURL(cfg.showUrl())
            .tryIt(cfg.tryIt())
            .disableSyntaxHighlight(cfg.disableSyntaxHighlight())
            .tryItAnonymous(cfg.tryItAnonymous())
            .tryItURL(cfg.tryItUrl())
            .usePkce(cfg.usePkce())
            .entrypointsAsServers(cfg.entrypointsAsServers())
            .contextPathAsServerPath(cfg.contextPathAsServerPath());
        configuration.setViewer(BasePortalPageOpenApiConfiguration.ViewerEnum.SWAGGER);
        configuration.setShowEndpointsAsSubmenu(cfg.showEndpointsAsSubmenu());
        configuration.setGroupEndpointsByPath(cfg.groupEndpointsByPath());
        return configuration;
    }

    private static PortalPageRedocConfiguration mapRedocToDto(RedocConfiguration cfg) {
        var configuration = new PortalPageRedocConfiguration();
        configuration.setViewer(BasePortalPageOpenApiConfiguration.ViewerEnum.REDOC);
        configuration.setTryItURL(cfg.tryItUrl());
        configuration.setShowEndpointsAsSubmenu(cfg.showEndpointsAsSubmenu());
        configuration.setGroupEndpointsByPath(cfg.groupEndpointsByPath());
        return configuration;
    }

    private static PortalPageScalarConfiguration mapScalarToDto(ScalarConfiguration cfg) {
        var configuration = new PortalPageScalarConfiguration();
        configuration.setViewer(BasePortalPageOpenApiConfiguration.ViewerEnum.SCALAR);
        configuration.setTryItURL(cfg.tryItUrl());
        configuration.setShowEndpointsAsSubmenu(cfg.showEndpointsAsSubmenu());
        configuration.setGroupEndpointsByPath(cfg.groupEndpointsByPath());
        return configuration;
    }

    private static PortalPageRapiDocConfiguration mapRapiDocToDto(RapiDocConfiguration cfg) {
        var configuration = new PortalPageRapiDocConfiguration();
        configuration.setViewer(BasePortalPageOpenApiConfiguration.ViewerEnum.RAPIDOC);
        configuration.setTryItURL(cfg.tryItUrl());
        configuration.setShowEndpointsAsSubmenu(cfg.showEndpointsAsSubmenu());
        configuration.setGroupEndpointsByPath(cfg.groupEndpointsByPath());
        return configuration;
    }

    private static PortalPageGraviteeConfiguration mapGraviteeToDto(GraviteeConfiguration cfg) {
        var configuration = new PortalPageGraviteeConfiguration();
        configuration.setViewer(BasePortalPageOpenApiConfiguration.ViewerEnum.GRAVITEE);
        configuration.setTryItURL(cfg.tryItUrl());
        configuration.setShowEndpointsAsSubmenu(cfg.showEndpointsAsSubmenu());
        configuration.setGroupEndpointsByPath(cfg.groupEndpointsByPath());
        return configuration;
    }

    private static PortalPageStoplightConfiguration mapStoplightToDto(StoplightConfiguration cfg) {
        var configuration = new PortalPageStoplightConfiguration();
        configuration.setViewer(BasePortalPageOpenApiConfiguration.ViewerEnum.STOPLIGHT);
        configuration.setTryItURL(cfg.tryItUrl());
        configuration.setShowEndpointsAsSubmenu(cfg.showEndpointsAsSubmenu());
        configuration.setGroupEndpointsByPath(cfg.groupEndpointsByPath());
        return configuration;
    }
}
