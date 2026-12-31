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
package io.gravitee.rest.api.management.v2.rest.resource.integration;

import static assertions.MAPIAssertions.assertThat;
import static io.gravitee.common.http.HttpStatusCode.FORBIDDEN_403;
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import fixtures.core.model.ApiFixtures;
import fixtures.core.model.IntegrationFixture;
import inmemory.ApiCrudServiceInMemory;
import inmemory.IntegrationCrudServiceInMemory;
import io.gravitee.rest.api.management.v2.rest.resource.api.AbstractNonAdminApiResourceTest;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class IntegrationResource_DeleteIngestedApisNonAdminTest extends AbstractNonAdminApiResourceTest {

    @Autowired
    private ApiCrudServiceInMemory apiCrudServiceInMemory;

    @Autowired
    private IntegrationCrudServiceInMemory integrationCrudServiceInMemory;

    @Override
    protected String contextPath() {
        return "/environments/" + ENVIRONMENT + "/integrations/integration-id/apis";
    }

    @AfterEach
    void resetApis() {
        apiCrudServiceInMemory.reset();
        integrationCrudServiceInMemory.reset();
    }

    @Test
    void should_refuse_closing_in_gravitee_only_without_the_federated_subscription_permission() {
        when(
            permissionService.hasPermission(
                any(),
                eq(RolePermission.ENVIRONMENT_FEDERATED_SUBSCRIPTION),
                eq(ENVIRONMENT),
                eq(RolePermissionAction.UPDATE)
            )
        ).thenReturn(false);
        integrationCrudServiceInMemory.initWith(List.of(IntegrationFixture.anApiIntegration(ENVIRONMENT)));
        apiCrudServiceInMemory.initWith(List.of(ApiFixtures.aFederatedApi().toBuilder().environmentId(ENVIRONMENT).build()));

        var response = rootTarget().queryParam("closeInGraviteeOnly", true).queryParam("acknowledged", true).request().delete();

        assertThat(response).hasStatus(FORBIDDEN_403);
        assertThat(apiCrudServiceInMemory.storage()).hasSize(1);
        assertThat(rootTarget().request().delete()).hasStatus(OK_200);
    }

    @Test
    void should_close_in_gravitee_only_with_the_federated_subscription_permission() {
        integrationCrudServiceInMemory.initWith(List.of(IntegrationFixture.anApiIntegration(ENVIRONMENT)));

        var response = rootTarget().queryParam("closeInGraviteeOnly", true).queryParam("acknowledged", true).request().delete();

        assertThat(response).hasStatus(OK_200);
    }
}
