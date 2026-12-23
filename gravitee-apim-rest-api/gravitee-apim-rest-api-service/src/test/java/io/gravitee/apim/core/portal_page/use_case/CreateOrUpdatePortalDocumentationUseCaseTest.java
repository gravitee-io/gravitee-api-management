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
import static fixtures.core.model.SwaggerUiConfigurationFixtures.aSwaggerUiConfigurationBuilder;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.Mockito.mock;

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
import io.gravitee.apim.core.gravitee_markdown.GraviteeMarkdownValidator;
import io.gravitee.apim.core.gravitee_markdown.exception.GraviteeMarkdownContentEmptyException;
import io.gravitee.apim.core.portal.domain_service.PortalAutomationScopeDomainService;
import io.gravitee.apim.core.portal.model.Portal;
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
import io.gravitee.apim.core.portal_page.model.AutomationMetadata;
import io.gravitee.apim.core.portal_page.model.DeclaredOpenApiConfiguration;
import io.gravitee.apim.core.portal_page.model.GraviteeMarkdownPageContent;
import io.gravitee.apim.core.portal_page.model.OpenApiConfiguration;
import io.gravitee.apim.core.portal_page.model.OpenApiPageContent;
import io.gravitee.apim.core.portal_page.model.PortalNavigationPage;
import io.gravitee.apim.core.portal_page.model.PortalPageContentId;
import io.gravitee.apim.core.portal_page.model.PortalPageContentType;
import io.gravitee.apim.core.portal_page.model.RedocConfiguration;
import io.gravitee.apim.core.portal_page.model.SwaggerUiConfiguration;
import io.gravitee.apim.core.portal_page.service_provider.PortalNavigationTemplatingService;
import io.gravitee.rest.api.service.common.HRIDToUUID;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class CreateOrUpdatePortalDocumentationUseCaseTest {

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

    private final PortalPageContentCrudServiceInMemory crudService = new PortalPageContentCrudServiceInMemory();
    private final PortalPageContentQueryServiceInMemory queryService = new PortalPageContentQueryServiceInMemory();
    private final PortalNavigationItemsCrudServiceInMemory navCrudService = new PortalNavigationItemsCrudServiceInMemory();
    private final PortalNavigationItemsQueryServiceInMemory navQueryService = new PortalNavigationItemsQueryServiceInMemory(
        navCrudService.storage()
    );
    private final PortalCrudServiceInMemory portalCrudService = new PortalCrudServiceInMemory();
    private final PortalAutomationScopeDomainService scopeEnforcer = new PortalAutomationScopeDomainService(portalCrudService, () -> false);
    private final ValidatePortalDocumentationDomainService validator = new ValidatePortalDocumentationDomainService(scopeEnforcer);
    private CreateOrUpdatePortalDocumentationUseCase useCase;

    @BeforeEach
    void setUp() {
        var gmdContentValidator = new GraviteePortalPageContentValidatorService(
            new GraviteeMarkdownValidator(),
            navQueryService,
            mock(PortalNavigationEnclosingApiDomainService.class),
            mock(PortalNavigationTemplatingService.class),
            mock(ApiTemplateModelProvider.class),
            mock(EnvironmentTemplateModelProvider.class)
        );
        useCase = new CreateOrUpdatePortalDocumentationUseCase(
            new ValidatePortalDocumentationWriteDomainService(
                validator,
                queryService,
                new PortalPageContentValidatorService(List.of(gmdContentValidator)),
                new PortalDocumentationSyncDomainService(
                    navCrudService,
                    navQueryService,
                    new HomepageReconciler(navQueryService, navCrudService, crudService),
                    mock(PortalNavigationItemValidatorService.class)
                ),
                scopeEnforcer
            ),
            crudService,
            new PortalDocumentationSyncDomainService(
                navCrudService,
                navQueryService,
                new HomepageReconciler(navQueryService, navCrudService, crudService),
                mock(PortalNavigationItemValidatorService.class)
            )
        );
    }

    @AfterEach
    void tearDown() {
        crudService.reset();
        queryService.reset();
        navCrudService.reset();
    }

    @Test
    void should_create_when_not_existing() {
        seedDefaultPortal();

        var output = useCase.execute(input("Getting Started", PortalPageContentType.GRAVITEE_MARKDOWN, "# Hello", "/projects/alpha", 1));

        assertThat(output.id()).isEqualTo(DOC_ID);
        assertThat(output.errors()).isEmpty();
        assertThat(crudService.storage()).hasSize(1);
        var stored = crudService.storage().get(0);
        var meta = stored.getAutomationMetadata();
        assertThat(meta.name()).isEqualTo("Getting Started");
        assertThat(meta.referenceType()).isEqualTo(AutomationMetadata.ReferenceType.PORTAL);
        assertThat(meta.referenceId()).isEqualTo(PORTAL_ID.toString());
    }

    @Test
    void should_update_when_existing() {
        seedDefaultPortal();
        useCase.execute(input("Getting Started", PortalPageContentType.GRAVITEE_MARKDOWN, "# Hello", "/projects/alpha", 1));
        queryService.initWith(crudService.storage());

        var output = useCase.execute(input("Renamed", PortalPageContentType.OPENAPI, "openapi: 3.0.0", "/projects/alpha/v2", 5));

        assertThat(output.id()).isEqualTo(DOC_ID);
        assertThat(crudService.storage()).hasSize(1);
        var stored = crudService.storage().get(0);
        var meta = stored.getAutomationMetadata();
        assertThat(meta.name()).isEqualTo("Renamed");
        assertThat(stored.getType()).isEqualTo(PortalPageContentType.OPENAPI);
        assertThat(meta.location()).contains("/projects/alpha/v2");
        assertThat(meta.order()).contains(5);
    }

    @Test
    void should_reject_update_when_content_becomes_blank() {
        seedDefaultPortal();
        useCase.execute(input("Getting Started", PortalPageContentType.GRAVITEE_MARKDOWN, "# Hello", "/projects/alpha", 1));
        queryService.initWith(crudService.storage());

        assertThatThrownBy(() ->
            useCase.execute(input("Getting Started", PortalPageContentType.GRAVITEE_MARKDOWN, "   ", "/projects/alpha", 1))
        ).isInstanceOf(GraviteeMarkdownContentEmptyException.class);
    }

    @Test
    void should_be_idempotent_when_put_twice() {
        seedDefaultPortal();
        var input = input("Getting Started", PortalPageContentType.GRAVITEE_MARKDOWN, "# Hello", "/projects/alpha", 1);

        var first = useCase.execute(input);
        queryService.initWith(crudService.storage());
        var second = useCase.execute(input);

        assertThat(first.id()).isEqualTo(second.id());
        assertThat(crudService.storage()).hasSize(1);
    }

    @Test
    void should_persist_with_null_location_and_order() {
        seedDefaultPortal();
        var output = useCase.execute(input("Getting Started", PortalPageContentType.GRAVITEE_MARKDOWN, "# Hello", null, null));

        assertThat(output.errors()).isEmpty();
        var stored = crudService.storage().get(0);
        assertThat(stored.getAutomationMetadata().location()).isEmpty();
        assertThat(stored.getAutomationMetadata().order()).isEmpty();
    }

    @Test
    void should_throw_validation_error_when_location_is_malformed() {
        var throwable = catchThrowable(() ->
            useCase.execute(input("Getting Started", PortalPageContentType.GRAVITEE_MARKDOWN, "# Hello", "projects/alpha", 1))
        );

        assertThat(throwable).isInstanceOf(ValidationDomainException.class);
        assertThat(throwable.getMessage()).contains("location");
        assertThat(crudService.storage()).isEmpty();
    }

    @Test
    void should_throw_validation_error_when_name_is_null() {
        var throwable = catchThrowable(() ->
            useCase.execute(input(null, PortalPageContentType.GRAVITEE_MARKDOWN, "# Hello", "/projects/alpha", 1))
        );

        assertThat(throwable).isInstanceOf(ValidationDomainException.class);
        assertThat(throwable.getMessage()).contains("name");
        assertThat(crudService.storage()).isEmpty();
    }

    @Test
    void should_throw_validation_error_when_type_is_null() {
        var throwable = catchThrowable(() -> useCase.execute(input("Getting Started", null, "# Hello", "/projects/alpha", 1)));

        assertThat(throwable).isInstanceOf(ValidationDomainException.class);
        assertThat(throwable.getMessage()).contains("type");
        assertThat(crudService.storage()).isEmpty();
    }

    @Test
    void should_throw_validation_error_when_name_is_blank() {
        var throwable = catchThrowable(() ->
            useCase.execute(input("  ", PortalPageContentType.GRAVITEE_MARKDOWN, "# Hello", "/projects/alpha", 1))
        );

        assertThat(throwable).isInstanceOf(ValidationDomainException.class);
        assertThat(throwable.getMessage()).contains("name");
        assertThat(crudService.storage()).isEmpty();
    }

    @Test
    void should_throw_validation_error_when_content_is_null() {
        var throwable = catchThrowable(() ->
            useCase.execute(input("Getting Started", PortalPageContentType.GRAVITEE_MARKDOWN, null, "/projects/alpha", 1))
        );

        assertThat(throwable).isInstanceOf(ValidationDomainException.class);
        assertThat(throwable.getMessage()).contains("content");
        assertThat(crudService.storage()).isEmpty();
    }

    @Test
    void should_reject_portal_when_environment_already_has_a_different_portal() {
        var establishedCrud = new PortalCrudServiceInMemory();
        establishedCrud.initWith(
            List.of(PortalFixtures.aPortal(PORTAL_ID, AUDIT_INFO.environmentId(), AUDIT_INFO.organizationId(), "Established"))
        );
        var restrictedEnforcer = new PortalAutomationScopeDomainService(establishedCrud, () -> false);
        var restrictedUseCase = new CreateOrUpdatePortalDocumentationUseCase(
            new ValidatePortalDocumentationWriteDomainService(
                new ValidatePortalDocumentationDomainService(restrictedEnforcer),
                queryService,
                mock(PortalPageContentValidatorService.class),
                new PortalDocumentationSyncDomainService(
                    navCrudService,
                    navQueryService,
                    new HomepageReconciler(navQueryService, navCrudService, crudService),
                    mock(PortalNavigationItemValidatorService.class)
                ),
                restrictedEnforcer
            ),
            crudService,
            new PortalDocumentationSyncDomainService(
                navCrudService,
                navQueryService,
                new HomepageReconciler(navQueryService, navCrudService, crudService),
                mock(PortalNavigationItemValidatorService.class)
            )
        );
        var nonDefaultPortalId = PortalId.of(HRIDToUUID.portal().context(AUDIT_INFO).hrid("foo-portal").id());

        var throwable = catchThrowable(() ->
            restrictedUseCase.execute(
                new CreateOrUpdatePortalDocumentationUseCase.Input(
                    AUDIT_INFO,
                    DOC_ID,
                    nonDefaultPortalId,
                    "Getting Started",
                    PortalPageContentType.GRAVITEE_MARKDOWN,
                    "# Hello",
                    "/projects/alpha",
                    1,
                    null,
                    null,
                    null
                )
            )
        );

        assertThat(throwable).isInstanceOf(ValidationDomainException.class);
        assertThat(throwable.getMessage()).contains("portalHrid").contains("established portal");
        assertThat(crudService.storage()).isEmpty();
    }

    @Test
    void should_reject_the_apply_and_persist_nothing_when_the_portal_is_not_in_the_environment() {
        // portalCrudService is empty in this class, so nonDefaultPortalId resolves to no portal here.
        var nonDefaultPortalId = PortalId.of(HRIDToUUID.portal().context(AUDIT_INFO).hrid("foo-portal").id());
        var nonDefaultDocId = PortalPageContentId.of(
            HRIDToUUID.portalDocumentation().context(AUDIT_INFO).portal("foo-portal").hrid(DOC_HRID).id()
        );

        var throwable = catchThrowable(() ->
            useCase.execute(
                new CreateOrUpdatePortalDocumentationUseCase.Input(
                    AUDIT_INFO,
                    nonDefaultDocId,
                    nonDefaultPortalId,
                    "Getting Started",
                    PortalPageContentType.GRAVITEE_MARKDOWN,
                    "# Hello",
                    "/projects/alpha",
                    1,
                    null,
                    null,
                    null
                )
            )
        );

        assertThat(throwable).isInstanceOf(ValidationDomainException.class);
        assertThat(throwable.getMessage()).contains("the portal to attach the documentation to does not exist in this environment");
        assertThat(crudService.storage()).isEmpty();
        assertThat(navCrudService.storage()).isEmpty();
    }

    @Test
    void should_not_persist_content_when_a_second_homepage_is_rejected() {
        seedDefaultPortal();
        var realUseCase = useCaseWithRealNavigationValidation();
        var firstHomepageId = PortalPageContentId.of(
            HRIDToUUID.portalDocumentation().context(AUDIT_INFO).portal(PORTAL_HRID).hrid("home-1").id()
        );
        var secondHomepageId = PortalPageContentId.of(
            HRIDToUUID.portalDocumentation().context(AUDIT_INFO).portal(PORTAL_HRID).hrid("home-2").id()
        );

        realUseCase.execute(homepageInput(firstHomepageId, "Home", "# Hello"));
        queryService.initWith(crudService.storage());

        var throwable = catchThrowable(() -> realUseCase.execute(homepageInput(secondHomepageId, "Home 2", "# Hello 2")));

        assertThat(throwable).isInstanceOf(HomepageAlreadyExistsException.class);
        assertThat(crudService.storage()).hasSize(1);
        assertThat(crudService.storage().get(0).getId()).isEqualTo(firstHomepageId);
        assertThat(navCrudService.storage()).hasSize(1);
    }

    @Test
    void should_move_an_existing_page_to_a_different_area_via_delete_and_recreate() {
        seedDefaultPortal();
        var realUseCase = useCaseWithRealNavigationValidation();

        realUseCase.execute(input("Getting Started", PortalPageContentType.GRAVITEE_MARKDOWN, "# Original", "/projects/alpha", 1));
        queryService.initWith(crudService.storage());

        realUseCase.execute(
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

        var stored = crudService
            .storage()
            .stream()
            .filter(c -> c.getId().equals(DOC_ID))
            .findFirst()
            .orElseThrow();
        assertThat(((GraviteeMarkdownPageContent) stored).getContent().value()).isEqualTo("# New content");
        var navPages = navCrudService
            .storage()
            .stream()
            .filter(PortalNavigationPage.class::isInstance)
            .map(PortalNavigationPage.class::cast)
            .filter(page -> DOC_ID.equals(page.getPortalPageContentId()))
            .toList();
        assertThat(navPages)
            .singleElement()
            .satisfies(page -> assertThat(page.getArea()).isEqualTo(PortalArea.HOMEPAGE));
    }

    @Test
    void should_reject_moving_an_existing_page_to_a_conflicting_homepage_without_losing_it() {
        seedDefaultPortal();
        var realUseCase = useCaseWithRealNavigationValidation();
        var otherHomepageId = PortalPageContentId.of(
            HRIDToUUID.portalDocumentation().context(AUDIT_INFO).portal(PORTAL_HRID).hrid("home-1").id()
        );
        realUseCase.execute(homepageInput(otherHomepageId, "Home", "# Hello"));
        queryService.initWith(crudService.storage());

        realUseCase.execute(input("Getting Started", PortalPageContentType.GRAVITEE_MARKDOWN, "# Original", "/projects/alpha", 1));
        queryService.initWith(crudService.storage());

        var throwable = catchThrowable(() ->
            realUseCase.execute(
                new CreateOrUpdatePortalDocumentationUseCase.Input(
                    AUDIT_INFO,
                    DOC_ID,
                    PORTAL_ID,
                    "Getting Started",
                    PortalPageContentType.GRAVITEE_MARKDOWN,
                    "# New content",
                    "/projects/alpha",
                    1,
                    PortalArea.HOMEPAGE,
                    null,
                    null
                )
            )
        );

        assertThat(throwable).isInstanceOf(HomepageAlreadyExistsException.class);
        var stored = crudService
            .storage()
            .stream()
            .filter(c -> c.getId().equals(DOC_ID))
            .findFirst()
            .orElseThrow();
        assertThat(((GraviteeMarkdownPageContent) stored).getContent().value()).isEqualTo("# Original");
        var navPage = navCrudService
            .storage()
            .stream()
            .filter(PortalNavigationPage.class::isInstance)
            .map(PortalNavigationPage.class::cast)
            .filter(page -> DOC_ID.equals(page.getPortalPageContentId()))
            .findFirst()
            .orElseThrow();
        assertThat(navPage.getArea()).isEqualTo(PortalArea.TOP_NAVBAR);
    }

    private CreateOrUpdatePortalDocumentationUseCase useCaseWithRealNavigationValidation() {
        var gmdContentValidator = new GraviteePortalPageContentValidatorService(
            new GraviteeMarkdownValidator(),
            navQueryService,
            mock(PortalNavigationEnclosingApiDomainService.class),
            mock(PortalNavigationTemplatingService.class),
            mock(ApiTemplateModelProvider.class),
            mock(EnvironmentTemplateModelProvider.class)
        );
        return new CreateOrUpdatePortalDocumentationUseCase(
            new ValidatePortalDocumentationWriteDomainService(
                validator,
                queryService,
                new PortalPageContentValidatorService(List.of(gmdContentValidator)),
                new PortalDocumentationSyncDomainService(
                    navCrudService,
                    navQueryService,
                    new HomepageReconciler(navQueryService, navCrudService, crudService),
                    new PortalNavigationItemValidatorService(
                        navQueryService,
                        PortalPageContentQueryServiceInMemory.sharing(crudService.storage()),
                        new ApiProductQueryServiceInMemory(),
                        new PortalNavigationItemSourceDomainServiceInMemory(),
                        new ApiCrudServiceInMemory()
                    )
                ),
                scopeEnforcer
            ),
            crudService,
            new PortalDocumentationSyncDomainService(
                navCrudService,
                navQueryService,
                new HomepageReconciler(navQueryService, navCrudService, crudService),
                new PortalNavigationItemValidatorService(
                    navQueryService,
                    PortalPageContentQueryServiceInMemory.sharing(crudService.storage()),
                    new ApiProductQueryServiceInMemory(),
                    new PortalNavigationItemSourceDomainServiceInMemory(),
                    new ApiCrudServiceInMemory()
                )
            )
        );
    }

    @Test
    void should_store_declared_configuration_when_creating() {
        seedDefaultPortal();

        useCase.execute(openApiInput(declaredSwagger("https://api.example.com", false)));

        assertThat(storedViewerSettings()).isEqualTo(swaggerConfiguration("https://api.example.com", false));
    }

    @Test
    void should_default_to_redoc_when_creating_without_configuration() {
        seedDefaultPortal();

        useCase.execute(openApiInput(null));

        assertThat(storedViewerSettings()).isEqualTo(new RedocConfiguration());
    }

    @Test
    void should_keep_existing_configuration_when_omitted_on_update() {
        seedDefaultPortal();
        useCase.execute(openApiInput(declaredSwagger("https://api.example.com", false)));
        queryService.initWith(crudService.storage());

        useCase.execute(openApiInput(null));

        assertThat(storedViewerSettings()).isEqualTo(swaggerConfiguration("https://api.example.com", false));
    }

    @Test
    void should_replace_configuration_when_declared_on_update() {
        seedDefaultPortal();
        useCase.execute(openApiInput(declaredSwagger("https://api.example.com", false)));
        queryService.initWith(crudService.storage());

        useCase.execute(openApiInput(declaredRedoc("https://redoc.example.com")));

        assertThat(storedViewerSettings()).isEqualTo(new RedocConfiguration("https://redoc.example.com"));
    }

    @Test
    void should_reject_configuration_on_a_non_openapi_page() {
        seedDefaultPortal();

        var throwable = catchThrowable(() ->
            useCase.execute(
                new CreateOrUpdatePortalDocumentationUseCase.Input(
                    AUDIT_INFO,
                    DOC_ID,
                    PORTAL_ID,
                    "Getting Started",
                    PortalPageContentType.GRAVITEE_MARKDOWN,
                    "# Hello",
                    "/projects/alpha",
                    1,
                    null,
                    null,
                    declaredRedoc("")
                )
            )
        );

        assertThat(throwable).isInstanceOf(ValidationDomainException.class);
        assertThat(throwable.getMessage()).contains("OPENAPI");
        assertThat(crudService.storage()).isEmpty();
    }

    @Test
    void should_reject_try_it_url_when_entrypoints_as_servers_is_enabled() {
        seedDefaultPortal();

        var throwable = catchThrowable(() -> useCase.execute(openApiInput(declaredSwagger("https://api.example.com", true))));

        assertThat(throwable).isInstanceOf(ValidationDomainException.class);
        assertThat(throwable.getMessage()).contains("entrypointsAsServers");
        assertThat(crudService.storage()).isEmpty();
    }

    @Test
    void should_reject_a_swagger_block_declared_with_the_redoc_viewer() {
        seedDefaultPortal();

        var throwable = catchThrowable(() ->
            useCase.execute(
                openApiInput(new DeclaredOpenApiConfiguration(OpenApiConfiguration.Viewer.REDOC, "", aSwaggerSettingsBuilder().build()))
            )
        );

        assertThat(throwable).isInstanceOf(ValidationDomainException.class);
        assertThat(throwable.getMessage()).contains(
            "configuration.openapi.swagger is not accepted with configuration.openapi.viewer REDOC"
        );
        assertThat(crudService.storage()).isEmpty();
    }

    @Test
    void should_keep_the_navigation_item_when_the_viewer_changes() {
        seedDefaultPortal();
        useCase.execute(openApiInput(declaredSwagger("https://api.example.com", false)));
        queryService.initWith(crudService.storage());
        var before = navCrudService.storage().get(0);

        useCase.execute(openApiInput(declaredRedoc("")));

        assertThat(navCrudService.storage()).hasSize(1);
        var after = navCrudService.storage().get(0);
        assertThat(after.getId()).isEqualTo(before.getId());
        assertThat(after.getPublished()).isEqualTo(before.getPublished());
        assertThat(after.getArea()).isEqualTo(before.getArea());
        assertThat(storedViewerSettings()).isEqualTo(new RedocConfiguration(""));
    }

    @Test
    void should_keep_the_homepage_when_the_viewer_changes() {
        seedDefaultPortal();
        useCase.execute(homepageOpenApiInput(declaredSwagger("https://api.example.com", false)));
        queryService.initWith(crudService.storage());
        var before = navCrudService.storage().get(0);

        useCase.execute(homepageOpenApiInput(declaredRedoc("")));

        assertThat(navCrudService.storage()).hasSize(1);
        var after = navCrudService.storage().get(0);
        assertThat(after.getId()).isEqualTo(before.getId());
        assertThat(after.getArea()).isEqualTo(PortalArea.HOMEPAGE);
        assertThat(after.getPublished()).isEqualTo(before.getPublished());
    }

    private static CreateOrUpdatePortalDocumentationUseCase.Input homepageOpenApiInput(DeclaredOpenApiConfiguration configuration) {
        return new CreateOrUpdatePortalDocumentationUseCase.Input(
            AUDIT_INFO,
            DOC_ID,
            PORTAL_ID,
            "Payments API",
            PortalPageContentType.OPENAPI,
            "openapi: 3.0.0",
            null,
            0,
            PortalArea.HOMEPAGE,
            null,
            configuration
        );
    }

    @Test
    void should_reject_a_try_it_url_that_is_not_an_http_url() {
        seedDefaultPortal();

        var throwable = catchThrowable(() -> useCase.execute(openApiInput(declaredSwagger("/my-api", false))));

        assertThat(throwable).isInstanceOf(ValidationDomainException.class);
        assertThat(throwable.getMessage()).contains("configuration.openapi.tryItURL must be empty, or an http or https URL with a host");
        assertThat(crudService.storage()).isEmpty();
    }

    @Test
    void should_accept_a_try_it_url_whose_scheme_is_uppercase() {
        seedDefaultPortal();

        useCase.execute(openApiInput(declaredSwagger("HTTP://api.example.com", false)));

        assertThat(crudService.storage()).hasSize(1);
    }

    private OpenApiConfiguration storedViewerSettings() {
        return ((OpenApiPageContent) crudService.storage().get(0)).getViewerSettings();
    }

    private static CreateOrUpdatePortalDocumentationUseCase.Input openApiInput(DeclaredOpenApiConfiguration configuration) {
        return new CreateOrUpdatePortalDocumentationUseCase.Input(
            AUDIT_INFO,
            DOC_ID,
            PORTAL_ID,
            "Payments API",
            PortalPageContentType.OPENAPI,
            "openapi: 3.0.0",
            "/projects/alpha",
            1,
            null,
            null,
            configuration
        );
    }

    private static DeclaredOpenApiConfiguration declaredSwagger(String tryItUrl, boolean entrypointsAsServers) {
        return new DeclaredOpenApiConfiguration(
            OpenApiConfiguration.Viewer.SWAGGER,
            tryItUrl,
            aSwaggerSettingsBuilder().tryIt(true).entrypointsAsServers(entrypointsAsServers).build()
        );
    }

    private static DeclaredOpenApiConfiguration declaredRedoc(String tryItUrl) {
        return new DeclaredOpenApiConfiguration(OpenApiConfiguration.Viewer.REDOC, tryItUrl, null);
    }

    private static SwaggerUiConfiguration swaggerConfiguration(String tryItUrl, boolean entrypointsAsServers) {
        return aSwaggerUiConfigurationBuilder().tryIt(true).tryItUrl(tryItUrl).entrypointsAsServers(entrypointsAsServers).build();
    }

    private static CreateOrUpdatePortalDocumentationUseCase.Input homepageInput(PortalPageContentId id, String name, String content) {
        return new CreateOrUpdatePortalDocumentationUseCase.Input(
            AUDIT_INFO,
            id,
            PORTAL_ID,
            name,
            PortalPageContentType.GRAVITEE_MARKDOWN,
            content,
            null,
            0,
            PortalArea.HOMEPAGE,
            null,
            null
        );
    }

    private void seedDefaultPortal() {
        portalCrudService.initWith(
            List.of(PortalFixtures.aPortal(PORTAL_ID, AUDIT_INFO.environmentId(), AUDIT_INFO.organizationId(), "Default Portal"))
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
