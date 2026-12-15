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
package io.gravitee.apim.core.portal.use_case;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import inmemory.ApiCrudServiceInMemory;
import inmemory.ApiProductQueryServiceInMemory;
import inmemory.PortalCrudServiceInMemory;
import inmemory.PortalListingCrudServiceInMemory;
import inmemory.PortalNavigationItemSourceDomainServiceInMemory;
import inmemory.PortalNavigationItemsCrudServiceInMemory;
import inmemory.PortalNavigationItemsQueryServiceInMemory;
import inmemory.PortalPageContentCrudServiceInMemory;
import inmemory.PortalPageContentQueryServiceInMemory;
import inmemory.ThemeCrudServiceInMemory;
import inmemory.ThemeQueryServiceInMemory;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.exception.NotFoundDomainException;
import io.gravitee.apim.core.portal.domain_service.PortalAutomationScopeDomainService;
import io.gravitee.apim.core.portal.domain_service.PortalNavigationSyncDomainService;
import io.gravitee.apim.core.portal.domain_service.ValidatePortalDomainService;
import io.gravitee.apim.core.portal.domain_service.ValidatePortalWriteDomainService;
import io.gravitee.apim.core.portal.domain_service.navigation.plan.NavigationSyncPlanExecutor;
import io.gravitee.apim.core.portal.model.NavigationPath;
import io.gravitee.apim.core.portal.model.Portal;
import io.gravitee.apim.core.portal.model.PortalArea;
import io.gravitee.apim.core.portal.model.PortalId;
import io.gravitee.apim.core.portal.model.PortalNavigationStructure;
import io.gravitee.apim.core.portal.model.PortalVisibility;
import io.gravitee.apim.core.portal.query_service.AutomationManagedNavigationItemsQueryService;
import io.gravitee.apim.core.portal_page.domain_service.PortalDocumentationSyncDomainService;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationItemValidatorService;
import io.gravitee.apim.core.portal_page.domain_service.reconciliation.HomepageReconciler;
import io.gravitee.apim.core.theme.domain_service.CurrentThemeDomainService;
import io.gravitee.rest.api.service.common.HRIDToUUID;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ValidatePortalUseCaseTest {

    private static final AuditInfo AUDIT_INFO = AuditInfo.builder()
        .organizationId("organization-id")
        .environmentId("environment-id")
        .actor(AuditActor.builder().userId("user-id").build())
        .build();
    private static final String PORTAL_HRID = "default-portal";
    private static final Portal PORTAL = Portal.of(
        PortalId.of(HRIDToUUID.portal().context(AUDIT_INFO).hrid(PORTAL_HRID).id()),
        AUDIT_INFO.environmentId(),
        AUDIT_INFO.organizationId(),
        "Default Portal"
    );

    private final PortalCrudServiceInMemory portalCrudService = new PortalCrudServiceInMemory();
    private final PortalNavigationItemsCrudServiceInMemory navCrudService = new PortalNavigationItemsCrudServiceInMemory();
    private final PortalNavigationItemsQueryServiceInMemory navQueryService = new PortalNavigationItemsQueryServiceInMemory(
        navCrudService.storage()
    );
    private final PortalPageContentCrudServiceInMemory pageContentCrudService = new PortalPageContentCrudServiceInMemory();
    private final PortalPageContentQueryServiceInMemory pageContentQueryService = new PortalPageContentQueryServiceInMemory();
    private final ThemeCrudServiceInMemory themeCrudService = new ThemeCrudServiceInMemory();
    private final PortalAutomationScopeDomainService scopeEnforcer = new PortalAutomationScopeDomainService(portalCrudService, () -> false);
    private final PortalNavigationItemValidatorService navigationValidator = new PortalNavigationItemValidatorService(
        navQueryService,
        pageContentQueryService,
        new ApiProductQueryServiceInMemory(),
        new PortalNavigationItemSourceDomainServiceInMemory(),
        new ApiCrudServiceInMemory()
    );
    private final PortalNavigationSyncDomainService navigationSync = new PortalNavigationSyncDomainService(
        navQueryService,
        new AutomationManagedNavigationItemsQueryService(new PortalListingCrudServiceInMemory(), navQueryService),
        new NavigationSyncPlanExecutor(navCrudService, navQueryService, pageContentCrudService),
        navigationValidator
    );
    private final ValidatePortalWriteDomainService writeValidator = new ValidatePortalWriteDomainService(
        new ValidatePortalDomainService(scopeEnforcer),
        portalCrudService,
        navigationSync,
        themeCrudService
    );
    private final CreateOrUpdatePortalUseCase write = new CreateOrUpdatePortalUseCase(
        writeValidator,
        portalCrudService,
        navigationSync,
        pageContentQueryService,
        new PortalDocumentationSyncDomainService(
            navCrudService,
            navQueryService,
            new HomepageReconciler(navQueryService, navCrudService, pageContentCrudService),
            navigationValidator
        ),
        scopeEnforcer,
        themeCrudService,
        new CurrentThemeDomainService(new ThemeQueryServiceInMemory(themeCrudService), themeCrudService)
    );
    private ValidatePortalUseCase useCase;

    @BeforeEach
    void setUp() {
        portalCrudService.reset();
        navCrudService.reset();
        themeCrudService.reset();
        useCase = new ValidatePortalUseCase(writeValidator);
    }

    @Nested
    class WhatTheWriteRefuses {

        @BeforeEach
        void givenAStoredPortal() {
            portalCrudService.initWith(List.of(PORTAL));
        }

        @Test
        void should_report_a_public_folder_under_a_private_one() {
            assertReportsTheWriteRefusal(
                withTopNavbar(
                    new NavigationPath("/p", null, null, PortalVisibility.PRIVATE),
                    new NavigationPath("/p/q", null, null, PortalVisibility.PUBLIC)
                ),
                "must be PUBLIC to create a public child item"
            );
        }

        @Test
        void should_report_a_blank_folder_title() {
            assertReportsTheWriteRefusal(withTopNavbar(new NavigationPath("/t", " ")), "The title field is required and cannot be blank.");
        }

        @Test
        void should_warn_of_an_active_theme_not_created_yet() {
            var refusal = assertWarnsOfTheWriteRefusal(
                new CreateOrUpdatePortalUseCase.Input(AUDIT_INFO, PORTAL, PortalNavigationStructure.empty(), "ghost"),
                "Theme [ ghost ] not found"
            );

            assertThat(refusal).isInstanceOf(NotFoundDomainException.class);
        }

        private void assertReportsTheWriteRefusal(CreateOrUpdatePortalUseCase.Input input, String expectedInMessage) {
            assertReportsTheWriteRefusal(input, expectedInMessage, true);
        }

        /** A dependency the same apply may create: the dry run warns of it, the write still refuses. */
        private Throwable assertWarnsOfTheWriteRefusal(CreateOrUpdatePortalUseCase.Input input, String expectedInMessage) {
            return assertReportsTheWriteRefusal(input, expectedInMessage, false);
        }

        private Throwable assertReportsTheWriteRefusal(CreateOrUpdatePortalUseCase.Input input, String expectedInMessage, boolean severe) {
            var storedPortals = List.copyOf(portalCrudService.storage());
            var storedNavigation = List.copyOf(navCrudService.storage());

            var output = useCase.execute(input);

            assertThat(portalCrudService.storage()).containsExactlyElementsOf(storedPortals);
            assertThat(navCrudService.storage()).containsExactlyElementsOf(storedNavigation);
            var refusal = catchThrowable(() -> write.execute(input));
            assertThat(refusal).hasMessageContaining(expectedInMessage);
            assertThat(output.errors())
                .singleElement()
                .satisfies(error -> {
                    assertThat(error.isSevere()).isEqualTo(severe);
                    assertThat(error.getMessage()).isEqualTo(refusal.getMessage());
                });
            return refusal;
        }

        private static CreateOrUpdatePortalUseCase.Input withTopNavbar(NavigationPath... paths) {
            return new CreateOrUpdatePortalUseCase.Input(AUDIT_INFO, PORTAL, PortalNavigationStructure.ofTopNavbar(List.of(paths)));
        }
    }

    @Test
    void should_return_portal_and_no_errors_for_well_formed_input() {
        var output = useCase.execute(
            new CreateOrUpdatePortalUseCase.Input(
                AUDIT_INFO,
                PORTAL,
                PortalNavigationStructure.ofTopNavbar(
                    List.of(new NavigationPath("/docs", null), new NavigationPath("/docs/getting-started", null))
                )
            )
        );

        assertThat(output.portal()).isEqualTo(PORTAL);
        assertThat(output.errors()).isEmpty();
    }

    @Test
    void should_surface_path_format_errors_with_indexed_field_name() {
        var output = useCase.execute(
            new CreateOrUpdatePortalUseCase.Input(
                AUDIT_INFO,
                PORTAL,
                PortalNavigationStructure.ofTopNavbar(List.of(new NavigationPath("/valid", null), new NavigationPath("bad-path", null)))
            )
        );

        assertThat(output.errors()).anyMatch(e -> e.getMessage().contains("structure.topNavbar[1].path"));
    }

    @Test
    void should_echo_navigation_in_output() {
        var nav = List.of(new NavigationPath("/docs", null));
        var structure = PortalNavigationStructure.ofTopNavbar(nav);
        var output = useCase.execute(new CreateOrUpdatePortalUseCase.Input(AUDIT_INFO, PORTAL, structure));

        assertThat(output.structure().forArea(PortalArea.TOP_NAVBAR)).containsExactlyElementsOf(nav);
        assertThat(output.errors()).isEmpty();
    }
}
