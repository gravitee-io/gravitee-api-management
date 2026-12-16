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

import static io.gravitee.rest.api.model.permissions.RolePermission.API_DOCUMENTATION;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.CREATE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import inmemory.PortalPageContentQueryServiceInMemory;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.gravitee_markdown.GraviteeMarkdown;
import io.gravitee.apim.core.portal.model.PortalVisibility;
import io.gravitee.apim.core.portal_page.exception.PortalLinkNotFoundException;
import io.gravitee.apim.core.portal_page.model.AutomationMetadata;
import io.gravitee.apim.core.portal_page.model.GraviteeMarkdownPageContent;
import io.gravitee.apim.core.portal_page.model.PortalNavigationItemId;
import io.gravitee.apim.core.portal_page.model.PortalPageContentId;
import io.gravitee.apim.core.portal_page.use_case.CreateOrUpdateApiDocumentationUseCase;
import io.gravitee.apim.core.portal_page.use_case.CreateOrUpdateApiLinkUseCase;
import io.gravitee.apim.core.portal_page.use_case.DeleteApiDocumentationUseCase;
import io.gravitee.apim.core.portal_page.use_case.DeleteApiLinkUseCase;
import io.gravitee.apim.core.portal_page.use_case.GetApiDocumentationUseCase;
import io.gravitee.apim.core.portal_page.use_case.GetApiLinkUseCase;
import io.gravitee.apim.core.portal_page.use_case.ValidateApiDocumentationUseCase;
import io.gravitee.apim.core.portal_page.use_case.ValidateApiLinkUseCase;
import io.gravitee.apim.rest.api.automation.resource.base.AbstractResourceTest;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.common.HRIDToUUID;
import io.gravitee.rest.api.service.exceptions.ApiNotFoundException;
import jakarta.inject.Inject;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.MediaType;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * An API created before the Automation API keeps a random id and has no HRID to derive it from: its pages and links name
 * the API by that id, with {@code hridContainsApiUUID=true}.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ApiDocumentationsAndLinksByApiIdResourceTest extends AbstractResourceTest {

    private static final String API_ID = "4210cd97-0d6b-4a3e-8f4c-5c6f0c1d2e3f";
    private static final AuditInfo AUDIT_INFO = AuditInfo.builder().organizationId(ORGANIZATION).environmentId(ENVIRONMENT).build();

    @Inject
    private CreateOrUpdateApiDocumentationUseCase createOrUpdateApiDocumentationUseCase;

    @Inject
    private ValidateApiDocumentationUseCase validateApiDocumentationUseCase;

    @Inject
    private GetApiDocumentationUseCase getApiDocumentationUseCase;

    @Inject
    private DeleteApiDocumentationUseCase deleteApiDocumentationUseCase;

    @Inject
    private PortalPageContentQueryServiceInMemory portalPageContentQueryService;

    @Inject
    private CreateOrUpdateApiLinkUseCase createOrUpdateApiLinkUseCase;

    @Inject
    private ValidateApiLinkUseCase validateApiLinkUseCase;

    @Inject
    private GetApiLinkUseCase getApiLinkUseCase;

    @Inject
    private DeleteApiLinkUseCase deleteApiLinkUseCase;

    @AfterEach
    void tearDown() {
        reset(
            createOrUpdateApiDocumentationUseCase,
            validateApiDocumentationUseCase,
            getApiDocumentationUseCase,
            deleteApiDocumentationUseCase,
            createOrUpdateApiLinkUseCase,
            validateApiLinkUseCase,
            getApiLinkUseCase,
            deleteApiLinkUseCase,
            apiSearchServiceV4,
            permissionService
        );
        portalPageContentQueryService.reset();
    }

    @Override
    protected String contextPath() {
        return "/organizations/" + ORGANIZATION + "/environments/" + ENVIRONMENT + "/apis/" + API_ID;
    }

    @Nested
    class Documentations {

        @Test
        void should_write_the_documentation_on_the_api_with_that_id() {
            when(createOrUpdateApiDocumentationUseCase.execute(any())).thenReturn(
                new CreateOrUpdateApiDocumentationUseCase.Output(PortalPageContentId.of("00000000-0000-0000-0000-0000000000c1"), List.of())
            );
            when(getApiDocumentationUseCase.execute(any())).thenReturn(
                new GetApiDocumentationUseCase.Output(
                    new GraviteeMarkdownPageContent(
                        PortalPageContentId.of("00000000-0000-0000-0000-0000000000c1"),
                        ORGANIZATION,
                        ENVIRONMENT,
                        new GraviteeMarkdown("# Getting started"),
                        new AutomationMetadata(
                            AutomationMetadata.ReferenceType.API,
                            API_ID,
                            "Getting Started",
                            Optional.of("/getting-started"),
                            Optional.of(1)
                        )
                    ),
                    PortalVisibility.PUBLIC
                )
            );

            assertThat(put("documentations", "api-documentation.json", false)).isEqualTo(200);

            var input = ArgumentCaptor.forClass(CreateOrUpdateApiDocumentationUseCase.Input.class);
            verify(createOrUpdateApiDocumentationUseCase).execute(input.capture());
            assertThat(input.getValue().apiId()).isEqualTo(API_ID);
        }

        @Test
        void should_check_the_permission_on_the_api_with_that_id() {
            deny(CREATE);

            assertThat(put("documentations", "api-documentation.json", false)).isEqualTo(403);
            verify(createOrUpdateApiDocumentationUseCase, never()).execute(any());
        }

        @Test
        void should_return_404_on_dry_run_when_no_api_has_that_id() {
            noApiHasThatId();

            assertThat(put("documentations", "api-documentation.json", true)).isEqualTo(404);
            verify(validateApiDocumentationUseCase, never()).execute(any());
        }

        // The API whose hrid is the string API_ID owns a page at the id the same path derives: the API with that id must not
        // reach it
        @Nested
        class OfAnotherApiAtTheSamePath {

            private final String otherApiId = HRIDToUUID.api().context(AUDIT_INFO).hrid(API_ID).id();
            private final PortalPageContentId pageId = PortalPageContentId.of(
                HRIDToUUID.apiDocumentation().context(AUDIT_INFO).api(API_ID).hrid("getting-started").id()
            );

            @BeforeEach
            void storeThePageOfTheOtherApi() {
                portalPageContentQueryService.initWith(
                    List.of(
                        new GraviteeMarkdownPageContent(
                            pageId,
                            ORGANIZATION,
                            ENVIRONMENT,
                            new GraviteeMarkdown("# Not yours"),
                            new AutomationMetadata(
                                AutomationMetadata.ReferenceType.API,
                                otherApiId,
                                "Getting Started",
                                Optional.of("/getting-started"),
                                Optional.of(1)
                            )
                        )
                    )
                );
            }

            @Test
            void should_not_read_it() {
                try (var response = rootTarget("documentations/getting-started").queryParam("hridContainsApiUUID", true).request().get()) {
                    assertThat(response.getStatus()).isEqualTo(404);
                }
                verify(getApiDocumentationUseCase, never()).execute(any());
            }

            @Test
            void should_not_delete_it() {
                try (
                    var response = rootTarget("documentations/getting-started").queryParam("hridContainsApiUUID", true).request().delete()
                ) {
                    assertThat(response.getStatus()).isEqualTo(404);
                }
                verify(deleteApiDocumentationUseCase, never()).execute(any());
            }

            @Test
            void should_not_overwrite_it() {
                assertThat(put("documentations", "api-documentation.json", false)).isEqualTo(404);
                verify(createOrUpdateApiDocumentationUseCase, never()).execute(any());
            }
        }
    }

    @Nested
    class Links {

        private final PortalNavigationItemId linkId = PortalNavigationItemId.forApiLink(AUDIT_INFO, API_ID, "external-docs");

        @Test
        void should_write_the_link_on_the_api_with_that_id() {
            when(createOrUpdateApiLinkUseCase.execute(any())).thenReturn(new CreateOrUpdateApiLinkUseCase.Output(null, List.of()));

            assertThat(put("links", "api-link.json", false)).isEqualTo(200);

            var input = ArgumentCaptor.forClass(CreateOrUpdateApiLinkUseCase.Input.class);
            verify(createOrUpdateApiLinkUseCase).execute(input.capture());
            assertThat(input.getValue().apiId()).isEqualTo(API_ID);
        }

        @Test
        void should_check_the_permission_on_the_api_with_that_id() {
            deny(CREATE);

            assertThat(put("links", "api-link.json", false)).isEqualTo(403);
            verify(createOrUpdateApiLinkUseCase, never()).execute(any());
        }

        @Test
        void should_return_404_on_dry_run_when_no_api_has_that_id() {
            noApiHasThatId();

            assertThat(put("links", "api-link.json", true)).isEqualTo(404);
            verify(validateApiLinkUseCase, never()).execute(any());
        }

        @Test
        void should_read_the_link_of_the_api_with_that_id() {
            when(getApiLinkUseCase.execute(any())).thenThrow(new PortalLinkNotFoundException("external-docs"));

            try (var response = rootTarget("links/external-docs").queryParam("hridContainsApiUUID", true).request().get()) {
                assertThat(response.getStatus()).isEqualTo(404);
            }

            var input = ArgumentCaptor.forClass(GetApiLinkUseCase.Input.class);
            verify(getApiLinkUseCase).execute(input.capture());
            assertThat(input.getValue().linkId()).isEqualTo(linkId);
        }

        @Test
        void should_delete_the_link_of_the_api_with_that_id() {
            try (var response = rootTarget("links/external-docs").queryParam("hridContainsApiUUID", true).request().delete()) {
                assertThat(response.getStatus()).isEqualTo(204);
            }

            var input = ArgumentCaptor.forClass(DeleteApiLinkUseCase.Input.class);
            verify(deleteApiLinkUseCase).execute(input.capture());
            assertThat(input.getValue().linkId()).isEqualTo(linkId);
        }
    }

    private void deny(RolePermissionAction action) {
        when(permissionService.hasPermission(any(), eq(API_DOCUMENTATION), eq(API_ID), eq(action))).thenReturn(false);
    }

    private void noApiHasThatId() {
        when(apiSearchServiceV4.findRepositoryApiById(any(), eq(API_ID))).thenThrow(new ApiNotFoundException(API_ID));
    }

    private int put(String path, String body, boolean dryRun) {
        try (
            var response = rootTarget(path)
                .queryParam("hridContainsApiUUID", true)
                .queryParam("dryRun", dryRun)
                .request()
                .accept(MediaType.APPLICATION_JSON_TYPE)
                .put(Entity.json(readJSON(body)))
        ) {
            return response.getStatus();
        }
    }
}
