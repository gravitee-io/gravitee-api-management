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
package io.gravitee.apim.core.portal.use_case;

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.installation.domain_service.InstallationTypeDomainService;
import io.gravitee.apim.core.portal.domain_service.PortalAddressDomainService;
import io.gravitee.apim.core.portal.domain_service.PortalUiContextDomainService;
import io.gravitee.apim.core.portal.domain_service.PortalUiContextDomainService.UiContext;
import io.gravitee.apim.core.portal.model.PortalHost;
import io.gravitee.rest.api.service.common.ExecutionContext;
import java.util.Optional;
import lombok.RequiredArgsConstructor;

@UseCase
@RequiredArgsConstructor
public class ResolvePortalBootstrapUseCase {

    private final PortalUiContextDomainService contexts;
    private final PortalAddressDomainService addresses;
    private final InstallationTypeDomainService installation;

    public Optional<UiContext> execute(PortalHost requestHost, ExecutionContext request, String configuredEnvironment, String browserHost) {
        var address = contexts.lookup(requestHost, request, configuredEnvironment);
        if (address.registered()) {
            return address.binding();
        }

        if (
            configuredEnvironment != null &&
            installation.isMultiTenant() &&
            (!request.hasEnvironmentId() || !configuredEnvironment.equals(request.getEnvironmentId())) &&
            contexts.conflictsWithPortalApi(requestHost, configuredEnvironment)
        ) {
            return Optional.empty();
        }

        // On a separate API origin the servlet filter only resolves access points in multi-tenant mode.
        var hint = PortalHost.parse(browserHost);
        var scope = configuredEnvironment == null ? request : new ExecutionContext(null, configuredEnvironment);
        if (!scope.hasEnvironmentId() && installation.isMultiTenant()) {
            // An untrusted browser hint must never search across tenants or silently select DEFAULT.
            return Optional.empty();
        }

        var environmentId = scope.hasEnvironmentId() ? scope.getEnvironmentId() : null;
        var portal = hint.flatMap(host -> addresses.findByAddress(host, environmentId));
        if (portal.isEmpty() && environmentId == null && hint.isPresent() && !hint.get().equals(requestHost)) {
            var standalone = contexts.standaloneAddress(hint.get(), null);
            if (standalone.registered()) {
                return standalone.binding();
            }
        }
        var context = portal.map(p -> new ExecutionContext(p.getOrganizationId(), p.getEnvironmentId())).orElse(scope);
        return Optional.of(new UiContext(context, portal));
    }
}
