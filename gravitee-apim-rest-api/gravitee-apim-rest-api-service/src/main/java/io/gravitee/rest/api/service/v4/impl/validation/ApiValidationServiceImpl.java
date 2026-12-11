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
package io.gravitee.rest.api.service.v4.impl.validation;

import static io.gravitee.rest.api.model.api.ApiLifecycleState.ARCHIVED;
import static io.gravitee.rest.api.model.api.ApiLifecycleState.CREATED;
import static org.apache.commons.lang3.StringUtils.isBlank;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.apim.core.api_product.query_service.ApiProductQueryService;
import io.gravitee.apim.core.cluster.domain_service.ClusterBindingPermissionDomainService;
import io.gravitee.apim.core.cluster.domain_service.ClusterBoundApisQueryService;
import io.gravitee.apim.core.cluster.domain_service.ValidateKafkaClusterBindingDomainService;
import io.gravitee.apim.core.deployment.service_provider.ApiDeploymentContributions;
import io.gravitee.apim.core.flow.domain_service.ApiResourceNames;
import io.gravitee.apim.core.flow.domain_service.FlowValidationDomainService;
import io.gravitee.apim.core.secret.domain_service.SecretReferencePermissionDomainService;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.definition.model.v4.ApiType;
import io.gravitee.definition.model.v4.endpointgroup.EndpointGroup;
import io.gravitee.definition.model.v4.flow.Flow;
import io.gravitee.definition.model.v4.plan.Plan;
import io.gravitee.definition.model.v4.plan.PlanStatus;
import io.gravitee.definition.model.v4.resource.Resource;
import io.gravitee.definition.model.v4.service.Service;
import io.gravitee.repository.management.model.Api;
import io.gravitee.rest.api.model.PrimaryOwnerEntity;
import io.gravitee.rest.api.model.WorkflowState;
import io.gravitee.rest.api.model.api.ApiLifecycleState;
import io.gravitee.rest.api.model.context.OriginContext;
import io.gravitee.rest.api.model.v4.api.ApiEntity;
import io.gravitee.rest.api.model.v4.api.NewApiEntity;
import io.gravitee.rest.api.model.v4.api.UpdateApiEntity;
import io.gravitee.rest.api.model.v4.plan.PlanEntity;
import io.gravitee.rest.api.sanitizer.HtmlSanitizer;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.LegacySslConfigurationNormalizer;
import io.gravitee.rest.api.service.exceptions.DefinitionVersionException;
import io.gravitee.rest.api.service.exceptions.DynamicPropertiesInvalidException;
import io.gravitee.rest.api.service.exceptions.InvalidDataException;
import io.gravitee.rest.api.service.exceptions.LifecycleStateChangeNotAllowedException;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import io.gravitee.rest.api.service.impl.AbstractService;
import io.gravitee.rest.api.service.v4.ApiServicePluginService;
import io.gravitee.rest.api.service.v4.PlanSearchService;
import io.gravitee.rest.api.service.v4.exception.ApiTypeException;
import io.gravitee.rest.api.service.v4.exception.ListenerMissingException;
import io.gravitee.rest.api.service.v4.validation.AnalyticsValidationService;
import io.gravitee.rest.api.service.v4.validation.ApiValidationService;
import io.gravitee.rest.api.service.v4.validation.EndpointGroupsValidationService;
import io.gravitee.rest.api.service.v4.validation.FlowValidationService;
import io.gravitee.rest.api.service.v4.validation.GroupValidationService;
import io.gravitee.rest.api.service.v4.validation.ListenerValidationService;
import io.gravitee.rest.api.service.v4.validation.PlanValidationService;
import io.gravitee.rest.api.service.v4.validation.ResourcesValidationService;
import io.gravitee.rest.api.service.v4.validation.TagsValidationService;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import lombok.CustomLog;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/**
 * @author Guillaume LAMIRAND (guillaume.lamirand at graviteesource.com)
 * @author GraviteeSource Team
 */
@Component
@CustomLog
public class ApiValidationServiceImpl extends AbstractService implements ApiValidationService {

    private final TagsValidationService tagsValidationService;
    private final GroupValidationService groupValidationService;
    private final ListenerValidationService listenerValidationService;
    private final EndpointGroupsValidationService endpointGroupsValidationService;
    private final FlowValidationService flowValidationService;
    private final ResourcesValidationService resourcesValidationService;
    private final AnalyticsValidationService analyticsValidationService;
    private final PlanSearchService planSearchService;
    private final PlanValidationService planValidationService;
    private final ApiServicePluginService apiServicePluginService;
    private final FlowValidationDomainService flowValidationDomainService;
    private final ApiProductQueryService apiProductQueryService;
    private final ValidateKafkaClusterBindingDomainService validateKafkaClusterBindingDomainService;
    private final ClusterBindingPermissionDomainService clusterBindingPermissionDomainService;
    private final SecretReferencePermissionDomainService secretReferencePermissionDomainService;
    private final ObjectMapper objectMapper;
    private final ApiDeploymentContributions deploymentContributions;

    public ApiValidationServiceImpl(
        final TagsValidationService tagsValidationService,
        final GroupValidationService groupValidationService,
        final ListenerValidationService listenerValidationService,
        final EndpointGroupsValidationService endpointGroupsValidationService,
        final FlowValidationService flowValidationService,
        final ResourcesValidationService resourcesValidationService,
        final AnalyticsValidationService loggingValidationService,
        final PlanSearchService planSearchService,
        final PlanValidationService planValidationService,
        ApiServicePluginService apiServicePluginService,
        FlowValidationDomainService flowValidationDomainService,
        ApiProductQueryService apiProductQueryService,
        @Lazy ValidateKafkaClusterBindingDomainService validateKafkaClusterBindingDomainService,
        @Lazy ClusterBindingPermissionDomainService clusterBindingPermissionDomainService,
        @Lazy SecretReferencePermissionDomainService secretReferencePermissionDomainService,
        ObjectMapper objectMapper,
        ApiDeploymentContributions deploymentContributions
    ) {
        this.tagsValidationService = tagsValidationService;
        this.groupValidationService = groupValidationService;
        this.listenerValidationService = listenerValidationService;
        this.endpointGroupsValidationService = endpointGroupsValidationService;
        this.flowValidationService = flowValidationService;
        this.resourcesValidationService = resourcesValidationService;
        this.analyticsValidationService = loggingValidationService;
        this.planSearchService = planSearchService;
        this.planValidationService = planValidationService;
        this.apiServicePluginService = apiServicePluginService;
        this.flowValidationDomainService = flowValidationDomainService;
        this.apiProductQueryService = apiProductQueryService;
        this.validateKafkaClusterBindingDomainService = validateKafkaClusterBindingDomainService;
        this.clusterBindingPermissionDomainService = clusterBindingPermissionDomainService;
        this.secretReferencePermissionDomainService = secretReferencePermissionDomainService;
        this.objectMapper = objectMapper;
        this.deploymentContributions = deploymentContributions;
    }

    @Override
    public void validateAndSanitizeNewApi(
        final ExecutionContext executionContext,
        final NewApiEntity newApiEntity,
        final PrimaryOwnerEntity primaryOwnerEntity
    ) {
        // Validate version
        this.validateDefinitionVersion(null, newApiEntity.getDefinitionVersion());
        // Validate API Type
        this.validateApiType(null, newApiEntity.getType());
        // Validate and clean tags
        newApiEntity.setTags(tagsValidationService.validateAndSanitize(executionContext, null, newApiEntity.getTags()));
        // Validate and clean groups
        newApiEntity.setGroups(
            groupValidationService.validateAndSanitize(executionContext, null, newApiEntity.getGroups(), null, primaryOwnerEntity, true)
        );
        // Validate and clean listeners
        newApiEntity.setListeners(
            listenerValidationService.validateAndSanitizeHttpV4(
                executionContext,
                null,
                newApiEntity.getListeners(),
                newApiEntity.getEndpointGroups()
            )
        );
        // Validate and clean endpoints
        validateKafkaClusterBindingDomainService.validateConnectionsAreSet(newApiEntity.getEndpointGroups());
        newApiEntity.setEndpointGroups(
            endpointGroupsValidationService.validateAndSanitizeHttpV4(newApiEntity.getType(), newApiEntity.getEndpointGroups())
        );
        // Permission first, so a caller who cannot bind a cluster learns nothing of its connections
        validateClusterBindingPermission(executionContext, null, newApiEntity.getEndpointGroups());
        validateSecretReferences(executionContext, null, newApiEntity);
        validateKafkaClusterBindingDomainService.validate(executionContext.getEnvironmentId(), newApiEntity.getEndpointGroups());
        // Validate and clean logging
        newApiEntity.setAnalytics(
            analyticsValidationService.validateAndSanitize(executionContext, newApiEntity.getType(), newApiEntity.getAnalytics())
        );
        // Validate and clean flow
        newApiEntity.setFlows(flowValidationService.validateAndSanitize(newApiEntity.getType(), newApiEntity.getFlows()));

        flowValidationDomainService.validatePathParameters(
            newApiEntity.getType(),
            (newApiEntity.getFlows() != null ? newApiEntity.getFlows().stream() : Stream.empty()),
            Stream.empty()
        );

        newApiEntity.setDescription(HtmlSanitizer.sanitize(newApiEntity.getDescription()));
    }

    @Override
    public void validateAndSanitizeUpdateApi(
        final ExecutionContext executionContext,
        final UpdateApiEntity updateApiEntity,
        final PrimaryOwnerEntity primaryOwnerEntity,
        final ApiEntity existingApiEntity
    ) {
        // Validate version
        this.validateDefinitionVersion(existingApiEntity.getDefinitionVersion(), updateApiEntity.getDefinitionVersion());
        // Validate API Type
        this.validateApiType(existingApiEntity.getType(), updateApiEntity.getType());
        // Validate and clean lifecycle state
        updateApiEntity.setLifecycleState(this.validateAndSanitizeLifecycleState(existingApiEntity, updateApiEntity));
        // Validate and clean tags
        updateApiEntity.setTags(
            tagsValidationService.validateAndSanitize(executionContext, existingApiEntity.getTags(), updateApiEntity.getTags())
        );
        // Validate and clean groups
        updateApiEntity.setGroups(
            groupValidationService.validateAndSanitize(
                executionContext,
                updateApiEntity.getId(),
                updateApiEntity.getGroups(),
                existingApiEntity.getGroups(),
                primaryOwnerEntity,
                existingApiEntity.getOriginContext().origin().equals(OriginContext.Origin.KUBERNETES)
            )
        );
        // Validate and clean listeners
        updateApiEntity.setListeners(
            listenerValidationService.validateAndSanitizeHttpV4(
                executionContext,
                updateApiEntity.getId(),
                updateApiEntity.getListeners(),
                updateApiEntity.getEndpointGroups()
            )
        );
        // Validate and clean endpoints
        validateKafkaClusterBindingDomainService.validateConnectionsAreSet(updateApiEntity.getEndpointGroups());
        updateApiEntity.setEndpointGroups(
            endpointGroupsValidationService.validateAndSanitizeHttpV4(updateApiEntity.getType(), updateApiEntity.getEndpointGroups())
        );
        validateClusterBindingPermission(executionContext, existingApiEntity.getEndpointGroups(), updateApiEntity.getEndpointGroups());
        validateSecretReferencesOfUpdate(executionContext, existingApiEntity, updateApiEntity);
        validateKafkaClusterBindingDomainService.validate(
            executionContext.getEnvironmentId(),
            existingApiEntity.getEndpointGroups(),
            updateApiEntity.getEndpointGroups()
        );
        // Validate and clean logging
        updateApiEntity.setAnalytics(
            analyticsValidationService.validateAndSanitize(executionContext, updateApiEntity.getType(), updateApiEntity.getAnalytics())
        );
        // Validate and clean flow
        updateApiEntity.setFlows(
            flowValidationDomainService.validateAndSanitizeHttpV4(
                updateApiEntity.getType(),
                updateApiEntity.getFlows(),
                ApiResourceNames.from(updateApiEntity.getResources())
            )
        );

        // Validate and clean plans
        updateApiEntity.setPlans(
            planValidationService.validateAndSanitize(
                updateApiEntity.getType(),
                updateApiEntity.getPlans(),
                ApiResourceNames.from(updateApiEntity.getResources())
            )
        );

        // Validate path parameters
        flowValidationDomainService.validatePathParameters(
            updateApiEntity.getType(),
            (updateApiEntity.getFlows() != null ? updateApiEntity.getFlows().stream() : Stream.empty()),
            getPlansFlows(updateApiEntity.getPlans())
        );

        // Validate and clean resources
        updateApiEntity.setResources(validateAndSanitize(updateApiEntity.getResources()));

        this.validateDynamicProperties(updateApiEntity.getServices() != null ? updateApiEntity.getServices().getDynamicProperty() : null);
    }

    @Override
    public void validateAndSanitizeImportApiForCreation(
        final ExecutionContext executionContext,
        final ApiEntity apiEntity,
        final PrimaryOwnerEntity primaryOwnerEntity
    ) {
        // Validate version
        this.validateDefinitionVersion(null, apiEntity.getDefinitionVersion());
        // Validate API Type
        this.validateApiType(null, apiEntity.getType());
        // Validate and clean lifecycle state. In creation, lifecycle state can't be set.
        apiEntity.setLifecycleState(null);
        // Validate and clean tags
        apiEntity.setTags(tagsValidationService.validateAndSanitize(executionContext, null, apiEntity.getTags()));
        // Validate and clean groups
        apiEntity.setGroups(
            groupValidationService.validateAndSanitize(executionContext, null, apiEntity.getGroups(), null, primaryOwnerEntity, true)
        );
        // Validate and clean listeners
        // ApiEntity.getListeners() is a plain Lombok getter (returns null when unset); unlike definition-layer models
        // whose getters coalesce null → List.of(), an explicit null guard is required here before delegating.
        if (apiEntity.getListeners() == null) {
            throw new ListenerMissingException();
        }
        apiEntity.setListeners(
            listenerValidationService.validateAndSanitizeHttpV4(
                executionContext,
                null,
                apiEntity.getListeners(),
                apiEntity.getEndpointGroups()
            )
        );
        // Validate and clean endpoints
        validateKafkaClusterBindingDomainService.validateConnectionsAreSet(apiEntity.getEndpointGroups());
        apiEntity.setEndpointGroups(
            endpointGroupsValidationService.validateAndSanitizeHttpV4(apiEntity.getType(), apiEntity.getEndpointGroups())
        );
        validateClusterBindingPermission(executionContext, null, apiEntity.getEndpointGroups());
        validateSecretReferences(executionContext, null, apiEntity);
        validateKafkaClusterBindingDomainService.validate(executionContext.getEnvironmentId(), apiEntity.getEndpointGroups());
        // Validate and clean logging
        apiEntity.setAnalytics(
            analyticsValidationService.validateAndSanitize(executionContext, apiEntity.getType(), apiEntity.getAnalytics())
        );
        // Validate and clean flow
        apiEntity.setFlows(
            flowValidationService.validateAndSanitize(
                apiEntity.getType(),
                apiEntity.getFlows(),
                ApiResourceNames.from(apiEntity.getResources())
            )
        );

        // Validate and clean plans
        apiEntity.setPlans(
            planValidationService.validateAndSanitize(
                apiEntity.getType(),
                apiEntity.getPlans(),
                ApiResourceNames.from(apiEntity.getResources())
            )
        );

        // Validate path parameters
        flowValidationDomainService.validatePathParameters(
            apiEntity.getType(),
            (apiEntity.getFlows() != null ? apiEntity.getFlows().stream() : Stream.empty()),
            getPlansFlows(apiEntity.getPlans())
        );

        // Validate and clean resources
        apiEntity.setResources(validateAndSanitize(apiEntity.getResources()));

        // Sanitize Description
        apiEntity.setDescription(HtmlSanitizer.sanitize(apiEntity.getDescription()));

        this.validateDynamicProperties(apiEntity.getServices() != null ? apiEntity.getServices().getDynamicProperty() : null);
    }

    @Override
    public boolean canDeploy(ExecutionContext executionContext, Api api) {
        String apiId = api.getId();
        // Contributed plans stand for the stored ones, as in the deployment; the plans of the API's products still count.
        boolean hasPublishedOrDeprecatedPlan = contributedPlans(executionContext, api)
            .map(plans ->
                plans
                    .stream()
                    .anyMatch(plan -> PlanStatus.PUBLISHED.equals(plan.getStatus()) || PlanStatus.DEPRECATED.equals(plan.getStatus()))
            )
            .orElseGet(() ->
                planSearchService
                    .findByApi(executionContext, apiId, false)
                    .stream()
                    .anyMatch(
                        planEntity ->
                            PlanStatus.PUBLISHED.equals(planEntity.getPlanStatus()) ||
                            PlanStatus.DEPRECATED.equals(planEntity.getPlanStatus())
                    )
            );
        if (hasPublishedOrDeprecatedPlan) {
            return true;
        }
        String environmentId = executionContext.getEnvironmentId();
        return apiProductQueryService
            .findByApiId(apiId)
            .stream()
            .filter(product -> Objects.equals(product.getEnvironmentId(), environmentId))
            .anyMatch(product -> hasPublishedOrDeprecatedPlanForApiProduct(executionContext, product.getId()));
    }

    /** The plans a module contributes to the deployment, asked of the v4 HTTP APIs only, as the deployment event does. */
    private Optional<List<Plan>> contributedPlans(ExecutionContext executionContext, Api api) {
        if (api.getDefinitionVersion() != DefinitionVersion.V4 || api.getType() == ApiType.NATIVE || api.getType() == ApiType.EDGE) {
            return Optional.empty();
        }
        try {
            var definition = objectMapper.readValue(api.getDefinition(), io.gravitee.definition.model.v4.Api.class);
            return deploymentContributions.plans(executionContext.getOrganizationId(), api.getEnvironmentId(), definition);
        } catch (JsonProcessingException e) {
            throw new TechnicalManagementException(String.format("Failed to read the definition of API [%s]", api.getId()), e);
        }
    }

    private boolean hasPublishedOrDeprecatedPlanForApiProduct(ExecutionContext executionContext, String apiProductId) {
        return planSearchService
            .findByApiProduct(executionContext, apiProductId)
            .stream()
            .anyMatch(
                planEntity ->
                    PlanStatus.PUBLISHED.equals(planEntity.getPlanStatus()) || PlanStatus.DEPRECATED.equals(planEntity.getPlanStatus())
            );
    }

    // The caller is the authenticated user, as for the permission filter: an org admin passes, a call without one adds no binding.
    private void validateClusterBindingPermission(
        ExecutionContext executionContext,
        List<EndpointGroup> previousEndpointGroups,
        List<EndpointGroup> endpointGroups
    ) {
        clusterBindingPermissionDomainService.validate(
            executionContext.getOrganizationId(),
            executionContext.getEnvironmentId(),
            getAuthenticatedUsername(),
            ClusterBoundApisQueryService.messageClusterUses(previousEndpointGroups, objectMapper),
            ClusterBoundApisQueryService.messageClusterUses(endpointGroups, objectMapper)
        );
    }

    // Part by part, so a reference the update moves from a plan into the API's own flows counts as added.
    private void validateSecretReferencesOfUpdate(ExecutionContext executionContext, ApiEntity existingApi, UpdateApiEntity api) {
        validateSecretReferences(executionContext, existingApi.getListeners(), api.getListeners());
        validateSecretReferences(executionContext, existingApi.getEndpointGroups(), api.getEndpointGroups());
        validateSecretReferences(executionContext, existingApi.getProperties(), api.getProperties());
        validateSecretReferences(executionContext, existingApi.getResources(), api.getResources());
        validateSecretReferences(executionContext, existingApi.getPlans(), api.getPlans());
        validateSecretReferences(executionContext, existingApi.getFlows(), api.getFlows());
        validateSecretReferences(executionContext, existingApi.getResponseTemplates(), api.getResponseTemplates());
        validateSecretReferences(executionContext, existingApi.getServices(), api.getServices());
    }

    private void validateSecretReferences(ExecutionContext executionContext, Object previousApi, Object api) {
        secretReferencePermissionDomainService.validate(
            executionContext.getOrganizationId(),
            executionContext.getEnvironmentId(),
            getAuthenticatedUsername(),
            previousApi,
            api
        );
    }

    public void validateDynamicProperties(Service dynamicProperties) {
        if (dynamicProperties == null) {
            return;
        }
        if (isBlank(dynamicProperties.getType())) {
            log.debug("Dynamic properties requires a type");
            throw new DynamicPropertiesInvalidException(dynamicProperties.getType());
        }

        if (dynamicProperties.isEnabled()) {
            dynamicProperties.setConfiguration(
                this.apiServicePluginService.validateApiServiceConfiguration(
                    dynamicProperties.getType(),
                    LegacySslConfigurationNormalizer.normalizeLegacySslNoneValues(
                        dynamicProperties.getType(),
                        dynamicProperties.getConfiguration()
                    )
                )
            );
        }
    }

    public List<Resource> validateAndSanitize(List<Resource> resources) {
        return resourcesValidationService.validateAndSanitize(resources);
    }

    private Stream<Flow> getPlansFlows(Set<PlanEntity> plans) {
        if (plans == null) {
            return Stream.empty();
        }
        return plans.stream().flatMap(plan -> plan.getFlows() == null ? Stream.empty() : plan.getFlows().stream());
    }

    private void validateDefinitionVersion(final DefinitionVersion oldDefinitionVersion, final DefinitionVersion newDefinitionVersion) {
        if (newDefinitionVersion != DefinitionVersion.V4) {
            throw new InvalidDataException("Definition version is unsupported, should be V4 or higher");
        }
        if (oldDefinitionVersion != null && oldDefinitionVersion.asInteger() > newDefinitionVersion.asInteger()) {
            // not allowed downgrading definition version
            throw new DefinitionVersionException();
        }
    }

    private void validateApiType(final ApiType oldApiType, final ApiType newApiType) {
        if (newApiType == null) {
            throw new InvalidDataException("ApiType cannot be null.");
        }
        if (oldApiType != null && oldApiType != newApiType) {
            // not allowed changing API Type
            throw new ApiTypeException();
        }
    }

    private ApiLifecycleState validateAndSanitizeLifecycleState(final ApiEntity existingApiEntity, final UpdateApiEntity updateApiEntity) {
        var existingState = existingApiEntity.getLifecycleState();
        var newState = updateApiEntity.getLifecycleState();

        if (newState == null) {
            return existingState;
        }

        if (existingState == newState) {
            return existingState;
        }

        return switch (existingState) {
            case DEPRECATED -> {
                if (newState != ARCHIVED) {
                    throw new LifecycleStateChangeNotAllowedException(newState.name());
                }
                yield newState;
            }
            case ARCHIVED -> {
                throw new LifecycleStateChangeNotAllowedException(newState.name());
            }
            case UNPUBLISHED -> {
                if (newState == CREATED) {
                    throw new LifecycleStateChangeNotAllowedException(newState.name());
                }
                yield newState;
            }
            case CREATED -> {
                if (existingApiEntity.getWorkflowState() == WorkflowState.IN_REVIEW) {
                    throw new LifecycleStateChangeNotAllowedException(newState.name());
                }
                yield newState;
            }
            default -> newState;
        };
    }
}
