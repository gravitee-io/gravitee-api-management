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
package io.gravitee.rest.api.management.rest.resource;

import static io.gravitee.rest.api.model.MembershipMemberType.USER;
import static io.gravitee.rest.api.model.MembershipReferenceType.API;
import static io.gravitee.rest.api.model.MembershipReferenceType.GROUP;

import io.gravitee.apim.core.api.model.property.EncryptedPropertyMask;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.definition.model.Proxy;
import io.gravitee.definition.model.VirtualHost;
import io.gravitee.node.api.license.License;
import io.gravitee.node.api.license.LicenseManager;
import io.gravitee.rest.api.idp.api.authentication.UserDetails;
import io.gravitee.rest.api.model.MembershipEntity;
import io.gravitee.rest.api.model.RoleEntity;
import io.gravitee.rest.api.model.api.ApiEntity;
import io.gravitee.rest.api.model.api.ApiQuery;
import io.gravitee.rest.api.model.common.PageableImpl;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.model.permissions.RoleScope;
import io.gravitee.rest.api.model.permissions.SystemRole;
import io.gravitee.rest.api.model.v4.api.GenericApiEntity;
import io.gravitee.rest.api.service.ApiService;
import io.gravitee.rest.api.service.MembershipService;
import io.gravitee.rest.api.service.PermissionService;
import io.gravitee.rest.api.service.RoleService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.ForbiddenAccessException;
import io.gravitee.rest.api.service.exceptions.ManagementV1UnsupportedApiDefinitionVersionException;
import io.gravitee.rest.api.service.exceptions.MissingPermissionException;
import io.gravitee.rest.api.service.v4.ApiAuthorizationService;
import io.gravitee.rest.api.service.v4.ApiSearchService;
import jakarta.inject.Inject;
import jakarta.ws.rs.core.*;
import java.net.URI;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;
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
    protected PermissionService permissionService;

    @Inject
    protected LicenseManager licenseManager;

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
        return isUserInRole(ORGANIZATION_ADMIN);
    }

    private boolean isUserInRole(String role) {
        return securityContext.isUserInRole(role);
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

    /**
     * Whether the caller can read the gateway details of the API's plans (flows, security configuration, selection rule, tags and
     * excluded groups). It takes both the plan read and the gateway definition read permissions; other callers get the plan summary.
     */
    protected boolean canReadFullPlan(ExecutionContext executionContext, String apiId) {
        return missingFullPlanPermission(executionContext, apiId).isEmpty();
    }

    /**
     * Refuses a caller who cannot read the plan gateway details, naming the first permission it lacks: for what is only safe with the
     * full plans, such as a CRD applied by another actor.
     */
    protected void checkCanReadFullPlan(ExecutionContext executionContext, String apiId) {
        missingFullPlanPermission(executionContext, apiId).ifPresent(permission -> {
            throw new MissingPermissionException(permission, RolePermissionAction.READ, apiId);
        });
    }

    /**
     * The first of API_GATEWAY_DEFINITION[READ] and API_PLAN[READ] that the caller lacks on the API, if any.
     */
    private Optional<RolePermission> missingFullPlanPermission(ExecutionContext executionContext, String apiId) {
        return Stream.of(RolePermission.API_GATEWAY_DEFINITION, RolePermission.API_PLAN)
            .filter(permission -> !hasPermission(executionContext, permission, apiId, RolePermissionAction.READ))
            .findFirst();
    }

    /**
     * Removes from an API returned in a response what the caller cannot read: without the definition read permission, the proxy
     * details, flows, properties, services, resources, path mappings and response templates; without the plan gateway read
     * permissions, the plans, which the plan endpoints return as summaries.
     */
    protected void filterApiForResponse(final ExecutionContext executionContext, final ApiEntity apiEntity) {
        final String apiId = apiEntity.getId();
        if (!canReadFullPlan(executionContext, apiId)) {
            apiEntity.setPlans(Collections.emptySet());
        }
        if (hasPermission(executionContext, RolePermission.API_DEFINITION, apiId, RolePermissionAction.READ)) {
            if (!canUpdateApiDefinition(executionContext, apiId)) {
                apiEntity.setProperties(EncryptedPropertyMask.mask(apiEntity.getProperties()));
            }
        } else {
            filterSensitiveData(apiEntity);
        }
    }

    /**
     * Answers with the API as the caller may read it (see {@link #filterApiForResponse}), tagged with its last update.
     */
    protected Response readableApiResponse(final ExecutionContext executionContext, final ApiEntity apiEntity) {
        filterApiForResponse(executionContext, apiEntity);
        return Response.ok(apiEntity).tag(Long.toString(apiEntity.getUpdatedAt().getTime())).lastModified(apiEntity.getUpdatedAt()).build();
    }

    private static void filterSensitiveData(ApiEntity entity) {
        final Proxy filteredProxy = new Proxy();
        final VirtualHost virtualHost = entity.getProxy().getVirtualHosts().get(0);
        virtualHost.setHost(null);
        filteredProxy.setVirtualHosts(Collections.singletonList(virtualHost));

        entity.setProxy(filteredProxy);
        entity.setProperties(null);
        entity.setServices(null);
        entity.setResources(null);
        entity.setPathMappings(null);
        entity.setResponseTemplates(null);
        entity.setFlows(null);
    }

    protected boolean canReadAPIConfiguration() {
        if (!isAdmin()) {
            return retrieveApiMembership().findFirst().isPresent();
        }
        return true;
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

    protected boolean canManageApi(final GenericApiEntity api) {
        return isAdmin() || isDirectMember(api.getId()) || isMemberThroughGroup(api.getGroups());
    }

    /**
     * Refuses a caller who cannot manage the API, the rule reading the API itself applies: a member whose role only reads the API,
     * such as the default USER role, is refused even when the role grants the permission the endpoint checks.
     */
    protected void requireCanManageApi(final String apiId) {
        if (isAdmin()) {
            return;
        }
        GenericApiEntity api = apiSearchService.findGenericById(GraviteeContext.getExecutionContext(), apiId, false, false, false);
        if (!canManageApi(api)) {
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

    protected boolean isFeatureEnabled(String featureName) {
        final License license = licenseManager.getPlatformLicense();
        return license.isFeatureEnabled(featureName);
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
        final UriBuilder requestUriBuilder = this.uriInfo.getRequestUriBuilder();
        for (String path : paths) {
            requestUriBuilder.path(path);
        }
        return requestUriBuilder.build();
    }

    protected Response.ResponseBuilder evaluateIfMatch(final HttpHeaders headers, final String etagValue) {
        String ifMatch = headers.getHeaderString(HttpHeaders.IF_MATCH);
        if (ifMatch == null || ifMatch.isEmpty()) {
            return null;
        }

        // Handle case for -gzip appended automatically (and sadly) by Apache
        ifMatch = ifMatch.replaceAll("-gzip", "");

        try {
            Set<MatchingEntityTag> matchingTags = HttpHeaderReader.readMatchingEntityTag(ifMatch);
            MatchingEntityTag ifMatchHeader = matchingTags.iterator().next();
            EntityTag eTag = new EntityTag(etagValue, ifMatchHeader.isWeak());

            return matchingTags != MatchingEntityTag.ANY_MATCH && !matchingTags.contains(eTag)
                ? Response.status(Response.Status.PRECONDITION_FAILED)
                : null;
        } catch (java.text.ParseException e) {
            return null;
        }
    }

    protected AuditInfo getAuditInfo() {
        var executionContext = GraviteeContext.getExecutionContext();
        var user = getAuthenticatedUserDetails();
        return AuditInfo.builder()
            .organizationId(executionContext.getOrganizationId())
            .environmentId(executionContext.getEnvironmentId())
            .actor(AuditActor.builder().userId(user.getUsername()).userSource(user.getSource()).userSourceId(user.getSourceId()).build())
            .build();
    }

    protected void assertLegacyApiSupported(ExecutionContext executionContext, String apiId) {
        assertLegacyApiSupported(apiSearchService.findGenericById(executionContext, apiId, false, false, false));
    }

    protected void assertLegacyApiSupported(GenericApiEntity api) {
        if (!usesLegacyApiDefinition(api.getDefinitionVersion())) {
            throw new ManagementV1UnsupportedApiDefinitionVersionException(api.getDefinitionVersion().getLabel());
        }
    }

    private static boolean usesLegacyApiDefinition(DefinitionVersion definitionVersion) {
        return definitionVersion == null || definitionVersion == DefinitionVersion.V2;
    }
}
