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
package io.gravitee.apim.core.api_product.use_case;

import static io.gravitee.apim.core.api_product.domain_service.ApiProductIndexerDomainService.oneShotIndexation;

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.api.domain_service.ApiStateDomainService;
import io.gravitee.apim.core.api_product.crud_service.ApiProductCrudService;
import io.gravitee.apim.core.api_product.domain_service.ApiProductIndexerDomainService;
import io.gravitee.apim.core.api_product.domain_service.ApiProductResourceValidationDomainService;
import io.gravitee.apim.core.api_product.domain_service.ApiProductTagDomainService;
import io.gravitee.apim.core.api_product.domain_service.DeployApiProductDomainService;
import io.gravitee.apim.core.api_product.domain_service.ValidateApiProductService;
import io.gravitee.apim.core.api_product.exception.ApiProductNotFoundException;
import io.gravitee.apim.core.api_product.model.ApiProduct;
import io.gravitee.apim.core.api_product.model.UpdateApiProduct;
import io.gravitee.apim.core.api_product.query_service.ApiProductQueryService;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.ApiProductAuditLogEntity;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.audit.model.AuditProperties;
import io.gravitee.apim.core.audit.model.event.ApiProductAuditEvent;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.license.domain_service.LicenseDomainService;
import io.gravitee.apim.core.membership.domain_service.ApiProductPrimaryOwnerDomainService;
import io.gravitee.apim.core.membership.domain_service.MembershipDomainService;
import io.gravitee.apim.core.membership.exception.ApiProductPrimaryOwnerNotFoundException;
import io.gravitee.apim.core.membership.model.PrimaryOwnerEntity;
import io.gravitee.apim.core.notification.domain_service.TriggerNotificationDomainService;
import io.gravitee.apim.core.notification.model.hook.ApiProductUpdatedHookContext;
import io.gravitee.apim.core.plan.crud_service.PlanCrudService;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.plan.query_service.PlanQueryService;
import io.gravitee.apim.core.secret.domain_service.SecretReferencePermissionDomainService;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.rest.api.model.MembershipReferenceType;
import io.gravitee.rest.api.model.v4.plan.GenericPlanEntity;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.exceptions.ForbiddenFeatureException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;

@UseCase
@RequiredArgsConstructor
@CustomLog
public class UpdateApiProductUseCase {

    private final ApiProductCrudService apiProductCrudService;
    private final AuditDomainService auditService;
    private final ApiProductQueryService apiProductQueryService;
    private final ValidateApiProductService validateApiProductService;
    private final ApiStateDomainService apiStateDomainService;
    private final LicenseDomainService licenseDomainService;
    private final ApiProductIndexerDomainService apiProductIndexerDomainService;
    private final ApiProductPrimaryOwnerDomainService apiProductPrimaryOwnerDomainService;
    private final TriggerNotificationDomainService triggerNotificationDomainService;
    private final PlanQueryService planQueryService;
    private final PlanCrudService planCrudService;
    private final ApiProductTagDomainService apiProductTagDomainService;
    private final DeployApiProductDomainService deployApiProductDomainService;
    private final ApiProductResourceValidationDomainService apiProductResourceValidationDomainService;
    private final SecretReferencePermissionDomainService secretReferencePermissionDomainService;
    private final MembershipDomainService membershipDomainService;

    public Output execute(Input input) {
        if (!licenseDomainService.isApiProductDeploymentAllowed(input.auditInfo().organizationId())) {
            throw new ForbiddenFeatureException("api-product");
        }
        Optional<ApiProduct> existingApiProductOpt = apiProductQueryService.findById(input.apiProductId());
        if (existingApiProductOpt.isEmpty()) {
            throw new ApiProductNotFoundException(input.apiProductId());
        }
        ApiProduct existingApiProduct = existingApiProductOpt.get();
        if (!input.auditInfo().environmentId().equals(existingApiProduct.getEnvironmentId())) {
            throw new ApiProductNotFoundException(input.apiProductId());
        }

        apiProductResourceValidationDomainService.validate(input.updateApiProduct().getResources());

        ApiProduct beforeUpdate = existingApiProduct
            .toBuilder()
            .apiIds(existingApiProduct.getApiIds() != null ? new HashSet<>(existingApiProduct.getApiIds()) : null)
            .resources(existingApiProduct.getResources() == null ? null : new ArrayList<>(existingApiProduct.getResources()))
            .groups(existingApiProduct.getGroups() == null ? null : new HashSet<>(existingApiProduct.getGroups()))
            .build();

        UpdateApiProduct updateApiProduct = input.updateApiProduct();
        secretReferencePermissionDomainService.validate(
            input.auditInfo().organizationId(),
            input.auditInfo().environmentId(),
            input.auditInfo().actor().userId(),
            beforeUpdate,
            updateApiProduct
        );
        Set<String> apiIds = updateApiProduct.getApiIds();
        if (apiIds != null) {
            Set<String> newApiIds = apiIds.isEmpty() ? Set.of() : Set.copyOf(apiIds);
            Set<String> beforeIds = beforeUpdate.getApiIds() != null ? beforeUpdate.getApiIds() : Set.of();
            if (!apiIds.isEmpty()) {
                // The whole set is passed so a rule about the resulting product can see it; `beforeIds` says which
                // of them the product already held, so membership is judged on what this write adds.
                validateApiProductService.validateApiIdsForProduct(
                    input.auditInfo().environmentId(),
                    apiIds.stream().toList(),
                    beforeIds,
                    existingApiProduct.getKind()
                );
            }
            updateApiProduct.setApiIds(newApiIds);

            Set<String> removedApiIds = new HashSet<>(beforeIds);
            removedApiIds.removeAll(newApiIds);
            if (!removedApiIds.isEmpty()) {
                for (var api : validateApiProductService.getApisToUndeployOnRemoval(removedApiIds, input.apiProductId())) {
                    apiStateDomainService.stop(api, input.auditInfo());
                }
            }
        }

        if (updateApiProduct.getTags() != null) {
            apiProductTagDomainService.validateTagsOnUpdate(input.auditInfo(), existingApiProduct.getTags(), updateApiProduct.getTags());
            existingApiProduct.setTags(updateApiProduct.getTags().isEmpty() ? Set.of() : Set.copyOf(updateApiProduct.getTags()));
        }

        existingApiProduct.update(updateApiProduct);

        ApiProduct updated = apiProductCrudService.update(existingApiProduct);

        if (!Objects.equals(groupsOrEmpty(beforeUpdate), groupsOrEmpty(updated))) {
            // A group grants its members permissions on the product; they are cached per user.
            membershipDomainService.invalidatePermissionCache(
                new ExecutionContext(input.auditInfo().organizationId(), input.auditInfo().environmentId()),
                MembershipReferenceType.API_PRODUCT,
                updated.getId()
            );
        }

        autoCleanOrphanedPlanTags(updated, beforeUpdate.getTags());

        PrimaryOwnerEntity primaryOwner = null;
        try {
            primaryOwner = apiProductPrimaryOwnerDomainService.getApiProductPrimaryOwner(
                input.auditInfo().organizationId(),
                updated.getId()
            );
        } catch (ApiProductPrimaryOwnerNotFoundException ex) {
            log.debug("Failed to retrieve API Product primary owner, will index without primary owner", ex);
        }
        apiProductIndexerDomainService.index(oneShotIndexation(input.auditInfo()), updated, primaryOwner);

        if (hasApiMembershipChanged(beforeUpdate.getApiIds(), updated.getApiIds())) {
            deployMembershipChangeToGateway(input.auditInfo(), updated);
        }

        createAuditLog(beforeUpdate, updated, input.auditInfo());

        triggerNotificationDomainService.triggerApiProductNotification(
            input.auditInfo().organizationId(),
            input.auditInfo().environmentId(),
            new ApiProductUpdatedHookContext(updated.getId(), input.auditInfo().actor().userId())
        );
        return new Output(updated);
    }

    private static Set<String> groupsOrEmpty(ApiProduct apiProduct) {
        return apiProduct.getGroups() == null ? Set.of() : apiProduct.getGroups();
    }

    public record Input(String apiProductId, UpdateApiProduct updateApiProduct, AuditInfo auditInfo) {
        public static Input of(String apiProductId, UpdateApiProduct updateApiProduct, AuditInfo auditInfo) {
            return new Input(apiProductId, updateApiProduct, auditInfo);
        }
    }

    public record Output(ApiProduct apiProduct) {}

    /**
     * When tags are removed from the product, strip plan tags that are no longer present
     * in the product's tag set. Only triggers when at least one previously-existing tag
     * was removed (i.e. the effective set shrank or shifted).
     */
    private void autoCleanOrphanedPlanTags(ApiProduct updatedProduct, Set<String> previousProductTags) {
        Set<String> currentProductTags = updatedProduct.getTags();
        if (!hasRemovedTags(previousProductTags, currentProductTags)) {
            return;
        }

        planQueryService
            .findAllByReferenceIdAndReferenceType(updatedProduct.getId(), GenericPlanEntity.ReferenceType.API_PRODUCT)
            .forEach(plan -> removeOrphanedTagsFromPlan(plan, updatedProduct.getId(), currentProductTags));
    }

    private static boolean hasRemovedTags(Set<String> previousTags, Set<String> currentTags) {
        if (previousTags == null || previousTags.isEmpty()) {
            return false;
        }
        if (currentTags == null || currentTags.isEmpty()) {
            return true;
        }
        return !currentTags.containsAll(previousTags);
    }

    private void removeOrphanedTagsFromPlan(Plan plan, String productId, Set<String> currentProductTags) {
        var planDef = plan.getPlanDefinitionHttpV4();
        if (planDef == null || planDef.getTags() == null || planDef.getTags().isEmpty()) {
            return;
        }

        Set<String> cleanedTags = (currentProductTags == null || currentProductTags.isEmpty())
            ? Set.of()
            : planDef.getTags().stream().filter(currentProductTags::contains).collect(Collectors.toSet());
        if (cleanedTags.size() >= planDef.getTags().size()) {
            return;
        }

        log.info(
            "Auto-cleaning orphaned tags from plan [{}] of API Product [{}]: {} -> {}",
            plan.getId(),
            productId,
            planDef.getTags(),
            cleanedTags
        );
        planDef.setTags(cleanedTags.isEmpty() ? null : cleanedTags);
        planCrudService.update(plan);
    }

    private void deployMembershipChangeToGateway(AuditInfo auditInfo, ApiProduct updated) {
        try {
            validateApiProductService.validateForDeploy(updated);
            deployApiProductDomainService.deployApiList(auditInfo, updated);
        } catch (ValidationDomainException e) {
            log.warn("API Product [{}] membership was updated but not deployed to the gateway. {}", updated.getId(), e.getMessage());
        } catch (Exception e) {
            log.error("Unexpected error deploying API Product [{}] membership change to the gateway", updated.getId(), e);
        }
    }

    private static boolean hasApiMembershipChanged(Set<String> previousApiIds, Set<String> currentApiIds) {
        Set<String> previous = previousApiIds != null ? previousApiIds : Set.of();
        Set<String> current = currentApiIds != null ? currentApiIds : Set.of();
        return !previous.equals(current);
    }

    private void createAuditLog(ApiProduct before, ApiProduct after, AuditInfo auditInfo) {
        auditService.createApiProductAuditLog(
            ApiProductAuditLogEntity.builder()
                .organizationId(auditInfo.organizationId())
                .environmentId(auditInfo.environmentId())
                .event(ApiProductAuditEvent.API_PRODUCT_UPDATED)
                .apiProductId(after.getId())
                .actor(auditInfo.actor())
                .oldValue(before)
                .newValue(after)
                .createdAt(TimeProvider.now())
                .properties(Map.of(AuditProperties.API_PRODUCT, after.getId()))
                .build()
        );
    }
}
