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
package io.gravitee.apim.core.portal_page.domain_service;

import io.gravitee.apim.core.portal_page.model.DeclaredOpenApiConfiguration;
import io.gravitee.apim.core.portal_page.model.OpenApiConfiguration;
import io.gravitee.apim.core.portal_page.model.OpenApiPageContent;
import io.gravitee.apim.core.portal_page.model.PortalPageContent;
import io.gravitee.apim.core.portal_page.model.RedocConfiguration;
import java.util.Optional;

/**
 * The single place that decides which viewer configuration an OpenAPI page ends up with, so the create
 * path and the update path cannot drift apart: the declared one wins, otherwise the page keeps the one it
 * has, and a page that has none renders with Redoc.
 */
final class OpenApiConfigurationResolver {

    private OpenApiConfigurationResolver() {}

    static OpenApiConfiguration resolve(DeclaredOpenApiConfiguration declared, Optional<PortalPageContent<?>> current) {
        return Optional.ofNullable(declared)
            .map(DeclaredOpenApiConfiguration::stored)
            .or(() ->
                current
                    .filter(OpenApiPageContent.class::isInstance)
                    .map(OpenApiPageContent.class::cast)
                    .map(OpenApiPageContent::getViewerSettings)
            )
            .orElseGet(RedocConfiguration::new);
    }
}
