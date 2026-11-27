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

import static fixtures.core.model.PortalNavigationItemFixtures.ENV_ID;
import static fixtures.core.model.PortalNavigationItemFixtures.ORG_ID;
import static fixtures.core.model.PortalNavigationItemFixtures.PORTAL_REFERENCE;
import static fixtures.core.model.PortalNavigationItemFixtures.aFolder;
import static fixtures.core.model.PortalNavigationItemFixtures.aPage;
import static fixtures.core.model.PortalNavigationItemFixtures.anApi;
import static fixtures.core.model.PortalNavigationItemFixtures.anApiProduct;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import inmemory.ApiCrudServiceInMemory;
import inmemory.ApiProductQueryServiceInMemory;
import inmemory.ApiPublicationLockInMemory;
import inmemory.NavigationPortalDomainServiceInMemory;
import inmemory.PortalNavigationItemSourceDomainServiceInMemory;
import inmemory.PortalNavigationItemsCrudServiceInMemory;
import inmemory.PortalNavigationItemsQueryServiceInMemory;
import inmemory.PortalPageContentCrudServiceInMemory;
import inmemory.PortalPageContentQueryServiceInMemory;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.portal.exception.NavigationPortalNotResolvedException;
import io.gravitee.apim.core.portal.model.PortalId;
import io.gravitee.apim.core.portal.model.PortalVisibility;
import io.gravitee.apim.core.portal_page.domain_service.ApiOwnedNavigationDomainService;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationItemDomainService;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationItemValidatorService;
import io.gravitee.apim.core.portal_page.exception.ApiPublicationInProgressException;
import io.gravitee.apim.core.portal_page.exception.InvalidPortalNavigationItemDataException;
import io.gravitee.apim.core.portal_page.exception.ParentNotFoundException;
import io.gravitee.apim.core.portal_page.model.NavigationItemReference;
import io.gravitee.apim.core.portal_page.model.PortalNavigationApi;
import io.gravitee.apim.core.portal_page.model.PortalNavigationFolder;
import io.gravitee.apim.core.portal_page.model.PortalNavigationItem;
import io.gravitee.apim.core.portal_page.model.PortalNavigationItemId;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class PublishApiToPortalUseCaseTest {

    private static final String API_ID = "api-a";
    private static final String OTHER_API_ID = "api-b";
    private static final PortalId DEFAULT_PORTAL_ID = ((NavigationItemReference.PortalReference) PORTAL_REFERENCE).portalId();

    private PortalNavigationItemId failingUpdateOf;
    private Runnable beforeNextCreate;

    private final PortalNavigationItemsCrudServiceInMemory crudService = new PortalNavigationItemsCrudServiceInMemory() {
        @Override
        public PortalNavigationItem create(PortalNavigationItem portalNavigationItem) {
            if (beforeNextCreate != null) {
                var concurrentWrite = beforeNextCreate;
                beforeNextCreate = null;
                concurrentWrite.run();
            }
            return super.create(portalNavigationItem);
        }

        @Override
        public PortalNavigationItem update(PortalNavigationItem portalNavigationItem) {
            if (portalNavigationItem.getId().equals(failingUpdateOf)) {
                throw new IllegalStateException("update failed");
            }
            return super.update(portalNavigationItem);
        }
    };
    private final PortalNavigationItemsQueryServiceInMemory queryService = new PortalNavigationItemsQueryServiceInMemory(
        crudService.storage()
    );
    private final ApiCrudServiceInMemory apiCrudService = new ApiCrudServiceInMemory();
    private final NavigationPortalDomainServiceInMemory navigationPortals = new NavigationPortalDomainServiceInMemory();
    private final ApiPublicationLockInMemory publicationLock = new ApiPublicationLockInMemory();
    private PublishApiToPortalUseCase useCase;
    private UnpublishApiFromPortalUseCase unpublishUseCase;

    @BeforeEach
    void setUp() {
        navigationPortals.givenDefaultPortalForNavigationFixtures();
        var pageContentCrudService = new PortalPageContentCrudServiceInMemory();
        var pageContentQueryService = PortalPageContentQueryServiceInMemory.sharing(pageContentCrudService.storage());
        var sourceDomainService = new PortalNavigationItemSourceDomainServiceInMemory();
        var apiOwnedNavigationDomainService = new ApiOwnedNavigationDomainService(queryService, crudService);
        var validatorService = new PortalNavigationItemValidatorService(
            queryService,
            pageContentQueryService,
            new ApiProductQueryServiceInMemory(),
            sourceDomainService,
            apiCrudService
        );
        var domainService = new PortalNavigationItemDomainService(
            crudService,
            queryService,
            pageContentCrudService,
            pageContentQueryService,
            apiCrudService,
            sourceDomainService,
            apiOwnedNavigationDomainService,
            navigationPortals
        );
        useCase = new PublishApiToPortalUseCase(
            apiOwnedNavigationDomainService,
            validatorService,
            domainService,
            navigationPortals,
            publicationLock
        );
        unpublishUseCase = new UnpublishApiFromPortalUseCase(
            apiOwnedNavigationDomainService,
            validatorService,
            domainService,
            navigationPortals,
            publicationLock
        );
        apiCrudService.initWith(List.of(Api.builder().id(API_ID).name("Api A").environmentId(ENV_ID).build()));
    }

    @Test
    void should_create_a_published_listing_row_under_the_chosen_section() {
        var section = aFolder("APIs");
        queryService.initWith(List.of(section));

        var output = publishTo(section.getId());

        assertThat(output.section()).isEqualTo(section);
        assertThat(stored(output.listing().getId())).isInstanceOfSatisfying(PortalNavigationApi.class, listing -> {
            assertThat(listing.getApiId()).isEqualTo(API_ID);
            assertThat(listing.getTitle()).isEqualTo("Api A");
            assertThat(listing.getParentId()).isEqualTo(section.getId());
            assertThat(listing.getPublished()).isTrue();
            assertThat(listing.getReference()).isEqualTo(
                new NavigationItemReference.PortalReference(navigationPortals.defaultPortalIdOf(ENV_ID))
            );
        });
    }

    @Test
    void should_publish_every_item_owned_by_the_api_including_those_hidden_individually() {
        var section = aFolder("APIs");
        var folder = aFolder("Auth").toBuilder().reference(ownedBy(API_ID)).published(false).build();
        var nestedPage = aPage("Setup", folder.getId()).toBuilder().reference(ownedBy(API_ID)).published(false).build();
        var alreadyPublished = aPage("Overview", null).toBuilder().reference(ownedBy(API_ID)).published(true).build();
        queryService.initWith(List.of(section, folder, nestedPage, alreadyPublished));

        publishTo(section.getId());

        assertThat(List.of(stored(folder.getId()), stored(nestedPage.getId()), stored(alreadyPublished.getId()))).allSatisfy(item ->
            assertThat(item.getPublished()).isTrue()
        );
    }

    @Test
    void should_not_set_a_stored_parent_on_the_api_items() {
        var section = aFolder("APIs");
        var page = aPage("Overview", null).toBuilder().reference(ownedBy(API_ID)).published(false).build();
        queryService.initWith(List.of(section, page));

        publishTo(section.getId());

        assertThat(stored(page.getId()).getParentId()).isNull();
        assertThat(stored(page.getId()).getReference()).isEqualTo(ownedBy(API_ID));
    }

    @Test
    void should_not_touch_items_owned_by_another_api() {
        var section = aFolder("APIs");
        var foreign = aPage("Other overview", null).toBuilder().reference(ownedBy(OTHER_API_ID)).published(false).build();
        queryService.initWith(List.of(section, foreign));

        publishTo(section.getId());

        assertThat(stored(foreign.getId()).getPublished()).isFalse();
    }

    @Test
    void should_publish_an_api_with_no_documentation() {
        var section = aFolder("APIs");
        queryService.initWith(List.of(section));

        publishTo(section.getId());

        assertThat(crudService.storage()).hasSize(2);
    }

    @Test
    void should_publish_standalone_when_api_is_listed_only_under_an_api_product() {
        var section = aFolder("APIs");
        var product = anApiProduct(PortalNavigationItemId.random().json(), "Product", null, "product-id");
        var productListing = anApi(PortalNavigationItemId.random().json(), "Api A", product.getId(), API_ID);
        queryService.initWith(List.of(section, product, productListing));

        var output = publishTo(section.getId());

        assertThat(output.listing().getParentId()).isEqualTo(section.getId());
        assertThat(stored(productListing.getId())).isNotNull();
    }

    @Test
    void should_reject_when_api_is_already_listed() {
        var section = aFolder("APIs");
        var otherSection = aFolder("Partners");
        var listing = anApi(PortalNavigationItemId.random().json(), "Api A", section.getId(), API_ID);
        queryService.initWith(List.of(section, otherSection, listing));

        assertThatThrownBy(() -> publishTo(otherSection.getId())).isInstanceOf(InvalidPortalNavigationItemDataException.class);
    }

    @Nested
    class WithAHiddenListingRow {

        @Test
        void should_make_the_row_visible_and_leave_it_in_place_when_its_section_is_chosen() {
            var section = aSection("APIs");
            var hiddenListing = aHiddenListing(section);
            queryService.initWith(List.of(section, hiddenListing));

            var output = publishTo(section.getId());

            assertThat(output.listing().getId()).isEqualTo(hiddenListing.getId());
            assertThat(listingRows())
                .singleElement()
                .satisfies(listing -> {
                    assertThat(listing.getPublished()).isTrue();
                    assertThat(listing.getParentId()).isEqualTo(section.getId());
                    assertThat(listing.getSegment()).isEqualTo(hiddenListing.getSegment());
                });
        }

        @Test
        void should_move_the_row_to_the_chosen_section_with_what_is_stored_under_it() {
            var section = aSection("APIs");
            var otherSection = aSection("Partners");
            var nestedFolder = aFolder("Internal", otherSection.getId());
            nestedFolder.updateParent(otherSection);
            var hiddenListing = aHiddenListing(nestedFolder);
            var storedUnderListing = aPage("Legacy page", hiddenListing.getId()).toBuilder().published(false).build();
            storedUnderListing.updateParent(hiddenListing);
            queryService.initWith(List.of(section, otherSection, nestedFolder, hiddenListing, storedUnderListing));

            var output = publishTo(section.getId());

            assertThat(output.section()).isEqualTo(section);
            assertThat(listingRows())
                .singleElement()
                .satisfies(listing -> {
                    assertThat(listing.getId()).isEqualTo(hiddenListing.getId());
                    assertThat(listing.getParentId()).isEqualTo(section.getId());
                    assertThat(listing.getPublished()).isTrue();
                });
            assertThat(stored(storedUnderListing.getId())).satisfies(page -> {
                assertThat(page.getParentId()).isEqualTo(hiddenListing.getId());
                assertThat(page.getRootId()).isEqualTo(section.getId());
                assertThat(page.getPublished()).isTrue();
            });
        }

        @Test
        void should_publish_every_item_owned_by_the_api() {
            var section = aSection("APIs");
            var hiddenListing = aHiddenListing(section);
            var page = aPage("Overview", null).toBuilder().reference(ownedBy(API_ID)).published(false).build();
            queryService.initWith(List.of(section, hiddenListing, page));

            publishTo(section.getId());

            assertThat(stored(page.getId()).getPublished()).isTrue();
        }

        @Test
        void should_make_the_row_private_when_the_chosen_section_is_private() {
            var section = aSection("APIs");
            var privateSection = aFolder("Partners").toBuilder().visibility(PortalVisibility.PRIVATE).build();
            privateSection.markAsRoot();
            var hiddenListing = aHiddenListing(section);
            queryService.initWith(List.of(section, privateSection, hiddenListing));

            publishTo(privateSection.getId());

            assertThat(listingRows())
                .singleElement()
                .satisfies(listing -> {
                    assertThat(listing.getParentId()).isEqualTo(privateSection.getId());
                    assertThat(listing.getVisibility()).isEqualTo(PortalVisibility.PRIVATE);
                    assertThat(listing.getPublished()).isTrue();
                });
        }

        @Test
        void should_reject_a_target_that_is_not_a_publish_location_and_leave_the_row_hidden() {
            var section = aSection("APIs");
            var nestedFolder = aFolder("Internal", section.getId());
            nestedFolder.updateParent(section);
            var hiddenListing = aHiddenListing(section);
            queryService.initWith(List.of(section, nestedFolder, hiddenListing));

            assertThatThrownBy(() -> publishTo(nestedFolder.getId())).isInstanceOf(InvalidPortalNavigationItemDataException.class);

            assertThat(stored(hiddenListing.getId()).getPublished()).isFalse();
            assertThat(stored(hiddenListing.getId()).getParentId()).isEqualTo(section.getId());
        }
    }

    /**
     * Nothing here is transactional. Publishing the items first means a failure leaves the API unlisted,
     * which a retry repairs, instead of listed with part of its documentation hidden.
     */
    @Test
    void should_leave_the_api_unlisted_when_publishing_its_items_fails_so_that_a_retry_succeeds() {
        var section = aSection("APIs");
        var page = aPage("Overview", null).toBuilder().reference(ownedBy(API_ID)).published(false).build();
        queryService.initWith(List.of(section, page));
        failingUpdateOf = page.getId();

        assertThatThrownBy(() -> publishTo(section.getId())).isInstanceOf(IllegalStateException.class);
        assertThat(listingRows()).isEmpty();

        failingUpdateOf = null;
        publishTo(section.getId());

        assertThat(listingRows())
            .singleElement()
            .satisfies(listing -> assertThat(listing.getPublished()).isTrue());
        assertThat(stored(page.getId()).getPublished()).isTrue();
    }

    @Test
    void should_reject_when_no_section_is_given() {
        assertThatThrownBy(() -> publishTo(null)).isInstanceOf(InvalidPortalNavigationItemDataException.class);
    }

    @Test
    void should_reject_an_unknown_section_without_creating_one() {
        assertThatThrownBy(() -> publishTo(PortalNavigationItemId.random())).isInstanceOf(ParentNotFoundException.class);

        assertThat(crudService.storage()).isEmpty();
    }

    @Test
    void should_reject_a_target_that_is_not_a_publish_location_and_leave_documentation_unpublished() {
        var section = aFolder("APIs");
        var nested = aFolder("Payments", section.getId());
        var page = aPage("Overview", null).toBuilder().reference(ownedBy(API_ID)).published(false).build();
        queryService.initWith(List.of(section, nested, page));

        assertThatThrownBy(() -> publishTo(nested.getId())).isInstanceOf(InvalidPortalNavigationItemDataException.class);

        assertThat(stored(page.getId()).getPublished()).isFalse();
        assertThat(crudService.storage()).hasSize(3);
    }

    @Test
    void should_reject_a_section_of_a_portal_managed_through_the_automation_api() {
        var automationPortalId = navigationPortals.givenAutomationPortal(ORG_ID, ENV_ID);
        var automationPortalSection = aSectionOf(automationPortalId, "Partners");
        queryService.initWith(List.of(automationPortalSection));

        assertThatThrownBy(() -> publishTo(automationPortalSection.getId())).isInstanceOf(NavigationPortalNotResolvedException.class);

        assertThat(listingRows()).isEmpty();
    }

    @Nested
    class WithSeveralPortals {

        private PortalId otherPortalId;
        private PortalNavigationFolder defaultPortalSection;
        private PortalNavigationFolder otherPortalSection;

        @BeforeEach
        void givenASecondPortalWithItsOwnSection() {
            otherPortalId = navigationPortals.givenConsolePortal(ORG_ID, ENV_ID, "Partners Portal");
            defaultPortalSection = aSection("APIs");
            otherPortalSection = aSectionOf(otherPortalId, "Partners");
            queryService.initWith(List.of(defaultPortalSection, otherPortalSection));
        }

        @Test
        void should_publish_to_the_portal_of_the_chosen_section_and_leave_the_default_portal_unchanged() {
            var output = publishTo(otherPortalSection.getId());

            assertThat(output.section()).isEqualTo(otherPortalSection);
            assertThat(listingRows())
                .singleElement()
                .satisfies(listing -> {
                    assertThat(listing.getParentId()).isEqualTo(otherPortalSection.getId());
                    assertThat(listing.getReference()).isEqualTo(portal(otherPortalId));
                    assertThat(listing.getPublished()).isTrue();
                });
            assertThat(queryService.findByParentIdAndEnvironmentId(ENV_ID, defaultPortalSection.getId())).isEmpty();
        }

        @Test
        void should_publish_the_same_api_to_two_portals() {
            publishTo(defaultPortalSection.getId());
            publishTo(otherPortalSection.getId());

            assertThat(listingRows())
                .allSatisfy(listing -> assertThat(listing.getPublished()).isTrue())
                .extracting(PortalNavigationItem::getReference)
                .containsExactlyInAnyOrder(PORTAL_REFERENCE, portal(otherPortalId));
        }

        @Test
        void should_reject_publishing_again_to_the_same_portal_only() {
            publishTo(defaultPortalSection.getId());

            assertThatThrownBy(() -> publishTo(defaultPortalSection.getId())).isInstanceOf(InvalidPortalNavigationItemDataException.class);
            publishTo(otherPortalSection.getId());

            assertThat(listingRows()).hasSize(2);
        }

        @Test
        void should_reuse_the_hidden_listing_of_the_section_portal_only() {
            var hiddenInDefaultPortal = aHiddenListing(defaultPortalSection);
            queryService.initWith(List.of(defaultPortalSection, otherPortalSection, hiddenInDefaultPortal));

            var output = publishTo(otherPortalSection.getId());

            assertThat(output.listing().getId()).isNotEqualTo(hiddenInDefaultPortal.getId());
            assertThat(stored(hiddenInDefaultPortal.getId())).satisfies(listing -> {
                assertThat(listing.getPublished()).isFalse();
                assertThat(listing.getParentId()).isEqualTo(defaultPortalSection.getId());
            });
        }

        @Test
        void should_keep_a_page_hidden_individually_when_publishing_to_a_second_portal() {
            var hiddenPage = aHiddenPage();
            queryService.initWith(List.of(defaultPortalSection, otherPortalSection, aVisibleListing(defaultPortalSection), hiddenPage));

            publishTo(otherPortalSection.getId());

            assertThat(stored(hiddenPage.getId()).getPublished()).isFalse();
        }

        @Test
        void should_keep_a_page_hidden_individually_when_showing_a_hidden_listing_of_a_second_portal() {
            var hiddenPage = aHiddenPage();
            var hiddenListing = aHiddenListing(otherPortalSection);
            hiddenListing.changeOwner(portal(otherPortalId));
            queryService.initWith(
                List.of(defaultPortalSection, otherPortalSection, aVisibleListing(defaultPortalSection), hiddenListing, hiddenPage)
            );

            publishTo(otherPortalSection.getId());

            assertThat(stored(hiddenListing.getId()).getPublished()).isTrue();
            assertThat(stored(hiddenPage.getId()).getPublished()).isFalse();
        }

        @Test
        void should_publish_the_documentation_when_the_other_portal_unpublishes_the_api_during_the_publish() {
            var page = aHiddenPage();
            page.setPublished(true);
            var otherListing = aVisibleListing(defaultPortalSection);
            queryService.initWith(List.of(defaultPortalSection, otherPortalSection, otherListing, page));
            var unpublishFromDefaultPortal = competeBeforeNextCreate(() -> unpublishFrom(DEFAULT_PORTAL_ID));

            publishTo(otherPortalSection.getId());
            unpublishFromDefaultPortal.get().join();

            assertThat(stored(otherListing.getId()).getPublished()).isFalse();
            assertThat(stored(page.getId()).getPublished()).isTrue();
        }

        @Test
        void should_keep_a_page_hidden_individually_when_another_portal_unpublishes_the_api_during_the_publish() {
            var hiddenPage = aHiddenPage();
            var publishedPage = aHiddenPage();
            publishedPage.setPublished(true);
            var otherListing = aVisibleListing(defaultPortalSection);
            queryService.initWith(List.of(defaultPortalSection, otherPortalSection, otherListing, hiddenPage, publishedPage));
            var unpublishFromDefaultPortal = competeBeforeNextCreate(() -> unpublishFrom(DEFAULT_PORTAL_ID));

            var listing = publishTo(otherPortalSection.getId()).listing();
            unpublishFromDefaultPortal.get().join();

            assertThat(stored(listing.getId()).getPublished()).isTrue();
            assertThat(stored(otherListing.getId()).getPublished()).isFalse();
            assertThat(stored(publishedPage.getId()).getPublished()).isTrue();
            assertThat(stored(hiddenPage.getId()).getPublished()).isFalse();
        }
    }

    @Test
    void should_refuse_while_another_change_of_the_api_publication_holds_the_lock() {
        var section = aSection("APIs");
        var hiddenPage = aHiddenPage();
        queryService.initWith(List.of(section, hiddenPage));
        publicationLock.givenHeldElsewhere(ENV_ID, API_ID);

        assertThatThrownBy(() -> publishTo(section.getId())).isInstanceOf(ApiPublicationInProgressException.class);

        assertThat(listingRows()).isEmpty();
        assertThat(stored(hiddenPage.getId()).getPublished()).isFalse();
    }

    @Test
    void should_hold_the_lock_of_the_api_while_writing_the_listing() {
        var section = aSection("APIs");
        queryService.initWith(List.of(section));
        var heldWhileWriting = new AtomicBoolean();
        beforeNextCreate = () -> heldWhileWriting.set(publicationLock.isHeld(ENV_ID, API_ID));

        publishTo(section.getId());

        assertThat(heldWhileWriting).isTrue();
        assertThat(publicationLock.isHeld(ENV_ID, API_ID)).isFalse();
    }

    /** The competing request arrives while this one writes its listing, and has to wait for it. */
    private AtomicReference<CompletableFuture<Void>> competeBeforeNextCreate(Runnable competingRequest) {
        var competing = new AtomicReference<CompletableFuture<Void>>();
        beforeNextCreate = () -> competing.set(publicationLock.startCompeting(ENV_ID, API_ID, competingRequest));
        return competing;
    }

    private void unpublishFrom(PortalId portalId) {
        unpublishUseCase.execute(new UnpublishApiFromPortalUseCase.Input(ENV_ID, API_ID, portalId));
    }

    private PublishApiToPortalUseCase.Output publishTo(PortalNavigationItemId sectionId) {
        return useCase.execute(new PublishApiToPortalUseCase.Input(ORG_ID, ENV_ID, API_ID, sectionId));
    }

    private List<PortalNavigationItem> listingRows() {
        return crudService.storage().stream().filter(PortalNavigationApi.class::isInstance).toList();
    }

    private static PortalNavigationFolder aSection(String title) {
        var section = aFolder(title);
        section.markAsRoot();
        return section;
    }

    private static PortalNavigationFolder aSectionOf(PortalId portalId, String title) {
        var section = aFolder(title).toBuilder().reference(portal(portalId)).build();
        section.markAsRoot();
        return section;
    }

    private static NavigationItemReference portal(PortalId portalId) {
        return new NavigationItemReference.PortalReference(portalId);
    }

    private static PortalNavigationApi aHiddenListing(PortalNavigationFolder parent) {
        var listing = anApi(PortalNavigationItemId.random().json(), "Api A", parent.getId(), API_ID);
        listing.updateParent(parent);
        listing.setPublished(false);
        return listing;
    }

    private static PortalNavigationApi aVisibleListing(PortalNavigationFolder parent) {
        var listing = anApi(PortalNavigationItemId.random().json(), "Api A", parent.getId(), API_ID);
        listing.updateParent(parent);
        return listing;
    }

    private static PortalNavigationItem aHiddenPage() {
        var page = aPage("Internal", null).toBuilder().reference(ownedBy(API_ID)).build();
        page.markAsRoot();
        page.setPublished(false);
        return page;
    }

    private PortalNavigationItem stored(PortalNavigationItemId id) {
        return queryService.findByIdAndEnvironmentId(ENV_ID, id);
    }

    private static NavigationItemReference ownedBy(String apiId) {
        return new NavigationItemReference.ApiReference(apiId);
    }
}
