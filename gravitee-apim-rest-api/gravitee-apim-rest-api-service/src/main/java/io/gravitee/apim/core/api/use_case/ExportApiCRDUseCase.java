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
package io.gravitee.apim.core.api.use_case;

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.api.domain_service.ApiCRDExportDomainService;
import io.gravitee.apim.core.api.model.crd.ApiCRDSpec;
import io.gravitee.apim.core.api.model.crd.IDExportStrategy;
import io.gravitee.apim.core.api.model.crd.PlanCRD;
import io.gravitee.apim.core.api.model.property.EncryptedPropertyMask;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.plan.model.PlanSecurityConfigurationMask;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;

/**
 * @author Antoine CORDIER (antoine.cordier at graviteesource.com)
 * @author GraviteeSource Team
 */
@UseCase
@RequiredArgsConstructor
public class ExportApiCRDUseCase {

    private final ApiCRDExportDomainService exportDomainService;

    public record Output(ApiCRDSpec spec) {}

    /**
     * @param includeEncryptedValues whether encrypted properties keep their ciphertext; only a caller who can update the API may receive it
     * @param includePlanSecurityConfiguration whether plans keep their security configuration; only a caller who can read the API gateway
     *                                         definition and its plans may receive it
     */
    public record Input(
        String apiId,
        IDExportStrategy idExportStrategy,
        AuditInfo auditInfo,
        boolean exportNotifications,
        boolean includeEncryptedValues,
        boolean includePlanSecurityConfiguration
    ) {}

    public Output execute(Input input) {
        var spec = exportDomainService.export(input.apiId(), input.idExportStrategy(), input.auditInfo(), input.exportNotifications());
        if (!input.includeEncryptedValues()) {
            spec = spec.toBuilder().properties(EncryptedPropertyMask.maskEncryptable(spec.getProperties())).build();
        }
        if (!input.includePlanSecurityConfiguration() && spec.getPlans() != null) {
            spec = spec.toBuilder().plans(withSecurityTypeOnly(spec.getPlans())).build();
        }
        return new Output(spec);
    }

    private static Map<String, PlanCRD> withSecurityTypeOnly(Map<String, PlanCRD> plans) {
        var result = new LinkedHashMap<String, PlanCRD>();
        plans.forEach((name, plan) ->
            result.put(name, plan.toBuilder().security(PlanSecurityConfigurationMask.typeOnly(plan.getSecurity())).build())
        );
        return result;
    }
}
