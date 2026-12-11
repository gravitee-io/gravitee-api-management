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

import io.gravitee.definition.model.v4.plan.PlanSecurity;
import io.gravitee.rest.api.model.v4.plan.BasePlanEntity;
import io.gravitee.rest.api.model.v4.plan.GenericPlanEntity;

/**
 * The plan of a request record, such as a log or an analytics detail. Like the plan summary, it keeps the security type without its
 * configuration and none of the other gateway details of the plan, which the log and analytics read permissions do not cover.
 */
public final class RecordedPlan {

    private RecordedPlan() {}

    public static GenericPlanEntity of(GenericPlanEntity plan) {
        return BasePlanEntity.builder()
            .id(plan.getId())
            .name(plan.getName())
            .description(plan.getDescription())
            .apiId(plan.getApiId())
            .mode(plan.getPlanMode())
            .security(plan.getPlanSecurity() != null ? PlanSecurity.builder().type(plan.getPlanSecurity().getType()).build() : null)
            .build();
    }
}
