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
package io.gravitee.apim.core.integration.use_case;

import static io.gravitee.apim.core.exception.NotAllowedDomainException.noLicenseForFederation;

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.integration.crud_service.IntegrationCrudService;
import io.gravitee.apim.core.integration.domain_service.IntegrationHealthDomainService;
import io.gravitee.apim.core.integration.exception.IntegrationNotFoundException;
import io.gravitee.apim.core.integration.model.Integration;
import io.gravitee.apim.core.integration.model.IntegrationHealth;
import io.gravitee.apim.core.license.domain_service.LicenseDomainService;
import java.util.Optional;
import java.util.function.Predicate;
import lombok.RequiredArgsConstructor;

/** What is stuck on the federated mTLS subscriptions of an integration; empty when it has no mTLS registrations. */
@UseCase
@RequiredArgsConstructor
public class GetIntegrationHealthUseCase {

    private final IntegrationCrudService integrationCrudService;
    private final LicenseDomainService licenseDomainService;
    private final IntegrationHealthDomainService integrationHealthDomainService;

    public Output execute(Input input) {
        if (!licenseDomainService.isFederationFeatureAllowed(input.organizationId())) {
            throw noLicenseForFederation();
        }
        var integration = integrationCrudService
            .findByIdAndEnvironment(input.integrationId(), input.environmentId())
            .orElseThrow(() -> new IntegrationNotFoundException(input.integrationId()));
        if (integration instanceof Integration.ApiIntegration apiIntegration && apiIntegration.hasMtlsRegistrations()) {
            return new Output(Optional.of(integrationHealthDomainService.healthOf(apiIntegration, input.canReadApplication())));
        }
        return new Output(Optional.empty());
    }

    /** @param canReadApplication whether the caller may read the application of this id */
    public record Input(String integrationId, String organizationId, String environmentId, Predicate<String> canReadApplication) {}

    public record Output(Optional<IntegrationHealth> health) {}
}
