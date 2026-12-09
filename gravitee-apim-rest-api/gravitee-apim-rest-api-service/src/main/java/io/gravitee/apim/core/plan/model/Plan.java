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
package io.gravitee.apim.core.plan.model;

import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.definition.model.v4.ApiType;
import io.gravitee.definition.model.v4.plan.AbstractPlan;
import io.gravitee.definition.model.v4.plan.PlanMode;
import io.gravitee.definition.model.v4.plan.PlanSecurity;
import io.gravitee.definition.model.v4.plan.PlanStatus;
import io.gravitee.rest.api.model.v4.plan.GenericPlanEntity;
import io.gravitee.rest.api.model.v4.plan.PlanSecurityType;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Set;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;

/**
 * Define a Plan for API.
 *
 * <p>⚠️ It is a merged definition of V2 and V4 plans.</p>
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder(toBuilder = true)
@Setter
// Implement GenericPlanEntity to ease transition but it should be removed once core elements only use Plan instead of GenericPlanEntity
public class Plan implements GenericPlanEntity {

    private String id;
    /**
     * The definition version of the Plan.
     *
     * <p><code>null</code> for V2/V1 plans because it is null for APIs</p>
     */
    private DefinitionVersion definitionVersion;

    /**
     * The plan crossId uniquely identifies a plan across environments.
     * Plans promoted between environments will share the same crossId.
     */
    private String crossId;
    private String hrid;
    private String name;
    private String description;
    private ZonedDateTime createdAt;
    private ZonedDateTime updatedAt;
    private ZonedDateTime publishedAt;
    private ZonedDateTime closedAt;

    private Date needRedeployAt; // java.util.Date required to implement GenericPlanEntity

    /** The way to validate subscriptions */
    private PlanValidationType validation;

    @Builder.Default
    @Deprecated(since = "4.11.0", forRemoval = true)
    private PlanType type = PlanType.API;

    @Deprecated(since = "4.11.0", forRemoval = true)
    private String apiId;

    private String environmentId;

    private int order;

    @Builder.Default
    private List<String> characteristics = new ArrayList<>();

    @Builder.Default
    private List<String> excludedGroups = new ArrayList<>();

    private boolean commentRequired;
    private String commentMessage;
    private String generalConditions;
    private String generalConditionsHrid;

    private io.gravitee.definition.model.v4.plan.Plan planDefinitionHttpV4;
    private io.gravitee.definition.model.v4.nativeapi.NativePlan planDefinitionNativeV4;
    private io.gravitee.definition.model.Plan planDefinitionV2;
    private io.gravitee.definition.model.federation.FederatedPlan federatedPlanDefinition;
    private ApiType apiType;
    private String referenceId;
    private ReferenceType referenceType;

    public Plan(String apiId, io.gravitee.definition.model.v4.plan.Plan planDefinitionV4) {
        this.setPlanDefinitionHttpV4(planDefinitionV4);

        this.setDefinitionVersion(DefinitionVersion.V4);
        this.setId(planDefinitionV4.getId());
        this.setName(planDefinitionV4.getName());
        this.setPlanMode(planDefinitionV4.getMode());
        this.setPlanStatus(planDefinitionV4.getStatus());
        this.setPlanTags(planDefinitionV4.getTags());
        this.setReferenceId(apiId);
        this.setReferenceType(ReferenceType.API);
    }

    public Plan(String apiId, io.gravitee.definition.model.v4.nativeapi.NativePlan planDefinitionNativeV4) {
        this.setPlanDefinitionNativeV4(planDefinitionNativeV4);

        // getPlanDefinitionV4() dispatches on apiType, so it has to be set for the native definition to be returned
        this.setApiType(ApiType.NATIVE);
        this.setDefinitionVersion(DefinitionVersion.V4);
        this.setId(planDefinitionNativeV4.getId());
        this.setName(planDefinitionNativeV4.getName());
        this.setPlanMode(planDefinitionNativeV4.getMode());
        this.setPlanStatus(planDefinitionNativeV4.getStatus());
        this.setPlanTags(planDefinitionNativeV4.getTags());
        this.setReferenceId(apiId);
        this.setReferenceType(ReferenceType.API);
    }

    public AbstractPlan getPlanDefinitionV4() {
        if (ApiType.NATIVE.equals(apiType)) {
            return this.planDefinitionNativeV4;
        }
        return this.planDefinitionHttpV4;
    }

    @Override
    public io.gravitee.rest.api.model.v4.plan.PlanType getPlanType() {
        return io.gravitee.rest.api.model.v4.plan.PlanType.valueOf(type.name());
    }

    @Override
    public PlanSecurity getPlanSecurity() {
        return switch (definitionVersion) {
            case V4 -> getPlanDefinitionV4().getSecurity();
            case V2 -> new PlanSecurity(planDefinitionV2.getSecurity(), planDefinitionV2.getSecurityDefinition());
            case FEDERATED, FEDERATED_AGENT -> federatedPlanDefinition.getSecurity();
            default -> null;
        };
    }

    @Override
    public PlanStatus getPlanStatus() {
        return switch (definitionVersion) {
            case V4 -> getPlanDefinitionV4().getStatus();
            case V2 -> PlanStatus.valueOf(planDefinitionV2.getStatus());
            case FEDERATED, FEDERATED_AGENT -> federatedPlanDefinition.getStatus();
            default -> null;
        };
    }

    public Plan setPlanStatus(PlanStatus planStatus) {
        switch (definitionVersion) {
            case V4 -> getPlanDefinitionV4().setStatus(planStatus);
            case V2 -> planDefinitionV2.setStatus(planStatus.name());
            case FEDERATED, FEDERATED_AGENT -> federatedPlanDefinition.setStatus(planStatus);
        }
        return this;
    }

    @Override
    public PlanMode getPlanMode() {
        return switch (definitionVersion) {
            case V4 -> getPlanDefinitionV4().getMode();
            case V2 -> PlanMode.STANDARD;
            case FEDERATED, FEDERATED_AGENT -> federatedPlanDefinition.getMode();
            default -> null;
        };
    }

    public Plan setPlanMode(PlanMode planMode) {
        if (definitionVersion == DefinitionVersion.V4) {
            getPlanDefinitionV4().setMode(planMode);
        }
        return this;
    }

    public Plan setPlanId(String id) {
        this.id = id;
        switch (definitionVersion) {
            case V4 -> getPlanDefinitionV4().setId(id);
            case V2 -> planDefinitionV2.setId(id);
            case FEDERATED, FEDERATED_AGENT -> federatedPlanDefinition.setId(id);
        }
        return this;
    }

    public Plan setGeneralConditions(String generalConditions) {
        this.generalConditions = generalConditions;
        return this;
    }

    public Plan setPlanTags(Set<String> tags) {
        switch (definitionVersion) {
            case V4 -> getPlanDefinitionV4().setTags(tags);
            case V2 -> planDefinitionV2.setTags(tags);
            case FEDERATED, FEDERATED_AGENT -> {
                // do nothing
            }
        }
        return this;
    }

    @Deprecated
    public Plan setApiId(String apiId) {
        this.apiId = apiId;
        return this;
    }

    public Set<String> getPlanTags() {
        return switch (definitionVersion) {
            case V4 -> getPlanDefinitionV4().getTags();
            case V2 -> planDefinitionV2.getTags();
            case FEDERATED, FEDERATED_AGENT -> Set.of();
            default -> Set.of();
        };
    }

    public String getSelectionRule() {
        return switch (definitionVersion) {
            case V4 -> getPlanDefinitionV4().getSelectionRule();
            case V2 -> planDefinitionV2.getSelectionRule();
            case FEDERATED, FEDERATED_AGENT -> "";
            default -> "";
        };
    }

    @Override
    public io.gravitee.rest.api.model.v4.plan.PlanValidationType getPlanValidation() {
        return io.gravitee.rest.api.model.v4.plan.PlanValidationType.valueOf(validation.name());
    }

    public enum PlanValidationType {
        /** Subscription is automatically validated without any human action. */
        AUTO,

        /** Subscription requires a human validation. */
        MANUAL,
    }

    public enum PlanType {
        API,
        CATALOG,
    }

    public boolean isFederated() {
        return this.definitionVersion == DefinitionVersion.FEDERATED;
    }

    public boolean isApiKey() {
        return switch (definitionVersion) {
            case V4 -> getPlanDefinitionV4().isApiKey();
            case FEDERATED -> federatedPlanDefinition.isApiKey();
            default -> planDefinitionV2.isApiKey();
        };
    }

    @Override
    public boolean isClosed() {
        return getPlanStatus() == PlanStatus.CLOSED;
    }

    @Override
    public boolean isDeprecated() {
        return getPlanStatus() == PlanStatus.DEPRECATED;
    }

    @Override
    public boolean isPublished() {
        return getPlanStatus() == PlanStatus.PUBLISHED;
    }

    public Set<String> getTags() {
        return switch (definitionVersion) {
            case V4 -> getPlanDefinitionV4().getTags();
            case V2 -> planDefinitionV2.getTags();
            case FEDERATED, FEDERATED_AGENT -> Set.of();
            default -> Set.of();
        };
    }

    public Plan close() {
        if (isClosed()) {
            throw new ValidationDomainException("Plan " + id + " is already closed");
        }
        final ZonedDateTime closeDateTime = TimeProvider.now();
        return toBuilder()
            .closedAt(closeDateTime)
            .updatedAt(closeDateTime)
            .needRedeployAt(Date.from(closeDateTime.toInstant()))
            .build()
            .setPlanStatus(PlanStatus.CLOSED);
    }

    public Plan update(Plan updated) {
        var updatedReferenceId = updated.referenceId == null ? referenceId : updated.referenceId;
        var updatedReferenceType = updated.referenceType == null ? referenceType : updated.referenceType;
        if (!isOwnedBy(updatedReferenceId, updatedReferenceType)) {
            throw new ValidationDomainException("Plan " + id + " cannot be moved to another API or API Product");
        }
        return toBuilder()
            .name(updated.name)
            .description(updated.description)
            .order(updated.order)
            .hrid(updated.hrid == null ? hrid : updated.hrid)
            .updatedAt(TimeProvider.now())
            .planDefinitionHttpV4(updated.planDefinitionHttpV4)
            .planDefinitionNativeV4(updated.planDefinitionNativeV4)
            .planDefinitionV2(updated.planDefinitionV2)
            .federatedPlanDefinition(
                updated.federatedPlanDefinition != null
                    ? federatedPlanDefinition.update(updated.federatedPlanDefinition)
                    : federatedPlanDefinition
            )
            .commentRequired(updated.commentRequired)
            .commentMessage(updated.commentMessage)
            .generalConditions(updated.generalConditions)
            .generalConditionsHrid(updated.generalConditionsHrid)
            .excludedGroups(updated.excludedGroups)
            .characteristics(updated.characteristics)
            .crossId(updated.crossId == null ? crossId : updated.crossId)
            .validation(updated.validation == null ? validation : updated.validation)
            .referenceId(updatedReferenceId)
            .referenceType(updatedReferenceType)
            .build();
    }

    /**
     * A plan written before 4.11 has no reference and carries its API in the deprecated {@code apiId} only:
     * it may be given that API as reference, which is how an import heals it.
     */
    private boolean isOwnedBy(String ownerId, ReferenceType ownerType) {
        if (referenceId == null) {
            if (ownerId == null) {
                return ownerType == null || ownerType == ReferenceType.API;
            }
            return ownerId.equals(apiId) && ownerType == ReferenceType.API;
        }
        return referenceId.equals(ownerId) && referenceType == ownerType;
    }

    /**
     * Create copy of the Plan (definition included)
     *
     * <p>Useful essentially for testing</p>
     *
     * @return A copy of the Plan
     */
    public Plan copy() {
        return switch (definitionVersion) {
            case V4 -> {
                var builder = toBuilder();
                if (planDefinitionHttpV4 != null) {
                    builder.planDefinitionHttpV4(planDefinitionHttpV4.toBuilder().build());
                }
                if (planDefinitionNativeV4 != null) {
                    builder.planDefinitionNativeV4(planDefinitionNativeV4.toBuilder().build());
                }
                yield builder.build();
            }
            case V2 -> toBuilder().planDefinitionV2(planDefinitionV2.toBuilder().build()).build();
            case FEDERATED, FEDERATED_AGENT -> toBuilder().federatedPlanDefinition(federatedPlanDefinition.toBuilder().build()).build();
            default -> toBuilder().build();
        };
    }

    public Plan rollbackTo(io.gravitee.definition.model.v4.plan.Plan planDefinitionV4) {
        var existingPlanDefinitionV4 = this.getPlanDefinitionHttpV4();

        // Update plan properties from API definition
        existingPlanDefinitionV4.setName(planDefinitionV4.getName());
        this.setName(planDefinitionV4.getName());
        existingPlanDefinitionV4.setTags(planDefinitionV4.getTags());
        existingPlanDefinitionV4.setSecurity(planDefinitionV4.getSecurity());
        existingPlanDefinitionV4.setFlows(planDefinitionV4.getFlows());
        existingPlanDefinitionV4.setSelectionRule(planDefinitionV4.getSelectionRule());

        // Special case if plan are closed or deprecated we restore status from API definition
        if (this.getPlanStatus() != planDefinitionV4.getStatus()) {
            existingPlanDefinitionV4.setStatus(planDefinitionV4.getStatus());
            this.setClosedAt(null);
            this.setUpdatedAt(TimeProvider.now());
            this.setNeedRedeployAt(Date.from(this.getUpdatedAt().toInstant()));
        }
        return this;
    }

    /**
     * Native counterpart of {@link #rollbackTo(io.gravitee.definition.model.v4.plan.Plan)}.
     */
    public Plan rollbackTo(io.gravitee.definition.model.v4.nativeapi.NativePlan planDefinitionNativeV4) {
        var existingPlanDefinitionNativeV4 = this.getPlanDefinitionNativeV4();

        // Update plan properties from API definition
        existingPlanDefinitionNativeV4.setName(planDefinitionNativeV4.getName());
        this.setName(planDefinitionNativeV4.getName());
        existingPlanDefinitionNativeV4.setTags(planDefinitionNativeV4.getTags());
        existingPlanDefinitionNativeV4.setSecurity(planDefinitionNativeV4.getSecurity());
        existingPlanDefinitionNativeV4.setFlows(planDefinitionNativeV4.getFlows());
        existingPlanDefinitionNativeV4.setSelectionRule(planDefinitionNativeV4.getSelectionRule());
        // port routing is part of the deployed definition, so a rollback has to restore it too
        existingPlanDefinitionNativeV4.setBootstrapPort(planDefinitionNativeV4.getBootstrapPort());
        existingPlanDefinitionNativeV4.setBrokerRangeStart(planDefinitionNativeV4.getBrokerRangeStart());
        existingPlanDefinitionNativeV4.setBrokerRangeEnd(planDefinitionNativeV4.getBrokerRangeEnd());

        // Special case if plan are closed or deprecated we restore status from API definition
        if (this.getPlanStatus() != planDefinitionNativeV4.getStatus()) {
            existingPlanDefinitionNativeV4.setStatus(planDefinitionNativeV4.getStatus());
            this.setClosedAt(null);
            this.setUpdatedAt(TimeProvider.now());
            this.setNeedRedeployAt(Date.from(this.getUpdatedAt().toInstant()));
        }
        return this;
    }

    public abstract static class PlanBuilder<C extends Plan, B extends PlanBuilder<C, B>> {

        public B planDefinition(io.gravitee.definition.model.Plan planDefinition) {
            this.planDefinitionV2 = planDefinition;
            if (planDefinition != null) {
                this.definitionVersion = DefinitionVersion.V2;
            }
            return self();
        }

        public B planDefinitionHttpV4(io.gravitee.definition.model.v4.plan.Plan planDefinitionV4) {
            this.planDefinitionHttpV4 = planDefinitionV4;
            if (planDefinitionV4 != null) {
                this.definitionVersion = DefinitionVersion.V4;
            }
            return self();
        }

        public B federatedPlanDefinition(io.gravitee.definition.model.federation.FederatedPlan federatedPlan) {
            this.federatedPlanDefinition = federatedPlan;
            if (federatedPlan != null) {
                this.definitionVersion = DefinitionVersion.FEDERATED;
            }
            return self();
        }
    }
}
