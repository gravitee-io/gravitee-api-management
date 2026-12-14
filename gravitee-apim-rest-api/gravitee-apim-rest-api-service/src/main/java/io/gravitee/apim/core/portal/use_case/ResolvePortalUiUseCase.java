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

import static io.gravitee.rest.api.model.parameters.Key.PORTAL_NEXT_ACCESS_ENABLED;
import static io.gravitee.rest.api.model.parameters.Key.PORTAL_NEXT_DEFAULT_AT_ROOT;
import static io.gravitee.rest.api.model.parameters.ParameterReferenceType.ENVIRONMENT;

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.parameters.model.ParameterContext;
import io.gravitee.apim.core.parameters.query_service.ParametersQueryService;
import io.gravitee.apim.core.portal.domain_service.PortalUiContextDomainService;
import io.gravitee.apim.core.portal.model.PortalHost;
import io.gravitee.rest.api.service.common.ExecutionContext;
import lombok.RequiredArgsConstructor;

@UseCase
@RequiredArgsConstructor
public class ResolvePortalUiUseCase {

    private final ParametersQueryService parameters;
    private final PortalUiContextDomainService contexts;

    public enum Entry {
        ROOT,
        CLASSIC,
        NEXT,
    }

    public enum Selection {
        CLASSIC,
        NEXT,
        DEPLOYMENT_DEFAULT,
        UNAVAILABLE,
    }

    public Selection execute(PortalHost host, ExecutionContext request, Entry entry, String configuredEnvironment) {
        return contexts
            .lookup(host, request, configuredEnvironment)
            .binding()
            .map(resolved -> select(resolved.context(), resolved.nextOnly() && entry == Entry.ROOT ? Entry.NEXT : entry))
            .orElse(Selection.UNAVAILABLE);
    }

    private Selection select(ExecutionContext context, Entry entry) {
        if (entry == Entry.CLASSIC) {
            return Selection.CLASSIC;
        }
        var scope = new ParameterContext(context.getEnvironmentId(), context.getOrganizationId(), ENVIRONMENT);
        if (!parameters.findAsBoolean(PORTAL_NEXT_ACCESS_ENABLED, scope)) {
            return entry == Entry.NEXT ? Selection.UNAVAILABLE : Selection.CLASSIC;
        }
        if (entry == Entry.NEXT) {
            return Selection.NEXT;
        }
        var preference = parameters.findAsString(PORTAL_NEXT_DEFAULT_AT_ROOT, scope);
        if (preference == null) {
            return Selection.DEPLOYMENT_DEFAULT;
        }
        return Boolean.parseBoolean(preference) ? Selection.NEXT : Selection.CLASSIC;
    }
}
