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

import static fixtures.core.model.PortalPageContentFixtures.aGraviteeMarkdownPageContent;
import static io.gravitee.rest.api.model.permissions.RolePermission.API_DOCUMENTATION;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.CREATE;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.READ;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.UPDATE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import inmemory.PortalPageContentQueryServiceInMemory;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.gravitee_markdown.GraviteeMarkdown;
import io.gravitee.apim.core.portal.model.PortalVisibility;
import io.gravitee.apim.core.portal_page.model.AutomationMetadata;
import io.gravitee.apim.core.portal_page.model.GraviteeMarkdownPageContent;
import io.gravitee.apim.core.portal_page.model.PortalPageContentId;
import io.gravitee.apim.core.portal_page.use_case.CreateOrUpdateApiDocumentationUseCase;
import io.gravitee.apim.core.portal_page.use_case.GetApiDocumentationUseCase;
import io.gravitee.apim.core.portal_page.use_case.ValidateApiDocumentationUseCase;
import io.gravitee.apim.core.validation.Validator;
import io.gravitee.apim.rest.api.automation.model.DocumentationState;
import io.gravitee.apim.rest.api.automation.resource.base.AbstractResourceTest;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.HRIDToUUID;
import io.gravitee.rest.api.service.exceptions.ApiNotFoundException;
import jakarta.inject.Inject;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.List;
import java.util.Optional;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ApiDocumentationsResourceTest extends AbstractResourceTest {

    private static final String API_HRID = "pets-api";

    private static final ObjectMapper JSON = new ObjectMapper();

    @Inject
    private CreateOrUpdateApiDocumentationUseCase createOrUpdateApiDocumentationUseCase;

    @Inject
    private ValidateApiDocumentationUseCase validateApiDocumentationUseCase;

    @Inject
    private PortalPageContentQueryServiceInMemory portalPageContentQueryService;

    @Inject
    private GetApiDocumentationUseCase getApiDocumentationUseCase;

    @BeforeEach
    void givenTheStoredPage() {
        when(getApiDocumentationUseCase.execute(any())).thenReturn(
            new GetApiDocumentationUseCase.Output(aStoredPage(), PortalVisibility.PUBLIC)
        );
    }

    @AfterEach
    void tearDown() {
        reset(createOrUpdateApiDocumentationUseCase, validateApiDocumentationUseCase, getApiDocumentationUseCase, permissionService);
    }

    private static String apiId() {
        return HRIDToUUID.api().context(new ExecutionContext(ORGANIZATION, ENVIRONMENT)).hrid(API_HRID).id();
    }

    /**
     * The page APIM stores for the request: with the visibility APIM resolved, which the request leaves out.
     */
    private static GraviteeMarkdownPageContent aStoredPage() {
        return new GraviteeMarkdownPageContent(
            PortalPageContentId.of("00000000-0000-0000-0000-0000000000c1"),
            ORGANIZATION,
            ENVIRONMENT,
            GraviteeMarkdown.of("# Hello\n\nThis is markdown."),
            new AutomationMetadata(
                AutomationMetadata.ReferenceType.API,
                "pets-api-id",
                "Getting Started",
                Optional.of("/projects/alpha"),
                Optional.of(1)
            )
        );
    }

    @Override
    protected String contextPath() {
        return "/organizations/" + ORGANIZATION + "/environments/" + ENVIRONMENT + "/apis/" + API_HRID + "/documentations";
    }

    @Nested
    class DryRun {

        @Test
        void should_return_populated_state_when_validation_passes() {
            when(validateApiDocumentationUseCase.execute(any())).thenReturn(
                new CreateOrUpdateApiDocumentationUseCase.Output(PortalPageContentId.of("00000000-0000-0000-0000-0000000000c1"), List.of())
            );

            try (
                var response = rootTarget()
                    .queryParam("dryRun", true)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("api-documentation.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
                assertThat(response.getHeaderString(AbstractResource.STORED_STATE_HEADER)).isNull();
                verify(validateApiDocumentationUseCase).execute(any(CreateOrUpdateApiDocumentationUseCase.Input.class));
                verifyNoInteractions(createOrUpdateApiDocumentationUseCase);

                var state = response.readEntity(DocumentationState.class);
                SoftAssertions.assertSoftly(soft -> {
                    soft.assertThat(state.getHrid()).isEqualTo("getting-started");
                    soft.assertThat(state.getName()).isEqualTo("Getting Started");
                    soft.assertThat(state.getType().getValue()).isEqualTo("GRAVITEE_MARKDOWN");
                    soft.assertThat(state.getContent()).contains("Hello");
                    soft.assertThat(state.getLocation()).isEqualTo("/getting-started");
                    soft.assertThat(state.getOrder()).isEqualTo(1);
                    soft.assertThat(state.getApiHrid()).isEqualTo(API_HRID);
                    soft.assertThat(state.getPortalHrid()).isNull();
                    soft.assertThat(state.getEnvironmentId()).isEqualTo(ENVIRONMENT);
                    soft.assertThat(state.getOrganizationId()).isEqualTo(ORGANIZATION);
                    soft.assertThat(state.getId()).isEqualTo("00000000-0000-0000-0000-0000000000c1");
                    soft.assertThat(state.getErrors()).isNull();
                });
            }
        }

        @Test
        void should_return_state_with_errors_when_validation_fails() {
            when(validateApiDocumentationUseCase.execute(any())).thenReturn(
                new CreateOrUpdateApiDocumentationUseCase.Output(
                    PortalPageContentId.of("00000000-0000-0000-0000-0000000000c1"),
                    List.of(Validator.Error.severe("location must start with '/'"))
                )
            );

            try (
                var response = rootTarget()
                    .queryParam("dryRun", true)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("api-documentation.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
                verifyNoInteractions(createOrUpdateApiDocumentationUseCase);

                var state = response.readEntity(DocumentationState.class);
                assertThat(state.getErrors()).isNotNull();
                assertThat(state.getErrors().getSevere()).hasSize(1);
                assertThat(state.getErrors().getSevere().get(0)).contains("location");
            }
        }

        // GKO validates the pages of an API with a dry run before it creates the API
        @Nested
        class OnAnApiThatDoesNotExistYet {

            private final String apiId = HRIDToUUID.api().context(new ExecutionContext(ORGANIZATION, ENVIRONMENT)).hrid(API_HRID).id();

            @BeforeEach
            void setUp() {
                when(apiSearchServiceV4.findRepositoryApiById(any(), eq(apiId))).thenThrow(new ApiNotFoundException(apiId));
                when(validateApiDocumentationUseCase.execute(any())).thenReturn(
                    new CreateOrUpdateApiDocumentationUseCase.Output(
                        PortalPageContentId.of("00000000-0000-0000-0000-0000000000c1"),
                        List.of()
                    )
                );
            }

            @AfterEach
            void tearDown() {
                reset(apiSearchServiceV4, permissionService);
            }

            @Test
            void should_validate_the_documentation_when_the_caller_holds_the_permission() {
                try (var response = dryRun()) {
                    assertThat(response.getStatus()).isEqualTo(200);
                    verify(validateApiDocumentationUseCase).execute(any(CreateOrUpdateApiDocumentationUseCase.Input.class));
                }
            }

            @Test
            void should_return_404_when_the_caller_does_not_hold_the_permission() {
                when(permissionService.hasPermission(any(), eq(API_DOCUMENTATION), eq(apiId), any(RolePermissionAction[].class))).thenThrow(
                    new ApiNotFoundException(apiId)
                );

                try (var response = dryRun()) {
                    assertThat(response.getStatus()).isEqualTo(404);
                    assertThat(response.readEntity(String.class)).contains("hrid.notFound");
                    verifyNoInteractions(validateApiDocumentationUseCase);
                }
            }

            @Test
            void should_return_404_when_the_api_belongs_to_another_environment() {
                apiCrudService.initWith(List.of(Api.builder().id(apiId).environmentId("another-environment").build()));

                try (var response = dryRun()) {
                    assertThat(response.getStatus()).isEqualTo(404);
                    assertThat(response.readEntity(String.class)).contains("hrid.notFound");
                    verifyNoInteractions(validateApiDocumentationUseCase);
                } finally {
                    apiCrudService.reset();
                }
            }

            private Response dryRun() {
                return rootTarget()
                    .queryParam("dryRun", true)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("api-documentation.json")));
            }
        }

        @Test
        void should_return_400_when_hrid_is_missing() {
            try (
                var response = rootTarget()
                    .queryParam("dryRun", true)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("invalid-api-documentation.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(400);
                verifyNoInteractions(validateApiDocumentationUseCase);
                verifyNoInteractions(createOrUpdateApiDocumentationUseCase);
            }
        }

        @Test
        void should_return_400_when_area_is_not_top_navbar() {
            try (
                var response = rootTarget()
                    .queryParam("dryRun", true)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("api-documentation-homepage.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(400);
                verifyNoInteractions(validateApiDocumentationUseCase);
                verifyNoInteractions(createOrUpdateApiDocumentationUseCase);
            }
        }
    }

    @Nested
    class Run {

        @Test
        void should_create_or_update_api_documentation() {
            when(createOrUpdateApiDocumentationUseCase.execute(any())).thenReturn(
                new CreateOrUpdateApiDocumentationUseCase.Output(PortalPageContentId.of("00000000-0000-0000-0000-0000000000c1"), List.of())
            );

            try (
                var response = rootTarget()
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("api-documentation.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
                verify(createOrUpdateApiDocumentationUseCase).execute(any(CreateOrUpdateApiDocumentationUseCase.Input.class));

                var state = response.readEntity(DocumentationState.class);
                SoftAssertions.assertSoftly(soft -> {
                    soft.assertThat(state.getId()).isEqualTo("00000000-0000-0000-0000-0000000000c1");
                    soft.assertThat(state.getHrid()).isEqualTo("getting-started");
                    soft.assertThat(state.getApiHrid()).isEqualTo(API_HRID);
                    soft.assertThat(state.getPortalHrid()).isNull();
                });
            }
        }

        @Test
        void should_answer_the_page_as_stored_which_a_get_reads_back() throws Exception {
            when(createOrUpdateApiDocumentationUseCase.execute(any())).thenReturn(
                new CreateOrUpdateApiDocumentationUseCase.Output(PortalPageContentId.of("00000000-0000-0000-0000-0000000000c1"), List.of())
            );
            String put;
            try (
                var response = rootTarget()
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("api-documentation.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
                assertThat(response.getHeaderString(AbstractResource.STORED_STATE_HEADER)).isEqualTo("true");
                put = response.readEntity(String.class);
            }
            String get;
            try (var response = rootTarget().path("getting-started").request().get()) {
                assertThat(response.getStatus()).isEqualTo(200);
                get = response.readEntity(String.class);
            }

            assertThat(JSON.readTree(put)).isEqualTo(JSON.readTree(get));
            assertThat(JSON.readValue(put, DocumentationState.class).getVisibility()).hasToString("PUBLIC");
        }

        @Test
        void should_answer_the_request_when_the_caller_cannot_read_the_page() {
            when(createOrUpdateApiDocumentationUseCase.execute(any())).thenReturn(
                new CreateOrUpdateApiDocumentationUseCase.Output(PortalPageContentId.of("00000000-0000-0000-0000-0000000000c1"), List.of())
            );
            when(permissionService.hasPermission(any(), eq(API_DOCUMENTATION), eq(apiId()), eq(READ))).thenReturn(false);

            try (
                var response = rootTarget()
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("api-documentation.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
                assertThat(response.getHeaderString(AbstractResource.STORED_STATE_HEADER)).isNull();
                assertThat(response.readEntity(DocumentationState.class).getVisibility()).isNull();
                verifyNoInteractions(getApiDocumentationUseCase);
            }
        }

        @Test
        void should_return_400_when_validation_severe_error_raised() {
            when(createOrUpdateApiDocumentationUseCase.execute(any())).thenThrow(
                new ValidationDomainException("location must start with '/'")
            );

            try (
                var response = rootTarget()
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("api-documentation.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(400);
            }
        }

        @Test
        void should_return_400_when_area_is_not_top_navbar() {
            try (
                var response = rootTarget()
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("api-documentation-homepage.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(400);
                verifyNoInteractions(createOrUpdateApiDocumentationUseCase);
                verifyNoInteractions(validateApiDocumentationUseCase);
            }
        }
    }

    @Nested
    class Authorization {

        private final ExecutionContext executionContext = new ExecutionContext(ORGANIZATION, ENVIRONMENT);
        private final String apiId = HRIDToUUID.api().context(executionContext).hrid(API_HRID).id();
        private final PortalPageContentId documentationId = PortalPageContentId.of(
            HRIDToUUID.apiDocumentation().context(executionContext).api(API_HRID).hrid("getting-started").id()
        );

        @BeforeEach
        void setUp() {
            var output = new CreateOrUpdateApiDocumentationUseCase.Output(documentationId, List.of());
            when(createOrUpdateApiDocumentationUseCase.execute(any())).thenReturn(output);
            when(validateApiDocumentationUseCase.execute(any())).thenReturn(output);
        }

        @AfterEach
        void tearDown() {
            portalPageContentQueryService.reset();
            reset(permissionService);
        }

        @Test
        void should_return_403_when_the_caller_cannot_update_the_existing_documentation() {
            portalPageContentQueryService.initWith(
                List.of(aGraviteeMarkdownPageContent(documentationId, ORGANIZATION, ENVIRONMENT, "# Existing"))
            );
            deny(UPDATE);

            assertThat(put(false)).isEqualTo(403);
            verify(createOrUpdateApiDocumentationUseCase, never()).execute(any());
        }

        @Test
        void should_return_403_on_dry_run_when_the_caller_cannot_update_the_existing_documentation() {
            portalPageContentQueryService.initWith(
                List.of(aGraviteeMarkdownPageContent(documentationId, ORGANIZATION, ENVIRONMENT, "# Existing"))
            );
            deny(UPDATE);

            assertThat(put(true)).isEqualTo(403);
            verify(validateApiDocumentationUseCase, never()).execute(any());
        }

        @Test
        void should_update_the_existing_documentation_with_update_and_no_create() {
            portalPageContentQueryService.initWith(
                List.of(aGraviteeMarkdownPageContent(documentationId, ORGANIZATION, ENVIRONMENT, "# Existing"))
            );
            deny(CREATE);

            assertThat(put(false)).isEqualTo(200);
            verify(createOrUpdateApiDocumentationUseCase).execute(any());
        }

        @Test
        void should_create_a_new_documentation_with_create_and_no_update() {
            deny(UPDATE);

            assertThat(put(false)).isEqualTo(200);
            verify(createOrUpdateApiDocumentationUseCase).execute(any());
        }

        @Test
        void should_return_403_when_the_caller_cannot_create_a_new_documentation() {
            deny(CREATE);

            assertThat(put(false)).isEqualTo(403);
            verify(createOrUpdateApiDocumentationUseCase, never()).execute(any());
        }

        @Test
        void should_authorize_against_the_api_the_import_writes_when_the_api_hrid_is_flagged_as_an_id() {
            portalPageContentQueryService.initWith(
                List.of(aGraviteeMarkdownPageContent(documentationId, ORGANIZATION, ENVIRONMENT, "# Existing"))
            );
            deny(UPDATE);

            assertThat(put(false, true)).isEqualTo(403);
            verify(createOrUpdateApiDocumentationUseCase, never()).execute(any());
        }

        private void deny(RolePermissionAction action) {
            when(permissionService.hasPermission(any(), eq(API_DOCUMENTATION), eq(apiId), eq(action))).thenReturn(false);
        }

        private int put(boolean dryRun) {
            return put(dryRun, false);
        }

        private int put(boolean dryRun, boolean hridContainsApiUUID) {
            try (
                var response = rootTarget()
                    .queryParam("dryRun", dryRun)
                    .queryParam("hridContainsApiUUID", hridContainsApiUUID)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("api-documentation.json")))
            ) {
                return response.getStatus();
            }
        }
    }
}
