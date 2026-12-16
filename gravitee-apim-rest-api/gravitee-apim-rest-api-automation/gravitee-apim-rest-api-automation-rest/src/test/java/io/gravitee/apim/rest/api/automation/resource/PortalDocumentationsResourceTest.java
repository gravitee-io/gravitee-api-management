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
import static io.gravitee.rest.api.model.permissions.RolePermission.ENVIRONMENT_PORTAL;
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
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.gravitee_markdown.GraviteeMarkdown;
import io.gravitee.apim.core.portal.model.PortalArea;
import io.gravitee.apim.core.portal.model.PortalVisibility;
import io.gravitee.apim.core.portal_page.model.AutomationMetadata;
import io.gravitee.apim.core.portal_page.model.GraviteeMarkdownPageContent;
import io.gravitee.apim.core.portal_page.model.PortalPageContentId;
import io.gravitee.apim.core.portal_page.use_case.CreateOrUpdatePortalDocumentationUseCase;
import io.gravitee.apim.core.portal_page.use_case.GetPortalDocumentationUseCase;
import io.gravitee.apim.core.portal_page.use_case.ValidatePortalDocumentationUseCase;
import io.gravitee.apim.core.validation.Validator;
import io.gravitee.apim.rest.api.automation.model.DocumentationState;
import io.gravitee.apim.rest.api.automation.resource.base.AbstractResourceTest;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.HRIDToUUID;
import jakarta.inject.Inject;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.MediaType;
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
class PortalDocumentationsResourceTest extends AbstractResourceTest {

    private static final String PORTAL_HRID = "default-portal";

    private static final ObjectMapper JSON = new ObjectMapper();

    @Inject
    private CreateOrUpdatePortalDocumentationUseCase createOrUpdatePortalDocumentationUseCase;

    @Inject
    private ValidatePortalDocumentationUseCase validatePortalDocumentationUseCase;

    @Inject
    private PortalPageContentQueryServiceInMemory portalPageContentQueryService;

    @Inject
    private GetPortalDocumentationUseCase getPortalDocumentationUseCase;

    @BeforeEach
    void givenTheStoredPage() {
        when(getPortalDocumentationUseCase.execute(any())).thenReturn(
            new GetPortalDocumentationUseCase.Output(aStoredPage(), PortalArea.TOP_NAVBAR, PortalVisibility.PUBLIC)
        );
    }

    @AfterEach
    void tearDown() {
        reset(
            createOrUpdatePortalDocumentationUseCase,
            validatePortalDocumentationUseCase,
            getPortalDocumentationUseCase,
            permissionService
        );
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
                AutomationMetadata.ReferenceType.PORTAL,
                "00000000-0000-0000-0000-0000000000a1",
                "Getting Started",
                Optional.of("/projects/alpha"),
                Optional.of(1)
            )
        );
    }

    @Override
    protected String contextPath() {
        return "/organizations/" + ORGANIZATION + "/environments/" + ENVIRONMENT + "/portals/" + PORTAL_HRID + "/documentations";
    }

    @Nested
    class DryRun {

        @Test
        void should_return_populated_state_when_validation_passes() {
            when(validatePortalDocumentationUseCase.execute(any())).thenReturn(
                new CreateOrUpdatePortalDocumentationUseCase.Output(
                    PortalPageContentId.of("00000000-0000-0000-0000-0000000000c1"),
                    List.of()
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
                assertThat(response.getHeaderString(AbstractResource.STORED_STATE_HEADER)).isNull();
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
                    List.of(Validator.Error.severe("location must start with '/'"))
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
    }

    @Nested
    class Run {

        @Test
        void should_create_or_update_portal_documentation() {
            when(createOrUpdatePortalDocumentationUseCase.execute(any())).thenReturn(
                new CreateOrUpdatePortalDocumentationUseCase.Output(
                    PortalPageContentId.of("00000000-0000-0000-0000-0000000000c1"),
                    List.of()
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
        void should_answer_the_page_as_stored_which_a_get_reads_back() throws Exception {
            when(createOrUpdatePortalDocumentationUseCase.execute(any())).thenReturn(
                new CreateOrUpdatePortalDocumentationUseCase.Output(
                    PortalPageContentId.of("00000000-0000-0000-0000-0000000000c1"),
                    List.of()
                )
            );
            String put;
            try (
                var response = rootTarget()
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("portal-documentation.json")))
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
            when(createOrUpdatePortalDocumentationUseCase.execute(any())).thenReturn(
                new CreateOrUpdatePortalDocumentationUseCase.Output(
                    PortalPageContentId.of("00000000-0000-0000-0000-0000000000c1"),
                    List.of()
                )
            );
            when(permissionService.hasPermission(any(), eq(ENVIRONMENT_PORTAL), eq(ENVIRONMENT), eq(READ))).thenReturn(false);

            try (
                var response = rootTarget()
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("portal-documentation.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
                assertThat(response.getHeaderString(AbstractResource.STORED_STATE_HEADER)).isNull();
                assertThat(response.readEntity(DocumentationState.class).getVisibility()).isNull();
                verifyNoInteractions(getPortalDocumentationUseCase);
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
            var output = new CreateOrUpdatePortalDocumentationUseCase.Output(documentationId, List.of());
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
