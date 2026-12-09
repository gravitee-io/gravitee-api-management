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
package io.gravitee.apim.rest.api.automation.resource;

import static io.gravitee.apim.rest.api.automation.helpers.HRIDHelper.nameToHRID;

import io.gravitee.apim.core.api.model.crd.ApiCRDSpec;
import io.gravitee.apim.core.api.model.crd.ApiCRDStatus;
import io.gravitee.apim.core.api.model.crd.IDExportStrategy;
import io.gravitee.apim.core.api.use_case.ExportApiCRDUseCase;
import io.gravitee.apim.core.group.query_service.GroupQueryService;
import io.gravitee.apim.core.shared_policy_group.crud_service.SharedPolicyGroupCrudService;
import io.gravitee.apim.rest.api.automation.exception.HRIDNotFoundException;
import io.gravitee.apim.rest.api.automation.helpers.ApiIdResolver;
import io.gravitee.apim.rest.api.automation.helpers.HRIDHelper;
import io.gravitee.apim.rest.api.automation.helpers.SharedPolicyGroupIdHelper;
import io.gravitee.apim.rest.api.automation.mapper.ApiMapper;
import io.gravitee.apim.rest.api.automation.model.ApiV4Spec;
import io.gravitee.apim.rest.api.automation.model.ApiV4State;
import io.gravitee.common.http.MediaType;
import io.gravitee.rest.api.management.v2.rest.mapper.ApiCRDMapper;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.rest.annotation.Permission;
import io.gravitee.rest.api.rest.annotation.Permissions;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.ApiNotFoundException;
import io.gravitee.rest.api.service.v4.ApiSearchService;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ResourceContext;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.Response;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.CustomLog;

/**
 * @author Kamiel Ahmadpour (kamiel.ahmadpour at graviteesource.com)
 * @author GraviteeSource Team
 */
@CustomLog
public class ApiResource extends AbstractResource {

    @Context
    private ResourceContext resourceContext;

    @Inject
    private ExportApiCRDUseCase exportApiCRDUseCase;

    @Inject
    protected io.gravitee.rest.api.service.v4.ApiService apiServiceV4;

    @Inject
    private ApiSearchService apiSearchService;

    @Inject
    private GroupQueryService groupQueryService;

    @Inject
    private SharedPolicyGroupCrudService sharedPolicyGroupCrudService;

    @Path("subscriptions")
    public ApiSubscriptionsResource getSubscriptionsResource() {
        return resourceContext.getResource(ApiSubscriptionsResource.class);
    }

    @Path("documentations")
    public ApiDocumentationsResource getDocumentationsResource() {
        return resourceContext.getResource(ApiDocumentationsResource.class);
    }

    @Path("links")
    public ApiLinksResource getLinksResource() {
        return resourceContext.getResource(ApiLinksResource.class);
    }

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @Consumes(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_DEFINITION, acls = { RolePermissionAction.READ }) })
    public Response getApiByHRID(
        @PathParam("apiHrid") String apiHrid,
        @HeaderParam(HRIDHelper.HEADER_X_GRAVITEE_SET_HRID) boolean setHRIDFromName,
        @Context ContainerRequestContext requestContext
    ) {
        var apiId = ApiIdResolver.authorizedApiId(requestContext);
        // The state is applied back as read: only the full plans are safe to return
        checkCanReadFullPlan(GraviteeContext.getExecutionContext(), apiId);
        try {
            return Response.ok(exportState(apiId, setHRIDFromName, null)).build();
        } catch (ApiNotFoundException e) {
            log.warn("API not found for HRID: {}, operation: getApiByHRID", apiHrid, e);
            throw new HRIDNotFoundException(apiHrid);
        }
    }

    /**
     * The API as APIM stores it: what a GET answers, and what a PUT answers after its import, with the import's errors.
     */
    ApiV4State exportState(String apiId, boolean setHRIDFromName, ApiCRDStatus.Errors errors) {
        var executionContext = GraviteeContext.getExecutionContext();
        var input = new ExportApiCRDUseCase.Input(
            apiId,
            IDExportStrategy.ALL,
            buildAuditInfo(executionContext, getAuthenticatedUserDetails()),
            true,
            hasPermission(executionContext, RolePermission.API_DEFINITION, apiId, RolePermissionAction.UPDATE)
        );

        ApiCRDSpec apiCRDSpec = exportApiCRDUseCase.execute(input).spec();
        if (setHRIDFromName) {
            if (apiCRDSpec.getHrid() == null || isUUID(apiCRDSpec.getHrid())) {
                apiCRDSpec.setHrid(nameToHRID(apiCRDSpec.getName()));
            }
            setPageParentAndGeneralConditionsHRIDs(apiCRDSpec);
        }
        ApiV4Spec apiV4Spec = ApiMapper.INSTANCE.apiCRDSpecToApiV4Spec(ApiCRDMapper.INSTANCE.map(apiCRDSpec));
        SharedPolicyGroupIdHelper.replaceSharedPolicyGroupIdWithHrid(apiV4Spec, sharedPolicyGroupCrudService, executionContext);
        if (setHRIDFromName) {
            SharedPolicyGroupIdHelper.addHRID(apiV4Spec);
            // now that hrid are populated from the CRD map that uses names as keys,
            // we need to format them to be compliant with the previous transformation
            formatHrids(apiV4Spec);
        }
        replaceGroupNamesWithHrids(executionContext.getEnvironmentId(), apiV4Spec);

        return ApiMapper.INSTANCE.apiV4SpecAndStatusToApiV4State(
            apiV4Spec,
            ApiCRDStatus.builder()
                .id(apiCRDSpec.getId())
                .crossId(apiCRDSpec.getCrossId())
                .organizationId(executionContext.getOrganizationId())
                .environmentId(executionContext.getEnvironmentId())
                .errors(errors)
                .build()
        );
    }

    private void formatHrids(ApiV4Spec apiV4Spec) {
        if (apiV4Spec.getPages() != null) {
            apiV4Spec.getPages().forEach(p -> p.setHrid(nameToHRID(p.getName())));
        }
        if (apiV4Spec.getPlans() != null) {
            apiV4Spec.getPlans().forEach(p -> p.setHrid(nameToHRID(p.getName())));
        }
    }

    @DELETE
    @Permissions({ @Permission(value = RolePermission.API_DEFINITION, acls = RolePermissionAction.DELETE) })
    public Response deleteApi(@PathParam("apiHrid") String apiHrid, @Context ContainerRequestContext requestContext) {
        var executionContext = GraviteeContext.getExecutionContext();
        var apiId = ApiIdResolver.authorizedApiId(requestContext);

        try {
            // Act only on an API of the caller's environment
            apiSearchService.findRepositoryApiById(executionContext, apiId);
            apiServiceV4.delete(executionContext, apiId, true);
        } catch (ApiNotFoundException e) {
            log.warn("API not found for HRID: {}, operation: deleteApi", apiHrid, e);
            throw new HRIDNotFoundException(apiHrid);
        }
        return Response.noContent().build();
    }

    private static void setPageParentAndGeneralConditionsHRIDs(ApiCRDSpec api) {
        Map<String, String> pageIDsToHrid = new HashMap<>();
        if (api.getPages() != null) {
            api.getPages().forEach((k, v) -> pageIDsToHrid.put(v.getId(), nameToHRID(v.getName())));
            api
                .getPages()
                .values()
                .stream()
                .filter(p -> p.getParentId() != null)
                .forEach(p -> {
                    String hrid = pageIDsToHrid.get(p.getParentId());
                    if (hrid == null) {
                        log.warn("Could not resolve HRID for parentId={}", p.getParentId());
                    }
                    p.setParentHrid(hrid);
                });
        }
        if (api.getPlans() != null) {
            api
                .getPlans()
                .values()
                .stream()
                .filter(p -> p.getGeneralConditions() != null)
                .forEach(p -> p.setGeneralConditionsHrid(pageIDsToHrid.get(p.getGeneralConditions())));
        }
    }

    private void replaceGroupNamesWithHrids(String environmentId, ApiV4Spec apiV4Spec) {
        if (apiV4Spec.getGroups() != null && !apiV4Spec.getGroups().isEmpty()) {
            var groups = new ArrayList<>(apiV4Spec.getGroups());
            List<String> notificationGroups = new ArrayList<>();
            if (apiV4Spec.getConsoleNotification() != null && apiV4Spec.getConsoleNotification().getGroups() != null) {
                notificationGroups.addAll(apiV4Spec.getConsoleNotification().getGroups());
            }
            // all groups in notifications are included in API groups
            groupQueryService
                .findByNames(environmentId, new LinkedHashSet<>(groups))
                .stream()
                .filter(group -> group.getHrid() != null)
                .forEach(group -> {
                    groups.set(groups.indexOf(group.getName()), group.getHrid());
                    // update notification groups if this group is included in notification groups
                    int index = notificationGroups.indexOf(group.getName());
                    if (index != -1) {
                        notificationGroups.set(index, group.getHrid());
                    }
                });
            apiV4Spec.setGroups(groups);
            if (!notificationGroups.isEmpty()) {
                apiV4Spec.getConsoleNotification().setGroups(notificationGroups);
            }
        }
    }

    private static boolean isUUID(String value) {
        try {
            UUID.fromString(value);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
