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
package io.gravitee.rest.api.portal.rest.resource;

import static java.util.Collections.emptyList;

import io.gravitee.apim.core.api.use_case.GetApiForPortalUseCase;
import io.gravitee.apim.core.application_certificate.domain_service.FederatedMtlsCertificateRulesDomainService;
import io.gravitee.apim.core.portal.model.PortalId;
import io.gravitee.apim.core.portal_page.domain_service.PortalApiProductAccessDomainService;
import io.gravitee.apim.core.portal_page.domain_service.PortalNavigationAccessDomainService;
import io.gravitee.apim.core.portal_page.model.PortalNavigationItemViewerContext;
import io.gravitee.apim.core.subscription.model.SubscriptionConfiguration;
import io.gravitee.apim.core.subscription.model.SubscriptionReferenceType;
import io.gravitee.apim.core.subscription.use_case.CreateSubscriptionUseCase;
import io.gravitee.apim.core.subscription.use_case.SearchPortalSubscriptionsUseCase;
import io.gravitee.common.data.domain.Page;
import io.gravitee.common.http.MediaType;
import io.gravitee.definition.jackson.datatype.GraviteeMapper;
import io.gravitee.rest.api.model.ApiKeyMode;
import io.gravitee.rest.api.model.PageEntity.PageRevisionId;
import io.gravitee.rest.api.model.SubscriptionEntity;
import io.gravitee.rest.api.model.SubscriptionStatus;
import io.gravitee.rest.api.model.application.ApplicationListItem;
import io.gravitee.rest.api.model.common.PageableImpl;
import io.gravitee.rest.api.model.pagedresult.Metadata;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.model.subscription.SubscriptionMetadataQuery;
import io.gravitee.rest.api.model.v4.plan.GenericPlanEntity;
import io.gravitee.rest.api.portal.rest.mapper.ApiMapper;
import io.gravitee.rest.api.portal.rest.mapper.KeyMapper;
import io.gravitee.rest.api.portal.rest.mapper.SubscriptionMapper;
import io.gravitee.rest.api.portal.rest.model.ApiLinks;
import io.gravitee.rest.api.portal.rest.model.Key;
import io.gravitee.rest.api.portal.rest.model.Subscription;
import io.gravitee.rest.api.portal.rest.model.SubscriptionConfigurationInput;
import io.gravitee.rest.api.portal.rest.model.SubscriptionInput;
import io.gravitee.rest.api.portal.rest.resource.param.PaginationParam;
import io.gravitee.rest.api.portal.rest.utils.PortalApiLinkHelper;
import io.gravitee.rest.api.service.ApiKeyService;
import io.gravitee.rest.api.service.ApplicationService;
import io.gravitee.rest.api.service.SubscriptionService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.ForbiddenAccessException;
import io.gravitee.rest.api.service.exceptions.PlanNotFoundException;
import io.gravitee.rest.api.service.v4.PlanSearchService;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.BeanParam;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.container.ResourceContext;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.Response;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/**
 * @author Florent CHAMFROY (florent.chamfroy at graviteesource.com)
 * @author GraviteeSource Team
 */
public class SubscriptionsResource extends AbstractResource {

    @Context
    private ResourceContext resourceContext;

    @Inject
    private CreateSubscriptionUseCase createSubscriptionUseCase;

    @Inject
    private SearchPortalSubscriptionsUseCase searchPortalSubscriptionsUseCase;

    @Inject
    private PlanSearchService planSearchService;

    @Inject
    private SubscriptionService subscriptionService;

    @Inject
    private ApplicationService applicationService;

    @Inject
    private ApiKeyService apiKeyService;

    @Inject
    private ApiMapper apiMapper;

    @Inject
    private KeyMapper keyMapper;

    @Inject
    private GraviteeMapper graviteeMapper;

    @Inject
    private PortalApiProductAccessDomainService portalApiProductAccessDomainService;

    @Inject
    private PortalNavigationAccessDomainService portalNavigationAccessDomainService;

    @Inject
    private GetApiForPortalUseCase getApiForPortalUseCase;

    @Inject
    private FederatedMtlsCertificateRulesDomainService federatedMtlsCertificateRulesDomainService;

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    public Response createSubscription(@Valid @NotNull(message = "Input must not be null.") SubscriptionInput subscriptionInput) {
        return createSubscription(subscriptionInput, Optional.empty());
    }

    /**
     * @param portalId the portal that must list the plan's API or API product; empty on the unscoped path, where a listing on any portal
     *                 of the environment does
     */
    Response createSubscription(SubscriptionInput subscriptionInput, Optional<PortalId> portalId) {
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        String applicationId = subscriptionInput.getApplication();
        if (hasPermission(executionContext, RolePermission.APPLICATION_SUBSCRIPTION, applicationId, RolePermissionAction.CREATE)) {
            var portal = portalId.map(id ->
                portalNavigationAccessDomainService.resolveScope(
                    executionContext.getOrganizationId(),
                    executionContext.getEnvironmentId(),
                    Optional.of(id)
                )
            );
            GenericPlanEntity plan = planSearchService.findById(executionContext, subscriptionInput.getPlan());
            boolean isApiProductPlan = GenericPlanEntity.ReferenceType.API_PRODUCT == plan.getReferenceType();

            if (isApiProductPlan) {
                if (
                    !portalApiProductAccessDomainService.isAccessible(
                        executionContext.getEnvironmentId(),
                        plan.getReferenceId(),
                        PortalNavigationItemViewerContext.forPortal(getAuthenticatedUserOrNull()),
                        portal
                    )
                ) {
                    throw new PlanNotFoundException(subscriptionInput.getPlan());
                }
            } else if (
                !accessControlService.canConsumeApiFromPortal(executionContext, plan.getReferenceId()) ||
                (portalId.isPresent() && !isListedOnPortal(executionContext, plan.getReferenceId(), portalId))
            ) {
                throw new PlanNotFoundException(subscriptionInput.getPlan());
            }

            var auditInfo = getAuditInfo();

            CreateSubscriptionUseCase.Output output = createSubscriptionUseCase.execute(
                CreateSubscriptionUseCase.Input.builder()
                    .referenceId(plan.getReferenceId())
                    .referenceType(SubscriptionReferenceType.valueOf(plan.getReferenceType().name()))
                    .planId(subscriptionInput.getPlan())
                    .applicationId(applicationId)
                    .requestMessage(subscriptionInput.getRequest())
                    .metadata(subscriptionInput.getMetadata())
                    .configuration(getSubscriptionConfiguration(subscriptionInput))
                    .apiKeyMode(getApiKeyMode(subscriptionInput))
                    .generalConditionsAccepted(isApiProductPlan ? null : subscriptionInput.getGeneralConditionsAccepted())
                    .generalConditionsContentRevision(isApiProductPlan ? null : getPageRevisionId(subscriptionInput))
                    .auditInfo(auditInfo)
                    .subscriptionFormMetadataValidationRequired(!isApiProductPlan)
                    .build()
            );

            // Fetch legacy subscription entity for response mapping
            SubscriptionEntity createdSubscription = subscriptionService.findById(output.subscription().getId());

            // For consumer convenience, fetch the keys just after the subscription has been created.
            List<Key> keys = apiKeyService
                .findBySubscription(executionContext, createdSubscription.getId())
                .stream()
                .sorted((o1, o2) -> o2.getCreatedAt().compareTo(o1.getCreatedAt()))
                .map(keyMapper::convert)
                .toList();

            final Subscription subscription = SubscriptionMapper.INSTANCE.map(createdSubscription);
            subscription.setKeys(keys);

            return Response.ok(subscription).build();
        }
        throw new ForbiddenAccessException();
    }

    private boolean isListedOnPortal(ExecutionContext executionContext, String apiId, Optional<PortalId> portalId) {
        return getApiForPortalUseCase
            .execute(
                new GetApiForPortalUseCase.Input(
                    executionContext.getEnvironmentId(),
                    executionContext.getOrganizationId(),
                    apiId,
                    getAuthenticatedUserOrNull(),
                    portalId
                )
            )
            .visible();
    }

    private SubscriptionConfiguration getSubscriptionConfiguration(SubscriptionInput subscriptionInput) {
        SubscriptionConfiguration configuration = null;
        SubscriptionConfigurationInput inputConfiguration = subscriptionInput.getConfiguration();
        if (inputConfiguration != null) {
            var entrypointConfigNode = graviteeMapper.valueToTree(inputConfiguration.getEntrypointConfiguration());
            configuration = SubscriptionConfiguration.builder()
                .entrypointId(inputConfiguration.getEntrypointId())
                .channel(inputConfiguration.getChannel())
                .entrypointConfiguration(
                    entrypointConfigNode != null && !entrypointConfigNode.isNull() ? entrypointConfigNode.toString() : null
                )
                .build();
        }
        return configuration;
    }

    private static ApiKeyMode getApiKeyMode(SubscriptionInput subscriptionInput) {
        return subscriptionInput.getApiKeyMode() != null ? ApiKeyMode.valueOf(subscriptionInput.getApiKeyMode().name()) : null;
    }

    private static PageRevisionId getPageRevisionId(SubscriptionInput subscriptionInput) {
        PageRevisionId generalConditionsContentRevision = null;
        if (subscriptionInput.getGeneralConditionsContentRevision() != null) {
            var pageId = subscriptionInput.getGeneralConditionsContentRevision().getPageId();
            var revision = subscriptionInput.getGeneralConditionsContentRevision().getRevision();
            if (pageId == null || revision == null) {
                throw new IllegalArgumentException("generalConditionsContentRevision must contain pageId and revision fields");
            }
            generalConditionsContentRevision = new PageRevisionId(pageId, revision);
        }
        return generalConditionsContentRevision;
    }

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    public Response getSubscriptions(
        @Deprecated @QueryParam("apiId") String apiId,
        @Deprecated @QueryParam("applicationId") String applicationId,
        @QueryParam("apiIds") List<String> apiIds,
        @QueryParam("apiProductIds") List<String> apiProductIds,
        @QueryParam("referenceTypes") List<String> referenceTypes,
        @QueryParam("query") String targetNameQuery,
        @QueryParam("applicationIds") List<String> applicationIds,
        @QueryParam("statuses") List<SubscriptionStatus> statuses,
        @BeanParam PaginationParam paginationParam
    ) {
        List<String> effectiveApiIds = resolveApiIds(apiId, apiIds);
        List<String> effectiveApplicationIds = resolveApplicationIds(applicationId, applicationIds);
        boolean hasApiFilter = effectiveApiIds != null && !effectiveApiIds.isEmpty();
        boolean hasApiProductFilter = apiProductIds != null && !apiProductIds.isEmpty();

        if (hasApiFilter && hasApiProductFilter) {
            throw new BadRequestException("API and API Product filters cannot be used together.");
        }

        Set<SubscriptionReferenceType> effectiveReferenceTypes = resolveReferenceTypes(referenceTypes, hasApiFilter, hasApiProductFilter);

        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        if (effectiveApplicationIds == null || effectiveApplicationIds.isEmpty()) {
            final Set<ApplicationListItem> applications = applicationService.findByUser(executionContext, getAuthenticatedUser());
            if (applications == null || applications.isEmpty()) {
                return createListResponse(executionContext, emptyList(), paginationParam, paginationParam.hasPagination());
            }
            effectiveApplicationIds = applications.stream().map(ApplicationListItem::getId).toList();
        } else {
            for (String appId : effectiveApplicationIds) {
                if (!hasPermission(executionContext, RolePermission.APPLICATION_SUBSCRIPTION, appId, RolePermissionAction.READ)) {
                    throw new ForbiddenAccessException();
                }
            }
        }

        var output = searchPortalSubscriptionsUseCase.execute(
            new SearchPortalSubscriptionsUseCase.Input(
                executionContext,
                Set.copyOf(effectiveApplicationIds),
                statuses == null ? null : Set.copyOf(statuses),
                effectiveReferenceTypes,
                hasApiFilter ? Set.copyOf(effectiveApiIds) : null,
                hasApiProductFilter ? Set.copyOf(apiProductIds) : null,
                targetNameQuery,
                paginationParam.hasPagination() ? new PageableImpl(paginationParam.getPage(), paginationParam.getSize()) : null
            )
        );
        final Page<SubscriptionEntity> pagedResult = output.page();
        List<SubscriptionEntity> subscriptions = pagedResult.getContent();
        long totalElements = pagedResult.getTotalElements();

        if (subscriptions.isEmpty()) {
            return createListResponse(executionContext, subscriptions, paginationParam, null, paginationParam.hasPagination());
        }

        // ponytail: one plan read per pending, accepted or paused item; a bulk plan lookup if pages grow large
        final List<Subscription> subscriptionList = subscriptions
            .stream()
            .map(entity -> {
                Subscription subscription = SubscriptionMapper.INSTANCE.map(entity);
                federatedMtlsCertificateRulesDomainService
                    .subscriptionCertificateFlag(
                        entity.getId(),
                        String.valueOf(entity.getStatus()),
                        entity.getPlan(),
                        entity.getApplication()
                    )
                    .map(SubscriptionMapper.INSTANCE::map)
                    .ifPresent(subscription::setCertificateFlag);
                return subscription;
            })
            .collect(Collectors.toList());

        final Metadata metadata = buildSubscriptionMetadata(executionContext, subscriptions, totalElements);

        return createListResponse(executionContext, subscriptionList, paginationParam, metadata.toMap(), paginationParam.hasPagination());
    }

    private Metadata buildSubscriptionMetadata(
        ExecutionContext executionContext,
        List<SubscriptionEntity> subscriptions,
        long totalElements
    ) {
        SubscriptionMetadataQuery metadataQuery = new SubscriptionMetadataQuery(
            GraviteeContext.getCurrentOrganization(),
            GraviteeContext.getCurrentEnvironment(),
            subscriptions
        )
            .withApis(true)
            .withApiProducts(true)
            .withApplications(true)
            .withPlans(true)
            .withSubscribers(true)
            .includeDetails()
            .fillApiMetadata((metadata, api) -> {
                String apisURL = PortalApiLinkHelper.apisURL(uriInfo.getBaseUriBuilder(), api.getId());
                ApiLinks apiLinks = apiMapper.computeApiLinks(apisURL, api.getUpdatedAt());
                metadata.put(api.getId(), "pictureUrl", apiLinks.getPicture());
                return api;
            });

        Metadata metadata = subscriptionService.getMetadata(executionContext, metadataQuery);

        if (metadata != null) {
            metadata.put("paginateMetaData", "totalElements", totalElements);
        }
        return metadata;
    }

    private static List<String> resolveApiIds(String apiId, List<String> apiIds) {
        if (apiIds != null && !apiIds.isEmpty()) {
            return apiIds;
        }
        if (apiId != null && !apiId.isBlank()) {
            return List.of(apiId.trim());
        }
        return emptyList();
    }

    private static List<String> resolveApplicationIds(String applicationId, List<String> applicationIds) {
        if (applicationIds != null && !applicationIds.isEmpty()) {
            return applicationIds;
        }
        if (applicationId != null && !applicationId.isBlank()) {
            return List.of(applicationId.trim());
        }
        return emptyList();
    }

    private static Set<SubscriptionReferenceType> resolveReferenceTypes(
        List<String> referenceTypes,
        boolean hasApiFilter,
        boolean hasApiProductFilter
    ) {
        if (referenceTypes == null || referenceTypes.isEmpty()) {
            return Set.of(hasApiProductFilter ? SubscriptionReferenceType.API_PRODUCT : SubscriptionReferenceType.API);
        }

        Set<SubscriptionReferenceType> types = new LinkedHashSet<>();
        try {
            referenceTypes.forEach(value -> types.add(SubscriptionReferenceType.valueOf(value.trim())));
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new BadRequestException("Unsupported subscription reference type.");
        }

        if (hasApiFilter && !types.equals(Set.of(SubscriptionReferenceType.API))) {
            throw new BadRequestException("The API ID filter can only be used with the API reference type.");
        }
        if (hasApiProductFilter && !types.equals(Set.of(SubscriptionReferenceType.API_PRODUCT))) {
            throw new BadRequestException("The API Product ID filter can only be used with the API_PRODUCT reference type.");
        }
        return Set.copyOf(types);
    }

    @Path("{subscriptionId}")
    public SubscriptionResource getSubscriptionResource() {
        return resourceContext.getResource(SubscriptionResource.class);
    }
}
