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
package io.gravitee.rest.api.service.v4.mapper;

import static org.junit.jupiter.api.Assertions.*;

import io.gravitee.apim.infra.adapter.PlanAdapter;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.definition.model.federation.FederatedPlan;
import io.gravitee.definition.model.v4.ApiType;
import io.gravitee.definition.model.v4.flow.Flow;
import io.gravitee.definition.model.v4.nativeapi.NativeFlow;
import io.gravitee.definition.model.v4.plan.PlanMode;
import io.gravitee.definition.model.v4.plan.PlanSecurity;
import io.gravitee.definition.model.v4.plan.PlanStatus;
import io.gravitee.repository.management.model.Api;
import io.gravitee.repository.management.model.Plan;
import io.gravitee.rest.api.model.v4.nativeapi.NativePlanEntity;
import io.gravitee.rest.api.model.v4.plan.GenericPlanEntity;
import io.gravitee.rest.api.model.v4.plan.NewPlanEntity;
import io.gravitee.rest.api.model.v4.plan.PlanEntity;
import io.gravitee.rest.api.model.v4.plan.PlanSecurityType;
import io.gravitee.rest.api.model.v4.plan.PlanType;
import io.gravitee.rest.api.model.v4.plan.PlanValidationType;
import io.gravitee.rest.api.model.v4.plan.UpdatePlanEntity;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/**
 * @author Guillaume LAMIRAND (guillaume.lamirand at graviteesource.com)
 * @author GraviteeSource Team
 */
@MockitoSettings(strictness = Strictness.WARN)
@ExtendWith(MockitoExtension.class)
public class PlanMapperTest {

    private final PlanMapper planMapper = new PlanMapper();

    @Test
    public void shouldConvertPlanEntityToPlan() {
        var planEntity = buildTestPlanEntity();

        io.gravitee.definition.model.v4.plan.Plan plan = planMapper.toDefinition(planEntity);
        assertEquals(plan.getId(), planEntity.getId());
        assertEquals(plan.getName(), planEntity.getName());
        assertEquals(plan.getMode().name(), planEntity.getMode().name());
        assertEquals(plan.getStatus().name(), planEntity.getStatus().name());
        assertEquals(plan.getSecurity().getType(), planEntity.getSecurity().getType());
        assertEquals(plan.getSelectionRule(), planEntity.getSelectionRule());
        assertSame(plan.getTags(), planEntity.getTags());
    }

    @Test
    public void shouldConvertPlanToPlanEntity() {
        Plan plan = new Plan();
        plan.setId("123123-1531-4563456166");
        plan.setName("Plan name");
        plan.setDescription("Description for the new plan");
        plan.setValidation(Plan.PlanValidationType.AUTO);
        plan.setType(Plan.PlanType.API);
        plan.setMode(Plan.PlanMode.STANDARD);
        plan.setStatus(Plan.Status.STAGING);
        plan.setApi("api1");
        plan.setReferenceId("api1");
        plan.setReferenceType(Plan.PlanReferenceType.API);
        plan.setGeneralConditions("general_conditions");
        plan.setSecurity(Plan.PlanSecurityType.KEY_LESS);

        List<Flow> flows = new ArrayList<>();

        PlanEntity planEntity = planMapper.toEntity(plan, flows);

        assertEquals(plan.getId(), planEntity.getId());
        assertEquals(plan.getName(), planEntity.getName());
        assertEquals(plan.getDescription(), planEntity.getDescription());
        assertEquals(plan.getValidation().name(), planEntity.getValidation().name());
        assertEquals(plan.getStatus().name(), planEntity.getStatus().name());
        assertEquals(plan.getReferenceId(), planEntity.getReferenceId());
        assertEquals(plan.getGeneralConditions(), planEntity.getGeneralConditions());
        assertEquals(PlanSecurityType.KEY_LESS.getLabel(), planEntity.getSecurity().getType());
        assertSame(flows, planEntity.getFlows());
    }

    @Test
    public void shouldConvertNativePlanEntityToPlan() {
        var planEntity = buildTestNativePlanEntity();

        var planDefinition = planMapper.toNativeDefinition(planEntity);
        assertEquals(planDefinition.getId(), planEntity.getId());
        assertEquals(planDefinition.getName(), planEntity.getName());
        assertEquals(planDefinition.getMode().name(), planEntity.getMode().name());
        assertEquals(planDefinition.getStatus().name(), planEntity.getStatus().name());
        assertEquals(planDefinition.getSecurity().getType(), planEntity.getSecurity().getType());
        assertEquals(planDefinition.getSelectionRule(), planEntity.getSelectionRule());
        assertSame(planDefinition.getTags(), planEntity.getTags());
    }

    @Test
    public void shouldConvertPlanToNativePlanEntity() {
        Plan plan = new Plan();
        plan.setId("123123-1531-4563456166");
        plan.setName("Plan name");
        plan.setDescription("Description for the new plan");
        plan.setValidation(Plan.PlanValidationType.AUTO);
        plan.setType(Plan.PlanType.API);
        plan.setMode(Plan.PlanMode.STANDARD);
        plan.setStatus(Plan.Status.STAGING);
        plan.setApi("api1");
        plan.setReferenceId("api1");
        plan.setReferenceType(Plan.PlanReferenceType.API);
        plan.setGeneralConditions("general_conditions");
        plan.setSecurity(Plan.PlanSecurityType.KEY_LESS);
        plan.setApiType(ApiType.NATIVE);

        List<NativeFlow> flows = new ArrayList<>();

        var planEntity = planMapper.toNativeEntity(plan, flows);

        assertEquals(plan.getId(), planEntity.getId());
        assertEquals(plan.getName(), planEntity.getName());
        assertEquals(plan.getDescription(), planEntity.getDescription());
        assertEquals(plan.getValidation().name(), planEntity.getValidation().name());
        assertEquals(plan.getStatus().name(), planEntity.getStatus().name());
        assertEquals(plan.getReferenceId(), planEntity.getReferenceId());
        assertEquals(plan.getGeneralConditions(), planEntity.getGeneralConditions());
        assertEquals(PlanSecurityType.KEY_LESS.getLabel(), planEntity.getSecurity().getType());
        assertEquals(plan.getApiType(), planEntity.getApiType());
        assertSame(flows, planEntity.getFlows());
    }

    @Test
    public void should_keep_the_stored_plan_type() {
        Plan plan = storedKeylessPlan();
        plan.setType(Plan.PlanType.CATALOG);

        assertEquals(PlanType.CATALOG, planMapper.toEntity(plan, List.of()).getType());
        assertEquals(PlanType.CATALOG, planMapper.toNativeEntity(plan, List.of()).getType());
    }

    @Test
    public void should_default_the_plan_type_to_api_when_none_is_stored() {
        Plan plan = storedKeylessPlan();

        assertEquals(PlanType.API, planMapper.toEntity(plan, List.of()).getType());
        assertEquals(PlanType.API, planMapper.toNativeEntity(plan, List.of()).getType());
    }

    @Test
    public void should_read_the_not_found_mark_of_a_federated_plan() {
        Plan plan = storedKeylessPlan();
        plan.setDefinitionVersion(DefinitionVersion.FEDERATED);
        plan.setDefinition(
            PlanAdapter.INSTANCE.serializeFederatedPlan(
                FederatedPlan.builder().id("plan-id").providerId("p1").notFoundSince(new Date(1700000000000L)).build()
            )
        );

        assertEquals(new Date(1700000000000L), planMapper.toEntity(plan, List.of()).getNotFoundInProviderSince());
    }

    @Test
    public void should_leave_the_not_found_mark_empty_when_the_federated_plan_carries_none() {
        Plan plan = storedKeylessPlan();
        plan.setDefinitionVersion(DefinitionVersion.FEDERATED);
        plan.setDefinition("{\"id\":\"plan-id\",\"providerId\":\"p1\"}");

        assertNull(planMapper.toEntity(plan, List.of()).getNotFoundInProviderSince());
    }

    private static Plan storedKeylessPlan() {
        Plan plan = new Plan();
        plan.setId("plan-id");
        plan.setValidation(Plan.PlanValidationType.AUTO);
        plan.setMode(Plan.PlanMode.STANDARD);
        plan.setSecurity(Plan.PlanSecurityType.KEY_LESS);
        plan.setReferenceId("api1");
        plan.setReferenceType(Plan.PlanReferenceType.API);
        return plan;
    }

    @Test
    public void shouldConvertPushPlanToPlanEntity() {
        Plan plan = new Plan();
        plan.setId("123123-1531-4563456166");
        plan.setName("Push plan name");
        plan.setDescription("Description for the new plan");
        plan.setValidation(Plan.PlanValidationType.AUTO);
        plan.setType(Plan.PlanType.API);
        plan.setMode(Plan.PlanMode.PUSH);
        plan.setStatus(Plan.Status.STAGING);
        plan.setApi("api1");
        plan.setReferenceId("api1");
        plan.setReferenceType(Plan.PlanReferenceType.API);
        plan.setGeneralConditions("general_conditions");

        List<Flow> flows = new ArrayList<>();

        PlanEntity planEntity = planMapper.toEntity(plan, flows);

        assertEquals(plan.getId(), planEntity.getId());
        assertEquals(plan.getName(), planEntity.getName());
        assertEquals(plan.getDescription(), planEntity.getDescription());
        assertEquals(plan.getValidation().name(), planEntity.getValidation().name());
        assertEquals(plan.getStatus().name(), planEntity.getStatus().name());
        assertEquals(plan.getReferenceId(), planEntity.getReferenceId());
        assertEquals(plan.getGeneralConditions(), planEntity.getGeneralConditions());
        assertEquals(PlanMode.PUSH, planEntity.getMode());
        assertNull(planEntity.getSecurity());
        assertSame(flows, planEntity.getFlows());
    }

    @Test
    public void shouldConvertPlanEntityToUpdatePlanEntity() {
        final PlanEntity actual = buildTestPlanEntity();
        final UpdatePlanEntity result = planMapper.toUpdatePlanEntity(actual);

        assertEquals(result.getId(), actual.getId());
        assertEquals(result.getName(), actual.getName());
        assertEquals(result.getDescription(), actual.getDescription());
        assertEquals(result.getValidation(), actual.getValidation());
        assertEquals(result.getSecurity(), actual.getSecurity());
        assertEquals(result.getCharacteristics(), actual.getCharacteristics());
        assertEquals(result.getExcludedGroups(), actual.getExcludedGroups());
        assertEquals(result.isCommentRequired(), actual.isCommentRequired());
        assertEquals(result.getCommentMessage(), actual.getCommentMessage());
        assertEquals(result.getGeneralConditions(), actual.getGeneralConditions());
        assertEquals(result.getTags(), actual.getTags());
        assertEquals(result.getSelectionRule(), actual.getSelectionRule());
        assertSame(result.getFlows(), actual.getFlows());
    }

    @Test
    public void toUpdatePlanEntity_should_not_set_fields_with_default_value_to_null() {
        final PlanEntity actual = buildTestPlanEntity();
        actual.setFlows(null);
        final UpdatePlanEntity result = planMapper.toUpdatePlanEntity(actual);

        assertEquals(result.getId(), actual.getId());
        assertEquals(result.getName(), actual.getName());
        assertEquals(result.getDescription(), actual.getDescription());
        assertEquals(result.getValidation(), actual.getValidation());
        assertEquals(result.getSecurity(), actual.getSecurity());
        assertEquals(result.getCharacteristics(), actual.getCharacteristics());
        assertEquals(result.getExcludedGroups(), actual.getExcludedGroups());
        assertEquals(result.isCommentRequired(), actual.isCommentRequired());
        assertEquals(result.getCommentMessage(), actual.getCommentMessage());
        assertEquals(result.getGeneralConditions(), actual.getGeneralConditions());
        assertEquals(result.getTags(), actual.getTags());
        assertEquals(result.getSelectionRule(), actual.getSelectionRule());
        assertEquals(result.getFlows(), actual.getFlows());
    }

    @Test
    public void shouldConvertPlanEntityToNewPlanEntity() {
        final PlanEntity actual = buildTestPlanEntity();
        final NewPlanEntity result = planMapper.toNewPlanEntity(actual);

        assertEquals(result.getId(), actual.getId());
        assertEquals(result.getReferenceId(), actual.getReferenceId());
        assertEquals(result.getName(), actual.getName());
        assertEquals(result.getDescription(), actual.getDescription());
        assertEquals(result.getValidation(), actual.getValidation());
        assertEquals(result.getSecurity(), actual.getSecurity());
        assertEquals(result.getSecurity(), actual.getSecurity());
        assertEquals(result.getReferenceType(), actual.getReferenceType());
        assertEquals(result.getStatus(), actual.getStatus());
        assertEquals(result.getFlows(), actual.getFlows());
        assertEquals(result.getCharacteristics(), actual.getCharacteristics());
        assertEquals(result.getExcludedGroups(), actual.getExcludedGroups());
        assertEquals(result.isCommentRequired(), actual.isCommentRequired());
        assertEquals(result.getCommentMessage(), actual.getCommentMessage());
        assertEquals(result.getGeneralConditions(), actual.getGeneralConditions());
        assertEquals(result.getTags(), actual.getTags());
        assertEquals(result.getSelectionRule(), actual.getSelectionRule());
    }

    @Test
    public void sshouldNotSetFieldsWithDefaultValueToNull() {
        final PlanEntity actual = buildTestPlanEntity();
        actual.setValidation(null);
        actual.setSecurity(null);
        actual.setType(null);
        actual.setStatus(null);
        actual.setFlows(null);
        final NewPlanEntity result = planMapper.toNewPlanEntity(actual);

        assertEquals(result.getId(), actual.getId());
        assertEquals(result.getReferenceId(), actual.getReferenceId());
        assertEquals(result.getName(), actual.getName());
        assertEquals(result.getDescription(), actual.getDescription());
        assertEquals(result.getValidation(), PlanValidationType.MANUAL);
        assertEquals(result.getSecurity(), actual.getSecurity());
        assertEquals(result.getReferenceType(), GenericPlanEntity.ReferenceType.API.API);
        assertEquals(result.getStatus(), PlanStatus.STAGING);
        assertEquals(result.getReferenceId(), actual.getReferenceId());
        assertEquals(result.getFlows(), new ArrayList<>());
        assertEquals(result.getCharacteristics(), actual.getCharacteristics());
        assertEquals(result.getExcludedGroups(), actual.getExcludedGroups());
        assertEquals(result.isCommentRequired(), actual.isCommentRequired());
        assertEquals(result.getCommentMessage(), actual.getCommentMessage());
        assertEquals(result.getGeneralConditions(), actual.getGeneralConditions());
        assertEquals(result.getTags(), actual.getTags());
        assertEquals(result.getSelectionRule(), actual.getSelectionRule());
    }

    @Test
    public void toNewPlanEntity_should_keep_crossId() {
        PlanEntity planEntity = buildTestPlanEntity();
        planEntity.setCrossId("test-cross-id");

        NewPlanEntity newPlanEntity = planMapper.toNewPlanEntity(planEntity);

        assertEquals("test-cross-id", newPlanEntity.getCrossId());
    }

    @Test
    public void toNewPlanEntity_should_reset_crossId_if_param_set_to_true() {
        PlanEntity planEntity = buildTestPlanEntity();
        planEntity.setCrossId("test-cross-id");

        NewPlanEntity newPlanEntity = planMapper.toNewPlanEntity(planEntity, true);

        assertNull(newPlanEntity.getCrossId());
    }

    @Test
    public void toNewPlanEntity_should_keep_hrid() {
        PlanEntity planEntity = buildTestPlanEntity();
        planEntity.setHrid("plan-test");

        NewPlanEntity newPlanEntity = planMapper.toNewPlanEntity(planEntity);

        assertEquals("plan-test", newPlanEntity.getHrid());
    }

    @Test
    public void toRepository_should_keep_hrid_of_new_plan() {
        NewPlanEntity newPlanEntity = planMapper.toNewPlanEntity(buildTestPlanEntity());
        newPlanEntity.setHrid("plan-test");

        Plan plan = planMapper.toRepository(newPlanEntity, new Api());

        assertEquals("plan-test", plan.getHrid());
    }

    private PlanEntity buildTestPlanEntity() {
        final PlanEntity planEntity = new PlanEntity();
        planEntity.setId("plan-id");
        planEntity.setReferenceId("api-id");
        planEntity.setName("plan-name");
        planEntity.setDescription("description");
        planEntity.setValidation(PlanValidationType.AUTO);
        PlanSecurity security = new PlanSecurity();
        security.setType(PlanSecurityType.JWT.getLabel());
        security.setConfiguration("definition");
        planEntity.setMode(PlanMode.STANDARD);
        planEntity.setSecurity(security);
        planEntity.setReferenceType(GenericPlanEntity.ReferenceType.API.API);
        planEntity.setStatus(PlanStatus.STAGING);
        planEntity.setFlows(new ArrayList<>());
        planEntity.setCharacteristics(new ArrayList<>());
        planEntity.setExcludedGroups(new ArrayList<>());
        planEntity.setCommentRequired(true);
        planEntity.setCommentMessage("comment-message");
        planEntity.setGeneralConditions("conditions");
        planEntity.setTags(new HashSet<>());
        planEntity.setSelectionRule("selection-rule");
        return planEntity;
    }

    private NativePlanEntity buildTestNativePlanEntity() {
        final NativePlanEntity planEntity = new NativePlanEntity();
        planEntity.setId("plan-id");
        planEntity.setApiId("api-id");
        planEntity.setName("plan-name");
        planEntity.setDescription("description");
        planEntity.setValidation(PlanValidationType.AUTO);
        PlanSecurity security = new PlanSecurity();
        security.setType(PlanSecurityType.JWT.getLabel());
        security.setConfiguration("definition");
        planEntity.setMode(PlanMode.STANDARD);
        planEntity.setSecurity(security);
        planEntity.setType(PlanType.API);
        planEntity.setStatus(PlanStatus.STAGING);
        planEntity.setFlows(new ArrayList<>());
        planEntity.setCharacteristics(new ArrayList<>());
        planEntity.setExcludedGroups(new ArrayList<>());
        planEntity.setCommentRequired(true);
        planEntity.setCommentMessage("comment-message");
        planEntity.setGeneralConditions("conditions");
        planEntity.setTags(new HashSet<>());
        planEntity.setSelectionRule("selection-rule");
        return planEntity;
    }
}
