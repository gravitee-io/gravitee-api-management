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

import fixtures.core.model.PortalFixtures;
import inmemory.ApiCrudServiceInMemory;
import inmemory.ApiProductQueryServiceInMemory;
import inmemory.PortalCrudServiceInMemory;
import inmemory.PortalNavigationItemSourceDomainServiceInMemory;
import inmemory.PortalNavigationItemsCrudServiceInMemory;
import inmemory.PortalNavigationItemsQueryServiceInMemory;
import inmemory.PortalPageContentCrudServiceInMemory;
import inmemory.PortalPageContentQueryServiceInMemory;
import io.gravitee.apim.core.api.service_provider.ApiTemplateModelProvider;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.environment.service_provider.EnvironmentTemplateModelProvider;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.gravitee_markdown.GraviteeMarkdown;
import io.gravitee.apim.core.gravitee_markdown.GraviteeMarkdownValidator;
import io.gravitee.apim.core.portal.domain_service.PortalAutomationScopeDomainService;
import io.gravitee.apim.core.portal.model.PortalArea;
import io.gravitee.apim.core.portal.model.PortalId;
import io.gravitee.apim.core.portal_page.domain_service.GraviteePortalPageContentValidatorService;
import io.gravitee.apim.core.portal_page.domain_service.PortalDocumentationSyncDomainService;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationEnclosingApiDomainService;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationItemValidatorService;
import io.gravitee.apim.core.portal_page.domain_service.PortalPageContentValidatorService;
import io.gravitee.apim.core.portal_page.domain_service.ValidatePortalDocumentationDomainService;
import io.gravitee.apim.core.portal_page.domain_service.ValidatePortalDocumentationWriteDomainService;
import io.gravitee.apim.core.portal_page.domain_service.reconciliation.HomepageReconciler;
import io.gravitee.apim.core.portal_page.exception.HomepageAlreadyExistsException;
import io.gravitee.apim.core.portal_page.exception.PortalPageContentTemplateException;
import io.gravitee.apim.core.portal_page.model.AutomationMetadata;
import io.gravitee.apim.core.portal_page.model.DeclaredOpenApiConfiguration;
import io.gravitee.apim.core.portal_page.model.GraviteeMarkdownPageContent;
import io.gravitee.apim.core.portal_page.model.OpenApiConfiguration;
import io.gravitee.apim.core.portal_page.model.PortalPageContentId;
import io.gravitee.apim.core.portal_page.model.PortalPageContentType;
import io.gravitee.apim.core.portal_page.model.RedocConfiguration;
import io.gravitee.apim.core.portal_page.service_provider.PortalNavigationTemplatingService;
import io.gravitee.apim.core.validation.Validator;
import io.gravitee.rest.api.service.common.HRIDToUUID;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ValidatePortalDocumentationUseCaseTest {

    private static final AuditInfo AUDIT_INFO = AuditInfo.builder()
        .organizationId("organization-id")
        .environmentId("environment-id")
        .actor(AuditActor.builder().userId("user-id").build())
        .build();
    private static final String PORTAL_HRID = "default-portal";
    private static final String DOC_HRID = "getting-started";
    private static final PortalId PORTAL_ID = PortalId.of(HRIDToUUID.portal().context(AUDIT_INFO).hrid(PORTAL_HRID).id());
    private static final PortalPageContentId DOC_ID = PortalPageContentId.of(
        HRIDToUUID.portalDocumentation().context(AUDIT_INFO).portal(PORTAL_HRID).hrid(DOC_HRID).id()
    );

    private final PortalPageContentCrudServiceInMemory contentCrudService = new PortalPageContentCrudServiceInMemory();
    private final PortalNavigationItemsCrudServiceInMemory navCrudService = new PortalNavigationItemsCrudServiceInMemory();
    private final PortalNavigationItemsQueryServiceInMemory navQueryService = new PortalNavigationItemsQueryServiceInMemory(
        navCrudService.storage()
    );
    private final PortalCrudServiceInMemory portalCrudService = new PortalCrudServiceInMemory();
    private final PortalNavigationTemplatingService templatingService = mock(PortalNavigationTemplatingService.class);
    private PortalDocumentationSyncDomainService syncDomainService;
    private ValidatePortalDocumentationWriteDomainService writeValidator;
    private CreateOrUpdatePortalDocumentationUseCase write;
    private ValidatePortalDocumentationUseCase useCase;

    @BeforeEach
    void setUp() {
        portalCrudService.initWith(
            List.of(PortalFixtures.aPortal(PORTAL_ID, AUDIT_INFO.environmentId(), AUDIT_INFO.organizationId(), "Portal"))
        );
        syncDomainService = new PortalDocumentationSyncDomainService(
            navCrudService,
            navQueryService,
            new HomepageReconciler(navQueryService, navCrudService, contentCrudService),
            new PortalNavigationItemValidatorService(
                navQueryService,
                PortalPageContentQueryServiceInMemory.sharing(contentCrudService.storage()),
                new ApiProductQueryServiceInMemory(),
                new PortalNavigationItemSourceDomainServiceInMemory(),
                new ApiCrudServiceInMemory()
            )
        );
        writeValidator = aWriteValidator(new PortalAutomationScopeDomainService(portalCrudService, () -> false));
        write = aWrite(writeValidator);
        useCase = new ValidatePortalDocumentationUseCase(writeValidator);
    }

    private CreateOrUpdatePortalDocumentationUseCase aWrite(ValidatePortalDocumentationWriteDomainService aWriteValidator) {
        return new CreateOrUpdatePortalDocumentationUseCase(aWriteValidator, contentCrudService, syncDomainService);
    }

    private ValidatePortalDocumentationWriteDomainService aWriteValidator(PortalAutomationScopeDomainService scopeEnforcer) {
        var contentValidator = new GraviteePortalPageContentValidatorService(
            new GraviteeMarkdownValidator(),
            navQueryService,
            mock(PortalNavigationEnclosingApiDomainService.class),
            templatingService,
            mock(ApiTemplateModelProvider.class),
            mock(EnvironmentTemplateModelProvider.class)
        );
        return new ValidatePortalDocumentationWriteDomainService(
            new ValidatePortalDocumentationDomainService(scopeEnforcer),
            PortalPageContentQueryServiceInMemory.sharing(contentCrudService.storage()),
            new PortalPageContentValidatorService(List.of(contentValidator)),
            syncDomainService,
            scopeEnforcer
        );
    }

    @Nested
    class WhatTheWriteRefuses {

        @Test
        void should_report_a_swagger_block_declared_with_the_redoc_viewer() {
            assertReportsTheWriteRefusal(
                writeValidator,
                configuredInput(PortalPageContentType.OPENAPI, "openapi: 3.0.0", redocWithSwaggerSettings()),
                "configuration.openapi.swagger is not accepted with configuration.openapi.viewer REDOC: remove it to use the REDOC viewer"
            );
        }

        @Test
        void should_report_a_configuration_declared_on_a_page_that_is_not_openapi() {
            assertReportsTheWriteRefusal(
                writeValidator,
                configuredInput(PortalPageContentType.GRAVITEE_MARKDOWN, "# Hello", declaredRedoc()),
                "configuration.openapi is only supported on an OPENAPI page (was: GRAVITEE_MARKDOWN)"
            );
        }

        @Test
        void should_report_a_try_it_url_declared_together_with_entrypoints_as_servers() {
            assertReportsTheWriteRefusal(
                writeValidator,
                configuredInput(PortalPageContentType.OPENAPI, "openapi: 3.0.0", swaggerServingEntrypoints()),
                "configuration.openapi.tryItURL must be empty when configuration.openapi.swagger.entrypointsAsServers is true"
            );
        }

        @Test
        void should_report_blank_content_on_an_update() {
            write.execute(input("Getting Started", PortalPageContentType.GRAVITEE_MARKDOWN, "# Hello", "/projects/alpha", 1));

            assertReportsTheWriteRefusal(
                writeValidator,
                input("Getting Started", PortalPageContentType.GRAVITEE_MARKDOWN, "   ", "/projects/alpha", 1),
                "Content must not be null or empty"
            );
        }

        @Test
        void should_report_a_template_value_the_page_cannot_render() {
            write.execute(input("Getting Started", PortalPageContentType.GRAVITEE_MARKDOWN, "# Hello", "/projects/alpha", 1));
            when(templatingService.renderGraviteeMarkdown(any())).thenThrow(
                new PortalPageContentTemplateException("Invalid expression or value is missing for drp")
            );

            assertReportsTheWriteRefusal(
                writeValidator,
                input("Getting Started", PortalPageContentType.GRAVITEE_MARKDOWN, "${drp.missing}", "/projects/alpha", 1),
                "Invalid expression or value is missing for drp"
            );
        }

        @Test
        void should_warn_of_a_portal_not_created_yet() {
            portalCrudService.reset();

            var refusal = assertWarnsOfTheWriteRefusal(
                writeValidator,
                input("Getting Started", PortalPageContentType.GRAVITEE_MARKDOWN, "# Hello", "/projects/alpha", 1),
                "the portal to attach the documentation to does not exist in this environment"
            );

            assertThat(refusal).isInstanceOf(ValidationDomainException.class);
        }

        @Test
        void should_warn_of_a_portal_not_created_yet_when_several_portals_are_allowed() {
            portalCrudService.reset();
            var severalPortals = aWriteValidator(new PortalAutomationScopeDomainService(portalCrudService, () -> true));

            var refusal = assertWarnsOfTheWriteRefusal(
                severalPortals,
                input("Getting Started", PortalPageContentType.GRAVITEE_MARKDOWN, "# Hello", "/projects/alpha", 1),
                "the portal to attach the documentation to does not exist in this environment"
            );

            assertThat(refusal).isInstanceOf(ValidationDomainException.class);
        }

        @Test
        void should_report_a_second_homepage() {
            syncDomainService.materialize(AUDIT_INFO, homepageContent("home-1", "Home"), PortalArea.HOMEPAGE, null);

            assertReportsTheWriteRefusal(writeValidator, homepageInput("home-2", "Home 2"), "Homepage already exists");
        }
    }

    private void assertReportsTheWriteRefusal(
        ValidatePortalDocumentationWriteDomainService aWriteValidator,
        CreateOrUpdatePortalDocumentationUseCase.Input input,
        String expectedInMessage
    ) {
        assertReportsTheWriteRefusal(aWriteValidator, input, expectedInMessage, true);
    }

    /** A dependency the same apply may create: the dry run warns of it, the write still refuses. */
    private Throwable assertWarnsOfTheWriteRefusal(
        ValidatePortalDocumentationWriteDomainService aWriteValidator,
        CreateOrUpdatePortalDocumentationUseCase.Input input,
        String expectedInMessage
    ) {
        return assertReportsTheWriteRefusal(aWriteValidator, input, expectedInMessage, false);
    }

    private Throwable assertReportsTheWriteRefusal(
        ValidatePortalDocumentationWriteDomainService aWriteValidator,
        CreateOrUpdatePortalDocumentationUseCase.Input input,
        String expectedInMessage,
        boolean severe
    ) {
        var storedContent = List.copyOf(contentCrudService.storage());
        var storedNavigation = List.copyOf(navCrudService.storage());

        var output = new ValidatePortalDocumentationUseCase(aWriteValidator).execute(input);

        assertThat(contentCrudService.storage()).containsExactlyInAnyOrderElementsOf(storedContent);
        assertThat(navCrudService.storage()).containsExactlyInAnyOrderElementsOf(storedNavigation);
        var refusal = catchThrowable(() -> aWrite(aWriteValidator).execute(input));
        assertThat(refusal).hasMessageContaining(expectedInMessage);
        assertThat(output.errors())
            .singleElement()
            .satisfies(error -> {
                assertThat(error.isSevere()).isEqualTo(severe);
                assertThat(error.getMessage()).isEqualTo(refusal.getMessage());
            });
        return refusal;
    }

    @AfterEach
    void tearDown() {
        contentCrudService.reset();
        navCrudService.reset();
    }

    @Test
    void should_return_documentation_id_and_no_errors_for_well_formed_input() {
        var output = useCase.execute(input("Getting Started", PortalPageContentType.GRAVITEE_MARKDOWN, "# Hello", "/projects/alpha", 1));

        assertThat(output.id()).isEqualTo(DOC_ID);
        assertThat(output.errors()).isEmpty();
    }

    @Test
    void should_surface_location_format_error() {
        var output = useCase.execute(input("Getting Started", PortalPageContentType.GRAVITEE_MARKDOWN, "# Hello", "projects/alpha", 1));

        assertThat(output.errors()).isNotEmpty();
        assertThat(output.errors())
            .extracting(Validator.Error::getMessage)
            .anyMatch(m -> m.contains("location"));
    }

    @Test
    void should_surface_blank_name_error() {
        var output = useCase.execute(input("  ", PortalPageContentType.GRAVITEE_MARKDOWN, "# Hello", "/projects/alpha", 1));

        assertThat(output.errors())
            .extracting(Validator.Error::getMessage)
            .anyMatch(m -> m.contains("name"));
    }

    @Test
    void should_surface_null_type_error() {
        var output = useCase.execute(input("Getting Started", null, "# Hello", "/projects/alpha", 1));

        assertThat(output.errors())
            .extracting(Validator.Error::getMessage)
            .anyMatch(m -> m.contains("type"));
    }

    @Test
    void should_surface_null_content_error() {
        var output = useCase.execute(input("Getting Started", PortalPageContentType.GRAVITEE_MARKDOWN, null, "/projects/alpha", 1));

        assertThat(output.errors())
            .extracting(Validator.Error::getMessage)
            .anyMatch(m -> m.contains("content"));
    }

    @Test
    void should_allow_moving_an_existing_page_to_a_different_area_without_persisting_anything() {
        syncDomainService.materialize(
            AUDIT_INFO,
            pageContent(DOC_ID, "Getting Started", "/projects/alpha", 1),
            PortalArea.TOP_NAVBAR,
            null
        );
        var storageBefore = List.copyOf(navCrudService.storage());

        var output = useCase.execute(
            new CreateOrUpdatePortalDocumentationUseCase.Input(
                AUDIT_INFO,
                DOC_ID,
                PORTAL_ID,
                "Getting Started",
                PortalPageContentType.GRAVITEE_MARKDOWN,
                "# New content",
                null,
                0,
                PortalArea.HOMEPAGE,
                null,
                null
            )
        );

        assertThat(output.errors()).isEmpty();
        assertThat(navCrudService.storage()).containsExactlyInAnyOrderElementsOf(storageBefore);
    }

    @Test
    void should_reject_moving_an_existing_page_to_a_conflicting_homepage_without_persisting_anything() {
        syncDomainService.materialize(AUDIT_INFO, homepageContent("home-1", "Home"), PortalArea.HOMEPAGE, null);
        syncDomainService.materialize(
            AUDIT_INFO,
            pageContent(DOC_ID, "Getting Started", "/projects/alpha", 1),
            PortalArea.TOP_NAVBAR,
            null
        );
        var storageBefore = List.copyOf(navCrudService.storage());

        var input = new CreateOrUpdatePortalDocumentationUseCase.Input(
            AUDIT_INFO,
            DOC_ID,
            PORTAL_ID,
            "Getting Started",
            PortalPageContentType.GRAVITEE_MARKDOWN,
            "# New content",
            null,
            0,
            PortalArea.HOMEPAGE,
            null,
            null
        );

        var output = useCase.execute(input);

        assertThat(navCrudService.storage()).containsExactlyInAnyOrderElementsOf(storageBefore);
        var refusal = catchThrowable(() -> write.execute(input));
        assertThat(refusal).isInstanceOf(HomepageAlreadyExistsException.class);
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

    @Test
    void should_answer_with_redoc_for_a_page_of_a_portal_that_does_not_exist_yet() {
        portalCrudService.reset();

        var output = useCase.execute(configuredInput(PortalPageContentType.OPENAPI, "openapi: 3.0.0", null));

        assertThat(output.configuration()).isEqualTo(new RedocConfiguration());
    }

    private static DeclaredOpenApiConfiguration declaredSwaggerWithTryIt() {
        return new DeclaredOpenApiConfiguration(
            OpenApiConfiguration.Viewer.SWAGGER,
            "https://api.example.com",
            aSwaggerSettingsBuilder().tryIt(true).build()
        );
    }

    private static CreateOrUpdatePortalDocumentationUseCase.Input configuredInput(
        PortalPageContentType type,
        String content,
        DeclaredOpenApiConfiguration configuration
    ) {
        return new CreateOrUpdatePortalDocumentationUseCase.Input(
            AUDIT_INFO,
            DOC_ID,
            PORTAL_ID,
            "Payments API",
            type,
            content,
            "/projects/alpha",
            1,
            null,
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

    private static CreateOrUpdatePortalDocumentationUseCase.Input homepageInput(String hrid, String name) {
        var id = PortalPageContentId.of(HRIDToUUID.portalDocumentation().context(AUDIT_INFO).portal(PORTAL_HRID).hrid(hrid).id());
        return new CreateOrUpdatePortalDocumentationUseCase.Input(
            AUDIT_INFO,
            id,
            PORTAL_ID,
            name,
            PortalPageContentType.GRAVITEE_MARKDOWN,
            "# Hello",
            null,
            0,
            PortalArea.HOMEPAGE,
            null,
            null
        );
    }

    private static GraviteeMarkdownPageContent homepageContent(String hrid, String name) {
        var id = PortalPageContentId.of(HRIDToUUID.portalDocumentation().context(AUDIT_INFO).portal(PORTAL_HRID).hrid(hrid).id());
        return pageContent(id, name, null, 0);
    }

    private static GraviteeMarkdownPageContent pageContent(PortalPageContentId id, String name, String location, Integer order) {
        var meta = new AutomationMetadata(
            AutomationMetadata.ReferenceType.PORTAL,
            PORTAL_ID.toString(),
            name,
            Optional.ofNullable(location),
            Optional.ofNullable(order)
        );
        return new GraviteeMarkdownPageContent(
            id,
            AUDIT_INFO.organizationId(),
            AUDIT_INFO.environmentId(),
            GraviteeMarkdown.of("# Hello"),
            meta
        );
    }

    private static CreateOrUpdatePortalDocumentationUseCase.Input input(
        String name,
        PortalPageContentType type,
        String content,
        String location,
        Integer order
    ) {
        return new CreateOrUpdatePortalDocumentationUseCase.Input(
            AUDIT_INFO,
            DOC_ID,
            PORTAL_ID,
            name,
            type,
            content,
            location,
            order,
            null,
            null,
            null
        );
    }
}
