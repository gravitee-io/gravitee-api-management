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

import io.gravitee.apim.core.portal_page.model.DeclaredOpenApiConfiguration;
import io.gravitee.apim.core.portal_page.model.OpenApiConfiguration;
import io.gravitee.apim.core.portal_page.model.PortalPageContentType;
import io.gravitee.apim.core.utils.HttpUrls;
import io.gravitee.apim.core.validation.Validator;
import java.util.ArrayList;
import java.util.List;

/**
 * Format-only checks on a declared OpenAPI viewer configuration. Stateless utility - no DI, no I/O.
 *
 * <p>Shared by the portal-attached and API-attached documentation validators so both endpoints of the
 * Automation API refuse the same declarations, and so a dry run reports them the way a write refuses them.
 *
 * @author GraviteeSource Team
 */
public final class OpenApiConfigurationValidator {

    private OpenApiConfigurationValidator() {}

    /** Returns severe errors found in the declaration. Empty list when none is declared, or when it is well-formed. */
    public static List<Validator.Error> validate(DeclaredOpenApiConfiguration declared, PortalPageContentType type) {
        var errors = new ArrayList<Validator.Error>();
        if (declared == null) {
            return errors;
        }
        if (type != null && type != PortalPageContentType.OPENAPI) {
            errors.add(Validator.Error.severe("configuration.openapi is only supported on an OPENAPI page (was: %s)", type));
        }
        if (declared.viewer() == null) {
            errors.add(Validator.Error.severe("configuration.openapi.viewer must not be null"));
            return errors;
        }
        if (declared.viewer() == OpenApiConfiguration.Viewer.REDOC && declared.declaresSwaggerSettings()) {
            errors.add(
                Validator.Error.severe(
                    "configuration.openapi.swagger is not accepted with configuration.openapi.viewer REDOC: remove it to use the REDOC viewer"
                )
            );
        }
        if (declaresTryItUrl(declared) && !HttpUrls.isHttpUrl(declared.tryItUrl())) {
            errors.add(
                Validator.Error.severe(
                    "configuration.openapi.tryItURL must be empty, or an http or https URL with a host (was: %s)",
                    declared.tryItUrl()
                )
            );
        }
        if (declaresTryItUrl(declared) && declared.declaresSwaggerSettings() && declared.swagger().entrypointsAsServers()) {
            errors.add(
                Validator.Error.severe(
                    "configuration.openapi.tryItURL must be empty when configuration.openapi.swagger.entrypointsAsServers is true"
                )
            );
        }
        return errors;
    }

    private static boolean declaresTryItUrl(DeclaredOpenApiConfiguration declared) {
        return declared.tryItUrl() != null && !declared.tryItUrl().isEmpty();
    }
}
