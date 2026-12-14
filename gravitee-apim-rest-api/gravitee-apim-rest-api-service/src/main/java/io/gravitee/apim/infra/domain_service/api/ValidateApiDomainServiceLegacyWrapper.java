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
package io.gravitee.apim.infra.domain_service.api;

import io.gravitee.apim.core.api.domain_service.ApiLifecycleStateDomainService;
import io.gravitee.apim.core.api.domain_service.CategoryDomainService;
import io.gravitee.apim.core.api.domain_service.GroupValidationService;
import io.gravitee.apim.core.api.domain_service.ValidateApiDomainService;
import io.gravitee.apim.core.api.exception.ApiNotFoundException;
import io.gravitee.apim.core.api.exception.NativeProtocolChangeNotAllowedException;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.cluster.domain_service.ClusterBindingPermissionDomainService;
import io.gravitee.apim.core.cluster.domain_service.ValidateApiClusterBindingService;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.flow.domain_service.ApiResourceNames;
import io.gravitee.apim.core.flow.domain_service.FlowValidationDomainService;
import io.gravitee.apim.core.membership.model.PrimaryOwnerEntity;
import io.gravitee.apim.core.secret.domain_service.SecretReferencePermissionDomainService;
import io.gravitee.apim.infra.adapter.ApiAdapter;
import io.gravitee.apim.infra.adapter.PrimaryOwnerAdapter;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.definition.model.v4.ApiType;
import io.gravitee.definition.model.v4.nativeapi.NativeAnalytics;
import io.gravitee.definition.model.v4.nativeapi.NativeApi;
import io.gravitee.rest.api.idp.api.authentication.UserDetails;
import io.gravitee.rest.api.sanitizer.HtmlSanitizer;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.v4.validation.ApiValidationService;
import io.gravitee.rest.api.service.v4.validation.EndpointGroupsValidationService;
import io.gravitee.rest.api.service.v4.validation.ListenerValidationService;
import io.gravitee.rest.api.service.v4.validation.ResourcesValidationService;
import io.gravitee.rest.api.service.v4.validation.TagsValidationService;
import java.util.Collections;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.AllArgsConstructor;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

@AllArgsConstructor
@Service
public class ValidateApiDomainServiceLegacyWrapper implements ValidateApiDomainService {

    private final ApiValidationService apiValidationService;
    private final CategoryDomainService categoryDomainService;
    private final FlowValidationDomainService flowValidationDomainService;
    private final TagsValidationService tagsValidationService;
    private final GroupValidationService groupValidationService;
    private final ListenerValidationService listenerValidationService;
    private final EndpointGroupsValidationService endpointGroupsValidationService;
    private final ResourcesValidationService resourcesValidationService;
    private final ApiLifecycleStateDomainService apiLifecycleStateDomainService;
    private final ClusterBindingPermissionDomainService clusterBindingPermissionDomainService;
    private final ValidateApiClusterBindingService validateApiClusterBindingService;
    private final SecretReferencePermissionDomainService secretReferencePermissionDomainService;

    @Override
    public Api validateAndSanitizeForCreation(Api api, PrimaryOwnerEntity primaryOwner, String environmentId, String organizationId) {
        if (api.getDefinitionVersion() != DefinitionVersion.V4) {
            throw new ValidationDomainException("Definition not supported, should be V4");
        }

        if (api.getType() == ApiType.NATIVE) {
            this.validateAndSanitizeNativeV4ForCreation(api, primaryOwner, environmentId, organizationId);
        } else {
            this.validateAndSanitizeHttpV4ForCreation(api, primaryOwner, environmentId, organizationId);
        }

        api.setCategories(categoryDomainService.toCategoryId(api, environmentId));

        return api;
    }

    @Override
    public Api validateAndSanitizeForUpdate(
        Api existingApi,
        Api apiToBeUpdated,
        PrimaryOwnerEntity primaryOwner,
        String environmentId,
        String organizationId
    ) {
        if (!Objects.equals(existingApi.getEnvironmentId(), environmentId)) {
            throw new ApiNotFoundException(existingApi.getId());
        }
        if (existingApi.getDefinitionVersion() != DefinitionVersion.V4) {
            throw new ValidationDomainException("Definition not supported, should be V4");
        }
        if (existingApi.getType() == ApiType.NATIVE && apiToBeUpdated.getApiDefinitionValue() instanceof NativeApi nativeApi) {
            return validateAndSanitizeNativeV4ForUpdate(
                existingApi,
                apiToBeUpdated,
                nativeApi,
                primaryOwner,
                environmentId,
                organizationId
            );
        } else {
            throw new ValidationDomainException("Only Native V4 APIs are currently supported");
        }
    }

    private void validateAndSanitizeHttpV4ForCreation(
        final Api api,
        PrimaryOwnerEntity primaryOwner,
        String environmentId,
        String organizationId
    ) {
        var newApiEntity = ApiAdapter.INSTANCE.toNewApiEntity(api);

        apiValidationService.validateAndSanitizeNewApi(
            new ExecutionContext(organizationId, environmentId),
            newApiEntity,
            PrimaryOwnerAdapter.INSTANCE.toRestEntity(primaryOwner)
        );

        api.setName(newApiEntity.getName());
        api.setVersion(newApiEntity.getApiVersion());
        api.setType(newApiEntity.getType());
        api.setDescription(newApiEntity.getDescription());
        api.setGroups(newApiEntity.getGroups());
        api.setTags(newApiEntity.getTags());

        api.getApiDefinitionHttpV4().setListeners(newApiEntity.getListeners());
        api.getApiDefinitionHttpV4().setEndpointGroups(newApiEntity.getEndpointGroups());
        api.getApiDefinitionHttpV4().setAnalytics(newApiEntity.getAnalytics());
        api.getApiDefinitionHttpV4().setFlowExecution(newApiEntity.getFlowExecution());
        api.getApiDefinitionHttpV4().setFailover(newApiEntity.getFailover());

        api.getApiDefinitionHttpV4().setResources(apiValidationService.validateAndSanitize(api.getApiDefinitionHttpV4().getResources()));

        var sanitizedFlows = flowValidationDomainService.validateAndSanitizeHttpV4(
            api.getType(),
            newApiEntity.getFlows(),
            ApiResourceNames.fromHttpV4(api)
        );
        api.getApiDefinitionHttpV4().setFlows(sanitizedFlows);

        apiValidationService.validateDynamicProperties(
            api.getApiDefinitionHttpV4().getServices() != null ? api.getApiDefinitionHttpV4().getServices().getDynamicProperty() : null
        );
        // NewApiEntity has no properties, resources, services or response templates, which an import or a promotion carries.
        validateSecretReferences(new ExecutionContext(organizationId, environmentId), null, api.getApiDefinitionHttpV4());
    }

    private void validateAndSanitizeNativeV4ForCreation(
        final Api newApi,
        PrimaryOwnerEntity primaryOwner,
        String environmentId,
        String organizationId
    ) {
        if (newApi.getType() == ApiType.NATIVE && newApi.getApiDefinitionValue() instanceof NativeApi nativeApi) {
            var executionContext = new ExecutionContext(organizationId, environmentId);

            // Clean description
            newApi.setDescription(HtmlSanitizer.sanitize(newApi.getDescription()));

            // Validate tags
            newApi.setTags(tagsValidationService.validateAndSanitize(executionContext, null, newApi.getTags()));

            // Validate groups
            newApi.setGroups(groupValidationService.validateAndSanitize(newApi.getGroups(), newApi.getEnvironmentId(), primaryOwner, true));

            // Validate and clean definition
            newApi.setApiDefinitionValue(validateAndSanitizeNativeV4Definition(nativeApi, executionContext));

            validateClusterBindingPermission(executionContext, null, nativeApi);
            validateSecretReferences(executionContext, null, nativeApi);
            validateApiClusterBindingService.validateSavable(environmentId, ApiType.NATIVE, null, nativeApi.getEndpointGroups());
        } else {
            throw new ValidationDomainException("Api type not supported, should be NATIVE");
        }
    }

    private Api validateAndSanitizeNativeV4ForUpdate(
        final Api existingApi,
        Api toBeUpdatedApi,
        NativeApi nativeApiToBeUpdated,
        PrimaryOwnerEntity primaryOwner,
        String environmentId,
        String organizationId
    ) {
        var executionContext = new ExecutionContext(organizationId, environmentId);

        validateNativeProtocolUnchanged(existingApi, nativeApiToBeUpdated);

        // Clean description
        toBeUpdatedApi.setDescription(HtmlSanitizer.sanitize(toBeUpdatedApi.getDescription()));

        // Validate tags
        toBeUpdatedApi.setTags(tagsValidationService.validateAndSanitize(executionContext, null, toBeUpdatedApi.getTags()));

        // Validate groups
        toBeUpdatedApi.setGroups(
            groupValidationService.validateAndSanitize(toBeUpdatedApi.getGroups(), toBeUpdatedApi.getEnvironmentId(), primaryOwner, false)
        );

        // Validate categories
        toBeUpdatedApi.setCategories(categoryDomainService.toCategoryId(toBeUpdatedApi, environmentId));

        // Lifecycle state
        toBeUpdatedApi.setApiLifecycleState(
            apiLifecycleStateDomainService.validateAndSanitizeForUpdate(
                toBeUpdatedApi.getId(),
                existingApi.getApiLifecycleState(),
                toBeUpdatedApi.getApiLifecycleState()
            )
        );

        // Validate and clean definition
        NativeApi newDefinition = validateAndSanitizeNativeV4Definition(nativeApiToBeUpdated, executionContext);

        validateClusterBindingPermission(executionContext, existingApi.getApiDefinitionNativeV4(), newDefinition);
        validateSecretReferences(executionContext, existingApi.getApiDefinitionNativeV4(), newDefinition);
        validateApiClusterBindingService.validateSavable(
            environmentId,
            ApiType.NATIVE,
            existingApi.getApiDefinitionNativeV4() == null ? null : existingApi.getApiDefinitionNativeV4().getEndpointGroups(),
            newDefinition.getEndpointGroups()
        );

        toBeUpdatedApi.setApiDefinitionValue(newDefinition);

        return toBeUpdatedApi;
    }

    // The flows of the plans are only validated when a plan is written: with another protocol, the gateway would silently skip some of
    // their steps, such as the entrypointConnect ones of a Kafka plan on an MQTT API.
    private static void validateNativeProtocolUnchanged(Api existingApi, NativeApi newDefinition) {
        var existingDefinition = existingApi.getApiDefinitionNativeV4();
        if (existingDefinition == null) {
            return;
        }
        var currentTypes = listenerTypes(existingDefinition);
        var newTypes = listenerTypes(newDefinition);
        if (!currentTypes.isEmpty() && !newTypes.isEmpty() && Collections.disjoint(currentTypes, newTypes)) {
            throw new NativeProtocolChangeNotAllowedException(existingApi.getId(), currentTypes, newTypes);
        }
    }

    private static Set<String> listenerTypes(NativeApi definition) {
        return definition
            .getListeners()
            .stream()
            .map(listener -> listener.getType().getLabel())
            .collect(Collectors.toSet());
    }

    // The caller is the authenticated user, as for the permission filter: an org admin passes, a call without one adds no binding.
    private void validateClusterBindingPermission(ExecutionContext executionContext, NativeApi previousDefinition, NativeApi definition) {
        clusterBindingPermissionDomainService.validate(
            executionContext.getOrganizationId(),
            executionContext.getEnvironmentId(),
            authenticatedUsername(),
            previousDefinition,
            definition
        );
    }

    private void validateSecretReferences(ExecutionContext executionContext, Object previousDefinition, Object definition) {
        secretReferencePermissionDomainService.validate(
            executionContext.getOrganizationId(),
            executionContext.getEnvironmentId(),
            authenticatedUsername(),
            previousDefinition,
            definition
        );
    }

    private static String authenticatedUsername() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getPrincipal() instanceof UserDetails userDetails
            ? userDetails.getUsername()
            : null;
    }

    private NativeApi validateAndSanitizeNativeV4Definition(NativeApi apiDefinition, ExecutionContext executionContext) {
        apiDefinition.setListeners(
            listenerValidationService.validateAndSanitizeNativeV4(
                executionContext,
                apiDefinition.getId(),
                apiDefinition.getListeners(),
                apiDefinition.getEndpointGroups()
            )
        );

        // Validate and clean endpoints
        apiDefinition.setEndpointGroups(endpointGroupsValidationService.validateAndSanitizeNativeV4(apiDefinition.getEndpointGroups()));

        // Validate and clean flows
        apiDefinition.setFlows(
            flowValidationDomainService.validateAndSanitizeNativeV4(
                apiDefinition.getFlows(),
                apiDefinition,
                FlowValidationDomainService.NativeFlowLevel.API
            )
        );

        apiDefinition.setAnalytics(validateAndSanitizeAnalytics(apiDefinition.getAnalytics()));

        apiDefinition.setResources(apiValidationService.validateAndSanitize(apiDefinition.getResources()));

        apiValidationService.validateDynamicProperties(
            apiDefinition.getServices() != null ? apiDefinition.getServices().getDynamicProperty() : null
        );

        return apiDefinition;
    }

    private NativeAnalytics validateAndSanitizeAnalytics(NativeAnalytics analytics) {
        if (analytics == null) {
            return new NativeAnalytics(); // defaults-true for both enabled and reporterMetricsEnabled
        }
        return analytics;
    }
}
