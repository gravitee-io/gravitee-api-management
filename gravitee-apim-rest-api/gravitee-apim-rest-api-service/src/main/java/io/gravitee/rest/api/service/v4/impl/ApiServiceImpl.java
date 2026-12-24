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
package io.gravitee.rest.api.service.v4.impl;

import static io.gravitee.repository.management.model.Api.AuditEvent.API_CREATED;
import static io.gravitee.repository.management.model.Api.AuditEvent.API_DELETED;
import static io.gravitee.repository.management.model.Api.AuditEvent.API_UPDATED;
import static io.gravitee.rest.api.model.WorkflowState.DRAFT;
import static io.gravitee.rest.api.model.WorkflowType.REVIEW;
import static java.util.Collections.singleton;
import static java.util.stream.Collectors.toList;
import static java.util.stream.Collectors.toMap;
import static java.util.stream.Collectors.toSet;

import io.gravitee.apim.core.api.domain_service.property.PropertyDomainService;
import io.gravitee.apim.core.api.model.ApiMetadata;
import io.gravitee.apim.core.api.model.property.EncryptableProperty;
import io.gravitee.apim.core.api.query_service.ApiMetadataQueryService;
import io.gravitee.apim.core.api.service_provider.ApiLifecycleNotifier;
import io.gravitee.apim.core.api_product.domain_service.RemoveApiFromApiProductsDomainService;
import io.gravitee.apim.core.api_product.model.ApiProductComposition;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.flow.crud_service.FlowCrudService;
import io.gravitee.apim.core.portal_page.domain_service.ApiDocumentationCleanupDomainService;
import io.gravitee.apim.core.subscription.domain_service.FederatedSubscriptionsClosureDomainService;
import io.gravitee.apim.core.subscription.model.DeletionWarning;
import io.gravitee.apim.core.subscription_form.domain_service.RemoveApiFromSubscriptionFormDomainService;
import io.gravitee.common.data.domain.Page;
import io.gravitee.definition.model.DefinitionContext;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.definition.model.Origin;
import io.gravitee.definition.model.v4.ApiType;
import io.gravitee.definition.model.v4.analytics.logging.Logging;
import io.gravitee.definition.model.v4.plan.PlanStatus;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ApiQualityRuleRepository;
import io.gravitee.repository.management.api.ApiRepository;
import io.gravitee.repository.management.api.ScoringReportRepository;
import io.gravitee.repository.management.api.search.ApiCriteria;
import io.gravitee.repository.management.api.search.ApiFieldFilter;
import io.gravitee.repository.management.model.Api;
import io.gravitee.repository.management.model.ApiLifecycleState;
import io.gravitee.repository.management.model.Event;
import io.gravitee.repository.management.model.GroupEvent;
import io.gravitee.repository.management.model.LifecycleState;
import io.gravitee.repository.management.model.NotificationReferenceType;
import io.gravitee.repository.management.model.Visibility;
import io.gravitee.rest.api.model.EventType;
import io.gravitee.rest.api.model.GroupEntity;
import io.gravitee.rest.api.model.MembershipEntity;
import io.gravitee.rest.api.model.MembershipMemberType;
import io.gravitee.rest.api.model.MembershipReferenceType;
import io.gravitee.rest.api.model.MetadataFormat;
import io.gravitee.rest.api.model.NewApiMetadataEntity;
import io.gravitee.rest.api.model.PrimaryOwnerEntity;
import io.gravitee.rest.api.model.SubscriptionEntity;
import io.gravitee.rest.api.model.WorkflowReferenceType;
import io.gravitee.rest.api.model.alert.AlertReferenceType;
import io.gravitee.rest.api.model.common.Pageable;
import io.gravitee.rest.api.model.common.Sortable;
import io.gravitee.rest.api.model.context.OriginContext;
import io.gravitee.rest.api.model.notification.GenericNotificationConfigEntity;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.parameters.ParameterReferenceType;
import io.gravitee.rest.api.model.permissions.RoleScope;
import io.gravitee.rest.api.model.permissions.SystemRole;
import io.gravitee.rest.api.model.settings.ApiPrimaryOwnerMode;
import io.gravitee.rest.api.model.v4.api.ApiEntity;
import io.gravitee.rest.api.model.v4.api.GenericApiEntity;
import io.gravitee.rest.api.model.v4.api.UpdateApiEntity;
import io.gravitee.rest.api.model.v4.api.properties.PropertyEntity;
import io.gravitee.rest.api.model.v4.plan.GenericPlanEntity;
import io.gravitee.rest.api.model.v4.plan.PlanEntity;
import io.gravitee.rest.api.service.AlertService;
import io.gravitee.rest.api.service.ApiMetadataService;
import io.gravitee.rest.api.service.AuditService;
import io.gravitee.rest.api.service.EventService;
import io.gravitee.rest.api.service.GenericNotificationConfigService;
import io.gravitee.rest.api.service.GroupService;
import io.gravitee.rest.api.service.MediaService;
import io.gravitee.rest.api.service.MembershipService;
import io.gravitee.rest.api.service.MetadataService;
import io.gravitee.rest.api.service.PageService;
import io.gravitee.rest.api.service.ParameterService;
import io.gravitee.rest.api.service.PortalNotificationConfigService;
import io.gravitee.rest.api.service.SubscriptionService;
import io.gravitee.rest.api.service.TopApiService;
import io.gravitee.rest.api.service.WorkflowService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.UuidString;
import io.gravitee.rest.api.service.exceptions.ApiAlreadyExistsException;
import io.gravitee.rest.api.service.exceptions.ApiNotDeletableException;
import io.gravitee.rest.api.service.exceptions.ApiNotFoundException;
import io.gravitee.rest.api.service.exceptions.ApiRunningStateException;
import io.gravitee.rest.api.service.exceptions.EdgeApiNotDeletableException;
import io.gravitee.rest.api.service.exceptions.InvalidDataException;
import io.gravitee.rest.api.service.exceptions.TagNotAllowedException;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import io.gravitee.rest.api.service.impl.AbstractService;
import io.gravitee.rest.api.service.impl.NotifierServiceImpl;
import io.gravitee.rest.api.service.notification.ApiHook;
import io.gravitee.rest.api.service.notification.HookScope;
import io.gravitee.rest.api.service.search.SearchEngineService;
import io.gravitee.rest.api.service.v4.ApiAuthorizationService;
import io.gravitee.rest.api.service.v4.ApiCategoryService;
import io.gravitee.rest.api.service.v4.ApiNotificationService;
import io.gravitee.rest.api.service.v4.ApiService;
import io.gravitee.rest.api.service.v4.PlanSearchService;
import io.gravitee.rest.api.service.v4.PlanService;
import io.gravitee.rest.api.service.v4.PrimaryOwnerService;
import io.gravitee.rest.api.service.v4.PropertiesService;
import io.gravitee.rest.api.service.v4.mapper.ApiMapper;
import io.gravitee.rest.api.service.v4.mapper.GenericApiMapper;
import io.gravitee.rest.api.service.v4.validation.ApiValidationService;
import io.gravitee.rest.api.service.v4.validation.TagsValidationService;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.CustomLog;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/**
 * @author Guillaume LAMIRAND (guillaume.lamirand at graviteesource.com)
 * @author GraviteeSource Team
 */
@CustomLog
@Component("ApiServiceImplV4")
public class ApiServiceImpl extends AbstractService implements ApiService {

    private final ApiRepository apiRepository;
    private final ApiMapper apiMapper;

    @Lazy
    @Autowired
    private FederatedSubscriptionsClosureDomainService federatedSubscriptionsClosureDomainService;

    private final GenericApiMapper genericApiMapper;
    private final PrimaryOwnerService primaryOwnerService;
    private final ApiValidationService apiValidationService;
    private final ParameterService parameterService;
    private final WorkflowService workflowService;
    private final AuditService auditService;
    private final MembershipService membershipService;
    private final GenericNotificationConfigService genericNotificationConfigService;
    private final ApiMetadataService apiMetadataService;
    private final FlowCrudService flowCrudService;
    private final SearchEngineService searchEngineService;
    private final PlanService planService;
    private final PlanSearchService planSearchService;
    private final SubscriptionService subscriptionService;
    private final EventService eventService;
    private final PageService pageService;
    private final ApiDocumentationCleanupDomainService apiDocumentationCleanupDomainService;
    private final TopApiService topApiService;
    private final PortalNotificationConfigService portalNotificationConfigService;
    private final AlertService alertService;
    private final ApiQualityRuleRepository apiQualityRuleRepository;
    private final MediaService mediaService;
    private final PropertiesService propertiesService;
    private final ApiNotificationService apiNotificationService;
    private final TagsValidationService tagsValidationService;
    private final ApiAuthorizationService apiAuthorizationService;
    private final GroupService groupService;
    private final ApiCategoryService apiCategoryService;
    private final ScoringReportRepository scoringReportRepository;
    private final RemoveApiFromApiProductsDomainService removeApiFromApiProductsDomainService;
    private final RemoveApiFromSubscriptionFormDomainService removeApiFromSubscriptionFormDomainService;
    private final ApiMetadataQueryService apiMetadataQueryService;
    private final PropertyDomainService propertyDomainService;
    private final ApiLifecycleNotifier apiLifecycleNotifier;

    private static final String EMAIL_METADATA_VALUE = "${(api.primaryOwner.email)!''}";
    private static final String EXPAND_PRIMARY_OWNER = "primaryOwner";

    public ApiServiceImpl(
        @Lazy final ApiRepository apiRepository,
        final ApiMapper apiMapper,
        final GenericApiMapper genericApiMapper,
        final PrimaryOwnerService primaryOwnerService,
        final ApiValidationService apiValidationService,
        final ParameterService parameterService,
        final WorkflowService workflowService,
        final AuditService auditService,
        final MembershipService membershipService,
        final GenericNotificationConfigService genericNotificationConfigService,
        @Lazy final ApiMetadataService apiMetadataService,
        final FlowCrudService flowCrudService,
        @Lazy final SearchEngineService searchEngineService,
        final PlanService planService,
        final PlanSearchService planSearchService,
        @Lazy final SubscriptionService subscriptionService,
        final EventService eventService,
        @Lazy final PageService pageService,
        final ApiDocumentationCleanupDomainService apiDocumentationCleanupDomainService,
        @Lazy final TopApiService topApiService,
        final PortalNotificationConfigService portalNotificationConfigService,
        @Lazy final AlertService alertService,
        @Lazy final ApiQualityRuleRepository apiQualityRuleRepository,
        @Lazy final ScoringReportRepository scoringReportRepository,
        final MediaService mediaService,
        final PropertiesService propertiesService,
        final ApiNotificationService apiNotificationService,
        final TagsValidationService tagsValidationService,
        final ApiAuthorizationService apiAuthorizationService,
        final GroupService groupService,
        ApiCategoryService apiCategoryService,
        RemoveApiFromApiProductsDomainService removeApiFromApiProductsDomainService,
        RemoveApiFromSubscriptionFormDomainService removeApiFromSubscriptionFormDomainService,
        ApiMetadataQueryService apiMetadataQueryService,
        PropertyDomainService propertyDomainService,
        ApiLifecycleNotifier apiLifecycleNotifier
    ) {
        this.apiRepository = apiRepository;
        this.apiMapper = apiMapper;
        this.genericApiMapper = genericApiMapper;
        this.primaryOwnerService = primaryOwnerService;
        this.apiValidationService = apiValidationService;
        this.parameterService = parameterService;
        this.workflowService = workflowService;
        this.auditService = auditService;
        this.membershipService = membershipService;
        this.genericNotificationConfigService = genericNotificationConfigService;
        this.apiMetadataService = apiMetadataService;
        this.flowCrudService = flowCrudService;
        this.searchEngineService = searchEngineService;
        this.planService = planService;
        this.planSearchService = planSearchService;
        this.subscriptionService = subscriptionService;
        this.eventService = eventService;
        this.pageService = pageService;
        this.apiDocumentationCleanupDomainService = apiDocumentationCleanupDomainService;
        this.topApiService = topApiService;
        this.portalNotificationConfigService = portalNotificationConfigService;
        this.alertService = alertService;
        this.apiQualityRuleRepository = apiQualityRuleRepository;
        this.mediaService = mediaService;
        this.propertiesService = propertiesService;
        this.apiNotificationService = apiNotificationService;
        this.tagsValidationService = tagsValidationService;
        this.apiAuthorizationService = apiAuthorizationService;
        this.groupService = groupService;
        this.apiCategoryService = apiCategoryService;
        this.scoringReportRepository = scoringReportRepository;
        this.removeApiFromApiProductsDomainService = removeApiFromApiProductsDomainService;
        this.removeApiFromSubscriptionFormDomainService = removeApiFromSubscriptionFormDomainService;
        this.apiMetadataQueryService = apiMetadataQueryService;
        this.propertyDomainService = propertyDomainService;
        this.apiLifecycleNotifier = apiLifecycleNotifier;
    }

    @Override
    public ApiEntity createWithImport(final ExecutionContext executionContext, final ApiEntity apiEntity, final String userId) {
        String id = apiEntity.getId() != null && !apiEntity.getId().isEmpty() ? apiEntity.getId() : UuidString.generateRandom();
        apiEntity.setId(id);

        log.debug("Importing API {}", id);
        try {
            apiRepository
                .findById(id)
                .ifPresent(action -> {
                    throw new ApiAlreadyExistsException(id);
                });
        } catch (TechnicalException ex) {
            String errorMsg = String.format("An error occurs while trying to check if 'id' %s is already used", id);
            log.error(errorMsg, ex);
            throw new TechnicalManagementException(errorMsg, ex);
        }

        PrimaryOwnerEntity primaryOwner = primaryOwnerService.getPrimaryOwner(executionContext, userId, apiEntity.getPrimaryOwner());
        apiValidationService.validateAndSanitizeImportApiForCreation(executionContext, apiEntity, primaryOwner);

        if (apiEntity.getDefinitionVersion() == DefinitionVersion.V4 && !ApiProductComposition.supports(apiEntity.getType())) {
            apiEntity.setAllowedInApiProducts(null);
        }

        Api repositoryApi = apiMapper.toRepository(executionContext, apiEntity);
        repositoryApi.setEnvironmentId(executionContext.getEnvironmentId());
        // Set date fields
        repositoryApi.setCreatedAt(new Date());
        repositoryApi.setUpdatedAt(repositoryApi.getCreatedAt());

        repositoryApi.setApiLifecycleState(ApiLifecycleState.CREATED);
        if (apiEntity.getOriginContext() instanceof OriginContext.Management) {
            repositoryApi.setLifecycleState(LifecycleState.STOPPED);
        } else {
            repositoryApi.setLifecycleState(LifecycleState.valueOf(apiEntity.getState().name()));
        }
        // Make sure visibility is PRIVATE by default if not set.
        repositoryApi.setVisibility(
            apiEntity.getVisibility() == null ? Visibility.PRIVATE : Visibility.valueOf(apiEntity.getVisibility().toString())
        );

        // Add Default groups
        Set<String> defaultGroups = groupService
            .findByEvent(executionContext.getEnvironmentId(), GroupEvent.API_CREATE)
            .stream()
            .map(GroupEntity::getId)
            .collect(toSet());
        if (repositoryApi.getGroups() == null) {
            repositoryApi.setGroups(defaultGroups.isEmpty() ? null : defaultGroups);
        } else {
            repositoryApi.getGroups().addAll(defaultGroups);
        }

        // if po is a group, add it as a member of the API
        if (ApiPrimaryOwnerMode.GROUP.name().equals(primaryOwner.getType())) {
            if (repositoryApi.getGroups() == null) {
                repositoryApi.setGroups(new HashSet<>());
            }
            repositoryApi.getGroups().add(primaryOwner.getId());
        }

        if (parameterService.findAsBoolean(executionContext, Key.API_REVIEW_ENABLED, ParameterReferenceType.ENVIRONMENT)) {
            workflowService.create(WorkflowReferenceType.API, id, REVIEW, userId, DRAFT, "");
        }

        Api createdApi;
        try {
            createdApi = apiRepository.create(repositoryApi);
            log.debug("API {} imported", createdApi.getId());
        } catch (TechnicalException ex) {
            String errorMsg = String.format("An error occurs while trying to create API '%s' for user '%s'", apiEntity.getId(), userId);
            log.error(errorMsg, ex);
            throw new TechnicalManagementException(errorMsg, ex);
        }

        // Audit
        auditService.createApiAuditLog(
            executionContext,
            AuditService.AuditLogData.builder()
                .properties(EncryptedPropertyAuditProperties.ofChange(null, apiEntity.getProperties()))
                .event(API_CREATED)
                .createdAt(createdApi.getCreatedAt())
                .oldValue(null)
                .newValue(createdApi)
                .build(),
            createdApi.getId()
        );

        // Add the primary owner of the newly created API
        addPrimaryOwnerToCreatedApi(executionContext, primaryOwner, createdApi);

        // create the default mail notification
        createDefaultMailNotification(createdApi);

        // create the default mail support metadata
        createDefaultSupportEmailMetadata(executionContext, createdApi);

        // create the API flows
        flowCrudService.saveApiFlows(createdApi.getId(), apiEntity.getFlows());

        // create Api Category Order entries
        apiCategoryService.addApiToCategories(createdApi.getId(), createdApi.getCategories());

        ApiEntity createdApiEntity = apiMapper.toEntity(executionContext, createdApi, primaryOwner, true, true, true);
        GenericApiEntity apiWithMetadata = apiMetadataService.fetchMetadataForApi(executionContext, createdApiEntity);

        try {
            alertService.createDefaults(executionContext, AlertReferenceType.API, createdApi.getId());
        } catch (RuntimeException e) {
            log.warn("Unable to create default alerts for API {}", createdApi.getId(), e);
        }

        searchEngineService.index(executionContext, apiWithMetadata, false);
        return createdApiEntity;
    }

    private void createDefaultSupportEmailMetadata(ExecutionContext executionContext, Api createdApi) {
        NewApiMetadataEntity newApiMetadataEntity = new NewApiMetadataEntity();
        newApiMetadataEntity.setFormat(MetadataFormat.MAIL);
        newApiMetadataEntity.setName(MetadataService.METADATA_EMAIL_SUPPORT_KEY);
        newApiMetadataEntity.setDefaultValue(EMAIL_METADATA_VALUE);
        newApiMetadataEntity.setValue(EMAIL_METADATA_VALUE);
        newApiMetadataEntity.setApiId(createdApi.getId());
        apiMetadataService.create(executionContext, newApiMetadataEntity);
    }

    private void createDefaultMailNotification(Api createdApi) {
        GenericNotificationConfigEntity notificationConfigEntity = new GenericNotificationConfigEntity();
        notificationConfigEntity.setName("Default Mail Notifications");
        notificationConfigEntity.setReferenceType(HookScope.API.name());
        notificationConfigEntity.setReferenceId(createdApi.getId());
        notificationConfigEntity.setHooks(Arrays.stream(ApiHook.values()).map(Enum::name).collect(toList()));
        notificationConfigEntity.setNotifier(NotifierServiceImpl.DEFAULT_EMAIL_NOTIFIER_ID);
        notificationConfigEntity.setConfig(EMAIL_METADATA_VALUE);
        genericNotificationConfigService.create(notificationConfigEntity);
    }

    private void addPrimaryOwnerToCreatedApi(ExecutionContext executionContext, PrimaryOwnerEntity primaryOwner, Api createdApi) {
        membershipService.addRoleToMemberOnReference(
            executionContext,
            new MembershipService.MembershipReference(MembershipReferenceType.API, createdApi.getId()),
            new MembershipService.MembershipMember(primaryOwner.getId(), null, MembershipMemberType.valueOf(primaryOwner.getType())),
            new MembershipService.MembershipRole(RoleScope.API, SystemRole.PRIMARY_OWNER.name())
        );
    }

    @Override
    public ApiEntity update(final ExecutionContext executionContext, final String apiId, final UpdateApiEntity api, final String userId) {
        return update(executionContext, apiId, api, false, userId);
    }

    @Override
    public ApiEntity update(
        final ExecutionContext executionContext,
        final String apiId,
        final UpdateApiEntity updateApiEntity,
        final boolean checkPlans,
        final String userId
    ) {
        try {
            var primaryOwner = resolvePrimaryOwner(executionContext, apiId, userId);
            var apiToUpdate = apiRepository.findById(apiId).orElseThrow(() -> new ApiNotFoundException(apiId));
            final ApiEntity existingApiEntity = apiMapper.toEntity(executionContext, apiToUpdate, primaryOwner, false, true, true);

            apiValidationService.validateAndSanitizeUpdateApi(
                executionContext,
                updateApiEntity,
                existingApiEntity.getPrimaryOwner(),
                existingApiEntity
            );

            // TODO FCY
            // check HC inheritance
            // checkHealthcheckInheritance(updateApiEntity);

            // TODO FCY
            // validate HC cron schedule
            // validateHealtcheckSchedule(updateApiEntity);

            // TODO FCY: To be discussed, plans should be updated separately
            if (updateApiEntity.getPlans() == null) {
                updateApiEntity.setPlans(new HashSet<>());
            } else if (checkPlans) {
                Set<PlanEntity> existingPlans = existingApiEntity.getPlans();
                Map<String, PlanStatus> planStatuses = new HashMap<>();
                if (existingPlans != null && !existingPlans.isEmpty()) {
                    planStatuses.putAll(existingPlans.stream().collect(toMap(PlanEntity::getId, PlanEntity::getStatus)));
                }

                updateApiEntity
                    .getPlans()
                    .forEach(planToUpdate -> {
                        if (
                            !planStatuses.containsKey(planToUpdate.getId()) ||
                            (planStatuses.containsKey(planToUpdate.getId()) &&
                                planStatuses.get(planToUpdate.getId()) == PlanStatus.CLOSED &&
                                planStatuses.get(planToUpdate.getId()) != planToUpdate.getStatus())
                        ) {
                            throw new InvalidDataException("Invalid status for plan '" + planToUpdate.getName() + "'");
                        }

                        try {
                            tagsValidationService.validatePlanTagsAgainstApiTags(planToUpdate.getTags(), updateApiEntity.getTags());
                        } catch (TagNotAllowedException e) {
                            final var missingTags = planToUpdate
                                .getTags()
                                .stream()
                                .filter(tag -> !updateApiEntity.getTags().contains(tag))
                                .toList();
                            throw new InvalidDataException(
                                "Sharding tags " + missingTags + " used by plan '" + planToUpdate.getName() + "'"
                            );
                        }
                    });
            }

            if (updateApiEntity.getProperties() != null) {
                propertyDomainService.validateClassification(
                    existingApiEntity.getProperties(),
                    toEncryptableProperties(updateApiEntity.getProperties())
                );
                List<PropertyEntity> existingProperties = Optional.ofNullable(existingApiEntity.getProperties())
                    .map(properties -> properties.stream().map(PropertyEntity::new).toList())
                    .orElse(null);
                updateApiEntity.setProperties(
                    this.propertiesService.encryptProperties(existingProperties, updateApiEntity.getProperties())
                );
            }

            if (io.gravitee.rest.api.model.api.ApiLifecycleState.DEPRECATED == updateApiEntity.getLifecycleState()) {
                planSearchService
                    .findByApi(executionContext, existingApiEntity, false)
                    .forEach(plan -> {
                        if (PlanStatus.PUBLISHED == plan.getPlanStatus() || PlanStatus.STAGING == plan.getPlanStatus()) {
                            planService.deprecate(executionContext, plan.getId(), true);
                            updateApiEntity
                                .getPlans()
                                .stream()
                                .filter(p -> p.getId().equals(plan.getId()))
                                .forEach(p -> p.setStatus(PlanStatus.DEPRECATED));
                        }
                    });
            }

            Api api = apiMapper.toRepository(executionContext, updateApiEntity, apiToUpdate);

            // Copy fields from existing values
            api.setEnvironmentId(apiToUpdate.getEnvironmentId());
            api.setDeployedAt(apiToUpdate.getDeployedAt());
            api.setCreatedAt(apiToUpdate.getCreatedAt());
            api.setLifecycleState(apiToUpdate.getLifecycleState());
            api.setOrigin(apiToUpdate.getOrigin());
            api.setMode(apiToUpdate.getMode());

            if (updateApiEntity.getCrossId() == null) {
                api.setCrossId(apiToUpdate.getCrossId());
            }

            if (updateApiEntity.getHrid() == null) {
                api.setHrid(apiToUpdate.getHrid());
            }

            // Keep existing picture as picture update has dedicated service
            api.setPicture(apiToUpdate.getPicture());
            api.setBackground(apiToUpdate.getBackground());

            if (updateApiEntity.getGroups() == null) {
                api.setGroups(apiToUpdate.getGroups());
            } else if (apiToUpdate.getGroups() != null) {
                Set<String> toRemove = apiToUpdate
                    .getGroups()
                    .stream()
                    .filter(g -> !updateApiEntity.getGroups().contains(g)) // keep removed groups
                    .collect(Collectors.toCollection(HashSet::new));
                if (!toRemove.isEmpty()) {
                    portalNotificationConfigService.removeGroupIds(api.getId(), toRemove);
                }
            }

            if (updateApiEntity.getLabels() == null && apiToUpdate.getLabels() != null) {
                api.setLabels(new ArrayList<>(new LinkedHashSet<>(apiToUpdate.getLabels())));
            }
            if (updateApiEntity.getCategories() == null) {
                api.setCategories(apiToUpdate.getCategories());
            }

            if (ApiLifecycleState.DEPRECATED.equals(api.getApiLifecycleState())) {
                GenericApiEntity apiWithMetadata = apiMetadataService.fetchMetadataForApi(executionContext, existingApiEntity);
                apiNotificationService.triggerDeprecatedNotification(executionContext, apiWithMetadata);
            }

            Api updatedApi = apiRepository.update(api);

            // update API flows
            flowCrudService.saveApiFlows(api.getId(), updateApiEntity.getFlows());

            // update API plans
            updateApiEntity
                .getPlans()
                .forEach(plan -> {
                    plan.setReferenceId(api.getId());
                    plan.setReferenceType(GenericPlanEntity.ReferenceType.API);
                    planService.createOrUpdatePlan(executionContext, plan);
                });

            // update Api Category Order entities
            apiCategoryService.updateApiCategories(updatedApi.getId(), updatedApi.getCategories());

            // Audit
            auditService.createApiAuditLog(
                executionContext,
                AuditService.AuditLogData.builder()
                    .properties(
                        EncryptedPropertyAuditProperties.ofChange(existingApiEntity.getProperties(), updateApiEntity.getProperties())
                    )
                    .event(API_UPDATED)
                    .createdAt(updatedApi.getUpdatedAt())
                    .oldValue(apiToUpdate)
                    .newValue(updatedApi)
                    .build(),
                updatedApi.getId()
            );

            if (parameterService.findAsBoolean(executionContext, Key.LOGGING_AUDIT_TRAIL_ENABLED, ParameterReferenceType.ENVIRONMENT)) {
                Logging existingApiLogging = null;
                if (existingApiEntity.getAnalytics() != null) {
                    existingApiLogging = existingApiEntity.getAnalytics().getLogging();
                }
                Logging updateApiLogging = null;
                if (updateApiEntity.getAnalytics() != null) {
                    updateApiLogging = updateApiEntity.getAnalytics().getLogging();
                }
                // Audit API logging if option is enabled
                auditApiLogging(executionContext, updateApiEntity.getId(), existingApiLogging, updateApiLogging);
            }

            ApiEntity apiEntity = apiMapper.toEntity(executionContext, updatedApi, existingApiEntity.getPrimaryOwner(), true, true, true);
            GenericApiEntity apiWithMetadata = apiMetadataService.fetchMetadataForApi(executionContext, apiEntity);
            apiNotificationService.triggerUpdateNotification(executionContext, apiWithMetadata);

            searchEngineService.index(executionContext, apiWithMetadata, false);

            return apiEntity;
        } catch (TechnicalException ex) {
            String errorMsg = String.format("An error occurs while trying to update API '%s'", apiId);
            log.error(errorMsg, ex);
            throw new TechnicalManagementException(errorMsg, ex);
        }
    }

    @Override
    public void validate(
        final ExecutionContext executionContext,
        final String apiId,
        final UpdateApiEntity updateApiEntity,
        final String userId
    ) {
        try {
            var primaryOwner = resolvePrimaryOwner(executionContext, apiId, userId);
            var apiToUpdate = apiRepository.findById(apiId).orElseThrow(() -> new ApiNotFoundException(apiId));
            final var existingApiEntity = apiMapper.toEntity(executionContext, apiToUpdate, primaryOwner, false, true, true);

            apiValidationService.validateAndSanitizeUpdateApi(
                executionContext,
                updateApiEntity,
                existingApiEntity.getPrimaryOwner(),
                existingApiEntity
            );
        } catch (TechnicalException ex) {
            var errorMsg = String.format("An error occurs while trying to validate API '%s'", apiId);
            log.error(errorMsg, ex);
            throw new TechnicalManagementException(errorMsg, ex);
        }
    }

    private PrimaryOwnerEntity resolvePrimaryOwner(ExecutionContext executionContext, String apiId, String userId) {
        var primaryOwnerMembership = membershipService.getPrimaryOwner(
            executionContext.getOrganizationId(),
            MembershipReferenceType.API,
            apiId
        );
        return primaryOwnerService.getPrimaryOwner(
            executionContext,
            userId,
            PrimaryOwnerEntity.builder()
                .type(primaryOwnerMembership.getMemberType().name())
                .id(primaryOwnerMembership.getMemberId())
                .build()
        );
    }

    /**
     * Refused as a whole, nothing closed, while the provider cannot confirm one of the closes, or while a subscription's
     * access may remain in the provider without the caller's acknowledgement.
     */
    private DeletionWarning closeFederatedSubscriptions(List<String> subscriptionIds, boolean acknowledged, AuditInfo auditInfo) {
        federatedSubscriptionsClosureDomainService.checkLeftoversAcknowledged(subscriptionIds, acknowledged);
        return federatedSubscriptionsClosureDomainService.closeAll(subscriptionIds, auditInfo);
    }

    /**
     * Delete an Api regardless of version
     *
     * @param executionContext
     * @param apiId
     * @param closePlans
     */
    @Override
    public DeletionWarning delete(ExecutionContext executionContext, String apiId, boolean closePlans, boolean acknowledged) {
        try {
            log.debug("Delete API {}", apiId);

            Api api = apiRepository.findById(apiId).orElseThrow(() -> new ApiNotFoundException(apiId));
            // The generic API does not see an Edge API's plans: deleting it here would leave its carrier plan behind.
            if (api.getType() == ApiType.EDGE) {
                throw new EdgeApiNotDeletableException(apiId);
            }
            if (DefinitionContext.isManagement(api.getOrigin()) && api.getLifecycleState() == LifecycleState.STARTED) {
                throw new ApiRunningStateException(apiId);
            }
            final ApiEntity apiEntity = apiMapper.toEntity(executionContext, api, null, false, false, false);

            Set<GenericPlanEntity> plans = planSearchService.findByApi(executionContext, apiEntity, false);
            if (!closePlans) {
                Set<String> plansNotClosed = plans
                    .stream()
                    .filter(plan -> plan.getPlanStatus() == PlanStatus.PUBLISHED)
                    .map(GenericPlanEntity::getName)
                    .collect(toSet());

                if (!plansNotClosed.isEmpty()) {
                    throw new ApiNotDeletableException(plansNotClosed);
                }
            }

            Collection<SubscriptionEntity> subscriptions = subscriptionService.findByApi(executionContext, apiId);
            var auditInfo = AuditInfo.builder()
                .organizationId(executionContext.getOrganizationId())
                .environmentId(executionContext.getEnvironmentId())
                .actor(getAuthenticatedUserAsAuditActor())
                .build();
            boolean federated = api.getDefinitionVersion() == DefinitionVersion.FEDERATED;
            var subscriptionIds = subscriptions.stream().map(SubscriptionEntity::getId).toList();
            var warning = federated ? closeFederatedSubscriptions(subscriptionIds, acknowledged, auditInfo) : DeletionWarning.NONE;
            // Their watch ends once the API is deleted.
            List<io.gravitee.apim.core.subscription.model.SubscriptionEntity> leftovers = federated
                ? federatedSubscriptionsClosureDomainService.leftovers(subscriptionIds)
                : List.of();
            if (closePlans) {
                plans
                    .stream()
                    .filter(plan -> plan.getPlanStatus() != PlanStatus.CLOSED)
                    .forEach(plan -> planService.close(executionContext, plan.getId()));
            }
            subscriptions.forEach(sub -> subscriptionService.delete(executionContext, sub.getId()));

            // Delete plans
            plans.forEach(plan -> planService.delete(executionContext, plan.getId()));

            // Delete flows
            flowCrudService.saveApiFlows(apiId, null);

            // A ConfigMap feeds the gateways of an API synced from Kubernetes (GKO-195), unless its latest event published it
            // through the repository. Read before the events are deleted.
            boolean unpublishFromGateways =
                !Origin.KUBERNETES.name().equalsIgnoreCase(api.getSyncFrom()) || eventService.isApiPublishedToGateways(apiId);

            // Delete events
            eventService.deleteApiEvents(apiId);

            // https://github.com/gravitee-io/issues/issues/4130
            // Ensure we are sending a last UNPUBLISH_API event because the gateway couldn't be aware that the API (and
            // all its relative events) have been deleted.
            Map<String, String> properties = new HashMap<>(2);
            if (getAuthenticatedUser() != null) {
                properties.put(Event.EventProperties.USER.getValue(), getAuthenticatedUser().getUsername());
            }

            if (unpublishFromGateways) {
                eventService.createApiEvent(
                    executionContext,
                    singleton(executionContext.getEnvironmentId()),
                    executionContext.getOrganizationId(),
                    EventType.UNPUBLISH_API,
                    apiId,
                    properties
                );
            }

            // Delete pages
            pageService.deleteAllByApi(executionContext, apiId);
            apiDocumentationCleanupDomainService.cleanupForApi(api.getEnvironmentId(), apiId);

            // Delete top API
            topApiService.delete(executionContext, apiId);
            // Remove API from the subscription form dedicated to it, while the API still exists to retry on failure
            removeApiFromSubscriptionFormDomainService.removeApi(api.getEnvironmentId(), apiId);
            // While the API still exists, so a module that fails to clean what it keeps for it leaves the deletion retryable
            apiLifecycleNotifier.onApiDeleted(apiId, auditInfo);
            // Delete API
            apiRepository.delete(apiId);
            if (!leftovers.isEmpty()) {
                federatedSubscriptionsClosureDomainService.endWatchedLeftovers(leftovers, auditInfo);
            }
            // Delete memberships
            membershipService.deleteReference(executionContext, MembershipReferenceType.API, apiId);
            // Delete notifications
            genericNotificationConfigService.deleteReference(NotificationReferenceType.API, apiId);
            portalNotificationConfigService.deleteReference(NotificationReferenceType.API, apiId);

            // Delete Api Category Order entries
            apiCategoryService.deleteApiFromCategories(apiId);

            // Remove API from all API Products that reference it
            removeApiFromApiProductsDomainService.removeApiFromApiProducts(
                apiId,
                executionContext.getOrganizationId(),
                executionContext.getEnvironmentId(),
                getAuthenticatedUser() != null ? getAuthenticatedUser().getUsername() : "system"
            );

            // Delete alerts
            alertService.deleteAll(AlertReferenceType.API, apiId);
            // delete all reference on api quality rule
            apiQualityRuleRepository.deleteByApi(apiId);
            // Audit
            auditService.createApiAuditLog(
                executionContext,
                AuditService.AuditLogData.builder()
                    .properties(Collections.emptyMap())
                    .event(API_DELETED)
                    .createdAt(new Date())
                    .oldValue(api)
                    .newValue(null)
                    .build(),
                apiId
            );
            // remove from search engine
            searchEngineService.delete(executionContext, genericApiMapper.toGenericApi(api, null));

            mediaService.deleteAllByApi(apiId);

            apiMetadataService.deleteAllByApi(executionContext, apiId);

            scoringReportRepository.deleteByApi(apiId);
            return warning.and(DeletionWarning.toRemove(leftovers));
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to delete API " + apiId, ex);
        }
    }

    @Override
    public Page<GenericApiEntity> findAll(
        final ExecutionContext executionContext,
        final String userId,
        final boolean isAdmin,
        final Set<String> expands,
        final Sortable sortable,
        final Pageable pageable
    ) {
        ApiCriteria.Builder criteria = new ApiCriteria.Builder()
            .environmentId(executionContext.getEnvironmentId())
            .notApiTypes(List.of(ApiType.EDGE));

        // If user is not admin, get list of apiIds in their scope and add it to the criteria
        if (!isAdmin) {
            Set<String> userApiIds = apiAuthorizationService.findApiIdsByUserId(executionContext, userId, null, true);

            // User has no associated apis
            if (userApiIds.isEmpty()) {
                return new Page<>(List.of(), 0, 0, 0);
            }
            criteria.ids(userApiIds);
        }

        Page<Api> apis = apiRepository.search(
            criteria.build(),
            convert(sortable),
            convert(pageable),
            new ApiFieldFilter.Builder().excludePicture().build()
        );

        List<GenericApiEntity> apiEntityList = apis
            .getContent()
            .stream()
            .map(api -> {
                PrimaryOwnerEntity primaryOwner = null;

                if (expands != null && expands.contains(EXPAND_PRIMARY_OWNER)) {
                    primaryOwner = primaryOwnerService.getPrimaryOwner(executionContext.getOrganizationId(), api.getId());
                }

                return genericApiMapper.toGenericApi(api, primaryOwner);
            })
            .collect(Collectors.toList());

        if (expands != null && expands.contains(EXPAND_METADATA) && !apiEntityList.isEmpty()) {
            fetchAndSetMetadata(executionContext, apiEntityList);
        }

        return new Page<>(apiEntityList, apis.getPageNumber(), (int) apis.getPageElements(), apis.getTotalElements());
    }

    private void fetchAndSetMetadata(final ExecutionContext executionContext, final List<GenericApiEntity> apiEntityList) {
        List<String> apiIds = apiEntityList.stream().map(GenericApiEntity::getId).filter(Objects::nonNull).distinct().toList();
        if (apiIds.isEmpty()) {
            return;
        }
        Map<String, Map<String, ApiMetadata>> metadataByApiId = apiMetadataQueryService.findApiMetadataForApis(
            executionContext.getEnvironmentId(),
            apiIds
        );
        for (GenericApiEntity apiEntity : apiEntityList) {
            Map<String, ApiMetadata> apiMetadataMap = metadataByApiId.get(apiEntity.getId());
            if (apiMetadataMap != null && !apiMetadataMap.isEmpty()) {
                apiEntity.setMetadata(toResolvedMetadataValues(apiMetadataMap));
            }
        }
    }

    private static Map<String, Object> toResolvedMetadataValues(final Map<String, ApiMetadata> apiMetadataMap) {
        return apiMetadataMap
            .values()
            .stream()
            .filter(metadata -> metadata.getValue() != null || metadata.getDefaultValue() != null)
            .collect(
                toMap(
                    ApiMetadata::getKey,
                    metadata -> (Object) (metadata.getValue() != null ? metadata.getValue() : metadata.getDefaultValue()),
                    (existing, replacement) -> replacement
                )
            );
    }

    @Override
    public Page<GenericApiEntity> findAll(
        final ExecutionContext executionContext,
        final String userId,
        final boolean isAdmin,
        final Pageable pageable
    ) {
        return this.findAll(executionContext, userId, isAdmin, Collections.emptySet(), null, pageable);
    }

    @Override
    public Optional<ApiEntity> findByEnvironmentIdAndCrossId(String environment, String crossId) {
        try {
            return apiRepository.findByEnvironmentIdAndCrossId(environment, crossId).map(api -> apiMapper.toEntity(api, null));
        } catch (TechnicalException e) {
            throw new TechnicalManagementException(
                "An error occurred while finding API by environment " + environment + " and crossId " + crossId,
                e
            );
        }
    }

    private static List<EncryptableProperty> toEncryptableProperties(List<PropertyEntity> properties) {
        return properties
            .stream()
            .filter(Objects::nonNull)
            .map(property -> {
                var encryptableProperty = EncryptableProperty.fromProperty(property);
                encryptableProperty.setEncryptable(property.isEncryptable());
                return encryptableProperty;
            })
            .toList();
    }

    private void auditApiLogging(ExecutionContext executionContext, String apiId, Logging existingLogging, Logging updatedLogging) {
        try {
            // no changes for logging configuration, continue
            if (
                existingLogging == updatedLogging ||
                (existingLogging != null &&
                    updatedLogging != null &&
                    Objects.equals(existingLogging.getMode(), updatedLogging.getMode()) &&
                    Objects.equals(existingLogging.getContent(), updatedLogging.getContent()) &&
                    Objects.equals(existingLogging.getPhase(), updatedLogging.getPhase()) &&
                    Objects.equals(existingLogging.getCondition(), updatedLogging.getCondition()))
            ) {
                return;
            }

            // determine the audit event type
            Api.AuditEvent auditEvent;
            if (
                (existingLogging == null || !existingLogging.getMode().isEnabled()) &&
                (updatedLogging != null && updatedLogging.getMode().isEnabled())
            ) {
                auditEvent = Api.AuditEvent.API_LOGGING_ENABLED;
            } else if (
                (existingLogging != null && existingLogging.getMode().isEnabled()) &&
                (updatedLogging == null || !updatedLogging.getMode().isEnabled())
            ) {
                auditEvent = Api.AuditEvent.API_LOGGING_DISABLED;
            } else {
                auditEvent = Api.AuditEvent.API_LOGGING_UPDATED;
            }

            // Audit
            auditService.createApiAuditLog(
                executionContext,
                AuditService.AuditLogData.builder()
                    .properties(Collections.emptyMap())
                    .event(auditEvent)
                    .createdAt(new Date())
                    .oldValue(existingLogging)
                    .newValue(updatedLogging)
                    .build(),
                apiId
            );
        } catch (Exception ex) {
            String errorMsg = String.format("An error occurs while auditing API logging configuration for API:  %s", apiId);
            log.error(errorMsg, apiId, ex);
            throw new TechnicalManagementException(errorMsg, ex);
        }
    }
}
