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
import static fixtures.core.model.SwaggerUiConfigurationFixtures.aSwaggerUiConfigurationBuilder;
import static io.gravitee.rest.api.model.permissions.RolePermission.ENVIRONMENT_PORTAL;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.CREATE;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.UPDATE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import inmemory.PortalPageContentQueryServiceInMemory;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.portal_page.model.OpenApiConfiguration;
import io.gravitee.apim.core.portal_page.model.PortalPageContentId;
import io.gravitee.apim.core.portal_page.use_case.CreateOrUpdatePortalDocumentationUseCase;
import io.gravitee.apim.core.portal_page.use_case.ValidatePortalDocumentationUseCase;
import io.gravitee.apim.core.validation.Validator;
import io.gravitee.apim.rest.api.automation.model.DocumentationOpenApiConfiguration;
import io.gravitee.apim.rest.api.automation.model.DocumentationState;
import io.gravitee.apim.rest.api.automation.resource.base.AbstractResourceTest;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.HRIDToUUID;
import jakarta.inject.Inject;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.MediaType;
import java.util.List;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class PortalDocumentationsResourceTest extends AbstractResourceTest {

    private static final String PORTAL_HRID = "default-portal";

    @Inject
    private CreateOrUpdatePortalDocumentationUseCase createOrUpdatePortalDocumentationUseCase;

    @Inject
    private ValidatePortalDocumentationUseCase validatePortalDocumentationUseCase;

    @Inject
    private PortalPageContentQueryServiceInMemory portalPageContentQueryService;

    @AfterEach
    void tearDown() {
        reset(createOrUpdatePortalDocumentationUseCase, validatePortalDocumentationUseCase);
    }

    @Override
    protected String contextPath() {
        return "/organizations/" + ORGANIZATION + "/environments/" + ENVIRONMENT + "/portals/" + PORTAL_HRID + "/documentations";
    }

    @Nested
    class DryRun {

        @Test
        void should_return_400_when_the_viewer_is_unknown() {
            try (
                var response = rootTarget()
                    .queryParam("dryRun", true)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("portal-documentation-unknown-viewer.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(400);
                assertThat(response.readEntity(String.class))
                    .contains("configuration.openapi.viewer")
                    .contains("Unexpected value 'RAPIDOC'");
                verifyNoInteractions(validatePortalDocumentationUseCase);
                verifyNoInteractions(createOrUpdatePortalDocumentationUseCase);
            }
        }

        @Test
        void should_return_400_when_doc_expansion_is_unknown() {
            try (
                var response = rootTarget()
                    .queryParam("dryRun", true)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("portal-documentation-unknown-doc-expansion.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(400);
                assertThat(response.readEntity(String.class))
                    .contains("configuration.openapi.swagger.docExpansion")
                    .contains("Unexpected value 'all'");
                verifyNoInteractions(validatePortalDocumentationUseCase);
                verifyNoInteractions(createOrUpdatePortalDocumentationUseCase);
            }
        }

        @Test
        void should_return_400_when_the_viewer_is_missing() {
            try (
                var response = rootTarget()
                    .queryParam("dryRun", true)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("portal-documentation-missing-viewer.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(400);
                assertThat(response.readEntity(String.class)).contains("configuration.openapi.viewer").contains("must not be null");
                verifyNoInteractions(validatePortalDocumentationUseCase);
                verifyNoInteractions(createOrUpdatePortalDocumentationUseCase);
            }
        }

        @Test
        void should_return_populated_state_when_validation_passes() {
            when(validatePortalDocumentationUseCase.execute(any())).thenReturn(
                new CreateOrUpdatePortalDocumentationUseCase.Output(
                    PortalPageContentId.of("00000000-0000-0000-0000-0000000000c1"),
                    List.of(),
                    null
                )
            );

            try (
                var response = rootTarget()
                    .queryParam("dryRun", true)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("portal-documentation.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
                verify(validatePortalDocumentationUseCase).execute(any(CreateOrUpdatePortalDocumentationUseCase.Input.class));
                verifyNoInteractions(createOrUpdatePortalDocumentationUseCase);

                var state = response.readEntity(DocumentationState.class);
                SoftAssertions.assertSoftly(soft -> {
                    soft.assertThat(state.getHrid()).isEqualTo("getting-started");
                    soft.assertThat(state.getName()).isEqualTo("Getting Started");
                    soft.assertThat(state.getType().getValue()).isEqualTo("GRAVITEE_MARKDOWN");
                    soft.assertThat(state.getContent()).contains("Hello");
                    soft.assertThat(state.getLocation()).isEqualTo("/projects/alpha");
                    soft.assertThat(state.getOrder()).isEqualTo(1);
                    soft.assertThat(state.getPortalHrid()).isEqualTo(PORTAL_HRID);
                    soft.assertThat(state.getApiHrid()).isNull();
                    soft.assertThat(state.getEnvironmentId()).isEqualTo(ENVIRONMENT);
                    soft.assertThat(state.getOrganizationId()).isEqualTo(ORGANIZATION);
                    soft.assertThat(state.getId()).isEqualTo("00000000-0000-0000-0000-0000000000c1");
                    soft.assertThat(state.getErrors()).isNull();
                });
            }
        }

        @Test
        void should_return_state_with_errors_when_validation_fails() {
            when(validatePortalDocumentationUseCase.execute(any())).thenReturn(
                new CreateOrUpdatePortalDocumentationUseCase.Output(
                    PortalPageContentId.of("00000000-0000-0000-0000-0000000000c1"),
                    List.of(Validator.Error.severe("location must start with '/'")),
                    null
                )
            );

            try (
                var response = rootTarget()
                    .queryParam("dryRun", true)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("portal-documentation.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
                verifyNoInteractions(createOrUpdatePortalDocumentationUseCase);

                var state = response.readEntity(DocumentationState.class);
                assertThat(state.getErrors()).isNotNull();
                assertThat(state.getErrors().getSevere()).hasSize(1);
                assertThat(state.getErrors().getSevere().get(0)).contains("location");
            }
        }

        @Test
        void should_return_400_when_hrid_is_missing() {
            try (
                var response = rootTarget()
                    .queryParam("dryRun", true)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("invalid-portal-documentation.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(400);
                verifyNoInteractions(validatePortalDocumentationUseCase);
                verifyNoInteractions(createOrUpdatePortalDocumentationUseCase);
            }
        }

        @Test
        void should_answer_with_the_stored_configuration_on_a_dry_run() {
            when(validatePortalDocumentationUseCase.execute(any())).thenReturn(
                new CreateOrUpdatePortalDocumentationUseCase.Output(
                    PortalPageContentId.of("00000000-0000-0000-0000-0000000000c1"),
                    List.of(),
                    aSwaggerUiConfigurationBuilder()
                        .docExpansion("list")
                        .maxDisplayedTags(5)
                        .tryIt(true)
                        .tryItUrl("https://api.example.com")
                        .build()
                )
            );

            try (
                var response = rootTarget()
                    .queryParam("dryRun", true)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("portal-documentation.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
                var state = response.readEntity(DocumentationState.class);
                SoftAssertions.assertSoftly(soft -> {
                    soft
                        .assertThat(state.getConfiguration().getOpenapi().getViewer())
                        .isEqualTo(DocumentationOpenApiConfiguration.ViewerEnum.SWAGGER);
                    soft.assertThat(state.getConfiguration().getOpenapi().getTryItURL()).isEqualTo("https://api.example.com");
                    soft.assertThat(state.getConfiguration().getOpenapi().getSwagger().getMaxDisplayedTags()).isEqualTo(5);
                    soft.assertThat(state.getConfiguration().getOpenapi().getSwagger().getDocExpansion().getValue()).isEqualTo("list");
                });
            }
        }
    }

    @Nested
    class Run {

        @Test
        void should_return_400_when_the_viewer_is_unknown() {
            try (
                var response = rootTarget()
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("portal-documentation-unknown-viewer.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(400);
                assertThat(response.readEntity(String.class))
                    .contains("configuration.openapi.viewer")
                    .contains("Unexpected value 'RAPIDOC'");
                verifyNoInteractions(validatePortalDocumentationUseCase);
                verifyNoInteractions(createOrUpdatePortalDocumentationUseCase);
            }
        }

        @Test
        void should_return_400_when_doc_expansion_is_unknown() {
            try (
                var response = rootTarget()
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("portal-documentation-unknown-doc-expansion.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(400);
                assertThat(response.readEntity(String.class))
                    .contains("configuration.openapi.swagger.docExpansion")
                    .contains("Unexpected value 'all'");
                verifyNoInteractions(validatePortalDocumentationUseCase);
                verifyNoInteractions(createOrUpdatePortalDocumentationUseCase);
            }
        }

        @Test
        void should_return_400_when_the_viewer_is_missing() {
            try (
                var response = rootTarget()
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("portal-documentation-missing-viewer.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(400);
                assertThat(response.readEntity(String.class)).contains("configuration.openapi.viewer").contains("must not be null");
                verifyNoInteractions(validatePortalDocumentationUseCase);
                verifyNoInteractions(createOrUpdatePortalDocumentationUseCase);
            }
        }

        @Test
        void should_create_or_update_portal_documentation() {
            when(createOrUpdatePortalDocumentationUseCase.execute(any())).thenReturn(
                new CreateOrUpdatePortalDocumentationUseCase.Output(
                    PortalPageContentId.of("00000000-0000-0000-0000-0000000000c1"),
                    List.of(),
                    null
                )
            );

            try (
                var response = rootTarget()
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("portal-documentation.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
                verify(createOrUpdatePortalDocumentationUseCase).execute(any(CreateOrUpdatePortalDocumentationUseCase.Input.class));

                var state = response.readEntity(DocumentationState.class);
                SoftAssertions.assertSoftly(soft -> {
                    soft.assertThat(state.getId()).isEqualTo("00000000-0000-0000-0000-0000000000c1");
                    soft.assertThat(state.getHrid()).isEqualTo("getting-started");
                    soft.assertThat(state.getPortalHrid()).isEqualTo(PORTAL_HRID);
                    soft.assertThat(state.getApiHrid()).isNull();
                });
            }
        }

        @Test
        void should_return_400_when_validation_severe_error_raised() {
            when(createOrUpdatePortalDocumentationUseCase.execute(any())).thenThrow(
                new ValidationDomainException("location must start with '/'")
            );

            try (
                var response = rootTarget()
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("portal-documentation.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(400);
            }
        }

        @Test
        void should_pass_a_swagger_block_declared_with_the_redoc_viewer_to_the_use_case() {
            when(createOrUpdatePortalDocumentationUseCase.execute(any())).thenReturn(
                new CreateOrUpdatePortalDocumentationUseCase.Output(
                    PortalPageContentId.of("00000000-0000-0000-0000-0000000000c1"),
                    List.of(),
                    null
                )
            );

            try (
                var response = rootTarget()
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("portal-documentation-redoc-with-swagger.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
            }

            var input = ArgumentCaptor.forClass(CreateOrUpdatePortalDocumentationUseCase.Input.class);
            verify(createOrUpdatePortalDocumentationUseCase).execute(input.capture());
            assertThat(input.getValue().configuration().viewer()).isEqualTo(OpenApiConfiguration.Viewer.REDOC);
            assertThat(input.getValue().configuration().declaresSwaggerSettings()).isTrue();
        }

        @Test
        void should_carry_the_declared_swagger_settings_to_the_write() {
            when(createOrUpdatePortalDocumentationUseCase.execute(any())).thenReturn(
                new CreateOrUpdatePortalDocumentationUseCase.Output(
                    PortalPageContentId.of("00000000-0000-0000-0000-0000000000c1"),
                    List.of(),
                    null
                )
            );

            try (
                var response = rootTarget()
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("portal-documentation-swagger.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
            }

            var input = ArgumentCaptor.forClass(CreateOrUpdatePortalDocumentationUseCase.Input.class);
            verify(createOrUpdatePortalDocumentationUseCase).execute(input.capture());
            assertThat(input.getValue().configuration().stored()).isEqualTo(
                aSwaggerUiConfigurationBuilder()
                    .docExpansion("list")
                    .maxDisplayedTags(5)
                    .tryIt(true)
                    .tryItUrl("https://api.example.com")
                    .build()
            );
        }

        @Test
        void should_leave_the_configuration_undeclared_when_the_spec_carries_none() {
            when(createOrUpdatePortalDocumentationUseCase.execute(any())).thenReturn(
                new CreateOrUpdatePortalDocumentationUseCase.Output(
                    PortalPageContentId.of("00000000-0000-0000-0000-0000000000c1"),
                    List.of(),
                    null
                )
            );

            try (
                var response = rootTarget()
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("portal-documentation.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
            }

            var input = ArgumentCaptor.forClass(CreateOrUpdatePortalDocumentationUseCase.Input.class);
            verify(createOrUpdatePortalDocumentationUseCase).execute(input.capture());
            assertThat(input.getValue().configuration()).isNull();
        }

        @Test
        void should_answer_with_the_stored_configuration_when_the_spec_declares_none() {
            when(createOrUpdatePortalDocumentationUseCase.execute(any())).thenReturn(
                new CreateOrUpdatePortalDocumentationUseCase.Output(
                    PortalPageContentId.of("00000000-0000-0000-0000-0000000000c1"),
                    List.of(),
                    aSwaggerUiConfigurationBuilder()
                        .docExpansion("list")
                        .maxDisplayedTags(5)
                        .tryIt(true)
                        .tryItUrl("https://api.example.com")
                        .build()
                )
            );

            try (
                var response = rootTarget()
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("portal-documentation.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
                var state = response.readEntity(DocumentationState.class);
                SoftAssertions.assertSoftly(soft -> {
                    soft
                        .assertThat(state.getConfiguration().getOpenapi().getViewer())
                        .isEqualTo(DocumentationOpenApiConfiguration.ViewerEnum.SWAGGER);
                    soft.assertThat(state.getConfiguration().getOpenapi().getTryItURL()).isEqualTo("https://api.example.com");
                    soft.assertThat(state.getConfiguration().getOpenapi().getSwagger().getMaxDisplayedTags()).isEqualTo(5);
                    soft.assertThat(state.getConfiguration().getOpenapi().getSwagger().getDocExpansion().getValue()).isEqualTo("list");
                });
            }
        }
    }

    @Nested
    class Authorization {

        private final PortalPageContentId documentationId = PortalPageContentId.of(
            HRIDToUUID.portalDocumentation()
                .context(new ExecutionContext(ORGANIZATION, ENVIRONMENT))
                .portal(PORTAL_HRID)
                .hrid("getting-started")
                .id()
        );

        @BeforeEach
        void setUp() {
            var output = new CreateOrUpdatePortalDocumentationUseCase.Output(documentationId, List.of(), null);
            when(createOrUpdatePortalDocumentationUseCase.execute(any())).thenReturn(output);
            when(validatePortalDocumentationUseCase.execute(any())).thenReturn(output);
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
            verify(createOrUpdatePortalDocumentationUseCase, never()).execute(any());
        }

        @Test
        void should_return_403_on_dry_run_when_the_caller_cannot_update_the_existing_documentation() {
            portalPageContentQueryService.initWith(
                List.of(aGraviteeMarkdownPageContent(documentationId, ORGANIZATION, ENVIRONMENT, "# Existing"))
            );
            deny(UPDATE);

            assertThat(put(true)).isEqualTo(403);
            verify(validatePortalDocumentationUseCase, never()).execute(any());
        }

        @Test
        void should_update_the_existing_documentation_with_update_and_no_create() {
            portalPageContentQueryService.initWith(
                List.of(aGraviteeMarkdownPageContent(documentationId, ORGANIZATION, ENVIRONMENT, "# Existing"))
            );
            deny(CREATE);

            assertThat(put(false)).isEqualTo(200);
            verify(createOrUpdatePortalDocumentationUseCase).execute(any());
        }

        @Test
        void should_create_a_new_documentation_with_create_and_no_update() {
            deny(UPDATE);

            assertThat(put(false)).isEqualTo(200);
            verify(createOrUpdatePortalDocumentationUseCase).execute(any());
        }

        @Test
        void should_return_403_when_the_caller_cannot_create_a_new_documentation() {
            deny(CREATE);

            assertThat(put(false)).isEqualTo(403);
            verify(createOrUpdatePortalDocumentationUseCase, never()).execute(any());
        }

        private void deny(RolePermissionAction action) {
            when(permissionService.hasPermission(any(), eq(ENVIRONMENT_PORTAL), eq(ENVIRONMENT), eq(action))).thenReturn(false);
        }

        private int put(boolean dryRun) {
            try (
                var response = rootTarget()
                    .queryParam("dryRun", dryRun)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("portal-documentation.json")))
            ) {
                return response.getStatus();
            }
        }
    }
}
