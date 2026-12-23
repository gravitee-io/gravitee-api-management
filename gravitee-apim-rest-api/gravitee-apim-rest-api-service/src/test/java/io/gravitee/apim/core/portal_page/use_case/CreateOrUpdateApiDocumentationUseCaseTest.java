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
import io.gravitee.apim.core.portal_page.domain_service.ApiDocumentationSyncDomainService;
import io.gravitee.apim.core.portal_page.domain_service.GraviteePortalPageContentValidatorService;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationEnclosingApiDomainService;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationItemValidatorService;
import io.gravitee.apim.core.portal_page.domain_service.PortalPageContentValidatorService;
import io.gravitee.apim.core.portal_page.domain_service.ValidateApiDocumentationDomainService;
import io.gravitee.apim.core.portal_page.domain_service.ValidateApiDocumentationWriteDomainService;
import io.gravitee.apim.core.portal_page.model.AutomationMetadata;
import io.gravitee.apim.core.portal_page.model.DeclaredOpenApiConfiguration;
import io.gravitee.apim.core.portal_page.model.OpenApiConfiguration;
import io.gravitee.apim.core.portal_page.model.OpenApiPageContent;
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
class CreateOrUpdateApiDocumentationUseCaseTest {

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

    private final PortalPageContentCrudServiceInMemory crudService = new PortalPageContentCrudServiceInMemory();
    private final PortalPageContentQueryServiceInMemory queryService = new PortalPageContentQueryServiceInMemory();
    private final PortalNavigationItemsCrudServiceInMemory navCrudService = new PortalNavigationItemsCrudServiceInMemory();
    private final PortalNavigationItemsQueryServiceInMemory navQueryService = new PortalNavigationItemsQueryServiceInMemory(
        navCrudService.storage()
    );
    private final ValidateApiDocumentationDomainService validator = new ValidateApiDocumentationDomainService();
    private CreateOrUpdateApiDocumentationUseCase useCase;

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
        useCase = new CreateOrUpdateApiDocumentationUseCase(
            new ValidateApiDocumentationWriteDomainService(
                validator,
                queryService,
                new PortalPageContentValidatorService(List.of(gmdContentValidator)),
                new ApiDocumentationSyncDomainService(navCrudService, navQueryService, mock(PortalNavigationItemValidatorService.class))
            ),
            crudService,
            new ApiDocumentationSyncDomainService(navCrudService, navQueryService, mock(PortalNavigationItemValidatorService.class))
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
        var output = useCase.execute(input("Getting Started", PortalPageContentType.GRAVITEE_MARKDOWN, "# Hello", "/getting-started", 1));

        assertThat(output.id()).isEqualTo(DOC_ID);
        assertThat(output.errors()).isEmpty();
        assertThat(crudService.storage()).hasSize(1);
        var stored = crudService.storage().get(0);
        var meta = stored.getAutomationMetadata();
        assertThat(meta.name()).isEqualTo("Getting Started");
        assertThat(meta.referenceType()).isEqualTo(AutomationMetadata.ReferenceType.API);
        assertThat(meta.referenceId()).isEqualTo(API_ID);
    }

    @Test
    void should_update_when_existing() {
        useCase.execute(input("Getting Started", PortalPageContentType.GRAVITEE_MARKDOWN, "# Hello", "/getting-started", 1));
        queryService.initWith(crudService.storage());

        var output = useCase.execute(input("Renamed", PortalPageContentType.OPENAPI, "openapi: 3.0.0", "/getting-started/v2", 5));

        assertThat(output.id()).isEqualTo(DOC_ID);
        assertThat(crudService.storage()).hasSize(1);
        var stored = crudService.storage().get(0);
        var meta = stored.getAutomationMetadata();
        assertThat(meta.name()).isEqualTo("Renamed");
        assertThat(stored.getType()).isEqualTo(PortalPageContentType.OPENAPI);
        assertThat(meta.location()).contains("/getting-started/v2");
        assertThat(meta.order()).contains(5);
    }

    @Test
    void should_reject_update_when_content_becomes_blank() {
        useCase.execute(input("Getting Started", PortalPageContentType.GRAVITEE_MARKDOWN, "# Hello", "/getting-started", 1));
        queryService.initWith(crudService.storage());

        assertThatThrownBy(() ->
            useCase.execute(input("Getting Started", PortalPageContentType.GRAVITEE_MARKDOWN, "   ", "/getting-started", 1))
        ).isInstanceOf(GraviteeMarkdownContentEmptyException.class);
    }

    @Test
    void should_be_idempotent_when_put_twice() {
        var input = input("Getting Started", PortalPageContentType.GRAVITEE_MARKDOWN, "# Hello", "/getting-started", 1);

        var first = useCase.execute(input);
        queryService.initWith(crudService.storage());
        var second = useCase.execute(input);

        assertThat(first.id()).isEqualTo(second.id());
        assertThat(crudService.storage()).hasSize(1);
    }

    @Test
    void should_persist_even_when_parent_api_does_not_exist() {
        var output = useCase.execute(input("Getting Started", PortalPageContentType.GRAVITEE_MARKDOWN, "# Hello", "/getting-started", 1));

        assertThat(output.errors()).isEmpty();
        assertThat(crudService.storage()).hasSize(1);
    }

    @Test
    void should_persist_with_null_location_and_order() {
        var output = useCase.execute(input("Getting Started", PortalPageContentType.GRAVITEE_MARKDOWN, "# Hello", null, null));

        assertThat(output.errors()).isEmpty();
        var stored = crudService.storage().get(0);
        assertThat(stored.getAutomationMetadata().location()).isEmpty();
        assertThat(stored.getAutomationMetadata().order()).isEmpty();
    }

    @Test
    void should_throw_validation_error_when_location_is_malformed() {
        var throwable = catchThrowable(() ->
            useCase.execute(input("Getting Started", PortalPageContentType.GRAVITEE_MARKDOWN, "# Hello", "getting-started", 1))
        );

        assertThat(throwable).isInstanceOf(ValidationDomainException.class);
        assertThat(throwable.getMessage()).contains("location");
        assertThat(crudService.storage()).isEmpty();
    }

    @Test
    void should_throw_validation_error_when_name_is_null() {
        var throwable = catchThrowable(() ->
            useCase.execute(input(null, PortalPageContentType.GRAVITEE_MARKDOWN, "# Hello", "/getting-started", 1))
        );

        assertThat(throwable).isInstanceOf(ValidationDomainException.class);
        assertThat(throwable.getMessage()).contains("name");
        assertThat(crudService.storage()).isEmpty();
    }

    @Test
    void should_throw_validation_error_when_type_is_null() {
        var throwable = catchThrowable(() -> useCase.execute(input("Getting Started", null, "# Hello", "/getting-started", 1)));

        assertThat(throwable).isInstanceOf(ValidationDomainException.class);
        assertThat(throwable.getMessage()).contains("type");
        assertThat(crudService.storage()).isEmpty();
    }

    @Test
    void should_throw_validation_error_when_name_is_blank() {
        var throwable = catchThrowable(() ->
            useCase.execute(input("  ", PortalPageContentType.GRAVITEE_MARKDOWN, "# Hello", "/getting-started", 1))
        );

        assertThat(throwable).isInstanceOf(ValidationDomainException.class);
        assertThat(throwable.getMessage()).contains("name");
        assertThat(crudService.storage()).isEmpty();
    }

    @Test
    void should_throw_validation_error_when_content_is_null() {
        var throwable = catchThrowable(() ->
            useCase.execute(input("Getting Started", PortalPageContentType.GRAVITEE_MARKDOWN, null, "/getting-started", 1))
        );

        assertThat(throwable).isInstanceOf(ValidationDomainException.class);
        assertThat(throwable.getMessage()).contains("content");
        assertThat(crudService.storage()).isEmpty();
    }

    @Test
    void should_store_declared_configuration_when_creating() {
        useCase.execute(openApiInput(declaredSwagger("https://api.example.com", false)));

        assertThat(storedViewerSettings()).isEqualTo(swaggerConfiguration("https://api.example.com", false));
    }

    @Test
    void should_default_to_redoc_when_creating_without_configuration() {
        useCase.execute(openApiInput(null));

        assertThat(storedViewerSettings()).isEqualTo(new RedocConfiguration());
    }

    @Test
    void should_keep_existing_configuration_when_omitted_on_update() {
        useCase.execute(openApiInput(declaredSwagger("https://api.example.com", false)));
        queryService.initWith(crudService.storage());

        useCase.execute(openApiInput(null));

        assertThat(storedViewerSettings()).isEqualTo(swaggerConfiguration("https://api.example.com", false));
    }

    @Test
    void should_replace_configuration_when_declared_on_update() {
        useCase.execute(openApiInput(declaredSwagger("https://api.example.com", false)));
        queryService.initWith(crudService.storage());

        useCase.execute(openApiInput(declaredRedoc("https://redoc.example.com")));

        assertThat(storedViewerSettings()).isEqualTo(new RedocConfiguration("https://redoc.example.com"));
    }

    @Test
    void should_reject_configuration_on_a_non_openapi_page() {
        var throwable = catchThrowable(() ->
            useCase.execute(
                new CreateOrUpdateApiDocumentationUseCase.Input(
                    AUDIT_INFO,
                    DOC_ID,
                    API_ID,
                    "Getting Started",
                    PortalPageContentType.GRAVITEE_MARKDOWN,
                    "# Hello",
                    "/getting-started",
                    1,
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
        var throwable = catchThrowable(() -> useCase.execute(openApiInput(declaredSwagger("https://api.example.com", true))));

        assertThat(throwable).isInstanceOf(ValidationDomainException.class);
        assertThat(throwable.getMessage()).contains("entrypointsAsServers");
        assertThat(crudService.storage()).isEmpty();
    }

    @Test
    void should_reject_a_swagger_block_declared_with_the_redoc_viewer() {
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
    void should_reject_a_try_it_url_that_is_not_an_http_url() {
        var throwable = catchThrowable(() -> useCase.execute(openApiInput(declaredSwagger("https:///petstore", false))));

        assertThat(throwable).isInstanceOf(ValidationDomainException.class);
        assertThat(throwable.getMessage()).contains("configuration.openapi.tryItURL must be empty, or an http or https URL with a host");
        assertThat(crudService.storage()).isEmpty();
    }

    @Test
    void should_accept_a_try_it_url_whose_scheme_is_uppercase() {
        useCase.execute(openApiInput(declaredSwagger("HTTP://api.example.com", false)));

        assertThat(crudService.storage()).hasSize(1);
    }

    @Test
    void should_reject_a_relative_try_it_url() {
        var throwable = catchThrowable(() -> useCase.execute(openApiInput(declaredSwagger("/my-api", false))));

        assertThat(throwable).isInstanceOf(ValidationDomainException.class);
        assertThat(throwable.getMessage()).contains("configuration.openapi.tryItURL must be empty, or an http or https URL with a host");
        assertThat(crudService.storage()).isEmpty();
    }

    private OpenApiConfiguration storedViewerSettings() {
        return ((OpenApiPageContent) crudService.storage().get(0)).getViewerSettings();
    }

    private static CreateOrUpdateApiDocumentationUseCase.Input openApiInput(DeclaredOpenApiConfiguration configuration) {
        return new CreateOrUpdateApiDocumentationUseCase.Input(
            AUDIT_INFO,
            DOC_ID,
            API_ID,
            "Payments API",
            PortalPageContentType.OPENAPI,
            "openapi: 3.0.0",
            "/payments",
            1,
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
