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
package io.gravitee.apim.core.api.domain_service.import_definition;

import static io.gravitee.apim.core.api.domain_service.ApiIndexerDomainService.oneShotIndexation;
import static io.gravitee.apim.core.utils.CollectionUtils.stream;

import io.gravitee.apim.core.DomainService;
import io.gravitee.apim.core.api.domain_service.ApiIdsCalculatorDomainService;
import io.gravitee.apim.core.api.domain_service.ApiImportDomainService;
import io.gravitee.apim.core.api.domain_service.ApiMetadataDomainService;
import io.gravitee.apim.core.api.domain_service.CategoryDomainService;
import io.gravitee.apim.core.api.domain_service.CreateApiDomainService;
import io.gravitee.apim.core.api.domain_service.ValidateApiDomainService;
import io.gravitee.apim.core.api.domain_service.property.PropertyDomainService;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.api.model.ApiWithFlows;
import io.gravitee.apim.core.api.model.NewApiMetadata;
import io.gravitee.apim.core.api.model.factory.ApiModelFactory;
import io.gravitee.apim.core.api.model.import_definition.ApiExport;
import io.gravitee.apim.core.api.model.import_definition.ApiMember;
import io.gravitee.apim.core.api.model.import_definition.ImportDefinition;
import io.gravitee.apim.core.api.model.import_definition.ImportDefinitionSubEntityProcessor;
import io.gravitee.apim.core.api.model.property.EncryptableProperty;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.documentation.domain_service.CreateApiDocumentationDomainService;
import io.gravitee.apim.core.documentation.domain_service.DocumentationValidationDomainService;
import io.gravitee.apim.core.documentation.domain_service.PageSourceDomainService;
import io.gravitee.apim.core.documentation.exception.InvalidPageParentException;
import io.gravitee.apim.core.documentation.model.Page;
import io.gravitee.apim.core.group.domain_service.ImportApiGroupsDomainService;
import io.gravitee.apim.core.media.model.Media;
import io.gravitee.apim.core.membership.domain_service.ApiPrimaryOwnerFactory;
import io.gravitee.apim.core.membership.model.PrimaryOwnerEntity;
import io.gravitee.apim.core.metadata.crud_service.MetadataCrudService;
import io.gravitee.apim.core.metadata.model.Metadata;
import io.gravitee.apim.core.metadata.model.MetadataId;
import io.gravitee.apim.core.plan.domain_service.CreatePlanDomainService;
import io.gravitee.apim.core.plan.model.PlanWithFlows;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.definition.model.v4.property.Property;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.UuidString;
import io.gravitee.rest.api.service.exceptions.UserNotFoundException;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import lombok.CustomLog;

/**
 * @author Yann TAVERNIER (yann.tavernier at graviteesource.com)
 * @author GraviteeSource Team
 */
@CustomLog
@DomainService
public class ImportDefinitionCreateDomainService {

    private final ApiImportDomainService apiImportDomainService;
    private final ApiPrimaryOwnerFactory apiPrimaryOwnerFactory;
    private final CreateApiDomainService createApiDomainService;
    private final ValidateApiDomainService validateApiDomainService;
    private final ApiMetadataDomainService apiMetadataDomainService;
    private final CreatePlanDomainService createPlanDomainService;
    private final CreateApiDocumentationDomainService createApiDocumentationDomainService;
    private final ApiIdsCalculatorDomainService apiIdsCalculatorDomainService;
    private final MetadataCrudService metadataCrudService;
    private final DocumentationValidationDomainService documentationValidationDomainService;
    private final CategoryDomainService categoryDomainService;
    private final ImportApiGroupsDomainService importApiGroupsDomainService;
    private final ImportDefinitionPageParentValidationDomainService pageParentValidationDomainService;
    private final PageSourceDomainService pageSourceDomainService;
    private final PropertyDomainService propertyDomainService;

    public ImportDefinitionCreateDomainService(
        ApiImportDomainService apiImportDomainService,
        ApiPrimaryOwnerFactory apiPrimaryOwnerFactory,
        CreateApiDomainService createApiDomainService,
        ValidateApiDomainService validateApiDomainService,
        ApiMetadataDomainService apiMetadataDomainService,
        CreatePlanDomainService createPlanDomainService,
        CreateApiDocumentationDomainService createApiDocumentationDomainService,
        ApiIdsCalculatorDomainService apiIdsCalculatorDomainService,
        MetadataCrudService metadataCrudService,
        DocumentationValidationDomainService documentationValidationDomainService,
        CategoryDomainService categoryDomainService,
        ImportApiGroupsDomainService importApiGroupsDomainService,
        ImportDefinitionPageParentValidationDomainService pageParentValidationDomainService,
        PageSourceDomainService pageSourceDomainService,
        PropertyDomainService propertyDomainService
    ) {
        this.apiImportDomainService = apiImportDomainService;
        this.apiPrimaryOwnerFactory = apiPrimaryOwnerFactory;
        this.createApiDomainService = createApiDomainService;
        this.validateApiDomainService = validateApiDomainService;
        this.apiMetadataDomainService = apiMetadataDomainService;
        this.createPlanDomainService = createPlanDomainService;
        this.createApiDocumentationDomainService = createApiDocumentationDomainService;
        this.apiIdsCalculatorDomainService = apiIdsCalculatorDomainService;
        this.metadataCrudService = metadataCrudService;
        this.documentationValidationDomainService = documentationValidationDomainService;
        this.categoryDomainService = categoryDomainService;
        this.importApiGroupsDomainService = importApiGroupsDomainService;
        this.pageParentValidationDomainService = pageParentValidationDomainService;
        this.pageSourceDomainService = pageSourceDomainService;
        this.propertyDomainService = propertyDomainService;
    }

    public ApiWithFlows create(AuditInfo auditInfo, ImportDefinition importDefinition) {
        // A new API has no stored secret to restore over the placeholder of an exported definition: fail before anything is written
        stream(importDefinition.getPages()).forEach(pageSourceDomainService::rejectSensitivePlaceholders);
        var environmentId = auditInfo.environmentId();
        var organizationId = auditInfo.organizationId();
        var primaryOwnerId = Optional.ofNullable(importDefinition)
            .map(ImportDefinition::getApiExport)
            .map(ApiExport::getPrimaryOwner)
            .map(PrimaryOwnerEntity::id)
            .orElse(auditInfo.actor().userId());
        PrimaryOwnerEntity primaryOwner = resolvePrimaryOwner(organizationId, environmentId, primaryOwnerId, auditInfo);
        var apiWithIds = apiIdsCalculatorDomainService.recalculateApiDefinitionIds(environmentId, importDefinition);
        var apiExport = apiWithIds.getApiExport();
        propertyDomainService.validateClassification(List.of(), encryptableProperties(apiExport.getProperties()));
        // Groups are resolved/created only after API validation passes to avoid orphaned groups on failure.
        var groupNames = apiExport.getGroups();
        apiExport.setGroups(null);

        var api = ApiModelFactory.fromApiExport(apiExport, environmentId);
        var apiWithResolvedCategories = resolveCategoriesForImport(api, environmentId);
        var createdApi = createApiDomainService.create(
            apiWithResolvedCategories,
            primaryOwner,
            auditInfo,
            apiToValidate -> {
                var validated = validateApiDomainService.validateAndSanitizeForCreation(
                    apiToValidate,
                    primaryOwner,
                    environmentId,
                    organizationId
                );
                // Merge resolved group IDs with groups validation added (defaults, primary-owner group)
                var resolvedGroupIds = importApiGroupsDomainService.resolveOrCreateGroupIds(groupNames, auditInfo);
                var mergedGroups = mergeGroups(validated.getGroups(), resolvedGroupIds);
                return validated.toBuilder().groups(mergedGroups).build();
            },
            oneShotIndexation(auditInfo)
        );

        new ImportDefinitionSubEntityProcessor(createdApi.getId())
            .addSubEntity("Metadata", () -> createMetadata(importDefinition.getMetadata(), createdApi.getId(), auditInfo))
            .addSubEntity("Pages", () -> createPages(importDefinition.getPages(), createdApi.getId(), auditInfo))
            .addSubEntity("Plans", () -> createPlans(importDefinition.getPlans(), createdApi, auditInfo))
            .addSubEntity("Media", () ->
                createMedias(importDefinition.getApiMedia(), createdApi.getId(), new ExecutionContext(organizationId, environmentId))
            )
            .addSubEntity("Members", () -> createMembers(importDefinition.getMembers(), createdApi.getId()))
            .process();

        return createdApi;
    }

    private Api resolveCategoriesForImport(Api api, String environmentId) {
        if (api.getCategories() == null || api.getCategories().isEmpty()) {
            return api;
        }
        var resolvedIds = categoryDomainService.resolveToCategoryIds(environmentId, api.getCategories());
        return resolvedIds != null ? api.toBuilder().categories(resolvedIds).build() : api;
    }

    /**
     * Null-safe union of two group ID sets.
     * Validation may have added default groups and/or primary-owner group; resolved groups come from the import.
     */
    private Set<String> mergeGroups(Set<String> fromValidation, Set<String> fromImport) {
        if (fromValidation == null && fromImport == null) {
            return null;
        }
        var merged = new HashSet<String>();
        if (fromValidation != null) {
            merged.addAll(fromValidation);
        }
        if (fromImport != null) {
            merged.addAll(fromImport);
        }
        return merged.isEmpty() ? null : merged;
    }

    private PrimaryOwnerEntity resolvePrimaryOwner(
        String organizationId,
        String environmentId,
        String primaryOwnerId,
        AuditInfo auditInfo
    ) {
        try {
            return apiPrimaryOwnerFactory.createForNewApi(organizationId, environmentId, primaryOwnerId);
        } catch (UserNotFoundException unfe) {
            return apiPrimaryOwnerFactory.createForNewApi(organizationId, environmentId, auditInfo.actor().userId());
        }
    }

    private void createMetadata(Set<NewApiMetadata> metadataSet, String apiId, AuditInfo auditInfo) {
        if (metadataSet != null) {
            metadataSet
                .stream()
                .map(metadata -> metadata.toBuilder().apiId(apiId).build())
                .forEach(metadata ->
                    metadataCrudService
                        .findById(
                            MetadataId.builder().key(metadata.getKey()).referenceId(apiId).referenceType(Metadata.ReferenceType.API).build()
                        )
                        .ifPresentOrElse(
                            existingMetadata ->
                                apiMetadataDomainService.update(
                                    existingMetadata.toBuilder().name(metadata.getName()).value(metadata.getValue()).build(),
                                    auditInfo
                                ),
                            () -> apiMetadataDomainService.create(metadata, auditInfo)
                        )
                );
        }
    }

    private void createPlans(Set<PlanWithFlows> plans, ApiWithFlows api, AuditInfo auditInfo) {
        if (plans != null) {
            plans
                .stream()
                .map(plan -> plan.toBuilder().referenceId(api.getId()).build())
                .forEach(plan -> createPlanDomainService.create(plan, plan.getFlows(), api.toApi(), auditInfo));
        }
    }

    private void createPages(List<Page> pages, String apiId, AuditInfo auditInfo) {
        if (pages != null) {
            var now = Date.from(TimeProvider.now().toInstant());
            var preparedPages = pages
                .stream()
                .map(page ->
                    page
                        .toBuilder()
                        .id(page.getId() == null ? UuidString.generateRandom() : page.getId())
                        .crossId(page.getCrossId() == null ? UuidString.generateRandom() : page.getCrossId())
                        .referenceType(Page.ReferenceType.API)
                        .referenceId(apiId)
                        .createdAt(now)
                        .updatedAt(now)
                        .build()
                )
                .toList();
            pageParentValidationDomainService.validate(preparedPages);
            preparedPages
                .stream()
                .map(page -> {
                    if (page.getParentId() != null) {
                        validatePageParent(preparedPages, page.getParentId());
                    }
                    return documentationValidationDomainService.validateAndSanitizeForCreation(page, auditInfo.organizationId(), false);
                })
                .forEach(page -> createApiDocumentationDomainService.createPage(page, auditInfo));
        }
    }

    private void validatePageParent(List<Page> pages, String parentId) {
        pages
            .stream()
            .filter(parent -> parentId.equals(parent.getId()))
            .findFirst()
            .ifPresent(parent -> {
                if (!(parent.isFolder() || parent.isRoot())) {
                    throw new InvalidPageParentException(parent.getId());
                }
            });
    }

    private void createMedias(List<Media> mediaList, String apiId, ExecutionContext executionContext) {
        if (mediaList != null) {
            apiImportDomainService.createMedias(mediaList, apiId, executionContext);
        }
    }

    private void createMembers(Set<ApiMember> members, String apiId) {
        if (members != null) {
            apiImportDomainService.createMembers(members, apiId);
        }
    }

    private static List<EncryptableProperty> encryptableProperties(List<Property> properties) {
        return properties == null
            ? List.of()
            : properties.stream().filter(Objects::nonNull).map(EncryptableProperty::fromProperty).toList();
    }
}
