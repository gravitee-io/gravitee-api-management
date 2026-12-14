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
package io.gravitee.apim.infra.domain_service.subscription;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import fixtures.core.model.AuditInfoFixtures;
import fixtures.core.model.PlanFixtures;
import fixtures.core.model.SubscriptionFixtures;
import inmemory.AuditCrudServiceInMemory;
import inmemory.CnReservationCrudServiceInMemory;
import inmemory.PlanCrudServiceInMemory;
import inmemory.SubscriptionCrudServiceInMemory;
import inmemory.TriggerNotificationDomainServiceInMemory;
import inmemory.UserCrudServiceInMemory;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.cn_reservation.domain_service.CnReservationDomainService;
import io.gravitee.apim.core.cn_reservation.model.CnReservation;
import io.gravitee.apim.core.cn_reservation.query_service.CnApprovalInFlightQueryService;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.membership.domain_service.ApplicationPrimaryOwnerDomainService;
import io.gravitee.apim.core.membership.model.PrimaryOwnerEntity;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.subscription.domain_service.RejectSubscriptionDomainService;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.query_service.SubscriptionQueryService;
import io.gravitee.apim.infra.json.jackson.JacksonJsonDiffProcessor;
import io.gravitee.apim.infra.query_service.cn_reservation.CnApprovalInFlightQueryServiceImpl;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.definition.model.v4.plan.PlanSecurity;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class FederatedMtlsWithdrawalDomainServiceImplTest {

    private static final String ORGANIZATION = "organization-1";
    private static final String OTHER_ORGANIZATION = "organization-2";
    private static final String PLAN_ID = "federated-mtls";
    private static final String OTHER_ORGANIZATION_PLAN_ID = "federated-mtls-other-organization";
    private static final String GATEWAY_MTLS_PLAN_ID = "gateway-mtls";
    private static final String APPLICATION_ID = "application-id";
    private static final String CN = "consumer-alpha";
    private static final Instant NOW = Instant.parse("2026-12-14T12:00:00Z");
    private static final AuditInfo AUDIT_INFO = AuditInfoFixtures.anAuditInfo("organization-id", "environment-id", "user-id");

    private final SubscriptionCrudServiceInMemory subscriptionCrudService = new SubscriptionCrudServiceInMemory();
    private final PlanCrudServiceInMemory planCrudService = new PlanCrudServiceInMemory();
    private final CnReservationCrudServiceInMemory cnReservationCrudService = new CnReservationCrudServiceInMemory();
    private final AuditCrudServiceInMemory auditCrudService = new AuditCrudServiceInMemory();
    private final CnReservationDomainService cnReservationDomainService = mock(CnReservationDomainService.class);
    private final SubscriptionQueryService subscriptionQueryService = mock(SubscriptionQueryService.class);
    private final List<SubscriptionEntity> watched = new ArrayList<>();
    private final ApplicationPrimaryOwnerDomainService applicationPrimaryOwnerDomainService = mock(
        ApplicationPrimaryOwnerDomainService.class
    );
    private final List<SubscriptionEntity> givenSubscriptions = new ArrayList<>();

    private RejectSubscriptionDomainService rejectSubscriptionDomainService;

    @BeforeEach
    void setUp() {
        TimeProvider.overrideClock(Clock.fixed(NOW, ZoneOffset.UTC));
        planCrudService.initWith(
            List.of(
                federatedPlan(PLAN_ID, "mtls"),
                federatedPlan(OTHER_ORGANIZATION_PLAN_ID, "mtls"),
                PlanFixtures.HttpV4.anMtlsPlan().toBuilder().id(GATEWAY_MTLS_PLAN_ID).build()
            )
        );
        lenient()
            .when(cnReservationDomainService.organizationOf(any()))
            .thenAnswer(invocation ->
                Optional.of(OTHER_ORGANIZATION_PLAN_ID.equals(invocation.<Plan>getArgument(0).getId()) ? OTHER_ORGANIZATION : ORGANIZATION)
            );
        lenient()
            .when(applicationPrimaryOwnerDomainService.getApplicationPrimaryOwner(anyString(), anyString()))
            .thenReturn(new PrimaryOwnerEntity("user-id", "jane.doe@gravitee.io", "Jane", PrimaryOwnerEntity.Type.USER));
        rejectSubscriptionDomainService = rejectWith(new CnApprovalInFlightQueryServiceImpl(cnReservationCrudService));
    }

    @AfterEach
    void tearDown() {
        TimeProvider.overrideClock(Clock.systemDefaultZone());
    }

    @Test
    void should_refuse_the_withdrawal_while_an_approval_sending_its_common_name_is_in_flight() {
        givenReservation(Date.from(NOW.plusSeconds(30)));
        var pending = givenPendingSubscription("subscription-id", PLAN_ID, CN, Map.of());

        var throwable = catchThrowable(() -> rejectSubscriptionDomainService.reject(pending, "withdrawn", AUDIT_INFO));

        assertThat(throwable)
            .isInstanceOf(ValidationDomainException.class)
            .hasMessage(
                "Withdrawing or rejecting the federated mTLS subscription is refused: an approval sending its CN is in flight, retry once the agent has answered"
            );
        assertThat(subscriptionCrudService.get("subscription-id").getStatus()).isEqualTo(SubscriptionEntity.Status.PENDING);
        assertThat(auditCrudService.storage()).isEmpty();
    }

    @Test
    void should_withdraw_once_the_approval_in_flight_has_passed_its_time_bound() {
        givenReservation(Date.from(NOW.minusSeconds(1)));
        var pending = givenPendingSubscription("subscription-id", PLAN_ID, CN, Map.of());

        var rejected = rejectSubscriptionDomainService.reject(pending, "withdrawn", AUDIT_INFO);

        assertThat(rejected.getStatus()).isEqualTo(SubscriptionEntity.Status.REJECTED);
        assertThat(subscriptionCrudService.get("subscription-id").getStatus()).isEqualTo(SubscriptionEntity.Status.REJECTED);
    }

    @Test
    void should_end_the_reservation_of_a_held_approval_when_its_last_pending_subscription_is_withdrawn() {
        var pending = givenPendingSubscription("subscription-id", PLAN_ID, CN, Map.of());
        givenActiveMtlsSubscriptions(pending);

        var rejected = rejectSubscriptionDomainService.reject(pending, "withdrawn", AUDIT_INFO);

        verify(cnReservationDomainService).endHeld(ORGANIZATION, APPLICATION_ID, CN);
        assertThat(rejected.getMetadata()).doesNotContainKey("subscribeCommandSentAt");
        assertThat(watched).isEmpty();
    }

    @Test
    void should_keep_the_reservation_of_a_held_approval_while_another_pending_subscription_has_the_same_common_name() {
        var pending = givenPendingSubscription("subscription-id", PLAN_ID, CN, Map.of());
        givenActiveMtlsSubscriptions(pending, givenPendingSubscription("other-id", PLAN_ID, "CONSUMER-ALPHA", Map.of()));

        rejectSubscriptionDomainService.reject(pending, "withdrawn", AUDIT_INFO);

        verify(cnReservationDomainService, never()).endHeld(anyString(), anyString(), anyString());
    }

    @Test
    void should_end_the_reservation_of_a_held_approval_when_the_other_pending_subscription_is_in_another_organization() {
        var pending = givenPendingSubscription("subscription-id", PLAN_ID, CN, Map.of());
        givenActiveMtlsSubscriptions(pending, givenPendingSubscription("other-id", OTHER_ORGANIZATION_PLAN_ID, CN, Map.of()));

        rejectSubscriptionDomainService.reject(pending, "withdrawn", AUDIT_INFO);

        verify(cnReservationDomainService).endHeld(ORGANIZATION, APPLICATION_ID, CN);
    }

    @Test
    void should_end_the_reservation_of_a_held_approval_when_the_other_pending_subscription_is_on_a_gateway_mtls_plan() {
        var pending = givenPendingSubscription("subscription-id", PLAN_ID, CN, Map.of());
        givenActiveMtlsSubscriptions(pending, givenPendingSubscription("other-id", GATEWAY_MTLS_PLAN_ID, CN, Map.of()));

        rejectSubscriptionDomainService.reject(pending, "withdrawn", AUDIT_INFO);

        verify(cnReservationDomainService).endHeld(ORGANIZATION, APPLICATION_ID, CN);
    }

    @Test
    void should_end_the_reservation_of_a_held_approval_when_the_other_pending_subscription_has_another_common_name() {
        var pending = givenPendingSubscription("subscription-id", PLAN_ID, CN, Map.of());
        givenActiveMtlsSubscriptions(pending, givenPendingSubscription("other-id", PLAN_ID, "consumer-beta", Map.of()));

        rejectSubscriptionDomainService.reject(pending, "withdrawn", AUDIT_INFO);

        verify(cnReservationDomainService).endHeld(ORGANIZATION, APPLICATION_ID, CN);
    }

    @Test
    void should_leave_a_subscription_the_approval_accepted_meanwhile_unmarked() {
        var pending = givenPendingSubscription("subscription-id", PLAN_ID, CN, Map.of());
        var inFlight = mock(CnApprovalInFlightQueryService.class);
        var calls = new AtomicInteger();
        when(inFlight.isInFlight(ORGANIZATION, CN)).thenAnswer(invocation -> {
            if (calls.getAndIncrement() == 0) {
                return false;
            }
            // The approval's stale write put it back to pending, and its answer accepted it
            subscriptionCrudService.update(pending.toBuilder().status(SubscriptionEntity.Status.ACCEPTED).build());
            return true;
        });

        rejectWith(inFlight).reject(pending, "withdrawn", AUDIT_INFO);

        assertThat(subscriptionCrudService.get("subscription-id")).satisfies(stored -> {
            assertThat(stored.getStatus()).isEqualTo(SubscriptionEntity.Status.ACCEPTED);
            assertThat(stored.getMetadata()).doesNotContainKey("subscribeCommandSentAt");
        });
        assertThat(watched).isEmpty();
        verify(cnReservationDomainService, never()).endHeld(anyString(), anyString(), anyString());
    }

    @Test
    void should_keep_the_record_of_a_sent_subscribe_and_hand_the_rejected_subscription_to_the_watch() {
        var pending = givenPendingSubscription(
            "subscription-id",
            PLAN_ID,
            CN,
            Map.of("subscribeCommandSentAt", "1765700000000", "subscribeCommandOrganizationId", ORGANIZATION)
        );
        givenActiveMtlsSubscriptions(pending);

        var rejected = rejectSubscriptionDomainService.reject(pending, "withdrawn", AUDIT_INFO);

        assertThat(subscriptionCrudService.get("subscription-id")).satisfies(stored -> {
            assertThat(stored.getStatus()).isEqualTo(SubscriptionEntity.Status.REJECTED);
            assertThat(stored.getMetadata())
                .containsEntry("subscribeCommandSentAt", "1765700000000")
                .containsEntry("subscribeCommandOrganizationId", ORGANIZATION);
        });
        assertThat(watched).extracting(SubscriptionEntity::getId).containsExactly("subscription-id");
        assertThat(rejected.getId()).isEqualTo("subscription-id");
        verify(cnReservationDomainService, never()).endHeld(anyString(), anyString(), anyString());
    }

    @Test
    void should_mark_the_rejected_subscription_when_an_approval_became_in_flight_while_it_was_rejected() {
        var inFlight = mock(CnApprovalInFlightQueryService.class);
        // Not in flight when the reject checks, in flight once it has written: an approval read it as pending meanwhile
        when(inFlight.isInFlight(ORGANIZATION, CN)).thenReturn(false, true);
        var pending = givenPendingSubscription("subscription-id", PLAN_ID, CN, Map.of());

        rejectWith(inFlight).reject(pending, "withdrawn", AUDIT_INFO);

        assertThat(subscriptionCrudService.get("subscription-id")).satisfies(stored -> {
            assertThat(stored.getStatus()).isEqualTo(SubscriptionEntity.Status.REJECTED);
            assertThat(stored.getMetadata())
                .containsEntry("subscribeCommandSentAt", String.valueOf(NOW.toEpochMilli()))
                .containsEntry("subscribeCommandOrganizationId", ORGANIZATION);
        });
        assertThat(watched).extracting(SubscriptionEntity::getId).containsExactly("subscription-id");
        verify(cnReservationDomainService, never()).endHeld(anyString(), anyString(), anyString());
    }

    @Test
    void should_reject_a_subscription_of_another_plan_type_without_looking_at_approvals() {
        var inFlight = mock(CnApprovalInFlightQueryService.class);
        var pending = givenPendingSubscription("subscription-id", PLAN_ID, null, Map.of());

        var rejected = rejectWith(inFlight).reject(pending, "withdrawn", AUDIT_INFO);

        assertThat(rejected.getStatus()).isEqualTo(SubscriptionEntity.Status.REJECTED);
        verify(inFlight, never()).isInFlight(any(), any());
        verify(cnReservationDomainService, never()).endHeld(any(), any(), any());
    }

    @Test
    void should_end_the_reservation_of_a_hold_that_ends_without_a_send() {
        var pending = givenPendingSubscription("subscription-id", PLAN_ID, CN, Map.of());
        givenActiveMtlsSubscriptions(pending);

        withdrawalService().endHold(pending);

        verify(cnReservationDomainService).endHeld(ORGANIZATION, APPLICATION_ID, CN);
    }

    @Test
    void should_keep_the_reservation_of_an_ended_hold_while_another_pending_subscription_has_the_same_common_name() {
        var pending = givenPendingSubscription("subscription-id", PLAN_ID, CN, Map.of());
        givenActiveMtlsSubscriptions(pending, givenPendingSubscription("other-id", PLAN_ID, CN, Map.of()));

        withdrawalService().endHold(pending);

        verify(cnReservationDomainService, never()).endHeld(anyString(), anyString(), anyString());
    }

    private FederatedMtlsWithdrawalDomainServiceImpl withdrawalService() {
        return new FederatedMtlsWithdrawalDomainServiceImpl(
            cnReservationDomainService,
            new CnApprovalInFlightQueryServiceImpl(cnReservationCrudService),
            planCrudService,
            subscriptionCrudService,
            subscriptionQueryService,
            watched::add
        );
    }

    private RejectSubscriptionDomainService rejectWith(CnApprovalInFlightQueryService inFlight) {
        var userCrudService = new UserCrudServiceInMemory();
        var service = new RejectSubscriptionDomainService(
            subscriptionCrudService,
            new AuditDomainService(auditCrudService, userCrudService, new JacksonJsonDiffProcessor()),
            new TriggerNotificationDomainServiceInMemory(),
            userCrudService,
            applicationPrimaryOwnerDomainService
        );
        service.setFederatedMtlsWithdrawalDomainService(
            new FederatedMtlsWithdrawalDomainServiceImpl(
                cnReservationDomainService,
                inFlight,
                planCrudService,
                subscriptionCrudService,
                subscriptionQueryService,
                watched::add
            )
        );
        return service;
    }

    private void givenReservation(Date approvalInFlightUntil) {
        cnReservationCrudService.initWith(
            List.of(
                CnReservation.builder()
                    .id("reservation-id")
                    .organizationId(ORGANIZATION)
                    .commonName(CN)
                    .applicationId(APPLICATION_ID)
                    .environmentId("environment-id")
                    .sent(true)
                    .updatedAt(new Date(0))
                    .approvalInFlightUntil(approvalInFlightUntil)
                    .build()
            )
        );
    }

    private SubscriptionEntity givenPendingSubscription(String id, String planId, String commonName, Map<String, String> metadata) {
        var subscription = SubscriptionFixtures.aSubscription()
            .toBuilder()
            .id(id)
            .planId(planId)
            .applicationId(APPLICATION_ID)
            .status(SubscriptionEntity.Status.PENDING)
            .federatedMtlsCommonName(commonName)
            .metadata(metadata)
            .build();
        givenSubscriptions.add(subscription);
        subscriptionCrudService.initWith(givenSubscriptions);
        return subscription;
    }

    private void givenActiveMtlsSubscriptions(SubscriptionEntity... subscriptions) {
        lenient()
            .when(subscriptionQueryService.findActiveByApplicationIdAndPlanSecurityTypes(APPLICATION_ID, List.of("MTLS")))
            .thenReturn(List.of(subscriptions));
    }

    private static Plan federatedPlan(String id, String securityType) {
        var definition = fixtures.definition.PlanFixtures.aFederatedPlan()
            .toBuilder()
            .id(id)
            .security(PlanSecurity.builder().type(securityType).build())
            .build();
        return PlanFixtures.aFederatedPlan().toBuilder().id(id).federatedPlanDefinition(definition).build();
    }
}
