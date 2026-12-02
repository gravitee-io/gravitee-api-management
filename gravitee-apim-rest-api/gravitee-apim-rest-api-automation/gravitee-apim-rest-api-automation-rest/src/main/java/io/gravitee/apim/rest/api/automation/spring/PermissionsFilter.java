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
package io.gravitee.apim.rest.api.automation.spring;

import io.gravitee.apim.core.application.crud_service.ApplicationCrudService;
import io.gravitee.apim.core.utils.CollectionUtils;
import io.gravitee.apim.rest.api.automation.exception.HRIDNotFoundException;
import io.gravitee.apim.rest.api.automation.helpers.HRIDHelper;
import io.gravitee.apim.rest.api.automation.resource.ApiResource;
import io.gravitee.rest.api.rest.annotation.Permission;
import io.gravitee.rest.api.rest.annotation.Permissions;
import io.gravitee.rest.api.service.PermissionService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.common.IdBuilder;
import io.gravitee.rest.api.service.exceptions.ApiNotFoundException;
import io.gravitee.rest.api.service.exceptions.ApplicationNotFoundException;
import io.gravitee.rest.api.service.exceptions.ForbiddenAccessException;
import io.gravitee.rest.api.service.exceptions.UnauthorizedAccessException;
import io.gravitee.rest.api.service.v4.ApiSearchService;
import jakarta.annotation.Priority;
import jakarta.inject.Inject;
import jakarta.ws.rs.HttpMethod;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.container.ResourceInfo;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.SecurityContext;
import jakarta.ws.rs.ext.Provider;
import java.security.Principal;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import lombok.CustomLog;

/**
 * @author Kamiel Ahmadpour (kamiel.ahmadpour at graviteesource.com)
 * @author GraviteeSource Team
 */
@Provider
@Priority(200)
@CustomLog
public class PermissionsFilter implements ContainerRequestFilter {

    private static final String HRID_PARAM = "hrid";
    private static final String API_HRID = "apiHrid";
    private static final String LEGACY_PARAM = "legacy";

    @Context
    protected ResourceInfo resourceInfo;

    @Inject
    private SecurityContext securityContext;

    @Inject
    private PermissionService permissionService;

    @Inject
    private ApiSearchService apiSearchService;

    @Inject
    private ApplicationCrudService applicationCrudService;

    @Override
    public void filter(ContainerRequestContext requestContext) {
        findRequiredPermissions().ifPresent(requiredPermissions -> {
            mustBeAuthenticated();
            filter(requiredPermissions, requestContext, GraviteeContext.getExecutionContext());
        });
    }

    protected void filter(Permissions permissions, ContainerRequestContext requestContext, ExecutionContext executionContext) {
        List<Reference> references = Stream.of(permissions.value())
            .map(permission -> reference(permission, requestContext, executionContext))
            .toList();
        references.forEach(reference -> mustBeInEnvironment(reference, executionContext));
        references
            .stream()
            .filter(reference -> hasPermission(executionContext, reference.permission(), reference.id()))
            .findAny()
            .orElseThrow(ForbiddenAccessException::new);
    }

    /**
     * @param id the id the permission is checked on
     * @param hrid the path segment the caller sent, named in a not found answer
     */
    private record Reference(Permission permission, String id, String hrid) {}

    private Reference reference(Permission permission, ContainerRequestContext requestContext, ExecutionContext executionContext) {
        return switch (permission.value().getScope()) {
            case ENVIRONMENT -> new Reference(permission, executionContext.getEnvironmentId(), null);
            case API -> new Reference(permission, getApiHrid(requestContext), getApiPathSegment(requestContext));
            case APPLICATION -> new Reference(
                permission,
                getPathParameter(requestContext, HRID_PARAM),
                getFirstPathParameter(requestContext, HRID_PARAM)
            );
            default -> new Reference(permission, null, null);
        };
    }

    // The permission check does not scope an API or application to the caller's environment. Outside it, answer as
    // the resources do for an HRID that names nothing.
    private void mustBeInEnvironment(Reference reference, ExecutionContext executionContext) {
        if (reference.id() == null) {
            return;
        }
        try {
            switch (reference.permission().value().getScope()) {
                case API -> apiSearchService.findRepositoryApiById(executionContext, reference.id());
                case APPLICATION -> applicationCrudService.findById(reference.id(), executionContext.getEnvironmentId());
                default -> {}
            }
        } catch (ApiNotFoundException | ApplicationNotFoundException e) {
            throw new HRIDNotFoundException(reference.hrid());
        }
    }

    private boolean hasPermission(final ExecutionContext executionContext, Permission permission, String referenceId) {
        if (referenceId == null) {
            return false;
        }

        return permissionService.hasPermission(executionContext, permission.value(), referenceId, permission.acls());
    }

    private String getPathParameter(ContainerRequestContext requestContext, String key) {
        return getPathParameter(requestContext, key, isLegacy(requestContext));
    }

    private String getPathParameter(ContainerRequestContext requestContext, String key, boolean isLegacy) {
        ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        List<String> pathParams = requestContext.getUriInfo().getPathParameters().get(key);
        if (CollectionUtils.isEmpty(pathParams)) {
            return null;
        }

        return isLegacy ? pathParams.getFirst() : IdBuilder.builder(executionContext, pathParams.getFirst()).buildId();
    }

    private String getApiHrid(ContainerRequestContext requestContext) {
        boolean legacy = isLegacy(requestContext) || isSetHridHeaderSentToApiGet(requestContext);
        String apiHrid = getPathParameter(requestContext, API_HRID, legacy);
        return apiHrid != null ? apiHrid : getPathParameter(requestContext, HRID_PARAM, legacy);
    }

    // Read from the same path parameter as getApiHrid
    private static String getApiPathSegment(ContainerRequestContext requestContext) {
        String apiHrid = getFirstPathParameter(requestContext, API_HRID);
        return apiHrid != null ? apiHrid : getFirstPathParameter(requestContext, HRID_PARAM);
    }

    private static String getFirstPathParameter(ContainerRequestContext requestContext, String key) {
        List<String> pathParams = requestContext.getUriInfo().getPathParameters().get(key);
        return CollectionUtils.isEmpty(pathParams) ? null : pathParams.getFirst();
    }

    // ApiResource GET reads the API id as is when the header is set: the filter must authorize that same API.
    // HEAD is served by the GET resource method. Read the first value like its @HeaderParam does.
    private boolean isSetHridHeaderSentToApiGet(ContainerRequestContext requestContext) {
        return (
            ApiResource.class.isAssignableFrom(resourceInfo.getResourceClass()) &&
            Set.of(HttpMethod.GET, HttpMethod.HEAD).contains(requestContext.getMethod()) &&
            Boolean.parseBoolean(requestContext.getHeaders().getFirst(HRIDHelper.HEADER_X_GRAVITEE_SET_HRID))
        );
    }

    private static boolean isLegacy(ContainerRequestContext requestContext) {
        List<String> queryParams = requestContext.getUriInfo().getQueryParameters().get(LEGACY_PARAM);
        return !CollectionUtils.isEmpty(queryParams) && Boolean.parseBoolean(queryParams.getFirst());
    }

    private Optional<Permissions> findRequiredPermissions() {
        return Optional.ofNullable(resourceInfo.getResourceMethod().getDeclaredAnnotation(Permissions.class)).or(() ->
            Optional.ofNullable(resourceInfo.getResourceClass().getDeclaredAnnotation(Permissions.class))
        );
    }

    private void mustBeAuthenticated() {
        Principal principal = securityContext.getUserPrincipal();
        if (principal == null) {
            throw new UnauthorizedAccessException();
        }
    }
}
