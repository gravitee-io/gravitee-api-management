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
package io.gravitee.rest.api.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import fixtures.core.model.LicenseFixtures;
import inmemory.InstallationTypeDomainServiceInMemory;
import inmemory.LicenseCrudServiceInMemory;
import io.gravitee.apim.core.installation.model.InstallationType;
import io.gravitee.apim.core.license.domain_service.LicenseDomainService;
import io.gravitee.node.api.license.License;
import io.gravitee.node.api.license.LicenseManager;
import org.junit.jupiter.api.Test;

class BrandedSenderPolicyTest {

    private static final String ORGANIZATION_ID = "org-1";

    private final InstallationTypeDomainServiceInMemory installationType = new InstallationTypeDomainServiceInMemory();
    private final LicenseManager licenseManager = mock(LicenseManager.class);
    private final BrandedSenderPolicy policy = new BrandedSenderPolicy(
        installationType,
        new LicenseDomainService(new LicenseCrudServiceInMemory(), licenseManager)
    );

    @Test
    void should_not_lock_a_standalone_installation_without_the_feature() {
        givenLicense(LicenseFixtures.anEnterpriseLicense());

        assertThat(policy.isLocked(ORGANIZATION_ID)).isFalse();
    }

    @Test
    void should_lock_a_multi_tenant_installation_without_the_feature() {
        installationType.set(InstallationType.MULTI_TENANT);
        givenLicense(LicenseFixtures.anEnterpriseLicense());

        assertThat(policy.isLocked(ORGANIZATION_ID)).isTrue();
    }

    @Test
    void should_not_lock_a_multi_tenant_installation_with_the_feature() {
        installationType.set(InstallationType.MULTI_TENANT);
        var license = LicenseFixtures.anEnterpriseLicense();
        license.getFeatures().add(LicenseDomainService.BRANDED_SENDER_FEATURE);
        givenLicense(license);

        assertThat(policy.isLocked(ORGANIZATION_ID)).isFalse();
    }

    @Test
    void should_unlock_once_the_organization_license_gains_the_feature() {
        installationType.set(InstallationType.MULTI_TENANT);
        givenLicense(LicenseFixtures.anEnterpriseLicense());
        assertThat(policy.isLocked(ORGANIZATION_ID)).isTrue();

        var upgraded = LicenseFixtures.anEnterpriseLicense();
        upgraded.getFeatures().add(LicenseDomainService.BRANDED_SENDER_FEATURE);
        givenLicense(upgraded);

        assertThat(policy.isLocked(ORGANIZATION_ID)).isFalse();
    }

    private void givenLicense(License license) {
        when(licenseManager.getOrganizationLicenseOrPlatform(ORGANIZATION_ID)).thenReturn(license);
    }
}
