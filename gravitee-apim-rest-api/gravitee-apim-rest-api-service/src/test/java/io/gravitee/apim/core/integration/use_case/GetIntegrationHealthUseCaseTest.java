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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import fixtures.core.model.LicenseFixtures;
import inmemory.ApiQueryServiceInMemory;
import inmemory.ApplicationCrudServiceInMemory;
import inmemory.CnReservationCrudServiceInMemory;
import inmemory.FederatedSubscriptionStatusCrudServiceInMemory;
import inmemory.IntegrationCrudServiceInMemory;
import inmemory.LicenseCrudServiceInMemory;
import inmemory.PlanCrudServiceInMemory;
import inmemory.SubscriptionCrudServiceInMemory;
import inmemory.SubscriptionQueryServiceInMemory;
import io.gravitee.apim.core.exception.NotAllowedDomainException;
import io.gravitee.apim.core.federated_subscription_status.domain_service.LeftoverAccessDomainService;
import io.gravitee.apim.core.federated_subscription_status.domain_service.WatchedAccessDomainService;
import io.gravitee.apim.core.integration.domain_service.IntegrationHealthDomainService;
import io.gravitee.apim.core.integration.exception.IntegrationNotFoundException;
import io.gravitee.apim.core.integration.model.Integration;
import io.gravitee.apim.core.integration.model.IntegrationHealth;
import io.gravitee.apim.core.integration.use_case.GetIntegrationHealthUseCase.Input;
import io.gravitee.apim.core.license.domain_service.LicenseDomainService;
import io.gravitee.apim.infra.domain_service.federated_subscription_status.FederatedAccessPropertiesImpl;
import io.gravitee.node.api.license.LicenseManager;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class GetIntegrationHealthUseCaseTest {

    private static final String INTEGRATION_ID = "integration-id";
    private static final String ORGANIZATION_ID = "my-org";
    private static final String ENV_ID = "my-env";

    private final IntegrationCrudServiceInMemory integrationCrudService = new IntegrationCrudServiceInMemory();
    private final LicenseManager licenseManager = mock(LicenseManager.class);
    private final SubscriptionQueryServiceInMemory subscriptionQueryService = new SubscriptionQueryServiceInMemory();
    private final FederatedSubscriptionStatusCrudServiceInMemory statusCrudService = new FederatedSubscriptionStatusCrudServiceInMemory();
    private final SubscriptionCrudServiceInMemory subscriptionCrudService = new SubscriptionCrudServiceInMemory();
    private final WatchedAccessDomainService watchedAccessDomainService = new WatchedAccessDomainService(
        new ApiQueryServiceInMemory(),
        subscriptionQueryService,
        subscriptionCrudService,
        statusCrudService
    );
    private final FederatedAccessPropertiesImpl properties = new FederatedAccessPropertiesImpl(15, 5, 24, 10);
    private final GetIntegrationHealthUseCase useCase = new GetIntegrationHealthUseCase(
        integrationCrudService,
        new LicenseDomainService(new LicenseCrudServiceInMemory(), licenseManager),
        new IntegrationHealthDomainService(
            watchedAccessDomainService,
            subscriptionQueryService,
            statusCrudService,
            properties,
            new PlanCrudServiceInMemory(),
            new CnReservationCrudServiceInMemory(),
            new ApplicationCrudServiceInMemory(),
            new LeftoverAccessDomainService(
                subscriptionQueryService,
                subscriptionCrudService,
                statusCrudService,
                properties,
                watchedAccessDomainService
            )
        )
    );

    @BeforeEach
    void setUp() {
        when(licenseManager.getOrganizationLicenseOrPlatform(ORGANIZATION_ID)).thenReturn(LicenseFixtures.anEnterpriseLicense());
        statusCrudService.initWith(List.of());
    }

    @Test
    void should_return_the_health_of_an_integration_with_mtls_registrations() {
        integrationCrudService.initWith(List.of(integration("solace")));

        var output = useCase.execute(new Input(INTEGRATION_ID, ORGANIZATION_ID, ENV_ID, applicationId -> false));

        assertThat(output.health()).get().extracting(IntegrationHealth::federatedMtlsSubscriptions).isEqualTo(0);
    }

    @Test
    void should_return_no_health_for_an_integration_without_mtls_registrations() {
        integrationCrudService.initWith(List.of(integration("aws-api-gateway")));

        var output = useCase.execute(new Input(INTEGRATION_ID, ORGANIZATION_ID, ENV_ID, applicationId -> false));

        assertThat(output.health()).isEmpty();
    }

    @Test
    void should_throw_when_the_integration_is_in_another_environment() {
        integrationCrudService.initWith(List.of(integration("solace")));

        assertThatThrownBy(() ->
            useCase.execute(new Input(INTEGRATION_ID, ORGANIZATION_ID, "other-env", applicationId -> false))
        ).isInstanceOf(IntegrationNotFoundException.class);
    }

    @Test
    void should_throw_without_a_federation_license() {
        when(licenseManager.getOrganizationLicenseOrPlatform(ORGANIZATION_ID)).thenReturn(LicenseFixtures.anOssLicense());
        integrationCrudService.initWith(List.of(integration("solace")));

        assertThatThrownBy(() -> useCase.execute(new Input(INTEGRATION_ID, ORGANIZATION_ID, ENV_ID, applicationId -> false))).isInstanceOf(
            NotAllowedDomainException.class
        );
    }

    private static Integration.ApiIntegration integration(String provider) {
        var at = ZonedDateTime.parse("2026-12-01T00:00:00Z");
        return new Integration.ApiIntegration(INTEGRATION_ID, "name", "description", provider, ENV_ID, at, at, Set.of());
    }
}
