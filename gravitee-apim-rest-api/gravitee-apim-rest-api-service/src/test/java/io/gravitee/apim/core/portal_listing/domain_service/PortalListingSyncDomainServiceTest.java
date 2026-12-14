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
package io.gravitee.apim.core.portal_listing.domain_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import inmemory.ApiCrudServiceInMemory;
import inmemory.PortalListingCrudServiceInMemory;
import inmemory.PortalNavigationItemsCrudServiceInMemory;
import inmemory.PortalNavigationItemsQueryServiceInMemory;
import inmemory.PortalPageContentCrudServiceInMemory;
import inmemory.PortalPageContentQueryServiceInMemory;
import io.gravitee.apim.core.api.exception.ApiNotFoundException;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.gravitee_markdown.GraviteeMarkdown;
import io.gravitee.apim.core.portal.domain_service.navigation.plan.NavigationSyncPlanExecutor;
import io.gravitee.apim.core.portal.exception.PathConflictException;
import io.gravitee.apim.core.portal.model.PortalId;
import io.gravitee.apim.core.portal.query_service.AutomationManagedNavigationItemsQueryService;
import io.gravitee.apim.core.portal_listing.model.PortalListing;
import io.gravitee.apim.core.portal_listing.model.PortalListingApiEntry;
import io.gravitee.apim.core.portal_listing.model.PortalListingId;
import io.gravitee.apim.core.portal_page.domain_service.ApiDocumentationSyncDomainService;
import io.gravitee.apim.core.portal_page.model.AutomationMetadata;
import io.gravitee.apim.core.portal_page.model.GraviteeMarkdownPageContent;
import io.gravitee.apim.core.portal_page.model.PortalNavigationApi;
import io.gravitee.apim.core.portal_page.model.PortalNavigationItem;
import io.gravitee.apim.core.portal_page.model.PortalNavigationItemId;
import io.gravitee.apim.core.portal_page.model.PortalNavigationPage;
import io.gravitee.apim.core.portal_page.model.PortalPageContentId;
import io.gravitee.rest.api.service.common.HRIDToUUID;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class PortalListingSyncDomainServiceTest {

    private static final AuditInfo AUDIT_INFO = AuditInfo.builder()
        .organizationId("organization-id")
        .environmentId("environment-id")
        .actor(AuditActor.builder().userId("user-id").build())
        .build();
    private static final String PORTAL_HRID = "default-portal";
    private static final String API_HRID = "pets-api";
    private static final PortalId PORTAL_ID = PortalId.of(HRIDToUUID.portal().context(AUDIT_INFO).hrid(PORTAL_HRID).id());
    private static final PortalListingId LISTING_ID = PortalListingId.of(
        HRIDToUUID.portalListing().context(AUDIT_INFO).portal(PORTAL_HRID).hrid("default-listing").id()
    );

    private final PortalNavigationItemsCrudServiceInMemory navItemCrud = new PortalNavigationItemsCrudServiceInMemory();
    private final PortalNavigationItemsQueryServiceInMemory navItemQuery = new PortalNavigationItemsQueryServiceInMemory(
        navItemCrud.storage()
    );
    private final PortalPageContentQueryServiceInMemory pageContentQuery = new PortalPageContentQueryServiceInMemory();
    private final PortalPageContentCrudServiceInMemory pageContentCrud = new PortalPageContentCrudServiceInMemory();
    private final ApiCrudServiceInMemory apiCrud = new ApiCrudServiceInMemory();

    private PortalListingSyncDomainService syncService;

    @BeforeEach
    void setUp() {
        navItemCrud.reset();
        pageContentQuery.reset();
        pageContentCrud.reset();
        apiCrud.reset();
        var portalListingCrud = new PortalListingCrudServiceInMemory();
        var apiDocSync = new ApiDocumentationSyncDomainService(navItemCrud, navItemQuery, pageContentQuery);
        var automationManaged = new AutomationManagedNavigationItemsQueryService(portalListingCrud, pageContentQuery);
        syncService = new PortalListingSyncDomainService(
            pageContentQuery,
            apiDocSync,
            new NavigationItemEntryMaterializer(navItemCrud, navItemQuery, apiDocSync, apiCrud),
            new ApiFolderSubtreeReconciler(
                navItemQuery,
                apiCrud,
                new NavigationSyncPlanExecutor(navItemCrud, navItemQuery, pageContentCrud),
                automationManaged
            )
        );
    }

    @Test
    void should_create_nav_api_row_at_deterministic_id_under_portal_folder() {
        var apiId = HRIDToUUID.api().context(AUDIT_INFO).hrid(API_HRID).id();
        apiCrud.initWith(List.of(anApi(API_HRID)));
        var listing = aListing(List.of(new PortalListingApiEntry(API_HRID, "/projects/alpha", 1)));

        syncService.sync(AUDIT_INFO, PORTAL_ID, List.of(), listing);

        var expectedNavApiId = PortalNavigationItemId.of(
            HRIDToUUID.navigation().context(AUDIT_INFO).portal(PORTAL_ID.toString()).listingApi(apiId).id()
        );
        assertThat(navItemCrud.storage())
            .filteredOn(PortalNavigationApi.class::isInstance)
            .extracting(PortalNavigationItem::getId)
            .containsExactly(expectedNavApiId);
    }

    @Test
    void should_use_api_name_as_title_when_api_exists() {
        var apiId = HRIDToUUID.api().context(AUDIT_INFO).hrid(API_HRID).id();
        apiCrud.initWith(List.of(Api.builder().id(apiId).name("Echo API Declarative").environmentId(AUDIT_INFO.environmentId()).build()));
        var listing = aListing(List.of(new PortalListingApiEntry(API_HRID, "/projects/alpha", 1)));

        syncService.sync(AUDIT_INFO, PORTAL_ID, List.of(), listing);

        assertThat(navItemCrud.storage())
            .filteredOn(PortalNavigationApi.class::isInstance)
            .extracting(PortalNavigationItem::getTitle)
            .containsExactly("Echo API Declarative");
    }

    @Test
    void should_attach_an_api_created_before_the_automation_api_by_its_id_and_name_the_path_after_the_api() {
        var apiId = "4210cd97-0d6b-4a3e-8f4c-5c6f0c1d2e3f";
        apiCrud.initWith(List.of(Api.builder().id(apiId).name("Legacy Pets API").environmentId(AUDIT_INFO.environmentId()).build()));
        var listing = aListing(List.of(new PortalListingApiEntry(apiId, "/projects/alpha", 1, true)));

        syncService.sync(AUDIT_INFO, PORTAL_ID, List.of(), listing);

        assertThat(navItemCrud.storage())
            .filteredOn(PortalNavigationApi.class::isInstance)
            .extracting(item -> ((PortalNavigationApi) item).getApiId(), PortalNavigationItem::getTitle, PortalNavigationItem::getSegment)
            .containsExactly(tuple(apiId, "Legacy Pets API", "legacy-pets-api"));
    }

    /**
     * An API created before the Automation API has no HRID to name its path after: it takes its name, or its id when the
     * name gives no segment or another item at that location already claims it (GKO-3517).
     */
    @Nested
    class AnApiCreatedBeforeTheAutomationApi {

        private static final String LEGACY_API_ID = "4210cd97-0d6b-4a3e-8f4c-5c6f0c1d2e3f";
        private static final String OTHER_LEGACY_API_ID = "8c1f5a2e-7b3d-4e9a-a6c2-0f1e2d3c4b5a";

        @Test
        void takes_its_id_as_path_when_its_name_gives_no_segment() {
            apiCrud.initWith(List.of(aLegacyApi(LEGACY_API_ID, "日本語")));
            var listing = aListing(List.of(new PortalListingApiEntry(LEGACY_API_ID, "/projects/alpha", 1, true)));

            assertThatCode(() -> syncService.validateForConflicts(AUDIT_INFO, PORTAL_ID, listing)).doesNotThrowAnyException();
            syncService.sync(AUDIT_INFO, PORTAL_ID, List.of(), listing);

            assertThat(segmentsByApiId()).containsExactly(tuple(LEGACY_API_ID, LEGACY_API_ID));
        }

        @Test
        void takes_its_id_as_path_when_another_api_of_the_listing_has_the_same_name() {
            apiCrud.initWith(List.of(aLegacyApi(LEGACY_API_ID, "Pets API"), aLegacyApi(OTHER_LEGACY_API_ID, "Pets API")));
            var listing = aListing(
                List.of(
                    new PortalListingApiEntry(LEGACY_API_ID, "/projects/alpha", 1, true),
                    new PortalListingApiEntry(OTHER_LEGACY_API_ID, "/projects/alpha", 2, true)
                )
            );

            assertThatCode(() -> syncService.validateForConflicts(AUDIT_INFO, PORTAL_ID, listing)).doesNotThrowAnyException();
            syncService.sync(AUDIT_INFO, PORTAL_ID, List.of(), listing);
            syncService.sync(AUDIT_INFO, PORTAL_ID, listing.getApis(), listing);

            assertThat(segmentsByApiId()).containsExactlyInAnyOrder(
                tuple(LEGACY_API_ID, LEGACY_API_ID),
                tuple(OTHER_LEGACY_API_ID, OTHER_LEGACY_API_ID)
            );
        }

        @Test
        void takes_its_id_as_path_when_another_listing_already_holds_its_name_at_that_location() {
            var hridApiId = HRIDToUUID.api().context(AUDIT_INFO).hrid("pets-api").id();
            apiCrud.initWith(List.of(anApi("pets-api"), aLegacyApi(LEGACY_API_ID, "Pets API")));
            var otherListing = PortalListing.of(
                PortalListingId.of(HRIDToUUID.portalListing().context(AUDIT_INFO).portal(PORTAL_HRID).hrid("other-listing").id()),
                AUDIT_INFO.environmentId(),
                AUDIT_INFO.organizationId(),
                PORTAL_ID,
                List.of(new PortalListingApiEntry("pets-api", "/projects/alpha", 1))
            );
            syncService.sync(AUDIT_INFO, PORTAL_ID, List.of(), otherListing);
            var listing = aListing(List.of(new PortalListingApiEntry(LEGACY_API_ID, "/projects/alpha", 2, true)));

            assertThatCode(() -> syncService.validateForConflicts(AUDIT_INFO, PORTAL_ID, listing)).doesNotThrowAnyException();
            syncService.sync(AUDIT_INFO, PORTAL_ID, List.of(), listing);

            assertThat(segmentsByApiId()).containsExactlyInAnyOrder(tuple(hridApiId, "pets-api"), tuple(LEGACY_API_ID, LEGACY_API_ID));
        }

        @Test
        void refuses_an_hrid_entry_listed_first_taking_the_path_it_already_holds() {
            expectTheHridEntryRefused(true);
        }

        @Test
        void refuses_an_hrid_entry_listed_last_taking_the_path_it_already_holds() {
            expectTheHridEntryRefused(false);
        }

        // Its stored item keeps "pets-api": the new hrid entry is refused before anything is written, whatever the order
        private void expectTheHridEntryRefused(boolean hridFirst) {
            apiCrud.initWith(List.of(anApi("pets-api"), aLegacyApi(LEGACY_API_ID, "Pets API")));
            var legacy = new PortalListingApiEntry(LEGACY_API_ID, "/projects/alpha", 1, true);
            syncService.sync(AUDIT_INFO, PORTAL_ID, List.of(), aListing(List.of(legacy)));
            var hrid = new PortalListingApiEntry("pets-api", "/projects/alpha", 2);
            var listing = aListing(hridFirst ? List.of(hrid, legacy) : List.of(legacy, hrid));

            assertThatThrownBy(() -> syncService.validateForConflicts(AUDIT_INFO, PORTAL_ID, listing)).isInstanceOf(
                PathConflictException.class
            );
            assertThat(segmentsByApiId()).containsExactly(tuple(LEGACY_API_ID, "pets-api"));
        }

        @Test
        void keeps_apart_an_hrid_entry_and_a_new_api_created_before_with_the_same_slug_in_either_order() {
            var hridApiId = HRIDToUUID.api().context(AUDIT_INFO).hrid("pets-api").id();
            apiCrud.initWith(List.of(anApi("pets-api"), aLegacyApi(LEGACY_API_ID, "Pets API")));
            var hrid = new PortalListingApiEntry("pets-api", "/projects/alpha", 1);
            var legacy = new PortalListingApiEntry(LEGACY_API_ID, "/projects/alpha", 2, true);

            for (var entries : List.of(List.of(hrid, legacy), List.of(legacy, hrid))) {
                navItemCrud.reset();
                var listing = aListing(entries);

                assertThatCode(() -> syncService.validateForConflicts(AUDIT_INFO, PORTAL_ID, listing)).doesNotThrowAnyException();
                syncService.sync(AUDIT_INFO, PORTAL_ID, List.of(), listing);

                assertThat(segmentsByApiId()).containsExactlyInAnyOrder(tuple(hridApiId, "pets-api"), tuple(LEGACY_API_ID, LEGACY_API_ID));
            }
        }

        @Test
        void keeps_its_path_when_a_neighbour_with_the_same_name_is_added_then_removed() {
            apiCrud.initWith(List.of(aLegacyApi(LEGACY_API_ID, "Pets API"), aLegacyApi(OTHER_LEGACY_API_ID, "Pets API")));
            var legacy = new PortalListingApiEntry(LEGACY_API_ID, "/projects/alpha", 1, true);
            var neighbour = new PortalListingApiEntry(OTHER_LEGACY_API_ID, "/projects/alpha", 2, true);
            var alone = aListing(List.of(legacy));
            var withNeighbour = aListing(List.of(legacy, neighbour));
            syncService.sync(AUDIT_INFO, PORTAL_ID, List.of(), alone);

            syncService.sync(AUDIT_INFO, PORTAL_ID, alone.getApis(), withNeighbour);
            assertThat(segmentsByApiId()).containsExactlyInAnyOrder(
                tuple(LEGACY_API_ID, "pets-api"),
                tuple(OTHER_LEGACY_API_ID, OTHER_LEGACY_API_ID)
            );

            syncService.sync(AUDIT_INFO, PORTAL_ID, withNeighbour.getApis(), alone);
            assertThat(segmentsByApiId()).containsExactly(tuple(LEGACY_API_ID, "pets-api"));
        }

        @Test
        void keeps_the_id_path_it_took_when_the_neighbour_with_the_same_name_leaves() {
            apiCrud.initWith(List.of(aLegacyApi(LEGACY_API_ID, "Pets API"), aLegacyApi(OTHER_LEGACY_API_ID, "Pets API")));
            var legacy = new PortalListingApiEntry(LEGACY_API_ID, "/projects/alpha", 1, true);
            var neighbour = new PortalListingApiEntry(OTHER_LEGACY_API_ID, "/projects/alpha", 2, true);
            var both = aListing(List.of(legacy, neighbour));
            syncService.sync(AUDIT_INFO, PORTAL_ID, List.of(), both);

            syncService.sync(AUDIT_INFO, PORTAL_ID, both.getApis(), aListing(List.of(legacy)));

            assertThat(segmentsByApiId()).containsExactly(tuple(LEGACY_API_ID, LEGACY_API_ID));
        }

        // The validation sees the namesake the listing drops, so the write gives the API its id, as the validation did
        @Test
        void writes_the_path_the_validation_chose_when_the_listing_drops_its_namesake() {
            apiCrud.initWith(List.of(aLegacyApi(LEGACY_API_ID, "Pets API"), aLegacyApi(OTHER_LEGACY_API_ID, "Pets API")));
            var previous = aListing(List.of(new PortalListingApiEntry(OTHER_LEGACY_API_ID, "/projects/alpha", 1, true)));
            syncService.sync(AUDIT_INFO, PORTAL_ID, List.of(), previous);
            var listing = aListing(List.of(new PortalListingApiEntry(LEGACY_API_ID, "/projects/alpha", 1, true)));

            assertThatCode(() -> syncService.validateForConflicts(AUDIT_INFO, PORTAL_ID, listing)).doesNotThrowAnyException();
            syncService.sync(AUDIT_INFO, PORTAL_ID, previous.getApis(), listing);

            assertThat(segmentsByApiId()).containsExactly(tuple(LEGACY_API_ID, LEGACY_API_ID));
        }

        @Test
        void keeps_its_name_as_path_when_no_other_item_claims_it() {
            apiCrud.initWith(List.of(anApi("shop-api"), aLegacyApi(LEGACY_API_ID, "Pets API")));
            var listing = aListing(
                List.of(
                    new PortalListingApiEntry("shop-api", "/projects/alpha", 1),
                    new PortalListingApiEntry(LEGACY_API_ID, "/projects/alpha", 2, true)
                )
            );

            syncService.validateForConflicts(AUDIT_INFO, PORTAL_ID, listing);
            syncService.sync(AUDIT_INFO, PORTAL_ID, List.of(), listing);

            assertThat(segmentsByApiId()).contains(tuple(LEGACY_API_ID, "pets-api"));
        }

        private static Api aLegacyApi(String id, String name) {
            return Api.builder().id(id).name(name).environmentId(AUDIT_INFO.environmentId()).build();
        }

        private List<org.assertj.core.groups.Tuple> segmentsByApiId() {
            return navItemCrud
                .storage()
                .stream()
                .filter(PortalNavigationApi.class::isInstance)
                .map(item -> tuple(((PortalNavigationApi) item).getApiId(), item.getSegment()))
                .toList();
        }
    }

    @Test
    void should_throw_api_not_found_when_api_does_not_exist() {
        var listing = aListing(List.of(new PortalListingApiEntry(API_HRID, "/projects/alpha", 1)));

        assertThatThrownBy(() -> syncService.sync(AUDIT_INFO, PORTAL_ID, List.of(), listing)).isInstanceOf(ApiNotFoundException.class);
    }

    @Test
    void should_be_idempotent_when_syncing_twice() {
        apiCrud.initWith(List.of(anApi(API_HRID)));
        var listing = aListing(List.of(new PortalListingApiEntry(API_HRID, "/projects/alpha", 1)));

        syncService.sync(AUDIT_INFO, PORTAL_ID, List.of(), listing);
        var afterFirst = navItemCrud.storage().size();
        syncService.sync(AUDIT_INFO, PORTAL_ID, List.of(), listing);

        assertThat(navItemCrud.storage()).hasSize(afterFirst);
    }

    @Test
    void should_backfill_api_docs_into_freshly_created_nav_api_rows() {
        var apiId = HRIDToUUID.api().context(AUDIT_INFO).hrid(API_HRID).id();
        var docContentId = PortalPageContentId.of(
            HRIDToUUID.apiDocumentation().context(AUDIT_INFO).api(API_HRID).hrid("getting-started").id()
        );
        pageContentQuery.initWith(List.of(anApiDocPageContent(docContentId, apiId)));
        apiCrud.initWith(List.of(anApi(API_HRID)));

        var listing = aListing(List.of(new PortalListingApiEntry(API_HRID, "/projects/alpha", 1)));
        syncService.sync(AUDIT_INFO, PORTAL_ID, List.of(), listing);

        var expectedNavApiId = PortalNavigationItemId.of(
            HRIDToUUID.navigation().context(AUDIT_INFO).portal(PORTAL_ID.toString()).listingApi(apiId).id()
        );
        var expectedPageId = PortalNavigationItemId.forApiDocumentation(AUDIT_INFO, expectedNavApiId, docContentId);
        assertThat(navItemCrud.storage())
            .filteredOn(PortalNavigationPage.class::isInstance)
            .extracting(PortalNavigationItem::getId)
            .containsExactly(expectedPageId);
    }

    @Test
    void should_handle_empty_apis_list_without_creating_rows() {
        var listing = aListing(List.of());

        syncService.sync(AUDIT_INFO, PORTAL_ID, List.of(), listing);

        assertThat(navItemCrud.storage()).isEmpty();
    }

    @Test
    void should_dematerialize_entries_removed_from_listing_update() {
        var keepHrid = "shop-api";
        var removeHrid = "pets-api";
        var removeApiId = HRIDToUUID.api().context(AUDIT_INFO).hrid(removeHrid).id();
        var keepApiId = HRIDToUUID.api().context(AUDIT_INFO).hrid(keepHrid).id();
        apiCrud.initWith(List.of(anApi(removeHrid), anApi(keepHrid)));

        var initial = aListing(
            List.of(new PortalListingApiEntry(removeHrid, "/projects/alpha", 1), new PortalListingApiEntry(keepHrid, "/projects/beta", 2))
        );
        syncService.sync(AUDIT_INFO, PORTAL_ID, List.of(), initial);

        var updated = aListing(List.of(new PortalListingApiEntry(keepHrid, "/projects/beta", 2)));
        syncService.sync(AUDIT_INFO, PORTAL_ID, initial.getApis(), updated);

        var removeNavApiId = PortalNavigationItemId.of(
            HRIDToUUID.navigation().context(AUDIT_INFO).portal(PORTAL_ID.toString()).listingApi(removeApiId).id()
        );
        var keepNavApiId = PortalNavigationItemId.of(
            HRIDToUUID.navigation().context(AUDIT_INFO).portal(PORTAL_ID.toString()).listingApi(keepApiId).id()
        );
        assertThat(navItemCrud.storage()).extracting(PortalNavigationItem::getId).contains(keepNavApiId).doesNotContain(removeNavApiId);
    }

    @Test
    void should_cascade_remove_api_doc_pages_when_listing_entry_is_removed() {
        var apiId = HRIDToUUID.api().context(AUDIT_INFO).hrid(API_HRID).id();
        var docContentId = PortalPageContentId.of(
            HRIDToUUID.apiDocumentation().context(AUDIT_INFO).api(API_HRID).hrid("getting-started").id()
        );
        pageContentQuery.initWith(List.of(anApiDocPageContent(docContentId, apiId)));
        apiCrud.initWith(List.of(anApi(API_HRID)));

        var initial = aListing(List.of(new PortalListingApiEntry(API_HRID, "/projects/alpha", 1)));
        syncService.sync(AUDIT_INFO, PORTAL_ID, List.of(), initial);

        var empty = aListing(List.of());
        syncService.sync(AUDIT_INFO, PORTAL_ID, initial.getApis(), empty);

        assertThat(navItemCrud.storage()).isEmpty();
    }

    @Test
    void dematerialize_removes_every_nav_row_for_listing() {
        var apiId = HRIDToUUID.api().context(AUDIT_INFO).hrid(API_HRID).id();
        var docContentId = PortalPageContentId.of(
            HRIDToUUID.apiDocumentation().context(AUDIT_INFO).api(API_HRID).hrid("getting-started").id()
        );
        pageContentQuery.initWith(List.of(anApiDocPageContent(docContentId, apiId)));
        apiCrud.initWith(List.of(anApi(API_HRID)));

        var listing = aListing(List.of(new PortalListingApiEntry(API_HRID, "/projects/alpha", 1)));
        syncService.sync(AUDIT_INFO, PORTAL_ID, List.of(), listing);

        syncService.dematerialize(AUDIT_INFO, PORTAL_ID, listing);

        assertThat(navItemCrud.storage()).isEmpty();
    }

    private static Api anApi(String hrid) {
        return Api.builder()
            .id(HRIDToUUID.api().context(AUDIT_INFO).hrid(hrid).id())
            .name(hrid)
            .environmentId(AUDIT_INFO.environmentId())
            .build();
    }

    private static PortalListing aListing(List<PortalListingApiEntry> apis) {
        return PortalListing.of(LISTING_ID, AUDIT_INFO.environmentId(), AUDIT_INFO.organizationId(), PORTAL_ID, apis);
    }

    private static GraviteeMarkdownPageContent anApiDocPageContent(PortalPageContentId id, String apiId) {
        var meta = new AutomationMetadata(
            AutomationMetadata.ReferenceType.API,
            apiId,
            "Getting Started",
            Optional.of("/getting-started"),
            Optional.of(1)
        );
        return new GraviteeMarkdownPageContent(
            id,
            AUDIT_INFO.organizationId(),
            AUDIT_INFO.environmentId(),
            GraviteeMarkdown.of("# Hello"),
            meta
        );
    }
}
