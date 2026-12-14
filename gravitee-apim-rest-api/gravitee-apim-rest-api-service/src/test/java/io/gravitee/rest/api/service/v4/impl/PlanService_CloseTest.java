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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.AdditionalAnswers.returnsFirstArg;
import static org.mockito.ArgumentMatchers.notNull;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.subscription.domain_service.FederatedSubscriptionsClosureDomainService;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.definition.model.v4.ApiType;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ApiRepository;
import io.gravitee.repository.management.api.PlanRepository;
import io.gravitee.repository.management.model.Api;
import io.gravitee.repository.management.model.Plan;
import io.gravitee.rest.api.model.SubscriptionEntity;
import io.gravitee.rest.api.model.v4.plan.GenericPlanEntity;
import io.gravitee.rest.api.model.v4.plan.PlanEntity;
import io.gravitee.rest.api.service.AuditService;
import io.gravitee.rest.api.service.SubscriptionService;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.PlanAlreadyClosedException;
import io.gravitee.rest.api.service.exceptions.PlanNotFoundException;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import io.gravitee.rest.api.service.v4.FlowService;
import io.gravitee.rest.api.service.v4.PlanService;
import io.gravitee.rest.api.service.v4.mapper.GenericPlanMapper;
import io.gravitee.rest.api.service.v4.mapper.PlanMapper;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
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
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
public class PlanService_CloseTest {

    private static final String PLAN_ID = "my-plan";
    private static final String SUBSCRIPTION_ID = "my-subscription";
    private static final String API_ID = "my-api";

    @InjectMocks
    private PlanService planService = new PlanServiceImpl();

    @Mock
    private PlanRepository planRepository;

    @Mock
    private SubscriptionService subscriptionService;

    @Mock
    private FederatedSubscriptionsClosureDomainService federatedSubscriptionsClosureDomainService;

    @Mock
    private SubscriptionEntity subscription;

    @Mock
    private AuditService auditService;

    @Mock
    private PlanMapper planMapper;

    @Mock
    private FlowService flowService;

    @Mock
    private ApiRepository apiRepository;

    @Mock
    private GenericPlanMapper genericPlanMapper;

    @Test
    public void shouldNotCloseBecauseNotFound() throws TechnicalException {
        assertThrows(PlanNotFoundException.class, () -> {
            when(planRepository.findById(PLAN_ID)).thenReturn(Optional.empty());

            planService.close(GraviteeContext.getExecutionContext(), PLAN_ID);
        });
    }

    @Test
    public void shouldNotCloseBecauseAlreadyClosed() throws TechnicalException {
        assertThrows(PlanAlreadyClosedException.class, () -> {
            var plan = Plan.builder().status(Plan.Status.CLOSED).build();
            when(planRepository.findById(PLAN_ID)).thenReturn(Optional.of(plan));

            planService.close(GraviteeContext.getExecutionContext(), PLAN_ID);
        });
    }

    @Test
    public void shouldNotCloseBecauseTechnicalException() throws TechnicalException {
        assertThrows(TechnicalManagementException.class, () -> {
            when(planRepository.findById(PLAN_ID)).thenThrow(TechnicalException.class);

            planService.close(GraviteeContext.getExecutionContext(), PLAN_ID);
        });
    }

    @Test
    public void should_keep_the_plan_open_when_a_federated_close_is_refused() throws TechnicalException {
        var plan = Plan.builder()
            .status(Plan.Status.PUBLISHED)
            .type(Plan.PlanType.API)
            .validation(Plan.PlanValidationType.AUTO)
            .referenceId(API_ID)
            .referenceType(Plan.PlanReferenceType.API)
            .build();
        when(planRepository.findById(PLAN_ID)).thenReturn(Optional.of(plan));
        when(subscription.getId()).thenReturn(SUBSCRIPTION_ID);
        when(subscriptionService.findByPlan(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(
            Collections.singleton(subscription)
        );
        when(apiRepository.findById(API_ID)).thenReturn(Optional.of(new Api()));
        doThrow(new ValidationDomainException("The provider could not remove the access"))
            .when(federatedSubscriptionsClosureDomainService)
            .closeAll(eq(List.of(SUBSCRIPTION_ID)), notNull());

        assertThatThrownBy(() -> planService.close(GraviteeContext.getExecutionContext(), PLAN_ID)).isInstanceOf(
            ValidationDomainException.class
        );

        verify(planRepository, never()).update(any());
    }

    @Test
    public void shouldClosePlanV4AndAcceptedSubscription() throws TechnicalException {
        var plan = Plan.builder()
            .status(Plan.Status.PUBLISHED)
            .type(Plan.PlanType.API)
            .validation(Plan.PlanValidationType.AUTO)
            .referenceId(API_ID)
            .referenceType(Plan.PlanReferenceType.API)
            .build();
        when(planRepository.findById(PLAN_ID)).thenReturn(Optional.of(plan));
        when(planRepository.update(plan)).thenAnswer(returnsFirstArg());
        when(subscription.getId()).thenReturn(SUBSCRIPTION_ID);
        when(subscriptionService.findByPlan(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(
            Collections.singleton(subscription)
        );
        when(planRepository.findByApi(any())).thenReturn(Collections.emptySet());

        var api = new Api();
        api.setId(API_ID);
        when(apiRepository.findById(API_ID)).thenReturn(Optional.of(api));

        var planEntity = new PlanEntity();
        planEntity.setId(PLAN_ID);
        planEntity.setReferenceId(API_ID);
        when(genericPlanMapper.toGenericPlanWithFlow(eq(api), eq(plan))).thenReturn(planEntity);

        GenericPlanEntity genericPlanEntity = planService.close(GraviteeContext.getExecutionContext(), PLAN_ID);

        assertThat(genericPlanEntity.getId()).isEqualTo(PLAN_ID);
        assertThat(genericPlanEntity.getReferenceId()).isEqualTo(API_ID);

        verify(planRepository, times(1)).update(plan.toBuilder().status(Plan.Status.CLOSED).build());

        verify(federatedSubscriptionsClosureDomainService, times(1)).closeAll(eq(List.of(SUBSCRIPTION_ID)), notNull());
    }

    @Test
    public void shouldClosePlanV2AndPendingSubscription() throws TechnicalException {
        var plan = Plan.builder()
            .status(Plan.Status.PUBLISHED)
            .referenceId(API_ID)
            .referenceType(Plan.PlanReferenceType.API)
            .validation(Plan.PlanValidationType.AUTO)
            .build();
        when(planRepository.findById(PLAN_ID)).thenReturn(Optional.of(plan));
        when(planRepository.update(plan)).thenAnswer(returnsFirstArg());
        when(subscription.getId()).thenReturn(SUBSCRIPTION_ID);
        when(subscriptionService.findByPlan(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(
            Collections.singleton(subscription)
        );

        var api = new Api();
        api.setId(API_ID);
        when(apiRepository.findById(API_ID)).thenReturn(Optional.of(api));

        var planEntity = new io.gravitee.rest.api.model.PlanEntity();
        planEntity.setId(PLAN_ID);
        planEntity.setReferenceId(API_ID);
        when(genericPlanMapper.toGenericPlanWithFlow(eq(api), eq(plan))).thenReturn(planEntity);

        GenericPlanEntity genericPlanEntity = planService.close(GraviteeContext.getExecutionContext(), PLAN_ID);

        assertThat(genericPlanEntity.getId()).isEqualTo(PLAN_ID);
        assertThat(genericPlanEntity.getReferenceId()).isEqualTo(API_ID);

        verify(planRepository, times(1)).update(plan.toBuilder().status(Plan.Status.CLOSED).build());

        verify(federatedSubscriptionsClosureDomainService, times(1)).closeAll(eq(List.of(SUBSCRIPTION_ID)), notNull());
    }

    @Test
    public void shouldClosePlanAndPausedSubscription() throws TechnicalException {
        var plan = Plan.builder()
            .status(Plan.Status.PUBLISHED)
            .referenceId(API_ID)
            .referenceType(Plan.PlanReferenceType.API)
            .validation(Plan.PlanValidationType.AUTO)
            .build();
        when(planRepository.findById(PLAN_ID)).thenReturn(Optional.of(plan));
        when(planRepository.update(plan)).thenAnswer(returnsFirstArg());
        when(subscription.getId()).thenReturn(SUBSCRIPTION_ID);
        when(subscriptionService.findByPlan(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(
            Collections.singleton(subscription)
        );

        var api = new Api();
        api.setId(API_ID);
        when(apiRepository.findById(API_ID)).thenReturn(Optional.of(api));

        planService.close(GraviteeContext.getExecutionContext(), PLAN_ID);

        verify(planRepository, times(1)).update(plan.toBuilder().status(Plan.Status.CLOSED).build());

        verify(federatedSubscriptionsClosureDomainService, times(1)).closeAll(eq(List.of(SUBSCRIPTION_ID)), notNull());
    }

    @Test
    public void shouldClosePlanButNotClosedSubscription() throws TechnicalException {
        var plan = Plan.builder()
            .status(Plan.Status.PUBLISHED)
            .validation(Plan.PlanValidationType.AUTO)
            .referenceId(API_ID)
            .referenceType(Plan.PlanReferenceType.API)
            .build();
        when(planRepository.findById(PLAN_ID)).thenReturn(Optional.of(plan));
        when(planRepository.update(plan)).thenAnswer(returnsFirstArg());
        when(subscriptionService.findByPlan(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(
            Collections.singleton(subscription)
        );

        var api = new Api();
        api.setId(API_ID);
        when(apiRepository.findById(API_ID)).thenReturn(Optional.of(api));

        planService.close(GraviteeContext.getExecutionContext(), PLAN_ID);

        verify(planRepository, times(1)).update(plan.toBuilder().status(Plan.Status.CLOSED).build());
    }

    @Test
    void should_not_find_a_plan_of_an_edge_api_to_close() throws TechnicalException {
        // Given
        var plan = Plan.builder()
            .id(PLAN_ID)
            .status(Plan.Status.PUBLISHED)
            .security(Plan.PlanSecurityType.KEY_LESS)
            .apiType(ApiType.EDGE)
            .referenceId(API_ID)
            .referenceType(Plan.PlanReferenceType.API)
            .build();
        when(planRepository.findById(PLAN_ID)).thenReturn(Optional.of(plan));
        var api = new Api();
        api.setId(API_ID);
        api.setDefinitionVersion(DefinitionVersion.V4);
        api.setType(ApiType.EDGE);
        when(apiRepository.findById(API_ID)).thenReturn(Optional.of(api));

        // When / Then
        assertThatThrownBy(() -> planService.close(GraviteeContext.getExecutionContext(), PLAN_ID)).isInstanceOf(
            PlanNotFoundException.class
        );
        verify(planRepository, never()).update(any());
    }
}
