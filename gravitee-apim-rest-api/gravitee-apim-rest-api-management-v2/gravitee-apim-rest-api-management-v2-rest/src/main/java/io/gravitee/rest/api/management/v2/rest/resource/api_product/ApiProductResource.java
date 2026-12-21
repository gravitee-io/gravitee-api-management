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
package io.gravitee.rest.api.management.v2.rest.resource.api_product;

import static io.gravitee.apim.core.utils.CollectionUtils.isEmpty;

import io.gravitee.apim.core.api_product.exception.ApiProductNotFoundException;
import io.gravitee.apim.core.api_product.model.ApiProductKindFilter;
import io.gravitee.apim.core.api_product.use_case.DeleteApiProductUseCase;
import io.gravitee.apim.core.api_product.use_case.DeployApiProductUseCase;
import io.gravitee.apim.core.api_product.use_case.GetApiProductFlowsUseCase;
import io.gravitee.apim.core.api_product.use_case.GetApiProductsUseCase;
import io.gravitee.apim.core.api_product.use_case.UpdateApiProductFlowsUseCase;
import io.gravitee.apim.core.api_product.use_case.UpdateApiProductUseCase;
import io.gravitee.apim.core.api_product.use_case.VerifyApiProductDeployUseCase;
import io.gravitee.apim.core.api_product.use_case.VerifyApiProductExistsUseCase;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.rest.api.management.v2.rest.mapper.ApiProductMapper;
import io.gravitee.rest.api.management.v2.rest.model.ApiProductFlows;
import io.gravitee.rest.api.management.v2.rest.model.FlowV4;
import io.gravitee.rest.api.management.v2.rest.model.UpdateApiProduct;
import io.gravitee.rest.api.management.v2.rest.model.VerifyApiProductDeploymentResponse;
import io.gravitee.rest.api.management.v2.rest.resource.AbstractResource;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.rest.annotation.Permission;
import io.gravitee.rest.api.rest.annotation.Permissions;
import io.gravitee.rest.api.service.common.GraviteeContext;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.container.ResourceContext;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.List;
import lombok.CustomLog;

@CustomLog
public class ApiProductResource extends AbstractResource {

    @PathParam("apiProductId")
    private String apiProductId;

    @Inject
    private VerifyApiProductExistsUseCase verifyApiProductExistsUseCase;

    @Inject
    private GetApiProductsUseCase getApiProductByIdUseCase;

    @Inject
    private DeployApiProductUseCase deployApiProductUseCase;

    @Inject
    private DeleteApiProductUseCase deleteApiProductUseCase;

    @Inject
    private UpdateApiProductUseCase updateApiProductUseCase;

    @Inject
    private VerifyApiProductDeployUseCase verifyApiProductDeployUseCase;

    @Inject
    private GetApiProductFlowsUseCase getApiProductFlowsUseCase;

    @Inject
    private UpdateApiProductFlowsUseCase updateApiProductFlowsUseCase;

    @Context
    private ResourceContext resourceContext;

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_PRODUCT_DEFINITION, acls = { RolePermissionAction.READ }) })
    public Response getApiProductById() {
        var executionContext = GraviteeContext.getExecutionContext();
        var input = GetApiProductsUseCase.Input.of(executionContext.getEnvironmentId(), apiProductId, executionContext.getOrganizationId());
        log.debug("Get API Product by id: {}", apiProductId);
        var output = getApiProductByIdUseCase.execute(input);
        var apiProductOpt = output.apiProduct();
        if (apiProductOpt.isEmpty()) {
            log.debug("API Product not found: {}", apiProductId);
            return Response.status(Response.Status.NOT_FOUND).entity("API Product not found").build();
        }
        log.debug("API Product found: {} - {}", apiProductId, apiProductOpt.get().getName());
        return Response.ok(ApiProductMapper.INSTANCE.mapWithResources(apiProductOpt.get())).build();
    }

    @DELETE
    @Permissions({ @Permission(value = RolePermission.API_PRODUCT_DEFINITION, acls = { RolePermissionAction.DELETE }) })
    public Response deleteApiProductById() {
        requireClassicApiProductInCurrentEnvironment();
        AuditInfo audit = getAuditInfo();
        deleteApiProductUseCase.execute(DeleteApiProductUseCase.Input.of(apiProductId, audit));
        return Response.noContent().build();
    }

    @GET
    @Path("/deployments/_verify")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_PRODUCT_DEFINITION, acls = { RolePermissionAction.READ }) })
    public Response verifyApiProductDeployment() {
        verifyApiProductInCurrentEnvironment();
        var executionContext = GraviteeContext.getExecutionContext();
        log.debug("Verify deployment for API Product [{}]", apiProductId);
        var output = verifyApiProductDeployUseCase.execute(new VerifyApiProductDeployUseCase.Input(executionContext.getOrganizationId()));
        return Response.ok(new VerifyApiProductDeploymentResponse().ok(output.ok()).reason(output.reason())).build();
    }

    @POST
    @Path("/deployments")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_PRODUCT_DEFINITION, acls = { RolePermissionAction.UPDATE }) })
    public Response deployApiProduct() {
        requireClassicApiProductInCurrentEnvironment();
        AuditInfo audit = getAuditInfo();
        var input = new DeployApiProductUseCase.Input(apiProductId, audit);
        log.debug("Deploy API Product [{}]", apiProductId);
        var output = deployApiProductUseCase.execute(input);
        log.debug("API Product [{}] deployment triggered", apiProductId);
        return Response.accepted().entity(ApiProductMapper.INSTANCE.mapWithResources(output.apiProduct())).build();
    }

    @PUT
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_PRODUCT_DEFINITION, acls = { RolePermissionAction.UPDATE }) })
    public Response updateApiProductById(@Valid @NotNull UpdateApiProduct updateApiProduct) {
        requireClassicApiProductInCurrentEnvironment();
        AuditInfo audit = getAuditInfo();
        var input = new UpdateApiProductUseCase.Input(apiProductId, ApiProductMapper.INSTANCE.map(updateApiProduct), audit);
        log.debug("Update API Product by id: {}", apiProductId);
        var output = updateApiProductUseCase.execute(input);
        log.debug("API Product updated: {} - {}", apiProductId, output.apiProduct().getName());
        return Response.ok(ApiProductMapper.INSTANCE.mapWithResources(output.apiProduct())).build();
    }

    @GET
    @Path("/flows")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_PRODUCT_DEFINITION, acls = { RolePermissionAction.READ }) })
    public ApiProductFlows getApiProductFlows() {
        requireClassicApiProductInCurrentEnvironment();
        var executionContext = GraviteeContext.getExecutionContext();
        var output = getApiProductFlowsUseCase.execute(
            new GetApiProductFlowsUseCase.Input(executionContext.getEnvironmentId(), apiProductId)
        );
        return ApiProductMapper.INSTANCE.map(output.apiProductFlows());
    }

    @PUT
    @Path("/flows")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_PRODUCT_DEFINITION, acls = { RolePermissionAction.UPDATE }) })
    public ApiProductFlows updateApiProductFlows(@Valid @NotNull ApiProductFlows apiProductFlows) {
        requireClassicApiProductInCurrentEnvironment();
        rejectNativeSteps(apiProductFlows.getFlows());
        var output = updateApiProductFlowsUseCase.execute(
            new UpdateApiProductFlowsUseCase.Input(apiProductId, ApiProductMapper.INSTANCE.map(apiProductFlows), getAuditInfo())
        );
        log.debug("Updated the flows of API Product [{}]", apiProductId);
        return ApiProductMapper.INSTANCE.map(output.apiProductFlows());
    }

    @Path("/apis")
    public ApiProductApisResource getApiProductApisResource() {
        return resourceContext.getResource(ApiProductApisResource.class);
    }

    @Path("/members")
    public ApiProductMembersResource getApiProductMembersResource() {
        requireClassicApiProductInCurrentEnvironment();
        return resourceContext.getResource(ApiProductMembersResource.class);
    }

    @Path("/plans")
    public ApiProductPlansResource getApiProductPlansResource() {
        requireClassicApiProductInCurrentEnvironment();
        return resourceContext.getResource(ApiProductPlansResource.class);
    }

    @Path("/subscriptions")
    public ApiProductSubscriptionsResource getApiProductSubscriptionsResource() {
        requireClassicApiProductInCurrentEnvironment();
        return resourceContext.getResource(ApiProductSubscriptionsResource.class);
    }

    @Path("/notificationSettings")
    public ApiProductNotificationSettingsResource getApiProductNotificationSettingsResource() {
        requireClassicApiProductInCurrentEnvironment();
        return resourceContext.getResource(ApiProductNotificationSettingsResource.class);
    }

    /**
     * The HTTP flow model the product and its plans store has no connect or interact phase, so such steps would be
     * dropped without a word when mapped; they are refused instead, like the publish and subscribe steps the use case
     * refuses.
     */
    static void rejectNativeSteps(List<FlowV4> flows) {
        flows
            .stream()
            .filter(
                flow -> !isEmpty(flow.getEntrypointConnect()) || !isEmpty(flow.getAuthenticatedConnect()) || !isEmpty(flow.getInteract())
            )
            .findFirst()
            .ifPresent(flow -> {
                throw new ValidationDomainException(
                    "Flow '" +
                        flow.getName() +
                        "' has connect or interact steps; API Product flows only run in the request and response phases"
                );
            });
    }

    /** Existence alone, for a read: this surface does not manage every kind, but it may report on them. */
    private void verifyApiProductInCurrentEnvironment() {
        var ctx = GraviteeContext.getExecutionContext();
        verifyApiProductExistsUseCase.execute(new VerifyApiProductExistsUseCase.Input(ctx.getEnvironmentId(), apiProductId));
    }

    /**
     * Refuses an operation on a product this surface does not manage, and on one that is not here at all.
     *
     * <p>A specialized product — an AI workspace — is already hidden from the classic listing, but it stayed
     * reachable by id. Its own surface requires {@code AI_WORKSPACE_*} rights while these endpoints require
     * {@code API_PRODUCT_*}, so a caller holding only the latter could edit or delete it, and could edit the
     * plans that carry its budget.
     *
     * <p>Both answers are 404: an endpoint should no more confirm the existence of a product it cannot manage
     * than of one in another environment. The kind and the environment are two properties of the same stored
     * product, so they are read together — one lookup, not one each.
     */
    private void requireClassicApiProductInCurrentEnvironment() {
        var ctx = GraviteeContext.getExecutionContext();
        verifyApiProductExistsUseCase.execute(
            new VerifyApiProductExistsUseCase.Input(ctx.getEnvironmentId(), apiProductId, ApiProductKindFilter.classicOnly())
        );
    }
}
