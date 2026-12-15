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

import static io.gravitee.rest.api.model.permissions.RolePermissionAction.CREATE;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.UPDATE;

import io.gravitee.apim.core.shared_policy_group.crud_service.SharedPolicyGroupCrudService;
import io.gravitee.apim.core.shared_policy_group.domain_service.ValidateSharedPolicyGroupCRDDomainService;
import io.gravitee.apim.core.shared_policy_group.model.SharedPolicyGroup;
import io.gravitee.apim.core.shared_policy_group.model.SharedPolicyGroupCRDStatus;
import io.gravitee.apim.core.shared_policy_group.use_case.ImportSharedPolicyGroupCRDCRDUseCase;
import io.gravitee.apim.rest.api.automation.helpers.CrdIdHelper;
import io.gravitee.apim.rest.api.automation.mapper.SharedPolicyGroupMapper;
import io.gravitee.apim.rest.api.automation.model.LegacySharedPolicyGroupSpec;
import io.gravitee.common.http.MediaType;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.rest.annotation.Permission;
import io.gravitee.rest.api.rest.annotation.Permissions;
import io.gravitee.rest.api.service.common.GraviteeContext;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.container.ResourceContext;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.Response;

/**
 * @author Antoine CORDIER (antoine.cordier at graviteesource.com)
 * @author GraviteeSource Team
 */
public class SharedPolicyGroupsResource extends AbstractResource {

    @Context
    private ResourceContext resourceContext;

    @Inject
    private ImportSharedPolicyGroupCRDCRDUseCase importSharedPolicyGroupCRDCRDUseCase;

    @Inject
    private ValidateSharedPolicyGroupCRDDomainService validateSharedPolicyGroupCRDDomainService;

    @Inject
    private SharedPolicyGroupCrudService sharedPolicyGroupCrudService;

    @PUT
    @Produces(MediaType.APPLICATION_JSON)
    @Consumes(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.ENVIRONMENT_SHARED_POLICY_GROUP, acls = { CREATE, UPDATE }) })
    public Response createOrUpdate(
        @Valid @NotNull LegacySharedPolicyGroupSpec spec,
        @QueryParam("dryRun") boolean dryRun,
        @QueryParam("hridContainsUUID") boolean hridContainsUUID
    ) {
        var executionContext = GraviteeContext.getExecutionContext();
        var userDetails = getAuthenticatedUserDetails();

        var auditInfo = buildAuditInfo(executionContext, userDetails);

        var sharedPolicyGroupCRD = SharedPolicyGroupMapper.INSTANCE.map(spec);

        if (hridContainsUUID) {
            // As Automation API does not have any ID field,
            // GKO upgraded resources send the HRID as ID
            sharedPolicyGroupCRD.setSharedPolicyGroupId(spec.getHrid());
            // HRID is removed as it does not make sense here, besides
            // it avoids confusion in the database
            sharedPolicyGroupCRD.setHrid(null);
        } else {
            CrdIdHelper.generateSharedPolicyGroupIds(sharedPolicyGroupCRD, auditInfo);
        }

        authorizeImport(sharedPolicyGroupCRD.getCrossId(), executionContext.getEnvironmentId());

        if (dryRun) {
            var statusBuilder = SharedPolicyGroupCRDStatus.builder();
            validateSharedPolicyGroupCRDDomainService
                .validateAndSanitize(new ValidateSharedPolicyGroupCRDDomainService.Input(auditInfo, sharedPolicyGroupCRD))
                .peek(
                    sanitized ->
                        statusBuilder
                            .id(sanitized.crd().getSharedPolicyGroupId())
                            .crossId(sanitized.crd().getCrossId())
                            .organizationId(auditInfo.organizationId())
                            .environmentId(auditInfo.environmentId()),
                    errors -> statusBuilder.errors(SharedPolicyGroupCRDStatus.Errors.fromErrorList(errors))
                );
            return Response.ok(SharedPolicyGroupMapper.INSTANCE.toState(spec, statusBuilder.build())).build();
        }

        var output = importSharedPolicyGroupCRDCRDUseCase.execute(
            new ImportSharedPolicyGroupCRDCRDUseCase.Input(auditInfo, sharedPolicyGroupCRD)
        );

        // Only a caller who can read shared policy groups sees the stored one, which APIM may have completed.
        if (
            !hasPermission(
                executionContext,
                RolePermission.ENVIRONMENT_SHARED_POLICY_GROUP,
                executionContext.getEnvironmentId(),
                RolePermissionAction.READ
            )
        ) {
            return Response.ok(SharedPolicyGroupMapper.INSTANCE.toState(spec, output.status())).build();
        }

        // Answer the shared policy group as stored, built like the GET (plugin defaults included), so that clients need no
        // GET. The import's errors are kept.
        var status = output.status();
        return Response.ok(
            getSharedPolicyGroupResource().storedState(
                executionContext,
                status.getId(),
                SharedPolicyGroupMapper.INSTANCE.toErrors(status.getErrors())
            )
        ).build();
    }

    @Path("/{hrid}")
    public SharedPolicyGroupResource getSharedPolicyGroupResource() {
        return resourceContext.getResource(SharedPolicyGroupResource.class);
    }

    // The import updates the shared policy group found by cross id, whichever id the spec carries
    private void authorizeImport(String crossId, String environmentId) {
        requireCreateOrUpdate(
            RolePermission.ENVIRONMENT_SHARED_POLICY_GROUP,
            RolePermission.ENVIRONMENT_SHARED_POLICY_GROUP,
            sharedPolicyGroupCrudService.findByEnvironmentIdAndCrossId(environmentId, crossId).map(SharedPolicyGroup::getId).orElse(null)
        );
    }
}
