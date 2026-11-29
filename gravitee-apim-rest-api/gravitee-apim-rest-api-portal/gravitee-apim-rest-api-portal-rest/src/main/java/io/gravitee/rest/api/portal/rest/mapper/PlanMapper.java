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
package io.gravitee.rest.api.portal.rest.mapper;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import io.gravitee.definition.jackson.datatype.GraviteeMapper;
import io.gravitee.definition.model.flow.Flow;
import io.gravitee.definition.model.v4.flow.step.Step;
import io.gravitee.rest.api.model.PlanEntity;
import io.gravitee.rest.api.model.v4.nativeapi.NativePlanEntity;
import io.gravitee.rest.api.model.v4.plan.GenericPlanEntity;
import io.gravitee.rest.api.model.v4.plan.PlanSecurityType;
import io.gravitee.rest.api.portal.rest.model.PeriodTimeUnit;
import io.gravitee.rest.api.portal.rest.model.Plan;
import io.gravitee.rest.api.portal.rest.model.Plan.SecurityEnum;
import io.gravitee.rest.api.portal.rest.model.Plan.ValidationEnum;
import io.gravitee.rest.api.portal.rest.model.PlanMode;
import io.gravitee.rest.api.portal.rest.model.PlanUsageConfiguration;
import io.gravitee.rest.api.portal.rest.model.TimePeriodConfiguration;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.stereotype.Component;

/**
 * @author Florent CHAMFROY (florent.chamfroy at graviteesource.com)
 * @author GraviteeSource Team
 */
@Component
public class PlanMapper {

    private final GraviteeMapper mapper = new GraviteeMapper();
    private static final String POLICY_CONFIGURATION_LIMIT = "limit";
    private static final String POLICY_CONFIGURATION_DYNAMIC_LIMIT = "dynamicLimit";
    private static final String POLICY_CONFIGURATION_PERIOD_TIME = "periodTime";
    private static final String POLICY_CONFIGURATION_PERIOD_TIME_UNIT = "periodTimeUnit";
    private static final String RATE_LIMIT_POLICY_ID = "rate-limit";
    private static final String QUOTA_POLICY_ID = "quota";
    private static final Map<String, String> POLICY_CONFIGURATION_ATTRIBUTES = Map.of(
        QUOTA_POLICY_ID,
        "quota",
        RATE_LIMIT_POLICY_ID,
        "rate"
    );

    public Plan convert(GenericPlanEntity plan) {
        final Plan planItem = new Plan();

        planItem.setCharacteristics(plan.getCharacteristics());
        planItem.setCommentQuestion(plan.getCommentMessage());
        planItem.setCommentRequired(plan.isCommentRequired());
        planItem.setDescription(plan.getDescription());
        planItem.setId(plan.getId());
        planItem.setName(plan.getName());
        planItem.setOrder(plan.getOrder());
        if (plan.getPlanSecurity() != null && plan.getPlanSecurity().getType() != null) {
            PlanSecurityType planSecurityType = PlanSecurityType.valueOfLabel(plan.getPlanSecurity().getType());
            planItem.setSecurity(SecurityEnum.fromValue(planSecurityType.name()));
        }
        planItem.setValidation(ValidationEnum.fromValue(plan.getPlanValidation().name()));
        planItem.setGeneralConditions(plan.getGeneralConditions());
        planItem.setMode(PlanMode.valueOf(plan.getPlanMode().name()));

        planItem.setUsageConfiguration(this.toUsageConfiguration(plan));

        return planItem;
    }

    private PlanUsageConfiguration toUsageConfiguration(GenericPlanEntity plan) {
        var configuration = new PlanUsageConfiguration();
        configuration.setRateLimit(this.getMostRestrictivePolicyConfiguration(RATE_LIMIT_POLICY_ID, plan));
        configuration.setQuota(this.getMostRestrictivePolicyConfiguration(QUOTA_POLICY_ID, plan));
        return configuration;
    }

    /**
     * Get the most restrictive configuration pertaining to the given policy
     *
     * @param policyId -- Filter by policyId, ex. "rate-limit"
     * @param plan -- GenericPlanEntity
     * @return The static TimePeriodConfiguration with the longest duration between calls; a dynamic one only when no static one
     * exists. Null if no valid configuration exists.
     */
    private TimePeriodConfiguration getMostRestrictivePolicyConfiguration(String policyId, GenericPlanEntity plan) {
        List<String> policyConfigurations = this.getEnabledConfigurationsByPolicyId(policyId, plan);
        String policyAttribute = POLICY_CONFIGURATION_ATTRIBUTES.get(policyId);

        return policyConfigurations
            .stream()
            .map(this::safeReadJson)
            .map(node -> node.has(policyAttribute) ? node.get(policyAttribute) : JsonNodeFactory.instance.objectNode())
            .map(this::extractValidConfiguration)
            .filter(Objects::nonNull)
            .max(
                Comparator.comparing(TimePeriodConfiguration::getDynamic, Comparator.reverseOrder()).thenComparing(this::calculateDuration)
            )
            .orElse(null);
    }

    private JsonNode safeReadJson(String configuration) {
        try {
            return mapper.readTree(configuration);
        } catch (JsonProcessingException e) {
            return JsonNodeFactory.instance.objectNode();
        }
    }

    private TimePeriodConfiguration extractValidConfiguration(JsonNode configuration) {
        var config = new TimePeriodConfiguration();
        var staticLimit = parseStaticLimit(configuration.get(POLICY_CONFIGURATION_LIMIT));
        // Same rule as the gateway policies: the dynamic limit applies unless the static one is positive; only the gateway can evaluate it.
        if (hasDynamicLimit(configuration) && staticLimit.filter(limit -> limit > 0).isEmpty()) {
            config.setDynamic(true);
        } else {
            var limit = staticLimit.filter(value -> value >= 0);
            if (limit.isEmpty()) {
                return null;
            }
            config.setLimit(limit.get());
        }

        if (configuration.has(POLICY_CONFIGURATION_PERIOD_TIME) && configuration.has(POLICY_CONFIGURATION_PERIOD_TIME_UNIT)) {
            parsePeriodTimeUnit(configuration.get(POLICY_CONFIGURATION_PERIOD_TIME_UNIT)).ifPresent(unit -> {
                config.setPeriodTime(configuration.get(POLICY_CONFIGURATION_PERIOD_TIME).intValue());
                config.setPeriodTimeUnit(unit);
            });
        }
        return config;
    }

    private static boolean hasDynamicLimit(JsonNode configuration) {
        return (
            configuration.hasNonNull(POLICY_CONFIGURATION_DYNAMIC_LIMIT) &&
            !configuration.get(POLICY_CONFIGURATION_DYNAMIC_LIMIT).asText().isBlank()
        );
    }

    private static Optional<PeriodTimeUnit> parsePeriodTimeUnit(JsonNode unitNode) {
        try {
            return Optional.of(PeriodTimeUnit.valueOf(unitNode.asText()));
        } catch (IllegalArgumentException _) {
            // An unknown unit hides the period of this limit rather than failing the whole plan list.
            return Optional.empty();
        }
    }

    private Duration calculateDuration(TimePeriodConfiguration configuration) {
        if (
            Objects.isNull(configuration) ||
            Objects.isNull(configuration.getLimit()) ||
            Objects.isNull(configuration.getPeriodTime()) ||
            Objects.isNull(configuration.getPeriodTimeUnit()) ||
            configuration.getLimit().longValue() == 0
        ) {
            return Duration.ZERO;
        }
        return ChronoUnit.valueOf(configuration.getPeriodTimeUnit().getValue())
            .getDuration()
            .multipliedBy(configuration.getPeriodTime().intValue())
            .dividedBy(configuration.getLimit().longValue());
    }

    private static Optional<Long> parseStaticLimit(JsonNode limitNode) {
        if (limitNode == null) {
            return Optional.empty();
        }
        if (limitNode.isNumber() && limitNode.canConvertToExactIntegral()) {
            return Optional.of(limitNode.longValue());
        }
        if (limitNode.isTextual()) {
            try {
                return Optional.of(Long.parseLong(limitNode.textValue()));
            } catch (NumberFormatException _) {
                // Anything but a literal, an expression included, is never evaluated here: the limit is not displayed.
                return Optional.empty();
            }
        }
        return Optional.empty();
    }

    /**
     * Extract the Configuration strings from the policies that are enabled
     *
     * @param policyId -- Filter by policyId, ex. "rate-limit"
     * @param plan -- GenericPlanEntity
     * @return List of configurations for the given policy
     */
    private List<String> getEnabledConfigurationsByPolicyId(String policyId, GenericPlanEntity plan) {
        switch (plan.getDefinitionVersion()) {
            case V2 -> {
                var planV2 = (PlanEntity) plan;
                return planV2
                    .getFlows()
                    .stream()
                    .filter(Flow::isEnabled)
                    .flatMap(flow -> flow.getPre().stream())
                    .filter(step -> step.isEnabled() && Objects.equals(policyId, step.getPolicy()))
                    .map(io.gravitee.definition.model.flow.Step::getConfiguration)
                    .toList();
            }
            case V4 -> {
                if (plan instanceof NativePlanEntity) {
                    return List.of();
                }
                var planV4 = (io.gravitee.rest.api.model.v4.plan.PlanEntity) plan;
                return planV4
                    .getFlows()
                    .stream()
                    .filter(io.gravitee.definition.model.v4.flow.Flow::isEnabled)
                    .flatMap(flow -> flow.getRequest().stream())
                    .filter(step -> step.isEnabled() && Objects.equals(policyId, step.getPolicy()))
                    .map(Step::getConfiguration)
                    .toList();
            }
            default -> {
                return List.of();
            }
        }
    }
}
