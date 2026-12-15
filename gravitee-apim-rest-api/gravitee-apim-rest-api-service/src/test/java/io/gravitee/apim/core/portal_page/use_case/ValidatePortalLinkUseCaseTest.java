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

import static org.assertj.core.api.Assertions.assertThat;

import fixtures.core.model.PortalFixtures;
import inmemory.ApiCrudServiceInMemory;
import inmemory.ApiProductQueryServiceInMemory;
import inmemory.PortalCrudServiceInMemory;
import inmemory.PortalNavigationItemSourceDomainServiceInMemory;
import inmemory.PortalNavigationItemsCrudServiceInMemory;
import inmemory.PortalNavigationItemsQueryServiceInMemory;
import inmemory.PortalPageContentQueryServiceInMemory;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.portal.domain_service.PortalAutomationScopeDomainService;
import io.gravitee.apim.core.portal.model.Portal;
import io.gravitee.apim.core.portal.model.PortalArea;
import io.gravitee.apim.core.portal.model.PortalId;
import io.gravitee.apim.core.portal.model.PortalVisibility;
import io.gravitee.apim.core.portal_page.domain_service.PortalLinkSyncDomainService;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationItemValidatorService;
import io.gravitee.apim.core.portal_page.model.NavigationItemReference;
import io.gravitee.apim.core.portal_page.model.PortalNavigationFolder;
import io.gravitee.apim.core.portal_page.model.PortalNavigationItemId;
import io.gravitee.apim.core.validation.Validator;
import io.gravitee.rest.api.service.common.HRIDToUUID;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ValidatePortalLinkUseCaseTest {

    private static final AuditInfo AUDIT_INFO = AuditInfo.builder()
        .organizationId("organization-id")
        .environmentId("environment-id")
        .actor(AuditActor.builder().userId("user-id").build())
        .build();
    private static final String PORTAL_HRID = "default-portal";
    private static final PortalId PORTAL_ID = PortalId.of(HRIDToUUID.portal().context(AUDIT_INFO).hrid(PORTAL_HRID).id());
    private static final String LINK_HRID = "external-docs";

    private final PortalNavigationItemsCrudServiceInMemory navCrudService = new PortalNavigationItemsCrudServiceInMemory();
    private final PortalNavigationItemsQueryServiceInMemory navQueryService = new PortalNavigationItemsQueryServiceInMemory(
        navCrudService.storage()
    );
    private final PortalCrudServiceInMemory portalCrudService = new PortalCrudServiceInMemory();

    private ValidatePortalLinkUseCase useCase;
    private CreateOrUpdatePortalLinkUseCase write;

    @BeforeEach
    void setUp() {
        var navigationItemValidator = new PortalNavigationItemValidatorService(
            navQueryService,
            new PortalPageContentQueryServiceInMemory(),
            new ApiProductQueryServiceInMemory(),
            new PortalNavigationItemSourceDomainServiceInMemory(),
            new ApiCrudServiceInMemory()
        );
        var syncDomainService = new PortalLinkSyncDomainService(navCrudService, navQueryService);
        var automationScope = new PortalAutomationScopeDomainService(portalCrudService, () -> false);
        useCase = new ValidatePortalLinkUseCase(navQueryService, navigationItemValidator, syncDomainService, automationScope);
        write = new CreateOrUpdatePortalLinkUseCase(navQueryService, navigationItemValidator, syncDomainService, automationScope);
    }

    @Test
    void should_return_no_errors_and_no_link_for_well_formed_input() {
        portalCrudService.initWith(
            List.of(PortalFixtures.aPortal(PORTAL_ID, AUDIT_INFO.environmentId(), AUDIT_INFO.organizationId(), "Default Portal"))
        );

        var output = useCase.execute(input("External Docs", "https://docs.example.com", "/projects/alpha", 1));

        assertThat(output.errors()).isEmpty();
        assertThat(output.link()).isNull();
    }

    @Test
    void should_warn_of_a_portal_not_created_yet_that_the_write_refuses() {
        var input = input("External Docs", "https://docs.example.com", "/projects/alpha", 1);

        var output = useCase.execute(input);
        var written = write.execute(input);

        assertThat(output.errors()).noneMatch(Validator.Error::isSevere);
        assertThat(output.errors())
            .extracting(Validator.Error::getMessage)
            .containsExactly("the portal to attach the link to does not exist in this environment");
        assertThat(written.errors())
            .filteredOn(Validator.Error::isSevere)
            .extracting(Validator.Error::getMessage)
            .containsExactly("the portal to attach the link to does not exist in this environment");
        assertThat(navCrudService.storage()).isEmpty();
    }

    @Test
    void should_surface_href_format_error() {
        var output = useCase.execute(input("External Docs", "not-a-url", "/projects/alpha", 1));

        assertThat(output.errors())
            .extracting(Validator.Error::getMessage)
            .anyMatch(m -> m.contains("url"));
    }

    @Test
    void should_surface_blank_name_error() {
        var output = useCase.execute(input("  ", "https://docs.example.com", "/projects/alpha", 1));

        assertThat(output.errors())
            .extracting(Validator.Error::getMessage)
            .anyMatch(m -> m.contains("title"));
    }

    @Test
    void should_surface_location_format_error() {
        var output = useCase.execute(input("External Docs", "https://docs.example.com", "projects/alpha", 1));

        assertThat(output.errors())
            .extracting(Validator.Error::getMessage)
            .anyMatch(m -> m.contains("location"));
    }

    @Test
    void should_surface_segment_conflict_without_throwing_so_dry_run_can_predict_the_apply_failure() {
        portalCrudService.initWith(
            List.of(PortalFixtures.aPortal(PORTAL_ID, AUDIT_INFO.environmentId(), AUDIT_INFO.organizationId(), "Default Portal"))
        );
        navCrudService.initWith(
            List.of(
                PortalNavigationFolder.builder()
                    .reference(new NavigationItemReference.PortalReference(PORTAL_ID))
                    .id(PortalNavigationItemId.of("22222222-2222-2222-2222-222222222222"))
                    .organizationId(AUDIT_INFO.organizationId())
                    .environmentId(AUDIT_INFO.environmentId())
                    .title(LINK_HRID)
                    .segment(LINK_HRID)
                    .area(PortalArea.TOP_NAVBAR)
                    .order(0)
                    .published(true)
                    .visibility(PortalVisibility.PUBLIC)
                    .build()
            )
        );

        var output = useCase.execute(input("External Docs", "https://docs.example.com", null, 1));

        assertThat(output.link()).isNull();
        assertThat(output.errors()).anyMatch(Validator.Error::isSevere);
        assertThat(output.errors())
            .extracting(Validator.Error::getMessage)
            .anyMatch(m -> m.contains("path segment"));
    }

    private static CreateOrUpdatePortalLinkUseCase.Input input(String name, String href, String location, Integer order) {
        return new CreateOrUpdatePortalLinkUseCase.Input(AUDIT_INFO, PORTAL_ID, LINK_HRID, name, href, location, order, null);
    }
}
