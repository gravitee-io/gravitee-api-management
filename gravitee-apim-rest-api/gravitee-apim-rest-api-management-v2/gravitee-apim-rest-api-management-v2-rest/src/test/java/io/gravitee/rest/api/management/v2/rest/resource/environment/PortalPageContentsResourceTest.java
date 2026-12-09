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
package io.gravitee.rest.api.management.v2.rest.resource.environment;

import static assertions.MAPIAssertions.assertThat;
import static fixtures.core.model.PortalPageContentFixtures.CONTENT_ID;
import static io.gravitee.common.http.HttpStatusCode.BAD_REQUEST_400;
import static io.gravitee.common.http.HttpStatusCode.FORBIDDEN_403;
import static io.gravitee.common.http.HttpStatusCode.NOT_FOUND_404;
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

import fixtures.core.model.PortalNavigationItemFixtures;
import fixtures.core.model.PortalPageContentFixtures;
import inmemory.PortalNavigationItemsQueryServiceInMemory;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationAccessDomainService;
import io.gravitee.apim.core.portal_page.model.OpenApiPageContent;
import io.gravitee.apim.core.portal_page.model.PortalPageContentId;
import io.gravitee.apim.core.portal_page.model.RedocConfiguration;
import io.gravitee.apim.core.portal_page.use_case.GetPortalPageContentUseCase;
import io.gravitee.rest.api.model.EnvironmentEntity;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.EnvironmentService;
import io.gravitee.rest.api.service.common.GraviteeContext;
import jakarta.inject.Inject;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.client.WebTarget;
import jakarta.ws.rs.core.Response;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * @author GraviteeSource Team
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class PortalPageContentsResourceTest extends AbstractPortalNavigationResourceTest {

    private static final String ENVIRONMENT = "environment-id";
    private static final String ENVIRONMENT_HRID = "environment-hrid";
    private static final String FOREIGN_CONTENT = "Content from another tenant";

    @Inject
    private PortalNavigationAccessDomainService accessService;

    @Inject
    private GetPortalPageContentUseCase getPortalPageContentUseCase;

    @Inject
    private EnvironmentService environmentService;

    @Inject
    private PortalNavigationItemsQueryServiceInMemory portalNavigationItemsQueryService;

    private WebTarget target;

    @Override
    protected String contextPath() {
        return "/environments/" + ENVIRONMENT_HRID + "/portal-page-contents";
    }

    @BeforeEach
    public void setUp() {
        target = rootTarget();

        EnvironmentEntity environmentEntity = EnvironmentEntity.builder().id(ENVIRONMENT).organizationId(ORGANIZATION).build();
        when(environmentService.findById(ENVIRONMENT)).thenReturn(environmentEntity);
        when(environmentService.findByOrgAndIdOrHrid(ORGANIZATION, ENVIRONMENT)).thenReturn(environmentEntity);
        when(environmentService.findByOrgAndIdOrHrid(ORGANIZATION, ENVIRONMENT_HRID)).thenReturn(environmentEntity);

        GraviteeContext.setCurrentEnvironment(ENVIRONMENT);
        GraviteeContext.setCurrentOrganization(ORGANIZATION);

        var page = PortalNavigationItemFixtures.aPage(
            PortalNavigationItemFixtures.PAGE_ID,
            "Page",
            null,
            PortalPageContentId.of(CONTENT_ID)
        )
            .toBuilder()
            .organizationId(ORGANIZATION)
            .environmentId(ENVIRONMENT)
            .build();
        portalNavigationItemsQueryService.initWith(List.of(page));
        portalPageContentQueryService.initWith(PortalPageContentFixtures.samplePortalPageContents());
        portalPageContentCrudService.initWith(PortalPageContentFixtures.samplePortalPageContents());
        reset(getPortalPageContentUseCase);
        var useCase = new GetPortalPageContentUseCase(accessService);
        when(getPortalPageContentUseCase.execute(any())).thenAnswer(invocation -> useCase.execute(invocation.getArgument(0)));
    }

    @AfterEach
    public void tearDown() {
        GraviteeContext.cleanContext();
        portalPageContentQueryService.reset();
        portalPageContentCrudService.reset();
        portalNavigationItemsQueryService.reset();
        reset(getPortalPageContentUseCase);
    }

    @Test
    void should_return_portal_page_content() {
        // Given
        var content = PortalPageContentFixtures.aGraviteeMarkdownPageContent(
            PortalPageContentId.of(CONTENT_ID),
            ORGANIZATION,
            ENVIRONMENT,
            PortalPageContentFixtures.CONTENT
        );

        portalPageContentQueryService.initWith(List.of(content));

        when(
            permissionService.hasPermission(
                GraviteeContext.getExecutionContext(),
                RolePermission.ENVIRONMENT_DOCUMENTATION,
                ENVIRONMENT,
                RolePermissionAction.READ
            )
        ).thenReturn(true);

        // When
        Response response = target.path(CONTENT_ID).request().get();

        // Then
        assertThat(response)
            .hasStatus(OK_200)
            .asEntity(io.gravitee.rest.api.management.v2.rest.model.PortalPageContent.class)
            .isNotNull()
            .satisfies(result -> {
                assertThat(result.getId()).isEqualTo(CONTENT_ID);
                assertThat(result.getContent()).isEqualTo(PortalPageContentFixtures.CONTENT);
                assertThat(result.getType()).isEqualTo(
                    io.gravitee.rest.api.management.v2.rest.model.PortalPageContentType.GRAVITEE_MARKDOWN
                );
            });
    }

    @Test
    void should_return_404_when_content_belongs_to_another_environment() {
        assertContentIsNotAccessible(ORGANIZATION, "other-environment");
    }

    @Test
    void should_return_404_when_content_belongs_to_another_organization() {
        assertContentIsNotAccessible("other-organization", ENVIRONMENT);
    }

    @Test
    void should_return_404_when_content_does_not_exist() {
        grantContentReadPermission();
        portalPageContentQueryService.reset();

        try (Response response = target.path(CONTENT_ID).request().get()) {
            assertThat(response).hasStatus(NOT_FOUND_404);
            assertThat(response.readEntity(String.class)).doesNotContain(FOREIGN_CONTENT);
        }
    }

    private void assertContentIsNotAccessible(String organizationId, String environmentId) {
        grantContentReadPermission();
        var content = PortalPageContentFixtures.aGraviteeMarkdownPageContent(
            PortalPageContentId.of(CONTENT_ID),
            organizationId,
            environmentId,
            FOREIGN_CONTENT
        );
        portalPageContentQueryService.initWith(List.of(content));

        try (Response response = target.path(CONTENT_ID).request().get()) {
            assertThat(response).hasStatus(NOT_FOUND_404);
            assertThat(response.readEntity(String.class)).doesNotContain(FOREIGN_CONTENT);
        }
    }

    private void grantContentReadPermission() {
        when(
            permissionService.hasPermission(
                GraviteeContext.getExecutionContext(),
                RolePermission.ENVIRONMENT_DOCUMENTATION,
                ENVIRONMENT,
                RolePermissionAction.READ
            )
        ).thenReturn(true);
    }

    @Test
    void should_return_403_when_insufficient_permissions() {
        // Given
        when(
            permissionService.hasPermission(
                GraviteeContext.getExecutionContext(),
                RolePermission.ENVIRONMENT_DOCUMENTATION,
                ENVIRONMENT,
                RolePermissionAction.READ
            )
        ).thenReturn(false);

        // When
        Response response = target.path(CONTENT_ID).request().get();

        // Then
        assertThat(response).hasStatus(FORBIDDEN_403);
    }

    @Test
    void should_return_400_when_content_id_has_invalid_format() {
        // Given
        String invalidContentId = "invalid-uuid-format";

        when(
            permissionService.hasPermission(
                GraviteeContext.getExecutionContext(),
                RolePermission.ENVIRONMENT_DOCUMENTATION,
                ENVIRONMENT,
                RolePermissionAction.READ
            )
        ).thenReturn(true);

        // When
        Response response = target.path(invalidContentId).request().get();

        // Then
        assertThat(response).hasStatus(BAD_REQUEST_400);
    }

    @Nested
    class UpdatePortalPageContent {

        @BeforeEach
        void setUp() {
            var content = PortalPageContentFixtures.aGraviteeMarkdownPageContent(
                PortalPageContentId.of(CONTENT_ID),
                ORGANIZATION,
                ENVIRONMENT,
                PortalPageContentFixtures.CONTENT
            );

            portalPageContentCrudService.initWith(List.of(content));
            portalPageContentQueryService.initWith(List.of(content));

            var navigationPage = PortalNavigationItemFixtures.aPage(
                PortalNavigationItemFixtures.PAGE_ID,
                "Test Page",
                null,
                PortalPageContentId.of(CONTENT_ID)
            )
                .toBuilder()
                .organizationId(ORGANIZATION)
                .environmentId(ENVIRONMENT)
                .build();
            portalNavigationItemsQueryService.initWith(List.of(navigationPage));
        }

        @Test
        void should_update_portal_page_content() {
            // Given
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.ENVIRONMENT_DOCUMENTATION,
                    ENVIRONMENT,
                    RolePermissionAction.UPDATE
                )
            ).thenReturn(true);

            var updateRequest = new io.gravitee.rest.api.management.v2.rest.model.UpdatePortalPageContent();
            updateRequest.setContent("Updated content");

            // When
            Response response = target.path(CONTENT_ID).request().put(Entity.json(updateRequest));

            // Then
            assertThat(response)
                .hasStatus(OK_200)
                .asEntity(io.gravitee.rest.api.management.v2.rest.model.PortalPageContent.class)
                .satisfies(result -> {
                    assertThat(result.getId()).isEqualTo(CONTENT_ID);
                    assertThat(result.getContent()).isEqualTo("Updated content");
                });
        }

        @Test
        void should_return_400_when_content_is_empty() {
            // Given
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.ENVIRONMENT_DOCUMENTATION,
                    ENVIRONMENT,
                    RolePermissionAction.UPDATE
                )
            ).thenReturn(true);

            var updateRequest = new io.gravitee.rest.api.management.v2.rest.model.UpdatePortalPageContent();
            updateRequest.setContent(" ");

            // When
            Response response = target.path(CONTENT_ID).request().put(Entity.json(updateRequest));

            // Then
            assertThat(response).hasStatus(BAD_REQUEST_400);
        }

        @Test
        void should_return_400_when_content_is_null() {
            // Given
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.ENVIRONMENT_DOCUMENTATION,
                    ENVIRONMENT,
                    RolePermissionAction.UPDATE
                )
            ).thenReturn(true);

            var updateRequest = new io.gravitee.rest.api.management.v2.rest.model.UpdatePortalPageContent();

            // When
            Response response = target.path(CONTENT_ID).request().put(Entity.json(updateRequest));

            // Then
            assertThat(response).hasStatus(BAD_REQUEST_400);
        }

        @Test
        void should_return_403_when_insufficient_permissions() {
            // Given
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.ENVIRONMENT_DOCUMENTATION,
                    ENVIRONMENT,
                    RolePermissionAction.UPDATE
                )
            ).thenReturn(false);

            var updateRequest = new io.gravitee.rest.api.management.v2.rest.model.UpdatePortalPageContent();
            updateRequest.setContent("Updated content");

            // When
            Response response = target.path(CONTENT_ID).request().put(Entity.json(updateRequest));

            // Then
            assertThat(response).hasStatus(FORBIDDEN_403);
        }
    }

    @Nested
    class UpdatePortalPageContentConfiguration {

        private static final String OPENAPI_CONTENT = "openapi: 3.0.3\ninfo:\n  title: Test";

        @BeforeEach
        void setUp() {
            var content = PortalPageContentFixtures.anOpenApiPageContent(
                PortalPageContentId.of(CONTENT_ID),
                ORGANIZATION,
                ENVIRONMENT,
                OPENAPI_CONTENT,
                new RedocConfiguration()
            );

            portalPageContentCrudService.initWith(List.of(content));
            portalPageContentQueryService.initWith(List.of(content));
        }

        @Test
        void should_update_portal_page_content_configuration_without_changing_content() {
            // Given
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.ENVIRONMENT_DOCUMENTATION,
                    ENVIRONMENT,
                    RolePermissionAction.UPDATE
                )
            ).thenReturn(true);

            var configuration = Map.ofEntries(
                Map.entry("viewer", "SWAGGER"),
                Map.entry("displayOperationId", true),
                Map.entry("docExpansion", "full"),
                Map.entry("enableFiltering", true),
                Map.entry("maxDisplayedTags", 10),
                Map.entry("showCommonExtensions", true),
                Map.entry("showExtensions", true),
                Map.entry("showURL", true),
                Map.entry("tryIt", true),
                Map.entry("disableSyntaxHighlight", true),
                Map.entry("tryItAnonymous", true),
                Map.entry("tryItURL", "https://example.com"),
                Map.entry("usePkce", true),
                Map.entry("entrypointsAsServers", true),
                Map.entry("contextPathAsServerPath", true)
            );

            // When
            Response response = target.path(CONTENT_ID).path("configuration").request().method("PATCH", Entity.json(configuration));

            // Then
            assertThat(response)
                .hasStatus(OK_200)
                .asEntity(io.gravitee.rest.api.management.v2.rest.model.PortalPageContent.class)
                .satisfies(result -> {
                    assertThat(result.getId()).isEqualTo(CONTENT_ID);
                    assertThat(result.getContent()).isEqualTo(OPENAPI_CONTENT);
                    assertThat(result.getConfiguration().getActualInstance()).isInstanceOf(
                        io.gravitee.rest.api.management.v2.rest.model.PortalPageSwaggerConfiguration.class
                    );
                });

            var storedContent = (OpenApiPageContent) portalPageContentCrudService.storage().getFirst();
            assertThat(storedContent.getContent().value()).isEqualTo(OPENAPI_CONTENT);
            assertThat(storedContent.getViewerSettings().viewer()).isEqualTo(
                io.gravitee.apim.core.portal_page.model.OpenApiConfiguration.Viewer.SWAGGER
            );
        }

        @Test
        void should_update_redoc_configuration_with_try_it_url() {
            // Given
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.ENVIRONMENT_DOCUMENTATION,
                    ENVIRONMENT,
                    RolePermissionAction.UPDATE
                )
            ).thenReturn(true);

            var configuration = Map.of("viewer", "REDOC", "tryItURL", "https://redoc.example.com");

            // When
            Response response = target.path(CONTENT_ID).path("configuration").request().method("PATCH", Entity.json(configuration));

            // Then
            assertThat(response)
                .hasStatus(OK_200)
                .asEntity(io.gravitee.rest.api.management.v2.rest.model.PortalPageContent.class)
                .satisfies(result -> {
                    assertThat(result.getId()).isEqualTo(CONTENT_ID);
                    assertThat(result.getContent()).isEqualTo(OPENAPI_CONTENT);
                    assertThat(result.getConfiguration().getActualInstance()).isInstanceOfSatisfying(
                        io.gravitee.rest.api.management.v2.rest.model.PortalPageRedocConfiguration.class,
                        redocConfiguration -> assertThat(redocConfiguration.getTryItURL()).isEqualTo("https://redoc.example.com")
                    );
                });

            var storedContent = (OpenApiPageContent) portalPageContentCrudService.storage().getFirst();
            assertThat(storedContent.getContent().value()).isEqualTo(OPENAPI_CONTENT);
            assertThat(storedContent.getViewerSettings()).isInstanceOfSatisfying(RedocConfiguration.class, redocConfiguration ->
                assertThat(redocConfiguration.tryItUrl()).isEqualTo("https://redoc.example.com")
            );
        }

        @Test
        void should_keep_accepting_a_relative_try_it_url() {
            // Given
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.ENVIRONMENT_DOCUMENTATION,
                    ENVIRONMENT,
                    RolePermissionAction.UPDATE
                )
            ).thenReturn(true);

            var configuration = Map.of("viewer", "REDOC", "tryItURL", "/petstore/v1");

            // When
            Response response = target.path(CONTENT_ID).path("configuration").request().method("PATCH", Entity.json(configuration));

            // Then
            assertThat(response).hasStatus(OK_200);
            var storedContent = (OpenApiPageContent) portalPageContentCrudService.storage().getFirst();
            assertThat(storedContent.getViewerSettings()).isEqualTo(new RedocConfiguration("/petstore/v1"));
        }

        @ParameterizedTest
        @ValueSource(strings = { "{}", "{\"viewer\":\"FOO\"}" })
        void should_return_400_when_viewer_is_missing_or_unknown(String configuration) {
            // Given
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.ENVIRONMENT_DOCUMENTATION,
                    ENVIRONMENT,
                    RolePermissionAction.UPDATE
                )
            ).thenReturn(true);

            // When
            Response response = target.path(CONTENT_ID).path("configuration").request().method("PATCH", Entity.json(configuration));

            // Then
            assertThat(response)
                .hasStatus(BAD_REQUEST_400)
                .asError()
                .satisfies(error -> assertThat(error.getTechnicalCode()).isEqualTo("invalidValue"));
            var storedContent = (OpenApiPageContent) portalPageContentCrudService.storage().getFirst();
            assertThat(storedContent.getViewerSettings()).isEqualTo(new RedocConfiguration());
        }

        @Test
        void should_return_400_when_body_is_empty() {
            // Given
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.ENVIRONMENT_DOCUMENTATION,
                    ENVIRONMENT,
                    RolePermissionAction.UPDATE
                )
            ).thenReturn(true);

            // When
            Response response = target.path(CONTENT_ID).path("configuration").request().method("PATCH", Entity.json(""));

            // Then
            assertThat(response).hasStatus(BAD_REQUEST_400);
            var storedContent = (OpenApiPageContent) portalPageContentCrudService.storage().getFirst();
            assertThat(storedContent.getViewerSettings()).isEqualTo(new RedocConfiguration());
        }

        @Test
        void should_return_403_when_insufficient_permissions() {
            // Given
            when(
                permissionService.hasPermission(
                    GraviteeContext.getExecutionContext(),
                    RolePermission.ENVIRONMENT_DOCUMENTATION,
                    ENVIRONMENT,
                    RolePermissionAction.UPDATE
                )
            ).thenReturn(false);

            var configuration = Map.of("viewer", "REDOC");

            // When
            Response response = target.path(CONTENT_ID).path("configuration").request().method("PATCH", Entity.json(configuration));

            // Then
            assertThat(response).hasStatus(FORBIDDEN_403);
        }
    }
}
