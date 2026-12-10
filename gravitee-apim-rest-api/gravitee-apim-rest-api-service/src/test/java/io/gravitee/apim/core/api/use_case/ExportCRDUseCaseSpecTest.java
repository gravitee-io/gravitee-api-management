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

import static io.gravitee.apim.core.utils.EncryptedValueMask.ENCRYPTED_VALUE_MASK;
import static org.assertj.core.api.Assertions.assertThat;

import fixtures.core.model.ApiCRDFixtures;
import inmemory.ApiCRDExportDomainServiceInMemory;
import io.gravitee.apim.core.api.model.crd.ApiCRDSpec;
import io.gravitee.apim.core.api.model.crd.IDExportStrategy;
import io.gravitee.apim.core.api.model.crd.PlanCRD;
import io.gravitee.apim.core.api.model.property.EncryptableProperty;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.definition.model.v4.plan.PlanSecurity;
import java.util.List;
import java.util.Map;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * @author Antoine CORDIER (antoine.cordier at graviteesource.com)
 * @author GraviteeSource Team
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ExportApiCRDUseCaseTest {

    private final ApiCRDExportDomainServiceInMemory exportDomainService = new ApiCRDExportDomainServiceInMemory();
    private final ExportApiCRDUseCase useCase = new ExportApiCRDUseCase(exportDomainService);

    @Test
    void should_export_as_a_crd() {
        var input = new ExportApiCRDUseCase.Input(
            ApiCRDFixtures.API_ID,
            IDExportStrategy.ALL,
            AuditInfo.builder().build(),
            false,
            false,
            true
        );
        var output = useCase.execute(input);
        var spec = output.spec();
        SoftAssertions.assertSoftly(soft -> {
            soft.assertThat(spec.getId()).isEqualTo(ApiCRDFixtures.API_ID);
            soft.assertThat(spec.getCrossId()).isEqualTo(ApiCRDFixtures.API_CROSS_ID);
            soft.assertThat(spec.getName()).isEqualTo(ApiCRDFixtures.API_NAME);
            soft.assertThat(spec.getPlans()).hasSize(1);
            soft.assertThat(spec.getPlans()).containsKey(ApiCRDFixtures.PLAN_NAME);
            soft.assertThat(spec.getListeners()).hasSize(1);
            soft.assertThat(spec.getEndpointGroups()).hasSize(1);
        });
    }

    @Test
    void should_mask_encrypted_property_values_unless_requested() {
        exportDomainService.initWith(List.of(aSpecWithAnEncryptedProperty()));
        var input = new ExportApiCRDUseCase.Input(
            ApiCRDFixtures.API_ID,
            IDExportStrategy.ALL,
            AuditInfo.builder().build(),
            false,
            false,
            true
        );

        var properties = useCase.execute(input).spec().getProperties();

        assertThat(properties).extracting(EncryptableProperty::getValue).containsExactly(ENCRYPTED_VALUE_MASK);
        assertThat(properties).extracting(EncryptableProperty::isEncrypted).containsExactly(true);
    }

    @Test
    void should_export_encrypted_property_values_when_requested() {
        exportDomainService.initWith(List.of(aSpecWithAnEncryptedProperty()));
        var input = new ExportApiCRDUseCase.Input(
            ApiCRDFixtures.API_ID,
            IDExportStrategy.ALL,
            AuditInfo.builder().build(),
            false,
            true,
            true
        );

        var properties = useCase.execute(input).spec().getProperties();

        assertThat(properties).extracting(EncryptableProperty::getValue).containsExactly("ciphertext");
    }

    @Test
    void should_keep_only_the_plan_security_type_unless_the_configuration_is_requested() {
        exportDomainService.initWith(List.of(aSpecWithAJwtPlan()));
        var input = new ExportApiCRDUseCase.Input(
            ApiCRDFixtures.API_ID,
            IDExportStrategy.ALL,
            AuditInfo.builder().build(),
            false,
            true,
            false
        );

        var security = useCase.execute(input).spec().getPlans().get(ApiCRDFixtures.PLAN_NAME).getSecurity();

        assertThat(security.getType()).isEqualTo("jwt");
        assertThat(security.getConfiguration()).isNull();
    }

    @Test
    void should_export_the_plan_security_configuration_when_requested() {
        exportDomainService.initWith(List.of(aSpecWithAJwtPlan()));
        var input = new ExportApiCRDUseCase.Input(
            ApiCRDFixtures.API_ID,
            IDExportStrategy.ALL,
            AuditInfo.builder().build(),
            false,
            true,
            true
        );

        var security = useCase.execute(input).spec().getPlans().get(ApiCRDFixtures.PLAN_NAME).getSecurity();

        assertThat(security.getConfiguration()).isEqualTo(JWT_CONFIGURATION);
    }

    private static final String JWT_CONFIGURATION = "{\"resolverParameter\":\"signing-key\"}";

    private static ApiCRDSpec aSpecWithAJwtPlan() {
        return ApiCRDFixtures.anApiCRD()
            .toBuilder()
            .plans(
                Map.of(
                    ApiCRDFixtures.PLAN_NAME,
                    PlanCRD.builder()
                        .name(ApiCRDFixtures.PLAN_NAME)
                        .id(ApiCRDFixtures.PLAN_ID)
                        .security(new PlanSecurity("jwt", JWT_CONFIGURATION))
                        .build()
                )
            )
            .build();
    }

    private static ApiCRDSpec aSpecWithAnEncryptedProperty() {
        return ApiCRDFixtures.anApiCRD()
            .toBuilder()
            .properties(List.of(EncryptableProperty.builder().key("secret").value("ciphertext").encrypted(true).build()))
            .build();
    }
}
