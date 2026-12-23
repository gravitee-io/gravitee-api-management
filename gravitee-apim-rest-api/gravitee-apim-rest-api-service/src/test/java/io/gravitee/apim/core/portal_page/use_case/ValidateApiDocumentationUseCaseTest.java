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
package io.gravitee.apim.core.portal_page.use_case;

import static fixtures.core.model.SwaggerUiConfigurationFixtures.aSwaggerSettingsBuilder;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import inmemory.ApiCrudServiceInMemory;
import inmemory.ApiProductQueryServiceInMemory;
import inmemory.PortalNavigationItemSourceDomainServiceInMemory;
import inmemory.PortalNavigationItemsCrudServiceInMemory;
import inmemory.PortalNavigationItemsQueryServiceInMemory;
import inmemory.PortalPageContentCrudServiceInMemory;
import inmemory.PortalPageContentQueryServiceInMemory;
import io.gravitee.apim.core.api.service_provider.ApiTemplateModelProvider;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.environment.service_provider.EnvironmentTemplateModelProvider;
import io.gravitee.apim.core.gravitee_markdown.GraviteeMarkdownValidator;
import io.gravitee.apim.core.portal.model.PortalArea;
import io.gravitee.apim.core.portal.model.PortalVisibility;
import io.gravitee.apim.core.portal_page.domain_service.ApiDocumentationSyncDomainService;
import io.gravitee.apim.core.portal_page.domain_service.GraviteePortalPageContentValidatorService;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationEnclosingApiDomainService;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationItemValidatorService;
import io.gravitee.apim.core.portal_page.domain_service.PortalPageContentValidatorService;
import io.gravitee.apim.core.portal_page.domain_service.ValidateApiDocumentationDomainService;
import io.gravitee.apim.core.portal_page.domain_service.ValidateApiDocumentationWriteDomainService;
import io.gravitee.apim.core.portal_page.exception.ParentTypeMismatchException;
import io.gravitee.apim.core.portal_page.exception.PortalPageContentTemplateException;
import io.gravitee.apim.core.portal_page.model.DeclaredOpenApiConfiguration;
import io.gravitee.apim.core.portal_page.model.NavigationItemReference;
import io.gravitee.apim.core.portal_page.model.OpenApiConfiguration;
import io.gravitee.apim.core.portal_page.model.PortalNavigationItemId;
import io.gravitee.apim.core.portal_page.model.PortalNavigationPage;
import io.gravitee.apim.core.portal_page.model.PortalPageContentId;
import io.gravitee.apim.core.portal_page.model.PortalPageContentType;
import io.gravitee.apim.core.portal_page.model.RedocConfiguration;
import io.gravitee.apim.core.portal_page.service_provider.PortalNavigationTemplatingService;
import io.gravitee.apim.core.validation.Validator;
import io.gravitee.rest.api.service.common.HRIDToUUID;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ValidateApiDocumentationUseCaseTest {

    private static final AuditInfo AUDIT_INFO = AuditInfo.builder()
        .organizationId("organization-id")
        .environmentId("environment-id")
        .actor(AuditActor.builder().userId("user-id").build())
        .build();
    private static final String API_HRID = "pets-api";
    private static final String DOC_HRID = "getting-started";
    private static final String API_ID = HRIDToUUID.api().context(AUDIT_INFO).hrid(API_HRID).id();
    private static final PortalPageContentId DOC_ID = PortalPageContentId.of(
        HRIDToUUID.apiDocumentation().context(AUDIT_INFO).api(API_HRID).hrid(DOC_HRID).id()
    );

    private final PortalNavigationItemsCrudServiceInMemory navCrudService = new PortalNavigationItemsCrudServiceInMemory();
    private final PortalNavigationItemsQueryServiceInMemory navQueryService = new PortalNavigationItemsQueryServiceInMemory(
        navCrudService.storage()
    );
    private final PortalPageContentCrudServiceInMemory contentCrudService = new PortalPageContentCrudServiceInMemory();
    private final PortalNavigationTemplatingService templatingService = mock(PortalNavigationTemplatingService.class);
    private CreateOrUpdateApiDocumentationUseCase write;
    private ValidateApiDocumentationUseCase useCase;

    @BeforeEach
    void setUp() {
        var syncDomainService = new ApiDocumentationSyncDomainService(
            navCrudService,
            navQueryService,
            new PortalNavigationItemValidatorService(
                navQueryService,
                new PortalPageContentQueryServiceInMemory(),
                new ApiProductQueryServiceInMemory(),
                new PortalNavigationItemSourceDomainServiceInMemory(),
                new ApiCrudServiceInMemory()
            )
        );
        var contentValidator = new GraviteePortalPageContentValidatorService(
            new GraviteeMarkdownValidator(),
            navQueryService,
            mock(PortalNavigationEnclosingApiDomainService.class),
            templatingService,
            mock(ApiTemplateModelProvider.class),
            mock(EnvironmentTemplateModelProvider.class)
        );
        var writeValidator = new ValidateApiDocumentationWriteDomainService(
            new ValidateApiDocumentationDomainService(),
            PortalPageContentQueryServiceInMemory.sharing(contentCrudService.storage()),
            new PortalPageContentValidatorService(List.of(contentValidator)),
            syncDomainService
        );
        write = new CreateOrUpdateApiDocumentationUseCase(writeValidator, contentCrudService, syncDomainService);
        useCase = new ValidateApiDocumentationUseCase(writeValidator);
    }

    @Nested
    class WhatTheWriteRefuses {

        @Test
        void should_report_blank_content_on_an_update() {
            write.execute(input("Getting Started", PortalPageContentType.GRAVITEE_MARKDOWN, "# Hello", "/getting-started", 1));

            assertReportsTheWriteRefusal(
                input("Getting Started", PortalPageContentType.GRAVITEE_MARKDOWN, "   ", "/getting-started", 1),
                "Content must not be null or empty"
            );
        }

        @Test
        void should_report_a_template_value_the_page_cannot_render() {
            write.execute(input("Getting Started", PortalPageContentType.GRAVITEE_MARKDOWN, "# Hello", "/getting-started", 1));
            when(templatingService.renderGraviteeMarkdown(any())).thenThrow(
                new PortalPageContentTemplateException("Invalid expression or value is missing for drp")
            );

            assertReportsTheWriteRefusal(
                input("Getting Started", PortalPageContentType.GRAVITEE_MARKDOWN, "${drp.missing}", "/getting-started", 1),
                "Invalid expression or value is missing for drp"
            );
        }

        @Test
        void should_report_a_configuration_declared_on_a_page_that_is_not_openapi() {
            assertReportsTheWriteRefusal(
                configuredInput(PortalPageContentType.GRAVITEE_MARKDOWN, "# Hello", declaredRedoc()),
                "configuration.openapi is only supported on an OPENAPI page (was: GRAVITEE_MARKDOWN)"
            );
        }

        @Test
        void should_report_a_try_it_url_declared_together_with_entrypoints_as_servers() {
            assertReportsTheWriteRefusal(
                configuredInput(PortalPageContentType.OPENAPI, "openapi: 3.0.0", swaggerServingEntrypoints()),
                "configuration.openapi.tryItURL must be empty when configuration.openapi.swagger.entrypointsAsServers is true"
            );
        }

        @Test
        void should_report_a_swagger_block_declared_with_the_redoc_viewer() {
            assertReportsTheWriteRefusal(
                configuredInput(PortalPageContentType.OPENAPI, "openapi: 3.0.0", redocWithSwaggerSettings()),
                "configuration.openapi.swagger is not accepted with configuration.openapi.viewer REDOC: remove it to use the REDOC viewer"
            );
        }

        private void assertReportsTheWriteRefusal(CreateOrUpdateApiDocumentationUseCase.Input input, String expectedInMessage) {
            var storedContent = List.copyOf(contentCrudService.storage());
            var storedNavigation = List.copyOf(navCrudService.storage());

            var output = useCase.execute(input);

            assertThat(contentCrudService.storage()).containsExactlyInAnyOrderElementsOf(storedContent);
            assertThat(navCrudService.storage()).containsExactlyInAnyOrderElementsOf(storedNavigation);
            var refusal = catchThrowable(() -> write.execute(input));
            assertThat(refusal).hasMessageContaining(expectedInMessage);
            assertThat(output.errors())
                .singleElement()
                .satisfies(error -> {
                    assertThat(error.isSevere()).isTrue();
                    assertThat(error.getMessage()).isEqualTo(refusal.getMessage());
                });
        }
    }

    @Test
    void should_return_documentation_id_and_no_errors_for_well_formed_input() {
        var output = useCase.execute(input("Getting Started", PortalPageContentType.GRAVITEE_MARKDOWN, "# Hello", "/getting-started", 1));

        assertThat(output.id()).isEqualTo(DOC_ID);
        assertThat(output.errors()).isEmpty();
    }

    @Test
    void should_not_block_when_referenced_api_does_not_exist() {
        var output = useCase.execute(input("Getting Started", PortalPageContentType.GRAVITEE_MARKDOWN, "# Hello", "/getting-started", 1));

        assertThat(output.errors()).isEmpty();
    }

    @Test
    void should_surface_location_format_error() {
        var output = useCase.execute(input("Getting Started", PortalPageContentType.GRAVITEE_MARKDOWN, "# Hello", "getting-started", 1));

        assertThat(output.errors()).isNotEmpty();
        assertThat(output.errors())
            .extracting(Validator.Error::getMessage)
            .anyMatch(m -> m.contains("location"));
    }

    @Test
    void should_surface_blank_name_error() {
        var output = useCase.execute(input("  ", PortalPageContentType.GRAVITEE_MARKDOWN, "# Hello", "/getting-started", 1));

        assertThat(output.errors())
            .extracting(Validator.Error::getMessage)
            .anyMatch(m -> m.contains("name"));
    }

    @Test
    void should_surface_null_type_error() {
        var output = useCase.execute(input("Getting Started", null, "# Hello", "/getting-started", 1));

        assertThat(output.errors())
            .extracting(Validator.Error::getMessage)
            .anyMatch(m -> m.contains("type"));
    }

    @Test
    void should_surface_null_content_error() {
        var output = useCase.execute(input("Getting Started", PortalPageContentType.GRAVITEE_MARKDOWN, null, "/getting-started", 1));

        assertThat(output.errors())
            .extracting(Validator.Error::getMessage)
            .anyMatch(m -> m.contains("content"));
    }

    @Test
    void should_reject_a_parent_that_is_not_a_container_without_persisting_anything() {
        var folderId = PortalNavigationItemId.forApiFolder(AUDIT_INFO, API_ID, "/guides");
        var conflictingPage = PortalNavigationPage.builder()
            .id(folderId)
            .organizationId(AUDIT_INFO.organizationId())
            .environmentId(AUDIT_INFO.environmentId())
            .reference(new NavigationItemReference.ApiReference(API_ID))
            .title("Not a folder")
            .segment("not-a-folder")
            .area(PortalArea.TOP_NAVBAR)
            .order(0)
            .portalPageContentId(PortalPageContentId.random())
            .published(true)
            .visibility(PortalVisibility.PUBLIC)
            .build();
        navCrudService.create(conflictingPage);
        var storageBefore = List.copyOf(navCrudService.storage());
        var input = input("Getting Started", PortalPageContentType.GRAVITEE_MARKDOWN, "# Hello", "/guides", 1);

        var output = useCase.execute(input);

        assertThat(navCrudService.storage()).containsExactlyInAnyOrderElementsOf(storageBefore);
        var refusal = catchThrowable(() -> write.execute(input));
        assertThat(refusal).isInstanceOf(ParentTypeMismatchException.class);
        assertThat(output.errors())
            .singleElement()
            .satisfies(error -> {
                assertThat(error.isSevere()).isTrue();
                assertThat(error.getMessage()).isEqualTo(refusal.getMessage());
            });
    }

    @Test
    void should_answer_with_the_declared_configuration_when_the_checks_accept_it() {
        var output = useCase.execute(configuredInput(PortalPageContentType.OPENAPI, "openapi: 3.0.0", declaredSwaggerWithTryIt()));

        assertThat(output.errors()).isEmpty();
        assertThat(output.configuration()).isEqualTo(declaredSwaggerWithTryIt().stored());
    }

    @Test
    void should_answer_without_the_declared_configuration_when_it_is_refused() {
        var output = useCase.execute(configuredInput(PortalPageContentType.OPENAPI, "openapi: 3.0.0", swaggerServingEntrypoints()));

        assertThat(output.errors()).isNotEmpty();
        assertThat(output.configuration()).isEqualTo(new RedocConfiguration());
    }

    private static DeclaredOpenApiConfiguration declaredSwaggerWithTryIt() {
        return new DeclaredOpenApiConfiguration(
            OpenApiConfiguration.Viewer.SWAGGER,
            "https://api.example.com",
            aSwaggerSettingsBuilder().tryIt(true).build()
        );
    }

    private static CreateOrUpdateApiDocumentationUseCase.Input configuredInput(
        PortalPageContentType type,
        String content,
        DeclaredOpenApiConfiguration configuration
    ) {
        return new CreateOrUpdateApiDocumentationUseCase.Input(
            AUDIT_INFO,
            DOC_ID,
            API_ID,
            "Payments API",
            type,
            content,
            "/payments",
            1,
            null,
            configuration
        );
    }

    private static DeclaredOpenApiConfiguration swaggerServingEntrypoints() {
        return new DeclaredOpenApiConfiguration(
            OpenApiConfiguration.Viewer.SWAGGER,
            "https://api.example.com",
            aSwaggerSettingsBuilder().tryIt(true).entrypointsAsServers(true).build()
        );
    }

    private static DeclaredOpenApiConfiguration declaredRedoc() {
        return new DeclaredOpenApiConfiguration(OpenApiConfiguration.Viewer.REDOC, "", null);
    }

    private static DeclaredOpenApiConfiguration redocWithSwaggerSettings() {
        return new DeclaredOpenApiConfiguration(OpenApiConfiguration.Viewer.REDOC, "", aSwaggerSettingsBuilder().tryIt(true).build());
    }

    private static CreateOrUpdateApiDocumentationUseCase.Input input(
        String name,
        PortalPageContentType type,
        String content,
        String location,
        Integer order
    ) {
        return new CreateOrUpdateApiDocumentationUseCase.Input(
            AUDIT_INFO,
            DOC_ID,
            API_ID,
            name,
            type,
            content,
            location,
            order,
            null,
            null
        );
    }
}
