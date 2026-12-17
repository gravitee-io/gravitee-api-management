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
package io.gravitee.apim.core.tls_capture.use_case;

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.exception.NotAllowedDomainException;
import io.gravitee.apim.core.parameters.model.ParameterContext;
import io.gravitee.apim.core.parameters.query_service.ParametersQueryService;
import io.gravitee.apim.core.tls_capture.model.GatewayTlsReadiness;
import io.gravitee.apim.core.tls_capture.model.TlsCaptureState;
import io.gravitee.apim.core.tls_capture.service_provider.GatewayTlsReadinessProvider;
import io.gravitee.apim.core.tls_capture.service_provider.TlsCaptureSettingsProvider;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.parameters.ParameterReferenceType;
import java.util.List;
import lombok.RequiredArgsConstructor;

@UseCase
@RequiredArgsConstructor
public class GetTlsCaptureStateUseCase {

    private final TlsCaptureSettingsProvider settingsProvider;
    private final GatewayTlsReadinessProvider gatewayReadinessProvider;
    private final ParametersQueryService parametersQueryService;

    public Output execute(Input input) {
        if (
            !parametersQueryService.findAsBoolean(
                Key.TLS_CAPTURE_ENABLED,
                new ParameterContext(input.environmentId(), input.organizationId(), ParameterReferenceType.SYSTEM)
            )
        ) {
            throw new NotAllowedDomainException("TLS capture feature is disabled.");
        }
        var now = TimeProvider.instantNow();
        var settings = settingsProvider.findByEnvironment(input.environmentId());
        List<GatewayTlsReadiness> gateways = input.includeGateways()
            ? gatewayReadinessProvider.listGateways(input.organizationId(), input.environmentId(), settings.isActiveAt(now))
            : List.of();
        return new Output(TlsCaptureState.from(settings, now, gateways));
    }

    public record Input(String organizationId, String environmentId, boolean includeGateways) {
        public Input(String organizationId, String environmentId) {
            this(organizationId, environmentId, true);
        }
    }

    public record Output(TlsCaptureState state) {}
}
