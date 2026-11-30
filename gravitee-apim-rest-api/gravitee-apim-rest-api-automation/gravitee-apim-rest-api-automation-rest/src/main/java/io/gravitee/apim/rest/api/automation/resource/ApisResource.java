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

import io.gravitee.apim.core.api.domain_service.ApiCRDTargetDomainService;
import io.gravitee.apim.core.api.domain_service.ValidateApiCRDDomainService;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.api.model.crd.ApiCRDSpec;
import io.gravitee.apim.core.api.model.crd.ApiCRDStatus;
import io.gravitee.apim.core.api.use_case.ImportApiCRDUseCase;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.shared_policy_group.crud_service.SharedPolicyGroupCrudService;
import io.gravitee.apim.core.shared_policy_group.model.SharedPolicyGroup;
import io.gravitee.apim.core.utils.CollectionUtils;
import io.gravitee.apim.rest.api.automation.helpers.CrdIdHelper;
import io.gravitee.apim.rest.api.automation.helpers.SharedPolicyGroupIdHelper;
import io.gravitee.apim.rest.api.automation.mapper.ApiMapper;
import io.gravitee.apim.rest.api.automation.model.LegacyAPIV4Spec;
import io.gravitee.apim.rest.api.automation.model.PageV4;
import io.gravitee.apim.rest.api.automation.model.PlanV4;
import io.gravitee.common.http.MediaType;
import io.gravitee.rest.api.model.permissions.RolePermission;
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
 * @author Kamiel Ahmadpour (kamiel.ahmadpour at graviteesource.com)
 * @author GraviteeSource Team
 */
public class ApisResource extends AbstractResource {

    public static final String HRID_FIELD = "hrid";

    @Inject
    private ImportApiCRDUseCase importApiCRDUseCase;

    @Inject
    private ValidateApiCRDDomainService validateApiCRDDomainService;

    @Inject
    private ApiCRDTargetDomainService apiCRDTargetDomainService;

    @Inject
    private SharedPolicyGroupCrudService sharedPolicyGroupCrudService;

    @Context
    private ResourceContext resourceContext;

    @Path("/{apiHrid}")
    public ApiResource getApiResource() {
        return resourceContext.getResource(ApiResource.class);
    }

    @PUT
    @Produces(MediaType.APPLICATION_JSON)
    @Consumes(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.ENVIRONMENT_API, acls = { CREATE, UPDATE }) })
    public Response createOrUpdate(
        @Valid @NotNull LegacyAPIV4Spec spec,
        @QueryParam("dryRun") boolean dryRun,
        @QueryParam("hridContainsUUID") boolean hridContainsUUID,
        @QueryParam("ignoreGroups") boolean ignoreGroups
    ) {
        var executionContext = GraviteeContext.getExecutionContext();
        var userDetails = getAuthenticatedUserDetails();

        var auditInfo = buildAuditInfo(executionContext, userDetails);

        checkPlanAndPagesUnicity(spec);
        SharedPolicyGroupIdHelper.addSharedPolicyGroupIdFromHrid(spec, auditInfo);

        ApiCRDSpec apiCRDSpec = io.gravitee.rest.api.management.v2.rest.mapper.ApiMapper.INSTANCE.map(
            ApiMapper.INSTANCE.apiV4SpecToApiCRDSpec(spec)
        );

        if (hridContainsUUID) {
            // As Automation API does not have any ID field,
            // GKO upgraded resources send the HRID as ID
            apiCRDSpec.setId(spec.getHrid());
            // HRID is removed as it does not make sense here, besides
            // it avoids confusion in the database
            apiCRDSpec.setHrid(null);
            CrdIdHelper.resolvePageReferences(apiCRDSpec);
        } else {
            // Generate deterministic CRD IDs for API, plans, and pages based on HRID and environment context.
            // This ensures stable, unique identifiers for resources imported via CRD without legacy ID compatibility.
            CrdIdHelper.generateApiIds(apiCRDSpec, auditInfo);
            CrdIdHelper.generatePlanIds(apiCRDSpec.getPlans(), apiCRDSpec.getHrid(), auditInfo);
            CrdIdHelper.generatePageIds(apiCRDSpec.getPages(), apiCRDSpec.getHrid(), auditInfo);
        }

        apiCRDSpec.setIgnoreGroups(ignoreGroups);

        authorizeImport(apiCRDSpec, auditInfo.environmentId());

        if (dryRun) {
            var statusBuilder = ApiCRDStatus.builder();
            validateApiCRDDomainService
                .validateAndSanitize(new ValidateApiCRDDomainService.Input(auditInfo, apiCRDSpec))
                .peek(
                    sanitized ->
                        statusBuilder
                            .id(sanitized.spec().getId())
                            .crossId(sanitized.spec().getCrossId())
                            .organizationId(auditInfo.organizationId())
                            .environmentId(auditInfo.environmentId()),
                    errors -> statusBuilder.errors(ApiCRDStatus.Errors.fromErrorList(errors))
                );
            return Response.ok(ApiMapper.INSTANCE.apiV4SpecAndStatusToApiV4State(spec, statusBuilder.build())).build();
        }

        ApiCRDStatus apiCRDStatus = importApiCRDUseCase.execute(new ImportApiCRDUseCase.Input(auditInfo, apiCRDSpec)).status();

        SharedPolicyGroupIdHelper.replaceSharedPolicyGroupIdWithHrid(spec, crossId ->
            sharedPolicyGroupCrudService
                .findByEnvironmentIdAndCrossId(auditInfo.environmentId(), crossId)
                .map(SharedPolicyGroup::getHrid)
                .filter(hrid -> !hrid.isBlank())
        );
        return Response.ok(ApiMapper.INSTANCE.apiV4SpecAndStatusToApiV4State(spec, apiCRDStatus)).build();
    }

    private void authorizeImport(ApiCRDSpec spec, String environmentId) {
        // The same lookup as the import: authorize against the API it would update
        var existing = apiCRDTargetDomainService.findExistingApi(environmentId, spec);
        requireCreateOrUpdate(RolePermission.ENVIRONMENT_API, RolePermission.API_DEFINITION, existing.map(Api::getId).orElse(null));
    }

    private void checkPlanAndPagesUnicity(@Valid @NotNull LegacyAPIV4Spec spec) {
        if (
            spec.getPlans() != null &&
            spec.getPlans().size() != CollectionUtils.stream(spec.getPlans()).map(PlanV4::getHrid).distinct().count()
        ) {
            throw new ValidationDomainException("Duplicate hrid found in plans");
        }

        if (
            spec.getPages() != null &&
            spec.getPages().size() != CollectionUtils.stream(spec.getPages()).map(PageV4::getHrid).distinct().count()
        ) {
            throw new ValidationDomainException("Duplicate hrid found in pages");
        }
    }
}
