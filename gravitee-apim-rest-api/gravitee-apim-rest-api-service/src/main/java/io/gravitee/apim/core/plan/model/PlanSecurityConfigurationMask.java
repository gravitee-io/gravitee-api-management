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

import static io.gravitee.apim.core.utils.CollectionUtils.stream;

import io.gravitee.apim.core.api.model.import_definition.GraviteeDefinition;
import io.gravitee.apim.core.api.model.import_definition.PlanDescriptor;
import io.gravitee.definition.model.Api;
import io.gravitee.definition.model.ApiDefinition;
import io.gravitee.definition.model.v4.nativeapi.NativeApi;
import io.gravitee.definition.model.v4.plan.PlanSecurity;
import io.gravitee.definition.model.v4.plan.PlanStatus;
import io.gravitee.rest.api.model.v4.plan.GenericPlanEntity;
import java.util.Collection;

/**
 * Keeps the security type of every plan of an API and drops its configuration, which can hold secrets such as a JWT signing key.
 * <p>
 * Only a caller who can read the API gateway definition and its plans may receive the configuration.
 */
public final class PlanSecurityConfigurationMask {

    private PlanSecurityConfigurationMask() {}

    public static PlanSecurity typeOnly(PlanSecurity security) {
        return security == null ? null : PlanSecurity.builder().type(security.getType()).build();
    }

    /**
     * Drops the plan security configuration of the given definition in place: each V4 or native plan gets a new security object
     * holding only its type, leaving the one it held before unmodified, and each V2 plan loses its security definition.
     */
    public static void dropInPlace(ApiDefinition definition) {
        switch (definition) {
            case io.gravitee.definition.model.v4.Api v4Definition -> stream(v4Definition.getPlans()).forEach(plan ->
                plan.setSecurity(typeOnly(plan.getSecurity()))
            );
            case NativeApi nativeDefinition -> stream(nativeDefinition.getPlans()).forEach(plan ->
                plan.setSecurity(typeOnly(plan.getSecurity()))
            );
            case Api v2Definition -> stream(v2Definition.getPlans()).forEach(plan -> plan.setSecurityDefinition(null));
            case null, default -> {
                // Federated APIs hold no plan security configuration
            }
        }
    }

    /**
     * Whether a plan that is not closed holds a security configuration, which a copy of the plans would hand over.
     */
    public static boolean holdsConfiguration(Collection<? extends GenericPlanEntity> plans) {
        return stream(plans)
            .filter(plan -> plan.getPlanStatus() != PlanStatus.CLOSED)
            .map(GenericPlanEntity::getPlanSecurity)
            .anyMatch(security -> security != null && holdsConfiguration(security.getConfiguration()));
    }

    private static boolean holdsConfiguration(String configuration) {
        return configuration != null && !configuration.replaceAll("\\s", "").matches("|\\{}");
    }

    public static GraviteeDefinition drop(GraviteeDefinition definition) {
        return switch (definition) {
            case GraviteeDefinition.V4 v4 -> v4.toBuilder().plans(dropV4(v4.plans())).build();
            case GraviteeDefinition.Native nativeApi -> nativeApi.toBuilder().plans(dropNative(nativeApi.plans())).build();
            case null, default -> definition;
        };
    }

    private static Collection<PlanDescriptor.V4> dropV4(Collection<PlanDescriptor.V4> plans) {
        if (plans == null) {
            return null;
        }
        return plans
            .stream()
            .map(plan -> plan.toBuilder().security(typeOnly(plan.security())).build())
            .toList();
    }

    private static Collection<PlanDescriptor.Native> dropNative(Collection<PlanDescriptor.Native> plans) {
        if (plans == null) {
            return null;
        }
        return plans
            .stream()
            .map(plan -> plan.toBuilder().security(typeOnly(plan.security())).build())
            .toList();
    }
}
