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
package io.gravitee.apim.core.plan.domain_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import fixtures.core.model.AuditInfoFixtures;
import fixtures.core.model.PlanFixtures;
import fixtures.core.model.SubscriptionFixtures;
import inmemory.AuditCrudServiceInMemory;
import inmemory.InMemoryAlternative;
import inmemory.PlanCrudServiceInMemory;
import inmemory.SubscriptionQueryServiceInMemory;
import inmemory.UserCrudServiceInMemory;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.AuditEntity;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.audit.model.event.PlanAuditEvent;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.subscription.domain_service.CloseSubscriptionDomainService;
import io.gravitee.apim.core.subscription.exception.FederatedCloseRefusedException;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.infra.json.jackson.JacksonJsonDiffProcessor;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.rest.api.service.common.UuidString;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.assertj.core.api.recursive.comparison.RecursiveComparisonConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ClosePlanDomainServiceTest {

    private static final Instant INSTANT_NOW = Instant.parse("2023-10-22T10:15:30Z");
    private static final String ORGANIZATION_ID = "organization-id";
    private static final String ENVIRONMENT_ID = "environment-id";
    private static final String USER_ID = "user-id";

    private static final AuditInfo AUDIT_INFO = AuditInfoFixtures.anAuditInfo(ORGANIZATION_ID, ENVIRONMENT_ID, USER_ID);

    PlanCrudServiceInMemory planCrudService = new PlanCrudServiceInMemory();
    SubscriptionQueryServiceInMemory subscriptionQueryService = new SubscriptionQueryServiceInMemory();
    AuditCrudServiceInMemory auditCrudService = new AuditCrudServiceInMemory();

    @Mock
    CloseSubscriptionDomainService closeSubscriptionDomainService;

    ClosePlanDomainService service;

    @BeforeAll
    static void beforeAll() {
        UuidString.overrideGenerator(() -> "generated-id");
        TimeProvider.overrideClock(Clock.fixed(INSTANT_NOW, ZoneId.systemDefault()));
    }

    @AfterAll
    static void afterAll() {
        UuidString.reset();
        TimeProvider.overrideClock(Clock.systemDefaultZone());
    }

    @BeforeEach
    void setUp() {
        service = new ClosePlanDomainService(
            planCrudService,
            subscriptionQueryService,
            closeSubscriptionDomainService,
            new AuditDomainService(auditCrudService, new UserCrudServiceInMemory(), new JacksonJsonDiffProcessor())
        );
    }

    @AfterEach
    void tearDown() {
        Stream.of(auditCrudService, planCrudService, subscriptionQueryService).forEach(InMemoryAlternative::reset);
    }

    @Test
    void should_close_a_plan() {
        // Given
        var plan = givenExistingPlan(PlanFixtures.HttpV4.anApiKey());

        // When
        service.close(plan.getId(), AUDIT_INFO);

        // Then
        assertThat(planCrudService.storage().get(0))
            .usingRecursiveComparison(RecursiveComparisonConfiguration.builder().build())
            .isEqualTo(
                PlanFixtures.HttpV4.anApiKey()
                    .toBuilder()
                    .planDefinitionHttpV4(
                        PlanFixtures.HttpV4.anApiKey()
                            .getPlanDefinitionHttpV4()
                            .toBuilder()
                            .status(io.gravitee.definition.model.v4.plan.PlanStatus.CLOSED)
                            .build()
                    )
                    .closedAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
                    .updatedAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
                    .needRedeployAt(Date.from(INSTANT_NOW.atZone(ZoneId.systemDefault()).toInstant()))
                    .build()
            );
    }

    @Test
    void should_create_an_audit_when_closing_plan_successfully() {
        // Given
        var plan = givenExistingPlan(PlanFixtures.HttpV4.anApiKey());

        // When
        service.close(plan.getId(), AUDIT_INFO);

        // Then
        assertThat(auditCrudService.storage())
            .usingRecursiveFieldByFieldElementComparatorIgnoringFields("patch")
            .containsExactly(
                AuditEntity.builder()
                    .id("generated-id")
                    .organizationId(ORGANIZATION_ID)
                    .environmentId(ENVIRONMENT_ID)
                    .referenceType(AuditEntity.AuditReferenceType.API)
                    .referenceId(plan.getReferenceId())
                    .user(USER_ID)
                    .properties(Map.of("PLAN", plan.getId()))
                    .event(PlanAuditEvent.PLAN_CLOSED.name())
                    .createdAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
                    .build()
            );
    }

    @ParameterizedTest
    @EnumSource(value = SubscriptionEntity.Status.class, mode = EnumSource.Mode.EXCLUDE, names = { "CLOSED", "REJECTED" })
    void should_close_active_subscriptions_before_closing_plan(SubscriptionEntity.Status status) {
        // Given
        var plan = givenExistingPlan(PlanFixtures.HttpV4.anApiKey());
        var subscription = SubscriptionFixtures.aSubscription().toBuilder().planId(plan.getId()).status(status).build();
        givenExistingSubscriptions(subscription);

        // When
        service.close(plan.getId(), AUDIT_INFO);

        // Then
        verify(closeSubscriptionDomainService).closeSubscription(eq(subscription.getId()), eq(AUDIT_INFO));
        assertThat(planCrudService.storage().get(0).getPlanStatus()).isEqualTo(io.gravitee.definition.model.v4.plan.PlanStatus.CLOSED);
    }

    @ParameterizedTest
    @EnumSource(value = SubscriptionEntity.Status.class, mode = EnumSource.Mode.INCLUDE, names = { "CLOSED", "REJECTED" })
    void should_close_plan_without_touching_inactive_subscriptions(SubscriptionEntity.Status status) {
        // Given
        var plan = givenExistingPlan(PlanFixtures.HttpV4.anApiKey());
        givenExistingSubscriptions(SubscriptionFixtures.aSubscription().toBuilder().planId(plan.getId()).status(status).build());

        // When
        service.close(plan.getId(), AUDIT_INFO);

        // Then
        verifyNoInteractions(closeSubscriptionDomainService);
        assertThat(planCrudService.storage().get(0).getPlanStatus()).isEqualTo(io.gravitee.definition.model.v4.plan.PlanStatus.CLOSED);
    }

    @Test
    void should_still_close_plan_when_subscription_close_fails() {
        // Given
        var plan = givenExistingPlan(PlanFixtures.HttpV4.anApiKey());
        var subscription = SubscriptionFixtures.aSubscription()
            .toBuilder()
            .planId(plan.getId())
            .status(SubscriptionEntity.Status.ACCEPTED)
            .build();
        givenExistingSubscriptions(subscription);
        doThrow(new RuntimeException("downstream failure"))
            .when(closeSubscriptionDomainService)
            .closeSubscription(eq(subscription.getId()), eq(AUDIT_INFO));

        // When — should not propagate the exception
        service.close(plan.getId(), AUDIT_INFO);

        // Then — plan is still closed despite the subscription failure
        assertThat(planCrudService.storage().get(0).getPlanStatus()).isEqualTo(io.gravitee.definition.model.v4.plan.PlanStatus.CLOSED);
    }

    @Test
    void should_keep_the_plan_open_when_the_provider_refuses_a_federated_close() {
        var plan = givenExistingPlan(PlanFixtures.HttpV4.anApiKey());
        var subscription = SubscriptionFixtures.aSubscription()
            .toBuilder()
            .planId(plan.getId())
            .status(SubscriptionEntity.Status.ACCEPTED)
            .build();
        givenExistingSubscriptions(subscription);
        doThrow(new FederatedCloseRefusedException(subscription.getId(), "Event Portal answered 500"))
            .when(closeSubscriptionDomainService)
            .closeSubscription(eq(subscription.getId()), eq(AUDIT_INFO));

        assertThatThrownBy(() -> service.close(plan.getId(), AUDIT_INFO)).isInstanceOf(FederatedCloseRefusedException.class);

        assertThat(planCrudService.storage().get(0).getPlanStatus()).isNotEqualTo(io.gravitee.definition.model.v4.plan.PlanStatus.CLOSED);
    }

    @Test
    void should_keep_the_plan_open_while_an_approval_of_a_pending_subscription_is_in_flight() {
        var plan = givenExistingPlan(PlanFixtures.HttpV4.anApiKey());
        var subscription = SubscriptionFixtures.aSubscription()
            .toBuilder()
            .planId(plan.getId())
            .status(SubscriptionEntity.Status.PENDING)
            .build();
        givenExistingSubscriptions(subscription);
        doThrow(new ValidationDomainException("An approval of this subscription is in flight"))
            .when(closeSubscriptionDomainService)
            .closeSubscription(eq(subscription.getId()), eq(AUDIT_INFO));

        assertThatThrownBy(() -> service.close(plan.getId(), AUDIT_INFO)).isInstanceOf(ValidationDomainException.class);

        assertThat(planCrudService.storage().get(0).getPlanStatus()).isNotEqualTo(io.gravitee.definition.model.v4.plan.PlanStatus.CLOSED);
    }

    @Test
    void should_throw_when_plan_already_closed() {
        // Given
        var plan = givenExistingPlan(
            PlanFixtures.HttpV4.anApiKey()
                .toBuilder()
                .planDefinitionHttpV4(
                    PlanFixtures.HttpV4.anApiKey()
                        .getPlanDefinitionHttpV4()
                        .toBuilder()
                        .status(io.gravitee.definition.model.v4.plan.PlanStatus.CLOSED)
                        .build()
                )
                .build()
        );

        // When
        var throwable = org.assertj.core.api.Assertions.catchThrowable(() -> service.close(plan.getId(), AUDIT_INFO));

        // Then
        assertThat(throwable).isInstanceOf(ValidationDomainException.class).hasMessage("Plan apikey is already closed");
    }

    Plan givenExistingPlan(Plan plan) {
        planCrudService.initWith(List.of(plan));
        return plan;
    }

    void givenExistingSubscriptions(SubscriptionEntity... subscriptions) {
        subscriptionQueryService.initWith(Arrays.asList(subscriptions));
    }
}
