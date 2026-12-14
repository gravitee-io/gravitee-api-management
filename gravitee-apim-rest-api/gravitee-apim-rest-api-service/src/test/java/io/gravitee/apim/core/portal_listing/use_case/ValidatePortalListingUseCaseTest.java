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
package io.gravitee.apim.core.portal_listing.use_case;

import static org.assertj.core.api.Assertions.assertThat;
<<<<<<< HEAD
=======
import static org.assertj.core.api.Assertions.catchThrowable;
>>>>>>> f15abe0 (fix(automation): report in the dry run what a portal listing write refuses (GKO-3518))
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

import fixtures.core.model.PortalFixtures;
import inmemory.ApiCrudServiceInMemory;
import inmemory.ApiProductQueryServiceInMemory;
import inmemory.PortalCrudServiceInMemory;
import inmemory.PortalListingCrudServiceInMemory;
import inmemory.PortalNavigationItemSourceDomainServiceInMemory;
import inmemory.PortalNavigationItemsCrudServiceInMemory;
import inmemory.PortalNavigationItemsQueryServiceInMemory;
import inmemory.PortalPageContentQueryServiceInMemory;
import io.gravitee.apim.core.api.crud_service.ApiCrudService;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.portal.domain_service.PortalAutomationScopeDomainService;
import io.gravitee.apim.core.portal.model.Portal;
import io.gravitee.apim.core.portal.model.PortalId;
import io.gravitee.apim.core.portal.model.PortalNavigationStructure;
<<<<<<< HEAD
=======
import io.gravitee.apim.core.portal_listing.domain_service.InMemoryPortalListingSync;
import io.gravitee.apim.core.portal_listing.domain_service.PortalListingSyncDomainService;
>>>>>>> f15abe0 (fix(automation): report in the dry run what a portal listing write refuses (GKO-3518))
import io.gravitee.apim.core.portal_listing.domain_service.ValidatePortalListingDomainService;
import io.gravitee.apim.core.portal_listing.domain_service.ValidatePortalListingWriteDomainService;
import io.gravitee.apim.core.portal_listing.model.PortalListingApiEntry;
import io.gravitee.apim.core.portal_listing.model.PortalListingId;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationItemValidatorService;
import io.gravitee.rest.api.service.common.HRIDToUUID;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ValidatePortalListingUseCaseTest {

    private static final AuditInfo AUDIT_INFO = AuditInfo.builder()
        .organizationId("organization-id")
        .environmentId("environment-id")
        .actor(AuditActor.builder().userId("user-id").build())
        .build();
    private static final String PORTAL_HRID = "default-portal";
    private static final String LISTING_HRID = "default-listing";
    private static final PortalId PORTAL_ID = PortalId.of(HRIDToUUID.portal().context(AUDIT_INFO).hrid(PORTAL_HRID).id());
    private static final PortalListingId LISTING_ID = PortalListingId.of(
        HRIDToUUID.portalListing().context(AUDIT_INFO).portal(PORTAL_HRID).hrid(LISTING_HRID).id()
    );
    private static final PortalListingId OTHER_LISTING_ID = PortalListingId.of(
        HRIDToUUID.portalListing().context(AUDIT_INFO).portal(PORTAL_HRID).hrid("other-listing").id()
    );

    private final ApiCrudServiceInMemory apiCrud = new ApiCrudServiceInMemory();
    private final ValidatePortalListingDomainService validator = new ValidatePortalListingDomainService(
        new PortalAutomationScopeDomainService(new PortalCrudServiceInMemory(), () -> false),
        apiCrud
    );
<<<<<<< HEAD
=======
    private final PortalListingCrudServiceInMemory portalListingCrud = new PortalListingCrudServiceInMemory();
    private final PortalNavigationItemsCrudServiceInMemory navCrud = new PortalNavigationItemsCrudServiceInMemory();
    private final PortalNavigationItemsQueryServiceInMemory navQuery = new PortalNavigationItemsQueryServiceInMemory(navCrud.storage());
    private final PortalPageContentQueryServiceInMemory pageContentQuery = new PortalPageContentQueryServiceInMemory();
    private final PortalListingSyncDomainService syncService = aSyncService();
    private CreateOrUpdatePortalListingUseCase write;
>>>>>>> f15abe0 (fix(automation): report in the dry run what a portal listing write refuses (GKO-3518))
    private ValidatePortalListingUseCase useCase;

    @BeforeEach
    void setUp() {
        apiCrud.initWith(List.of(anApi("pets-api"), anApi("shop-api")));
<<<<<<< HEAD
        useCase = new ValidatePortalListingUseCase(validator);
=======
        portalListingCrud.reset();
        navCrud.reset();
        var writeValidator = new ValidatePortalListingWriteDomainService(validator, syncService);
        write = new CreateOrUpdatePortalListingUseCase(writeValidator, portalListingCrud, syncService);
        useCase = new ValidatePortalListingUseCase(writeValidator);
    }

    private PortalListingSyncDomainService aSyncService() {
        var navigationValidator = new PortalNavigationItemValidatorService(
            navQuery,
            pageContentQuery,
            new ApiProductQueryServiceInMemory(),
            new PortalNavigationItemSourceDomainServiceInMemory(),
            apiCrud
        );
        return InMemoryPortalListingSync.create(navCrud, navQuery, pageContentQuery, portalListingCrud, apiCrud, navigationValidator);
    }

    private ValidatePortalListingUseCase aDryRunWith(ValidatePortalListingDomainService listingValidator) {
        return new ValidatePortalListingUseCase(new ValidatePortalListingWriteDomainService(listingValidator, syncService));
    }

    @Nested
    class WhatTheWriteRefuses {

        @Test
        void should_report_an_api_at_the_root() {
            assertReportsTheWriteRefusal(aListing(LISTING_ID, new PortalListingApiEntry("pets-api", "/", 1)), "parentId");
        }

        @Test
        void should_report_the_same_api_twice() {
            assertReportsTheWriteRefusal(
                aListing(
                    LISTING_ID,
                    new PortalListingApiEntry("pets-api", "/projects/alpha", 1),
                    new PortalListingApiEntry("pets-api", "/projects/alpha", 2)
                ),
                "already used by another API navigation item"
            );
        }

        @Test
        void should_report_an_api_another_listing_already_puts_in_the_navigation() {
            write.execute(aListing(OTHER_LISTING_ID, new PortalListingApiEntry("pets-api", "/projects/alpha", 1)));

            assertReportsTheWriteRefusal(
                aListing(LISTING_ID, new PortalListingApiEntry("pets-api", "/projects/alpha", 1)),
                "Parent item with provided id does not exist"
            );
        }

        private void assertReportsTheWriteRefusal(CreateOrUpdatePortalListingUseCase.Input input, String expectedInMessage) {
            var storedListings = List.copyOf(portalListingCrud.storage());
            var storedNavigation = List.copyOf(navCrud.storage());

            var output = useCase.execute(input);

            assertThat(portalListingCrud.storage()).containsExactlyElementsOf(storedListings);
            assertThat(navCrud.storage()).containsExactlyElementsOf(storedNavigation);
            var refusal = catchThrowable(() -> write.execute(input));
            assertThat(refusal).hasMessageContaining(expectedInMessage);
            assertThat(output.errors())
                .singleElement()
                .satisfies(error -> {
                    assertThat(error.isSevere()).isTrue();
                    assertThat(error.getMessage()).isEqualTo(refusal.getMessage());
                });
        }

        private static CreateOrUpdatePortalListingUseCase.Input aListing(PortalListingId id, PortalListingApiEntry... apis) {
            return new CreateOrUpdatePortalListingUseCase.Input(AUDIT_INFO, id, PORTAL_ID, List.of(apis));
        }
>>>>>>> f15abe0 (fix(automation): report in the dry run what a portal listing write refuses (GKO-3518))
    }

    @Test
    void should_return_listing_id_and_no_errors_for_well_formed_input() {
        var output = useCase.execute(
            new CreateOrUpdatePortalListingUseCase.Input(
                AUDIT_INFO,
                LISTING_ID,
                PORTAL_ID,
                List.of(new PortalListingApiEntry("pets-api", "/projects/alpha", 1))
            )
        );

        assertThat(output.id()).isEqualTo(LISTING_ID);
        assertThat(output.errors()).isEmpty();
    }

    @Test
<<<<<<< HEAD
=======
    void should_refuse_a_path_the_write_would_refuse() {
        var conflict = PathConflictException.segmentTaken(PathConflictException.EntryKind.LISTING, "/projects/alpha");
        var conflictingSync = mock(PortalListingSyncDomainService.class);
        doThrow(conflict).when(conflictingSync).validateForConflicts(any(), any(), any());
        var dryRun = new ValidatePortalListingUseCase(new ValidatePortalListingWriteDomainService(validator, conflictingSync));
        var input = new CreateOrUpdatePortalListingUseCase.Input(
            AUDIT_INFO,
            LISTING_ID,
            PORTAL_ID,
            List.of(new PortalListingApiEntry("pets-api", "/projects/alpha", 1))
        );

        var output = dryRun.execute(input);

        assertThat(output.errors())
            .singleElement()
            .satisfies(error -> {
                assertThat(error.isSevere()).isTrue();
                assertThat(error.getMessage()).isEqualTo(conflict.getMessage());
            });
    }

    @Test
>>>>>>> f15abe0 (fix(automation): report in the dry run what a portal listing write refuses (GKO-3518))
    void should_not_block_when_referenced_portal_does_not_exist() {
        // Orphan tolerance — no parent-existence check.
        var output = useCase.execute(
            new CreateOrUpdatePortalListingUseCase.Input(
                AUDIT_INFO,
                LISTING_ID,
                PORTAL_ID,
                List.of(new PortalListingApiEntry("pets-api", "/projects/alpha", 1))
            )
        );

        assertThat(output.errors()).isEmpty();
    }

    @Test
    void should_refuse_a_listing_on_another_portal_while_the_default_portal_is_alone() {
        var portals = new PortalCrudServiceInMemory();
        portals.initWith(
            List.of(
                Portal.of(
                    PortalId.of("00000000-0000-0000-0000-0000000000d1"),
                    AUDIT_INFO.environmentId(),
                    AUDIT_INFO.organizationId(),
                    "Developer Portal",
                    PortalNavigationStructure.empty(),
                    null,
                    true,
                    PortalFixtures.PORTAL_ACCESS_POINT_ID
                )
            )
        );
<<<<<<< HEAD
        var withADefaultPortal = new ValidatePortalListingUseCase(
=======
        var withADefaultPortal = aDryRunWith(
>>>>>>> f15abe0 (fix(automation): report in the dry run what a portal listing write refuses (GKO-3518))
            new ValidatePortalListingDomainService(new PortalAutomationScopeDomainService(portals, () -> false), apiCrud)
        );

        var output = withADefaultPortal.execute(
            new CreateOrUpdatePortalListingUseCase.Input(
                AUDIT_INFO,
                LISTING_ID,
                PORTAL_ID,
                List.of(new PortalListingApiEntry("pets-api", "/projects/alpha", 1))
            )
        );

        assertThat(output.errors()).anyMatch(e -> e.getMessage().contains("established portal"));
    }

    @Test
    void should_surface_location_format_errors_with_indexed_field_name() {
        var output = useCase.execute(
            new CreateOrUpdatePortalListingUseCase.Input(
                AUDIT_INFO,
                LISTING_ID,
                PORTAL_ID,
                List.of(new PortalListingApiEntry("pets-api", "/projects/alpha", 1), new PortalListingApiEntry("shop-api", "bad", 2))
            )
        );

        assertThat(output.errors()).anyMatch(e -> e.getMessage().contains("apis[1].location"));
    }

    @Test
    void should_surface_error_when_referenced_api_does_not_exist() {
        var output = useCase.execute(
            new CreateOrUpdatePortalListingUseCase.Input(
                AUDIT_INFO,
                LISTING_ID,
                PORTAL_ID,
                List.of(new PortalListingApiEntry("ghost-api", "/projects/alpha", 1))
            )
        );

        assertThat(output.errors()).anyMatch(e -> e.getMessage().contains("apis[0]") && e.getMessage().contains("ghost-api"));
    }

    @Test
    void should_surface_error_when_referenced_api_belongs_to_another_environment() {
        apiCrud.initWith(
            List.of(
                Api.builder()
                    .id(HRIDToUUID.api().context(AUDIT_INFO).hrid("foreign-api").id())
                    .name("foreign-api")
                    .environmentId("another-environment-id")
                    .build()
            )
        );

        var output = useCase.execute(
            new CreateOrUpdatePortalListingUseCase.Input(
                AUDIT_INFO,
                LISTING_ID,
                PORTAL_ID,
                List.of(new PortalListingApiEntry("foreign-api", "/projects/alpha", 1))
            )
        );

        assertThat(output.errors()).anyMatch(e -> e.getMessage().contains("apis[0]") && e.getMessage().contains("foreign-api"));
    }

    @Test
    void should_check_api_existence_in_a_single_batched_call_for_multiple_entries() {
        ApiCrudService apiCrudSpy = spy(apiCrud);
        var spiedUseCase = aDryRunWith(
            new ValidatePortalListingDomainService(
                new PortalAutomationScopeDomainService(new PortalCrudServiceInMemory(), () -> false),
                apiCrudSpy
            )
        );

        spiedUseCase.execute(
            new CreateOrUpdatePortalListingUseCase.Input(
                AUDIT_INFO,
                LISTING_ID,
                PORTAL_ID,
                List.of(
                    new PortalListingApiEntry("pets-api", "/projects/alpha", 1),
                    new PortalListingApiEntry("shop-api", "/projects/beta", 2)
                )
            )
        );

        verify(apiCrudSpy).findByIds(anyList(), eq(AUDIT_INFO.environmentId()));
        verify(apiCrudSpy, never()).existsById(any());
    }

    private static Api anApi(String hrid) {
        return Api.builder()
            .id(HRIDToUUID.api().context(AUDIT_INFO).hrid(hrid).id())
            .name(hrid)
            .environmentId(AUDIT_INFO.environmentId())
            .build();
    }
}
