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

import io.gravitee.apim.core.api.crud_service.ApiCrudService;
import io.gravitee.apim.core.application.crud_service.ApplicationCrudService;
import io.gravitee.apim.core.utils.CollectionUtils;
import io.gravitee.apim.rest.api.automation.exception.HRIDNotFoundException;
import io.gravitee.apim.rest.api.automation.helpers.ApiIdResolver;
import io.gravitee.apim.rest.api.automation.helpers.HRIDHelper;
import io.gravitee.apim.rest.api.automation.resource.ApiDocumentationResource;
import io.gravitee.apim.rest.api.automation.resource.ApiDocumentationsResource;
import io.gravitee.apim.rest.api.automation.resource.ApiLinkResource;
import io.gravitee.apim.rest.api.automation.resource.ApiLinksResource;
import io.gravitee.apim.rest.api.automation.resource.ApiResource;
import io.gravitee.apim.rest.api.automation.resource.ApiSubscriptionResource;
import io.gravitee.apim.rest.api.automation.resource.ApiSubscriptionsResource;
import io.gravitee.rest.api.rest.annotation.Permission;
import io.gravitee.rest.api.rest.annotation.Permissions;
import io.gravitee.rest.api.service.PermissionService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.common.HRIDToUUID;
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

    static final String HRID_PATH_PARAM = "hrid";
    static final String API_HRID_PATH_PARAM = "apiHrid";
    static final String HRID_CONTAINS_UUID_QUERY_PARAM = "hridContainsUUID";
    static final String HRID_CONTAINS_API_QUERY_UUID_PARAM = "hridContainsApiUUID";
    private static final List<Class<?>> API_UUID_FLAG_RESOURCES = List.of(
        ApiSubscriptionsResource.class,
        ApiSubscriptionResource.class,
        ApiDocumentationsResource.class,
        ApiDocumentationResource.class,
        ApiLinksResource.class,
        ApiLinkResource.class
    );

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

    @Inject
    private ApiCrudService apiCrudService;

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
        List<Reference> missing = references
            .stream()
            .filter(reference -> isMissing(reference, executionContext))
            .toList();
        references
            .stream()
            .filter(reference -> hasPermission(executionContext, reference.permission(), reference.id()))
            .findAny()
            .orElseThrow(() -> missing.isEmpty() ? new ForbiddenAccessException() : new HRIDNotFoundException(missing.getFirst().hrid()));
    }

    /**
     * @param id the id the permission is checked on
     * @param hrid the path segment the caller sent, named in a not found answer
     * @param rawId whether the caller sent the id itself instead of an HRID the id is derived from
     */
    private record Reference(Permission permission, String id, String hrid, boolean rawId) {}

    private Reference reference(Permission permission, ContainerRequestContext requestContext, ExecutionContext executionContext) {
        return switch (permission.value().getScope()) {
            case ENVIRONMENT -> new Reference(permission, executionContext.getEnvironmentId(), null, false);
            case API -> new Reference(
                permission,
                authorizeApiId(requestContext, executionContext),
                getFirstPathParameter(requestContext, API_HRID_PATH_PARAM),
                apiHridContainsUUID(requestContext)
            );
            case APPLICATION -> new Reference(
                permission,
                getApplicationPathParameter(requestContext, HRID_PATH_PARAM),
                getFirstPathParameter(requestContext, HRID_PATH_PARAM),
                hridContainsUUID(requestContext, HRID_CONTAINS_UUID_QUERY_PARAM)
            );
            default -> new Reference(permission, null, null, false);
        };
    }

    /**
     * The permission check does not scope an API or application to the caller's environment. Outside it, answer as the
     * resources do for an HRID that names nothing, whatever the permission.
     * <p>
     * An id derived from an HRID of the caller's environment that names nothing yet goes on to the permission check, and
     * is not found only if that check fails: GKO validates the pages of an API with a dry run before it creates the API.
     * A raw id that names nothing is not found whatever the permission: the caller chose it, and a different answer would
     * tell them whether it names an object of another environment.
     *
     * @return whether the reference names nothing
     */
    private boolean isMissing(Reference reference, ExecutionContext executionContext) {
        if (reference.id() == null || isInEnvironment(reference, executionContext)) {
            return false;
        }
        if (reference.rawId() || existsOutsideTheEnvironment(reference)) {
            throw new HRIDNotFoundException(reference.hrid());
        }
        return true;
    }

    private boolean isInEnvironment(Reference reference, ExecutionContext executionContext) {
        try {
            switch (reference.permission().value().getScope()) {
                case API -> apiSearchService.findRepositoryApiById(executionContext, reference.id());
                case APPLICATION -> applicationCrudService.findById(reference.id(), executionContext.getEnvironmentId());
                default -> {}
            }
            return true;
        } catch (ApiNotFoundException | ApplicationNotFoundException e) {
            return false;
        }
    }

    private boolean existsOutsideTheEnvironment(Reference reference) {
        return switch (reference.permission().value().getScope()) {
            case API -> apiCrudService.existsById(reference.id());
            case APPLICATION -> {
                try {
                    applicationCrudService.findById(reference.id(), null);
                    yield true;
                } catch (ApplicationNotFoundException e) {
                    yield false;
                }
            }
            default -> false;
        };
    }

    // The membership lookup behind the permission check throws for an API or application that names nothing
    private boolean hasPermission(final ExecutionContext executionContext, Permission permission, String referenceId) {
        if (referenceId == null) {
            return false;
        }

        try {
            return permissionService.hasPermission(executionContext, permission.value(), referenceId, permission.acls());
        } catch (ApiNotFoundException | ApplicationNotFoundException e) {
            return false;
        }
    }

    private String authorizeApiId(ContainerRequestContext requestContext, ExecutionContext executionContext) {
        String apiId = getApiId(requestContext, executionContext);
        requestContext.setProperty(ApiIdResolver.AUTHORIZED_API_ID_PROPERTY, apiId);
        return apiId;
    }

    private String getApiId(ContainerRequestContext requestContext, ExecutionContext executionContext) {
        List<String> pathParams = requestContext.getUriInfo().getPathParameters().get(API_HRID_PATH_PARAM);
        if (CollectionUtils.isEmpty(pathParams)) {
            return null;
        }

        return ApiIdResolver.resolve(executionContext, pathParams.getFirst(), apiHridContainsUUID(requestContext));
    }

    /**
     * A resource that resolves the API id itself, instead of reading {@link ApiIdResolver#authorizedApiId}, must read the
     * same flag: otherwise the filter authorizes one API while the resource acts on another. Resources that read no flag
     * always resolve the API from its HRID.
     */
    private boolean apiHridContainsUUID(ContainerRequestContext requestContext) {
        Class<?> resourceClass = resourceInfo.getResourceClass();
        if (ApiResource.class.isAssignableFrom(resourceClass)) {
            return hridContainsUUID(requestContext, HRID_CONTAINS_UUID_QUERY_PARAM) || isSetHridHeaderSentOnGet(requestContext);
        }
        if (API_UUID_FLAG_RESOURCES.stream().anyMatch(resource -> resource.isAssignableFrom(resourceClass))) {
            return hridContainsUUID(requestContext, HRID_CONTAINS_API_QUERY_UUID_PARAM);
        }
        return false;
    }

    // HEAD is served by the GET resource method, which reads the header too.
    // Read the first value like its @HeaderParam does: getHeaderString joins a repeated header with ','.
    private static boolean isSetHridHeaderSentOnGet(ContainerRequestContext requestContext) {
        return (
            Set.of(HttpMethod.GET, HttpMethod.HEAD).contains(requestContext.getMethod()) &&
            Boolean.parseBoolean(requestContext.getHeaders().getFirst(HRIDHelper.HEADER_X_GRAVITEE_SET_HRID))
        );
    }

    private String getApplicationPathParameter(ContainerRequestContext requestContext, String key) {
        boolean hridContainsUUID = hridContainsUUID(requestContext, HRID_CONTAINS_UUID_QUERY_PARAM);
        ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        List<String> pathParams = requestContext.getUriInfo().getPathParameters().get(key);
        if (CollectionUtils.isEmpty(pathParams)) {
            return null;
        }

        return hridContainsUUID
            ? pathParams.getFirst()
            : HRIDToUUID.application().context(executionContext).hrid(pathParams.getFirst()).id();
    }

    private static String getFirstPathParameter(ContainerRequestContext requestContext, String key) {
        List<String> pathParams = requestContext.getUriInfo().getPathParameters().get(key);
        return CollectionUtils.isEmpty(pathParams) ? null : pathParams.getFirst();
    }

    private static boolean hridContainsUUID(ContainerRequestContext requestContext, String param) {
        List<String> queryParams = requestContext.getUriInfo().getQueryParameters().get(param);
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
