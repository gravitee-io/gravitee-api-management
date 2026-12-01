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
package io.gravitee.apim.rest.api.automation.resource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.rest.api.automation.model.ApplicationState;
import io.gravitee.apim.rest.api.automation.resource.base.AbstractResourceTest;
import io.gravitee.rest.api.model.ApplicationEntity;
import io.gravitee.rest.api.model.BaseApplicationEntity;
import io.gravitee.rest.api.model.application.ApplicationSettings;
import io.gravitee.rest.api.model.application.OAuthClientSettings;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.ApplicationService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.common.HRIDToUUID;
import io.gravitee.rest.api.service.exceptions.ApplicationNotFoundException;
import jakarta.inject.Inject;
import jakarta.ws.rs.client.Invocation;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Stream;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class ApplicationResourceTest extends AbstractResourceTest {

    @Inject
    private ApplicationService applicationService;

    static final String APPLICATION_ID = "application-id";
    static final String HRID = "application-hrid";
    static final AuditInfo auditInfo = AuditInfo.builder().organizationId(ORGANIZATION).environmentId(ENVIRONMENT).build();

    @BeforeEach
    void seedApplicationsOfTheEnvironment() {
        givenApplicationsOfTheEnvironment();
    }

    // The known applications, plus the given ids
    private void givenApplicationsOfTheEnvironment(String... ids) {
        applicationCrudService.initWith(
            Stream.concat(Stream.of(HRIDToUUID.application().context(auditInfo).hrid(HRID).id(), APPLICATION_ID), Stream.of(ids))
                .<BaseApplicationEntity>map(id -> BaseApplicationEntity.builder().id(id).environmentId(ENVIRONMENT).build())
                .toList()
        );
    }

    @AfterEach
    void tearDown() {
        reset(applicationService);
        applicationCrudService.reset();
    }

    @Nested
    class GET {

        @Test
        void should_get_application_from_known_hrid() {
            try (var ctx = mockStatic(GraviteeContext.class)) {
                ctx.when(GraviteeContext::getExecutionContext).thenReturn(new ExecutionContext(ORGANIZATION, ENVIRONMENT));
                when(applicationService.findById(any(), any())).thenReturn(
                    ApplicationEntity.builder().id(APPLICATION_ID).hrid(HRID).build()
                );
                var state = expectEntity(HRID);
                SoftAssertions.assertSoftly(soft -> {
                    assertThat(state.getId()).isEqualTo(APPLICATION_ID);
                    assertThat(state.getHrid()).isEqualTo(HRID);
                    assertThat(state.getOrganizationId()).isEqualTo(ORGANIZATION);
                    assertThat(state.getEnvironmentId()).isEqualTo(ENVIRONMENT);
                });
            }
        }

        @Test
        void should_get_oauth_additional_client_metadata() {
            var oauth = OAuthClientSettings.builder()
                .applicationType("backend_to_backend")
                .grantTypes(List.of("client_credentials"))
                .additionalClientMetadata(Map.of("software_id", "3d5a2f0e-1c4b-4c8a-9f7e-2b6d8e0a1c34"))
                .build();
            try (var ctx = mockStatic(GraviteeContext.class)) {
                ctx.when(GraviteeContext::getExecutionContext).thenReturn(new ExecutionContext(ORGANIZATION, ENVIRONMENT));
                when(applicationService.findById(any(), any())).thenReturn(
                    ApplicationEntity.builder()
                        .id(APPLICATION_ID)
                        .hrid(HRID)
                        .settings(ApplicationSettings.builder().oauth(oauth).build())
                        .build()
                );

                var state = expectEntity(HRID);

                assertThat(state.getSettings().getOauth().getAdditionalClientMetadata()).containsExactly(
                    Map.entry("software_id", "3d5a2f0e-1c4b-4c8a-9f7e-2b6d8e0a1c34")
                );
            }
        }

        @Test
        void should_get_application_from_known_guid() {
            try (var ctx = mockStatic(GraviteeContext.class)) {
                ctx.when(GraviteeContext::getExecutionContext).thenReturn(new ExecutionContext(ORGANIZATION, ENVIRONMENT));
                when(applicationService.findById(any(), any())).thenReturn(
                    ApplicationEntity.builder().id(APPLICATION_ID).hrid(APPLICATION_ID).build()
                );
                var state = expectEntity(APPLICATION_ID, true);
                SoftAssertions.assertSoftly(soft -> {
                    assertThat(state.getId()).isEqualTo(APPLICATION_ID);
                    assertThat(state.getHrid()).isEqualTo(APPLICATION_ID);
                    assertThat(state.getOrganizationId()).isEqualTo(ORGANIZATION);
                    assertThat(state.getEnvironmentId()).isEqualTo(ENVIRONMENT);
                });
            }
        }

        @Test
        void should_return_a_404_status_code_with_unknown_hrid() {
            givenApplicationsOfTheEnvironment(HRIDToUUID.application().context(auditInfo).hrid("unknown").id());
            when(applicationService.findById(any(), any())).thenThrow(
                new ApplicationNotFoundException("No Application found with hrid: unknown")
            );

            expectNotFound("unknown");
        }

        private void expectNotFound(String hrid) {
            try (var response = rootTarget().path(hrid).request().get()) {
                assertThat(response.getStatus()).isEqualTo(404);
            }
        }

        private ApplicationState expectEntity(String hrid) {
            return expectEntity(hrid, false);
        }

        private ApplicationState expectEntity(String hrid, boolean hridContainsUUID) {
            try (
                var response = rootTarget()
                    .queryParam("hridContainsUUID", hridContainsUUID)
                    .path(hrid)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .get()
            ) {
                return response.readEntity(ApplicationState.class);
            }
        }
    }

    @Nested
    class DELETE {

        @Test
        void should_delete_application_and_return_no_content() {
            expectNoContent(HRID);

            verify(applicationService, atLeastOnce()).archive(any(), eq(HRIDToUUID.application().context(auditInfo).hrid(HRID).id()));
        }

        @Test
        void should_delete_application_and_return_no_content_with_valid_guid() {
            expectNoContent(APPLICATION_ID, true);

            verify(applicationService, atLeastOnce()).archive(any(), eq(APPLICATION_ID));
        }

        @Test
        void should_return_a_404_status_code_with_unknown_hrid() {
            givenApplicationsOfTheEnvironment(HRIDToUUID.application().context(auditInfo).hrid("unknown").id());
            doThrow(new ApplicationNotFoundException("unknown"))
                .when(applicationService)
                .archive(any(), eq(HRIDToUUID.application().context(auditInfo).hrid("unknown").id()));

            expectNotFound("unknown");
        }

        private void expectNoContent(String hrid) {
            expectNoContent(hrid, false);
        }

        private void expectNoContent(String hrid, boolean legacy) {
            try (var response = rootTarget().queryParam("hridContainsUUID", legacy).path(hrid).request().delete()) {
                assertThat(response.getStatus()).isEqualTo(204);
            }
        }

        private void expectNotFound(String hrid) {
            try (var response = rootTarget().path(hrid).request().delete()) {
                assertThat(response.getStatus()).isEqualTo(404);
            }
        }
    }

    @Override
    protected String contextPath() {
        return "/organizations/" + ORGANIZATION + "/environments/" + ENVIRONMENT + "/applications";
    }

    @Nested
    class OutsideTheEnvironment {

        private final String applicationId = UUID.randomUUID().toString();

        @Test
        void should_answer_get_on_an_application_outside_the_environment_as_the_resource_does_on_no_application_when_permission_is_denied() {
            var answerOfTheResource = answerOfTheResourceFindingNoApplicationOnGet();

            denyApplicationDefinition();

            expectSameNotFound(answer(Invocation.Builder::get), answerOfTheResource);
            verify(applicationService).findById(any(), eq(applicationId));
        }

        @Test
        void should_answer_get_on_an_application_outside_the_environment_as_the_resource_does_on_no_application_when_permission_is_granted() {
            var answerOfTheResource = answerOfTheResourceFindingNoApplicationOnGet();

            expectSameNotFound(answer(Invocation.Builder::get), answerOfTheResource);
            verify(applicationService).findById(any(), eq(applicationId));
        }

        @Test
        void should_answer_delete_on_an_application_outside_the_environment_as_the_resource_does_on_no_application_when_permission_is_denied() {
            var answerOfTheResource = answerOfTheResourceFindingNoApplicationOnDelete();

            denyApplicationDefinition();

            expectSameNotFound(answer(Invocation.Builder::delete), answerOfTheResource);
            verify(applicationService).archive(any(), eq(applicationId));
        }

        @Test
        void should_answer_delete_on_an_application_outside_the_environment_as_the_resource_does_on_no_application_when_permission_is_granted() {
            var answerOfTheResource = answerOfTheResourceFindingNoApplicationOnDelete();

            expectSameNotFound(answer(Invocation.Builder::delete), answerOfTheResource);
            verify(applicationService).archive(any(), eq(applicationId));
        }

        // Seeded in the environment, the application passes the filter: the resource then answers its own not found.
        // Without the seed, the filter finds no application in the environment.
        private Answer answerOfTheResourceFindingNoApplicationOnGet() {
            givenApplicationsOfTheEnvironment(applicationId);
            when(applicationService.findById(any(), eq(applicationId))).thenThrow(new ApplicationNotFoundException(applicationId));
            var answer = answer(Invocation.Builder::get);
            givenApplicationsOfTheEnvironment();
            return answer;
        }

        private Answer answerOfTheResourceFindingNoApplicationOnDelete() {
            givenApplicationsOfTheEnvironment(applicationId);
            doThrow(new ApplicationNotFoundException(applicationId)).when(applicationService).archive(any(), eq(applicationId));
            var answer = answer(Invocation.Builder::delete);
            givenApplicationsOfTheEnvironment();
            return answer;
        }

        private void denyApplicationDefinition() {
            doReturn(false)
                .when(permissionService)
                .hasPermission(any(), eq(RolePermission.APPLICATION_DEFINITION), eq(applicationId), any(RolePermissionAction[].class));
        }

        private Answer answer(Function<Invocation.Builder, Response> call) {
            try (var response = call.apply(rootTarget().queryParam("hridContainsUUID", true).path(applicationId).request())) {
                return new Answer(response.getStatus(), response.readEntity(String.class));
            }
        }
    }

    private static void expectSameNotFound(Answer answer, Answer answerOfTheResource) {
        assertThat(answerOfTheResource.status()).isEqualTo(404);
        assertThat(answer).isEqualTo(answerOfTheResource);
    }

    private record Answer(int status, String body) {}
}
