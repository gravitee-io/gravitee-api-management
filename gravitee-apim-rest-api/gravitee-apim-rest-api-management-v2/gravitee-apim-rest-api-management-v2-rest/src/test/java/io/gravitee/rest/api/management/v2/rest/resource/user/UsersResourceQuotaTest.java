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
package io.gravitee.rest.api.management.v2.rest.resource.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

import fixtures.core.model.LicenseFixtures;
import io.gravitee.apim.core.user.model.BaseUserEntity;
import io.gravitee.apim.core.user.model.IdpSource;
import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.node.api.license.LicenseManager;
import io.gravitee.rest.api.management.v2.rest.model.UserQuota;
import io.gravitee.rest.api.management.v2.rest.resource.AbstractResourceTest;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import jakarta.inject.Inject;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class UsersResourceQuotaTest extends AbstractResourceTest {

    @Inject
    private LicenseManager licenseManager;

    @Override
    protected String contextPath() {
        return "/organizations/" + ORGANIZATION + "/users/_quota";
    }

    @AfterEach
    public void tearDown() {
        super.tearDown();
        reset(licenseManager);
    }

    @Test
    void should_return_the_people_and_the_license_limit() {
        when(licenseManager.getOrganizationLicenseOrPlatform(ORGANIZATION)).thenReturn(
            LicenseFixtures.aLicenseWithAttribute("gamma-users-max", 3)
        );
        userCrudService.initWith(
            List.of(
                user("active", "ACTIVE", IdpSource.GRAVITEE),
                user("pending", "PENDING", IdpSource.GRAVITEE),
                user("archived", "ARCHIVED", IdpSource.GRAVITEE),
                user("token", "ACTIVE", IdpSource.CLOUD_TOKEN)
            )
        );

        var response = rootTarget().request().get();

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
        assertThat(response.readEntity(UserQuota.class)).isEqualTo(new UserQuota().used(2L).limit(3));
    }

    @Test
    void should_return_no_limit_when_the_license_sets_none() {
        when(licenseManager.getOrganizationLicenseOrPlatform(ORGANIZATION)).thenReturn(LicenseFixtures.anEnterpriseLicense());

        var response = rootTarget().request().get();

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
        assertThat(response.readEntity(UserQuota.class).getLimit()).isNull();
    }

    @Test
    void should_return_403_when_missing_permission() {
        when(
            permissionService.hasPermission(any(), eq(RolePermission.ORGANIZATION_USERS), eq(ORGANIZATION), eq(RolePermissionAction.READ))
        ).thenReturn(false);

        assertThat(rootTarget().request().get().getStatus()).isEqualTo(HttpStatusCode.FORBIDDEN_403);
    }

    private static BaseUserEntity user(String id, String status, IdpSource source) {
        return BaseUserEntity.builder().id(id).organizationId(ORGANIZATION).status(status).source(source).sourceId(id).build();
    }
}
