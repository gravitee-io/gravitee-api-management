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
import io.gravitee.apim.core.api.crud_service.ApiCrudService;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.portal.domain_service.NavigationPortalDomainService;
import io.gravitee.apim.core.portal.exception.NavigationPortalNotResolvedException;
import io.gravitee.apim.core.portal.model.PortalArea;
import io.gravitee.apim.core.portal.model.PortalVisibility;
import io.gravitee.apim.core.portal_page.crud_service.PortalNavigationItemCrudService;
import io.gravitee.apim.core.portal_page.crud_service.PortalPageContentCrudService;
import io.gravitee.apim.core.portal_page.exception.InvalidPortalNavigationItemDataException;
import io.gravitee.apim.core.portal_page.exception.PageContentNotFoundException;
import io.gravitee.apim.core.portal_page.model.CreatePortalNavigationItem;
import io.gravitee.apim.core.portal_page.model.NavigationItemReference;
import io.gravitee.apim.core.portal_page.model.PortalNavigationApi;
import io.gravitee.apim.core.portal_page.model.PortalNavigationApiProduct;
import io.gravitee.apim.core.portal_page.model.PortalNavigationItem;
import io.gravitee.apim.core.portal_page.model.PortalNavigationItemContainer;
import io.gravitee.apim.core.portal_page.model.PortalNavigationItemId;
import io.gravitee.apim.core.portal_page.model.PortalNavigationItemSource.FetchState;
import io.gravitee.apim.core.portal_page.model.PortalNavigationItemType;
import io.gravitee.apim.core.portal_page.model.PortalNavigationPage;
import io.gravitee.apim.core.portal_page.model.PortalPageContentType;
import io.gravitee.apim.core.portal_page.model.UpdatePortalNavigationItem;
import io.gravitee.apim.core.portal_page.model.UpdatePortalPageContent;
import io.gravitee.apim.core.portal_page.query_service.PortalNavigationItemsQueryService;
import io.gravitee.apim.core.portal_page.query_service.PortalPageContentQueryService;
import io.gravitee.apim.core.slug.model.Slug;
import io.gravitee.common.utils.TimeProvider;
import jakarta.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;

@DomainService
@CustomLog
@RequiredArgsConstructor
public class PortalNavigationItemDomainService {

    private static final int MAX_PROPAGATION_NESTING_LEVEL = 50;

    private final PortalNavigationItemCrudService crudService;
    private final PortalNavigationItemsQueryService queryService;
    private final PortalPageContentCrudService pageContentCrudService;
    private final PortalPageContentQueryService pageContentQueryService;
    private final ApiCrudService apiCrudService;
    private final PortalNavigationItemSourceDomainService sourceDomainService;
    private final ApiOwnedNavigationDomainService apiOwnedNavigationDomainService;
    private final NavigationPortalDomainService navigationPortalDomainService;

    /**
     * Creates the items in order. The portal of the items that name none is resolved once, before anything is
     * written, so a refusal leaves no item of the batch behind.
     */
    public List<PortalNavigationItem> createAll(String organizationId, String environmentId, List<CreatePortalNavigationItem> items) {
        resolveOwners(organizationId, environmentId, items);
        return items
            .stream()
            .map(item -> create(organizationId, environmentId, item))
            .toList();
    }

    public PortalNavigationItem create(String organizationId, String environmentId, CreatePortalNavigationItem createPortalNavigationItem) {
        resolveOwners(organizationId, environmentId, List.of(createPortalNavigationItem));
        int sanitizedOrder = this.sanitizeOrderForInsertion(
            createPortalNavigationItem.getParentId(),
            environmentId,
            createPortalNavigationItem.getArea(),
            createPortalNavigationItem.getOrder(),
            createPortalNavigationItem.getReference()
        );
        createPortalNavigationItem.setOrder(sanitizedOrder);

        if (
            createPortalNavigationItem.getType() == PortalNavigationItemType.PAGE &&
            createPortalNavigationItem.getPortalPageContentId() == null
        ) {
            final var defaultPageContent = pageContentCrudService.createDefault(
                organizationId,
                environmentId,
                createPortalNavigationItem.getContentType()
            );
            createPortalNavigationItem.setPortalPageContentId(defaultPageContent.getId());
        }

        if (createPortalNavigationItem.getType() == PortalNavigationItemType.API) {
            Api api = apiCrudService.get(createPortalNavigationItem.getApiId());
            createPortalNavigationItem.setTitle(api.getName());
        }

        var parentId = createPortalNavigationItem.getParentId();
        var parent = parentId != null ? resolveParentContainer(parentId, environmentId) : null;

        if (createPortalNavigationItem.getSegment() == null) {
            var usedSegments = retrieveSiblingItems(
                parentId,
                environmentId,
                createPortalNavigationItem.getArea(),
                createPortalNavigationItem.getReference()
            )
                .stream()
                .map(item -> new Slug(item.getSegment()))
                .collect(Collectors.toSet());
            createPortalNavigationItem.setSegment(Slug.from(createPortalNavigationItem.getTitle(), usedSegments).value());
        }

        var itemToCreate = PortalNavigationItem.from(createPortalNavigationItem, organizationId, environmentId, parent);
        final var portalNavigationItem = this.crudService.create(itemToCreate);

        // Update orders of all following sibling items
        this.retrieveSiblingItems(
                portalNavigationItem.getParentId(),
                portalNavigationItem.getEnvironmentId(),
                createPortalNavigationItem.getArea(),
                portalNavigationItem.getReference()
            )
            .stream()
            .filter(item -> !Objects.equals(item.getId(), portalNavigationItem.getId()))
            .filter(sibling -> sibling.getOrder() >= portalNavigationItem.getOrder())
            .forEach(followingSibling -> {
                followingSibling.setOrder(followingSibling.getOrder() + 1);
                this.crudService.update(followingSibling);
            });

        if (portalNavigationItem instanceof PortalNavigationPage page && page.getSource() != null) {
            return fetchPageContent(page);
        }

        return portalNavigationItem;
    }

    /**
     * Fetches the sourced content and overwrites the page content with it. A failed fetch is recorded
     * in {@code lastFetchError} instead of failing the operation. A missing page content is an
     * internal inconsistency, not a fetch failure, and is propagated.
     * <p>
     * {@code lastFetchAttemptAt} is stamped on every attempt, {@code lastFetchedAt} only on success.
     */
    public PortalNavigationItem fetchPageContent(PortalNavigationPage page) {
        final var source = page.getSource();
        if (source == null) {
            throw InvalidPortalNavigationItemDataException.noSourceConfigured(page.getId().json());
        }
        source.registerFetchAttempt();
        final var attemptedAt = source.getLastFetchAttemptAt();
        // Stamped and persisted before surfacing the inconsistency: without it the broken page is retried on every tick
        final var pageContent = pageContentQueryService.findById(page.getPortalPageContentId()).orElse(null);
        if (pageContent == null) {
            // Not a fetch failure: the error, if any, stays the one of the last real attempt
            recordFetchState(page, new FetchState(attemptedAt, null, source.getLastFetchError()));
            throw new PageContentNotFoundException(page.getPortalPageContentId().toString());
        }
        final var ownerAtFetch = page.getReference();
        final var parentAtFetch = page.getParentId();
        FetchState outcome;
        try {
            final var fetchedContent = sourceDomainService.fetchContent(source);
            // The remote call takes time: by now the page may be gone, or point at another source
            final var current = queryService.findByIdAndEnvironmentId(page.getEnvironmentId(), page.getId());
            if (current == null) {
                log.debug("Portal navigation page [id={}] was deleted while its content was being fetched", page.getId().json());
                return page;
            }
            if (
                !Objects.equals(ownerAtFetch, current.getReference()) ||
                !Objects.equals(parentAtFetch, current.getParentId()) ||
                !(current instanceof PortalNavigationPage currentPage) ||
                !pageContent.getId().equals(currentPage.getPortalPageContentId())
            ) {
                return current;
            }
            if (current.getSource() == null || !current.getSource().sameOriginAs(source)) {
                log.debug("Source of portal navigation page [id={}] changed while its content was being fetched", page.getId().json());
                return current;
            }
            pageContent.update(UpdatePortalPageContent.builder().content(fetchedContent).build());
            pageContentCrudService.update(pageContent);
            outcome = FetchState.succeeded(attemptedAt, TimeProvider.instantNow());
        } catch (Exception e) {
            log.warn(
                "Failed to fetch content of portal navigation page [id={}, sourceType={}]",
                page.getId().json(),
                source.getSourceType(),
                e
            );
            // Built here rather than taken from the exception: the stored message is returned by the
            // API, and an arbitrary one may quote the configuration and its secrets.
            outcome = FetchState.failed(attemptedAt, "Unable to fetch content from source type %s.".formatted(source.getSourceType()));
        }
        return recordFetchState(page, outcome);
    }

    /** Only the fetch state is written back: whatever else changed on the page since it was loaded must survive. */
    private PortalNavigationItem recordFetchState(PortalNavigationPage page, FetchState fetchState) {
        final var source = page.getSource();
        fetchState.applyTo(source);
        return crudService.updateSourceFetchState(page.getId(), source, fetchState).orElse(page);
    }

    /** Resolves all missing owners before validating or creating the requested items and their content. */
    public void resolveOwners(String organizationId, String environmentId, List<CreatePortalNavigationItem> items) {
        var unnamed = items
            .stream()
            .filter(item -> item.getReference() == null)
            .toList();
        if (unnamed.isEmpty()) {
            return;
        }
        var portal = navigationPortalDomainService.resolveReference(organizationId, environmentId);
        var pending = items
            .stream()
            .filter(item -> item.getId() != null)
            .collect(Collectors.toMap(CreatePortalNavigationItem::getId, item -> item, (first, ignored) -> first));
        for (var item : unnamed) {
            if (item.getParentId() == null) {
                continue;
            }
            var pendingParent = pending.get(item.getParentId());
            if (pendingParent != null) {
                if (
                    pendingParent.getReference() instanceof NavigationItemReference.PortalReference parentPortal &&
                    !parentPortal.equals(portal)
                ) {
                    throw NavigationPortalNotResolvedException.foreignDestination(environmentId);
                }
            } else if (belongsToAnotherPortal(queryService.findByIdAndEnvironmentId(environmentId, item.getParentId()), portal)) {
                throw NavigationPortalNotResolvedException.foreignDestination(environmentId);
            }
        }
        unnamed.forEach(item -> item.setReference(portal));
    }

    private static boolean belongsToAnotherPortal(@Nullable PortalNavigationItem parent, NavigationItemReference.PortalReference portal) {
        return (
            parent != null &&
            parent.getReference() instanceof NavigationItemReference.PortalReference parentPortal &&
            !parentPortal.equals(portal)
        );
    }

    /** Sibling order and generated segments belong to the same portal or API documentation namespace. */
    private List<PortalNavigationItem> retrieveSiblingItems(
        PortalNavigationItemId parentId,
        String environmentId,
        PortalArea area,
        NavigationItemReference reference
    ) {
        if (parentId != null) {
            return queryService
                .findByParentIdAndEnvironmentId(environmentId, parentId)
                .stream()
                .filter(item -> reference.equals(item.getReference()))
                .toList();
        }
        return queryService
            .findTopLevelItemsByEnvironmentIdAndPortalArea(environmentId, area)
            .stream()
            .filter(item -> reference.sharesRootNamespaceWith(item.getReference()))
            .toList();
    }

    public void delete(PortalNavigationItem item) {
        final var contentId = item instanceof PortalNavigationPage page ? page.getPortalPageContentId() : null;

        // Reorder siblings at the deleted item's parent level: decrement order for siblings with order > deleted order
        var parentId = item.getParentId();
        var deletedOrder = item.getOrder();
        var siblings = retrieveSiblingItems(parentId, item.getEnvironmentId(), item.getArea(), item.getReference());
        var siblingsToUpdate = siblings
            .stream()
            .filter(sibling -> !sibling.getId().equals(item.getId()))
            .filter(sibling -> sibling.getOrder() > deletedOrder)
            .toList();
        siblingsToUpdate.forEach(sibling -> sibling.setOrder(sibling.getOrder() - 1));

        // Perform deletions/updates for the single item
        if (contentId != null) {
            pageContentCrudService.delete(contentId);
        }
        crudService.delete(item.getId());
        siblingsToUpdate.forEach(crudService::update);
    }

    /** The APIs listed in {@code item} or anywhere below it. */
    public Set<String> findListedApiIds(PortalNavigationItem item) {
        var apiIds = new HashSet<String>();
        var visited = new HashSet<PortalNavigationItemId>();
        var pending = new ArrayList<>(List.of(item));
        while (!pending.isEmpty()) {
            var current = pending.removeLast();
            if (!visited.add(current.getId())) {
                continue;
            }
            if (current instanceof PortalNavigationApi listing) {
                apiIds.add(listing.getApiId());
            }
            pending.addAll(queryService.findByParentIdAndEnvironmentId(current.getEnvironmentId(), current.getId()));
        }
        return apiIds;
    }

    public void deleteWithDescendants(PortalNavigationItem item) {
        if (item.getRootId() == null || PortalNavigationItemId.ZERO.equals(item.getRootId())) {
            // Legacy item without a rootId index — traverse via parent-child links instead
            deleteLegacyDescendantsRecursive(item.getId(), item.getEnvironmentId());
        } else {
            var allUnderRoot = queryService.findAllByRootId(item.getEnvironmentId(), item.getRootId());
            var descendantIds = collectDescendantIds(item.getId(), allUnderRoot);

            allUnderRoot
                .stream()
                .filter(i -> descendantIds.contains(i.getId()))
                .filter(PortalNavigationPage.class::isInstance)
                .map(PortalNavigationPage.class::cast)
                .map(PortalNavigationPage::getPortalPageContentId)
                .forEach(pageContentCrudService::delete);

            if (!descendantIds.isEmpty()) {
                crudService.deleteByIds(new ArrayList<>(descendantIds));
            }
        }

        delete(item);
    }

    private void deleteLegacyDescendantsRecursive(PortalNavigationItemId parentId, String environmentId) {
        for (var child : queryService.findByParentIdAndEnvironmentId(environmentId, parentId)) {
            deleteLegacyDescendantsRecursive(child.getId(), environmentId);
            if (child instanceof PortalNavigationPage page) {
                pageContentCrudService.delete(page.getPortalPageContentId());
            }
            crudService.delete(child.getId());
        }
    }

    private Set<PortalNavigationItemId> collectDescendantIds(PortalNavigationItemId itemId, List<PortalNavigationItem> allItems) {
        var childrenByParent = allItems
            .stream()
            .filter(i -> i.getParentId() != null)
            .collect(Collectors.groupingBy(PortalNavigationItem::getParentId));

        Set<PortalNavigationItemId> result = new HashSet<>();
        collectDescendantIdsRecursive(itemId, childrenByParent, result);
        return result;
    }

    private void collectDescendantIdsRecursive(
        PortalNavigationItemId parentId,
        Map<PortalNavigationItemId, List<PortalNavigationItem>> childrenByParent,
        Set<PortalNavigationItemId> result
    ) {
        for (var child : childrenByParent.getOrDefault(parentId, List.of())) {
            result.add(child.getId());
            collectDescendantIdsRecursive(child.getId(), childrenByParent, result);
        }
    }

    /**
     * Works out where an update places a page, folder or link, before it is validated. The parent a caller
     * sends is the one the item is displayed under, which for the documentation of an API is not always
     * the stored one, and the place decides who owns the item.
     *
     * The displayed parent is kept as renderedParentId so that validation checks the parent the caller chose.
     * An item saved under the parent it is already stored under is not being moved and keeps its owner, so
     * a page the editor once stored below a listing is left as it is. So is a root of an API's documentation
     * sent with no parent, which is what a read of it returns.
     *
     * @param ownerFixed the caller only ever handles items of one API: the owner never changes, and no
     *                   parent on a nested item means the root of that API's documentation rather than the
     *                   portal's top level
     */
    public UpdatePortalNavigationItem resolveDestination(
        UpdatePortalNavigationItem requested,
        PortalNavigationItem existing,
        boolean ownerFixed
    ) {
        return resolveDestination(requested, existing, ownerFixed, null);
    }

    public UpdatePortalNavigationItem resolveDestination(
        UpdatePortalNavigationItem requested,
        PortalNavigationItem existing,
        boolean ownerFixed,
        @Nullable NavigationItemReference.PortalReference portal
    ) {
        var resolved = requested.toBuilder().renderedParentId(null).reference(null).build();
        refuseMoveToAnotherPortal(requested, existing);
        if (!apiOwnedNavigationDomainService.isDocumentation(existing)) {
            return resolved;
        }
        if (Objects.equals(requested.getParentId(), existing.getParentId())) {
            return resolved;
        }
        if (requested.getParentId() == null) {
            if (!ownerFixed) {
                resolved.setReference(newOwnerAt(DocumentationDestination.under(null), null, existing, portal));
            }
            return resolved;
        }
        var parent = queryService.findByIdAndEnvironmentId(existing.getEnvironmentId(), requested.getParentId());
        if (parent == null) {
            return resolved;
        }
        var destination = apiOwnedNavigationDomainService.destinationUnder(existing.getEnvironmentId(), parent);
        var newOwner = newOwnerAt(destination, parent, existing, portal);
        if (newOwner != null && ownerFixed) {
            return resolved;
        }
        resolved.setParentId(destination.storedParentId());
        resolved.setRenderedParentId(destination.renderedParentId());
        resolved.setReference(newOwner);
        return resolved;
    }

    private void refuseMoveToAnotherPortal(UpdatePortalNavigationItem requested, PortalNavigationItem existing) {
        if (
            !(existing.getReference() instanceof NavigationItemReference.PortalReference itemPortal) ||
            requested.getParentId() == null ||
            requested.getParentId().equals(existing.getParentId())
        ) {
            return;
        }
        var environmentId = existing.getEnvironmentId();
        var parent = queryService.findByIdAndEnvironmentId(environmentId, requested.getParentId());
        if (
            parent == null ||
            !(parent.getReference() instanceof NavigationItemReference.PortalReference parentPortal) ||
            parentPortal.equals(itemPortal)
        ) {
            return;
        }
        throw NavigationPortalNotResolvedException.foreignDestination(environmentId);
    }

    /**
     * @return the owner the item takes at the destination, null when it keeps the one it has. An item of the
     *         portal stays with its portal wherever it goes in the portal: only an API takes or gives an item.
     *         An item given up by an API joins the supplied portal, or the portal resolved for unnamed writes.
     * @throws NavigationPortalNotResolvedException when that item lands under a folder of another portal
     */
    @Nullable
    private NavigationItemReference newOwnerAt(
        DocumentationDestination destination,
        @Nullable PortalNavigationItem parent,
        PortalNavigationItem existing,
        @Nullable NavigationItemReference.PortalReference portal
    ) {
        if (destination.apiOwner() != null) {
            return destination.apiOwner().equals(existing.getReference()) ? null : destination.apiOwner();
        }
        if (!(existing.getReference() instanceof NavigationItemReference.ApiReference)) {
            return null;
        }
        var defaultPortal = portal != null
            ? portal
            : navigationPortalDomainService.resolveReference(existing.getOrganizationId(), existing.getEnvironmentId());
        if (belongsToAnotherPortal(parent, defaultPortal)) {
            throw NavigationPortalNotResolvedException.foreignDestination(existing.getEnvironmentId());
        }
        return defaultPortal;
    }

    public PortalNavigationItem update(UpdatePortalNavigationItem toUpdate, PortalNavigationItem originalItem) {
        return update(toUpdate, originalItem, false);
    }

    public PortalNavigationItem update(
        UpdatePortalNavigationItem toUpdate,
        PortalNavigationItem originalItem,
        boolean propagatePublishToChildren
    ) {
        final Integer originalOrder = originalItem.getOrder();
        final PortalNavigationItemId originalParentId = originalItem.getParentId();
        final var changedVisibility = !Objects.equals(originalItem.getVisibility(), toUpdate.getVisibility())
            ? toUpdate.getVisibility()
            : null;
        final var changedPublished = !Objects.equals(originalItem.getPublished(), toUpdate.getPublished()) ? toUpdate.getPublished() : null;
        final var publishedToPropagate = resolvePublishedToPropagate(changedPublished, propagatePublishToChildren);

        final var newOwner = toUpdate.getReference();
        // Items without a stored parent are listed by owner, so the list an item leaves is found with the
        // owner it had and the list it joins with the owner it gets.
        final var originOwner = originalItem.getReference();
        final var destinationOwner = toUpdate.ownerAfter(originalItem);
        // An item that changes owner without changing its stored parent, such as a top-level portal page
        // handed to an API, has still left one list for another: its descendants follow.
        boolean changesList = !Objects.equals(originalParentId, toUpdate.getParentId()) || newOwner != null;

        int sanitizedOrder = changesList
            ? this.sanitizeOrderForInsertion(
                toUpdate.getParentId(),
                originalItem.getEnvironmentId(),
                originalItem.getArea(),
                toUpdate.getOrder(),
                destinationOwner
            )
            : this.sanitizeOrderForReordering(
                toUpdate.getParentId(),
                originalItem.getEnvironmentId(),
                originalItem.getArea(),
                toUpdate.getOrder(),
                destinationOwner
            );

        toUpdate.setOrder(sanitizedOrder);

        if (toUpdate.getSegment() == null) {
            var targetParentId = changesList ? toUpdate.getParentId() : originalItem.getParentId();
            var usedSegments = retrieveSiblingItems(
                targetParentId,
                originalItem.getEnvironmentId(),
                originalItem.getArea(),
                destinationOwner
            )
                .stream()
                .filter(sibling -> !Objects.equals(sibling.getId(), originalItem.getId()))
                .map(sibling -> new Slug(sibling.getSegment()))
                .collect(Collectors.toSet());
            toUpdate.setSegment(Slug.from(toUpdate.getTitle(), usedSegments).value());
        }

        originalItem.update(toUpdate);
        if (newOwner != null) {
            originalItem.changeOwner(newOwner);
        }

        if (changesList) {
            if (toUpdate.getParentId() != null) {
                originalItem.updateParent(resolveParentContainer(toUpdate.getParentId(), originalItem.getEnvironmentId()));
            } else {
                originalItem.markAsRoot();
            }
        }

        var updatedItem = crudService.update(originalItem);

        final var visibilityToPropagate = PortalVisibility.PRIVATE.equals(changedVisibility) ? PortalVisibility.PRIVATE : null;
        if (visibilityToPropagate != null || publishedToPropagate != null) {
            propagateAttributesToDescendants(updatedItem, visibilityToPropagate, publishedToPropagate);
        }
        if (changesList) {
            propagateMoveToDescendants(updatedItem.getId(), updatedItem.getEnvironmentId(), newOwner);
        }

        List<PortalNavigationItem> siblingsToUpdate = new ArrayList<>();
        if (changesList) {
            siblingsToUpdate.addAll(this.reorderDestinationSiblingsOnInsertion(updatedItem, destinationOwner));
            siblingsToUpdate.addAll(this.reorderOriginSiblings(originalOrder, updatedItem, originalParentId, originOwner));
        } else if (!Objects.equals(originalOrder, updatedItem.getOrder())) {
            siblingsToUpdate.addAll(this.reorderDestinationSiblings(originalOrder, updatedItem, destinationOwner));
        }
        siblingsToUpdate.forEach(crudService::update);

        return updatedItem;
    }

    private Boolean resolvePublishedToPropagate(Boolean changedPublished, boolean propagatePublishToChildren) {
        if (changedPublished == null) {
            return null;
        }
        if (Boolean.FALSE.equals(changedPublished)) {
            return false;
        }
        return propagatePublishToChildren ? Boolean.TRUE : null;
    }

    private PortalNavigationItemContainer resolveParentContainer(PortalNavigationItemId parentId, String environmentId) {
        var parent = queryService.findByIdAndEnvironmentId(environmentId, parentId);
        if (!(parent instanceof PortalNavigationItemContainer container)) {
            throw new IllegalStateException("Parent must be a container type (folder or api): " + parentId);
        }
        if (PortalNavigationItemId.ZERO.equals(parent.getRootId())) {
            parent.setRootId(resolveRootId(parentId, environmentId));
        }
        return container;
    }

    private PortalNavigationItemId resolveRootId(PortalNavigationItemId parentId, String environmentId) {
        var parent = queryService.findByIdAndEnvironmentId(environmentId, parentId);
        if (!PortalNavigationItemId.ZERO.equals(parent.getRootId())) return parent.getRootId();
        if (parent.getParentId() == null) return parent.getId();
        return resolveRootId(parent.getParentId(), environmentId);
    }

    /**
     * @param newOwner the owner the moved item took, null when the move did not change it
     */
    private void propagateMoveToDescendants(
        PortalNavigationItemId parentId,
        String environmentId,
        @Nullable NavigationItemReference newOwner
    ) {
        propagateMoveToDescendants(parentId, environmentId, newOwner, 0);
    }

    private void propagateMoveToDescendants(
        PortalNavigationItemId parentId,
        String environmentId,
        @Nullable NavigationItemReference newOwner,
        int currentNestingLevel
    ) {
        if (currentNestingLevel > MAX_PROPAGATION_NESTING_LEVEL) {
            throw new IllegalStateException(
                "Maximum portal navigation nesting level of %d exceeded while propagating a move".formatted(MAX_PROPAGATION_NESTING_LEVEL)
            );
        }
        var children = queryService.findByParentIdAndEnvironmentId(environmentId, parentId);
        if (children.isEmpty()) return;
        // Parent was already saved with the correct rootId; look it up to use as the container for children.
        if (!(queryService.findByIdAndEnvironmentId(environmentId, parentId) instanceof PortalNavigationItemContainer parentContainer)) {
            return;
        }
        for (PortalNavigationItem child : children) {
            child.updateParent(parentContainer);
            if (newOwner != null && apiOwnedNavigationDomainService.isDocumentation(child)) {
                child.changeOwner(newOwner);
            }
            crudService.update(child);
            propagateMoveToDescendants(child.getId(), environmentId, newOwner, currentNestingLevel + 1);
        }
    }

    private void propagateAttributesToDescendants(
        PortalNavigationItem parent,
        PortalVisibility changedVisibility,
        Boolean changedPublished
    ) {
        propagateAttributesToDescendants(
            parent,
            changedVisibility,
            changedPublished,
            changedPublished != null && apiOwnedNavigationDomainService.isInApiProductContext(parent.getEnvironmentId(), parent),
            new HashSet<>(),
            0
        );
    }

    private void propagateAttributesToDescendants(
        PortalNavigationItem parent,
        PortalVisibility changedVisibility,
        Boolean changedPublished,
        boolean inApiProductContext,
        Set<PortalNavigationItemId> visited,
        int currentNestingLevel
    ) {
        if (currentNestingLevel > MAX_PROPAGATION_NESTING_LEVEL) {
            throw new IllegalStateException(
                "Maximum portal navigation nesting level of %d exceeded while propagating attributes".formatted(
                    MAX_PROPAGATION_NESTING_LEVEL
                )
            );
        }

        if (!visited.add(parent.getId())) {
            return;
        }

        final var children = new ArrayList<>(queryService.findByParentIdAndEnvironmentId(parent.getEnvironmentId(), parent.getId()));
        if (
            changedPublished != null &&
            parent instanceof PortalNavigationApi api &&
            !inApiProductContext &&
            !apiOwnedNavigationDomainService.isShownByAnotherListing(api.getEnvironmentId(), api.getApiId(), api.getId())
        ) {
            children.addAll(
                queryService.findTopLevelItemsByEnvironmentIdAndPortalAreaAndReference(
                    parent.getEnvironmentId(),
                    parent.getArea(),
                    new NavigationItemReference.ApiReference(api.getApiId())
                )
            );
        }
        for (PortalNavigationItem child : children) {
            if (visited.contains(child.getId())) {
                continue;
            }
            // API-owned roots are projected below the API; only publication crosses that boundary.
            final var childVisibility = parent.getId().equals(child.getParentId()) ? changedVisibility : null;
            final boolean shouldUpdateVisibility = childVisibility != null && !Objects.equals(child.getVisibility(), childVisibility);
            final boolean shouldUpdatePublished = changedPublished != null && !Objects.equals(child.getPublished(), changedPublished);

            if (!shouldUpdateVisibility && changedPublished == null) {
                continue;
            }

            if (shouldUpdateVisibility) {
                child.setVisibility(childVisibility);
            }
            if (shouldUpdatePublished) {
                child.setPublished(changedPublished);
            }
            if (shouldUpdateVisibility || shouldUpdatePublished) {
                crudService.update(child);
            }
            // An unchanged intermediate node can still contain descendants with a different publication status.
            propagateAttributesToDescendants(
                child,
                childVisibility,
                changedPublished,
                inApiProductContext || child instanceof PortalNavigationApiProduct,
                visited,
                currentNestingLevel + 1
            );
        }
    }

    private int sanitizeOrderForReordering(
        PortalNavigationItemId parentId,
        String environmentId,
        PortalArea area,
        Integer order,
        NavigationItemReference reference
    ) {
        final var siblingItems = this.retrieveSiblingItems(parentId, environmentId, area, reference);
        final var maxOrder = Math.max(0, siblingItems.size() - 1);
        if (Objects.isNull(order)) return maxOrder;
        return Math.min(order, maxOrder);
    }

    private int sanitizeOrderForInsertion(
        PortalNavigationItemId parentId,
        String environmentId,
        PortalArea area,
        Integer order,
        NavigationItemReference reference
    ) {
        final var newMaxOrder = this.retrieveSiblingItems(parentId, environmentId, area, reference).size();
        if (Objects.isNull(order)) return newMaxOrder;

        return Math.min(order, newMaxOrder);
    }

    private List<PortalNavigationItem> reorderOriginSiblings(
        Integer originalOrder,
        PortalNavigationItem updatedItem,
        PortalNavigationItemId originalParentId,
        NavigationItemReference originOwner
    ) {
        return this.retrieveSiblingItems(originalParentId, updatedItem.getEnvironmentId(), updatedItem.getArea(), originOwner)
            .stream()
            .filter(sibling -> sibling.getOrder() > originalOrder)
            .peek(sibling -> {
                sibling.setOrder(sibling.getOrder() - 1);
            })
            .toList();
    }

    private List<PortalNavigationItem> reorderDestinationSiblingsOnInsertion(
        PortalNavigationItem updatedItem,
        NavigationItemReference destinationOwner
    ) {
        return this.retrieveSiblingItems(updatedItem.getParentId(), updatedItem.getEnvironmentId(), updatedItem.getArea(), destinationOwner)
            .stream()
            .filter(sibling -> !Objects.equals(sibling.getId(), updatedItem.getId()) && sibling.getOrder() >= updatedItem.getOrder())
            .peek(sibling -> {
                sibling.setOrder(sibling.getOrder() + 1);
            })
            .toList();
    }

    private List<PortalNavigationItem> reorderDestinationSiblings(
        Integer originalOrder,
        PortalNavigationItem updatedItem,
        NavigationItemReference destinationOwner
    ) {
        Predicate<PortalNavigationItem> shouldBeDecremented = sibling ->
            sibling.getOrder() > originalOrder && sibling.getOrder() <= updatedItem.getOrder();

        Predicate<PortalNavigationItem> shouldBeIncremented = sibling ->
            sibling.getOrder() >= updatedItem.getOrder() && sibling.getOrder() < originalOrder;

        return this.retrieveSiblingItems(updatedItem.getParentId(), updatedItem.getEnvironmentId(), updatedItem.getArea(), destinationOwner)
            .stream()
            .filter(
                sibling ->
                    !Objects.equals(sibling.getId(), updatedItem.getId()) &&
                    (shouldBeDecremented.test(sibling) || shouldBeIncremented.test(sibling))
            )
            .peek(sibling -> {
                if (shouldBeDecremented.test(sibling)) {
                    sibling.setOrder(sibling.getOrder() - 1);
                } else if (shouldBeIncremented.test(sibling)) {
                    sibling.setOrder(sibling.getOrder() + 1);
                }
            })
            .toList();
    }
}
