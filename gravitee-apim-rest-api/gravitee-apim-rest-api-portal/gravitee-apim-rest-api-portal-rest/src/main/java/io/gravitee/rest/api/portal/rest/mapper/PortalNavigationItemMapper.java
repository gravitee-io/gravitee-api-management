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
package io.gravitee.rest.api.portal.rest.mapper;

import io.gravitee.apim.core.portal.model.PortalArea;
import io.gravitee.apim.core.portal_category.model.PortalCategoryId;
import io.gravitee.apim.core.portal_page.model.AsyncApiPageContent;
import io.gravitee.apim.core.portal_page.model.GraviteeConfiguration;
import io.gravitee.apim.core.portal_page.model.GraviteeMarkdownPageContent;
import io.gravitee.apim.core.portal_page.model.OpenApiConfiguration;
import io.gravitee.apim.core.portal_page.model.OpenApiPageContent;
import io.gravitee.apim.core.portal_page.model.PortalNavigationApi;
import io.gravitee.apim.core.portal_page.model.PortalNavigationApiProduct;
import io.gravitee.apim.core.portal_page.model.PortalNavigationFolder;
import io.gravitee.apim.core.portal_page.model.PortalNavigationItem;
import io.gravitee.apim.core.portal_page.model.PortalNavigationItemId;
import io.gravitee.apim.core.portal_page.model.PortalNavigationLink;
import io.gravitee.apim.core.portal_page.model.PortalNavigationPage;
import io.gravitee.apim.core.portal_page.model.PortalPageContent;
import io.gravitee.apim.core.portal_page.model.PortalPageContentId;
import io.gravitee.apim.core.portal_page.model.RapiDocConfiguration;
import io.gravitee.apim.core.portal_page.model.RedocConfiguration;
import io.gravitee.apim.core.portal_page.model.RenderedPageContent;
import io.gravitee.apim.core.portal_page.model.ScalarConfiguration;
import io.gravitee.apim.core.portal_page.model.StoplightConfiguration;
import io.gravitee.apim.core.portal_page.model.SwaggerUiConfiguration;
import io.gravitee.rest.api.portal.rest.model.PageConfiguration;
import jakarta.annotation.Nonnull;
import jakarta.annotation.Nullable;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.factory.Mappers;

@Mapper
public interface PortalNavigationItemMapper {
    PortalNavigationItemMapper INSTANCE = Mappers.getMapper(PortalNavigationItemMapper.class);

    PortalArea map(io.gravitee.rest.api.portal.rest.model.PortalArea area);

    default List<io.gravitee.rest.api.portal.rest.model.PortalNavigationItem> map(@Nonnull List<PortalNavigationItem> items) {
        return items.stream().map(this::getBasePortalNavigationItem).toList();
    }

    default io.gravitee.rest.api.portal.rest.model.PortalNavigationItem getBasePortalNavigationItem(PortalNavigationItem item) {
        var baseItem = switch (item) {
            case PortalNavigationFolder folder -> map(folder);
            case PortalNavigationLink link -> map(link);
            case PortalNavigationPage page -> map(page);
            case PortalNavigationApi api -> map(api);
            case PortalNavigationApiProduct apiProduct -> map(apiProduct);
        };
        var wrappedItem = new io.gravitee.rest.api.portal.rest.model.PortalNavigationItem();
        wrappedItem.setActualInstance(baseItem);
        return wrappedItem;
    }

    io.gravitee.rest.api.portal.rest.model.PortalNavigationFolder map(PortalNavigationFolder folder);
    io.gravitee.rest.api.portal.rest.model.PortalNavigationLink map(PortalNavigationLink link);
    io.gravitee.rest.api.portal.rest.model.PortalNavigationPage map(PortalNavigationPage page);
    io.gravitee.rest.api.portal.rest.model.PortalNavigationApi map(PortalNavigationApi api);
    io.gravitee.rest.api.portal.rest.model.PortalNavigationApiProduct map(PortalNavigationApiProduct apiProduct);

    @Mapping(source = "value", target = "content")
    default String extractContent(PortalPageContent<?> content) {
        return switch (content) {
            case GraviteeMarkdownPageContent gmd -> gmd.getContent().value();
            case OpenApiPageContent oapi -> oapi.getContent().value();
            case AsyncApiPageContent aapi -> aapi.getContent().value();
        };
    }

    @Mapping(target = "content", expression = "java(content.value())")
    @Mapping(target = "_configuration", ignore = true)
    @Mapping(source = "type", target = "type")
    io.gravitee.rest.api.portal.rest.model.PortalPageContent map(RenderedPageContent content);

    default PageConfiguration map(OpenApiConfiguration configuration) {
        if (configuration == null) {
            return null;
        }

        return switch (configuration) {
            case SwaggerUiConfiguration cfg -> map(cfg);
            case RedocConfiguration cfg -> mapRedocConfiguration(cfg);
            case ScalarConfiguration cfg -> mapScalarConfiguration(cfg);
            case RapiDocConfiguration cfg -> mapRapiDocConfiguration(cfg);
            case GraviteeConfiguration cfg -> mapGraviteeConfiguration(cfg);
            case StoplightConfiguration cfg -> mapStoplightConfiguration(cfg);
        };
    }

    private static PageConfiguration map(SwaggerUiConfiguration cfg) {
        var configuration = new PageConfiguration();
        configuration.setDisplayOperationId(cfg.displayOperationId());
        configuration.setDocExpansion(PageConfiguration.DocExpansionEnum.fromValue(cfg.docExpansion()));
        configuration.setEnableFiltering(cfg.enableFiltering());
        configuration.setMaxDisplayedTags(cfg.maxDisplayedTags());
        configuration.setShowCommonExtensions(cfg.showCommonExtensions());
        configuration.setShowExtensions(cfg.showExtensions());
        configuration.setShowUrl(cfg.showUrl());
        configuration.setTryIt(cfg.tryIt());
        configuration.setDisableSyntaxHighlight(cfg.disableSyntaxHighlight());
        configuration.setTryItAnonymous(cfg.tryItAnonymous());
        configuration.setTryItUrl(cfg.tryItUrl());
        configuration.setUsePkce(cfg.usePkce());
        configuration.setEntrypointsAsServers(cfg.entrypointsAsServers());
        configuration.setContextPathAsServerPath(cfg.contextPathAsServerPath());
        configuration.setShowEndpointsAsSubmenu(cfg.showEndpointsAsSubmenu());
        configuration.setGroupEndpointsByPath(cfg.groupEndpointsByPath());
        configuration.setViewer(PageConfiguration.ViewerEnum.SWAGGER);
        return configuration;
    }

    private static PageConfiguration mapRedocConfiguration(RedocConfiguration cfg) {
        var configuration = new PageConfiguration();
        configuration.setViewer(PageConfiguration.ViewerEnum.REDOC);
        configuration.setTryItUrl(cfg.tryItUrl());
        configuration.setShowEndpointsAsSubmenu(cfg.showEndpointsAsSubmenu());
        configuration.setGroupEndpointsByPath(cfg.groupEndpointsByPath());
        return configuration;
    }

    private static PageConfiguration mapScalarConfiguration(ScalarConfiguration cfg) {
        var configuration = new PageConfiguration();
        configuration.setViewer(PageConfiguration.ViewerEnum.SCALAR);
        configuration.setTryItUrl(cfg.tryItUrl());
        configuration.setShowEndpointsAsSubmenu(cfg.showEndpointsAsSubmenu());
        configuration.setGroupEndpointsByPath(cfg.groupEndpointsByPath());
        return configuration;
    }

    private static PageConfiguration mapRapiDocConfiguration(RapiDocConfiguration cfg) {
        var configuration = new PageConfiguration();
        configuration.setViewer(PageConfiguration.ViewerEnum.RAPIDOC);
        configuration.setTryItUrl(cfg.tryItUrl());
        configuration.setShowEndpointsAsSubmenu(cfg.showEndpointsAsSubmenu());
        configuration.setGroupEndpointsByPath(cfg.groupEndpointsByPath());
        return configuration;
    }

    private static PageConfiguration mapGraviteeConfiguration(GraviteeConfiguration cfg) {
        var configuration = new PageConfiguration();
        configuration.setViewer(PageConfiguration.ViewerEnum.GRAVITEE);
        configuration.setTryItUrl(cfg.tryItUrl());
        configuration.setShowEndpointsAsSubmenu(cfg.showEndpointsAsSubmenu());
        configuration.setGroupEndpointsByPath(cfg.groupEndpointsByPath());
        return configuration;
    }

    private static PageConfiguration mapStoplightConfiguration(StoplightConfiguration cfg) {
        var configuration = new PageConfiguration();
        configuration.setViewer(PageConfiguration.ViewerEnum.STOPLIGHT);
        configuration.setTryItUrl(cfg.tryItUrl());
        configuration.setShowEndpointsAsSubmenu(cfg.showEndpointsAsSubmenu());
        configuration.setGroupEndpointsByPath(cfg.groupEndpointsByPath());
        return configuration;
    }

    default String map(@Nullable PortalNavigationItemId portalNavigationItemId) {
        if (portalNavigationItemId == null) {
            return null;
        }

        return portalNavigationItemId.json();
    }

    default String map(PortalPageContentId portalPageContentId) {
        return portalPageContentId.json();
    }

    default PortalCategoryId mapCategoryId(UUID id) {
        if (id == null) {
            return null;
        }
        return new PortalCategoryId(id);
    }

    default UUID mapCategoryId(PortalCategoryId id) {
        if (id == null) {
            return null;
        }
        return id.id();
    }

    default Set<io.gravitee.apim.core.portal_page.model.PortalNavigationSearchInclude> map(
        Set<io.gravitee.rest.api.portal.rest.model.PortalNavigationSearchInclude> includes
    ) {
        if (includes == null) {
            return Set.of();
        }
        return includes
            .stream()
            .map(i ->
                switch (i) {
                    case API -> io.gravitee.apim.core.portal_page.model.PortalNavigationSearchInclude.API;
                    case API_PRODUCT -> io.gravitee.apim.core.portal_page.model.PortalNavigationSearchInclude.API_PRODUCT;
                }
            )
            .collect(Collectors.toSet());
    }
}
