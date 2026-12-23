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

import io.gravitee.apim.core.portal_page.model.DeclaredOpenApiConfiguration;
import io.gravitee.apim.core.portal_page.model.OpenApiConfiguration;
import io.gravitee.apim.core.portal_page.model.RedocConfiguration;
import io.gravitee.apim.core.portal_page.model.SwaggerUiConfiguration;
import io.gravitee.apim.rest.api.automation.model.DocumentationConfiguration;
import io.gravitee.apim.rest.api.automation.model.DocumentationOpenApiConfiguration;
import io.gravitee.apim.rest.api.automation.model.DocumentationSwaggerConfiguration;
import java.util.Objects;

/**
 * Translates the declared viewer configuration to its domain form and the stored one back to the wire.
 *
 * <p>The inbound direction keeps the declaration as it was written, a swagger block under a REDOC viewer
 * included, so the documentation domain services decide what is acceptable and a dry run reports it the
 * way the write refuses it.
 *
 * @author GraviteeSource Team
 */
public final class DocumentationConfigurationMapper {

    private DocumentationConfigurationMapper() {}

    public static DeclaredOpenApiConfiguration toDomainConfiguration(DocumentationConfiguration wire) {
        var declared = wire == null ? null : wire.getOpenapi();
        if (declared == null) {
            return null;
        }
        var tryItUrl = Objects.requireNonNullElse(declared.getTryItURL(), "");
        return new DeclaredOpenApiConfiguration(toDomainViewer(declared.getViewer()), tryItUrl, toDomainSwagger(declared.getSwagger()));
    }

    public static DocumentationConfiguration toWireConfiguration(OpenApiConfiguration domain) {
        if (domain == null) {
            return null;
        }
        var wire = new DocumentationConfiguration();
        wire.setOpenapi(
            switch (domain) {
                case RedocConfiguration redoc -> toWireOpenApi(DocumentationOpenApiConfiguration.ViewerEnum.REDOC, redoc.tryItUrl(), null);
                case SwaggerUiConfiguration swagger -> toWireOpenApi(
                    DocumentationOpenApiConfiguration.ViewerEnum.SWAGGER,
                    swagger.tryItUrl(),
                    toWireSwagger(swagger)
                );
            }
        );
        return wire;
    }

    private static DocumentationOpenApiConfiguration toWireOpenApi(
        DocumentationOpenApiConfiguration.ViewerEnum viewer,
        String tryItUrl,
        DocumentationSwaggerConfiguration swagger
    ) {
        var openapi = new DocumentationOpenApiConfiguration();
        openapi.setViewer(viewer);
        openapi.setTryItURL(tryItUrl);
        openapi.setSwagger(swagger);
        return openapi;
    }

    private static OpenApiConfiguration.Viewer toDomainViewer(DocumentationOpenApiConfiguration.ViewerEnum declared) {
        return declared == null ? null : OpenApiConfiguration.Viewer.valueOf(declared.getValue());
    }

    private static DeclaredOpenApiConfiguration.SwaggerSettings toDomainSwagger(DocumentationSwaggerConfiguration declared) {
        if (declared == null) {
            return null;
        }
        return new DeclaredOpenApiConfiguration.SwaggerSettings(
            flag(declared.getDisplayOperationId()),
            docExpansion(declared.getDocExpansion()),
            flag(declared.getEnableFiltering()),
            Objects.requireNonNullElse(declared.getMaxDisplayedTags(), -1),
            flag(declared.getShowCommonExtensions()),
            flag(declared.getShowExtensions()),
            flag(declared.getShowURL()),
            flag(declared.getTryIt()),
            flag(declared.getDisableSyntaxHighlight()),
            flag(declared.getTryItAnonymous()),
            flag(declared.getUsePkce()),
            flag(declared.getEntrypointsAsServers()),
            flag(declared.getContextPathAsServerPath())
        );
    }

    private static DocumentationSwaggerConfiguration toWireSwagger(SwaggerUiConfiguration swagger) {
        var wire = new DocumentationSwaggerConfiguration();
        wire.setTryIt(swagger.tryIt());
        wire.setTryItAnonymous(swagger.tryItAnonymous());
        wire.setUsePkce(swagger.usePkce());
        wire.setEntrypointsAsServers(swagger.entrypointsAsServers());
        wire.setContextPathAsServerPath(swagger.contextPathAsServerPath());
        wire.setShowURL(swagger.showUrl());
        wire.setDisplayOperationId(swagger.displayOperationId());
        wire.setDocExpansion(DocumentationSwaggerConfiguration.DocExpansionEnum.fromValue(swagger.docExpansion()));
        wire.setEnableFiltering(swagger.enableFiltering());
        wire.setMaxDisplayedTags(swagger.maxDisplayedTags());
        wire.setShowExtensions(swagger.showExtensions());
        wire.setShowCommonExtensions(swagger.showCommonExtensions());
        wire.setDisableSyntaxHighlight(swagger.disableSyntaxHighlight());
        return wire;
    }

    private static boolean flag(Boolean declared) {
        return Objects.requireNonNullElse(declared, false);
    }

    private static String docExpansion(DocumentationSwaggerConfiguration.DocExpansionEnum declared) {
        return declared == null ? DocumentationSwaggerConfiguration.DocExpansionEnum.NONE.getValue() : declared.getValue();
    }
}
