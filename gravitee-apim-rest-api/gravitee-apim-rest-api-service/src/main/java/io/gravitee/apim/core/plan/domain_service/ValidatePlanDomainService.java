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
package io.gravitee.apim.core.plan.domain_service;

import io.gravitee.apim.core.DomainService;
import io.gravitee.apim.core.api.model.crd.ApiCRDSpec;
import io.gravitee.apim.core.api.model.crd.PlanCRD;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.documentation.model.Page;
import io.gravitee.apim.core.plan.crud_service.PlanCrudService;
import io.gravitee.apim.core.plan.model.KafkaPortRange;
import io.gravitee.apim.core.plan.model.NativePlanSecurityCategory;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.plan.model.factory.PlanModelFactory;
import io.gravitee.apim.core.validation.Validator;
import io.gravitee.definition.model.v4.ApiType;
import io.gravitee.definition.model.v4.listener.AbstractListener;
import io.gravitee.definition.model.v4.nativeapi.NativePlan;
import io.gravitee.definition.model.v4.plan.PlanStatus;
import io.gravitee.rest.api.model.v4.plan.GenericPlanEntity;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;

/**
 * @author Antoine CORDIER (antoine.cordier at graviteesource.com)
 * @author GraviteeSource Team
 */
@DomainService
@RequiredArgsConstructor
@CustomLog
public class ValidatePlanDomainService implements Validator<ValidatePlanDomainService.Input> {

    private final PlanValidatorDomainService planValidator;
    private final VerifyPlanPortRangesDomainService verifyPlanPortRangesDomainService;
    private final PlanCrudService planCrudService;

    /**
     * @param apiId the API the import updates, or the spec id when it creates one
     */
    public record Input(AuditInfo auditInfo, ApiCRDSpec apiCRDSpec, String apiId, Map<String, PlanCRD> plans, List<Page> pages) implements
        Validator.Input {
        ValidatePlanDomainService.Input sanitized(Map<String, PlanCRD> sanitizedPlans) {
            return new ValidatePlanDomainService.Input(auditInfo, apiCRDSpec, apiId, sanitizedPlans, pages);
        }
    }

    @Override
    public Result<Input> validateAndSanitize(Input input) {
        if (input.plans() == null || input.plans().isEmpty()) {
            log.debug("no plans to validate and sanitize");
            return Result.ofValue(input);
        }
        log.debug("validating plans");

        List<Error> errors = new ArrayList<>();
        Map<String, PlanCRD> sanitizedPlans = new HashMap<>();
        // The import writes the plans one after the other: each one is checked against those written before it too
        List<KafkaPortRange> specPortRanges = new ArrayList<>();

        input.plans.forEach((k, planCRD) -> {
            if (belongsToAnotherReference(planCRD.getId(), input.apiId)) {
                errors.add(Error.severe("invalid plan [%s]. Error: plan id [%s] does not belong to this API", k, planCRD.getId()));
                return;
            }
            try {
                Plan plan = PlanModelFactory.fromCRDSpec(planCRD, input.apiCRDSpec);

                planValidator.validatePlanSecurity(
                    plan,
                    input.auditInfo.organizationId(),
                    input.auditInfo.environmentId(),
                    ApiType.valueOf(input.apiCRDSpec.getType())
                );
                planValidator.validatePlanTagsAgainstApiTags(plan.getPlanTags(), input.apiCRDSpec.getTags());
                planValidator.validateGeneralConditionsPage(plan, input.pages);
                planValidator.validatePlanSecurityAgainstEntrypoints(
                    plan.getPlanSecurity(),
                    input.apiCRDSpec.getListeners().stream().map(AbstractListener::getType).toList()
                );
                if (input.apiCRDSpec.isNative()) {
                    NativePlan nativePlan = plan.getPlanDefinitionNativeV4();
                    if (nativePlan != null && nativePlan.getBootstrapPort() != null) {
                        verifyPlanPortRangesDomainService.verify(
                            input.auditInfo.environmentId(),
                            plan.getId(),
                            nativePlan.getBootstrapPort(),
                            nativePlan.getBrokerRangeStart(),
                            nativePlan.getBrokerRangeEnd()
                        );
                        verifyPlanPortRangesDomainService.verifyAgainst(
                            specPortRanges,
                            nativePlan.getBootstrapPort(),
                            nativePlan.getBrokerRangeStart(),
                            nativePlan.getBrokerRangeEnd()
                        );
                        specPortRanges.add(
                            KafkaPortRange.builder()
                                .planId(plan.getId())
                                .apiId(input.apiId())
                                .bootstrapPort(nativePlan.getBootstrapPort())
                                .rangeStart(nativePlan.getBrokerRangeStart())
                                .rangeEnd(nativePlan.getBrokerRangeEnd())
                                .build()
                        );
                    }
                }

                sanitizedPlans.put(k, planCRD);
            } catch (Exception e) {
                errors.add(Error.severe("invalid plan [%s]. Error: %s", k, e.getMessage()));
            }
        });

        if (input.apiCRDSpec.isNative()) {
            validateNoConflictingNativeSecurity(input.plans(), errors);
        }

        return Result.ofBoth(input.sanitized(sanitizedPlans), errors);
    }

    // Plan ids in a spec are lookup keys: an import only writes plans of the API it imports
    private boolean belongsToAnotherReference(String planId, String apiId) {
        if (planId == null) {
            return false;
        }
        return planCrudService
            .findById(planId)
            .map(
                existing ->
                    existing.getReferenceType() != GenericPlanEntity.ReferenceType.API || !Objects.equals(existing.getReferenceId(), apiId)
            )
            .orElse(false);
    }

    /**
     * Same mutual-exclusivity rule as {@code NativePlanSecurityValidator} (publish paths), applied
     * here over the whole imported plan set. Keep both in sync via {@link NativePlanSecurityCategory}.
     */
    private static void validateNoConflictingNativeSecurity(Map<String, PlanCRD> plans, List<Error> errors) {
        long distinctSecurityCategories = plans
            .values()
            .stream()
            .filter(plan -> plan.getStatus() == PlanStatus.PUBLISHED || plan.getStatus() == PlanStatus.DEPRECATED)
            .filter(plan -> plan.getSecurity() != null)
            .map(plan -> NativePlanSecurityCategory.fromSecurityTypeLabel(plan.getSecurity().getType()))
            .distinct()
            .count();

        if (distinctSecurityCategories > 1) {
            errors.add(
                Error.severe(
                    "a Native API cannot combine Keyless, mTLS and authentication plans: keyless, mTLS and authentication plans are mutually exclusive"
                )
            );
        }
    }
}
