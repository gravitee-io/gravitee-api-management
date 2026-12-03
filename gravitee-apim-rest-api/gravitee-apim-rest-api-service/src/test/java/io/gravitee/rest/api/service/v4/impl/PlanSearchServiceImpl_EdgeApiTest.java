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
package io.gravitee.rest.api.service.v4.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.definition.model.v4.ApiType;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ApiProductsRepository;
import io.gravitee.repository.management.api.ApiRepository;
import io.gravitee.repository.management.api.PlanRepository;
import io.gravitee.repository.management.model.Api;
import io.gravitee.repository.management.model.Plan;
import io.gravitee.rest.api.model.v4.api.ApiEntity;
import io.gravitee.rest.api.model.v4.plan.GenericPlanEntity;
import io.gravitee.rest.api.model.v4.plan.PlanQuery;
import io.gravitee.rest.api.service.GroupService;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.PlanNotFoundException;
import io.gravitee.rest.api.service.v4.ApiSearchService;
import io.gravitee.rest.api.service.v4.PlanSearchService;
import io.gravitee.rest.api.service.v4.mapper.GenericApiMapper;
import io.gravitee.rest.api.service.v4.mapper.GenericPlanMapper;
import io.gravitee.rest.api.service.v4.mapper.PlanMapper;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class PlanSearchServiceImpl_EdgeApiTest {

    private static final String API_ID = "my-api";
    private static final String EDGE_API_ID = "my-edge-api";
    private static final String CARRIER_PLAN_ID = "my-edge-api-keyless";

    @Mock
    private PlanRepository planRepository;

    @Mock
    private ApiRepository apiRepository;

    @Mock
    private ApiProductsRepository apiProductRepository;

    @Mock
    private GroupService groupService;

    @Mock
    private ApiSearchService apiSearchService;

    @Mock
    private ObjectMapper objectMapper;

    @Mock
    private GenericApiMapper genericApiMapper;

    private PlanSearchService planSearchService;
    private Plan carrierPlan;

    @BeforeEach
    void setUp() throws TechnicalException {
        planSearchService = new PlanSearchServiceImpl(
            planRepository,
            apiRepository,
            apiProductRepository,
            groupService,
            apiSearchService,
            objectMapper,
            new GenericPlanMapper(new PlanMapper(), null, null, null, null),
            genericApiMapper
        );

        Api edgeApi = new Api();
        edgeApi.setId(EDGE_API_ID);
        edgeApi.setEnvironmentId(GraviteeContext.getDefaultEnvironment());
        edgeApi.setDefinitionVersion(DefinitionVersion.V4);
        edgeApi.setType(ApiType.EDGE);
        when(apiRepository.findById(EDGE_API_ID)).thenReturn(Optional.of(edgeApi));

        Api proxyApi = new Api();
        proxyApi.setId(API_ID);
        proxyApi.setEnvironmentId(GraviteeContext.getDefaultEnvironment());
        proxyApi.setDefinitionVersion(DefinitionVersion.V4);
        proxyApi.setType(ApiType.PROXY);
        when(apiRepository.findById(API_ID)).thenReturn(Optional.of(proxyApi));

        carrierPlan = Plan.builder()
            .id(CARRIER_PLAN_ID)
            .referenceId(EDGE_API_ID)
            .referenceType(Plan.PlanReferenceType.API)
            .environmentId(GraviteeContext.getDefaultEnvironment())
            .apiType(ApiType.EDGE)
            .security(Plan.PlanSecurityType.KEY_LESS)
            .status(Plan.Status.PUBLISHED)
            .build();
    }

    @Test
    void find_by_api_id_returns_no_plan_for_an_edge_api() throws TechnicalException {
        // Given
        when(planRepository.findByReferenceIdAndReferenceType(EDGE_API_ID, Plan.PlanReferenceType.API)).thenReturn(Set.of(carrierPlan));

        // When
        Set<GenericPlanEntity> plans = planSearchService.findByApi(GraviteeContext.getExecutionContext(), EDGE_API_ID, true);

        // Then
        assertThat(plans).isEmpty();
    }

    @Test
    void find_by_api_id_without_flow_returns_no_plan_for_an_edge_api() throws TechnicalException {
        // Given
        when(planRepository.findByReferenceIdAndReferenceType(EDGE_API_ID, Plan.PlanReferenceType.API)).thenReturn(Set.of(carrierPlan));

        // When
        Set<GenericPlanEntity> plans = planSearchService.findByApi(GraviteeContext.getExecutionContext(), EDGE_API_ID, false);

        // Then
        assertThat(plans).isEmpty();
    }

    @Test
    void find_by_api_entity_returns_no_plan_for_an_edge_api() throws TechnicalException {
        // Given
        ApiEntity edgeApiEntity = ApiEntity.builder().id(EDGE_API_ID).definitionVersion(DefinitionVersion.V4).type(ApiType.EDGE).build();
        when(planRepository.findByReferenceIdAndReferenceType(EDGE_API_ID, Plan.PlanReferenceType.API)).thenReturn(Set.of(carrierPlan));

        // When
        Set<GenericPlanEntity> plans = planSearchService.findByApi(GraviteeContext.getExecutionContext(), edgeApiEntity, true);

        // Then
        assertThat(plans).isEmpty();
    }

    @Test
    void search_returns_no_plan_for_an_edge_api() throws TechnicalException {
        // Given
        when(planRepository.findByReferenceIdAndReferenceType(EDGE_API_ID, Plan.PlanReferenceType.API)).thenReturn(Set.of(carrierPlan));
        PlanQuery query = PlanQuery.builder().referenceId(EDGE_API_ID).referenceType(GenericPlanEntity.ReferenceType.API).build();

        // When
        List<GenericPlanEntity> plans = planSearchService.search(GraviteeContext.getExecutionContext(), query, "user", true, true);

        // Then
        assertThat(plans).isEmpty();
    }

    @Test
    void find_by_id_does_not_find_a_plan_of_an_edge_api() throws TechnicalException {
        // Given
        when(planRepository.findById(CARRIER_PLAN_ID)).thenReturn(Optional.of(carrierPlan));

        // When / Then
        assertThatThrownBy(() -> planSearchService.findById(GraviteeContext.getExecutionContext(), CARRIER_PLAN_ID)).isInstanceOf(
            PlanNotFoundException.class
        );
    }

    @Test
    void find_by_id_in_leaves_out_plans_of_an_edge_api() throws TechnicalException {
        // Given
        Plan proxyPlan = Plan.builder()
            .id("proxy-plan")
            .type(Plan.PlanType.API)
            .referenceId(API_ID)
            .referenceType(Plan.PlanReferenceType.API)
            .validation(Plan.PlanValidationType.AUTO)
            .security(Plan.PlanSecurityType.KEY_LESS)
            .status(Plan.Status.PUBLISHED)
            .build();
        Set<String> ids = Set.of(CARRIER_PLAN_ID, proxyPlan.getId());
        when(planRepository.findByIdIn(ids)).thenReturn(Set.of(carrierPlan, proxyPlan));

        // When
        Set<GenericPlanEntity> plans = planSearchService.findByIdIn(GraviteeContext.getExecutionContext(), ids);

        // Then
        assertThat(plans).extracting(GenericPlanEntity::getId).containsExactly(proxyPlan.getId());
    }
}
