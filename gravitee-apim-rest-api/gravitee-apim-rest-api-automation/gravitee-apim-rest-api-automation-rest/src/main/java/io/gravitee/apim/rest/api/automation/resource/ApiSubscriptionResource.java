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

import io.gravitee.apim.core.application.crud_service.ApplicationCrudService;
import io.gravitee.apim.core.plan.crud_service.PlanCrudService;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.subscription.crud_service.SubscriptionCrudService;
import io.gravitee.apim.core.subscription.model.SubscriptionConfiguration;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.use_case.DeleteSubscriptionSpecUseCase;
import io.gravitee.apim.rest.api.automation.exception.HRIDNotFoundException;
import io.gravitee.apim.rest.api.automation.helpers.ApiIdResolver;
import io.gravitee.apim.rest.api.automation.mapper.SubscriptionMapper;
import io.gravitee.apim.rest.api.automation.model.Errors;
import io.gravitee.apim.rest.api.automation.model.SubscriptionConsumerConfiguration;
import io.gravitee.apim.rest.api.automation.model.SubscriptionState;
import io.gravitee.common.http.MediaType;
import io.gravitee.rest.api.model.BaseApplicationEntity;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.rest.annotation.Permission;
import io.gravitee.rest.api.rest.annotation.Permissions;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.common.HRIDToUUID;
import io.gravitee.rest.api.service.exceptions.ApiNotFoundException;
import io.gravitee.rest.api.service.exceptions.SubscriptionNotFoundException;
import io.gravitee.rest.api.service.v4.ApiSearchService;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.Response;
import lombok.CustomLog;

/**
 * @author Kamiel Ahmadpour (kamiel.ahmadpour at graviteesource.com)
 * @author GraviteeSource Team
 */
@CustomLog
public class ApiSubscriptionResource extends AbstractResource {

    @Inject
    private SubscriptionCrudService subscriptionCrudService;

    @Inject
    private DeleteSubscriptionSpecUseCase deleteSubscriptionSpecUseCase;

    @Inject
    private ApplicationCrudService applicationCrudService;

    @Inject
    private PlanCrudService planCrudService;

    @Inject
    private ApiSearchService apiSearchService;

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @Consumes(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_SUBSCRIPTION, acls = { RolePermissionAction.READ }) })
    public Response getSubscriptionByHRID(
        @PathParam("apiHrid") String apiHrid,
        @PathParam("hrid") String hrid,
        @QueryParam("hridContainsUUID") boolean hridContainsUUID,
        @Context ContainerRequestContext requestContext
    ) {
        var executionContext = GraviteeContext.getExecutionContext();
        var apiId = ApiIdResolver.authorizedApiId(requestContext);
        mustBeAnApiOfTheEnvironment(executionContext, apiHrid, apiId);
        try {
            String subscriptionId = hridContainsUUID
                ? hrid
                : HRIDToUUID.subscription().context(executionContext).api(apiHrid).subscription(hrid).id();
            return Response.ok(storedState(executionContext, apiHrid, apiId, subscriptionId, hridContainsUUID ? null : hrid, null)).build();
        } catch (SubscriptionNotFoundException e) {
            log.debug("Subscription not found for hrid: {}, apiHrid {}, operation: get", hrid, apiHrid);
            throw new HRIDNotFoundException(hrid);
        }
    }

    /**
     * The subscription as APIM stores it: what a GET answers, and what a PUT answers after its import, with the import's errors.
     * The hrid is null for a subscription addressed by its UUID.
     *
     * @throws SubscriptionNotFoundException when the subscription is not one of the API's
     */
    SubscriptionState storedState(
        ExecutionContext executionContext,
        String apiHrid,
        String apiId,
        String subscriptionId,
        String hrid,
        Errors errors
    ) {
        SubscriptionEntity subscriptionEntity = subscriptionCrudService.get(subscriptionId);
        if (!apiId.equals(subscriptionEntity.getReferenceId())) {
            throw new SubscriptionNotFoundException(subscriptionId);
        }

        SubscriptionState subscriptionState = new SubscriptionState(
            subscriptionId,
            executionContext.getEnvironmentId(),
            executionContext.getOrganizationId(),
            errors,
            apiHrid,
            subscriptionEntity.getStartingAt().toOffsetDateTime()
        );
        subscriptionState.setHrid(hrid);

        BaseApplicationEntity application = applicationCrudService.findById(
            subscriptionEntity.getApplicationId(),
            executionContext.getEnvironmentId()
        );
        subscriptionState.setApplicationHrid(application.getHrid());

        Plan plan = planCrudService.getById(subscriptionEntity.getPlanId());
        subscriptionState.setPlanHrid(plan.getHrid());

        subscriptionState.setEndingAt(
            subscriptionEntity.getEndingAt() != null ? subscriptionEntity.getEndingAt().toOffsetDateTime() : null
        );
        subscriptionState.setMetadata(subscriptionEntity.getMetadata());
        subscriptionState.setConsumerConfiguration(
            SubscriptionMapper.INSTANCE.toSubscriptionConsumerConfiguration(subscriptionEntity.getConfiguration())
        );
        return subscriptionState;
    }

    @DELETE
    @Permissions({ @Permission(value = RolePermission.API_SUBSCRIPTION, acls = RolePermissionAction.DELETE) })
    public Response deleteSubscriptionByHrid(
        @PathParam("apiHrid") String apiHrid,
        @PathParam("hrid") String hrid,
        @QueryParam("hridContainsUUID") boolean hridContainsUUID,
        @Context ContainerRequestContext requestContext
    ) {
        var executionContext = GraviteeContext.getExecutionContext();
        var apiId = ApiIdResolver.authorizedApiId(requestContext);
        mustBeAnApiOfTheEnvironment(executionContext, apiHrid, apiId);
        try {
            String subscriptionId = hridContainsUUID
                ? hrid
                : HRIDToUUID.subscription().context(executionContext).api(apiHrid).subscription(hrid).id();
            var userDetails = getAuthenticatedUserDetails();

            deleteSubscriptionSpecUseCase.execute(
                new DeleteSubscriptionSpecUseCase.Input(buildAuditInfo(executionContext, userDetails), apiId, subscriptionId)
            );
        } catch (SubscriptionNotFoundException e) {
            log.debug("Subscription not found for hrid: {}, apiHrid {}, operation: delete", hrid, apiHrid);
            throw new HRIDNotFoundException(hrid);
        }
        return Response.noContent().build();
    }

    private void mustBeAnApiOfTheEnvironment(ExecutionContext executionContext, String apiHrid, String apiId) {
        try {
            apiSearchService.findRepositoryApiById(executionContext, apiId);
        } catch (ApiNotFoundException e) {
            throw new HRIDNotFoundException(apiHrid);
        }
    }
}
