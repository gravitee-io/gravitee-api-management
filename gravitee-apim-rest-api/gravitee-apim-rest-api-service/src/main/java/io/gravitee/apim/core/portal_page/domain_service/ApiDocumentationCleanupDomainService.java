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
package io.gravitee.apim.core.portal_page.domain_service;

import io.gravitee.apim.core.DomainService;
import io.gravitee.apim.core.portal_page.crud_service.PortalNavigationItemCrudService;
import io.gravitee.apim.core.portal_page.crud_service.PortalPageContentCrudService;
import io.gravitee.apim.core.portal_page.model.AutomationMetadata;
import io.gravitee.apim.core.portal_page.model.NavigationItemReference;
import io.gravitee.apim.core.portal_page.model.PortalNavigationApi;
import io.gravitee.apim.core.portal_page.model.PortalNavigationItem;
import io.gravitee.apim.core.portal_page.model.PortalNavigationItemId;
import io.gravitee.apim.core.portal_page.model.PortalNavigationItemQueryCriteria;
import io.gravitee.apim.core.portal_page.model.PortalNavigationItemType;
import io.gravitee.apim.core.portal_page.model.PortalNavigationPage;
import io.gravitee.apim.core.portal_page.model.PortalPageContent;
import io.gravitee.apim.core.portal_page.model.PortalPageContentId;
import io.gravitee.apim.core.portal_page.query_service.PortalNavigationItemsQueryService;
import io.gravitee.apim.core.portal_page.query_service.PortalPageContentQueryService;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;

@DomainService
@RequiredArgsConstructor
public class ApiDocumentationCleanupDomainService {

    private final PortalNavigationItemsQueryService navigationItemsQueryService;
    private final PortalNavigationItemCrudService navigationItemCrudService;
    private final PortalPageContentQueryService pageContentQueryService;
    private final PortalPageContentCrudService pageContentCrudService;

    public void cleanupForApi(String environmentId, String apiId) {
        var owner = new NavigationItemReference.ApiReference(apiId);
        var environmentItems = navigationItemsQueryService.search(
            PortalNavigationItemQueryCriteria.builder().environmentId(environmentId).build()
        );
        var itemsToDelete = new ArrayList<PortalNavigationItem>();
        environmentItems
            .stream()
            .filter(item -> owner.equals(item.getReference()))
            .filter(ApiDocumentationCleanupDomainService::isDocumentation)
            .forEach(itemsToDelete::add);
        // A listing left behind would stay published in the portal as an empty entry for an API that no longer exists
        itemsToDelete.addAll(findListingsWithDescendants(environmentItems, apiId));
        var navigationIds = itemsToDelete.stream().map(PortalNavigationItem::getId).collect(Collectors.toSet());
        var contentIds = itemsToDelete
            .stream()
            .filter(PortalNavigationPage.class::isInstance)
            .map(PortalNavigationPage.class::cast)
            .map(PortalNavigationPage::getPortalPageContentId)
            .collect(Collectors.toSet());

        // Automation can persist content before its navigation item is materialized.
        pageContentQueryService
            .findByReference(environmentId, AutomationMetadata.ReferenceType.API, apiId)
            .stream()
            .map(PortalPageContent::getId)
            .forEach(contentIds::add);

        var contentToDelete = findExclusiveContentIds(environmentId, navigationIds, contentIds);
        // Keep navigation references until content deletion succeeds, so cleanup can be retried.
        contentToDelete.forEach(pageContentCrudService::delete);
        if (!navigationIds.isEmpty()) {
            navigationItemCrudService.deleteByIds(List.copyOf(navigationIds));
            closeOrderGaps(environmentItems, itemsToDelete, navigationIds).forEach(navigationItemCrudService::update);
        }
    }

    /**
     * Shifts each surviving sibling down by the number of removed siblings ordered before it, as
     * {@link PortalNavigationItemDomainService#delete} does for a single item: an item appended later takes the
     * order equal to the sibling count, so a gap left here would make it collide with an existing sibling.
     */
    private static List<PortalNavigationItem> closeOrderGaps(
        List<PortalNavigationItem> environmentItems,
        List<PortalNavigationItem> removedItems,
        Set<PortalNavigationItemId> removedIds
    ) {
        var shiftedSiblings = new ArrayList<PortalNavigationItem>();
        environmentItems
            .stream()
            .filter(item -> !removedIds.contains(item.getId()))
            .forEach(survivor -> {
                var removedBefore = removedItems
                    .stream()
                    .filter(removed -> areSiblings(removed, survivor))
                    .filter(removed -> removed.getOrder() < survivor.getOrder())
                    .count();
                if (removedBefore > 0) {
                    survivor.setOrder(survivor.getOrder() - (int) removedBefore);
                    shiftedSiblings.add(survivor);
                }
            });
        return shiftedSiblings;
    }

    private static boolean areSiblings(PortalNavigationItem removed, PortalNavigationItem survivor) {
        if (removed.getParentId() != null) {
            return removed.getParentId().equals(survivor.getParentId()) && removed.getReference().equals(survivor.getReference());
        }
        return (
            survivor.getParentId() == null &&
            removed.getArea() == survivor.getArea() &&
            removed.getReference().sharesRootNamespaceWith(survivor.getReference())
        );
    }

    private List<PortalPageContentId> findExclusiveContentIds(
        String environmentId,
        Set<PortalNavigationItemId> navigationIds,
        Set<PortalPageContentId> contentIds
    ) {
        if (contentIds.isEmpty()) {
            return List.of();
        }

        // Retained pages may reference the same content across environments.
        var sharedContentIds = navigationItemsQueryService
            .search(PortalNavigationItemQueryCriteria.builder().type(PortalNavigationItemType.PAGE).build())
            .stream()
            .filter(PortalNavigationPage.class::isInstance)
            .map(PortalNavigationPage.class::cast)
            .filter(page -> !navigationIds.contains(page.getId()))
            .map(PortalNavigationPage::getPortalPageContentId)
            .filter(contentIds::contains)
            .collect(Collectors.toSet());

        return contentIds
            .stream()
            .filter(id -> !sharedContentIds.contains(id))
            .map(pageContentQueryService::findById)
            .flatMap(Optional::stream)
            .filter(content -> environmentId.equals(content.getEnvironmentId()))
            .map(PortalPageContent::getId)
            .toList();
    }

    /**
     * Items stored under a listing, such as the documentation of the API as a member of an API product, are
     * only reached through it: they go with it rather than being left without a parent.
     */
    private static List<PortalNavigationItem> findListingsWithDescendants(List<PortalNavigationItem> environmentItems, String apiId) {
        var childrenByParentId = environmentItems
            .stream()
            .filter(item -> item.getParentId() != null)
            .collect(Collectors.groupingBy(PortalNavigationItem::getParentId));
        var toVisit = new ArrayDeque<PortalNavigationItem>();
        environmentItems
            .stream()
            .filter(item -> item instanceof PortalNavigationApi listing && listing.appliesToApiId(apiId))
            .forEach(toVisit::push);
        var found = new ArrayList<PortalNavigationItem>();
        var visitedIds = new HashSet<PortalNavigationItemId>();
        while (!toVisit.isEmpty()) {
            var item = toVisit.pop();
            if (visitedIds.add(item.getId())) {
                found.add(item);
                childrenByParentId.getOrDefault(item.getId(), List.of()).forEach(toVisit::push);
            }
        }
        return found;
    }

    private static boolean isDocumentation(PortalNavigationItem item) {
        return switch (item.getType()) {
            case PAGE, FOLDER, LINK -> true;
            default -> false;
        };
    }
}
