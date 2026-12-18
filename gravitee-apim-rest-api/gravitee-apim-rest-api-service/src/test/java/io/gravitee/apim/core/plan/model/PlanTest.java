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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import fixtures.core.model.PlanFixtures;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.rest.api.model.v4.plan.GenericPlanEntity;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class PlanTest {

    @Test
    void update_should_keep_existing_validation_when_updated_plan_has_none() {
        var existing = PlanFixtures.HttpV4.anApiKey().toBuilder().validation(Plan.PlanValidationType.AUTO).build();
        var incoming = PlanFixtures.HttpV4.anApiKey().toBuilder().validation(null).build();

        var result = existing.update(incoming);

        assertThat(result.getValidation()).isEqualTo(Plan.PlanValidationType.AUTO);
    }

    @Test
    void update_should_apply_validation_when_updated_plan_has_one() {
        var existing = PlanFixtures.HttpV4.anApiKey().toBuilder().validation(Plan.PlanValidationType.AUTO).build();
        var incoming = PlanFixtures.HttpV4.anApiKey().toBuilder().validation(Plan.PlanValidationType.MANUAL).build();

        var result = existing.update(incoming);

        assertThat(result.getValidation()).isEqualTo(Plan.PlanValidationType.MANUAL);
    }

    @Test
    void update_should_keep_existing_owner_when_updated_plan_has_none() {
        var existing = PlanFixtures.HttpV4.anApiKey();
        var incoming = existing.toBuilder().referenceId(null).referenceType(null).build();

        var result = existing.update(incoming);

        assertThat(result.getReferenceId()).isEqualTo(existing.getReferenceId());
        assertThat(result.getReferenceType()).isEqualTo(existing.getReferenceType());
    }

    @Test
    void update_should_refuse_another_api_as_owner() {
        var existing = PlanFixtures.HttpV4.anApiKey();
        var incoming = existing.toBuilder().referenceId("another-api").build();

        var throwable = catchThrowable(() -> existing.update(incoming));

        assertThat(throwable).isInstanceOf(ValidationDomainException.class);
    }

    @Test
    void update_should_refuse_another_owner_type() {
        var existing = PlanFixtures.HttpV4.anApiKey();
        var incoming = existing.toBuilder().referenceType(GenericPlanEntity.ReferenceType.API_PRODUCT).build();

        var throwable = catchThrowable(() -> existing.update(incoming));

        assertThat(throwable).isInstanceOf(ValidationDomainException.class);
    }

    @Test
    void update_should_set_the_owner_of_a_legacy_plan_to_its_own_api() {
        var existing = aLegacyPlanOf("my-api");
        var incoming = existing.toBuilder().referenceId("my-api").referenceType(GenericPlanEntity.ReferenceType.API).build();

        var result = existing.update(incoming);

        assertThat(result.getReferenceId()).isEqualTo("my-api");
        assertThat(result.getReferenceType()).isEqualTo(GenericPlanEntity.ReferenceType.API);
    }

    @Test
    void update_should_refuse_another_api_as_owner_of_a_legacy_plan() {
        var existing = aLegacyPlanOf("my-api");
        var incoming = existing.toBuilder().referenceId("another-api").referenceType(GenericPlanEntity.ReferenceType.API).build();

        var throwable = catchThrowable(() -> existing.update(incoming));

        assertThat(throwable).isInstanceOf(ValidationDomainException.class);
    }

    @Test
    void update_should_refuse_an_api_product_as_owner_of_a_legacy_plan() {
        var existing = aLegacyPlanOf("my-api");
        var incoming = existing.toBuilder().referenceId("my-api").referenceType(GenericPlanEntity.ReferenceType.API_PRODUCT).build();

        var throwable = catchThrowable(() -> existing.update(incoming));

        assertThat(throwable).isInstanceOf(ValidationDomainException.class);
    }

    @Test
    void update_should_refuse_an_api_product_type_without_owner_on_a_legacy_plan() {
        var existing = aLegacyPlanOf("my-api");
        var incoming = existing.toBuilder().referenceId(null).referenceType(GenericPlanEntity.ReferenceType.API_PRODUCT).build();

        var throwable = catchThrowable(() -> existing.update(incoming));

        assertThat(throwable).isInstanceOf(ValidationDomainException.class);
    }

    @Test
    void update_should_leave_a_legacy_plan_without_owner_when_updated_plan_has_none() {
        var existing = aLegacyPlanOf("my-api");

        var result = existing.update(existing.toBuilder().build());

        assertThat(result.getReferenceId()).isNull();
        assertThat(result.getReferenceType()).isNull();
    }

    private static Plan aLegacyPlanOf(String apiId) {
        return PlanFixtures.HttpV4.anApiKey().toBuilder().apiId(apiId).referenceId(null).referenceType(null).build();
    }

    @Test
    void update_should_follow_the_provider_references_of_a_federated_plan() {
        var existing = aFederatedPlan("provider-plan-v1", null);
        var incoming = aFederatedPlan("provider-plan-v2", "provider-product");

        var result = existing.update(incoming);

        assertThat(result.getFederatedPlanDefinition().getProviderId()).isEqualTo("provider-plan-v2");
        assertThat(result.getFederatedPlanDefinition().getStableId()).isEqualTo("provider-product");
    }

    @Test
    void update_should_keep_the_provider_references_of_a_federated_plan_when_updated_plan_has_none() {
        var existing = aFederatedPlan("provider-plan-v1", "provider-product");
        var incoming = aFederatedPlan(null, null);

        var result = existing.update(incoming);

        assertThat(result.getFederatedPlanDefinition().getProviderId()).isEqualTo("provider-plan-v1");
        assertThat(result.getFederatedPlanDefinition().getStableId()).isEqualTo("provider-product");
    }

    private static Plan aFederatedPlan(String providerId, String stableId) {
        var plan = PlanFixtures.aFederatedPlan();
        return plan
            .toBuilder()
            .federatedPlanDefinition(plan.getFederatedPlanDefinition().toBuilder().providerId(providerId).stableId(stableId).build())
            .build();
    }
}
