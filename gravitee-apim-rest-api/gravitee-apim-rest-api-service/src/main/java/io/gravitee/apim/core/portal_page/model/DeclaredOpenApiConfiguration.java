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
package io.gravitee.apim.core.portal_page.model;

import java.util.Optional;

/**
 * A viewer configuration as an operator declared it, before it is reduced to the one a page stores.
 *
 * <p>{@link OpenApiConfiguration} is a choice between a Swagger page and a Redoc one, so it cannot hold a
 * declaration that names REDOC and still carries Swagger settings. Keeping the declaration in its own type
 * lets the domain refuse that combination instead of losing it on the way in.
 *
 * <p>{@code swagger} is null when the declaration carried no block at all, which is not the same as a block
 * whose settings are all at their default. It holds the settings only: {@code tryItUrl} belongs to both
 * viewers and therefore lives here, once.
 */
public record DeclaredOpenApiConfiguration(OpenApiConfiguration.Viewer viewer, String tryItUrl, SwaggerSettings swagger) {
    /** The Swagger UI settings of a declaration, without the base URL both viewers share. */
    public record SwaggerSettings(
        boolean displayOperationId,
        String docExpansion,
        boolean enableFiltering,
        int maxDisplayedTags,
        boolean showCommonExtensions,
        boolean showExtensions,
        boolean showUrl,
        boolean tryIt,
        boolean disableSyntaxHighlight,
        boolean tryItAnonymous,
        boolean usePkce,
        boolean entrypointsAsServers,
        boolean contextPathAsServerPath
    ) {
        public static SwaggerSettings defaults() {
            return new SwaggerSettings(false, "none", false, -1, false, false, false, false, false, false, false, false, false);
        }
    }

    public boolean declaresSwaggerSettings() {
        return swagger != null;
    }

    /** The configuration the page stores once the declaration is accepted. */
    public OpenApiConfiguration stored() {
        if (viewer != OpenApiConfiguration.Viewer.SWAGGER) {
            return new RedocConfiguration(tryItUrl);
        }
        var settings = Optional.ofNullable(swagger).orElseGet(SwaggerSettings::defaults);
        return new SwaggerUiConfiguration(
            settings.displayOperationId(),
            settings.docExpansion(),
            settings.enableFiltering(),
            settings.maxDisplayedTags(),
            settings.showCommonExtensions(),
            settings.showExtensions(),
            settings.showUrl(),
            settings.tryIt(),
            settings.disableSyntaxHighlight(),
            settings.tryItAnonymous(),
            tryItUrl,
            settings.usePkce(),
            settings.entrypointsAsServers(),
            settings.contextPathAsServerPath()
        );
    }
}
