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
package io.gravitee.gamma.rest.resources;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import io.gravitee.gamma.rest.resource.AbstractResourceTest;
import io.gravitee.node.api.license.License;
import io.gravitee.node.api.license.LicenseManager;
import io.gravitee.plugin.gamma.internal.GammaModuleDefinition;
import io.gravitee.plugin.gamma.internal.GammaModuleService;
import io.gravitee.rest.api.model.EnvironmentEntity;
import jakarta.inject.Inject;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class GammaModulesResourceTest extends AbstractResourceTest {

    @Inject
    private GammaModuleService gammaModuleService;

    @Inject
    private LicenseManager licenseManager;

    @Override
    protected String contextPath() {
        return "/organizations/" + ORGANIZATION;
    }

    @AfterEach
    void resetMocks() {
        reset(gammaModuleService, licenseManager);
    }

    @ParameterizedTest
    @ValueSource(strings = { "/modules", "/environments/fake-env/modules" })
    void should_list_the_modules_the_license_of_the_organization_covers(String path) {
        var license = mock(License.class);
        when(licenseManager.getOrganizationLicenseOrPlatform(ORGANIZATION)).thenReturn(license);
        when(gammaModuleService.list(license)).thenReturn(List.of(GammaModuleDefinition.builder().id("aihub").build()));
        when(environmentService.findByOrgAndIdOrHrid(ORGANIZATION, "fake-env")).thenReturn(
            EnvironmentEntity.builder().id("fake-env").organizationId(ORGANIZATION).build()
        );

        var response = rootTarget(path).request().get();

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.readEntity(JsonNode.class).findValuesAsText("id")).containsExactly("aihub");
    }
}
