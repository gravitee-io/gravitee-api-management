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
package io.gravitee.rest.api.management.v2.rest.resource;

import static io.gravitee.rest.api.model.MembershipMemberType.USER;
import static io.gravitee.rest.api.model.MembershipReferenceType.API;
import static io.gravitee.rest.api.model.MembershipReferenceType.GROUP;

import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.utils.StringUtils;
import io.gravitee.rest.api.idp.api.authentication.UserDetails;
import io.gravitee.rest.api.management.v2.rest.model.Links;
import io.gravitee.rest.api.management.v2.rest.pagination.PaginationLinks;
import io.gravitee.rest.api.management.v2.rest.resource.param.PaginationParam;
import io.gravitee.rest.api.management.v2.rest.utils.ApiDefinitionFilter;
import io.gravitee.rest.api.model.MembershipEntity;
import io.gravitee.rest.api.model.MembershipReferenceType;
import io.gravitee.rest.api.model.RoleEntity;
import io.gravitee.rest.api.model.api.ApiQuery;
import io.gravitee.rest.api.model.common.PageableImpl;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.model.permissions.RoleScope;
import io.gravitee.rest.api.model.permissions.SystemRole;
import io.gravitee.rest.api.model.v4.api.GenericApiEntity;
import io.gravitee.rest.api.rest.security.CreateOrUpdateAuthorization;
import io.gravitee.rest.api.service.ApiService;
import io.gravitee.rest.api.service.MembershipService;
import io.gravitee.rest.api.service.PermissionService;
import io.gravitee.rest.api.service.RoleService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.ForbiddenAccessException;
import io.gravitee.rest.api.service.exceptions.MissingPermissionException;
import io.gravitee.rest.api.service.exceptions.PaginationInvalidException;
import io.gravitee.rest.api.service.exceptions.PreconditionFailedException;
import io.gravitee.rest.api.service.v4.ApiAuthorizationService;
import io.gravitee.rest.api.service.v4.ApiProductAuthorizationService;
import io.gravitee.rest.api.service.v4.ApiSearchService;
import jakarta.inject.Inject;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.EntityTag;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import jakarta.ws.rs.core.UriBuilder;
import jakarta.ws.rs.core.UriInfo;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.CustomLog;
import org.glassfish.jersey.message.internal.HttpHeaderReader;
import org.glassfish.jersey.message.internal.MatchingEntityTag;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.util.CollectionUtils;

/**
 * @author David BRASSELY (david.brassely at graviteesource.com)
 * @author Nicolas GERAUD (nicolas.geraud at graviteesource.com)
 * @author Azize ELAMRANI (azize.elamrani at graviteesource.com)
 * @author GraviteeSource Team
 */
@CustomLog
public abstract class AbstractResource {

    public static final String ORGANIZATION_ADMIN = RoleScope.ORGANIZATION.name() + ':' + SystemRole.ADMIN.name();

    @Context
    protected SecurityContext securityContext;

    @Context
    protected UriInfo uriInfo;

    @Inject
    protected MembershipService membershipService;

    @Inject
    protected RoleService roleService;

    @Inject
    protected ApiService apiService;

    @Inject
    protected io.gravitee.rest.api.service.v4.ApiService apiServiceV4;

    @Inject
    protected ApiSearchService apiSearchService;

    @Inject
    protected ApiAuthorizationService apiAuthorizationService;

    @Inject
    protected ApiProductAuthorizationService apiProductAuthorizationService;

    @Inject
    protected PermissionService permissionService;

    protected UserDetails getAuthenticatedUserDetails() {
        return (UserDetails) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
    }

    protected String getAuthenticatedUser() {
        return securityContext.getUserPrincipal().getName();
    }

    protected String getAuthenticatedUserOrNull() {
        return isAuthenticated() ? getAuthenticatedUser() : null;
    }

    protected boolean isAuthenticated() {
        return securityContext.getUserPrincipal() != null;
    }

    protected boolean isAdmin() {
        return securityContext.isUserInRole(ORGANIZATION_ADMIN);
    }

    /** Closing in Gravitee only leaves the access in the provider: it takes its own permission on top of the action's. */
    protected boolean canCloseInGraviteeOnly() {
        var executionContext = GraviteeContext.getExecutionContext();
        return hasPermission(
            executionContext,
            RolePermission.ENVIRONMENT_FEDERATED_SUBSCRIPTION,
            executionContext.getEnvironmentId(),
            RolePermissionAction.UPDATE
        );
    }

    protected boolean hasPermission(final ExecutionContext executionContext, RolePermission permission, RolePermissionAction... acls) {
        return hasPermission(executionContext, permission, null, acls);
    }

    protected boolean hasPermission(
        ExecutionContext executionContext,
        RolePermission permission,
        String referenceId,
        RolePermissionAction... acls
    ) {
        return isAuthenticated() && permissionService.hasPermission(executionContext, permission, referenceId, acls);
    }

    protected boolean canUpdateApiDefinition(ExecutionContext executionContext, String apiId) {
        return hasPermission(executionContext, RolePermission.API_DEFINITION, apiId, RolePermissionAction.UPDATE);
    }

    protected boolean canUpdateApiProductPlans(String apiProductId) {
        return hasPermission(
            GraviteeContext.getExecutionContext(),
            RolePermission.API_PRODUCT_PLAN,
            apiProductId,
            RolePermissionAction.UPDATE
        );
    }

    /**
     * @param existingId the id of the object the import targets, or {@code null} when it does not exist yet
     * @see CreateOrUpdateAuthorization#require
     */
    protected void requireCreateOrUpdate(RolePermission createPermission, RolePermission updatePermission, String existingId) {
        CreateOrUpdateAuthorization.require(
            permissionService,
            GraviteeContext.getExecutionContext(),
            createPermission,
            updatePermission,
            existingId
        );
    }

    /**
     * Authorizes a create-or-update import of an object held by another one, such as an API subscription: {@code permission}
     * CREATE on {@code referenceId} when the object is absent, UPDATE when it is present.
     */
    protected void requireCreateOrUpdate(RolePermission permission, String referenceId, boolean exists) {
        var action = exists ? RolePermissionAction.UPDATE : RolePermissionAction.CREATE;
        if (!hasPermission(GraviteeContext.getExecutionContext(), permission, referenceId, action)) {
            throw new ForbiddenAccessException();
        }
    }

    protected boolean canReadAPIConfiguration() {
        if (!isAdmin()) {
            return retrieveApiMembership().findFirst().isPresent();
        }
        return true;
    }

    /** Dashboard definitions only: analytics and filter endpoints answer from the rows the caller reads. */
    protected boolean canReadDashboards() {
        var executionContext = GraviteeContext.getExecutionContext();
        return (
            hasPermission(
                executionContext,
                RolePermission.ENVIRONMENT_DASHBOARD,
                executionContext.getEnvironmentId(),
                RolePermissionAction.READ
            ) ||
            hasPermission(
                executionContext,
                RolePermission.ENVIRONMENT_API,
                executionContext.getEnvironmentId(),
                RolePermissionAction.READ
            ) ||
            canReadAPIConfiguration()
        );
    }

    /**
     * @return The list of API Membership for the authenticated user (direct membership or through groups)
     */
    private Stream<MembershipEntity> retrieveApiMembership() {
        Stream<MembershipEntity> streamUserMembership = membershipService
            .getMembershipsByMemberAndReference(USER, getAuthenticatedUser(), API)
            .stream();

        Stream<MembershipEntity> streamGroupMembership = membershipService
            .getMembershipsByMemberAndReference(USER, getAuthenticatedUser(), GROUP)
            .stream()
            .filter(m -> m.getRoleId() != null && roleService.findById(m.getRoleId()).getScope().equals(RoleScope.API));

        return Stream.concat(streamUserMembership, streamGroupMembership);
    }

    /**
     * Applies, API by API, the response filtering of the single API read: an API whose definition the caller
     * cannot read is returned without its gateway definition details.
     */
    protected void filterSensitiveDataOfApisWithoutDefinitionRead(final Collection<? extends GenericApiEntity> apis) {
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        apis
            .stream()
            .filter(api -> !hasPermission(executionContext, RolePermission.API_DEFINITION, api.getId(), RolePermissionAction.READ))
            .forEach(ApiDefinitionFilter::filterSensitiveData);
    }

    protected boolean canManageApi(final GenericApiEntity api) {
        return isAdmin() || isDirectMember(api.getId()) || isMemberThroughGroup(api.getGroups());
    }

    /**
     * Whether the caller sees an API plan in full; other plan readers get a summary without its security configuration.
     */
    protected boolean canReadFullApiPlan(String apiId) {
        return missingFullApiPlanPermission(apiId).isEmpty();
    }

    /**
     * Refuses a caller who cannot see an API plan in full, naming the first permission it lacks: for what is only safe with the full
     * plans, such as a CRD applied by another actor.
     */
    protected void checkCanReadFullApiPlan(String apiId) {
        missingFullApiPlanPermission(apiId).ifPresent(permission -> {
            throw new MissingPermissionException(permission, RolePermissionAction.READ, apiId);
        });
    }

    /**
     * The first of API_GATEWAY_DEFINITION[READ] and API_PLAN[READ] that the caller lacks on the API, if any.
     */
    private Optional<RolePermission> missingFullApiPlanPermission(String apiId) {
        return Stream.of(RolePermission.API_GATEWAY_DEFINITION, RolePermission.API_PLAN)
            .filter(permission -> !hasPermission(GraviteeContext.getExecutionContext(), permission, apiId, RolePermissionAction.READ))
            .findFirst();
    }

    /**
     * Refuses a caller who cannot manage the API, the rule reading the API itself applies: a member whose role only reads the API,
     * such as the default USER role, is refused even when the role grants the permission the endpoint checks.
     */
    protected void requireCanManageApi(final String apiId) {
        if (isAdmin()) {
            return;
        }
        findManageableApi(apiId, false, false, false);
    }

    /**
     * Loads the API and refuses a caller who cannot manage it (see {@link #requireCanManageApi(String)}).
     */
    protected GenericApiEntity findManageableApi(
        final String apiId,
        final boolean withApiFlow,
        final boolean withPlans,
        final boolean withApiCategories
    ) {
        GenericApiEntity api = apiSearchService.findGenericById(
            GraviteeContext.getExecutionContext(),
            apiId,
            withApiFlow,
            withPlans,
            withApiCategories
        );
        if (!canManageApi(api)) {
            throw new ForbiddenAccessException();
        }
        return api;
    }

    /**
     * Refuses a caller who cannot manage the API Product, the rule {@link #requireCanManageApi(String)} applies to an API: a member
     * whose role only reads the API Product, such as the default USER role, is refused even when the role grants the permission the
     * endpoint checks.
     */
    protected void requireCanManageApiProduct(final String apiProductId) {
        if (isAdmin()) {
            return;
        }
        Map<String, char[]> permissions = membershipService.getUserMemberPermissions(
            GraviteeContext.getExecutionContext(),
            MembershipReferenceType.API_PRODUCT,
            apiProductId,
            getAuthenticatedUser()
        );
        if (!apiProductAuthorizationService.canManage(permissions)) {
            throw new ForbiddenAccessException();
        }
    }

    private boolean isDirectMember(String apiId) {
        return membershipService
            .getMembershipsByMemberAndReference(USER, getAuthenticatedUser(), API)
            .stream()
            .filter(membership -> membership.getReferenceId().equals(apiId))
            .filter(membership -> membership.getRoleId() != null)
            .anyMatch(membership -> {
                RoleEntity role = roleService.findById(membership.getRoleId());
                return apiAuthorizationService.canManageApi(role);
            });
    }

    public Collection<String> listGroupsOfUser() {
        if (!isAuthenticated()) {
            return Set.of();
        }

        return membershipService
            .getMembershipsByMemberAndReference(USER, getAuthenticatedUser(), GROUP)
            .stream()
            .map(MembershipEntity::getReferenceId)
            .collect(Collectors.toSet());
    }

    private boolean isMemberThroughGroup(Set<String> apiGroups) {
        if (CollectionUtils.isEmpty(apiGroups)) {
            return false;
        }

        Set<String> groups = membershipService
            .getMembershipsByMemberAndReference(USER, getAuthenticatedUser(), GROUP)
            .stream()
            .filter(membership -> membership.getRoleId() != null)
            .filter(membership -> {
                RoleEntity role = roleService.findById(membership.getRoleId());
                return apiAuthorizationService.canManageApi(role);
            })
            .map(MembershipEntity::getReferenceId)
            .collect(Collectors.toSet());

        groups.retainAll(apiGroups);

        return !groups.isEmpty();
    }

    protected void canReadApi(final ExecutionContext executionContext, final String apiId) {
        if (!isAdmin()) {
            // get memberships of the current user
            List<MembershipEntity> memberships = retrieveApiMembership().collect(Collectors.toList());

            // if the current user is member of the API, continue
            Optional<MembershipEntity> directMembershipEntity = memberships
                .stream()
                .filter(m -> API.equals(m.getReferenceType()))
                .findAny();

            if (directMembershipEntity.isPresent()) {
                return;
            }

            // fetch group memberships
            Set<String> groups = memberships
                .stream()
                .filter(m -> GROUP.equals(m.getReferenceType()))
                .map(MembershipEntity::getReferenceId)
                .collect(Collectors.toSet());

            final ApiQuery apiQuery = new ApiQuery();
            apiQuery.setGroups(new ArrayList<>(groups));
            apiQuery.setIds(Collections.singletonList(apiId));
            final Collection<String> ids = apiService.searchIds(executionContext, apiQuery, new PageableImpl(1, 1), null).getContent();
            final boolean canReadAPI = ids != null && ids.contains(apiId);
            if (!canReadAPI) {
                throw new ForbiddenAccessException();
            }
        }
    }

    protected UriBuilder getRequestUriBuilder() {
        return this.uriInfo.getRequestUriBuilder();
    }

    protected URI getLocationHeader(String... paths) {
        final UriBuilder requestUriBuilder = this.getRequestUriBuilder();
        for (String path : paths) {
            requestUriBuilder.path(path);
        }
        return requestUriBuilder.build();
    }

    /**
     * The location of an item created by an action served next to its collection, at {@code …/collection/_action}:
     * the item is named under the collection, where it is served, while {@link #getLocationHeader} would name it under
     * the action.
     */
    protected URI getCollectionLocationHeader(String... paths) {
        var requestUri = this.uriInfo.getRequestUri();
        var actionPath = requestUri.getPath().replaceFirst("/+$", "");
        var collectionPath = actionPath.substring(0, actionPath.lastIndexOf('/'));
        var locationBuilder = UriBuilder.fromUri(requestUri).replacePath(collectionPath).replaceQuery(null);
        for (String path : paths) {
            locationBuilder.path(path);
        }
        return locationBuilder.build();
    }

    protected Response.ResponseBuilder applyCacheHeaders(Response.ResponseBuilder builder, Date updatedAt) {
        if (updatedAt != null) {
            builder.tag(Long.toString(updatedAt.getTime())).lastModified(updatedAt);
        } else {
            log.warn("Record has no updatedAt date set, Last-Modified header won't be added to the response.");
        }

        return builder;
    }

    protected void evaluateIfMatch(final HttpHeaders headers, final String etagValue) {
        evaluateIfMatch(headers, etagValue, false);
    }

    protected void evaluateIfMatchStrictly(final HttpHeaders headers, final String etagValue) {
        evaluateIfMatch(headers, etagValue, true);
    }

    private void evaluateIfMatch(final HttpHeaders headers, final String etagValue, final boolean strict) {
        String ifMatch = headers.getHeaderString(HttpHeaders.IF_MATCH);

        if (StringUtils.isEmpty(ifMatch)) {
            return;
        }
        // If-Match: * matches any tag; resource existence is the caller's responsibility.
        if (strict && "*".equals(ifMatch)) {
            return;
        }

        // Handle case for -gzip appended automatically (and sadly) by Apache.
        // Weak validators (W/"...") are accepted as-is: with epoch-millis ETags every comparison is byte-identical,
        // so the RFC 7232 strong-comparison distinction has no practical effect here.
        var normalizedIfMatch = ifMatch.replace("-gzip", "");

        Set<MatchingEntityTag> matchingTags;
        try {
            matchingTags = HttpHeaderReader.readMatchingEntityTag(normalizedIfMatch);
        } catch (java.text.ParseException e) {
            if (strict) {
                throw new PreconditionFailedException(e);
            }
            log.debug("Ignoring unparseable If-Match header '{}' on non-strict precondition path", ifMatch);
            return;
        }

        if (matchingTags.isEmpty()) {
            if (strict) {
                throw new PreconditionFailedException();
            }
            log.debug("Ignoring If-Match header '{}' resolving to an empty tag set on non-strict precondition path", ifMatch);
            return;
        }

        var ifMatchHeader = matchingTags.iterator().next();
        var eTag = new EntityTag(etagValue, ifMatchHeader.isWeak());

        if (matchingTags != MatchingEntityTag.ANY_MATCH && !matchingTags.contains(eTag)) {
            throw new PreconditionFailedException();
        }
    }

    protected <T> List<T> computePaginationData(Collection<T> list, PaginationParam paginationParam) {
        int numberOfItems = list.size();

        if (paginationParam.getPerPage() == 0 || numberOfItems == 0) {
            return new ArrayList<>();
        }

        int currentPage = paginationParam.getPage();
        int numberOfItemPerPage = paginationParam.getPerPage();

        int startIndex = (currentPage - 1) * numberOfItemPerPage;
        int lastIndex = Math.min(startIndex + numberOfItemPerPage, numberOfItems);

        if (startIndex >= numberOfItems || currentPage < 1) {
            throw new PaginationInvalidException();
        }
        return new ArrayList<>(list).subList(startIndex, lastIndex);
    }

    protected Links computePaginationLinks(long totalElements, PaginationParam paginationParam) {
        return PaginationLinks.computePaginationLinks(
            uriInfo.getRequestUri(),
            uriInfo.getQueryParameters(),
            totalElements,
            paginationParam
        );
    }

    protected AuditInfo getAuditInfo() {
        var executionContext = GraviteeContext.getExecutionContext();
        var user = getAuthenticatedUserDetails();
        if (executionContext.hasEnvironmentId()) {
            return AuditInfo.builder()
                .organizationId(executionContext.getOrganizationId())
                .environmentId(executionContext.getEnvironmentId())
                .actor(
                    AuditActor.builder().userId(user.getUsername()).userSource(user.getSource()).userSourceId(user.getSourceId()).build()
                )
                .build();
        }
        return AuditInfo.builder()
            .organizationId(executionContext.getOrganizationId())
            .actor(AuditActor.builder().userId(user.getUsername()).userSource(user.getSource()).userSourceId(user.getSourceId()).build())
            .build();
    }
}
