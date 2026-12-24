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
package io.gravitee.apim.core.federated_subscription_status.use_case;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import fixtures.core.model.PlanFixtures;
import fixtures.core.model.SubscriptionFixtures;
import inmemory.ApiCrudServiceInMemory;
import inmemory.ApiQueryServiceInMemory;
import inmemory.PlanCrudServiceInMemory;
import inmemory.SubscriptionCrudServiceInMemory;
import inmemory.SubscriptionQueryServiceInMemory;
import inmemory.TriggerNotificationDomainServiceInMemory;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.cn_reservation.domain_service.CnReservationDomainService;
import io.gravitee.apim.core.cn_reservation.query_service.CnApprovalInFlightQueryService;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.federated_subscription_status.domain_service.FederatedOwnersNoticeDomainService;
import io.gravitee.apim.core.federated_subscription_status.domain_service.HeldApprovalNoticeDomainService;
import io.gravitee.apim.core.federated_subscription_status.exception.FederatedAccessRecreationInFlightException;
import io.gravitee.apim.core.membership.domain_service.ApiPrimaryOwnerDomainService;
import io.gravitee.apim.core.membership.domain_service.ApplicationPrimaryOwnerDomainService;
import io.gravitee.apim.core.membership.exception.ApiPrimaryOwnerNotFoundException;
import io.gravitee.apim.core.membership.exception.ApplicationPrimaryOwnerNotFoundException;
import io.gravitee.apim.core.membership.model.PrimaryOwnerEntity;
import io.gravitee.apim.core.notification.model.Recipient;
import io.gravitee.apim.core.notification.model.hook.FederatedMtlsApprovalHeldApiHookContext;
import io.gravitee.apim.core.notification.model.hook.FederatedMtlsApprovalHeldApplicationHookContext;
import io.gravitee.apim.core.permission.domain_service.PermissionDomainService;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.subscription.domain_service.AcceptSubscriptionDomainService;
import io.gravitee.apim.core.subscription.domain_service.FederatedMtlsWithdrawalDomainService;
import io.gravitee.apim.core.subscription.exception.FederatedMtlsApprovalHeldException;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.model.SubscriptionReferenceType;
import io.gravitee.apim.infra.domain_service.federated_subscription_status.FederatedAccessPropertiesImpl;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.definition.model.v4.plan.PlanStatus;
import io.gravitee.rest.api.model.context.OriginContext;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RetryHeldApprovalsUseCaseTest {

    private static final String INTEGRATION_ID = "integration-1";
    private static final String ORGANIZATION_ID = "organization-1";
    private static final String ENVIRONMENT_ID = "environment-1";
    private static final String API_ID = "api-1";
    private static final Instant NOW = Instant.parse("2026-12-14T12:00:00Z");
    private static final AuditInfo ON_BEHALF_OF_APPROVER = new AuditInfo(
        ORGANIZATION_ID,
        ENVIRONMENT_ID,
        new AuditActor("approver", null, null)
    );

    private final ApiCrudServiceInMemory apiCrudService = new ApiCrudServiceInMemory();
    private final SubscriptionCrudServiceInMemory subscriptionCrudService = new SubscriptionCrudServiceInMemory();
    private final TriggerNotificationDomainServiceInMemory notifications = spy(new TriggerNotificationDomainServiceInMemory());
    private final PlanCrudServiceInMemory planCrudService = new PlanCrudServiceInMemory();
    private final AcceptSubscriptionDomainService acceptSubscriptionDomainService = mock(AcceptSubscriptionDomainService.class);
    private final RecreateFederatedAccessUseCase recreateFederatedAccessUseCase = mock(RecreateFederatedAccessUseCase.class);
    private final ApiPrimaryOwnerDomainService apiPrimaryOwnerDomainService = mock(ApiPrimaryOwnerDomainService.class);
    private final ApplicationPrimaryOwnerDomainService applicationPrimaryOwnerDomainService = mock(
        ApplicationPrimaryOwnerDomainService.class
    );

    private final PermissionDomainService permissionDomainService = mock(PermissionDomainService.class);
    private final CnReservationDomainService cnReservationDomainService = mock(CnReservationDomainService.class);
    private final CnApprovalInFlightQueryService cnApprovalInFlightQueryService = mock(CnApprovalInFlightQueryService.class);
    private final FederatedMtlsWithdrawalDomainService federatedMtlsWithdrawalDomainService = mock(
        FederatedMtlsWithdrawalDomainService.class
    );

    private final RetryHeldApprovalsUseCase useCase = new RetryHeldApprovalsUseCase(
        new ApiQueryServiceInMemory(apiCrudService),
        new SubscriptionQueryServiceInMemory(subscriptionCrudService),
        subscriptionCrudService,
        planCrudService,
        acceptSubscriptionDomainService,
        recreateFederatedAccessUseCase,
        new HeldApprovalNoticeDomainService(
            subscriptionCrudService,
            new FederatedAccessPropertiesImpl(15, 5, 24, 10),
            new FederatedOwnersNoticeDomainService(notifications, apiPrimaryOwnerDomainService, applicationPrimaryOwnerDomainService)
        ),
        permissionDomainService,
        cnReservationDomainService,
        cnApprovalInFlightQueryService,
        federatedMtlsWithdrawalDomainService
    );

    @BeforeEach
    void setUp() {
        TimeProvider.overrideClock(Clock.fixed(NOW, ZoneOffset.UTC));
        apiCrudService.initWith(List.of(api(API_ID, INTEGRATION_ID), api("api-2", "integration-2")));
        planCrudService.initWith(List.of(federatedPlan()));
        givenApproverCanApprove(true);
        givenApiOwnerEmail("api-owner@example.com");
    }

    @AfterEach
    void tearDown() {
        TimeProvider.overrideClock(Clock.systemDefaultZone());
        apiCrudService.reset();
        planCrudService.reset();
        subscriptionCrudService.reset();
        notifications.reset();
    }

    @Test
    void should_make_each_held_approval_of_the_integration_again_on_behalf_of_who_approved_it() {
        subscriptionCrudService.initWith(
            List.of(
                held("held", SubscriptionEntity.Status.PENDING, API_ID, NOW),
                subscription("not-held", SubscriptionEntity.Status.PENDING, API_ID, Map.of()),
                held("rejected", SubscriptionEntity.Status.REJECTED, API_ID, NOW),
                held("other-integration", SubscriptionEntity.Status.PENDING, "api-2", NOW)
            )
        );

        execute();

        verify(acceptSubscriptionDomainService).accept(
            argThat(subscription -> "held".equals(subscription.getId())),
            argThat(plan -> "plan-id".equals(plan.getId())),
            eq(ON_BEHALF_OF_APPROVER)
        );
        verify(acceptSubscriptionDomainService, times(1)).accept(any(), any(), any());
        verify(recreateFederatedAccessUseCase, never()).execute(any());
        assertThat(subscriptionCrudService.get("not-held").getMetadata()).isEmpty();
    }

    @Test
    void should_recreate_a_held_access_again() {
        subscriptionCrudService.initWith(List.of(held("held", SubscriptionEntity.Status.ACCEPTED, API_ID, NOW)));

        execute();

        verify(recreateFederatedAccessUseCase).execute(new RecreateFederatedAccessUseCase.Input(API_ID, "held", ON_BEHALF_OF_APPROVER));
        verify(acceptSubscriptionDomainService, never()).accept(any(), any(), any());
    }

    @Test
    void should_keep_a_refused_approval_held_with_the_refusal() {
        subscriptionCrudService.initWith(List.of(held("held", SubscriptionEntity.Status.PENDING, API_ID, NOW)));
        when(acceptSubscriptionDomainService.accept(any(), any(), any())).thenThrow(
            new ValidationDomainException("refused: no valid certificate")
        );

        execute();

        assertThat(subscriptionCrudService.get("held")).satisfies(stored -> {
            assertThat(stored.getStatus()).isEqualTo(SubscriptionEntity.Status.PENDING);
            assertThat(stored.getMetadata())
                .containsEntry("heldReason", "refused: no valid certificate")
                .containsEntry("heldSince", String.valueOf(NOW.toEpochMilli()))
                .containsEntry("heldBy", "approver");
        });
    }

    @Test
    void should_not_hold_again_an_approval_whose_hold_ended_while_it_was_refused() {
        subscriptionCrudService.initWith(List.of(held("held", SubscriptionEntity.Status.PENDING, API_ID, NOW)));
        when(acceptSubscriptionDomainService.accept(any(), any(), any())).thenAnswer(invocation -> {
            subscriptionCrudService.update(subscription("held", SubscriptionEntity.Status.PENDING, API_ID, Map.of()));
            throw new ValidationDomainException("refused: no valid certificate");
        });

        execute();

        assertThat(subscriptionCrudService.get("held").getMetadata()).doesNotContainKey("heldReason");
    }

    @Test
    void should_end_the_hold_of_a_refused_recreate() {
        subscriptionCrudService.initWith(List.of(held("held", SubscriptionEntity.Status.ACCEPTED, API_ID, NOW)));
        when(recreateFederatedAccessUseCase.execute(any())).thenThrow(new ValidationDomainException("not recreatable"));

        execute();

        assertThat(subscriptionCrudService.get("held").getMetadata()).doesNotContainKeys("heldReason", "heldSince", "heldBy");
        verify(federatedMtlsWithdrawalDomainService).endHold(argThat(subscription -> "held".equals(subscription.getId())));
    }

    @Test
    void should_keep_the_hold_while_the_access_is_being_recreated() {
        var held = held("held", SubscriptionEntity.Status.ACCEPTED, API_ID, NOW);
        subscriptionCrudService.initWith(List.of(held));
        when(recreateFederatedAccessUseCase.execute(any())).thenThrow(new FederatedAccessRecreationInFlightException("held"));

        execute();

        assertThat(subscriptionCrudService.get("held")).isEqualTo(held);
    }

    @Test
    void should_tell_the_api_and_application_owners_once_when_held_for_the_notice_delay() {
        var held = held("held", SubscriptionEntity.Status.PENDING, API_ID, NOW.minus(Duration.ofHours(24)));
        subscriptionCrudService.initWith(List.of(held));
        givenStillHeld();
        when(applicationPrimaryOwnerDomainService.getApplicationPrimaryOwner(ORGANIZATION_ID, held.getApplicationId())).thenReturn(
            new PrimaryOwnerEntity("owner-id", "owner@example.com", "Owner", PrimaryOwnerEntity.Type.USER)
        );

        execute();
        execute();

        assertThat(notifications.getPrimaryOwnerNotifications()).containsExactly(
            new FederatedMtlsApprovalHeldApiHookContext(API_ID, held.getApplicationId(), held.getPlanId(), "held", "held")
        );
        var applicationContext = new FederatedMtlsApprovalHeldApplicationHookContext(
            held.getApplicationId(),
            API_ID,
            held.getPlanId(),
            "held",
            HeldApprovalNoticeDomainService.APPLICATION_OWNER_HOLD_REASON
        );
        assertThat(notifications.getApplicationNotifications()).containsExactly(
            new TriggerNotificationDomainServiceInMemory.ApplicationNotification(applicationContext),
            new TriggerNotificationDomainServiceInMemory.ApplicationNotification(Recipient.email("owner@example.com"), applicationContext),
            new TriggerNotificationDomainServiceInMemory.ApplicationNotification(Recipient.portalUser("owner-id"), applicationContext)
        );
        assertThat(subscriptionCrudService.get("held").getMetadata()).containsEntry("heldNoticeSentAt", String.valueOf(NOW.toEpochMilli()));
        verify(acceptSubscriptionDomainService, times(2)).accept(any(), any(), any());
    }

    @Test
    void should_send_one_email_to_who_owns_both_the_api_and_the_application() {
        var held = held("held", SubscriptionEntity.Status.PENDING, API_ID, NOW.minus(Duration.ofHours(24)));
        subscriptionCrudService.initWith(List.of(held));
        givenStillHeld();
        givenApiOwnerEmail("Owner@Example.com");
        when(applicationPrimaryOwnerDomainService.getApplicationPrimaryOwner(ORGANIZATION_ID, held.getApplicationId())).thenReturn(
            new PrimaryOwnerEntity("owner-id", "owner@example.com", "Owner", PrimaryOwnerEntity.Type.USER)
        );

        execute();

        assertThat(notifications.getPrimaryOwnerNotifications()).containsExactly(
            new FederatedMtlsApprovalHeldApiHookContext(API_ID, held.getApplicationId(), held.getPlanId(), "held", "held")
        );
        assertThat(notifications.getApplicationNotifications()).containsExactly(
            new TriggerNotificationDomainServiceInMemory.ApplicationNotification(
                new FederatedMtlsApprovalHeldApplicationHookContext(
                    held.getApplicationId(),
                    API_ID,
                    held.getPlanId(),
                    "held",
                    HeldApprovalNoticeDomainService.APPLICATION_OWNER_HOLD_REASON
                )
            )
        );
    }

    @Test
    void should_email_the_application_owner_who_also_owns_the_api_when_the_api_owner_cannot_be_told() {
        var held = held("held", SubscriptionEntity.Status.PENDING, API_ID, NOW.minus(Duration.ofHours(24)));
        subscriptionCrudService.initWith(List.of(held));
        givenStillHeld();
        givenApiOwnerEmail("owner@example.com");
        doThrow(new IllegalStateException("mail server down"))
            .when(notifications)
            .triggerApiNotificationToPrimaryOwner(any(), any(), any());
        when(applicationPrimaryOwnerDomainService.getApplicationPrimaryOwner(ORGANIZATION_ID, held.getApplicationId())).thenReturn(
            new PrimaryOwnerEntity("owner-id", "owner@example.com", "Owner", PrimaryOwnerEntity.Type.USER)
        );

        execute();

        assertThat(notifications.getApplicationNotifications()).contains(
            new TriggerNotificationDomainServiceInMemory.ApplicationNotification(
                Recipient.email("owner@example.com"),
                new FederatedMtlsApprovalHeldApplicationHookContext(
                    held.getApplicationId(),
                    API_ID,
                    held.getPlanId(),
                    "held",
                    HeldApprovalNoticeDomainService.APPLICATION_OWNER_HOLD_REASON
                )
            )
        );
    }

    @Test
    void should_email_the_application_owner_when_the_api_owner_cannot_be_found() {
        var held = held("held", SubscriptionEntity.Status.PENDING, API_ID, NOW.minus(Duration.ofHours(24)));
        subscriptionCrudService.initWith(List.of(held));
        givenStillHeld();
        when(apiPrimaryOwnerDomainService.getApiPrimaryOwner(ORGANIZATION_ID, API_ID)).thenThrow(
            new ApiPrimaryOwnerNotFoundException(API_ID)
        );
        when(applicationPrimaryOwnerDomainService.getApplicationPrimaryOwner(ORGANIZATION_ID, held.getApplicationId())).thenReturn(
            new PrimaryOwnerEntity("owner-id", "owner@example.com", "Owner", PrimaryOwnerEntity.Type.USER)
        );

        execute();

        assertThat(notifications.getApplicationNotifications()).contains(
            new TriggerNotificationDomainServiceInMemory.ApplicationNotification(
                Recipient.email("owner@example.com"),
                new FederatedMtlsApprovalHeldApplicationHookContext(
                    held.getApplicationId(),
                    API_ID,
                    held.getPlanId(),
                    "held",
                    HeldApprovalNoticeDomainService.APPLICATION_OWNER_HOLD_REASON
                )
            )
        );
    }

    @Test
    void should_tell_the_api_owner_when_held_for_the_notice_delay_even_if_the_retry_fails() {
        var held = held("held", SubscriptionEntity.Status.PENDING, API_ID, NOW.minus(Duration.ofHours(24)));
        subscriptionCrudService.initWith(List.of(held));
        when(acceptSubscriptionDomainService.accept(any(), any(), any())).thenThrow(new IllegalStateException("agent is down"));

        execute();

        assertThat(notifications.getPrimaryOwnerNotifications()).containsExactly(
            new FederatedMtlsApprovalHeldApiHookContext(API_ID, held.getApplicationId(), held.getPlanId(), "held", "held")
        );
    }

    @Test
    void should_tell_nobody_before_the_notice_delay() {
        subscriptionCrudService.initWith(
            List.of(held("held", SubscriptionEntity.Status.PENDING, API_ID, NOW.minus(Duration.ofHours(24)).plusMillis(1)))
        );
        givenStillHeld();

        execute();

        assertThat(notifications.getPrimaryOwnerNotifications()).isEmpty();
        assertThat(notifications.getApplicationNotifications()).isEmpty();
    }

    @Test
    void should_tell_nobody_about_a_held_recreate() {
        subscriptionCrudService.initWith(
            List.of(held("held", SubscriptionEntity.Status.ACCEPTED, API_ID, NOW.minus(Duration.ofHours(48))))
        );

        execute();

        assertThat(notifications.getPrimaryOwnerNotifications()).isEmpty();
    }

    @Test
    void should_go_on_with_the_other_held_approvals_when_one_fails() {
        subscriptionCrudService.initWith(
            List.of(
                held("failing", SubscriptionEntity.Status.PENDING, API_ID, NOW),
                held("next", SubscriptionEntity.Status.PENDING, API_ID, NOW)
            )
        );
        doThrow(new IllegalStateException("down")).when(acceptSubscriptionDomainService).accept(any(), any(), any());

        execute();

        verify(acceptSubscriptionDomainService, times(2)).accept(any(), any(), any());
        assertThat(subscriptionCrudService.get("failing").getMetadata()).containsEntry("heldReason", "held");
    }

    @Test
    void should_not_retry_an_integration_whose_retry_is_still_running() {
        subscriptionCrudService.initWith(List.of(held("held", SubscriptionEntity.Status.PENDING, API_ID, NOW)));
        doAnswer(invocation -> {
            execute();
            return null;
        })
            .when(acceptSubscriptionDomainService)
            .accept(any(), any(), any());

        execute();
        execute();

        verify(acceptSubscriptionDomainService, times(2)).accept(any(), any(), any());
    }

    @Test
    void should_keep_it_held_when_it_does_not_tell_who_approved() {
        subscriptionCrudService.initWith(
            List.of(
                subscription(
                    "held",
                    SubscriptionEntity.Status.PENDING,
                    API_ID,
                    Map.of("heldReason", "held", "heldSince", String.valueOf(NOW.toEpochMilli()))
                )
            )
        );
        lenient().when(permissionDomainService.hasPermission(any(), any(), any(), any(), any())).thenReturn(true);
        lenient().when(permissionDomainService.hasOrganizationAdminRole(any(), any())).thenReturn(true);

        execute();

        verify(acceptSubscriptionDomainService, never()).accept(any(), any(), any());
        assertThat(subscriptionCrudService.get("held").getMetadata()).containsEntry(
            "heldReason",
            RetryHeldApprovalsUseCase.APPROVER_LOST_PERMISSION
        );
    }

    @Test
    void should_keep_it_held_when_who_approved_can_no_longer_approve() {
        subscriptionCrudService.initWith(List.of(held("held", SubscriptionEntity.Status.PENDING, API_ID, NOW)));
        givenApproverCanApprove(false);

        execute();

        verify(acceptSubscriptionDomainService, never()).accept(any(), any(), any());
        assertThat(subscriptionCrudService.get("held").getMetadata())
            .containsEntry("heldReason", RetryHeldApprovalsUseCase.APPROVER_LOST_PERMISSION)
            .containsEntry("heldBy", "approver");
    }

    @Test
    void should_make_the_approval_again_for_an_organization_admin_without_the_api_permission() {
        subscriptionCrudService.initWith(List.of(held("held", SubscriptionEntity.Status.PENDING, API_ID, NOW)));
        givenApproverCanApprove(false);
        when(permissionDomainService.hasOrganizationAdminRole(ORGANIZATION_ID, "approver")).thenReturn(true);

        execute();

        verify(acceptSubscriptionDomainService).accept(any(), any(), any());
    }

    @Test
    void should_not_make_the_approval_again_while_another_approval_of_its_common_name_is_in_flight() {
        var held = held("held", SubscriptionEntity.Status.PENDING, API_ID, NOW).toBuilder().federatedMtlsCommonName("consumer").build();
        subscriptionCrudService.initWith(List.of(held));
        when(cnReservationDomainService.organizationOf(argThat(plan -> "plan-id".equals(plan.getId())))).thenReturn(
            Optional.of("provider-organization")
        );
        when(cnApprovalInFlightQueryService.isInFlight("provider-organization", "consumer")).thenReturn(true);

        execute();

        verify(acceptSubscriptionDomainService, never()).accept(any(), any(), any());
        assertThat(subscriptionCrudService.get("held").getMetadata()).containsEntry("heldReason", "held");
    }

    @Test
    void should_tell_nobody_while_another_approval_of_its_common_name_is_in_flight() {
        var held = held("held", SubscriptionEntity.Status.PENDING, API_ID, NOW.minus(Duration.ofHours(48)))
            .toBuilder()
            .federatedMtlsCommonName("consumer")
            .build();
        subscriptionCrudService.initWith(List.of(held));
        when(cnReservationDomainService.organizationOf(any())).thenReturn(Optional.of("provider-organization"));
        when(cnApprovalInFlightQueryService.isInFlight("provider-organization", "consumer")).thenReturn(true);

        execute();

        assertThat(notifications.getPrimaryOwnerNotifications()).isEmpty();
        assertThat(notifications.getApplicationNotifications()).isEmpty();
    }

    @Test
    void should_make_the_approval_again_when_no_approval_of_its_common_name_is_in_flight() {
        var held = held("held", SubscriptionEntity.Status.PENDING, API_ID, NOW).toBuilder().federatedMtlsCommonName("consumer").build();
        subscriptionCrudService.initWith(List.of(held));
        when(cnReservationDomainService.organizationOf(any())).thenReturn(Optional.of("provider-organization"));
        when(cnApprovalInFlightQueryService.isInFlight("another-organization", "consumer")).thenReturn(true);

        execute();

        verify(acceptSubscriptionDomainService).accept(any(), any(), any());
    }

    @Test
    void should_end_the_hold_of_a_paused_subscription() {
        subscriptionCrudService.initWith(List.of(held("paused", SubscriptionEntity.Status.PAUSED, API_ID, NOW)));

        execute();

        verify(recreateFederatedAccessUseCase, never()).execute(any());
        assertThat(subscriptionCrudService.get("paused").getMetadata()).doesNotContainKeys("heldReason", "heldSince", "heldBy");
    }

    @Test
    void should_end_the_hold_of_a_subscription_closed_or_rejected_since() {
        subscriptionCrudService.initWith(
            List.of(
                held("rejected", SubscriptionEntity.Status.REJECTED, API_ID, NOW),
                held("closed", SubscriptionEntity.Status.CLOSED, API_ID, NOW)
            )
        );

        execute();

        verify(acceptSubscriptionDomainService, never()).accept(any(), any(), any());
        verify(recreateFederatedAccessUseCase, never()).execute(any());
        assertThat(subscriptionCrudService.storage())
            .extracting(SubscriptionEntity::getMetadata)
            .allSatisfy(metadata -> assertThat(metadata).doesNotContainKeys("heldReason", "heldSince", "heldBy"));
        verify(federatedMtlsWithdrawalDomainService).endHold(argThat(subscription -> "rejected".equals(subscription.getId())));
        verify(federatedMtlsWithdrawalDomainService).endHold(argThat(subscription -> "closed".equals(subscription.getId())));
    }

    @Test
    void should_keep_the_reservation_of_a_closed_subscription_whose_hold_ended_since_the_list_was_read() {
        subscriptionCrudService.initWith(
            List.of(
                held("first", SubscriptionEntity.Status.PENDING, API_ID, NOW),
                held("closed", SubscriptionEntity.Status.CLOSED, API_ID, NOW)
            )
        );
        when(permissionDomainService.hasPermission(any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            subscriptionCrudService.update(subscription("closed", SubscriptionEntity.Status.CLOSED, API_ID, Map.of()));
            return true;
        });

        execute();

        verify(federatedMtlsWithdrawalDomainService, never()).endHold(argThat(subscription -> "closed".equals(subscription.getId())));
    }

    @Test
    void should_not_accept_again_an_approval_accepted_since_the_list_was_read() {
        subscriptionCrudService.initWith(List.of(held("held", SubscriptionEntity.Status.PENDING, API_ID, NOW)));
        when(permissionDomainService.hasPermission(any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            subscriptionCrudService.update(held("held", SubscriptionEntity.Status.ACCEPTED, API_ID, NOW));
            return true;
        });

        execute();

        verify(acceptSubscriptionDomainService, never()).accept(any(), any(), any());
    }

    @Test
    void should_end_the_hold_when_the_plan_is_closed() {
        subscriptionCrudService.initWith(List.of(held("held", SubscriptionEntity.Status.PENDING, API_ID, NOW)));
        planCrudService.reset();
        planCrudService.initWith(List.of(federatedPlan().setPlanStatus(PlanStatus.CLOSED)));

        execute();

        assertThat(subscriptionCrudService.get("held").getMetadata()).doesNotContainKeys("heldReason", "heldSince", "heldBy");
        verify(federatedMtlsWithdrawalDomainService).endHold(argThat(subscription -> "held".equals(subscription.getId())));
    }

    @Test
    void should_not_hold_again_an_approval_accepted_while_the_permission_was_checked() {
        subscriptionCrudService.initWith(List.of(held("held", SubscriptionEntity.Status.PENDING, API_ID, NOW)));
        when(permissionDomainService.hasPermission(any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            subscriptionCrudService.update(held("held", SubscriptionEntity.Status.ACCEPTED, API_ID, NOW));
            return false;
        });

        execute();

        assertThat(subscriptionCrudService.get("held")).satisfies(stored -> {
            assertThat(stored.getStatus()).isEqualTo(SubscriptionEntity.Status.ACCEPTED);
            assertThat(stored.getMetadata()).containsEntry("heldReason", "held");
        });
    }

    @Test
    void should_keep_what_changed_on_an_approval_held_while_the_permission_was_checked() {
        subscriptionCrudService.initWith(List.of(held("held", SubscriptionEntity.Status.PENDING, API_ID, NOW)));
        when(permissionDomainService.hasPermission(any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            subscriptionCrudService.update(
                subscription("held", SubscriptionEntity.Status.PENDING, API_ID, Map.of("heldReason", "held", "heldNoticeSentAt", "1"))
            );
            return false;
        });

        execute();

        assertThat(subscriptionCrudService.get("held").getMetadata())
            .containsEntry("heldReason", RetryHeldApprovalsUseCase.APPROVER_LOST_PERMISSION)
            .containsEntry("heldNoticeSentAt", "1");
    }

    @Test
    void should_end_the_hold_of_a_closed_subscription_from_its_current_state() {
        subscriptionCrudService.initWith(
            List.of(
                held("first", SubscriptionEntity.Status.PENDING, API_ID, NOW),
                held("closed", SubscriptionEntity.Status.CLOSED, API_ID, NOW)
            )
        );
        when(permissionDomainService.hasPermission(any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            var closed = subscriptionCrudService.get("closed");
            subscriptionCrudService.update(
                closed.toBuilder().metadata(new HashMap<>(Map.of("heldReason", "held", "closedInGraviteeOnly", "true"))).build()
            );
            return true;
        });

        execute();

        assertThat(subscriptionCrudService.get("closed").getMetadata())
            .containsEntry("closedInGraviteeOnly", "true")
            .doesNotContainKey("heldReason");
    }

    @Test
    void should_tell_the_api_owner_once_when_the_application_owner_cannot_be_found() {
        var held = held("held", SubscriptionEntity.Status.PENDING, API_ID, NOW.minus(Duration.ofHours(24)));
        subscriptionCrudService.initWith(List.of(held));
        givenStillHeld();
        when(applicationPrimaryOwnerDomainService.getApplicationPrimaryOwner(ORGANIZATION_ID, held.getApplicationId())).thenThrow(
            new ApplicationPrimaryOwnerNotFoundException(held.getApplicationId())
        );

        execute();
        execute();

        assertThat(notifications.getPrimaryOwnerNotifications()).hasSize(1);
        assertThat(subscriptionCrudService.get("held").getMetadata()).containsEntry("heldNoticeSentAt", String.valueOf(NOW.toEpochMilli()));
    }

    @Test
    void should_send_only_the_portal_notice_to_an_application_owner_without_email() {
        var held = held("held", SubscriptionEntity.Status.PENDING, API_ID, NOW.minus(Duration.ofHours(24)));
        subscriptionCrudService.initWith(List.of(held));
        givenStillHeld();
        when(applicationPrimaryOwnerDomainService.getApplicationPrimaryOwner(ORGANIZATION_ID, held.getApplicationId())).thenReturn(
            new PrimaryOwnerEntity("owner-id", " ", "Owner", PrimaryOwnerEntity.Type.USER)
        );

        execute();

        var applicationContext = new FederatedMtlsApprovalHeldApplicationHookContext(
            held.getApplicationId(),
            API_ID,
            held.getPlanId(),
            "held",
            HeldApprovalNoticeDomainService.APPLICATION_OWNER_HOLD_REASON
        );
        assertThat(notifications.getApplicationNotifications()).containsExactly(
            new TriggerNotificationDomainServiceInMemory.ApplicationNotification(applicationContext),
            new TriggerNotificationDomainServiceInMemory.ApplicationNotification(Recipient.portalUser("owner-id"), applicationContext)
        );
    }

    @Test
    void should_send_only_the_email_to_an_application_owned_by_a_group() {
        var held = held("held", SubscriptionEntity.Status.PENDING, API_ID, NOW.minus(Duration.ofHours(24)));
        subscriptionCrudService.initWith(List.of(held));
        givenStillHeld();
        when(applicationPrimaryOwnerDomainService.getApplicationPrimaryOwner(ORGANIZATION_ID, held.getApplicationId())).thenReturn(
            new PrimaryOwnerEntity("group-id", "group@example.com", "Group", PrimaryOwnerEntity.Type.GROUP)
        );

        execute();

        var applicationContext = new FederatedMtlsApprovalHeldApplicationHookContext(
            held.getApplicationId(),
            API_ID,
            held.getPlanId(),
            "held",
            HeldApprovalNoticeDomainService.APPLICATION_OWNER_HOLD_REASON
        );
        assertThat(notifications.getApplicationNotifications()).containsExactly(
            new TriggerNotificationDomainServiceInMemory.ApplicationNotification(applicationContext),
            new TriggerNotificationDomainServiceInMemory.ApplicationNotification(Recipient.email("group@example.com"), applicationContext)
        );
    }

    @Test
    void should_go_on_with_the_other_held_approvals_when_one_was_deleted_since_the_list_was_read() {
        subscriptionCrudService.initWith(
            List.of(
                held("first", SubscriptionEntity.Status.PENDING, API_ID, NOW),
                held("deleted", SubscriptionEntity.Status.CLOSED, API_ID, NOW),
                held("next", SubscriptionEntity.Status.PENDING, API_ID, NOW)
            )
        );
        when(permissionDomainService.hasPermission(any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            if (
                subscriptionCrudService
                    .storage()
                    .stream()
                    .anyMatch(subscription -> "deleted".equals(subscription.getId()))
            ) {
                subscriptionCrudService.delete("deleted");
            }
            return true;
        });

        execute();

        verify(acceptSubscriptionDomainService).accept(argThat(subscription -> "next".equals(subscription.getId())), any(), any());
    }

    @Test
    void should_tell_the_application_owner_when_the_api_owner_cannot_be_told() {
        var held = held("held", SubscriptionEntity.Status.PENDING, API_ID, NOW.minus(Duration.ofHours(24)));
        subscriptionCrudService.initWith(List.of(held));
        givenStillHeld();
        doThrow(new IllegalStateException("mail server down"))
            .when(notifications)
            .triggerApiNotificationToPrimaryOwner(any(), any(), any());
        when(applicationPrimaryOwnerDomainService.getApplicationPrimaryOwner(ORGANIZATION_ID, held.getApplicationId())).thenReturn(
            new PrimaryOwnerEntity("owner-id", "owner@example.com", "Owner", PrimaryOwnerEntity.Type.USER)
        );

        execute();

        assertThat(notifications.getApplicationNotifications()).contains(
            new TriggerNotificationDomainServiceInMemory.ApplicationNotification(
                Recipient.email("owner@example.com"),
                new FederatedMtlsApprovalHeldApplicationHookContext(
                    held.getApplicationId(),
                    API_ID,
                    held.getPlanId(),
                    "held",
                    HeldApprovalNoticeDomainService.APPLICATION_OWNER_HOLD_REASON
                )
            )
        );
    }

    private void givenApiOwnerEmail(String email) {
        when(apiPrimaryOwnerDomainService.getApiPrimaryOwner(ORGANIZATION_ID, API_ID)).thenReturn(
            new PrimaryOwnerEntity("api-owner-id", email, "API owner", PrimaryOwnerEntity.Type.USER)
        );
    }

    private static Plan federatedPlan() {
        return PlanFixtures.aFederatedPlan().toBuilder().id("plan-id").build();
    }

    private void givenApproverCanApprove(boolean canApprove) {
        when(
            permissionDomainService.hasPermission(
                ORGANIZATION_ID,
                "approver",
                RolePermission.API_SUBSCRIPTION,
                API_ID,
                RolePermissionAction.UPDATE
            )
        ).thenReturn(canApprove);
    }

    private void execute() {
        useCase.execute(new RetryHeldApprovalsUseCase.Input(INTEGRATION_ID, ORGANIZATION_ID));
    }

    private void givenStillHeld() {
        when(acceptSubscriptionDomainService.accept(any(), any(), any())).thenThrow(
            new FederatedMtlsApprovalHeldException("held: ", "held", "held")
        );
    }

    private static Api api(String id, String integrationId) {
        return Api.builder().id(id).environmentId(ENVIRONMENT_ID).originContext(new OriginContext.Integration(integrationId)).build();
    }

    private static SubscriptionEntity held(String id, SubscriptionEntity.Status status, String apiId, Instant since) {
        return subscription(
            id,
            status,
            apiId,
            Map.of("heldReason", "held", "heldSince", String.valueOf(since.toEpochMilli()), "heldBy", "approver")
        );
    }

    private static SubscriptionEntity subscription(
        String id,
        SubscriptionEntity.Status status,
        String apiId,
        Map<String, String> metadata
    ) {
        return SubscriptionFixtures.aSubscription()
            .toBuilder()
            .id(id)
            .status(status)
            .referenceId(apiId)
            .referenceType(SubscriptionReferenceType.API)
            .apiId(apiId)
            .metadata(new HashMap<>(metadata))
            .build();
    }
}
