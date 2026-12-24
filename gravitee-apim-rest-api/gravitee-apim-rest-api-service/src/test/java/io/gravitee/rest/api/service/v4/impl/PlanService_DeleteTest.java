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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.notNull;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.apim.core.flow.crud_service.FlowCrudService;
import io.gravitee.apim.core.subscription.domain_service.FederatedSubscriptionsClosureDomainService;
import io.gravitee.apim.core.subscription.model.DeletionWarning;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.definition.model.v4.ApiType;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.KafkaPortRangeRepository;
import io.gravitee.repository.management.api.PlanRepository;
import io.gravitee.repository.management.model.Plan;
import io.gravitee.rest.api.model.SubscriptionEntity;
import io.gravitee.rest.api.model.SubscriptionStatus;
import io.gravitee.rest.api.service.AuditService;
import io.gravitee.rest.api.service.SubscriptionService;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.PlanWithSubscriptionsException;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import io.gravitee.rest.api.service.v4.FlowService;
import io.gravitee.rest.api.service.v4.PlanService;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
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
public class PlanService_DeleteTest {

    private static final String API_ID = "my-api";
    private static final String PLAN_ID = "my-plan";

    @InjectMocks
    private PlanService planService = new PlanServiceImpl();

    @Mock
    private PlanRepository planRepository;

    @Mock
    private SubscriptionService subscriptionService;

    @Mock
    private Plan plan;

    @Mock
    private SubscriptionEntity subscription;

    @Mock
    private AuditService auditService;

    @Mock
    private FlowService flowService;

    @Mock
    private FlowCrudService flowCrudService;

    @Mock
    private KafkaPortRangeRepository kafkaPortRangeRepository;

    @Mock
    private FederatedSubscriptionsClosureDomainService federatedSubscriptionsClosureDomainService;

    private static final String MARKED_DEFINITION = "{\"id\":\"my-plan\",\"providerId\":\"p1\",\"notFoundSince\":1700000000000}";
    private static final String UNMARKED_DEFINITION = "{\"id\":\"my-plan\",\"providerId\":\"p1\"}";

    @Test
    public void should_delete_a_federated_plan_not_found_in_provider_with_its_closed_and_rejected_subscriptions()
        throws TechnicalException {
        givenFederatedPlan(MARKED_DEFINITION);
        givenSubscriptions(aSubscription("closed", SubscriptionStatus.CLOSED), aSubscription("rejected", SubscriptionStatus.REJECTED));
        var leftovers = List.of(io.gravitee.apim.core.subscription.model.SubscriptionEntity.builder().id("closed").build());
        when(federatedSubscriptionsClosureDomainService.leftovers(List.of("closed", "rejected"))).thenReturn(leftovers);

        assertThat(planService.delete(GraviteeContext.getExecutionContext(), PLAN_ID, true)).isEqualTo(DeletionWarning.toRemove(leftovers));

        var inOrder = inOrder(federatedSubscriptionsClosureDomainService, subscriptionService, planRepository);
        inOrder.verify(federatedSubscriptionsClosureDomainService).checkLeftoversAcknowledged(List.of("closed", "rejected"), true);
        inOrder.verify(federatedSubscriptionsClosureDomainService).endWatchedLeftovers(eq(leftovers), notNull());
        inOrder.verify(subscriptionService).delete(GraviteeContext.getExecutionContext(), "closed");
        inOrder.verify(subscriptionService).delete(GraviteeContext.getExecutionContext(), "rejected");
        inOrder.verify(planRepository).delete(PLAN_ID);
        verify(federatedSubscriptionsClosureDomainService, never()).releaseClosedByProvider(any(), any());
    }

    @ParameterizedTest
    @EnumSource(value = SubscriptionStatus.class, mode = EnumSource.Mode.EXCLUDE, names = { "CLOSED", "REJECTED" })
    public void should_refuse_to_delete_a_federated_plan_not_found_in_provider_while_a_subscription_has_not_ended(SubscriptionStatus status)
        throws TechnicalException {
        givenFederatedPlan(MARKED_DEFINITION);
        givenSubscriptions(aSubscription("closed", SubscriptionStatus.CLOSED), aSubscription("open", status));

        assertThrows(PlanWithSubscriptionsException.class, () -> planService.delete(GraviteeContext.getExecutionContext(), PLAN_ID, true));

        verify(subscriptionService, never()).delete(any(), anyString());
        verify(planRepository, never()).delete(anyString());
        verify(federatedSubscriptionsClosureDomainService, never()).checkLeftoversAcknowledged(any(), anyBoolean());
        verify(federatedSubscriptionsClosureDomainService, never()).endWatchedLeftovers(any(), any());
    }

    @Test
    public void should_delete_nothing_when_leftover_access_is_not_acknowledged() throws TechnicalException {
        givenFederatedPlan(MARKED_DEFINITION);
        givenSubscriptions(aSubscription("closed-in-gravitee-only", SubscriptionStatus.CLOSED));
        doThrow(new IllegalStateException("leftovers"))
            .when(federatedSubscriptionsClosureDomainService)
            .checkLeftoversAcknowledged(List.of("closed-in-gravitee-only"), false);

        assertThrows(IllegalStateException.class, () -> planService.delete(GraviteeContext.getExecutionContext(), PLAN_ID));

        verify(subscriptionService, never()).delete(any(), anyString());
        verify(planRepository, never()).delete(anyString());
    }

    @Test
    public void should_still_refuse_to_delete_a_published_federated_plan_the_provider_sends_while_it_has_subscriptions()
        throws TechnicalException {
        givenFederatedPlan(UNMARKED_DEFINITION);
        givenSubscriptions(aSubscription("closed", SubscriptionStatus.CLOSED));

        assertThrows(PlanWithSubscriptionsException.class, () -> planService.delete(GraviteeContext.getExecutionContext(), PLAN_ID, true));

        verify(subscriptionService, never()).delete(any(), anyString());
        verify(federatedSubscriptionsClosureDomainService, never()).checkLeftoversAcknowledged(any(), anyBoolean());
    }

    private void givenFederatedPlan(String definition) throws TechnicalException {
        when(planRepository.findById(PLAN_ID)).thenReturn(Optional.of(plan));
        when(plan.getDefinitionVersion()).thenReturn(DefinitionVersion.FEDERATED);
        when(plan.getDefinition()).thenReturn(definition);
        when(plan.getStatus()).thenReturn(Plan.Status.PUBLISHED);
        when(plan.getSecurity()).thenReturn(Plan.PlanSecurityType.OAUTH2);
        when(plan.getReferenceId()).thenReturn(API_ID);
        when(planRepository.findByApi(any())).thenReturn(Collections.emptySet());
    }

    private void givenSubscriptions(SubscriptionEntity... subscriptions) {
        when(subscriptionService.findByPlan(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(
            new LinkedHashSet<>(List.of(subscriptions))
        );
    }

    private static SubscriptionEntity aSubscription(String id, SubscriptionStatus status) {
        var subscription = new SubscriptionEntity();
        subscription.setId(id);
        subscription.setStatus(status);
        return subscription;
    }

    @Test
    public void shouldNotDeleteBecauseSubscriptionsExist() throws TechnicalException {
        assertThrows(PlanWithSubscriptionsException.class, () -> {
            when(plan.getStatus()).thenReturn(Plan.Status.PUBLISHED);
            when(planRepository.findById(PLAN_ID)).thenReturn(Optional.of(plan));
            when(subscriptionService.findByPlan(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(
                Collections.singleton(subscription)
            );

            planService.delete(GraviteeContext.getExecutionContext(), PLAN_ID);
        });
    }

    @Test
    public void shouldDeleteBecauseStagingState() throws TechnicalException {
        when(plan.getStatus()).thenReturn(Plan.Status.STAGING);
        when(planRepository.findById(PLAN_ID)).thenReturn(Optional.of(plan));
        when(subscriptionService.findByPlan(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(Collections.emptySet());
        when(plan.getReferenceId()).thenReturn(API_ID);
        when(planRepository.findByApi(any())).thenReturn(Collections.emptySet());

        planService.delete(GraviteeContext.getExecutionContext(), PLAN_ID);

        verify(planRepository, times(1)).delete(PLAN_ID);
        verify(flowCrudService, times(1)).savePlanFlows(PLAN_ID, null);
    }

    @Test
    public void shouldNotDeleteBecauseTechnicalException() throws TechnicalException {
        assertThrows(TechnicalManagementException.class, () -> {
            when(planRepository.findById(PLAN_ID)).thenThrow(TechnicalException.class);

            planService.delete(GraviteeContext.getExecutionContext(), PLAN_ID);
        });
    }

    @Test
    public void shouldDeleteBecauseClosedState() throws TechnicalException {
        when(plan.getStatus()).thenReturn(Plan.Status.CLOSED);
        when(planRepository.findById(PLAN_ID)).thenReturn(Optional.of(plan));
        when(subscriptionService.findByPlan(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(Collections.emptySet());
        when(plan.getReferenceId()).thenReturn(API_ID);
        when(planRepository.findByApi(any())).thenReturn(Collections.emptySet());

        planService.delete(GraviteeContext.getExecutionContext(), PLAN_ID);

        verify(planRepository, times(1)).delete(PLAN_ID);
        verify(flowCrudService, times(1)).savePlanFlows(PLAN_ID, null);
    }

    @Test
    public void shouldDeleteBecausePublishedWithNoSubscription() throws TechnicalException {
        when(plan.getStatus()).thenReturn(Plan.Status.PUBLISHED);
        when(planRepository.findById(PLAN_ID)).thenReturn(Optional.of(plan));
        when(subscriptionService.findByPlan(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(Collections.emptySet());
        when(plan.getReferenceId()).thenReturn(API_ID);
        when(planRepository.findByApi(any())).thenReturn(Collections.emptySet());

        planService.delete(GraviteeContext.getExecutionContext(), PLAN_ID);

        verify(planRepository, times(1)).delete(PLAN_ID);
        verify(flowCrudService, times(1)).savePlanFlows(PLAN_ID, null);
    }

    @Test
    public void should_release_the_accesses_the_provider_closed_of_the_deleted_plan_subscriptions() throws TechnicalException {
        when(plan.getStatus()).thenReturn(Plan.Status.CLOSED);
        when(planRepository.findById(PLAN_ID)).thenReturn(Optional.of(plan));
        when(subscription.getId()).thenReturn("subscription-1");
        when(subscriptionService.findByPlan(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(
            Collections.singleton(subscription)
        );
        when(plan.getReferenceId()).thenReturn(API_ID);
        when(planRepository.findByApi(any())).thenReturn(Collections.emptySet());
        var released = new DeletionWarning(List.of("vpn-a"), true);
        when(federatedSubscriptionsClosureDomainService.releaseClosedByProvider(eq(List.of("subscription-1")), notNull())).thenReturn(
            released
        );

        var warning = planService.delete(GraviteeContext.getExecutionContext(), PLAN_ID, false);

        assertThat(warning).isEqualTo(released);
        verify(planRepository).delete(PLAN_ID);
    }

    @Test
    public void should_release_nothing_for_a_plan_that_cannot_be_deleted() throws TechnicalException {
        when(plan.getStatus()).thenReturn(Plan.Status.PUBLISHED);
        when(planRepository.findById(PLAN_ID)).thenReturn(Optional.of(plan));
        when(subscriptionService.findByPlan(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(
            Collections.singleton(subscription)
        );

        assertThrows(PlanWithSubscriptionsException.class, () -> planService.delete(GraviteeContext.getExecutionContext(), PLAN_ID));

        verify(federatedSubscriptionsClosureDomainService, never()).releaseClosedByProvider(any(), any());
    }

    @Test
    public void shouldDelete() throws TechnicalException {
        when(planRepository.findById(PLAN_ID)).thenReturn(Optional.of(plan));
        when(subscriptionService.findByPlan(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(Collections.emptySet());
        when(plan.getReferenceId()).thenReturn(API_ID);
        when(planRepository.findByApi(any())).thenReturn(Collections.emptySet());

        planService.delete(GraviteeContext.getExecutionContext(), PLAN_ID);

        verify(planRepository, times(1)).delete(PLAN_ID);
        verify(flowCrudService, times(1)).savePlanFlows(PLAN_ID, null);
    }

    @Test
    public void shouldDeleteNativePlanAndFlows() throws TechnicalException {
        when(plan.getApiType()).thenReturn(ApiType.NATIVE);
        when(planRepository.findById(PLAN_ID)).thenReturn(Optional.of(plan));
        when(subscriptionService.findByPlan(GraviteeContext.getExecutionContext(), PLAN_ID)).thenReturn(Collections.emptySet());
        when(plan.getReferenceId()).thenReturn(API_ID);
        when(plan.getId()).thenReturn(PLAN_ID);
        when(plan.getBootstrapPort()).thenReturn(9002);
        when(planRepository.findByApi(any())).thenReturn(Collections.emptySet());

        planService.delete(GraviteeContext.getExecutionContext(), PLAN_ID);

        verify(planRepository, times(1)).delete(PLAN_ID);
        verify(kafkaPortRangeRepository, times(1)).delete(PLAN_ID);
        verify(flowCrudService, times(1)).saveNativePlanFlows(PLAN_ID, null);
    }
}
