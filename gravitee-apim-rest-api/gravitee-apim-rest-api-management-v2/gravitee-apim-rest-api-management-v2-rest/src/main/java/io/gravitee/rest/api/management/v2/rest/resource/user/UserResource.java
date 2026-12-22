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
package io.gravitee.rest.api.management.v2.rest.resource.user;

import io.gravitee.apim.core.user.domain_service.halt.HaltUserResourcesDomainService.Failure;
import io.gravitee.apim.core.user.domain_service.halt.HaltUserResourcesDomainService.ResourceType;
import io.gravitee.apim.core.user.use_case.GetUserApiProductsUseCase;
import io.gravitee.apim.core.user.use_case.GetUserApisUseCase;
import io.gravitee.apim.core.user.use_case.GetUserApplicationsUseCase;
import io.gravitee.apim.core.user.use_case.GetUserGroupsUseCase;
import io.gravitee.apim.core.user.use_case.HaltUserResourcesUseCase;
import io.gravitee.apim.core.user.use_case.ReactivateUserUseCase;
import io.gravitee.apim.core.user.use_case.RevokeUserPersonalAccessTokensUseCase;
import io.gravitee.apim.core.user.use_case.SuspendUserUseCase;
import io.gravitee.common.http.MediaType;
import io.gravitee.rest.api.management.v2.rest.model.UserApi;
import io.gravitee.rest.api.management.v2.rest.model.UserApiProduct;
import io.gravitee.rest.api.management.v2.rest.model.UserApiProductsResponse;
import io.gravitee.rest.api.management.v2.rest.model.UserApisResponse;
import io.gravitee.rest.api.management.v2.rest.model.UserApplication;
import io.gravitee.rest.api.management.v2.rest.model.UserApplicationsResponse;
import io.gravitee.rest.api.management.v2.rest.model.UserGroup;
import io.gravitee.rest.api.management.v2.rest.model.UserGroupsResponse;
import io.gravitee.rest.api.management.v2.rest.model.UserSuspension;
import io.gravitee.rest.api.management.v2.rest.model.UserSuspensionFailure;
import io.gravitee.rest.api.management.v2.rest.pagination.PaginationInfo;
import io.gravitee.rest.api.management.v2.rest.resource.AbstractResource;
import io.gravitee.rest.api.management.v2.rest.resource.param.PaginationParam;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.rest.annotation.Permission;
import io.gravitee.rest.api.rest.annotation.Permissions;
import io.gravitee.rest.api.service.common.GraviteeContext;
import jakarta.inject.Inject;
import jakarta.ws.rs.BeanParam;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Response;
import java.util.ArrayList;
import java.util.List;
import lombok.CustomLog;

@CustomLog
public class UserResource extends AbstractResource {

    @Inject
    private GetUserApisUseCase getUserApisUseCase;

    @Inject
    private GetUserApiProductsUseCase getUserApiProductsUseCase;

    @Inject
    private GetUserApplicationsUseCase getUserApplicationsUseCase;

    @Inject
    private GetUserGroupsUseCase getUserGroupsUseCase;

    @Inject
    private SuspendUserUseCase suspendUserUseCase;

    @Inject
    private RevokeUserPersonalAccessTokensUseCase revokeUserPersonalAccessTokensUseCase;

    @Inject
    private HaltUserResourcesUseCase haltUserResourcesUseCase;

    @Inject
    private ReactivateUserUseCase reactivateUserUseCase;

    @GET
    @Path("/apis")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.ORGANIZATION_USERS, acls = RolePermissionAction.READ) })
    public Response getUserApis(
        @PathParam("userId") String userId,
        @BeanParam PaginationParam paginationParam,
        @QueryParam("environmentId") String environmentId
    ) {
        var organizationId = GraviteeContext.getExecutionContext().getOrganizationId();
        var output = getUserApisUseCase.execute(
            new GetUserApisUseCase.Input(userId, organizationId, environmentId, paginationParam.getPage(), paginationParam.getPerPage())
        );

        List<UserApi> data = output
            .data()
            .stream()
            .map(api ->
                new UserApi()
                    .id(api.getId())
                    .name(api.getName())
                    .version(api.getVersion())
                    .visibility(api.getVisibility())
                    .environmentId(api.getEnvironmentId())
                    .environmentName(api.getEnvironmentName())
            )
            .toList();

        return Response.ok(
            new UserApisResponse()
                .data(data)
                .pagination(PaginationInfo.computePaginationInfo(output.totalCount(), data.size(), paginationParam))
                .links(computePaginationLinks(output.totalCount(), paginationParam))
        ).build();
    }

    @GET
    @Path("/api-products")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.ORGANIZATION_USERS, acls = RolePermissionAction.READ) })
    public Response getUserApiProducts(
        @PathParam("userId") String userId,
        @BeanParam PaginationParam paginationParam,
        @QueryParam("environmentId") String environmentId
    ) {
        var organizationId = GraviteeContext.getExecutionContext().getOrganizationId();
        var output = getUserApiProductsUseCase.execute(
            new GetUserApiProductsUseCase.Input(
                userId,
                organizationId,
                environmentId,
                paginationParam.getPage(),
                paginationParam.getPerPage()
            )
        );

        List<UserApiProduct> data = output
            .data()
            .stream()
            .map(userApiProduct ->
                new UserApiProduct()
                    .id(userApiProduct.getId())
                    .name(userApiProduct.getName())
                    .version(userApiProduct.getVersion())
                    .visibility(userApiProduct.getVisibility())
                    .environmentId(userApiProduct.getEnvironmentId())
                    .environmentName(userApiProduct.getEnvironmentName())
            )
            .toList();

        return Response.ok(
            new UserApiProductsResponse()
                .data(data)
                .pagination(PaginationInfo.computePaginationInfo(output.totalCount(), data.size(), paginationParam))
                .links(computePaginationLinks(output.totalCount(), paginationParam))
        ).build();
    }

    @GET
    @Path("/applications")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.ORGANIZATION_USERS, acls = RolePermissionAction.READ) })
    public Response getUserApplications(
        @PathParam("userId") String userId,
        @BeanParam PaginationParam paginationParam,
        @QueryParam("environmentId") String environmentId
    ) {
        var organizationId = GraviteeContext.getExecutionContext().getOrganizationId();
        var output = getUserApplicationsUseCase.execute(
            new GetUserApplicationsUseCase.Input(
                userId,
                organizationId,
                environmentId,
                paginationParam.getPage(),
                paginationParam.getPerPage()
            )
        );

        List<UserApplication> data = output
            .data()
            .stream()
            .map(app ->
                new UserApplication()
                    .id(app.getId())
                    .name(app.getName())
                    .environmentId(app.getEnvironmentId())
                    .environmentName(app.getEnvironmentName())
            )
            .toList();

        return Response.ok(
            new UserApplicationsResponse()
                .data(data)
                .pagination(PaginationInfo.computePaginationInfo(output.totalCount(), data.size(), paginationParam))
                .links(computePaginationLinks(output.totalCount(), paginationParam))
        ).build();
    }

    @GET
    @Path("/groups")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.ORGANIZATION_USERS, acls = RolePermissionAction.READ) })
    public Response getUserGroups(
        @PathParam("userId") String userId,
        @BeanParam PaginationParam paginationParam,
        @QueryParam("environmentId") String environmentId
    ) {
        var organizationId = GraviteeContext.getExecutionContext().getOrganizationId();
        var output = getUserGroupsUseCase.execute(
            new GetUserGroupsUseCase.Input(userId, organizationId, environmentId, paginationParam.getPage(), paginationParam.getPerPage())
        );

        List<UserGroup> data = output
            .data()
            .stream()
            .map(group ->
                new UserGroup()
                    .id(group.getId())
                    .name(group.getName())
                    .environmentId(group.getEnvironmentId())
                    .environmentName(group.getEnvironmentName())
                    .roles(group.getRoles())
                    .isApiPrimaryOwner(group.isApiPrimaryOwner())
            )
            .toList();

        return Response.ok(
            new UserGroupsResponse()
                .data(data)
                .pagination(PaginationInfo.computePaginationInfo(output.totalCount(), data.size(), paginationParam))
                .links(computePaginationLinks(output.totalCount(), paginationParam))
        ).build();
    }

    @POST
    @Path("/_suspend")
    @Permissions({ @Permission(value = RolePermission.ORGANIZATION_USERS, acls = RolePermissionAction.UPDATE) })
    @Produces(MediaType.APPLICATION_JSON)
    public UserSuspension suspendUser(
        @PathParam("userId") String userId,
        @QueryParam("haltResources") @DefaultValue("true") boolean haltResources
    ) {
        var auditInfo = getAuditInfo();
        // One transaction each: the suspension is committed before the tokens are deleted and anything is halted, so that
        // neither can undo it, even on a database that aborts a transaction once one of its statements fails.
        suspendUserUseCase.execute(new SuspendUserUseCase.Input(userId, auditInfo));
        var failures = new ArrayList<Failure>();
        try {
            revokeUserPersonalAccessTokensUseCase.execute(new RevokeUserPersonalAccessTokensUseCase.Input(userId, auditInfo));
        } catch (RuntimeException e) {
            log.error("Unable to revoke the personal access tokens of the suspended user [userId={}]", userId, e);
            failures.add(new Failure(ResourceType.TOKEN, null, Failure.NOT_REVOKED));
        }
        var suspension = new UserSuspension().pausedSubscriptions(List.of()).stoppedApis(List.of());
        if (haltResources) {
            var halted = haltUserResourcesUseCase.execute(new HaltUserResourcesUseCase.Input(userId, auditInfo)).haltedResources();
            suspension.pausedSubscriptions(halted.pausedSubscriptionIds()).stoppedApis(halted.stoppedApiIds());
            failures.addAll(halted.failures());
        }
        return suspension.failures(failures.stream().map(UserResource::toUserSuspensionFailure).toList());
    }

    private static UserSuspensionFailure toUserSuspensionFailure(Failure failure) {
        return new UserSuspensionFailure()
            .type(UserSuspensionFailure.TypeEnum.fromValue(failure.type().name()))
            .id(failure.id())
            .message(failure.message());
    }

    @POST
    @Path("/_reactivate")
    @Permissions({ @Permission(value = RolePermission.ORGANIZATION_USERS, acls = RolePermissionAction.UPDATE) })
    public Response reactivateUser(@PathParam("userId") String userId) {
        reactivateUserUseCase.execute(new ReactivateUserUseCase.Input(userId, getAuditInfo()));
        return Response.noContent().build();
    }
}
