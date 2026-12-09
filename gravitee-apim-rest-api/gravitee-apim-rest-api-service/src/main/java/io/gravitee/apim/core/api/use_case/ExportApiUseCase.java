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

import static java.util.Objects.requireNonNull;

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.api.domain_service.ApiExportDomainService;
import io.gravitee.apim.core.api.model.import_definition.ApiDescriptor;
import io.gravitee.apim.core.api.model.import_definition.GraviteeDefinition;
import io.gravitee.apim.core.api.model.property.EncryptedPropertyMask;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.audit.model.Excludable;
import io.gravitee.apim.core.plan.model.PlanSecurityConfigurationMask;
import io.gravitee.rest.api.service.exceptions.ApiDefinitionVersionNotSupportedException;
import io.gravitee.rest.api.service.exceptions.ApiNotFoundException;
import jakarta.annotation.Nullable;
import java.util.Collection;
import java.util.List;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;

@CustomLog
@UseCase
@RequiredArgsConstructor
public class ExportApiUseCase {

    private final ApiExportDomainService apiExportDomainService;

    public Output execute(Input input) {
        var stored = apiExportDomainService.export(input.apiId(), input.auditInfo(), input.excluded());
        var withProperties = input.includeEncryptedValues() ? stored : maskEncryptedValues(stored);
        var exported = input.includePlanSecurityConfiguration() ? withProperties : PlanSecurityConfigurationMask.drop(withProperties);
        return switch (exported) {
            case GraviteeDefinition.V4 v4 -> new Output(v4);
            case GraviteeDefinition.Native nativeV4 -> new Output(nativeV4);
            case null -> throw new ApiNotFoundException(input.apiId());
            default -> throw new ApiDefinitionVersionNotSupportedException(exported.api().definitionVersion().getLabel());
        };
    }

    /**
     * @param includeEncryptedValues whether encrypted properties keep their ciphertext; only a caller who can update the API may receive it
     * @param includePlanSecurityConfiguration whether plans keep their security configuration; only a caller who can read the API
     *                                         gateway definition and its plans may receive it
     */
    public record Input(
        String apiId,
        AuditInfo auditInfo,
        @Nullable Collection<Excludable> excluded,
        boolean includeEncryptedValues,
        boolean includePlanSecurityConfiguration
    ) {
        public static Input of(String apiId, AuditInfo auditInfo, @Nullable Collection<Excludable> excluded) {
            return create(apiId, auditInfo, excluded, false);
        }

        public static Input withEncryptedValues(String apiId, AuditInfo auditInfo, @Nullable Collection<Excludable> excluded) {
            return create(apiId, auditInfo, excluded, true);
        }

        private static Input create(
            String apiId,
            AuditInfo auditInfo,
            @Nullable Collection<Excludable> excluded,
            boolean includeEncryptedValues
        ) {
            return new Input(
                requireNonNull(apiId, "apiId should not be null"),
                requireNonNull(auditInfo, "auditInfo should not be null"),
                excluded == null ? List.of() : excluded,
                includeEncryptedValues,
                false
            );
        }

        public Input withPlanSecurityConfiguration(boolean include) {
            return new Input(apiId, auditInfo, excluded, includeEncryptedValues, include);
        }
    }

    public record Output(GraviteeDefinition definition, String filename) {
        public Output(GraviteeDefinition definition) {
            this(definition, getExportFilename(definition.api()));
        }
    }

    private static GraviteeDefinition maskEncryptedValues(GraviteeDefinition definition) {
        return switch (definition) {
            case GraviteeDefinition.V4 v4 -> v4
                .toBuilder()
                .api(v4.api().toBuilder().properties(EncryptedPropertyMask.mask(v4.api().properties())).build())
                .build();
            case GraviteeDefinition.Native nativeApi -> nativeApi
                .toBuilder()
                .api(nativeApi.api().toBuilder().properties(EncryptedPropertyMask.mask(nativeApi.api().properties())).build())
                .build();
            case null, default -> definition;
        };
    }

    private static String getExportFilename(ApiDescriptor api) {
        return "%s-%s.json".formatted(api.name(), api.apiVersion()).trim().toLowerCase().replaceAll("[^\\w\\r\\n\\t\\f\\v.]+", "-");
    }
}
