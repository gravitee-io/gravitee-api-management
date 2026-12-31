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

import static java.lang.String.format;

import io.gravitee.apim.core.api_key.use_case.RevokeApiSubscriptionApiKeyUseCase;
import io.gravitee.apim.core.application_certificate.domain_service.FederatedMtlsCertificateRulesDomainService;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.federated_subscription_status.use_case.DismissUpgradeFlagUseCase;
import io.gravitee.apim.core.federated_subscription_status.use_case.GetFederatedSubscriptionAccessUseCase;
import io.gravitee.apim.core.federated_subscription_status.use_case.RecreateFederatedAccessUseCase;
import io.gravitee.apim.core.federated_subscription_status.use_case.ReleaseFederatedAccessUseCase;
import io.gravitee.apim.core.integration.domain_service.CertificateOnlyAccessDomainService;
import io.gravitee.apim.core.subscription.crud_service.SubscriptionCrudService;
import io.gravitee.apim.core.subscription.exception.FederatedMtlsApprovalHeldException;
import io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata;
import io.gravitee.apim.core.subscription.model.SubscriptionReferenceType;
import io.gravitee.apim.core.subscription.model.crd.SubscriptionCRDSpec;
import io.gravitee.apim.core.subscription.query_service.SubscriptionQueryService;
import io.gravitee.apim.core.subscription.use_case.AcceptSubscriptionUseCase;
import io.gravitee.apim.core.subscription.use_case.CloseInGraviteeOnlyUseCase;
import io.gravitee.apim.core.subscription.use_case.CloseSubscriptionUseCase;
import io.gravitee.apim.core.subscription.use_case.DeleteSubscriptionSpecUseCase;
import io.gravitee.apim.core.subscription.use_case.ImportSubscriptionCRDUseCase;
import io.gravitee.apim.core.subscription.use_case.RejectSubscriptionUseCase;
import io.gravitee.common.data.domain.Page;
import io.gravitee.common.http.MediaType;
import io.gravitee.rest.api.management.v2.rest.mapper.*;
import io.gravitee.rest.api.management.v2.rest.mapper.DeletionWarningMapper;
import io.gravitee.rest.api.management.v2.rest.mapper.FederatedSubscriptionAccessMapper;
import io.gravitee.rest.api.management.v2.rest.model.*;
import io.gravitee.rest.api.management.v2.rest.model.DismissUpgradeFlag;
import io.gravitee.rest.api.management.v2.rest.model.Error;
import io.gravitee.rest.api.management.v2.rest.pagination.PaginationInfo;
import io.gravitee.rest.api.management.v2.rest.resource.AbstractResource;
import io.gravitee.rest.api.management.v2.rest.resource.param.PaginationParam;
import io.gravitee.rest.api.model.ApiKeyEntity;
import io.gravitee.rest.api.model.ApplicationEntity;
import io.gravitee.rest.api.model.NewSubscriptionEntity;
import io.gravitee.rest.api.model.SubscriptionEntity;
import io.gravitee.rest.api.model.TransferSubscriptionEntity;
import io.gravitee.rest.api.model.UpdateSubscriptionEntity;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.parameters.ParameterReferenceType;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.model.subscription.SubscriptionMetadataQuery;
import io.gravitee.rest.api.model.subscription.SubscriptionQuery;
import io.gravitee.rest.api.rest.annotation.Permission;
import io.gravitee.rest.api.rest.annotation.Permissions;
import io.gravitee.rest.api.service.ApiKeyService;
import io.gravitee.rest.api.service.ApplicationService;
import io.gravitee.rest.api.service.ParameterService;
import io.gravitee.rest.api.service.SubscriptionService;
import io.gravitee.rest.api.service.UserService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.ForbiddenAccessException;
import io.gravitee.rest.api.service.exceptions.InvalidApplicationApiKeyModeException;
import io.gravitee.rest.api.service.exceptions.PlanNotFoundException;
import io.gravitee.rest.api.service.v4.PlanSearchService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.BeanParam;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.CustomLog;
import org.apache.commons.lang3.StringUtils;

/**
 * @author Jeoffrey HAEYAERT (jeoffrey.haeyaert at graviteesource.com)
 * @author GraviteeSource Team
 */
@CustomLog
public class ApiSubscriptionsResource extends AbstractResource {

    private final SubscriptionMapper subscriptionMapper = SubscriptionMapper.INSTANCE;
    private final PageMapper pageMapper = PageMapper.INSTANCE;
    private final PlanMapper planMapper = PlanMapper.INSTANCE;

    private final ApiMapper apiMapper = ApiMapper.INSTANCE;
    private final ApplicationMapper applicationMapper = ApplicationMapper.INSTANCE;
    private final UserMapper userMapper = UserMapper.INSTANCE;
    private static final String EXPAND_API = "api";
    private static final String EXPAND_PLAN = "plan";
    private static final String EXPAND_APPLICATION = "application";
    private static final String EXPAND_SUBSCRIBED_BY = "subscribedBy";

    @Inject
    private CloseSubscriptionUseCase closeSubscriptionUsecase;

    @Inject
    private CloseInGraviteeOnlyUseCase closeInGraviteeOnlyUseCase;

    @Inject
    private DismissUpgradeFlagUseCase dismissUpgradeFlagUseCase;

    @Inject
    private ReleaseFederatedAccessUseCase releaseFederatedAccessUseCase;

    @Inject
    private GetFederatedSubscriptionAccessUseCase getFederatedSubscriptionAccessUseCase;

    @Inject
    private RecreateFederatedAccessUseCase recreateFederatedAccessUseCase;

    @Inject
    private AcceptSubscriptionUseCase acceptSubscriptionUsecase;

    @Inject
    private RejectSubscriptionUseCase rejectSubscriptionUseCase;

    @Inject
    private RevokeApiSubscriptionApiKeyUseCase revokeApiSubscriptionApiKeyUsecase;

    @Inject
    private SubscriptionService subscriptionService;

    @Inject
    private PlanSearchService planSearchService;

    @Inject
    private ApplicationService applicationService;

    @Inject
    private ParameterService parameterService;

    @Inject
    private ApiKeyService apiKeyService;

    @Inject
    private UserService userService;

    @Inject
    private SecurityContext securityContext;

    @Inject
    private ImportSubscriptionCRDUseCase importSubscriptionCRDUseCase;

    @Inject
    private SubscriptionQueryService subscriptionQueryService;

    @Inject
    private DeleteSubscriptionSpecUseCase deleteSubscriptionSpecUseCase;

    @Inject
    private FederatedMtlsCertificateRulesDomainService federatedMtlsCertificateRulesDomainService;

    @Inject
    private CertificateOnlyAccessDomainService certificateOnlyAccessDomainService;

    @Inject
    private SubscriptionCrudService subscriptionCrudService;

    @PathParam("apiId")
    private String apiId;

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_SUBSCRIPTION, acls = { RolePermissionAction.READ }) })
    public SubscriptionsResponse getApiSubscriptions(
        @QueryParam("applicationIds") Set<String> applicationIds,
        @QueryParam("planIds") Set<String> planIds,
        @QueryParam("statuses") @DefaultValue("ACCEPTED") Set<SubscriptionStatus> statuses,
        @QueryParam("apiKey") String apiKey,
        @QueryParam("expands") Set<String> expands,
        @BeanParam @Valid PaginationParam paginationParam
    ) {
        requireCanManageApi(apiId);
        final Page<SubscriptionEntity> subscriptionPage = getSubscriptionEntityPage(
            applicationIds,
            planIds,
            statuses,
            apiKey,
            paginationParam,
            GraviteeContext.getExecutionContext()
        );

        final List<Subscription> subscriptions = subscriptionMapper.mapToList(subscriptionPage.getContent());
        showFederatedAccess(subscriptions, subscriptionPage.getContent());
        subscriptions.forEach(this::showApprovalHold);
        expandData(subscriptions, expands);

        long totalCount = subscriptionPage.getTotalElements();
        Integer pageItemsCount = Math.toIntExact(subscriptionPage.getPageElements());
        return new SubscriptionsResponse()
            .data(subscriptions)
            .pagination(PaginationInfo.computePaginationInfo(totalCount, pageItemsCount, paginationParam))
            .links(computePaginationLinks(totalCount, paginationParam));
    }

    @GET
    @Path("/_export")
    @Produces("text/csv")
    @Permissions({ @Permission(value = RolePermission.API_SUBSCRIPTION, acls = RolePermissionAction.READ) })
    public Response exportApiSubscriptions(
        @QueryParam("applicationIds") Set<String> applicationIds,
        @QueryParam("planIds") Set<String> planIds,
        @QueryParam("statuses") @DefaultValue("ACCEPTED") Set<SubscriptionStatus> statuses,
        @QueryParam("apiKey") String apiKey,
        @BeanParam @Valid PaginationParam paginationParam
    ) {
        requireCanManageApi(apiId);
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        final Page<SubscriptionEntity> subscriptionPage = getSubscriptionEntityPage(
            applicationIds,
            planIds,
            statuses,
            apiKey,
            paginationParam,
            executionContext
        );

        final Map<String, Map<String, Object>> metadata;

        if (subscriptionPage.getPageElements() > 0) {
            final SubscriptionMetadataQuery subscriptionMetadataQuery = new SubscriptionMetadataQuery(
                executionContext.getOrganizationId(),
                executionContext.getEnvironmentId(),
                subscriptionPage.getContent()
            )
                .withApis(true)
                .withApplications(true)
                .withPlans(true);

            metadata = subscriptionService.getMetadata(executionContext, subscriptionMetadataQuery).toMap();
        } else {
            metadata = new HashMap<>();
        }

        return Response.ok(subscriptionService.exportAsCsv(subscriptionPage.getContent(), metadata))
            .header(
                HttpHeaders.CONTENT_DISPOSITION,
                format("attachment;filename=subscriptions-%s-%s.csv", apiId, System.currentTimeMillis())
            )
            .build();
    }

    @POST
    @Path("/{subscriptionId}/_resumeFailure")
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(
        summary = "Resume the failed subscription",
        description = "User must have the APPLICATION_SUBSCRIPTION[UPDATE] permission to use this service"
    )
    @ApiResponse(
        responseCode = "200",
        description = "Subscription successfully resumed",
        content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = Subscription.class))
    )
    @ApiResponse(responseCode = "400", description = "Status changes not authorized")
    @ApiResponse(responseCode = "404", description = "API subscription does not exist")
    @ApiResponse(responseCode = "500", description = "Internal server error")
    @Permissions({ @Permission(value = RolePermission.API_SUBSCRIPTION, acls = { RolePermissionAction.UPDATE }) })
    public Response resumeFailedSubscription(@PathParam("subscriptionId") String subscriptionId) {
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        SubscriptionEntity subscriptionEntity = subscriptionService.findById(subscriptionId);

        if (!isSubscriptionOfApi(subscriptionEntity)) {
            return Response.status(Response.Status.NOT_FOUND).entity(subscriptionNotFoundError(subscriptionId)).build();
        }

        SubscriptionEntity updatedSubscriptionEntity = subscriptionService.resumeFailed(executionContext, subscriptionId);
        return Response.ok(subscriptionMapper.map(updatedSubscriptionEntity)).build();
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_SUBSCRIPTION, acls = { RolePermissionAction.CREATE }) })
    public Response createApiSubscription(@Valid @NotNull CreateSubscription createSubscription) {
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();

        if (
            StringUtils.isNotEmpty(createSubscription.getCustomApiKey()) &&
            !parameterService.findAsBoolean(executionContext, Key.PLAN_SECURITY_APIKEY_CUSTOM_ALLOWED, ParameterReferenceType.ENVIRONMENT)
        ) {
            return Response.status(Response.Status.BAD_REQUEST)
                .entity(subscriptionInvalid("You are not allowed to provide a custom API Key"))
                .build();
        }

        if (!apiId.equals(planSearchService.findById(executionContext, createSubscription.getPlanId()).getReferenceId())) {
            throw new PlanNotFoundException(createSubscription.getPlanId());
        }
        if (
            !hasPermission(
                executionContext,
                RolePermission.APPLICATION_SUBSCRIPTION,
                createSubscription.getApplicationId(),
                RolePermissionAction.CREATE
            )
        ) {
            throw new ForbiddenAccessException();
        }

        final NewSubscriptionEntity newSubscriptionEntity = subscriptionMapper.map(createSubscription);
        SubscriptionEntity created = subscriptionService.create(
            executionContext,
            newSubscriptionEntity,
            createSubscription.getCustomApiKey()
        );
        var subscription = subscriptionMapper.map(created);

        if (created.getStatus() == io.gravitee.rest.api.model.SubscriptionStatus.PENDING) {
            var result = acceptSubscriptionUsecase.execute(
                AcceptSubscriptionUseCase.Input.builder()
                    .referenceId(apiId)
                    .referenceType(SubscriptionReferenceType.API)
                    .subscriptionId(created.getId())
                    .auditInfo(getAuditInfo())
                    .customKey(getCustomApiKey(createSubscription))
                    .build()
            );
            subscription = subscriptionMapper.map(result.subscription());
        }

        return Response.created(this.getLocationHeader(created.getId())).entity(subscription).build();
    }

    @POST
    @Path("_verify")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_SUBSCRIPTION, acls = RolePermissionAction.CREATE) })
    public Response verifyCreateApiSubscription(@Valid @NotNull VerifySubscription verifySubscriptionSubscription) {
        boolean canCreate = apiKeyService.canCreate(
            GraviteeContext.getExecutionContext(),
            verifySubscriptionSubscription.getApiKey(),
            apiId,
            SubscriptionReferenceType.API.name(),
            verifySubscriptionSubscription.getApplicationId()
        );
        return Response.ok(new VerifySubscriptionResponse().ok(canCreate)).build();
    }

    private Page<SubscriptionEntity> getSubscriptionEntityPage(
        Set<String> applicationIds,
        Set<String> planIds,
        Set<SubscriptionStatus> statuses,
        String apiKey,
        PaginationParam paginationParam,
        ExecutionContext executionContext
    ) {
        final SubscriptionQuery subscriptionQuery = SubscriptionQuery.builder()
            .apis(List.of(apiId))
            .applications(applicationIds)
            .plans(planIds)
            .statuses(subscriptionMapper.mapToStatusSet(statuses))
            .apiKey(apiKey)
            .build();

        return subscriptionService.search(executionContext, subscriptionQuery, paginationParam.toPageable(), false, false);
    }

    @GET
    @Path("/{subscriptionId}")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_SUBSCRIPTION, acls = { RolePermissionAction.READ }) })
    public Response getApiSubscription(@PathParam("subscriptionId") String subscriptionId, @QueryParam("expands") Set<String> expands) {
        requireCanManageApi(apiId);
        final SubscriptionEntity subscriptionEntity = subscriptionService.findById(subscriptionId);

        if (!apiId.equals(subscriptionEntity.getReferenceId())) {
            return Response.status(Response.Status.NOT_FOUND).entity(subscriptionNotFoundError(subscriptionId)).build();
        }

        final Subscription subscription = subscriptionMapper.map(subscriptionEntity);
        subscription.setCertificateFlag(certificateFlag(subscription, subscriptionEntity));
        showFederatedAccess(List.of(subscription), List.of(subscriptionEntity));
        showApprovalHold(subscription);
        showApprovalBrokers(subscription);
        expandData(subscription, expands);

        return Response.ok(subscription).build();
    }

    /** A read that fails shows the subscriptions without their federated access, and says so. */
    private void showFederatedAccess(List<Subscription> subscriptions, Collection<SubscriptionEntity> subscriptionEntities) {
        showFederatedAccess(
            subscriptions,
            subscriptionEntities
                .stream()
                .map(entity ->
                    new GetFederatedSubscriptionAccessUseCase.Subscription(
                        entity.getId(),
                        entity.getApplication(),
                        entity.getFederatedMtlsCommonName()
                    )
                )
                .toList()
        );
    }

    /** The subscription an action on its provider access answers, with that access as it is now. */
    private Response withFederatedAccess(Subscription subscription, String applicationId, String commonName) {
        showFederatedAccess(
            List.of(subscription),
            List.of(new GetFederatedSubscriptionAccessUseCase.Subscription(subscription.getId(), applicationId, commonName))
        );
        return Response.ok(subscription).build();
    }

    private void showFederatedAccess(List<Subscription> subscriptions, List<GetFederatedSubscriptionAccessUseCase.Subscription> read) {
        GetFederatedSubscriptionAccessUseCase.Output output;
        try {
            output = getFederatedSubscriptionAccessUseCase.execute(new GetFederatedSubscriptionAccessUseCase.Input(read));
        } catch (RuntimeException e) {
            log.warn("Federated access of the subscriptions of API {} not shown: {}", apiId, e.getMessage());
            subscriptions.forEach(FederatedSubscriptionAccessMapper::unavailable);
            return;
        }
        subscriptions.forEach(subscription -> FederatedSubscriptionAccessMapper.fill(subscription, output));
    }

    /** A held approval or recreation: the subscription as stored, with why it is held. */
    private Subscription heldSubscription(String subscriptionId) {
        var entity = subscriptionCrudService.get(subscriptionId);
        var subscription = subscriptionMapper.map(entity);
        showFederatedAccess(
            List.of(subscription),
            List.of(
                new GetFederatedSubscriptionAccessUseCase.Subscription(
                    entity.getId(),
                    entity.getApplicationId(),
                    entity.getFederatedMtlsCommonName()
                )
            )
        );
        showApprovalHold(subscription);
        return subscription;
    }

    /** A read that fails shows the subscription without its approval hold, and says so. */
    private void showApprovalHold(Subscription subscription) {
        var metadata = subscription.getMetadata();
        var pendingOrAccepted =
            subscription.getStatus() == SubscriptionStatus.PENDING || subscription.getStatus() == SubscriptionStatus.ACCEPTED;
        if (!pendingOrAccepted || metadata == null || metadata.get(FederatedSubscriptionMetadata.HELD_REASON) == null) {
            return;
        }
        try {
            subscription.setApprovalHold(
                new SubscriptionApprovalHold()
                    .reason(metadata.get(FederatedSubscriptionMetadata.HELD_REASON))
                    .since(
                        FederatedSubscriptionMetadata.heldSince(metadata)
                            .map(since -> since.atOffset(ZoneOffset.UTC))
                            .orElse(null)
                    )
                    .brokers(
                        certificateOnlyAccessDomainService
                            .of(subscription.getPlan().getId())
                            .map(IntegrationMapper::mapBrokerIssues)
                            .orElse(List.of())
                    )
            );
        } catch (RuntimeException e) {
            log.warn("Approval hold of subscription {} of API {} not shown: {}", subscription.getId(), apiId, e.getMessage());
            subscription.addUnavailableFactsItem(SubscriptionUnavailableFact.APPROVAL_HOLD);
        }
    }

    /** The brokers to check before approving; none known, or a read that fails, shows none and says so. */
    private void showApprovalBrokers(Subscription subscription) {
        // An access not found can be recreated: Solace then creates the client username on these brokers
        var notFound =
            subscription.getStatus() == SubscriptionStatus.ACCEPTED &&
            subscription.getProviderAccess() != null &&
            subscription.getProviderAccess().getStatus() == FederatedAccessStatus.NOT_FOUND;
        if (subscription.getStatus() != SubscriptionStatus.PENDING && !notFound) {
            return;
        }
        try {
            certificateOnlyAccessDomainService
                .resolvedBrokers(subscription.getPlan().getId())
                .ifPresent(brokers -> {
                    if (brokers.isEmpty()) {
                        subscription.addUnavailableFactsItem(SubscriptionUnavailableFact.APPROVAL_BROKERS);
                    } else {
                        subscription.setApprovalBrokers(IntegrationMapper.mapBrokerReads(brokers));
                    }
                });
        } catch (RuntimeException e) {
            log.warn("Brokers of subscription {} of API {} not shown: {}", subscription.getId(), apiId, e.getMessage());
            subscription.addUnavailableFactsItem(SubscriptionUnavailableFact.APPROVAL_BROKERS);
        }
    }

    private SubscriptionCertificateFlag certificateFlag(Subscription subscription, SubscriptionEntity subscriptionEntity) {
        return federatedMtlsCertificateRulesDomainService
            .subscriptionCertificateFlag(
                subscriptionEntity.getId(),
                String.valueOf(subscriptionEntity.getStatus()),
                subscriptionEntity.getPlan(),
                subscriptionEntity.getApplication(),
                () -> subscription.addUnavailableFactsItem(SubscriptionUnavailableFact.CERTIFICATE_FLAG)
            )
            .map(flag ->
                new SubscriptionCertificateFlag()
                    .type(SubscriptionCertificateFlag.TypeEnum.fromValue(flag.type().name()))
                    .brokerAcceptsUntil(
                        flag.brokerAcceptsUntil() == null ? null : flag.brokerAcceptsUntil().toInstant().atOffset(ZoneOffset.UTC)
                    )
            )
            .orElse(null);
    }

    @PUT
    @Path("/spec/_import")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions(
        { @Permission(value = RolePermission.API_SUBSCRIPTION, acls = { RolePermissionAction.CREATE, RolePermissionAction.UPDATE }) }
    )
    public Response importSubscriptionSpec(@Valid SubscriptionCRDSpec spec) {
        var existing = subscriptionQueryService.findByIdAndReferenceIdAndReferenceType(spec.getId(), apiId, SubscriptionReferenceType.API);
        requireCreateOrUpdate(RolePermission.API_SUBSCRIPTION, apiId, existing.isPresent());
        // Creating or restoring a subscription gives the application access, so the caller must be allowed to subscribe it
        if (
            existing.map(subscription -> subscription.isClosed()).orElse(true) &&
            !hasPermission(
                GraviteeContext.getExecutionContext(),
                RolePermission.APPLICATION_SUBSCRIPTION,
                spec.getApplicationId(),
                RolePermissionAction.CREATE
            )
        ) {
            throw new ForbiddenAccessException();
        }
        return Response.ok(
            importSubscriptionCRDUseCase.execute(new ImportSubscriptionCRDUseCase.Input(getAuditInfo(), apiId, spec)).status()
        ).build();
    }

    @DELETE
    @Path("/spec/{id}")
    @Permissions({ @Permission(value = RolePermission.API_SUBSCRIPTION, acls = { RolePermissionAction.DELETE }) })
    public Response deleteSubscriptionSpec(@PathParam("id") String id) {
        deleteSubscriptionSpecUseCase.execute(new DeleteSubscriptionSpecUseCase.Input(getAuditInfo(), apiId, id));
        return Response.noContent().build();
    }

    @PUT
    @Path("/{subscriptionId}")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_SUBSCRIPTION, acls = { RolePermissionAction.UPDATE }) })
    public Response updateApiSubscription(
        @PathParam("subscriptionId") String subscriptionId,
        @Valid @NotNull UpdateSubscription updateSubscription
    ) {
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        final SubscriptionEntity subscriptionEntity = subscriptionService.findById(subscriptionId);

        if (!apiId.equals(subscriptionEntity.getReferenceId())) {
            return Response.status(Response.Status.NOT_FOUND).entity(subscriptionNotFoundError(subscriptionId)).build();
        }

        final UpdateSubscriptionEntity updateSubscriptionEntity = subscriptionMapper.map(updateSubscription, subscriptionId);
        return Response.status(Response.Status.OK)
            .entity(subscriptionMapper.map(subscriptionService.update(executionContext, updateSubscriptionEntity)))
            .build();
    }

    @POST
    @Path("/{subscriptionId}/_accept")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_SUBSCRIPTION, acls = { RolePermissionAction.UPDATE }) })
    public Response acceptApiSubscription(
        @PathParam("subscriptionId") String subscriptionId,
        @Valid @NotNull AcceptSubscription acceptSubscription
    ) {
        var input = AcceptSubscriptionUseCase.Input.builder()
            .referenceId(apiId)
            .referenceType(SubscriptionReferenceType.API)
            .subscriptionId(subscriptionId)
            .startingAt(acceptSubscription.getStartingAt() != null ? acceptSubscription.getStartingAt().toZonedDateTime() : null)
            .endingAt(acceptSubscription.getEndingAt() != null ? acceptSubscription.getEndingAt().toZonedDateTime() : null)
            .reasonMessage(acceptSubscription.getReason())
            .customKey(acceptSubscription.getCustomApiKey())
            .auditInfo(getAuditInfo())
            .build();

        try {
            return Response.ok().entity(subscriptionMapper.mapToAccepted(acceptSubscriptionUsecase.execute(input))).build();
        } catch (FederatedMtlsApprovalHeldException held) {
            return Response.accepted(subscriptionMapper.mapToAccepted(heldSubscription(subscriptionId))).build();
        }
    }

    @POST
    @Path("/{subscriptionId}/_reject")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_SUBSCRIPTION, acls = { RolePermissionAction.UPDATE }) })
    public Response rejectApiSubscription(
        @PathParam("subscriptionId") String subscriptionId,
        @Valid @NotNull RejectSubscription rejectSubscription
    ) {
        var input = RejectSubscriptionUseCase.Input.builder()
            .referenceId(apiId)
            .referenceType(SubscriptionReferenceType.API)
            .subscriptionId(subscriptionId)
            .reasonMessage(rejectSubscription.getReason())
            .auditInfo(getAuditInfo())
            .build();
        return Response.ok().entity(subscriptionMapper.map(rejectSubscriptionUseCase.execute(input).subscription())).build();
    }

    @POST
    @Path("/{subscriptionId}/_close")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_SUBSCRIPTION, acls = { RolePermissionAction.UPDATE }) })
    public Response closeApiSubscription(@PathParam("subscriptionId") String subscriptionId) {
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        final var user = getAuthenticatedUserDetails();

        var result = closeSubscriptionUsecase.execute(
            CloseSubscriptionUseCase.Input.builder()
                .subscriptionId(subscriptionId)
                .referenceId(apiId)
                .referenceType(SubscriptionReferenceType.API)
                .auditInfo(
                    AuditInfo.builder()
                        .organizationId(executionContext.getOrganizationId())
                        .environmentId(executionContext.getEnvironmentId())
                        .actor(
                            AuditActor.builder()
                                .userId(user.getUsername())
                                .userSource(user.getSource())
                                .userSourceId(user.getSourceId())
                                .build()
                        )
                        .build()
                )
                .build()
        );
        return Response.ok(
            subscriptionMapper.map(result.subscription()).deletionWarning(DeletionWarningMapper.map(result.deletionWarning()))
        ).build();
    }

    @POST
    @Path("/{subscriptionId}/_release")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_SUBSCRIPTION, acls = { RolePermissionAction.UPDATE }) })
    public Response releaseApiSubscriptionAccess(@PathParam("subscriptionId") String subscriptionId) {
        requireCanManageApi(apiId);
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        final var user = getAuthenticatedUserDetails();
        var result = releaseFederatedAccessUseCase.execute(
            new ReleaseFederatedAccessUseCase.Input(
                apiId,
                subscriptionId,
                AuditInfo.builder()
                    .organizationId(executionContext.getOrganizationId())
                    .environmentId(executionContext.getEnvironmentId())
                    .actor(
                        AuditActor.builder()
                            .userId(user.getUsername())
                            .userSource(user.getSource())
                            .userSourceId(user.getSourceId())
                            .build()
                    )
                    .build()
            )
        );
        var released = result.subscription();
        return withFederatedAccess(
            subscriptionMapper.map(released).deletionWarning(DeletionWarningMapper.map(result.deletionWarning())),
            released.getApplicationId(),
            released.getFederatedMtlsCommonName()
        );
    }

    @POST
    @Path("/{subscriptionId}/_dismiss-upgrade-flag")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_SUBSCRIPTION, acls = { RolePermissionAction.UPDATE }) })
    public Response dismissApiSubscriptionUpgradeFlag(
        @PathParam("subscriptionId") String subscriptionId,
        @Valid @NotNull DismissUpgradeFlag dismissUpgradeFlag
    ) {
        requireCanManageApi(apiId);
        var subscription = dismissUpgradeFlagUseCase
            .execute(new DismissUpgradeFlagUseCase.Input(apiId, subscriptionId, dismissUpgradeFlag.getReason(), getAuditInfo()))
            .subscription();
        return withFederatedAccess(
            subscriptionMapper.map(subscription),
            subscription.getApplicationId(),
            subscription.getFederatedMtlsCommonName()
        );
    }

    @POST
    @Path("/{subscriptionId}/_recreate")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_SUBSCRIPTION, acls = { RolePermissionAction.UPDATE }) })
    public Response recreateApiSubscriptionAccess(@PathParam("subscriptionId") String subscriptionId) {
        requireCanManageApi(apiId);
        RecreateFederatedAccessUseCase.Output result;
        try {
            result = recreateFederatedAccessUseCase.execute(
                new RecreateFederatedAccessUseCase.Input(apiId, subscriptionId, getAuditInfo())
            );
        } catch (FederatedMtlsApprovalHeldException held) {
            return Response.accepted(heldSubscription(subscriptionId)).build();
        }
        var recreated = result.subscription();
        return withFederatedAccess(subscriptionMapper.map(recreated), recreated.getApplicationId(), recreated.getFederatedMtlsCommonName());
    }

    @POST
    @Path("/{subscriptionId}/_close-in-gravitee-only")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_SUBSCRIPTION, acls = { RolePermissionAction.UPDATE }) })
    public Response closeApiSubscriptionInGraviteeOnly(
        @PathParam("subscriptionId") String subscriptionId,
        CloseSubscriptionInGraviteeOnly closeSubscriptionInGraviteeOnly
    ) {
        if (!canCloseInGraviteeOnly()) {
            throw new ForbiddenAccessException();
        }
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        final var user = getAuthenticatedUserDetails();
        var result = closeInGraviteeOnlyUseCase.execute(
            new CloseInGraviteeOnlyUseCase.Input(
                apiId,
                subscriptionId,
                closeSubscriptionInGraviteeOnly != null && Boolean.TRUE.equals(closeSubscriptionInGraviteeOnly.getAcknowledged()),
                AuditInfo.builder()
                    .organizationId(executionContext.getOrganizationId())
                    .environmentId(executionContext.getEnvironmentId())
                    .actor(
                        AuditActor.builder()
                            .userId(user.getUsername())
                            .userSource(user.getSource())
                            .userSourceId(user.getSourceId())
                            .build()
                    )
                    .build()
            )
        );
        return Response.ok(
            new SubscriptionClosedInGraviteeOnly()
                .closed(result.closed())
                .warning(result.warning())
                .accessRequests(DeletionWarningMapper.mapAccessRequests(result.accessRequests()))
                .subscription(subscriptionMapper.map(result.subscription()))
        ).build();
    }

    @POST
    @Path("/{subscriptionId}/_pause")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_SUBSCRIPTION, acls = { RolePermissionAction.UPDATE }) })
    public Response pauseApiSubscription(@PathParam("subscriptionId") String subscriptionId) {
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        SubscriptionEntity subscriptionEntity = subscriptionService.findById(subscriptionId);

        if (!isSubscriptionOfApi(subscriptionEntity)) {
            return Response.status(Response.Status.NOT_FOUND).entity(subscriptionNotFoundError(subscriptionId)).build();
        }

        return Response.ok(subscriptionMapper.map(subscriptionService.pause(executionContext, subscriptionId))).build();
    }

    @POST
    @Path("/{subscriptionId}/_resume")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_SUBSCRIPTION, acls = { RolePermissionAction.UPDATE }) })
    public Response resumeApiSubscription(@PathParam("subscriptionId") String subscriptionId) {
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        SubscriptionEntity subscriptionEntity = subscriptionService.findById(subscriptionId);

        if (!isSubscriptionOfApi(subscriptionEntity)) {
            return Response.status(Response.Status.NOT_FOUND).entity(subscriptionNotFoundError(subscriptionId)).build();
        }

        return Response.ok(subscriptionMapper.map(subscriptionService.resume(executionContext, subscriptionId))).build();
    }

    @POST
    @Path("/{subscriptionId}/_transfer")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_SUBSCRIPTION, acls = { RolePermissionAction.UPDATE }) })
    public Response transferApiSubscription(
        @PathParam("subscriptionId") String subscriptionId,
        @Valid @NotNull TransferSubscription transferSubscription
    ) {
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        SubscriptionEntity subscriptionEntity = subscriptionService.findById(subscriptionId);

        if (!apiId.equals(subscriptionEntity.getReferenceId())) {
            return Response.status(Response.Status.NOT_FOUND).entity(subscriptionNotFoundError(subscriptionId)).build();
        }

        final TransferSubscriptionEntity transferSubscriptionEntity = subscriptionMapper.map(transferSubscription, subscriptionId);
        return Response.ok(
            subscriptionMapper.map(subscriptionService.transfer(executionContext, transferSubscriptionEntity, getAuthenticatedUser()))
        ).build();
    }

    private void expandData(Subscription subscription, Set<String> expands) {
        expandData(List.of(subscription), expands);
    }

    private void expandData(List<Subscription> subscriptions, Set<String> expands) {
        if (expands == null || expands.isEmpty()) {
            return;
        }

        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();

        if (expands.contains(EXPAND_API)) {
            final BaseApi baseApi = apiMapper.map(apiSearchService.findGenericById(executionContext, apiId, false, false, false));
            subscriptions.forEach(subscription -> subscription.setApi(baseApi));
        }

        if (expands.contains(EXPAND_PLAN)) {
            final Set<String> planIds = subscriptions
                .stream()
                .map(subscription -> (subscription.getPlan()).getId())
                .collect(Collectors.toSet());
            final Collection<BasePlan> plans = planMapper.mapToBasePlans(planSearchService.findByIdIn(executionContext, planIds));
            if (!canReadFullApiPlan(apiId)) {
                plans
                    .stream()
                    .map(BasePlan::getSecurity)
                    .filter(Objects::nonNull)
                    .forEach(security -> security.setConfiguration(null));
            }
            plans.forEach(plan ->
                subscriptions
                    .stream()
                    .filter(subscription -> subscription.getPlan().getId().equals(plan.getId()))
                    .forEach(subscription -> subscription.setPlan(plan))
            );
        }

        if (expands.contains(EXPAND_APPLICATION)) {
            final Set<String> applicationIds = subscriptions
                .stream()
                .map(subscription -> (subscription.getApplication()).getId())
                .collect(Collectors.toSet());
            final Collection<BaseApplication> applications = applicationMapper.mapToSubscriptionApplicationList(
                applicationService.findByIds(executionContext, applicationIds)
            );
            applications.forEach(application ->
                subscriptions
                    .stream()
                    .filter(subscription -> subscription.getApplication().getId().equals(application.getId()))
                    .forEach(subscription -> subscription.setApplication(application))
            );
        }

        if (expands.contains(EXPAND_SUBSCRIBED_BY)) {
            final Set<String> userIds = subscriptions
                .stream()
                .map(subscription -> subscription.getSubscribedBy().getId())
                .collect(Collectors.toSet());
            final Collection<BaseUser> users = userMapper.mapToBaseUserList(userService.findByIds(executionContext, userIds));
            users.forEach(user ->
                subscriptions
                    .stream()
                    .filter(subscription -> subscription.getSubscribedBy().getId().equals(user.getId()))
                    .forEach(subscription -> subscription.setSubscribedBy(user))
            );
        }
    }

    @GET
    @Path("/{subscriptionId}/api-keys")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_SUBSCRIPTION, acls = RolePermissionAction.READ) })
    public Response getApiSubscriptionApiKeys(
        @PathParam("subscriptionId") String subscriptionId,
        @BeanParam @Valid PaginationParam paginationParam
    ) {
        requireCanManageApi(apiId);
        final SubscriptionEntity subscriptionEntity = subscriptionService.findById(subscriptionId);

        if (!apiId.equals(subscriptionEntity.getReferenceId())) {
            return Response.status(Response.Status.NOT_FOUND).entity(subscriptionNotFoundError(subscriptionId)).build();
        }

        final List<ApiKey> apiKeys = subscriptionMapper.mapToApiKeyList(
            apiKeyService.findBySubscription(GraviteeContext.getExecutionContext(), subscriptionId)
        );

        final List<ApiKey> apiKeysSubList = computePaginationData(apiKeys, paginationParam);

        return Response.ok(
            new SubscriptionApiKeysResponse()
                .data(apiKeysSubList)
                .pagination(PaginationInfo.computePaginationInfo(apiKeys.size(), apiKeysSubList.size(), paginationParam))
                .links(computePaginationLinks(apiKeys.size(), paginationParam))
        ).build();
    }

    @POST
    @Path("/{subscriptionId}/api-keys/_renew")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_SUBSCRIPTION, acls = RolePermissionAction.UPDATE) })
    public Response renewApiSubscriptionApiKeys(
        @PathParam("subscriptionId") String subscriptionId,
        @Valid @NotNull RenewApiKey renewApiKey
    ) {
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        if (
            StringUtils.isNotEmpty(renewApiKey.getCustomApiKey()) &&
            !parameterService.findAsBoolean(executionContext, Key.PLAN_SECURITY_APIKEY_CUSTOM_ALLOWED, ParameterReferenceType.ENVIRONMENT)
        ) {
            return Response.status(Response.Status.BAD_REQUEST)
                .entity(subscriptionInvalid("You are not allowed to provide a custom API Key"))
                .build();
        }

        final SubscriptionEntity subscriptionEntity = subscriptionService.findById(subscriptionId);

        if (!apiId.equals(subscriptionEntity.getReferenceId())) {
            return Response.status(Response.Status.NOT_FOUND).entity(subscriptionNotFoundError(subscriptionId)).build();
        }

        checkApplicationDoesntUseSharedApiKey(executionContext, subscriptionEntity.getApplication());

        final ApiKeyEntity apiKeyEntity = apiKeyService.renew(executionContext, subscriptionEntity, renewApiKey.getCustomApiKey());

        return Response.ok(subscriptionMapper.mapToApiKey(apiKeyEntity)).build();
    }

    @PUT
    @Path("/{subscriptionId}/api-keys/{apiKeyId}")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_SUBSCRIPTION, acls = RolePermissionAction.UPDATE) })
    public Response updateApiSubscriptionApiKey(
        @PathParam("subscriptionId") String subscriptionId,
        @PathParam("apiKeyId") String apiKeyId,
        @Valid @NotNull UpdateApiKey updateApiKey
    ) {
        final SubscriptionEntity subscriptionEntity = subscriptionService.findById(subscriptionId);

        if (!apiId.equals(subscriptionEntity.getReferenceId())) {
            return Response.status(Response.Status.NOT_FOUND).entity(subscriptionNotFoundError(subscriptionId)).build();
        }

        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        checkApplicationDoesntUseSharedApiKey(executionContext, subscriptionEntity.getApplication());

        final ApiKeyEntity apiKeyEntity = apiKeyService.findById(executionContext, apiKeyId);

        if (!apiKeyEntity.getSubscriptionIds().contains(subscriptionId)) {
            return Response.status(Response.Status.NOT_FOUND).entity(apiKeyNotFoundError(apiKeyId)).build();
        }

        apiKeyEntity.setExpireAt(updateApiKey.getExpireAt() != null ? Date.from(updateApiKey.getExpireAt().toInstant()) : null);

        return Response.ok(subscriptionMapper.mapToApiKey(apiKeyService.update(executionContext, apiKeyEntity))).build();
    }

    @POST
    @Path("/{subscriptionId}/api-keys/{apiKeyId}/_revoke")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_SUBSCRIPTION, acls = RolePermissionAction.UPDATE) })
    public Response revokeApiSubscriptionApiKey(
        @PathParam("subscriptionId") String subscriptionId,
        @PathParam("apiKeyId") String apiKeyId
    ) {
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        final var user = getAuthenticatedUserDetails();

        var result = revokeApiSubscriptionApiKeyUsecase.execute(
            new RevokeApiSubscriptionApiKeyUseCase.Input(
                apiKeyId,
                apiId,
                SubscriptionReferenceType.API.name(),
                subscriptionId,
                AuditInfo.builder()
                    .organizationId(executionContext.getOrganizationId())
                    .environmentId(executionContext.getEnvironmentId())
                    .actor(
                        AuditActor.builder()
                            .userId(user.getUsername())
                            .userSource(user.getSource())
                            .userSourceId(user.getSourceId())
                            .build()
                    )
                    .build()
            )
        );
        return Response.ok(subscriptionMapper.mapToApiKey(result.apiKey())).build();
    }

    @POST
    @Path("/{subscriptionId}/api-keys/{apiKeyId}/_reactivate")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_SUBSCRIPTION, acls = RolePermissionAction.UPDATE) })
    public Response reactivateApiSubscriptionApiKey(
        @PathParam("subscriptionId") String subscriptionId,
        @PathParam("apiKeyId") String apiKeyId
    ) {
        final SubscriptionEntity subscriptionEntity = subscriptionService.findById(subscriptionId);

        if (!apiId.equals(subscriptionEntity.getReferenceId())) {
            return Response.status(Response.Status.NOT_FOUND).entity(subscriptionNotFoundError(subscriptionId)).build();
        }

        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        ApiKeyEntity apiKeyEntity = apiKeyService.findById(executionContext, apiKeyId);

        if (!apiKeyEntity.getSubscriptionIds().contains(subscriptionId)) {
            return Response.status(Response.Status.NOT_FOUND).entity(apiKeyNotFoundError(apiKeyId)).build();
        }

        checkApplicationDoesntUseSharedApiKey(executionContext, apiKeyEntity.getApplication().getId());
        apiKeyEntity = apiKeyService.reactivate(executionContext, apiKeyEntity);

        return Response.ok(subscriptionMapper.mapToApiKey(apiKeyEntity)).build();
    }

    private boolean isSubscriptionOfApi(SubscriptionEntity subscriptionEntity) {
        return (
            apiId.equals(subscriptionEntity.getReferenceId()) &&
            SubscriptionReferenceType.API.name().equals(subscriptionEntity.getReferenceType())
        );
    }

    private Error subscriptionNotFoundError(String subscriptionId) {
        return new Error()
            .httpStatus(Response.Status.NOT_FOUND.getStatusCode())
            .message("Subscription [" + subscriptionId + "] cannot be found.")
            .putParametersItem("subscription", subscriptionId)
            .technicalCode("subscription.notFound");
    }

    private Error apiKeyNotFoundError(String apiKeyId) {
        return new Error()
            .httpStatus(Response.Status.NOT_FOUND.getStatusCode())
            .message("No API Key can be found.")
            .putParametersItem("apiKeyId", apiKeyId)
            .technicalCode("apiKey.notFound");
    }

    private Error subscriptionInvalid(String message) {
        return new Error().httpStatus(Response.Status.BAD_REQUEST.getStatusCode()).message(message).technicalCode("subscription.invalid");
    }

    private void checkApplicationDoesntUseSharedApiKey(ExecutionContext executionContext, String applicationId) {
        final ApplicationEntity applicationEntity = applicationService.findById(executionContext, applicationId);

        if (applicationEntity.hasApiKeySharedMode()) {
            throw new InvalidApplicationApiKeyModeException(
                String.format(
                    "Invalid operation for API Key mode [%s] of application [%s].",
                    applicationEntity.getApiKeyMode(),
                    applicationEntity.getId()
                )
            );
        }
    }

    private String getCustomApiKey(CreateSubscription createSubscription) {
        return (createSubscription.getCustomApiKey() != null && !createSubscription.getCustomApiKey().isEmpty())
            ? createSubscription.getCustomApiKey()
            : null;
    }
}
