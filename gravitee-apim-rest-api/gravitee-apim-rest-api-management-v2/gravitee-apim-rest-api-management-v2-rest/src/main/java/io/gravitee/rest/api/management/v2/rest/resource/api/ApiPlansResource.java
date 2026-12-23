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
package io.gravitee.rest.api.management.v2.rest.resource.api;

import static java.util.Comparator.comparingInt;

import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.integration.domain_service.CertificateOnlyAccessDomainService;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.plan.model.PlanUpdates;
import io.gravitee.apim.core.plan.use_case.CreatePlanUseCase;
import io.gravitee.apim.core.plan.use_case.PatchPlanUseCase;
import io.gravitee.apim.core.plan.use_case.UpdateFederatedPlanUseCase;
import io.gravitee.apim.core.plan.use_case.UpdatePlanUseCase;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.query_service.SubscriptionQueryService;
import io.gravitee.common.http.MediaType;
import io.gravitee.definition.model.v4.ApiType;
import io.gravitee.definition.model.v4.flow.AbstractFlow;
import io.gravitee.definition.model.v4.plan.PlanMode;
import io.gravitee.definition.model.v4.plan.PlanSecurity;
import io.gravitee.node.logging.NodeLoggerFactory;
import io.gravitee.repository.management.model.Group;
import io.gravitee.rest.api.management.v2.rest.mapper.DeletionWarningMapper;
import io.gravitee.rest.api.management.v2.rest.mapper.FlowMapper;
import io.gravitee.rest.api.management.v2.rest.mapper.PlanMapper;
import io.gravitee.rest.api.management.v2.rest.model.CreateGenericPlan;
import io.gravitee.rest.api.management.v2.rest.model.CreatePlanV2;
import io.gravitee.rest.api.management.v2.rest.model.CreatePlanV4;
import io.gravitee.rest.api.management.v2.rest.model.DefinitionVersion;
import io.gravitee.rest.api.management.v2.rest.model.Error;
import io.gravitee.rest.api.management.v2.rest.model.PlanFederated;
import io.gravitee.rest.api.management.v2.rest.model.PlanSecurityType;
import io.gravitee.rest.api.management.v2.rest.model.PlanStatus;
import io.gravitee.rest.api.management.v2.rest.model.PlansResponse;
import io.gravitee.rest.api.management.v2.rest.model.UpdateGenericPlan;
import io.gravitee.rest.api.management.v2.rest.model.UpdatePlanFederated;
import io.gravitee.rest.api.management.v2.rest.model.UpdatePlanV2;
import io.gravitee.rest.api.management.v2.rest.model.UpdatePlanV4;
import io.gravitee.rest.api.management.v2.rest.pagination.PaginationInfo;
import io.gravitee.rest.api.management.v2.rest.resource.AbstractResource;
import io.gravitee.rest.api.management.v2.rest.resource.param.PaginationParam;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.model.v4.nativeapi.NativePlanEntity;
import io.gravitee.rest.api.model.v4.plan.BasePlanEntity;
import io.gravitee.rest.api.model.v4.plan.GenericPlanEntity;
import io.gravitee.rest.api.model.v4.plan.PlanEntity;
import io.gravitee.rest.api.model.v4.plan.PlanQuery;
import io.gravitee.rest.api.rest.annotation.Permission;
import io.gravitee.rest.api.rest.annotation.Permissions;
import io.gravitee.rest.api.service.GroupService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.GroupNotFoundException;
import io.gravitee.rest.api.service.exceptions.PreconditionFailedException;
import io.gravitee.rest.api.service.v4.PlanSearchService;
import io.gravitee.rest.api.service.v4.PlanService;
import jakarta.annotation.Nonnull;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.BeanParam;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;

/**
 * @author Guillaume LAMIRAND (guillaume.lamirand at graviteesource.com)
 * @author GraviteeSource Team
 */
public class ApiPlansResource extends AbstractResource {

    private static final Logger log = NodeLoggerFactory.getLogger(ApiPlansResource.class);
    private static final String FLOW = "flow";

    private static final jakarta.ws.rs.core.MediaType JSON_PATCH_MEDIA_TYPE = new jakarta.ws.rs.core.MediaType(
        "application",
        "json-patch+json"
    );

    private final PlanMapper planMapper = PlanMapper.INSTANCE;
    private final FlowMapper flowMapper = FlowMapper.INSTANCE;

    @Inject
    private PlanService planServiceV4;

    @Inject
    private PatchPlanUseCase patchPlanUseCase;

    @Inject
    private CreatePlanUseCase createPlanUseCase;

    @Inject
    private UpdatePlanUseCase updatePlanUseCase;

    @Inject
    private io.gravitee.rest.api.service.PlanService planServiceV2;

    @Inject
    private PlanSearchService planSearchService;

    @Inject
    private SubscriptionQueryService subscriptionQueryService;

    @Inject
    private UpdateFederatedPlanUseCase updateFederatedPlanUseCase;

    @Inject
    private GroupService groupService;

    @Inject
    private CertificateOnlyAccessDomainService certificateOnlyAccessDomainService;

    @PathParam("apiId")
    private String apiId;

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_PLAN, acls = { RolePermissionAction.READ }) })
    public PlansResponse getApiPlans(
        @QueryParam("statuses") @DefaultValue("PUBLISHED") final Set<PlanStatus> statuses,
        @QueryParam("securities") @Nonnull Set<PlanSecurityType> securities,
        @QueryParam("mode") PlanMode planMode,
        @QueryParam("subscribableBy") String subscribableBy,
        @QueryParam("fields") Set<String> fields,
        @BeanParam @Valid PaginationParam paginationParam
    ) {
        if (fields == null || fields.isEmpty()) {
            fields = Set.of(FLOW);
        }

        var planQuery = PlanQuery.builder()
            .referenceType(GenericPlanEntity.ReferenceType.API)
            .referenceId(apiId)
            .securityType(
                securities
                    .stream()
                    .map(planSecurityType -> io.gravitee.rest.api.model.v4.plan.PlanSecurityType.valueOf(planSecurityType.name()))
                    .collect(Collectors.toList())
            )
            .status(
                statuses
                    .stream()
                    .map(planStatus -> io.gravitee.definition.model.v4.plan.PlanStatus.valueOf(planStatus.name()))
                    .collect(Collectors.toList())
            )
            .mode(planMode);

        boolean withFlow = fields.contains(FLOW);

        Stream<GenericPlanEntity> plansStream = planSearchService
            .search(GraviteeContext.getExecutionContext(), planQuery.build(), getAuthenticatedUser(), isAdmin(), withFlow)
            .stream()
            .sorted(comparingInt(GenericPlanEntity::getOrder))
            .map(this::filterSensitiveData);

        if (subscribableBy != null) {
            var subscriptions = subscriptionQueryService.findActiveByApplicationIdAndApiId(subscribableBy, apiId);
            var subscribedPlans = subscriptions.stream().map(SubscriptionEntity::getPlanId).toList();

            plansStream = plansStream.filter(
                plan ->
                    (plan.getPlanSecurity() == null ||
                        !List.of(
                            io.gravitee.rest.api.model.v4.plan.PlanSecurityType.KEY_LESS.getLabel(),
                            PlanSecurityType.KEY_LESS.getValue()
                        ).contains(plan.getPlanSecurity().getType())) &&
                    (subscribedPlans.isEmpty() || !subscribedPlans.contains(plan.getId()))
            );
        }

        List<GenericPlanEntity> plans = plansStream.toList();
        List<GenericPlanEntity> paginationData = computePaginationData(plans, paginationParam);

        return new PlansResponse()
            .data(planMapper.convert(paginationData).stream().map(this::withCertificateOnlyAccessMark).toList())
            .pagination(PaginationInfo.computePaginationInfo(plans.size(), paginationData.size(), paginationParam))
            .links(computePaginationLinks(plans.size(), paginationParam));
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_PLAN, acls = { RolePermissionAction.CREATE }) })
    public Response createApiPlan(@Valid @NotNull CreateGenericPlan createPlan) {
        if (createPlan.getDefinitionVersion() == DefinitionVersion.V4) {
            var planV4 = (CreatePlanV4) createPlan;
            var executionContext = GraviteeContext.getExecutionContext();
            var userDetails = getAuthenticatedUserDetails();

            var output = createPlanUseCase.execute(
                new CreatePlanUseCase.Input(
                    apiId,
                    api -> planMapper.map(planV4, api),
                    api -> flowMapper.map(planV4.getFlows(), api),
                    AuditInfo.builder()
                        .organizationId(executionContext.getOrganizationId())
                        .environmentId(executionContext.getEnvironmentId())
                        .actor(
                            AuditActor.builder()
                                .userId(userDetails.getUsername())
                                .userSource(userDetails.getSource())
                                .userSourceId(userDetails.getSourceId())
                                .build()
                        )
                        .build()
                )
            );

            return Response.created(this.getLocationHeader(output.id())).entity(planMapper.map(output.plan())).build();
        } else if (createPlan.getDefinitionVersion() == DefinitionVersion.V2) {
            final io.gravitee.rest.api.model.NewPlanEntity newPlanEntity = planMapper.map((CreatePlanV2) createPlan);
            newPlanEntity.setReferenceId(apiId);
            newPlanEntity.setReferenceType(GenericPlanEntity.ReferenceType.API);

            final io.gravitee.rest.api.model.PlanEntity planEntity = planServiceV2.create(
                GraviteeContext.getExecutionContext(),
                newPlanEntity
            );
            return Response.created(this.getLocationHeader(planEntity.getId())).entity(planMapper.map(planEntity)).build();
        }

        return Response.status(Response.Status.BAD_REQUEST).entity(planInvalid()).build();
    }

    @GET
    @Path("/{planId}")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_PLAN, acls = { RolePermissionAction.READ }) })
    public Response getApiPlan(@PathParam("planId") String planId) {
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        final GenericPlanEntity planEntity = planSearchService.findById(executionContext, planId);

        if (planDoesNotBelongToApi(planEntity)) {
            return Response.status(Response.Status.NOT_FOUND).entity(planNotFoundError(planId)).build();
        }

        Response.ResponseBuilder builder = Response.ok(
            withCertificateOnlyAccessMark(planMapper.mapGenericPlan(filterSensitiveData(planEntity)))
        );
        Date updatedAt = resolvePlanUpdatedAt(planEntity);
        return applyCacheHeaders(builder, updatedAt).build();
    }

    private io.gravitee.rest.api.management.v2.rest.model.Plan withCertificateOnlyAccessMark(
        io.gravitee.rest.api.management.v2.rest.model.Plan plan
    ) {
        if (plan.getActualInstance() instanceof PlanFederated federated) {
            certificateOnlyAccessDomainService.notCheckedOnAllBrokers(federated.getId()).ifPresent(federated::setCertificateOnlyAccess);
        }
        return plan;
    }

    private static Date resolvePlanUpdatedAt(GenericPlanEntity planEntity) {
        if (planEntity instanceof BasePlanEntity v4Plan) {
            return v4Plan.getUpdatedAt();
        }
        if (planEntity instanceof io.gravitee.rest.api.model.BasePlanEntity v2Plan) {
            return v2Plan.getUpdatedAt();
        }
        log.warn("Cannot resolve updatedAt for unknown plan entity type: {}", planEntity.getClass());
        return null;
    }

    @PUT
    @Path("/{planId}")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_PLAN, acls = { RolePermissionAction.UPDATE }) })
    public Response updateApiPlan(@PathParam("planId") String planId, @Valid @NotNull UpdateGenericPlan updatePlan) {
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        final GenericPlanEntity planEntity = planSearchService.findById(executionContext, planId);

        if (planDoesNotBelongToApi(planEntity)) {
            return Response.status(Response.Status.NOT_FOUND).entity(planNotFoundError(planId)).build();
        }

        return switch (updatePlan.getDefinitionVersion()) {
            case V4 -> {
                if (planEntity instanceof BasePlanEntity storedPlan) {
                    var updatePlanV4 = (UpdatePlanV4) updatePlan;
                    var userDetails = getAuthenticatedUserDetails();
                    var updatePlanEntity = planMapper.mapToPlanUpdates(updatePlanV4);
                    updatePlanEntity.setId(planId);
                    boolean readsFullPlan = canReadFullApiPlan(apiId);
                    if (readsFullPlan) {
                        validateExcludedGroups(updatePlanV4.getExcludedGroups(), executionContext.getEnvironmentId());
                    } else {
                        keepFieldsLeftOutOfSummary(updatePlanEntity, storedPlan);
                    }

                    var output = updatePlanUseCase.execute(
                        new UpdatePlanUseCase.Input(
                            updatePlanEntity,
                            api -> readsFullPlan ? flowMapper.map(updatePlanV4.getFlows(), api) : storedFlows(storedPlan),
                            apiId,
                            AuditInfo.builder()
                                .organizationId(executionContext.getOrganizationId())
                                .environmentId(executionContext.getEnvironmentId())
                                .actor(
                                    AuditActor.builder()
                                        .userId(userDetails.getUsername())
                                        .userSource(userDetails.getSource())
                                        .userSourceId(userDetails.getSourceId())
                                        .build()
                                )
                                .build()
                        )
                    );

                    yield Response.ok(responseBody(output.updated(), planMapper::map)).build();
                } else {
                    yield Response.status(Response.Status.BAD_REQUEST).entity(planInvalid(planId)).build();
                }
            }
            case FEDERATED -> {
                var toUpdate = planMapper.map((UpdatePlanFederated) updatePlan);
                toUpdate.setId(planId);
                if (!canReadFullApiPlan(apiId)) {
                    keepFieldsLeftOutOfSummary(toUpdate, planEntity);
                }

                var result = updateFederatedPlanUseCase.execute(new UpdateFederatedPlanUseCase.Input(toUpdate, getAuditInfo()));

                yield Response.ok(planMapper.mapFederated(result.updated())).build();
            }
            case V2 -> {
                if (planEntity instanceof io.gravitee.rest.api.model.PlanEntity storedPlan) {
                    final io.gravitee.rest.api.model.UpdatePlanEntity updatePlanEntity = planMapper.map((UpdatePlanV2) updatePlan);
                    updatePlanEntity.setId(planId);
                    if (!canReadFullApiPlan(apiId)) {
                        updatePlanEntity.keepGatewayDetailsOf(storedPlan);
                    }
                    io.gravitee.rest.api.model.PlanEntity responseEntity = planServiceV2.update(executionContext, updatePlanEntity);
                    yield Response.ok(responseBody(responseEntity, planMapper::map)).build();
                } else {
                    yield Response.status(Response.Status.BAD_REQUEST).entity(planInvalid(planId)).build();
                }
            }
            default -> Response.status(Response.Status.BAD_REQUEST).entity(planInvalid(planId)).build();
        };
    }

    @PATCH
    @Path("/{planId}")
    @Consumes({ MediaType.APPLICATION_JSON, "application/merge-patch+json", "application/json-patch+json" })
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_PLAN, acls = { RolePermissionAction.UPDATE }) })
    public Response patchApiPlan(
        @PathParam("planId") String planId,
        @QueryParam("dryRun") @DefaultValue("false") boolean dryRun,
        @Context HttpHeaders headers,
        String body
    ) {
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        final GenericPlanEntity planEntity = planSearchService.findById(executionContext, planId);

        if (planDoesNotBelongToApi(planEntity)) {
            return Response.status(Response.Status.NOT_FOUND).entity(planNotFoundError(planId)).build();
        }

        Date precondition = resolvePlanUpdatedAt(planEntity);
        if (precondition != null) {
            evaluateIfMatchStrictly(headers, Long.toString(precondition.getTime()));
        } else {
            String ifMatch = headers.getHeaderString(HttpHeaders.IF_MATCH);
            if (ifMatch != null && !ifMatch.isEmpty() && !"*".equals(ifMatch)) {
                throw new PreconditionFailedException();
            }
        }

        var plan = patchPlanUseCase
            .execute(
                PatchPlanUseCase.Input.builder()
                    .apiId(apiId)
                    .planId(planId)
                    .patchType(resolvePatchType(headers))
                    .patchBody(body)
                    .dryRun(dryRun)
                    .auditInfo(getAuditInfo())
                    .withoutPlanGatewayDetails(!canReadFullApiPlan(apiId))
                    .build()
            )
            .plan();

        var updatedAt = plan.getUpdatedAt();
        return applyCacheHeaders(
            Response.ok(responseBody(plan, planMapper::map)),
            updatedAt == null ? null : Date.from(updatedAt.toInstant())
        ).build();
    }

    private PatchPlanUseCase.PatchType resolvePatchType(HttpHeaders headers) {
        var contentType = headers.getMediaType();
        return contentType != null && JSON_PATCH_MEDIA_TYPE.isCompatible(contentType)
            ? PatchPlanUseCase.PatchType.JSON_PATCH
            : PatchPlanUseCase.PatchType.MERGE_PATCH;
    }

    private boolean planDoesNotBelongToApi(GenericPlanEntity planEntity) {
        return (
            !GenericPlanEntity.ReferenceType.API.equals(planEntity.getReferenceType()) ||
            !Objects.equals(apiId, planEntity.getReferenceId())
        );
    }

    @DELETE
    @Path("/{planId}")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_PLAN, acls = { RolePermissionAction.DELETE }) })
    public Response deleteApiPlan(@PathParam("planId") String planId, @QueryParam("acknowledged") boolean acknowledged) {
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        final GenericPlanEntity planEntity = planSearchService.findById(executionContext, planId);

        if (planDoesNotBelongToApi(planEntity)) {
            return Response.status(Response.Status.NOT_FOUND).entity(planNotFoundError(planId)).build();
        }

        return DeletionWarningMapper.answer(planServiceV4.delete(executionContext, planId, acknowledged));
    }

    @POST
    @Path("/{planId}/_close")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_PLAN, acls = { RolePermissionAction.UPDATE }) })
    public Response closeApiPlan(@PathParam("planId") String planId) {
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        final GenericPlanEntity planEntity = planSearchService.findById(executionContext, planId);

        if (planDoesNotBelongToApi(planEntity)) {
            return Response.status(Response.Status.NOT_FOUND).entity(planNotFoundError(planId)).build();
        }

        return Response.ok(planMapper.mapGenericPlan(filterSensitiveData(planServiceV4.close(executionContext, planId)))).build();
    }

    @POST
    @Path("/{planId}/_publish")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_PLAN, acls = { RolePermissionAction.UPDATE }) })
    public Response publishApiPlan(@PathParam("planId") String planId) {
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        final GenericPlanEntity planEntity = planSearchService.findById(executionContext, planId);

        if (planDoesNotBelongToApi(planEntity)) {
            return Response.status(Response.Status.NOT_FOUND).entity(planNotFoundError(planId)).build();
        }

        if (planEntity.getDefinitionVersion() == io.gravitee.definition.model.DefinitionVersion.V4) {
            return Response.ok(responseBody(planServiceV4.publish(executionContext, planId), planMapper::mapToPlanV4)).build();
        }

        return Response.ok(responseBody(planServiceV2.publish(executionContext, planId), planMapper::map)).build();
    }

    @POST
    @Path("/{planId}/_deprecate")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_PLAN, acls = { RolePermissionAction.UPDATE }) })
    public Response deprecateApiPlan(@PathParam("planId") String planId) {
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        final GenericPlanEntity planEntity = planSearchService.findById(executionContext, planId);

        if (planDoesNotBelongToApi(planEntity)) {
            return Response.status(Response.Status.NOT_FOUND).entity(planNotFoundError(planId)).build();
        }

        if (planEntity.getDefinitionVersion() == io.gravitee.definition.model.DefinitionVersion.V4) {
            return Response.ok(responseBody(planServiceV4.deprecate(executionContext, planId), planMapper::mapToPlanV4)).build();
        }

        return Response.ok(responseBody(planServiceV2.deprecate(executionContext, planId), planMapper::map)).build();
    }

    private GenericPlanEntity filterSensitiveData(GenericPlanEntity entity) {
        return canReadFullApiPlan(apiId) ? entity : planSummary(entity);
    }

    private <T extends GenericPlanEntity> Object responseBody(T plan, Function<T, ?> fullPlanMapping) {
        return canReadFullApiPlan(apiId) ? fullPlanMapping.apply(plan) : planMapper.mapGenericPlan(planSummary(plan));
    }

    private static GenericPlanEntity planSummary(GenericPlanEntity entity) {
        if (entity instanceof io.gravitee.rest.api.model.PlanEntity v2Plan) {
            return v2PlanSummary(v2Plan);
        }
        return v4PlanSummary(entity);
    }

    private static io.gravitee.rest.api.model.PlanEntity v2PlanSummary(io.gravitee.rest.api.model.PlanEntity entity) {
        return io.gravitee.rest.api.model.PlanEntity.builder()
            .id(entity.getId())
            .definitionVersion(entity.getDefinitionVersion())
            .characteristics(entity.getCharacteristics())
            .name(entity.getName())
            .description(entity.getDescription())
            .order(entity.getOrder())
            .security(entity.getSecurity())
            .type(entity.getType())
            .validation(entity.getValidation())
            .commentRequired(entity.isCommentRequired())
            .commentMessage(entity.getCommentMessage())
            .generalConditions(entity.getGeneralConditions())
            .status(entity.getStatus())
            .api(entity.getApi())
            .referenceId(entity.getReferenceId())
            .referenceType(entity.getReferenceType())
            .build();
    }

    private static BasePlanEntity v4PlanSummary(GenericPlanEntity entity) {
        BasePlanEntity summary = isNativePlan(entity) ? new NativePlanEntity() : new PlanEntity();

        summary.setId(entity.getId());
        summary.setDefinitionVersion(entity.getDefinitionVersion());
        summary.setCharacteristics(entity.getCharacteristics());
        summary.setName(entity.getName());
        summary.setDescription(entity.getDescription());
        summary.setOrder(entity.getOrder());
        summary.setMode(entity.getPlanMode());
        summary.setSecurity(securityTypeOnly(entity.getPlanSecurity()));
        summary.setType(entity.getPlanType());
        summary.setValidation(entity.getPlanValidation());
        summary.setCommentRequired(entity.isCommentRequired());
        summary.setCommentMessage(entity.getCommentMessage());
        summary.setGeneralConditions(entity.getGeneralConditions());
        summary.setStatus(entity.getPlanStatus());
        summary.setReferenceId(entity.getReferenceId());
        summary.setReferenceType(entity.getReferenceType());

        return summary;
    }

    private static boolean isNativePlan(GenericPlanEntity entity) {
        return entity instanceof NativePlanEntity || (entity instanceof Plan plan && plan.getApiType() == ApiType.NATIVE);
    }

    private static PlanSecurity securityTypeOnly(PlanSecurity security) {
        return security == null ? null : PlanSecurity.builder().type(security.getType()).build();
    }

    private static void keepFieldsLeftOutOfSummary(PlanUpdates planUpdates, BasePlanEntity storedPlan) {
        planUpdates.setSecurityConfiguration(storedPlan.getSecurity() == null ? null : storedPlan.getSecurity().getConfiguration());
        planUpdates.setSelectionRule(storedPlan.getSelectionRule());
        planUpdates.setTags(storedPlan.getTags());
        planUpdates.setExcludedGroups(storedPlan.getExcludedGroups());
        if (storedPlan instanceof NativePlanEntity nativePlan) {
            planUpdates.setBootstrapPort(nativePlan.getBootstrapPort());
            planUpdates.setBrokerRangeStart(nativePlan.getBrokerRangeStart());
            planUpdates.setBrokerRangeEnd(nativePlan.getBrokerRangeEnd());
        }
    }

    /**
     * Takes the gateway details of a federated plan (security configuration and excluded groups) from the stored plan, like
     * {@link #keepFieldsLeftOutOfSummary(PlanUpdates, BasePlanEntity)} for the other plans.
     */
    private static void keepFieldsLeftOutOfSummary(Plan federatedPlan, GenericPlanEntity storedPlan) {
        federatedPlan.setExcludedGroups(storedPlan.getExcludedGroups());
        var definition = federatedPlan.getFederatedPlanDefinition();
        if (definition != null && definition.getSecurity() != null) {
            definition
                .getSecurity()
                .setConfiguration(storedPlan.getPlanSecurity() != null ? storedPlan.getPlanSecurity().getConfiguration() : null);
        }
    }

    private static List<? extends AbstractFlow> storedFlows(BasePlanEntity storedPlan) {
        if (storedPlan instanceof NativePlanEntity nativePlan) {
            return nativePlan.getFlows();
        }
        return ((PlanEntity) storedPlan).getFlows();
    }

    private Error planNotFoundError(String plan) {
        return new Error()
            .httpStatus(Response.Status.NOT_FOUND.getStatusCode())
            .message("Plan [" + plan + "] cannot be found.")
            .putParametersItem("plan", plan)
            .technicalCode("plan.notFound");
    }

    private Error planInvalid() {
        return new Error()
            .httpStatus(Response.Status.BAD_REQUEST.getStatusCode())
            .message("Plan is not valid.")
            .technicalCode("plan.invalid");
    }

    private Error planInvalid(String plan) {
        return new Error()
            .httpStatus(Response.Status.BAD_REQUEST.getStatusCode())
            .message("Plan [" + plan + "] is not valid.")
            .putParametersItem("plan", plan)
            .technicalCode("plan.invalid");
    }

    private void validateExcludedGroups(List<String> excludedGroups, String environmentId) {
        var envGroupsIds = groupService.findAllByEnvironment(environmentId).stream().map(Group::getId).collect(Collectors.toSet());
        if (excludedGroups != null && !excludedGroups.isEmpty()) {
            excludedGroups.forEach(excludedGroupId -> {
                if (!envGroupsIds.contains(excludedGroupId)) {
                    throw new GroupNotFoundException(excludedGroupId);
                }
            });
        }
    }
}
