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

import static fixtures.core.model.PortalNavigationItemFixtures.PORTAL_REFERENCE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import fixtures.core.model.PortalFixtures;
import fixtures.core.model.PortalNavigationItemFixtures;
import inmemory.InstallationAccessQueryServiceInMemory;
import inmemory.PortalAddressDomainServiceInMemory;
import inmemory.PortalCrudServiceInMemory;
import inmemory.PortalListingCrudServiceInMemory;
import inmemory.PortalNavigationItemsCrudServiceInMemory;
import inmemory.PortalNavigationItemsQueryServiceInMemory;
import inmemory.PortalPageContentCrudServiceInMemory;
import inmemory.PortalPageContentQueryServiceInMemory;
import inmemory.ThemeCrudServiceInMemory;
import inmemory.ThemeQueryServiceInMemory;
import io.gravitee.apim.core.access_point.model.AccessPoint;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.installation.model.InstallationType;
import io.gravitee.apim.core.portal.domain_service.PortalAutomationProperties;
import io.gravitee.apim.core.portal.domain_service.PortalAutomationScopeDomainService;
import io.gravitee.apim.core.portal.domain_service.PortalContentOwnershipDomainService;
import io.gravitee.apim.core.portal.domain_service.PortalNavigationSyncDomainService;
import io.gravitee.apim.core.portal.domain_service.PortalUrlDomainService;
import io.gravitee.apim.core.portal.domain_service.ValidatePortalDomainService;
import io.gravitee.apim.core.portal.domain_service.ValidatePortalWriteDomainService;
import io.gravitee.apim.core.portal.domain_service.navigation.plan.NavigationSyncPlanExecutor;
import io.gravitee.apim.core.portal.model.NavigationPath;
import io.gravitee.apim.core.portal.model.Portal;
import io.gravitee.apim.core.portal.model.PortalArea;
import io.gravitee.apim.core.portal.model.PortalHostTemplate;
import io.gravitee.apim.core.portal.model.PortalId;
import io.gravitee.apim.core.portal.model.PortalNavigationStructure;
import io.gravitee.apim.core.portal.model.PortalVisibility;
import io.gravitee.apim.core.portal.query_service.AutomationManagedNavigationItemsQueryService;
import io.gravitee.apim.core.portal_page.domain_service.PortalDocumentationSyncDomainService;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationItemValidatorService;
import io.gravitee.apim.core.portal_page.domain_service.reconciliation.HomepageReconciler;
import io.gravitee.apim.core.portal_page.model.NavigationItemReference;
import io.gravitee.apim.core.portal_page.model.PortalNavigationItem;
import io.gravitee.apim.core.portal_page.model.PortalNavigationItemType;
import io.gravitee.apim.core.theme.domain_service.CurrentThemeDomainService;
import io.gravitee.apim.core.theme.model.Theme;
import io.gravitee.apim.core.theme.model.ThemeAutomationMetadata;
import io.gravitee.apim.core.theme.model.ThemeType;
import io.gravitee.rest.api.service.common.HRIDToUUID;
import java.net.URL;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class CreateOrUpdatePortalUseCaseTest {

    private static final AuditInfo AUDIT_INFO = AuditInfo.builder()
        .organizationId("organization-id")
        .environmentId("environment-id")
        .actor(AuditActor.builder().userId("user-id").build())
        .build();

    private static final PortalId DEFAULT_PORTAL_ID = PortalId.of("00000000-0000-0000-0000-0000000000d1");

    private final PortalCrudServiceInMemory portalCrudService = new PortalCrudServiceInMemory();
    private final InstallationAccessQueryServiceInMemory installationAccessQueryService = new InstallationAccessQueryServiceInMemory();
    private final PortalNavigationItemsCrudServiceInMemory navCrudService = new PortalNavigationItemsCrudServiceInMemory();
    private final PortalNavigationItemsQueryServiceInMemory navQueryService = new PortalNavigationItemsQueryServiceInMemory(
        navCrudService.storage()
    );
    private final PortalPageContentCrudServiceInMemory pageContentCrudService = new PortalPageContentCrudServiceInMemory();
    private final PortalPageContentQueryServiceInMemory pageContentQueryService = new PortalPageContentQueryServiceInMemory();
    private final PortalListingCrudServiceInMemory portalListingCrudService = new PortalListingCrudServiceInMemory();
    private final ThemeCrudServiceInMemory themeCrudService = new ThemeCrudServiceInMemory();
    private final ThemeQueryServiceInMemory themeQueryService = new ThemeQueryServiceInMemory(themeCrudService);
    private PortalAddressDomainServiceInMemory addresses;
    private CreateOrUpdatePortalUseCase useCase;

    @BeforeEach
    void setUp() {
        installationAccessQueryService.withPortalUrl(AUDIT_INFO.environmentId(), "https://portal.acme.io");
        installationAccessQueryService.withPortalUrl("other-env", "https://other.acme.io");
        useCase = aUseCase(portalCrudService, () -> false);
    }

    private CreateOrUpdatePortalUseCase aUseCase(PortalCrudServiceInMemory portals, PortalAutomationProperties properties) {
        var scopeEnforcer = new PortalAutomationScopeDomainService(portals, properties);
        addresses = new PortalAddressDomainServiceInMemory(portals, installationAccessQueryService);
        return new CreateOrUpdatePortalUseCase(
            new ValidatePortalWriteDomainService(
                new ValidatePortalDomainService(scopeEnforcer, new PortalUrlDomainService(installationAccessQueryService)),
                portals,
                new PortalNavigationSyncDomainService(
                    navQueryService,
                    new AutomationManagedNavigationItemsQueryService(portalListingCrudService, navQueryService),
                    new NavigationSyncPlanExecutor(navCrudService, navQueryService, pageContentCrudService),
                    mock(PortalNavigationItemValidatorService.class)
                ),
                themeCrudService
            ),
            portals,
            new PortalNavigationSyncDomainService(
                navQueryService,
                new AutomationManagedNavigationItemsQueryService(portalListingCrudService, navQueryService),
                new NavigationSyncPlanExecutor(navCrudService, navQueryService, pageContentCrudService),
                mock(PortalNavigationItemValidatorService.class)
            ),
            pageContentQueryService,
            new PortalDocumentationSyncDomainService(
                navCrudService,
                navQueryService,
                new HomepageReconciler(navQueryService, navCrudService, pageContentCrudService),
                mock(PortalNavigationItemValidatorService.class)
            ),
            scopeEnforcer,
            themeCrudService,
            new CurrentThemeDomainService(themeQueryService, themeCrudService),
            addresses,
            new PortalContentOwnershipDomainService(portals, navCrudService)
        );
    }

    @AfterEach
    void tearDown() {
        installationAccessQueryService.reset();
        portalCrudService.reset();
        navCrudService.reset();
        pageContentCrudService.reset();
        pageContentQueryService.reset();
    }

    private static CreateOrUpdatePortalUseCase.Input inputFor(AuditInfo auditInfo, Portal portal) {
        return inputFor(auditInfo, portal, PortalNavigationStructure.empty(), null);
    }

    private static CreateOrUpdatePortalUseCase.Input inputFor(AuditInfo auditInfo, Portal portal, PortalNavigationStructure structure) {
        return inputFor(auditInfo, portal, structure, null);
    }

    private static CreateOrUpdatePortalUseCase.Input inputFor(
        AuditInfo auditInfo,
        Portal portal,
        PortalNavigationStructure structure,
        String activeThemeHrid
    ) {
        return new CreateOrUpdatePortalUseCase.Input(auditInfo, portal.getId(), portal.getName(), structure, activeThemeHrid);
    }

    @Test
    void should_create_when_not_existing() {
        var portal = PortalFixtures.aPortal();

        var output = useCase.execute(inputFor(AUDIT_INFO, portal));

        assertThat(output.portal()).isEqualTo(portal);
        assertThat(portalCrudService.storage()).containsExactly(portal);
    }

    @Test
    void should_update_when_existing() {
        var existing = PortalFixtures.aPortal();
        portalCrudService.initWith(java.util.List.of(existing));
        var renamed = PortalFixtures.aPortal(existing.getId(), existing.getEnvironmentId(), existing.getOrganizationId(), "Renamed Portal");

        var output = useCase.execute(inputFor(AUDIT_INFO, renamed));

        assertThat(output.portal().getName()).isEqualTo("Renamed Portal");
        assertThat(portalCrudService.storage()).hasSize(1).containsExactly(renamed);
    }

    private PortalNavigationItem aLegacyFolder() {
        var folder = PortalNavigationItemFixtures.aFolder("Legacy").toBuilder().environmentId(AUDIT_INFO.environmentId()).build();
        navCrudService.initWith(List.of(folder));
        return folder;
    }

    private NavigationItemReference storedReferenceOf(PortalNavigationItem item) {
        return navCrudService
            .storage()
            .stream()
            .filter(stored -> stored.getId().equals(item.getId()))
            .findFirst()
            .orElseThrow()
            .getReference();
    }

    @Test
    void should_give_the_first_portal_of_an_environment_its_orphan_content() {
        var legacyFolder = aLegacyFolder();
        var portal = PortalFixtures.aPortal();

        useCase.execute(inputFor(AUDIT_INFO, portal));

        assertThat(storedReferenceOf(legacyFolder)).isEqualTo(new NavigationItemReference.PortalReference(portal.getId()));
    }

    @Test
    void should_give_orphan_content_to_the_default_portal_when_a_portal_is_created_next_to_others() throws Exception {
        var legacyFolder = aLegacyFolder();
        var defaultPortal = Portal.of(
            PortalId.of("00000000-0000-0000-0000-0000000000d1"),
            AUDIT_INFO.environmentId(),
            AUDIT_INFO.organizationId(),
            "Developer Portal",
            PortalNavigationStructure.empty(),
            null,
            true,
            "default-portal-access-point"
        );
        // Not alone, so the default portal is kept rather than replaced
        var otherPortal = PortalFixtures.aPortal(
            PortalId.of("00000000-0000-0000-0000-0000000000b2"),
            AUDIT_INFO.environmentId(),
            AUDIT_INFO.organizationId(),
            "Other portal"
        );
        portalCrudService.initWith(List.of(defaultPortal, otherPortal));

        aUseCase(portalCrudService, () -> true).execute(inputFor(AUDIT_INFO, PortalFixtures.aPortal()));

        assertThat(storedReferenceOf(legacyFolder)).isEqualTo(new NavigationItemReference.PortalReference(defaultPortal.getId()));
    }

    @Test
    void should_adopt_orphan_content_left_by_an_interrupted_replacement_on_the_next_put() {
        var legacyFolder = aLegacyFolder();
        var existing = PortalFixtures.aPortal();
        portalCrudService.initWith(List.of(existing));

        useCase.execute(inputFor(AUDIT_INFO, existing));

        assertThat(storedReferenceOf(legacyFolder)).isEqualTo(new NavigationItemReference.PortalReference(existing.getId()));
    }

    @Test
    void should_keep_stored_default_marker_and_access_point_on_update() throws Exception {
        var storedAccessPointId = "stored-access-point";
        var stored = Portal.of(
            PortalFixtures.PORTAL_ID,
            "environment-id",
            "organization-id",
            "Default Portal",
            PortalNavigationStructure.empty(),
            null,
            true,
            storedAccessPointId
        );
        portalCrudService.initWith(List.of(stored));
        var upsert = PortalFixtures.aPortal(stored.getId(), stored.getEnvironmentId(), stored.getOrganizationId(), "Renamed Portal");

        var output = useCase.execute(inputFor(AUDIT_INFO, upsert));

        assertThat(output.portal().getName()).isEqualTo("Renamed Portal");
        assertThat(output.portal().isDefault()).isTrue();
        assertThat(output.portal().getAccessPointId()).isEqualTo(storedAccessPointId);
        assertThat(portalCrudService.storage())
            .singleElement()
            .satisfies(saved -> {
                assertThat(saved.getName()).isEqualTo("Renamed Portal");
                assertThat(saved.isDefault()).isTrue();
                assertThat(saved.getAccessPointId()).isEqualTo(storedAccessPointId);
            });
    }

    @Test
    void should_create_a_non_default_portal_with_the_resolved_url() {
        var output = useCase.execute(inputFor(AUDIT_INFO, PortalFixtures.aPortal()));

        assertThat(output.portal().isDefault()).isFalse();
        assertThat(urlOf(output.portal())).hasToString("https://portal.acme.io/next");
        assertThat(portalCrudService.storage())
            .singleElement()
            .satisfies(saved -> assertThat(saved.getAccessPointId()).isEqualTo(output.portal().getAccessPointId()));
    }

    @Test
    void should_create_a_portal_on_a_generated_host_when_a_template_is_configured() {
        installationAccessQueryService.withPortalHostTemplate(PortalHostTemplate.parse("{portal-slug}.portals.acme.io"));
        var portal = Portal.create(
            PortalId.random(),
            AUDIT_INFO.environmentId(),
            AUDIT_INFO.organizationId(),
            "Partners",
            PortalFixtures.PORTAL_ACCESS_POINT_ID
        );

        var output = useCase.execute(inputFor(AUDIT_INFO, portal));

        assertThat(urlOf(output.portal())).hasToString("https://partners.portals.acme.io/next");
    }

    @Test
    void should_keep_the_access_point_of_the_default_portal_it_replaces_when_a_template_is_configured() {
        installationAccessQueryService.withPortalHostTemplate(PortalHostTemplate.parse("{portal-slug}.portals.acme.io"));
        portalCrudService.initWith(List.of(aDefaultPortal()));

        var output = useCase.execute(inputFor(AUDIT_INFO, PortalFixtures.aPortal()));

        assertThat(output.portal().getAccessPointId()).isEqualTo(PortalFixtures.PORTAL_ACCESS_POINT_ID);
        assertThat(addresses.accessPoints().storage()).isEmpty();
    }

    @Test
    void should_keep_the_access_point_of_an_existing_portal_when_a_template_is_configured() {
        var portal = PortalFixtures.aPortal();
        portalCrudService.initWith(List.of(portal));
        installationAccessQueryService.withPortalHostTemplate(PortalHostTemplate.parse("{portal-slug}.portals.acme.io"));

        var output = useCase.execute(inputFor(AUDIT_INFO, portal));

        assertThat(output.portal().getAccessPointId()).isEqualTo(portal.getAccessPointId());
    }

    @Test
    void should_create_a_portal_without_access_point_on_a_multi_tenant_installation() {
        installationAccessQueryService.withPortalHostTemplate(PortalHostTemplate.parse("{portal-slug}.portals.acme.io"));
        addresses.installationType().set(InstallationType.MULTI_TENANT);

        var output = useCase.execute(inputFor(AUDIT_INFO, PortalFixtures.aPortal()));

        assertThat(output.portal().getAccessPointId()).isNull();
        assertThat(portalCrudService.storage()).singleElement().extracting(Portal::getAccessPointId).isNull();
        assertThat(addresses.accessPoints().storage()).isEmpty();
    }

    @Test
    void should_refuse_a_new_portal_whose_url_cannot_be_resolved() {
        installationAccessQueryService.reset();

        assertThatThrownBy(() -> useCase.execute(inputFor(AUDIT_INFO, PortalFixtures.aPortal())))
            .isInstanceOf(ValidationDomainException.class)
            .hasMessageContaining("portal URL");
        assertThat(portalCrudService.storage()).isEmpty();
    }

    @Test
    void should_update_an_existing_portal_even_when_the_url_cannot_be_resolved() {
        var existing = PortalFixtures.aPortal();
        portalCrudService.initWith(List.of(existing));
        installationAccessQueryService.reset();

        var output = useCase.execute(
            inputFor(
                AUDIT_INFO,
                PortalFixtures.aPortal(existing.getId(), existing.getEnvironmentId(), existing.getOrganizationId(), "Renamed Portal")
            )
        );

        assertThat(output.portal().getName()).isEqualTo("Renamed Portal");
        assertThat(output.portal().getAccessPointId()).isEqualTo(existing.getAccessPointId());
    }

    @Test
    void should_be_idempotent_when_put_twice() {
        var portal = PortalFixtures.aPortal();

        var first = useCase.execute(inputFor(AUDIT_INFO, portal));
        var second = useCase.execute(inputFor(AUDIT_INFO, portal));

        assertThat(first.portal()).isEqualTo(second.portal());
        assertThat(portalCrudService.storage()).hasSize(1).containsExactly(portal);
    }

    @Test
    void should_not_consider_an_id_match_in_a_different_environment_as_existing() {
        var existing = PortalFixtures.aPortal();
        portalCrudService.initWith(java.util.List.of(existing));

        var otherEnvAudit = AuditInfo.builder()
            .organizationId("organization-id")
            .environmentId("other-env")
            .actor(AuditActor.builder().userId("user-id").build())
            .build();
        var inOtherEnv = PortalFixtures.aPortal(existing.getId(), "other-env", "organization-id", "Other Env Portal");

        var output = useCase.execute(inputFor(otherEnvAudit, inOtherEnv));

        assertThat(output.portal()).isEqualTo(inOtherEnv);
        assertThat(portalCrudService.storage()).hasSize(2);
        assertThat(portalCrudService.storage().stream().map(Portal::getEnvironmentId).toList()).containsExactlyInAnyOrder(
            "environment-id",
            "other-env"
        );
    }

    @Test
    void should_sync_navigation_against_top_navbar_folders() {
        var defaultPortalId = io.gravitee.apim.core.portal.model.PortalId.of(
            io.gravitee.rest.api.service.common.HRIDToUUID.portal().context(AUDIT_INFO).hrid("default-portal").id()
        );
        var portal = PortalFixtures.aPortal(defaultPortalId, AUDIT_INFO.environmentId(), AUDIT_INFO.organizationId(), "Default Portal");

        useCase.execute(
            inputFor(
                AUDIT_INFO,
                portal,
                PortalNavigationStructure.ofTopNavbar(
                    List.of(new NavigationPath("/projects/alpha", "Alpha"), new NavigationPath("/projects/beta", null))
                )
            )
        );

        assertThat(navCrudService.storage()).hasSize(3);
        assertThat(navCrudService.storage()).allMatch(item -> item.getArea() == PortalArea.TOP_NAVBAR);
        assertThat(navCrudService.storage()).allMatch(item -> item.getType() == PortalNavigationItemType.FOLDER);
        assertThat(
            navCrudService
                .storage()
                .stream()
                .map(it -> it.getTitle())
                .toList()
        ).containsExactlyInAnyOrder("projects", "Alpha", "beta");
    }

    @Test
    void should_throw_when_navigation_path_is_invalid() {
        var portal = PortalFixtures.aPortal();

        assertThatThrownBy(() ->
            useCase.execute(
                inputFor(
                    AUDIT_INFO,
                    portal,
                    PortalNavigationStructure.ofTopNavbar(List.of(new NavigationPath("/valid", null), new NavigationPath("bad-path", null)))
                )
            )
        )
            .isInstanceOf(ValidationDomainException.class)
            .hasMessageContaining("structure.topNavbar[1].path");
    }

    @Test
    void should_return_empty_errors_when_navigation_is_valid() {
        var portal = PortalFixtures.aPortal();

        var output = useCase.execute(
            inputFor(AUDIT_INFO, portal, PortalNavigationStructure.ofTopNavbar(List.of(new NavigationPath("/docs", null))))
        );

        assertThat(output.errors()).isEmpty();
    }

    @Test
    void should_persist_navigation_array_on_portal_row() {
        var portal = PortalFixtures.aPortal();
        var input = PortalNavigationStructure.ofTopNavbar(List.of(new NavigationPath("/a", "A"), new NavigationPath("/b", null)));

        var output = useCase.execute(inputFor(AUDIT_INFO, portal, input));

        assertThat(output.portal().getNavigationStructure().forArea(PortalArea.TOP_NAVBAR))
            .extracting(NavigationPath::path)
            .containsExactly("/a", "/b");
        assertThat(portalCrudService.storage()).hasSize(1);
        assertThat(portalCrudService.storage().get(0).getNavigationStructure().forArea(PortalArea.TOP_NAVBAR))
            .extracting(NavigationPath::path)
            .containsExactly("/a", "/b");
        assertThat(output.structure()).isEqualTo(output.portal().getNavigationStructure());
    }

    @Test
    void should_use_previously_persisted_to_skip_unmanaged_folders_on_delete() {
        var portal = PortalFixtures.aPortal();
        useCase.execute(inputFor(AUDIT_INFO, portal, PortalNavigationStructure.ofTopNavbar(List.of(new NavigationPath("/managed", null)))));
        var unmanaged = io.gravitee.apim.core.portal_page.model.PortalNavigationFolder.builder()
            .reference(PORTAL_REFERENCE)
            .id(io.gravitee.apim.core.portal_page.model.PortalNavigationItemId.random())
            .organizationId(AUDIT_INFO.organizationId())
            .environmentId(AUDIT_INFO.environmentId())
            .title("manual")
            .segment("manual")
            .area(PortalArea.TOP_NAVBAR)
            .order(1)
            .published(true)
            .visibility(io.gravitee.apim.core.portal.model.PortalVisibility.PUBLIC)
            .build();
        unmanaged.markAsRoot();
        navCrudService.initWith(List.of(unmanaged));

        useCase.execute(inputFor(AUDIT_INFO, portal, PortalNavigationStructure.ofTopNavbar(List.of())));

        assertThat(navCrudService.storage()).contains(unmanaged);
        assertThat(
            navCrudService
                .storage()
                .stream()
                .anyMatch(it -> "managed".equals(it.getTitle()))
        ).isFalse();
    }

    @Test
    void should_reject_portal_when_environment_already_has_a_different_portal() {
        portalCrudService.initWith(
            List.of(
                PortalFixtures.aPortal(
                    io.gravitee.apim.core.portal.model.PortalId.of("00000000-0000-0000-0000-0000000000b1"),
                    AUDIT_INFO.environmentId(),
                    AUDIT_INFO.organizationId(),
                    "Established"
                )
            )
        );
        var incoming = PortalFixtures.aPortal();

        assertThatThrownBy(() -> useCase.execute(inputFor(AUDIT_INFO, incoming)))
            .isInstanceOf(ValidationDomainException.class)
            .hasMessageContaining("hrid")
            .hasMessageContaining("established portal");
    }

    private static Portal aDefaultPortal(PortalNavigationStructure structure, String activeThemeId) {
        return Portal.of(
            DEFAULT_PORTAL_ID,
            AUDIT_INFO.environmentId(),
            AUDIT_INFO.organizationId(),
            "Developer Portal",
            structure,
            activeThemeId,
            true,
            PortalFixtures.PORTAL_ACCESS_POINT_ID
        );
    }

    private static Portal aDefaultPortal() {
        return aDefaultPortal(PortalNavigationStructure.empty(), null);
    }

    private PortalNavigationItem aFolderOfTheDefaultPortal(int order, PortalVisibility visibility) {
        var folder = PortalNavigationItemFixtures.aFolder("Seeded")
            .toBuilder()
            .environmentId(AUDIT_INFO.environmentId())
            .reference(new NavigationItemReference.PortalReference(DEFAULT_PORTAL_ID))
            .order(order)
            .visibility(visibility)
            .build();
        navCrudService.initWith(List.of(folder));
        return folder;
    }

    @Test
    void should_replace_the_default_portal_when_it_is_alone() {
        portalCrudService.initWith(List.of(aDefaultPortal()));
        var portal = PortalFixtures.aPortal();

        var output = useCase.execute(inputFor(AUDIT_INFO, portal));

        assertThat(output.portal().getId()).isEqualTo(portal.getId());
        assertThat(output.portal().isDefault()).isFalse();
        assertThat(portalCrudService.storage())
            .singleElement()
            .satisfies(stored -> {
                assertThat(stored.getId()).isEqualTo(portal.getId());
                assertThat(stored.isDefault()).isFalse();
            });
    }

    @Test
    void should_replace_the_default_portal_with_multiple_portals_allowed() {
        portalCrudService.initWith(List.of(aDefaultPortal()));
        var portal = PortalFixtures.aPortal();

        aUseCase(portalCrudService, () -> true).execute(inputFor(AUDIT_INFO, portal));

        assertThat(portalCrudService.storage()).singleElement().extracting(Portal::getId).isEqualTo(portal.getId());
    }

    @Test
    void should_not_replace_the_default_portal_when_it_is_not_alone() {
        var otherPortal = PortalFixtures.aPortal(
            PortalId.of("00000000-0000-0000-0000-0000000000b1"),
            AUDIT_INFO.environmentId(),
            AUDIT_INFO.organizationId(),
            "Other"
        );
        portalCrudService.initWith(List.of(aDefaultPortal(), otherPortal));
        var portal = PortalFixtures.aPortal();

        aUseCase(portalCrudService, () -> true).execute(inputFor(AUDIT_INFO, portal));

        assertThat(portalCrudService.storage())
            .extracting(Portal::getId)
            .containsExactlyInAnyOrder(DEFAULT_PORTAL_ID, otherPortal.getId(), portal.getId());
    }

    @Test
    void should_not_touch_the_default_portal_on_an_update() {
        var defaultPortal = aDefaultPortal();
        portalCrudService.initWith(List.of(defaultPortal));
        var folder = aFolderOfTheDefaultPortal(0, PortalVisibility.PUBLIC);

        useCase.execute(inputFor(AUDIT_INFO, defaultPortal));

        assertThat(portalCrudService.storage())
            .singleElement()
            .satisfies(stored -> {
                assertThat(stored.getId()).isEqualTo(DEFAULT_PORTAL_ID);
                assertThat(stored.isDefault()).isTrue();
            });
        assertThat(storedReferenceOf(folder)).isEqualTo(new NavigationItemReference.PortalReference(DEFAULT_PORTAL_ID));
    }

    @Test
    void should_output_the_portal_as_a_get_reads_it() {
        var themeHrid = "brand-theme";
        var themeId = HRIDToUUID.portalTheme().context(AUDIT_INFO).hrid(themeHrid).id();
        themeCrudService.initWith(
            List.of(
                aTheme(themeId, ThemeType.PORTAL_NEXT, false).toBuilder().automationMetadata(new ThemeAutomationMetadata(themeHrid)).build()
            )
        );
        var portalId = PortalId.of(HRIDToUUID.portal().context(AUDIT_INFO).hrid("default-portal").id());
        var portal = PortalFixtures.aPortal(portalId, AUDIT_INFO.environmentId(), AUDIT_INFO.organizationId(), "Default Portal");
        // A deprecated navigation, as the Automation API turns it into the top navbar: the parent folder is not declared
        var declared = PortalNavigationStructure.ofTopNavbar(
            List.of(new NavigationPath("/projects/alpha", "Alpha"), new NavigationPath("/projects/beta", null))
        );

        var written = useCase.execute(inputFor(AUDIT_INFO, portal, declared, themeHrid));
        var read = new GetPortalUseCase(portalCrudService, themeCrudService).execute(new GetPortalUseCase.Input(AUDIT_INFO, portalId));

        assertThat(new GetPortalUseCase.Output(written.portal(), written.structure(), written.activeThemeHrid())).isEqualTo(read);
    }

    @Test
    void should_keep_the_declared_structure_and_theme_when_replacing() {
        var declaredThemeHrid = "brand-theme";
        var declaredThemeId = HRIDToUUID.portalTheme().context(AUDIT_INFO).hrid(declaredThemeHrid).id();
        var defaultPortalThemeId = "44444444-4444-4444-4444-444444444444";
        themeCrudService.initWith(
            List.of(aTheme(declaredThemeId, ThemeType.PORTAL_NEXT, false), aTheme(defaultPortalThemeId, ThemeType.PORTAL_NEXT, true))
        );
        portalCrudService.initWith(
            List.of(aDefaultPortal(PortalNavigationStructure.ofTopNavbar(List.of(new NavigationPath("/old", "Old"))), defaultPortalThemeId))
        );
        var declared = PortalNavigationStructure.ofTopNavbar(List.of(new NavigationPath("/docs", "Docs")));

        var output = useCase.execute(inputFor(AUDIT_INFO, PortalFixtures.aPortal(), declared, declaredThemeHrid));

        assertThat(output.structure()).isEqualTo(declared);
        assertThat(output.activeThemeHrid()).isEqualTo(declaredThemeHrid);
        assertThat(portalCrudService.storage())
            .singleElement()
            .satisfies(stored -> {
                assertThat(stored.getNavigationStructure()).isEqualTo(declared);
                assertThat(stored.getActiveThemeId()).isEqualTo(declaredThemeId);
            });
    }

    @Test
    void should_move_the_default_portals_navigation_onto_the_new_portal() {
        portalCrudService.initWith(List.of(aDefaultPortal()));
        var folder = aFolderOfTheDefaultPortal(7, PortalVisibility.PRIVATE);
        var portal = PortalFixtures.aPortal();

        useCase.execute(inputFor(AUDIT_INFO, portal));

        assertThat(navCrudService.storage())
            .singleElement()
            .satisfies(stored -> {
                assertThat(stored.getId()).isEqualTo(folder.getId());
                assertThat(stored.getReference()).isEqualTo(new NavigationItemReference.PortalReference(portal.getId()));
                assertThat(stored.getOrder()).isEqualTo(7);
                assertThat(stored.getVisibility()).isEqualTo(PortalVisibility.PRIVATE);
            });
    }

    @Test
    void should_keep_the_default_portal_when_the_new_one_cannot_be_created() {
        var failingPortals = new PortalCrudServiceInMemory() {
            @Override
            public Portal create(Portal portal) {
                throw new IllegalStateException("portal store is down");
            }
        };
        failingPortals.initWith(List.of(aDefaultPortal()));
        var failingUseCase = aUseCase(failingPortals, () -> false);

        assertThatThrownBy(() -> failingUseCase.execute(inputFor(AUDIT_INFO, PortalFixtures.aPortal()))).hasMessage("portal store is down");

        assertThat(failingPortals.storage()).singleElement().extracting(Portal::getId).isEqualTo(DEFAULT_PORTAL_ID);
    }

    @Test
    void should_release_the_generated_access_point_when_the_new_portal_cannot_be_stored() {
        installationAccessQueryService.withPortalHostTemplate(PortalHostTemplate.parse("{portal-slug}.portals.acme.io"));
        var failingUseCase = aUseCase(failingToCreate(), () -> false);

        assertThatThrownBy(() -> failingUseCase.execute(inputFor(AUDIT_INFO, PortalFixtures.aPortal()))).hasMessage("portal store is down");

        assertThat(addresses.accessPoints().storage()).isEmpty();
    }

    @Test
    void should_keep_the_access_point_of_the_default_portal_when_its_replacement_cannot_be_stored() {
        installationAccessQueryService.withPortalHostTemplate(PortalHostTemplate.parse("{portal-slug}.portals.acme.io"));
        var failingPortals = failingToCreate();
        failingPortals.initWith(List.of(aDefaultPortal()));
        var failingUseCase = aUseCase(failingPortals, () -> false);
        addresses
            .accessPoints()
            .initWith(
                List.of(
                    AccessPoint.builder()
                        .id(PortalFixtures.PORTAL_ACCESS_POINT_ID)
                        .referenceType(AccessPoint.ReferenceType.ENVIRONMENT)
                        .referenceId(AUDIT_INFO.environmentId())
                        .target(AccessPoint.Target.PORTAL_INSTANCE)
                        .host("portal.acme.io")
                        .build()
                )
            );

        assertThatThrownBy(() -> failingUseCase.execute(inputFor(AUDIT_INFO, PortalFixtures.aPortal()))).hasMessage("portal store is down");

        assertThat(addresses.accessPoints().storage())
            .extracting(AccessPoint::getId)
            .containsExactly(PortalFixtures.PORTAL_ACCESS_POINT_ID);
    }

    private static PortalCrudServiceInMemory failingToCreate() {
        return new PortalCrudServiceInMemory() {
            @Override
            public Portal create(Portal portal) {
                throw new IllegalStateException("portal store is down");
            }
        };
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void should_finish_an_interrupted_replacement_on_the_next_put(boolean multiplePortalsAllowed) {
        var deleteFails = new AtomicBoolean(true);
        var portals = new PortalCrudServiceInMemory() {
            @Override
            public void delete(PortalId portalId) {
                if (deleteFails.get()) {
                    throw new IllegalStateException("portal store is down");
                }
                super.delete(portalId);
            }
        };
        portals.initWith(List.of(aDefaultPortal()));
        var replacing = aUseCase(portals, () -> multiplePortalsAllowed);
        var portal = PortalFixtures.aPortal();

        assertThatThrownBy(() -> replacing.execute(inputFor(AUDIT_INFO, portal))).hasMessage("portal store is down");
        assertThat(portals.storage()).extracting(Portal::getId).containsExactlyInAnyOrder(DEFAULT_PORTAL_ID, portal.getId());

        deleteFails.set(false);
        replacing.execute(inputFor(AUDIT_INFO, portal));

        assertThat(portals.storage()).singleElement().extracting(Portal::getId).isEqualTo(portal.getId());
    }

    @Test
    void should_accept_portal_when_no_conflict_in_environment() {
        var portal = PortalFixtures.aPortal();

        var output = useCase.execute(inputFor(AUDIT_INFO, portal));

        assertThat(output.portal()).isEqualTo(portal);
    }

    private static Theme aTheme(String id, ThemeType type, boolean enabled) {
        return Theme.builder()
            .id(id)
            .name("name")
            .type(type)
            .referenceId(AUDIT_INFO.environmentId())
            .referenceType(Theme.ReferenceType.ENVIRONMENT)
            .enabled(enabled)
            .build();
    }

    @Test
    void should_wire_active_theme_and_enable_it_when_active_theme_hrid_set() {
        var themeHrid = "brand-theme";
        var themeId = io.gravitee.rest.api.service.common.HRIDToUUID.portalTheme().context(AUDIT_INFO).hrid(themeHrid).id();
        var otherThemeId = "11111111-1111-1111-1111-111111111111";
        themeCrudService.initWith(
            List.of(aTheme(themeId, ThemeType.PORTAL_NEXT, false), aTheme(otherThemeId, ThemeType.PORTAL_NEXT, true))
        );
        var portal = PortalFixtures.aPortal();

        var output = useCase.execute(inputFor(AUDIT_INFO, portal, PortalNavigationStructure.empty(), themeHrid));

        assertThat(output.portal().getActiveThemeId()).isEqualTo(themeId);
        assertThat(themeCrudService.storage())
            .filteredOn(t -> t.getId().equals(themeId))
            .singleElement()
            .extracting(t -> t.isEnabled())
            .isEqualTo(true);
        assertThat(themeCrudService.storage())
            .filteredOn(t -> t.getId().equals(otherThemeId))
            .singleElement()
            .extracting(t -> t.isEnabled())
            .isEqualTo(false);
    }

    @Test
    void should_clear_active_theme_and_disable_previous_when_hrid_not_provided() {
        var existingActiveThemeId = "22222222-2222-2222-2222-222222222222";
        var portal = PortalFixtures.aPortal();
        portalCrudService.initWith(List.of(portal.withActiveThemeId(existingActiveThemeId)));
        themeCrudService.initWith(List.of(aTheme(existingActiveThemeId, ThemeType.PORTAL_NEXT, true)));

        var output = useCase.execute(inputFor(AUDIT_INFO, portal));

        assertThat(output.portal().getActiveThemeId()).isNull();
        assertThat(themeCrudService.storage())
            .filteredOn(t -> t.getId().equals(existingActiveThemeId))
            .singleElement()
            .extracting(Theme::isEnabled)
            .isEqualTo(false);
    }

    @Test
    void should_reactivate_another_existing_theme_when_active_theme_is_cleared() {
        var clearedThemeId = "22222222-2222-2222-2222-222222222222";
        var otherThemeId = "33333333-3333-3333-3333-333333333333";
        var portal = PortalFixtures.aPortal();
        portalCrudService.initWith(List.of(portal.withActiveThemeId(clearedThemeId)));
        themeCrudService.initWith(
            List.of(aTheme(clearedThemeId, ThemeType.PORTAL_NEXT, true), aTheme(otherThemeId, ThemeType.PORTAL_NEXT, false))
        );

        var output = useCase.execute(inputFor(AUDIT_INFO, portal));

        assertThat(output.portal().getActiveThemeId()).isNull();
        assertThat(themeCrudService.storage())
            .filteredOn(t -> t.getId().equals(clearedThemeId))
            .singleElement()
            .extracting(Theme::isEnabled)
            .isEqualTo(false);
        assertThat(themeCrudService.storage())
            .filteredOn(t -> t.getId().equals(otherThemeId))
            .singleElement()
            .extracting(Theme::isEnabled)
            .isEqualTo(true);
    }

    private URL urlOf(Portal portal) {
        return addresses.resolveUrls(portal.getEnvironmentId(), List.of(portal)).get(portal.getId());
    }
}
