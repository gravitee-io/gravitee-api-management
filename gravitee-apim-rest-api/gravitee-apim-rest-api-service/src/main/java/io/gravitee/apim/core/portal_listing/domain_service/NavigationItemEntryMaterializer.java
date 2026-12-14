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

import io.gravitee.apim.core.DomainService;
import io.gravitee.apim.core.api.crud_service.ApiCrudService;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.portal.domain_service.navigation.PortalNavigationValidator;
import io.gravitee.apim.core.portal.exception.PathConflictException;
import io.gravitee.apim.core.portal.model.PortalArea;
import io.gravitee.apim.core.portal.model.PortalId;
import io.gravitee.apim.core.portal.model.PortalVisibility;
import io.gravitee.apim.core.portal_listing.model.PortalListingApiEntry;
import io.gravitee.apim.core.portal_page.crud_service.PortalNavigationItemCrudService;
import io.gravitee.apim.core.portal_page.domain_service.ApiDocumentationSyncDomainService;
import io.gravitee.apim.core.portal_page.model.AutomationMetadata;
import io.gravitee.apim.core.portal_page.model.CreatePortalNavigationItem;
import io.gravitee.apim.core.portal_page.model.NavigationItemReference;
import io.gravitee.apim.core.portal_page.model.PortalNavigationApi;
import io.gravitee.apim.core.portal_page.model.PortalNavigationItem;
import io.gravitee.apim.core.portal_page.model.PortalNavigationItemContainer;
import io.gravitee.apim.core.portal_page.model.PortalNavigationItemId;
import io.gravitee.apim.core.portal_page.model.PortalNavigationItemType;
import io.gravitee.apim.core.portal_page.model.UpdatePortalNavigationItem;
import io.gravitee.apim.core.portal_page.query_service.PortalNavigationItemsQueryService;
import io.gravitee.apim.core.slug.model.Slug;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;

/** Owns the {@link PortalNavigationApi} row lifecycle (upsert at the deterministic id, cascade-dematerialize). */
@DomainService
@RequiredArgsConstructor
class NavigationItemEntryMaterializer {

    private static final PortalArea AREA = PortalArea.TOP_NAVBAR;

    private final PortalNavigationItemCrudService navigationItemCrudService;
    private final PortalNavigationItemsQueryService navigationItemsQueryService;
    private final ApiDocumentationSyncDomainService apiDocumentationSyncDomainService;
    private final ApiCrudService apiCrudService;

    PortalNavigationApi upsert(AuditInfo auditInfo, PortalId portalId, String apiId, PortalListingApiEntry entry, String segment) {
        var navApiId = rowId(auditInfo, portalId, apiId);
        var parent = resolveParent(auditInfo, portalId.toString(), entry.location());
        var title = apiCrudService.get(apiId).getName();
        var visibility = PortalVisibility.resolve(entry.visibility(), parent == null ? null : parent.getVisibility());

        var existing = navigationItemsQueryService.findByIdAndEnvironmentId(auditInfo.environmentId(), navApiId);
        if (existing instanceof PortalNavigationApi navApi) {
            applyUpdate(navApi, apiId, entry, parent, title, segment, visibility);
            return (PortalNavigationApi) navigationItemCrudService.update(navApi);
        }
        rejectIfSegmentTakenByForeignItem(auditInfo, portalId, parent, segment, navApiId, entry.location());
        var create = CreatePortalNavigationItem.builder()
            .id(navApiId)
            .title(title)
            .segment(segment)
            .area(AREA)
            .reference(new NavigationItemReference.PortalReference(portalId))
            .type(PortalNavigationItemType.API)
            .order(entry.order() != null ? entry.order() : 0)
            .apiId(apiId)
            .visibility(visibility)
            .published(true)
            .build();
        return (PortalNavigationApi) navigationItemCrudService.create(
            PortalNavigationItem.from(create, auditInfo.organizationId(), auditInfo.environmentId(), parent)
        );
    }

    void dematerialize(AuditInfo auditInfo, PortalId portalId, String apiId) {
        apiDocumentationSyncDomainService.cleanupNavApi(auditInfo, rowId(auditInfo, portalId, apiId));
    }

    PortalNavigationItemId rowId(AuditInfo auditInfo, PortalId portalId, String apiId) {
        return PortalNavigationItemId.forListingApi(auditInfo, portalId.toString(), apiId);
    }

    PortalNavigationItem findExistingRow(AuditInfo auditInfo, PortalNavigationItemId navApiId) {
        return navigationItemsQueryService.findByIdAndEnvironmentId(auditInfo.environmentId(), navApiId);
    }

    PortalNavigationValidator.PendingUpdate updateForValidation(
        AuditInfo auditInfo,
        PortalId portalId,
        PortalListingApiEntry entry,
        PortalNavigationApi existing,
        String segment
    ) {
        var parent = resolveParent(auditInfo, portalId.toString(), entry.location());
        var visibility = PortalVisibility.resolve(entry.visibility(), parent == null ? null : parent.getVisibility());
        var title = titleForValidation(entry, entry.apiId(auditInfo));
        var toUpdate = UpdatePortalNavigationItem.builder()
            .type(PortalNavigationItemType.API)
            .title(title)
            .segment(segment)
            .order(entry.order() != null ? entry.order() : 0)
            .parentId(parent != null ? parent.getId() : null)
            .visibility(visibility)
            .published(true)
            .build();
        return new PortalNavigationValidator.PendingUpdate(toUpdate, existing);
    }

    CreatePortalNavigationItem itemForValidation(
        AuditInfo auditInfo,
        PortalId portalId,
        String apiId,
        PortalListingApiEntry entry,
        String segment
    ) {
        var parent = resolveParent(auditInfo, portalId.toString(), entry.location());
        var visibility = PortalVisibility.resolve(entry.visibility(), parent == null ? null : parent.getVisibility());
        var title = titleForValidation(entry, apiId);
        return CreatePortalNavigationItem.builder()
            .id(rowId(auditInfo, portalId, apiId))
            .title(title)
            .segment(segment)
            .area(AREA)
            .reference(new NavigationItemReference.PortalReference(portalId))
            .type(PortalNavigationItemType.API)
            .order(entry.order() != null ? entry.order() : 0)
            .apiId(apiId)
            .parentId(parent != null ? parent.getId() : null)
            .visibility(visibility)
            .published(true)
            .automationMetadata(portalAutomationMetadata(portalId, entry.location()))
            .build();
    }

    /**
     * The path segment of each entry of a listing, chosen on the stored items as they are before the write. An entry
     * addressed by HRID takes the slug of its HRID. An entry that holds the id of an API created before the Automation API
     * keeps the segment of its stored item; a new one takes the slug of the API's name, or the API id when that slug is
     * empty or claimed at its location, by another entry of the listing or by another stored item (GKO-3517).
     */
    Map<PortalListingApiEntry, String> segments(AuditInfo auditInfo, PortalId portalId, List<PortalListingApiEntry> entries) {
        Map<PortalListingApiEntry, String> claimed = entries
            .stream()
            .collect(Collectors.toMap(Function.identity(), entry -> claimedSegment(auditInfo, portalId, entry), (first, second) -> first));
        Map<SegmentAt, Long> claims = claimed
            .entrySet()
            .stream()
            .collect(Collectors.groupingBy(claim -> new SegmentAt(claim.getKey().location(), claim.getValue()), Collectors.counting()));
        return claimed
            .entrySet()
            .stream()
            .collect(Collectors.toMap(Map.Entry::getKey, claim -> segment(auditInfo, portalId, claim.getKey(), claim.getValue(), claims)));
    }

    private record SegmentAt(String location, String segment) {}

    // The segment an entry claims: its HRID's slug, the stored segment of an id entry, or the slug of a new id entry's API name
    private String claimedSegment(AuditInfo auditInfo, PortalId portalId, PortalListingApiEntry entry) {
        if (!entry.apiHridContainsUUID()) {
            return Slug.from(entry.apiHrid()).value();
        }
        if (findExistingRow(auditInfo, rowId(auditInfo, portalId, entry.apiId(auditInfo))) instanceof PortalNavigationApi stored) {
            return stored.getSegment();
        }
        return Slug.from(apiName(entry.apiHrid())).value();
    }

    private String segment(
        AuditInfo auditInfo,
        PortalId portalId,
        PortalListingApiEntry entry,
        String claimed,
        Map<SegmentAt, Long> claims
    ) {
        var rowId = rowId(auditInfo, portalId, entry.apiId(auditInfo));
        if (!entry.apiHridContainsUUID() || findExistingRow(auditInfo, rowId) instanceof PortalNavigationApi) {
            return claimed;
        }
        var parent = resolveParent(auditInfo, portalId.toString(), entry.location());
        boolean unavailable =
            claimed.isEmpty() ||
            claims.get(new SegmentAt(entry.location(), claimed)) > 1 ||
            isTakenByForeignItem(auditInfo, portalId, parent, claimed, rowId);
        return unavailable ? Slug.from(entry.apiHrid()).value() : claimed;
    }

    // A validation titles the row after the entry's HRID; an entry that holds an API id is titled after the API, as on upsert
    private String titleForValidation(PortalListingApiEntry entry, String apiId) {
        return entry.apiHridContainsUUID() ? apiName(apiId) : entry.apiHrid();
    }

    private String apiName(String apiId) {
        return apiCrudService.findById(apiId).map(Api::getName).orElse(apiId);
    }

    private void rejectIfSegmentTakenByForeignItem(
        AuditInfo auditInfo,
        PortalId portalId,
        PortalNavigationItemContainer parent,
        String segment,
        PortalNavigationItemId expectedId,
        String location
    ) {
        if (isTakenByForeignItem(auditInfo, portalId, parent, segment, expectedId)) {
            throw PathConflictException.segmentTaken(PathConflictException.EntryKind.LISTING, location);
        }
    }

    private boolean isTakenByForeignItem(
        AuditInfo auditInfo,
        PortalId portalId,
        PortalNavigationItemContainer parent,
        String segment,
        PortalNavigationItemId expectedId
    ) {
        var parentId = Optional.ofNullable(parent).map(PortalNavigationItemContainer::getId).orElse(null);
        return navigationItemsQueryService
            .findByParentIdAndSegment(auditInfo.environmentId(), parentId, segment, new NavigationItemReference.PortalReference(portalId))
            .filter(sibling -> !sibling.getId().equals(expectedId))
            .isPresent();
    }

    private static AutomationMetadata portalAutomationMetadata(PortalId portalId, String location) {
        return new AutomationMetadata(
            AutomationMetadata.ReferenceType.PORTAL,
            portalId.toString(),
            null,
            Optional.ofNullable(location),
            Optional.empty()
        );
    }

    private static void applyUpdate(
        PortalNavigationApi navApi,
        String apiId,
        PortalListingApiEntry entry,
        PortalNavigationItemContainer parent,
        String title,
        String segment,
        PortalVisibility visibility
    ) {
        navApi.setApiId(apiId);
        navApi.setOrder(entry.order() != null ? entry.order() : 0);
        navApi.setTitle(title);
        navApi.setSegment(segment);
        navApi.setVisibility(visibility);
        navApi.setPublished(true);
        if (parent == null) {
            navApi.markAsRoot();
        } else {
            navApi.updateParent(parent);
        }
    }

    private PortalNavigationItemContainer resolveParent(AuditInfo auditInfo, String portalId, String location) {
        var folderId = PortalNavigationItemId.forPortalFolder(auditInfo, portalId, location);
        if (folderId == null) {
            return null;
        }
        var existing = navigationItemsQueryService.findByIdAndEnvironmentId(auditInfo.environmentId(), folderId);
        if (existing instanceof PortalNavigationItemContainer container) {
            return container;
        }
        return PortalNavigationItemContainer.phantom(folderId);
    }
}
