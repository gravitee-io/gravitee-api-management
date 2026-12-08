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
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.definition.model.v4.ApiType;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ApiProductsRepository;
import io.gravitee.repository.management.api.ApiRepository;
import io.gravitee.repository.management.api.PlanRepository;
import io.gravitee.repository.management.model.Api;
import io.gravitee.repository.management.model.ApiProduct;
import io.gravitee.repository.management.model.Plan;
import io.gravitee.rest.api.model.v4.api.ApiEntity;
import io.gravitee.rest.api.model.v4.plan.GenericPlanEntity;
import io.gravitee.rest.api.model.v4.plan.PlanEntity;
import io.gravitee.rest.api.model.v4.plan.PlanQuery;
import io.gravitee.rest.api.model.v4.plan.PlanSecurityType;
import io.gravitee.rest.api.service.GroupService;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.PlanNotFoundException;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import io.gravitee.rest.api.service.v4.ApiSearchService;
import io.gravitee.rest.api.service.v4.PlanSearchService;
import io.gravitee.rest.api.service.v4.mapper.GenericApiMapper;
import io.gravitee.rest.api.service.v4.mapper.GenericPlanMapper;
import io.gravitee.rest.api.service.v4.mapper.PlanMapper;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/**
 * @author David BRASSELY (david.brassely at graviteesource.com)
 * @author Nicolas GERAUD (nicolas.geraud at graviteesource.com)
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class PlanSearchServiceImplTest {

    private static final String PLAN_ID = "my-plan";
    private static final String API_ID = "my-api";
    private static final String API_PRODUCT_ID = "c45b8e66-4d2a-47ad-9b8e-664d2a97ad88";

    private PlanSearchService planSearchService;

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
    private GenericPlanMapper genericPlanMapper;

    @Mock
    private GenericApiMapper genericApiMapper;

    private Plan plan;

    @Mock
    private ObjectMapper objectMapper;

    private Api api;

    @BeforeEach
    public void before() throws TechnicalException {
        planSearchService = new PlanSearchServiceImpl(
            planRepository,
            apiRepository,
            apiProductRepository,
            groupService,
            apiSearchService,
            objectMapper,
            genericPlanMapper,
            genericApiMapper
        );

        api = new Api();
        api.setId(API_ID);
        api.setEnvironmentId(GraviteeContext.getDefaultEnvironment());
        api.setDefinitionVersion(DefinitionVersion.V4);
        when(apiRepository.findById(API_ID)).thenReturn(Optional.of(api));

        plan = new Plan();
        plan.setId(PLAN_ID);
        plan.setReferenceId(API_ID);
        plan.setReferenceType(Plan.PlanReferenceType.API);
        plan.setReferenceId(API_ID);
    }

    @Test
    public void shouldFindById() throws TechnicalException {
        when(planRepository.findById(PLAN_ID)).thenReturn(Optional.of(plan));

        PlanEntity planEntity = new PlanEntity();
        when(genericPlanMapper.toGenericPlanWithFlow(api, plan)).thenReturn(planEntity);

        final GenericPlanEntity resultPlanEntity = planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID);

        assertSame(resultPlanEntity, planEntity);
    }

    @Test
    public void shouldFindByIdIn() throws TechnicalException {
        Plan plan2 = new Plan();
        plan2.setId("plan2");
        plan2.setReferenceId(API_ID);
        plan2.setReferenceType(Plan.PlanReferenceType.API);
        Set<String> ids = Set.of(PLAN_ID, "plan2");
        when(planRepository.findByIdIn(argThat(ids::containsAll))).thenReturn(Set.of(plan, plan2));

        apiRepository.findById(plan.getReferenceId());
        PlanEntity planEntity = new PlanEntity();
        planEntity.setId(plan.getId());
        when(genericPlanMapper.toGenericPlanWithFlow(api, plan)).thenReturn(planEntity);

        PlanEntity planEntity2 = new PlanEntity();
        planEntity2.setId(plan2.getId());
        when(genericPlanMapper.toGenericPlanWithFlow(api, plan2)).thenReturn(planEntity2);

        final Set<GenericPlanEntity> entities = planSearchService.findByIdIn(GraviteeContext.getExecutionContext(), ids);

        assertEquals(2, entities.size());
        assertTrue(entities.contains(planEntity));
        assertTrue(entities.contains(planEntity2));
    }

    @Test
    public void shouldNotFindByIdBecauseNotExists() throws TechnicalException {
        assertThrows(PlanNotFoundException.class, () -> {
            when(planRepository.findById(PLAN_ID)).thenReturn(Optional.empty());

            planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID);
        });
    }

    @Test
    public void shouldNotFindByIdWhenTheApiOfThePlanDoesNotExist() throws TechnicalException {
        plan.setEnvironmentId(GraviteeContext.getDefaultEnvironment());
        when(planRepository.findById(PLAN_ID)).thenReturn(Optional.of(plan));
        when(apiRepository.findById(API_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID))
            .isInstanceOf(PlanNotFoundException.class)
            .hasMessageContaining(PLAN_ID);
    }

    @Test
    public void shouldNotFindByIdBecausePlanBelongsToAnotherEnvironment() throws TechnicalException {
        plan.setEnvironmentId("another-environment");
        when(planRepository.findById(PLAN_ID)).thenReturn(Optional.of(plan));

        assertThrows(PlanNotFoundException.class, () -> planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID));
        verifyNoInteractions(genericPlanMapper);
    }

    @Test
    public void shouldFindByIdWhenPlanBelongsToCurrentEnvironment() throws TechnicalException {
        plan.setEnvironmentId(GraviteeContext.getExecutionContext().getEnvironmentId());
        when(planRepository.findById(PLAN_ID)).thenReturn(Optional.of(plan));
        PlanEntity planEntity = new PlanEntity();
        when(genericPlanMapper.toGenericPlanWithFlow(api, plan)).thenReturn(planEntity);

        assertSame(planEntity, planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID));
    }

    @Test
    public void shouldNotFindByIdWhenPlanWithoutEnvironmentBelongsToAnApiOfAnotherEnvironment() throws TechnicalException {
        api.setEnvironmentId("another-environment");
        plan.setEnvironmentId(null);
        when(planRepository.findById(PLAN_ID)).thenReturn(Optional.of(plan));

        assertThrows(PlanNotFoundException.class, () -> planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID));
        verifyNoInteractions(genericPlanMapper);
    }

    @Test
    public void shouldFindByIdWhenPlanWithoutEnvironmentBelongsToAnApiOfTheCurrentEnvironment() throws TechnicalException {
        plan.setEnvironmentId(null);
        when(planRepository.findById(PLAN_ID)).thenReturn(Optional.of(plan));
        PlanEntity planEntity = new PlanEntity();
        when(genericPlanMapper.toGenericPlanWithFlow(api, plan)).thenReturn(planEntity);

        assertSame(planEntity, planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID));
        assertEquals(GraviteeContext.getDefaultEnvironment(), plan.getEnvironmentId());
    }

    @Test
    public void shouldNotFindByIdWhenPlanWithoutEnvironmentBelongsToAnApiProductOfAnotherEnvironment() throws TechnicalException {
        plan.setReferenceType(Plan.PlanReferenceType.API_PRODUCT);
        plan.setReferenceId(API_PRODUCT_ID);
        plan.setEnvironmentId(null);
        ApiProduct apiProduct = new ApiProduct();
        apiProduct.setId(API_PRODUCT_ID);
        apiProduct.setEnvironmentId("another-environment");
        when(apiProductRepository.findById(API_PRODUCT_ID)).thenReturn(Optional.of(apiProduct));
        when(planRepository.findById(PLAN_ID)).thenReturn(Optional.of(plan));

        assertThrows(PlanNotFoundException.class, () -> planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID));
        verifyNoInteractions(genericPlanMapper);
    }

    @Test
    public void shouldFindByIdWhenPlanWithoutEnvironmentBelongsToAnApiProductOfTheCurrentEnvironment() throws TechnicalException {
        plan.setReferenceType(Plan.PlanReferenceType.API_PRODUCT);
        plan.setReferenceId(API_PRODUCT_ID);
        plan.setEnvironmentId(null);
        ApiProduct apiProduct = new ApiProduct();
        apiProduct.setId(API_PRODUCT_ID);
        apiProduct.setEnvironmentId(GraviteeContext.getDefaultEnvironment());
        when(apiProductRepository.findById(API_PRODUCT_ID)).thenReturn(Optional.of(apiProduct));
        when(planRepository.findById(PLAN_ID)).thenReturn(Optional.of(plan));
        PlanEntity planEntity = new PlanEntity();
        when(genericPlanMapper.toGenericApiProductPlan(plan)).thenReturn(planEntity);

        assertSame(planEntity, planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID));
    }

    @Test
    public void shouldNotFindByIdBecauseTechnicalException() throws TechnicalException {
        assertThrows(TechnicalManagementException.class, () -> {
            when(planRepository.findById(PLAN_ID)).thenThrow(TechnicalException.class);

            planSearchService.findById(GraviteeContext.getExecutionContext(), PLAN_ID);
        });
    }

    @Test
    public void shouldFindByApi() throws TechnicalException {
        Plan plan1 = createPlan("plan1");
        Plan plan2 = createPlan("plan2");

        PlanEntity planEntity1 = new PlanEntity();
        planEntity1.setId(plan1.getId());
        PlanEntity planEntity2 = new PlanEntity();
        planEntity2.setId(plan2.getId());
        when(genericPlanMapper.toGenericPlansWithFlow(eq(api), eq(Set.of(plan1, plan2)))).thenReturn(Set.of(planEntity1, planEntity2));
        when(planRepository.findByReferenceIdAndReferenceType(API_ID, Plan.PlanReferenceType.API)).thenReturn(Set.of(plan1, plan2));
        Set<GenericPlanEntity> plans = planSearchService.findByApi(GraviteeContext.getExecutionContext(), API_ID, true);

        assertNotNull(plans);
        assertEquals(2, plans.size());
    }

    private Plan createPlan(String id) {
        Plan plan = new Plan();
        plan.setId(id);
        plan.setApi(API_ID);
        plan.setType(Plan.PlanType.API);
        plan.setReferenceType(Plan.PlanReferenceType.API);
        plan.setReferenceId(API_ID);
        plan.setValidation(Plan.PlanValidationType.AUTO);
        return plan;
    }

    @Test
    public void shouldNotFindByApiBecauseTechnicalException() throws TechnicalException {
        assertThrows(TechnicalManagementException.class, () -> {
            when(planRepository.findByReferenceIdAndReferenceType(API_ID, Plan.PlanReferenceType.API)).thenThrow(TechnicalException.class);

            planSearchService.findByApi(GraviteeContext.getExecutionContext(), API_ID, true);
        });
    }

    @Test
    public void shouldFindByIdAsMap() throws TechnicalException {
        Plan plan = new Plan();
        plan.setSecurity(Plan.PlanSecurityType.API_KEY);
        plan.setId("my-id");
        plan.setStatus(Plan.Status.STAGING);
        plan.setCrossId("cross-id");
        plan.setOrder(12);
        plan.setName("my-plan-name");
        plan.setDescription("my-plan-description");

        when(objectMapper.convertValue(plan, Map.class)).thenAnswer(i -> new ObjectMapper().convertValue(i.getArgument(0), Map.class));
        when(planRepository.findById("my-id")).thenReturn(Optional.of(plan));

        Map resultMap = planSearchService.findByIdAsMap("my-id");

        assertEquals("my-id", resultMap.get("id"));
        assertEquals("cross-id", resultMap.get("crossId"));
        assertEquals("my-plan-name", resultMap.get("name"));
        assertEquals("my-plan-description", resultMap.get("description"));
        assertEquals("API_KEY", resultMap.get("security"));
    }

    @Test
    public void shouldHaveMismatchPlanForApi_whenPlanBelongsToApiProduct() throws TechnicalException {
        Plan plan = new Plan();
        plan.setId("plan-id");
        plan.setReferenceId("api-product-id");
        plan.setReferenceType(Plan.PlanReferenceType.API_PRODUCT);
        when(planRepository.findByIdIn(List.of("plan-id"))).thenReturn(Set.of(plan));
        assertTrue(planSearchService.anyPlanMismatchWithApi(List.of("plan-id"), "api-id"));
    }

    @Test
    public void shouldHaveMismatchPlanForApi_whenPlanWithoutReferenceTypeReferencesAnotherApi() throws TechnicalException {
        Plan plan = new Plan();
        plan.setId("plan-id");
        plan.setReferenceId("api2-id");
        when(planRepository.findByIdIn(List.of("plan-id"))).thenReturn(Set.of(plan));
        assertTrue(planSearchService.anyPlanMismatchWithApi(List.of("plan-id"), "api-id"));
    }

    @Test
    public void shouldNotHaveMismatchPlanForApi_whenPlanWithoutReferenceTypeReferencesApi() throws TechnicalException {
        Plan plan = new Plan();
        plan.setId("plan-id");
        plan.setReferenceId("api-id");
        when(planRepository.findByIdIn(List.of("plan-id"))).thenReturn(Set.of(plan));
        assertFalse(planSearchService.anyPlanMismatchWithApi(List.of("plan-id"), "api-id"));
    }

    @Test
    public void shouldHaveMismatchPlanForApi_whenLegacyPlanBelongsToAnotherApi() throws TechnicalException {
        Plan plan = new Plan();
        plan.setId("plan-id");
        plan.setApi("api2-id");
        when(planRepository.findByIdIn(List.of("plan-id"))).thenReturn(Set.of(plan));
        assertTrue(planSearchService.anyPlanMismatchWithApi(List.of("plan-id"), "api-id"));
    }

    @Test
    public void shouldNotHaveMismatchPlanForApi_whenLegacyPlanBelongsToApi() throws TechnicalException {
        Plan plan = new Plan();
        plan.setId("plan-id");
        plan.setApi("api-id");
        when(planRepository.findByIdIn(List.of("plan-id"))).thenReturn(Set.of(plan));
        assertFalse(planSearchService.anyPlanMismatchWithApi(List.of("plan-id"), "api-id"));
    }

    @Test
    public void shouldNotHaveMismatchPlanForApi() throws TechnicalException {
        Plan plan = new Plan();
        plan.setId("plan-id");
        plan.setReferenceId("api-id");
        when(planRepository.findByIdIn(List.of("plan-id"))).thenReturn(Set.of(plan));
        assertFalse(planSearchService.anyPlanMismatchWithApi(List.of("plan-id"), "api-id"));
    }

    @Test
    public void shouldHaveMismatchPlanForApi() throws TechnicalException {
        Plan plan = new Plan();
        plan.setId("plan-id");
        plan.setApi("api-id");
        plan.setReferenceId("api-id");
        plan.setReferenceType(Plan.PlanReferenceType.API);
        Plan plan2 = new Plan();
        plan2.setId("plan2-id");
        plan2.setApi("api2-id");
        plan2.setReferenceId("api2-id");
        plan2.setReferenceType(Plan.PlanReferenceType.API);
        when(planRepository.findByIdIn(List.of("plan-id", "plan2-id"))).thenReturn(Set.of(plan, plan2));
        assertTrue(planSearchService.anyPlanMismatchWithApi(List.of("plan-id", "plan2-id"), "api-id"));
    }

    @Test
    public void shouldFindByPlanIdForApiProduct() throws TechnicalException {
        when(planRepository.findByIdAndReferenceIdAndReferenceType(PLAN_ID, API_PRODUCT_ID, Plan.PlanReferenceType.API_PRODUCT)).thenReturn(
            Optional.of(plan)
        );

        PlanEntity planEntity = new PlanEntity();
        planEntity.setId(PLAN_ID);
        when(genericPlanMapper.toGenericApiProductPlan(plan)).thenReturn(planEntity);

        final GenericPlanEntity result = planSearchService.findByPlanIdIdForApiProduct(
            GraviteeContext.getExecutionContext(),
            PLAN_ID,
            API_PRODUCT_ID
        );

        assertSame(result, planEntity);
    }

    @Test
    public void shouldNotFindByPlanIdForApiProductBecauseNotExists() throws TechnicalException {
        assertThrows(PlanNotFoundException.class, () -> {
            when(
                planRepository.findByIdAndReferenceIdAndReferenceType(PLAN_ID, API_PRODUCT_ID, Plan.PlanReferenceType.API_PRODUCT)
            ).thenReturn(Optional.empty());
            planSearchService.findByPlanIdIdForApiProduct(GraviteeContext.getExecutionContext(), PLAN_ID, API_PRODUCT_ID);
        });
    }

    @Test
    public void shouldNotFindByPlanIdForApiProductBecauseTechnicalException() throws TechnicalException {
        assertThrows(TechnicalManagementException.class, () -> {
            when(
                planRepository.findByIdAndReferenceIdAndReferenceType(PLAN_ID, API_PRODUCT_ID, Plan.PlanReferenceType.API_PRODUCT)
            ).thenThrow(TechnicalException.class);
            planSearchService.findByPlanIdIdForApiProduct(GraviteeContext.getExecutionContext(), PLAN_ID, API_PRODUCT_ID);
        });
    }

    @Test
    public void shouldFindByApiProduct() throws TechnicalException {
        when(apiProductRepository.findById(API_PRODUCT_ID)).thenReturn(Optional.of(new ApiProduct()));

        Plan plan1 = createPlan("plan1");
        Plan plan2 = createPlan("plan2");
        when(planRepository.findByReferenceIdAndReferenceType(API_PRODUCT_ID, Plan.PlanReferenceType.API_PRODUCT)).thenReturn(
            Set.of(plan1, plan2)
        );

        PlanEntity planEntity1 = new PlanEntity();
        planEntity1.setId(plan1.getId());
        PlanEntity planEntity2 = new PlanEntity();
        planEntity2.setId(plan2.getId());
        when(genericPlanMapper.toGenericApiProductPlan(plan1)).thenReturn(planEntity1);
        when(genericPlanMapper.toGenericApiProductPlan(plan2)).thenReturn(planEntity2);

        Set<GenericPlanEntity> plans = planSearchService.findByApiProduct(GraviteeContext.getExecutionContext(), API_PRODUCT_ID);

        assertNotNull(plans);
        assertEquals(2, plans.size());
        assertTrue(plans.contains(planEntity1));
        assertTrue(plans.contains(planEntity2));
    }

    @Test
    public void shouldReturnEmptySetIfApiProductNotFound() throws TechnicalException {
        when(apiProductRepository.findById(API_PRODUCT_ID)).thenReturn(Optional.empty());

        Set<GenericPlanEntity> plans = planSearchService.findByApiProduct(GraviteeContext.getExecutionContext(), API_PRODUCT_ID);

        assertNotNull(plans);
        assertTrue(plans.isEmpty());
        verify(planRepository, never()).findByReferenceIdAndReferenceType(anyString(), any());
    }

    @Test
    public void shouldNotFindByApiProductBecauseTechnicalException() throws TechnicalException {
        assertThrows(TechnicalManagementException.class, () -> {
            when(apiProductRepository.findById(API_PRODUCT_ID)).thenReturn(Optional.of(new ApiProduct()));
            when(planRepository.findByReferenceIdAndReferenceType(API_PRODUCT_ID, Plan.PlanReferenceType.API_PRODUCT)).thenThrow(
                TechnicalException.class
            );

            planSearchService.findByApiProduct(GraviteeContext.getExecutionContext(), API_PRODUCT_ID);
        });
    }

    @Test
    public void searchForApiProductPlans_should_filter_by_security_status_mode_and_name() throws TechnicalException {
        when(apiProductRepository.findById(API_PRODUCT_ID)).thenReturn(Optional.of(new ApiProduct()));

        Plan plan1 = createPlan("plan1");
        Plan plan2 = createPlan("plan2");
        Plan plan3 = createPlan("plan3");
        when(planRepository.findByReferenceIdAndReferenceType(API_PRODUCT_ID, Plan.PlanReferenceType.API_PRODUCT)).thenReturn(
            Set.of(plan1, plan2, plan3)
        );

        var p1 = PlanEntity.builder()
            .id("plan1")
            .name("Gold")
            .mode(io.gravitee.definition.model.v4.plan.PlanMode.STANDARD)
            .status(io.gravitee.definition.model.v4.plan.PlanStatus.PUBLISHED)
            .security(io.gravitee.definition.model.v4.plan.PlanSecurity.builder().type("api-key").configuration("{}").build())
            .build();
        var p2 = PlanEntity.builder()
            .id("plan2")
            .name("Silver")
            .mode(io.gravitee.definition.model.v4.plan.PlanMode.STANDARD)
            .status(io.gravitee.definition.model.v4.plan.PlanStatus.STAGING)
            .security(io.gravitee.definition.model.v4.plan.PlanSecurity.builder().type("key-less").configuration("{}").build())
            .build();
        var p3 = PlanEntity.builder()
            .id("plan3")
            .name("Gold")
            .mode(io.gravitee.definition.model.v4.plan.PlanMode.STANDARD)
            .status(io.gravitee.definition.model.v4.plan.PlanStatus.PUBLISHED)
            .security(null)
            .build();

        when(genericPlanMapper.toGenericApiProductPlan(plan1)).thenReturn(p1);
        when(genericPlanMapper.toGenericApiProductPlan(plan2)).thenReturn(p2);
        when(genericPlanMapper.toGenericApiProductPlan(plan3)).thenReturn(p3);

        List<GenericPlanEntity> plans = planSearchService.searchForApiProductPlans(
            GraviteeContext.getExecutionContext(),
            PlanQuery.builder()
                .referenceId(API_PRODUCT_ID)
                .name("Gold")
                .mode(io.gravitee.definition.model.v4.plan.PlanMode.STANDARD)
                .securityType(List.of(PlanSecurityType.API_KEY))
                .status(List.of(io.gravitee.definition.model.v4.plan.PlanStatus.PUBLISHED))
                .build(),
            "user",
            true
        );

        assertNotNull(plans);
        assertEquals(1, plans.size());
        assertSame(p1, plans.get(0));
    }

    @Nested
    @DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
    class EdgeApi {

        private static final String EDGE_API_ID = "my-edge-api";
        private static final String CARRIER_PLAN_ID = "my-edge-api-keyless";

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

            api.setType(ApiType.PROXY);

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
            ApiEntity edgeApiEntity = ApiEntity.builder()
                .id(EDGE_API_ID)
                .definitionVersion(DefinitionVersion.V4)
                .type(ApiType.EDGE)
                .build();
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
            Plan proxyPlan = createPlan("proxy-plan");
            proxyPlan.setSecurity(Plan.PlanSecurityType.KEY_LESS);
            proxyPlan.setStatus(Plan.Status.PUBLISHED);
            Set<String> ids = Set.of(CARRIER_PLAN_ID, proxyPlan.getId());
            when(planRepository.findByIdIn(ids)).thenReturn(Set.of(carrierPlan, proxyPlan));

            // When
            Set<GenericPlanEntity> plans = planSearchService.findByIdIn(GraviteeContext.getExecutionContext(), ids);

            // Then
            assertThat(plans).extracting(GenericPlanEntity::getId).containsExactly(proxyPlan.getId());
        }
    }
}
