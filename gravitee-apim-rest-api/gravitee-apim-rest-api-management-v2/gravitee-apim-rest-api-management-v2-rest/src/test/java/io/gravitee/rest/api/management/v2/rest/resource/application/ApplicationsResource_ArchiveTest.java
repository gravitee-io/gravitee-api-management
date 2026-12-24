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
package io.gravitee.rest.api.management.v2.rest.resource.application;

import static assertions.MAPIAssertions.assertThat;
import static io.gravitee.common.http.HttpStatusCode.FORBIDDEN_403;
import static io.gravitee.common.http.HttpStatusCode.NOT_FOUND_404;
import static io.gravitee.common.http.HttpStatusCode.NO_CONTENT_204;
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import inmemory.ApplicationCrudServiceInMemory;
import io.gravitee.apim.core.subscription.model.DeletionWarning;
import io.gravitee.apim.core.subscription.model.FederatedAccessRequest;
import io.gravitee.rest.api.management.v2.rest.model.DeletionWarningResponse;
import io.gravitee.rest.api.management.v2.rest.resource.api.AbstractNonAdminApiResourceTest;
import io.gravitee.rest.api.model.BaseApplicationEntity;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.ApplicationService;
import jakarta.ws.rs.client.Entity;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class ApplicationsResource_ArchiveTest extends AbstractNonAdminApiResourceTest {

    private static final String APPLICATION = "my-application";

    @Autowired
    private ApplicationService applicationService;

    @Autowired
    private ApplicationCrudServiceInMemory applicationCrudService;

    @Override
    protected String contextPath() {
        return "/environments/" + ENVIRONMENT + "/applications/" + APPLICATION + "/_archive";
    }

    @BeforeEach
    void givenAnApplicationOfTheEnvironment() {
        applicationCrudService.initWith(
            List.of(BaseApplicationEntity.builder().id(APPLICATION).environmentId(ENVIRONMENT).status("ACTIVE").build())
        );
    }

    @AfterEach
    void resetService() {
        applicationCrudService.reset();
        reset(applicationService);
    }

    @Test
    void should_archive_with_confirmed_closes_by_default() {
        var response = rootTarget().request().post(Entity.json(null));

        assertThat(response).hasStatus(NO_CONTENT_204);
        verify(applicationService).archive(any(), eq(APPLICATION), eq(false), eq(false));
    }

    @Test
    void should_answer_the_deletion_warning_of_the_archive() {
        when(applicationService.archive(any(), eq(APPLICATION), eq(false), eq(false))).thenReturn(
            new DeletionWarning(List.of("vpn-a"), true)
        );

        var response = rootTarget().request().post(Entity.json(null));

        assertThat(response).hasStatus(OK_200);
        var warning = response.readEntity(DeletionWarningResponse.class).getDeletionWarning();
        assertThat(warning.getMessageVpns()).containsExactly("vpn-a");
        assertThat(warning.getComputed()).isTrue();
        assertThat(warning.getMessage()).contains("Message VPN vpn-a");
    }

    @Test
    void should_answer_the_accesses_to_remove_without_a_deletion_warning() {
        when(applicationService.archive(any(), eq(APPLICATION), eq(false), eq(false))).thenReturn(
            new DeletionWarning(List.of(), true, List.of(new FederatedAccessRequest("subscription-1", null, null, false)))
        );

        var response = rootTarget().request().post(Entity.json(null));

        assertThat(response).hasStatus(OK_200);
        var answer = response.readEntity(DeletionWarningResponse.class);
        assertThat(answer.getDeletionWarning()).isNull();
        assertThat(answer.getAccessRequestsToRemove())
            .extracting(io.gravitee.rest.api.management.v2.rest.model.FederatedAccessRequest::getSubscriptionId)
            .containsExactly("subscription-1");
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

        var response = rootTarget()
            .queryParam("closeInGraviteeOnly", true)
            .queryParam("acknowledged", true)
            .request()
            .post(Entity.json(null));

        assertThat(response).hasStatus(FORBIDDEN_403).asError().hasMessage("You do not have sufficient rights to access this resource");
        verify(applicationService, never()).archive(any(), anyString(), anyBoolean(), anyBoolean());
        assertThat(rootTarget().request().post(Entity.json(null))).hasStatus(NO_CONTENT_204);
    }

    @Test
    void should_refuse_a_caller_without_the_delete_permission_on_the_application() {
        when(
            permissionService.hasPermission(
                any(),
                eq(RolePermission.APPLICATION_DEFINITION),
                eq(APPLICATION),
                eq(RolePermissionAction.DELETE)
            )
        ).thenReturn(false);

        var response = rootTarget().request().post(Entity.json(null));

        assertThat(response).hasStatus(FORBIDDEN_403);
        verify(applicationService, never()).archive(any(), anyString(), anyBoolean(), anyBoolean());
    }

    @Test
    void should_not_archive_an_application_of_another_environment() {
        applicationCrudService.initWith(
            List.of(BaseApplicationEntity.builder().id(APPLICATION).environmentId("another-environment").status("ACTIVE").build())
        );

        var response = rootTarget().request().post(Entity.json(null));

        assertThat(response).hasStatus(NOT_FOUND_404);
        verify(applicationService, never()).archive(any(), anyString(), anyBoolean(), anyBoolean());
    }

    @Test
    void should_close_in_gravitee_only_with_the_federated_subscription_permission() {
        var response = rootTarget()
            .queryParam("closeInGraviteeOnly", true)
            .queryParam("acknowledged", true)
            .request()
            .post(Entity.json(null));

        assertThat(response).hasStatus(NO_CONTENT_204);
        verify(applicationService).archive(any(), eq(APPLICATION), eq(true), eq(true));
    }
}
