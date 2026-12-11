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
package io.gravitee.apim.core.api.domain_service.import_definition;

import static org.assertj.core.api.Assertions.assertThat;

import fixtures.core.model.ApiFixtures;
import fixtures.core.model.PlanFixtures;
import fixtures.definition.FlowFixtures;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.plan.model.PlanWithFlows;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.definition.model.v4.flow.Flow;
import io.gravitee.definition.model.v4.plan.PlanMode;
import io.gravitee.definition.model.v4.plan.PlanSecurity;
import io.gravitee.rest.api.model.v4.plan.GenericPlanEntity;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import lombok.SneakyThrows;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ImportDefinitionPlanDomainServiceTest {

    private static final String ORGANIZATION_ID = "organization-id";
    private static final String ENVIRONMENT_ID = "environment-id";
    private static final String USER = "user";
    private static final AuditInfo AUDIT_INFO = AuditInfo.builder()
        .organizationId(ORGANIZATION_ID)
        .environmentId(ENVIRONMENT_ID)
        .actor(AuditActor.builder().userId(USER).build())
        .build();
    private static final String API_ID = "api-id";
    private static final String API_CROSS_ID = "api-cross-id";
    private static final String OTHER_API_ID = "other-api-id";
    private static final Api EXISTING_API = ApiFixtures.aMessageApiV4()
        .toBuilder()
        .id(API_ID)
        .crossId(API_CROSS_ID)
        .name("api name")
        .environmentId(ENVIRONMENT_ID)
        .build();

    private final ImportDefinitionPlanDomainServiceTestInitializer initializer = new ImportDefinitionPlanDomainServiceTestInitializer();
    private ImportDefinitionPlanDomainService service;

    @BeforeEach
    void setUp() {
        service = initializer.initialize(ENVIRONMENT_ID);
    }

    @AfterEach
    void tearDown() {
        initializer.tearDown();
    }

    @Test
    @SneakyThrows
    public void should_update_api_plan() {
        var planToUpdate = PlanFixtures.HttpV4.anApiKey()
            .toBuilder()
            .crossId("plan-to-update")
            .apiId(API_ID)
            .referenceType(GenericPlanEntity.ReferenceType.API)
            .referenceId(API_ID)
            .environmentId(ENVIRONMENT_ID)
            .build();
        initializer.planCrudServiceInMemory.initWith(List.of(planToUpdate));

        Set<PlanWithFlows> importDefinitionPlans = Set.of(
            PlanWithFlows.builder()
                .id(planToUpdate.getId())
                .crossId(planToUpdate.getCrossId())
                .apiId(planToUpdate.getApiId())
                .referenceType(GenericPlanEntity.ReferenceType.API)
                .referenceId(API_ID)
                .environmentId(planToUpdate.getEnvironmentId())
                .definitionVersion(planToUpdate.getDefinitionVersion())
                .type(planToUpdate.getType())
                .planDefinitionHttpV4(planToUpdate.getPlanDefinitionHttpV4())
                .name("updated plan")
                .flows(List.of(FlowFixtures.aMessageFlowV4().toBuilder().id("updated-plan-flow").build()))
                .build()
        );

        assertThat(initializer.flowCrudServiceInMemory.getApiV4Flows(API_ID)).isEmpty();

        service.upsertPlanWithFlows(EXISTING_API, importDefinitionPlans, AUDIT_INFO);

        var apiPlans = initializer.planCrudServiceInMemory.findByApiId(API_ID);
        assertThat(apiPlans)
            .hasSize(1)
            .first()
            .satisfies(updatedPlan -> {
                assertThat(updatedPlan.getApiId()).isEqualTo(API_ID);
                assertThat(updatedPlan.getEnvironmentId()).isEqualTo(ENVIRONMENT_ID);
                assertThat(updatedPlan.getDefinitionVersion()).isEqualTo(DefinitionVersion.V4);
                assertThat(updatedPlan.getPlanDefinitionHttpV4().getSecurity().getType()).isEqualTo("api-key");
                assertThat(updatedPlan.getName()).isEqualTo("updated plan");
                assertThat(updatedPlan.getCrossId()).isEqualTo("plan-to-update");
            });

        assertThat(initializer.flowCrudServiceInMemory.getPlanV4Flows(planToUpdate.getId()))
            .extracting(Flow::getId)
            .containsOnly("updated-plan-flow");
    }

    @Test
    @SneakyThrows
    public void should_create_api_plans() {
        var planToCreate = PlanWithFlows.builder()
            .crossId("plan-to-create")
            .name("plan to create")
            .apiId(API_ID)
            .type(Plan.PlanType.API)
            .referenceType(Plan.ReferenceType.API)
            .referenceId(API_ID)
            .environmentId(ENVIRONMENT_ID)
            .definitionVersion(DefinitionVersion.V4)
            .planDefinitionHttpV4(
                io.gravitee.definition.model.v4.plan.Plan.builder()
                    .security(PlanSecurity.builder().type("api-key").build())
                    .mode(PlanMode.STANDARD)
                    .build()
            )
            .flows(Collections.emptyList())
            .build();

        assertThat(initializer.flowCrudServiceInMemory.getApiV4Flows(API_ID)).isEmpty();

        service.upsertPlanWithFlows(EXISTING_API, Set.of(planToCreate), AUDIT_INFO);

        var apiPlans = initializer.planCrudServiceInMemory.findByApiId(API_ID);
        assertThat(apiPlans)
            .hasSize(1)
            .first()
            .satisfies(
                (createdPlan -> {
                        assertThat(createdPlan.getApiId()).isEqualTo(API_ID);
                        assertThat(createdPlan.getEnvironmentId()).isEqualTo(ENVIRONMENT_ID);
                        assertThat(createdPlan.getDefinitionVersion()).isEqualTo(DefinitionVersion.V4);
                        assertThat(createdPlan.getPlanDefinitionHttpV4().getSecurity().getType()).isEqualTo("api-key");
                        assertThat(createdPlan.getPlanDefinitionHttpV4().getFlows()).isNullOrEmpty();
                        assertThat(createdPlan.getName()).isEqualTo("plan to create");
                        assertThat(createdPlan.getCrossId()).isEqualTo("plan-to-create");
                    })
            );
    }

    @Test
    @SneakyThrows
    public void should_remove_api_plans() {
        var planToUpdate = PlanFixtures.HttpV4.anApiKey()
            .toBuilder()
            .crossId("plan-to-update")
            .apiId(API_ID)
            .referenceType(GenericPlanEntity.ReferenceType.API)
            .referenceId(API_ID)
            .environmentId(ENVIRONMENT_ID)
            .build();
        var planToRemove = PlanFixtures.HttpV4.aKeyless()
            .toBuilder()
            .crossId("plan-to-remove")
            .apiId(API_ID)
            .referenceType(GenericPlanEntity.ReferenceType.API)
            .referenceId(API_ID)
            .environmentId(ENVIRONMENT_ID)
            .build();
        initializer.planCrudServiceInMemory.initWith(List.of(planToUpdate, planToRemove));

        Set<PlanWithFlows> importDefinitionPlans = Set.of(
            PlanWithFlows.builder()
                .id(planToUpdate.getId())
                .crossId(planToUpdate.getCrossId())
                .apiId(planToUpdate.getApiId())
                .referenceType(Plan.ReferenceType.API)
                .referenceId(API_ID)
                .environmentId(planToUpdate.getEnvironmentId())
                .definitionVersion(planToUpdate.getDefinitionVersion())
                .type(planToUpdate.getType())
                .planDefinitionHttpV4(planToUpdate.getPlanDefinitionHttpV4())
                .name("updated plan")
                .flows(Collections.emptyList())
                .build()
        );

        service.upsertPlanWithFlows(EXISTING_API, importDefinitionPlans, AUDIT_INFO);

        var apiPlans = initializer.planCrudServiceInMemory.findByApiId(API_ID);
        assertThat(apiPlans).hasSize(1).extracting(Plan::getCrossId).containsExactlyInAnyOrder(planToUpdate.getCrossId());
    }

    @Test
    @SneakyThrows
    void should_update_api_plan_when_export_has_plan_id_but_no_cross_id() {
        var planToUpdate = PlanFixtures.HttpV4.anApiKey()
            .toBuilder()
            .crossId("plan-cross-for-db-only")
            .apiId(API_ID)
            .referenceType(GenericPlanEntity.ReferenceType.API)
            .referenceId(API_ID)
            .environmentId(ENVIRONMENT_ID)
            .build();
        initializer.planCrudServiceInMemory.initWith(List.of(planToUpdate));

        Set<PlanWithFlows> importDefinitionPlans = Set.of(
            PlanWithFlows.builder()
                .id(planToUpdate.getId())
                .crossId(null)
                .apiId(planToUpdate.getApiId())
                .referenceType(GenericPlanEntity.ReferenceType.API)
                .referenceId(API_ID)
                .environmentId(planToUpdate.getEnvironmentId())
                .definitionVersion(planToUpdate.getDefinitionVersion())
                .type(planToUpdate.getType())
                .planDefinitionHttpV4(planToUpdate.getPlanDefinitionHttpV4())
                .name("updated after re-import without crossId in export")
                .flows(List.of(FlowFixtures.aMessageFlowV4().toBuilder().id("flow-after-reimport").build()))
                .build()
        );

        service.upsertPlanWithFlows(EXISTING_API, importDefinitionPlans, AUDIT_INFO);

        var apiPlans = initializer.planCrudServiceInMemory.findByApiId(API_ID);
        assertThat(apiPlans)
            .hasSize(1)
            .first()
            .satisfies(updatedPlan -> {
                assertThat(updatedPlan.getId()).isEqualTo(planToUpdate.getId());
                assertThat(updatedPlan.getName()).isEqualTo("updated after re-import without crossId in export");
                assertThat(updatedPlan.getCrossId()).isEqualTo("plan-cross-for-db-only");
            });

        assertThat(initializer.flowCrudServiceInMemory.getPlanV4Flows(planToUpdate.getId()))
            .extracting(Flow::getId)
            .containsOnly("flow-after-reimport");
    }

    @Test
    @SneakyThrows
    void should_preserve_reference_id_when_imported_plan_has_null_reference_fields() {
        var planToUpdate = PlanFixtures.HttpV4.anApiKey()
            .toBuilder()
            .crossId("plan-cross-for-db-only")
            .apiId(API_ID)
            .referenceType(GenericPlanEntity.ReferenceType.API)
            .referenceId(API_ID)
            .environmentId(ENVIRONMENT_ID)
            .build();
        initializer.planCrudServiceInMemory.initWith(List.of(planToUpdate));

        // Simulate import payload where referenceId/referenceType are absent (as produced by toHttpPlanWithFlows)
        Set<PlanWithFlows> importDefinitionPlans = Set.of(
            PlanWithFlows.builder()
                .id(planToUpdate.getId())
                .crossId(null)
                .referenceId(null)
                .referenceType(null)
                .definitionVersion(planToUpdate.getDefinitionVersion())
                .type(planToUpdate.getType())
                .planDefinitionHttpV4(planToUpdate.getPlanDefinitionHttpV4())
                .name("updated without reference fields in payload")
                .flows(Collections.emptyList())
                .build()
        );

        service.upsertPlanWithFlows(EXISTING_API, importDefinitionPlans, AUDIT_INFO);

        // Plan must still be findable by API id (referenceId must not have been nulled out)
        var apiPlans = initializer.planCrudServiceInMemory.findByApiId(API_ID);
        assertThat(apiPlans)
            .hasSize(1)
            .first()
            .satisfies(updatedPlan -> {
                assertThat(updatedPlan.getId()).isEqualTo(planToUpdate.getId());
                assertThat(updatedPlan.getReferenceId()).isEqualTo(API_ID);
                assertThat(updatedPlan.getReferenceType()).isEqualTo(GenericPlanEntity.ReferenceType.API);
                assertThat(updatedPlan.getName()).isEqualTo("updated without reference fields in payload");
            });
    }

    @Test
    @SneakyThrows
    void should_heal_reference_fields_for_legacy_plan_with_null_reference_id_and_type() {
        // Legacy plan in DB: created by old code that didn't set referenceId/referenceType.
        var legacyPlan = PlanFixtures.HttpV4.anApiKey()
            .toBuilder()
            .crossId("legacy-plan-cross")
            .apiId(API_ID)
            .referenceType(null)
            .referenceId(null)
            .environmentId(ENVIRONMENT_ID)
            .build();
        initializer.planCrudServiceInMemory.initWith(List.of(legacyPlan));

        // Incoming plan from a promotion export: id stripped, crossId preserved.
        Set<PlanWithFlows> importDefinitionPlans = Set.of(
            PlanWithFlows.builder()
                .id(null)
                .crossId(legacyPlan.getCrossId())
                .referenceId(null)
                .referenceType(null)
                .definitionVersion(legacyPlan.getDefinitionVersion())
                .type(legacyPlan.getType())
                .planDefinitionHttpV4(legacyPlan.getPlanDefinitionHttpV4())
                .name("healed plan")
                .flows(Collections.emptyList())
                .build()
        );

        service.upsertPlanWithFlows(EXISTING_API, importDefinitionPlans, AUDIT_INFO);

        // After promotion the plan must be queryable by API id (referenceId healed).
        var apiPlans = initializer.planCrudServiceInMemory.findByApiId(API_ID);
        assertThat(apiPlans)
            .hasSize(1)
            .first()
            .satisfies(p -> {
                assertThat(p.getId()).isEqualTo(legacyPlan.getId());
                assertThat(p.getCrossId()).isEqualTo("legacy-plan-cross");
                assertThat(p.getReferenceId()).isEqualTo(API_ID);
                assertThat(p.getReferenceType()).isEqualTo(GenericPlanEntity.ReferenceType.API);
                assertThat(p.getName()).isEqualTo("healed plan");
            });
    }

    @Test
    @SneakyThrows
    void should_update_by_plan_id_when_import_cross_id_does_not_match_any_saved_plan() {
        var planToUpdate = PlanFixtures.HttpV4.anApiKey()
            .toBuilder()
            .crossId("stored-cross-id")
            .apiId(API_ID)
            .referenceType(GenericPlanEntity.ReferenceType.API)
            .referenceId(API_ID)
            .environmentId(ENVIRONMENT_ID)
            .build();
        initializer.planCrudServiceInMemory.initWith(List.of(planToUpdate));

        Set<PlanWithFlows> importDefinitionPlans = Set.of(
            PlanWithFlows.builder()
                .id(planToUpdate.getId())
                .crossId("stale-or-wrong-cross-id-from-export")
                .apiId(planToUpdate.getApiId())
                .referenceType(GenericPlanEntity.ReferenceType.API)
                .referenceId(API_ID)
                .environmentId(planToUpdate.getEnvironmentId())
                .definitionVersion(planToUpdate.getDefinitionVersion())
                .type(planToUpdate.getType())
                .planDefinitionHttpV4(planToUpdate.getPlanDefinitionHttpV4())
                .name("updated via id fallback")
                .flows(Collections.emptyList())
                .build()
        );

        service.upsertPlanWithFlows(EXISTING_API, importDefinitionPlans, AUDIT_INFO);

        var apiPlans = initializer.planCrudServiceInMemory.findByApiId(API_ID);
        assertThat(apiPlans)
            .hasSize(1)
            .first()
            .satisfies(p -> {
                assertThat(p.getId()).isEqualTo(planToUpdate.getId());
                assertThat(p.getName()).isEqualTo("updated via id fallback");
            });
    }

    @ParameterizedTest
    @ValueSource(strings = { ENVIRONMENT_ID, "source-environment-id" })
    @SneakyThrows
    void should_create_plan_when_cross_id_matches_a_plan_of_another_api(String environmentId) {
        var otherApiPlan = aPlanOf(OTHER_API_ID, environmentId, "other-api-plan", "shared-cross-id");
        initializer.planCrudServiceInMemory.initWith(List.of(otherApiPlan));

        service.upsertPlanWithFlows(EXISTING_API, Set.of(anIncomingKeylessPlan("shared-cross-id")), AUDIT_INFO);

        assertUntouched(otherApiPlan);
        assertThat(initializer.planCrudServiceInMemory.findByApiId(API_ID))
            .singleElement()
            .satisfies(created -> {
                assertThat(created.getId()).isNotEqualTo(otherApiPlan.getId());
                assertThat(created.getCrossId()).isEqualTo("shared-cross-id");
                assertThat(created.getName()).isEqualTo("incoming plan");
                assertThat(created.getEnvironmentId()).isEqualTo(ENVIRONMENT_ID);
            });
    }

    @Test
    @SneakyThrows
    void should_not_delete_plans_of_other_environments_sharing_the_incoming_cross_id() {
        // Both plans carry the incoming cross id, as the plans of an API promoted to two environments do.
        var planInEnvironmentA = aPlanOf("api-in-environment-a", "environment-a", "plan-in-environment-a", "promoted-cross-id");
        var planInEnvironmentB = aPlanOf("api-in-environment-b", "environment-b", "plan-in-environment-b", "promoted-cross-id");
        initializer.planCrudServiceInMemory.initWith(List.of(planInEnvironmentA, planInEnvironmentB));

        service.upsertPlanWithFlows(EXISTING_API, Set.of(anIncomingKeylessPlan("promoted-cross-id")), AUDIT_INFO);

        assertUntouched(planInEnvironmentA);
        assertUntouched(planInEnvironmentB);
        assertThat(initializer.planCrudServiceInMemory.findByApiId(API_ID)).hasSize(1);
    }

    @Test
    @SneakyThrows
    void should_not_heal_a_legacy_plan_of_another_api() {
        var otherApiLegacyPlan = asLegacyPlan(aPlanOf(OTHER_API_ID, ENVIRONMENT_ID, "other-api-legacy-plan", "legacy-cross-id"));
        initializer.planCrudServiceInMemory.initWith(List.of(otherApiLegacyPlan));

        service.upsertPlanWithFlows(EXISTING_API, Set.of(anIncomingKeylessPlan("legacy-cross-id")), AUDIT_INFO);

        assertUntouched(otherApiLegacyPlan);
        assertThat(initializer.planCrudServiceInMemory.findByApiId(API_ID))
            .singleElement()
            .satisfies(created -> assertThat(created.getId()).isNotEqualTo(otherApiLegacyPlan.getId()));
    }

    @Test
    @SneakyThrows
    void should_not_match_a_plan_whose_legacy_api_is_the_target_but_reference_is_another_api() {
        var otherApiPlan = aPlanOf(OTHER_API_ID, ENVIRONMENT_ID, "other-api-plan", "shared-cross-id").toBuilder().apiId(API_ID).build();
        initializer.planCrudServiceInMemory.initWith(List.of(otherApiPlan));

        service.upsertPlanWithFlows(EXISTING_API, Set.of(anIncomingKeylessPlan("shared-cross-id")), AUDIT_INFO);

        assertUntouched(otherApiPlan);
        assertThat(initializer.planCrudServiceInMemory.findByApiId(API_ID))
            .singleElement()
            .satisfies(created -> assertThat(created.getId()).isNotEqualTo(otherApiPlan.getId()));
    }

    @Test
    @SneakyThrows
    void should_heal_only_the_legacy_plan_of_the_target_api_when_another_api_shares_its_cross_id() {
        var legacyPlan = asLegacyPlan(aPlanOf(API_ID, ENVIRONMENT_ID, "legacy-plan", "shared-cross-id"));
        var otherApiPlan = aPlanOf(OTHER_API_ID, ENVIRONMENT_ID, "other-api-plan", "shared-cross-id");
        initializer.planCrudServiceInMemory.initWith(List.of(legacyPlan, otherApiPlan));

        service.upsertPlanWithFlows(EXISTING_API, Set.of(anIncomingKeylessPlan("shared-cross-id")), AUDIT_INFO);

        assertUntouched(otherApiPlan);
        assertThat(initializer.planCrudServiceInMemory.findByApiId(API_ID))
            .singleElement()
            .satisfies(healed -> {
                assertThat(healed.getId()).isEqualTo(legacyPlan.getId());
                assertThat(healed.getReferenceId()).isEqualTo(API_ID);
                assertThat(healed.getName()).isEqualTo("incoming plan");
            });
    }

    @Test
    @SneakyThrows
    void should_not_heal_a_legacy_plan_stored_in_another_environment() {
        var legacyPlanElsewhere = asLegacyPlan(aPlanOf(API_ID, "another-environment-id", "legacy-plan-elsewhere", "legacy-cross-id"));
        initializer.planCrudServiceInMemory.initWith(List.of(legacyPlanElsewhere));

        service.upsertPlanWithFlows(EXISTING_API, Set.of(anIncomingKeylessPlan("legacy-cross-id")), AUDIT_INFO);

        assertUntouched(legacyPlanElsewhere);
        assertThat(initializer.planCrudServiceInMemory.findByApiId(API_ID))
            .singleElement()
            .satisfies(created -> assertThat(created.getId()).isNotEqualTo(legacyPlanElsewhere.getId()));
    }

    /** The stored plan still has the API, name and security it was seeded with. */
    private void assertUntouched(Plan seeded) {
        assertThat(initializer.planCrudServiceInMemory.findById(seeded.getId()))
            .get()
            .satisfies(stored -> {
                assertThat(stored.getApiId()).isEqualTo(seeded.getApiId());
                assertThat(stored.getReferenceId()).isEqualTo(seeded.getReferenceId());
                assertThat(stored.getEnvironmentId()).isEqualTo(seeded.getEnvironmentId());
                assertThat(stored.getName()).isEqualTo(seeded.getName());
                assertThat(stored.getPlanDefinitionHttpV4().getSecurity().getType()).isEqualTo("api-key");
            });
    }

    private static Plan aPlanOf(String apiId, String environmentId, String planId, String crossId) {
        return PlanFixtures.HttpV4.anApiKey()
            .toBuilder()
            .id(planId)
            .crossId(crossId)
            .name("plan of " + apiId)
            .apiId(apiId)
            .referenceType(GenericPlanEntity.ReferenceType.API)
            .referenceId(apiId)
            .environmentId(environmentId)
            .build();
    }

    /** A plan as written before 4.11: its API is in the deprecated {@code api} field only. */
    private static Plan asLegacyPlan(Plan plan) {
        return plan.toBuilder().referenceType(null).referenceId(null).build();
    }

    /** A plan as an import or a promotion sends it: no id, a cross id. */
    private static PlanWithFlows anIncomingKeylessPlan(String crossId) {
        var keyless = PlanFixtures.HttpV4.aKeyless();
        return PlanWithFlows.builder()
            .id(null)
            .crossId(crossId)
            .name("incoming plan")
            .type(keyless.getType())
            .definitionVersion(keyless.getDefinitionVersion())
            .planDefinitionHttpV4(keyless.getPlanDefinitionHttpV4())
            .flows(Collections.emptyList())
            .build();
    }
}
