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

import static io.gravitee.rest.api.model.permissions.RolePermission.API_DEFINITION;
import static io.gravitee.rest.api.model.permissions.RolePermission.API_SUBSCRIPTION;
import static io.gravitee.rest.api.model.permissions.RolePermission.APPLICATION_DEFINITION;
import static io.gravitee.rest.api.model.permissions.RolePermission.APPLICATION_SUBSCRIPTION;
import static io.gravitee.rest.api.model.permissions.RolePermission.ENVIRONMENT_API;
import static io.gravitee.rest.api.model.permissions.RolePermission.ENVIRONMENT_SHARED_POLICY_GROUP;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.CREATE;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.READ;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.UPDATE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.apim.core.application.crud_service.ApplicationCrudService;
import io.gravitee.apim.rest.api.automation.exception.HRIDNotFoundException;
import io.gravitee.apim.rest.api.automation.helpers.HRIDHelper;
import io.gravitee.apim.rest.api.automation.resource.ApiResource;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.rest.annotation.Permission;
import io.gravitee.rest.api.rest.annotation.Permissions;
import io.gravitee.rest.api.service.PermissionService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.common.IdBuilder;
import io.gravitee.rest.api.service.exceptions.ApiNotFoundException;
import io.gravitee.rest.api.service.exceptions.ApplicationNotFoundException;
import io.gravitee.rest.api.service.exceptions.ForbiddenAccessException;
import io.gravitee.rest.api.service.v4.ApiSearchService;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ResourceInfo;
import jakarta.ws.rs.core.MultivaluedHashMap;
import jakarta.ws.rs.core.UriInfo;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

/**
 * @author Kamiel Ahmadpour (kamiel.ahmadpour at graviteesource.com)
 * @author GraviteeSource Team
 */
public class PermissionsFilterTest {

    @InjectMocks
    protected PermissionsFilter permissionFilter;

    @Mock
    protected PermissionService permissionService;

    @Mock
    protected ApiSearchService apiSearchService;

    @Mock
    protected ApplicationCrudService applicationCrudService;

    @Mock
    protected Permissions permissions;

    @Mock
    protected ContainerRequestContext containerRequestContext;

    @Mock
    protected ResourceInfo resourceInfo;

    private static final String HRID = "test-hrid";
    private static final String HRID_PARAM = "hrid";
    private static final String API_HRID_PARAM = "apiHrid";
    private static final String API_HRID = "api-hrid";
    private static final String LEGACY_PARAM = "legacy";
    private static final String ORGANIZATION_ID = "ORG_ID";
    private static final String ENVIRONMENT_ID = "DEFAULT";

    @BeforeEach
    public void setUp() {
        MockitoAnnotations.openMocks(this);
        doReturn(Object.class).when(resourceInfo).getResourceClass();
        when(containerRequestContext.getHeaders()).thenReturn(new MultivaluedHashMap<>());
        GraviteeContext.setCurrentOrganization(ORGANIZATION_ID);
        GraviteeContext.setCurrentEnvironment(ENVIRONMENT_ID);
    }

    @AfterEach
    public void tearDown() {
        GraviteeContext.cleanContext();
    }

    @Nested
    class Api {

        @BeforeEach
        void initApiMock() {
            Permission perm = mock(Permission.class);
            when(perm.value()).thenReturn(API_DEFINITION);
            when(perm.acls()).thenReturn(new RolePermissionAction[] { READ });
            when(permissions.value()).thenReturn(new Permission[] { perm });
            UriInfo uriInfo = mock(UriInfo.class);
            MultivaluedHashMap<String, String> map = new MultivaluedHashMap<>();
            map.put(HRID_PARAM, Collections.singletonList(HRID));
            when(uriInfo.getPathParameters()).thenReturn(map);
            MultivaluedHashMap<String, String> queryParams = new MultivaluedHashMap<>();
            queryParams.put(LEGACY_PARAM, Collections.singletonList("true"));
            when(uriInfo.getQueryParameters()).thenReturn(queryParams);
            when(containerRequestContext.getUriInfo()).thenReturn(uriInfo);
            when(containerRequestContext.getMethod()).thenReturn("GET");
            doReturn(ApiResource.class).when(resourceInfo).getResourceClass();
        }

        @Test
        void shouldThrowForbiddenExceptionWhenNoApiPermissions() {
            when(permissionService.hasPermission(any(), eq(API_DEFINITION), eq(HRID))).thenReturn(false);

            assertThrows(
                ForbiddenAccessException.class,
                () -> permissionFilter.filter(permissions, containerRequestContext, GraviteeContext.getExecutionContext()),
                "You do not have sufficient rights to access this resource"
            );
        }

        @Test
        void shouldBeAuthorizedWhenApiPermissionsWithLegacyHrid() {
            when(permissionService.hasPermission(any(), eq(API_DEFINITION), eq(HRID), eq(READ))).thenReturn(true);
            permissionFilter.filter(permissions, containerRequestContext, GraviteeContext.getExecutionContext());
            verify(permissionService, times(1)).hasPermission(any(), eq(API_DEFINITION), eq(HRID), eq(READ));
        }

        @Test
        void shouldBeAuthorizedWhenApiPermissions() {
            when(containerRequestContext.getUriInfo().getQueryParameters()).thenReturn(new MultivaluedHashMap<>());
            when(
                permissionService.hasPermission(
                    any(),
                    eq(API_DEFINITION),
                    eq(IdBuilder.builder(GraviteeContext.getExecutionContext(), HRID).buildId()),
                    eq(READ)
                )
            ).thenReturn(true);
            permissionFilter.filter(permissions, containerRequestContext, GraviteeContext.getExecutionContext());
            verify(permissionService, times(1)).hasPermission(
                any(),
                eq(API_DEFINITION),
                eq(IdBuilder.builder(GraviteeContext.getExecutionContext(), HRID).buildId()),
                eq(READ)
            );
        }

        @Test
        void should_authorize_the_api_id_as_sent_when_the_set_hrid_header_is_sent_on_get() {
            when(containerRequestContext.getUriInfo().getQueryParameters()).thenReturn(new MultivaluedHashMap<>());
            var headers = new MultivaluedHashMap<String, String>();
            headers.add(HRIDHelper.HEADER_X_GRAVITEE_SET_HRID, "true");
            when(containerRequestContext.getHeaders()).thenReturn(headers);
            when(permissionService.hasPermission(any(), eq(API_DEFINITION), eq(HRID), eq(READ))).thenReturn(true);

            permissionFilter.filter(permissions, containerRequestContext, GraviteeContext.getExecutionContext());

            verify(permissionService).hasPermission(any(), eq(API_DEFINITION), eq(HRID), eq(READ));
        }

        @Test
        void should_throw_not_found_when_permission_is_denied_on_an_api_outside_the_environment() {
            when(permissionService.hasPermission(any(), eq(API_DEFINITION), any(), eq(READ))).thenReturn(false);
            ExecutionContext executionContext = GraviteeContext.getExecutionContext();
            givenApiOutsideTheEnvironment(executionContext, HRID);

            expectHridNotFound(HRID, () -> permissionFilter.filter(permissions, containerRequestContext, executionContext));
        }

        @Test
        void should_throw_not_found_when_permission_is_denied_on_an_api_outside_the_environment_with_set_hrid_header() {
            when(containerRequestContext.getUriInfo().getQueryParameters()).thenReturn(new MultivaluedHashMap<>());
            var headers = new MultivaluedHashMap<String, String>();
            headers.add(HRIDHelper.HEADER_X_GRAVITEE_SET_HRID, "true");
            when(containerRequestContext.getHeaders()).thenReturn(headers);
            when(permissionService.hasPermission(any(), eq(API_DEFINITION), any(), eq(READ))).thenReturn(false);
            ExecutionContext executionContext = GraviteeContext.getExecutionContext();
            givenApiOutsideTheEnvironment(executionContext, HRID);

            expectHridNotFound(HRID, () -> permissionFilter.filter(permissions, containerRequestContext, executionContext));
        }

        @Test
        void should_throw_not_found_when_permission_is_granted_on_an_api_outside_the_environment() {
            when(permissionService.hasPermission(any(), eq(API_DEFINITION), any(), eq(READ))).thenReturn(true);
            ExecutionContext executionContext = GraviteeContext.getExecutionContext();
            givenApiOutsideTheEnvironment(executionContext, HRID);

            expectHridNotFound(HRID, () -> permissionFilter.filter(permissions, containerRequestContext, executionContext));
        }

        @Test
        void should_look_up_the_hrid_derived_id_in_the_environment_without_flags() {
            when(containerRequestContext.getUriInfo().getQueryParameters()).thenReturn(new MultivaluedHashMap<>());
            when(permissionService.hasPermission(any(), eq(API_DEFINITION), any(), eq(READ))).thenReturn(true);
            ExecutionContext executionContext = GraviteeContext.getExecutionContext();
            givenApiOutsideTheEnvironment(executionContext, IdBuilder.builder(executionContext, HRID).buildId());

            expectHridNotFound(HRID, () -> permissionFilter.filter(permissions, containerRequestContext, executionContext));
        }

        @Test
        void should_throw_not_found_for_an_api_outside_the_environment_whatever_the_order_of_the_permissions() {
            Permission environmentPermission = mock(Permission.class);
            when(environmentPermission.value()).thenReturn(ENVIRONMENT_API);
            when(environmentPermission.acls()).thenReturn(new RolePermissionAction[] { READ });
            Permission apiPermission = permissions.value()[0];
            when(permissions.value()).thenReturn(new Permission[] { environmentPermission, apiPermission });
            when(permissionService.hasPermission(any(), eq(ENVIRONMENT_API), any(), eq(READ))).thenReturn(true);
            ExecutionContext executionContext = GraviteeContext.getExecutionContext();
            givenApiOutsideTheEnvironment(executionContext, HRID);

            expectHridNotFound(HRID, () -> permissionFilter.filter(permissions, containerRequestContext, executionContext));
        }
    }

    @Nested
    class ApiSubscriptions {

        @BeforeEach
        void initApiMock() {
            Permission perm = mock(Permission.class);
            when(perm.value()).thenReturn(API_SUBSCRIPTION);
            when(perm.acls()).thenReturn(new RolePermissionAction[] { READ });
            when(permissions.value()).thenReturn(new Permission[] { perm });
            UriInfo uriInfo = mock(UriInfo.class);
            MultivaluedHashMap<String, String> map = new MultivaluedHashMap<>();
            map.put(API_HRID_PARAM, Collections.singletonList(API_HRID));
            map.put(HRID_PARAM, Collections.singletonList(HRID));
            when(uriInfo.getPathParameters()).thenReturn(map);
            MultivaluedHashMap<String, String> queryParams = new MultivaluedHashMap<>();
            queryParams.put(LEGACY_PARAM, Collections.singletonList("true"));
            when(uriInfo.getQueryParameters()).thenReturn(queryParams);
            when(containerRequestContext.getUriInfo()).thenReturn(uriInfo);
            when(containerRequestContext.getMethod()).thenReturn("GET");
        }

        @Test
        void shouldThrowForbiddenExceptionWhenNoApiPermissions() {
            when(permissionService.hasPermission(any(), eq(API_SUBSCRIPTION), eq(API_HRID), eq(READ))).thenReturn(false);

            assertThrows(
                ForbiddenAccessException.class,
                () -> permissionFilter.filter(permissions, containerRequestContext, GraviteeContext.getExecutionContext()),
                "You do not have sufficient rights to access this resource"
            );
        }

        @Test
        void should_throw_not_found_when_permission_is_denied_on_an_api_outside_the_environment() {
            when(permissionService.hasPermission(any(), eq(API_SUBSCRIPTION), eq(API_HRID), eq(READ))).thenReturn(false);
            ExecutionContext executionContext = GraviteeContext.getExecutionContext();
            givenApiOutsideTheEnvironment(executionContext, API_HRID);

            expectHridNotFound(API_HRID, () -> permissionFilter.filter(permissions, containerRequestContext, executionContext));
        }

        @Test
        void shouldBeAuthorizedWhenApiPermissionsWithLegacyHrid() {
            when(permissionService.hasPermission(any(), eq(API_SUBSCRIPTION), eq(API_HRID), eq(READ))).thenReturn(true);
            permissionFilter.filter(permissions, containerRequestContext, GraviteeContext.getExecutionContext());
            verify(permissionService, times(1)).hasPermission(any(), eq(API_SUBSCRIPTION), eq(API_HRID), eq(READ));
        }

        @Test
        void shouldBeAuthorizedWhenApiPermissions() {
            when(containerRequestContext.getUriInfo().getQueryParameters()).thenReturn(new MultivaluedHashMap<>());
            when(
                permissionService.hasPermission(
                    any(),
                    eq(API_SUBSCRIPTION),
                    eq(IdBuilder.builder(GraviteeContext.getExecutionContext(), API_HRID).buildId()),
                    eq(READ)
                )
            ).thenReturn(true);
            permissionFilter.filter(permissions, containerRequestContext, GraviteeContext.getExecutionContext());
            verify(permissionService, times(1)).hasPermission(
                any(),
                eq(API_SUBSCRIPTION),
                eq(IdBuilder.builder(GraviteeContext.getExecutionContext(), API_HRID).buildId()),
                eq(READ)
            );
        }
    }

    @Nested
    class Application {

        @BeforeEach
        void initApplicationMock() {
            Permission perm = mock(Permission.class);
            when(perm.value()).thenReturn(APPLICATION_DEFINITION);
            when(perm.acls()).thenReturn(new RolePermissionAction[] { READ });
            when(permissions.value()).thenReturn(new Permission[] { perm });
            UriInfo uriInfo = mock(UriInfo.class);
            MultivaluedHashMap<String, String> map = new MultivaluedHashMap<>();
            map.put(HRID_PARAM, Collections.singletonList(HRID));
            when(uriInfo.getPathParameters()).thenReturn(map);
            MultivaluedHashMap<String, String> queryParams = new MultivaluedHashMap<>();
            queryParams.put(LEGACY_PARAM, Collections.singletonList("true"));
            when(uriInfo.getQueryParameters()).thenReturn(queryParams);
            when(containerRequestContext.getUriInfo()).thenReturn(uriInfo);
            when(containerRequestContext.getMethod()).thenReturn("GET");
        }

        @Test
        void shouldThrowForbiddenExceptionWhenNoApplicationPermissions() {
            when(permissionService.hasPermission(any(), eq(APPLICATION_DEFINITION), eq(HRID), eq(READ))).thenReturn(false);

            assertThrows(
                ForbiddenAccessException.class,
                () -> permissionFilter.filter(permissions, containerRequestContext, GraviteeContext.getExecutionContext()),
                "You do not have sufficient rights to access this resource"
            );
        }

        @Test
        void should_throw_not_found_when_permission_is_denied_on_an_application_outside_the_environment() {
            when(permissionService.hasPermission(any(), eq(APPLICATION_DEFINITION), eq(HRID), eq(READ))).thenReturn(false);
            ExecutionContext executionContext = GraviteeContext.getExecutionContext();
            givenApplicationOutsideTheEnvironment(executionContext, HRID);

            expectHridNotFound(HRID, () -> permissionFilter.filter(permissions, containerRequestContext, executionContext));
        }

        @Test
        void should_throw_not_found_when_permission_is_granted_on_an_application_outside_the_environment() {
            when(permissionService.hasPermission(any(), eq(APPLICATION_DEFINITION), eq(HRID), eq(READ))).thenReturn(true);
            ExecutionContext executionContext = GraviteeContext.getExecutionContext();
            givenApplicationOutsideTheEnvironment(executionContext, HRID);

            expectHridNotFound(HRID, () -> permissionFilter.filter(permissions, containerRequestContext, executionContext));
        }

        @Test
        void should_look_up_the_hrid_derived_id_in_the_environment_without_flags() {
            when(containerRequestContext.getUriInfo().getQueryParameters()).thenReturn(new MultivaluedHashMap<>());
            ExecutionContext executionContext = GraviteeContext.getExecutionContext();
            givenApplicationOutsideTheEnvironment(executionContext, IdBuilder.builder(executionContext, HRID).buildId());

            expectHridNotFound(HRID, () -> permissionFilter.filter(permissions, containerRequestContext, executionContext));
        }

        @Test
        void shouldBeAuthorizedWhenApplicationPermissionsWithLegacyHrid() {
            when(permissionService.hasPermission(any(), eq(APPLICATION_DEFINITION), eq(HRID), eq(READ))).thenReturn(true);

            permissionFilter.filter(permissions, containerRequestContext, GraviteeContext.getExecutionContext());

            verify(permissionService, times(1)).hasPermission(any(), eq(APPLICATION_DEFINITION), eq(HRID), eq(READ));
        }

        @Test
        void shouldBeAuthorizedWhenApplicationPermissions() {
            when(containerRequestContext.getUriInfo().getQueryParameters()).thenReturn(new MultivaluedHashMap<>());
            when(
                permissionService.hasPermission(
                    any(),
                    eq(APPLICATION_DEFINITION),
                    eq(IdBuilder.builder(GraviteeContext.getExecutionContext(), HRID).buildId()),
                    eq(READ)
                )
            ).thenReturn(true);

            permissionFilter.filter(permissions, containerRequestContext, GraviteeContext.getExecutionContext());

            verify(permissionService, times(1)).hasPermission(
                any(),
                eq(APPLICATION_DEFINITION),
                eq(IdBuilder.builder(GraviteeContext.getExecutionContext(), HRID).buildId()),
                eq(READ)
            );
        }
    }

    @Nested
    class Environment {

        @BeforeEach
        void initManagementMocks() {
            Permission perm = mock(Permission.class);
            when(perm.value()).thenReturn(ENVIRONMENT_API);
            when(perm.acls()).thenReturn(new RolePermissionAction[] { CREATE });
            when(permissions.value()).thenReturn(new Permission[] { perm });
            UriInfo uriInfo = mock(UriInfo.class);
            when(containerRequestContext.getUriInfo()).thenReturn(uriInfo);
        }

        @Test
        void shouldThrowForbiddenExceptionWhenNoEnvironmentPermissions() {
            when(permissionService.hasPermission(any(), eq(ENVIRONMENT_API), eq(ENVIRONMENT_ID))).thenReturn(false);

            assertThrows(
                ForbiddenAccessException.class,
                () -> permissionFilter.filter(permissions, containerRequestContext, GraviteeContext.getExecutionContext()),
                "You do not have sufficient rights to access this resource"
            );
        }

        @Test
        void shouldBeAuthorizedWhenEnvironmentPermissions() {
            when(permissionService.hasPermission(any(), eq(ENVIRONMENT_API), eq(ENVIRONMENT_ID), eq(CREATE))).thenReturn(true);

            permissionFilter.filter(permissions, containerRequestContext, GraviteeContext.getExecutionContext());

            verify(permissionService, times(1)).hasPermission(any(), eq(ENVIRONMENT_API), eq(ENVIRONMENT_ID), eq(CREATE));
        }
    }

    @Nested
    class SharedPolicyGroups {

        @BeforeEach
        void initManagementMocks() {
            Permission perm = mock(Permission.class);
            when(perm.value()).thenReturn(ENVIRONMENT_SHARED_POLICY_GROUP);
            when(perm.acls()).thenReturn(new RolePermissionAction[] { CREATE });
            when(permissions.value()).thenReturn(new Permission[] { perm });
            UriInfo uriInfo = mock(UriInfo.class);
            when(containerRequestContext.getUriInfo()).thenReturn(uriInfo);
        }

        @Test
        void shouldThrowForbiddenExceptionWhenNoEnvironmentPermissions() {
            when(permissionService.hasPermission(any(), eq(ENVIRONMENT_SHARED_POLICY_GROUP), eq(ENVIRONMENT_ID))).thenReturn(false);

            assertThrows(
                ForbiddenAccessException.class,
                () -> permissionFilter.filter(permissions, containerRequestContext, GraviteeContext.getExecutionContext()),
                "You do not have sufficient rights to access this resource"
            );
        }

        @Test
        void shouldBeAuthorizedWhenEnvironmentPermissions() {
            when(permissionService.hasPermission(any(), eq(ENVIRONMENT_SHARED_POLICY_GROUP), eq(ENVIRONMENT_ID), eq(CREATE))).thenReturn(
                true
            );

            permissionFilter.filter(permissions, containerRequestContext, GraviteeContext.getExecutionContext());

            verify(permissionService, times(1)).hasPermission(any(), eq(ENVIRONMENT_SHARED_POLICY_GROUP), eq(ENVIRONMENT_ID), eq(CREATE));
        }
    }

    private static void expectHridNotFound(String hrid, Executable filter) {
        HRIDNotFoundException notFound = assertThrows(HRIDNotFoundException.class, filter);
        assertThat(notFound.getParameters()).containsExactly(Map.entry("hrid", hrid));
    }

    // The environment-scoped lookups throw for an id outside the caller's environment and return the object otherwise
    private void givenApiOutsideTheEnvironment(ExecutionContext executionContext, String apiId) {
        when(apiSearchService.findRepositoryApiById(eq(executionContext), eq(apiId))).thenThrow(new ApiNotFoundException(apiId));
    }

    private void givenApplicationOutsideTheEnvironment(ExecutionContext executionContext, String applicationId) {
        when(applicationCrudService.findById(eq(applicationId), eq(executionContext.getEnvironmentId()))).thenThrow(
            new ApplicationNotFoundException(applicationId)
        );
    }
}
