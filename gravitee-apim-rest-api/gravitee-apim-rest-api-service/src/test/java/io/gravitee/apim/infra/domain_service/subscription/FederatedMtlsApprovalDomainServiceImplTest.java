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
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import fixtures.core.model.ApiFixtures;
import fixtures.core.model.IntegrationFixture;
import fixtures.core.model.PlanFixtures;
import fixtures.core.model.SubscriptionFixtures;
import inmemory.ApiCrudServiceInMemory;
import inmemory.ClientCertificateCrudServiceInMemory;
import inmemory.CnReservationCrudServiceInMemory;
import inmemory.IntegrationCrudServiceInMemory;
import inmemory.PlanCrudServiceInMemory;
import inmemory.SubscriptionCrudServiceInMemory;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.application_certificate.domain_service.FederatedMtlsCertificateRulesDomainService;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.cn_reservation.crud_service.CnReservationCrudService;
import io.gravitee.apim.core.cn_reservation.domain_service.CnReservationDomainService;
import io.gravitee.apim.core.cn_reservation.domain_service.CnReservationDomainService.Reserved;
import io.gravitee.apim.core.cn_reservation.exception.CnReservedException;
import io.gravitee.apim.core.cn_reservation.model.CnReservation;
import io.gravitee.apim.core.exception.TechnicalDomainException;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.integration.domain_service.CertificateOnlyAccessDomainService;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.subscription.domain_service.FederatedMtlsApprovalDomainService.Approval;
import io.gravitee.apim.core.subscription.domain_service.FederatedMtlsApprovalRule;
import io.gravitee.apim.core.subscription.exception.FederatedMtlsApprovalHeldException;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.query_service.SubscriptionQueryService;
import io.gravitee.apim.infra.domain_service.cn_reservation.CnReservationDomainServiceImpl;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.definition.model.v4.plan.PlanSecurity;
import io.gravitee.integration.api.command.subscribe.SubscribeCommand;
import io.gravitee.integration.api.model.Subscription;
import io.gravitee.rest.api.model.context.OriginContext;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class FederatedMtlsApprovalDomainServiceImplTest {

    private static final String APPLICATION_ID = "app-id";
    private static final String ENVIRONMENT_ID = "env-id";
    private static final String ORGANIZATION = "organization-1";
    private static final String OTHER_ORGANIZATION = "organization-2";
    private static final String PLAN_ID = "federated-mtls";
    private static final String OTHER_ORGANIZATION_PLAN_ID = "federated-mtls-other-organization";
    private static final String CN = "consumer-alpha";
    private static final CnReservation RESERVATION = CnReservation.builder()
        .id("reservation-id")
        .organizationId(ORGANIZATION)
        .commonName(CN)
        .applicationId(APPLICATION_ID)
        .environmentId(ENVIRONMENT_ID)
        .sent(true)
        .updatedAt(new Date(0))
        .build();
    private static final AuditInfo CALLER = AuditInfo.builder().organizationId("DEFAULT").environmentId(ENVIRONMENT_ID).build();

    private static final Instant NOW = Instant.parse("2026-12-13T12:00:00Z");
    private static final Date IN_FLIGHT_UNTIL = Date.from(NOW.plus(Duration.ofMinutes(5)));

    private final PlanCrudServiceInMemory planCrudService = new PlanCrudServiceInMemory();
    private final CnReservationCrudServiceInMemory cnReservationCrudService = new CnReservationCrudServiceInMemory();
    private final SubscriptionCrudServiceInMemory subscriptionCrudService = new SubscriptionCrudServiceInMemory();
    private final List<FederatedMtlsApprovalRule> approvalRules = new ArrayList<>();

    @Mock
    private FederatedMtlsCertificateRulesDomainService certificateRulesDomainService;

    @Mock
    private CnReservationDomainService cnReservationDomainService;

    @Mock
    private SubscriptionQueryService subscriptionQueryService;

    private FederatedMtlsApprovalDomainServiceImpl service;
    private Plan plan;
    private SubscriptionEntity subscription;

    @BeforeEach
    void setUp() {
        plan = federatedPlan(PLAN_ID, "mtls");
        TimeProvider.overrideClock(Clock.fixed(NOW, ZoneOffset.UTC));
        planCrudService.initWith(List.of(plan, federatedPlan(OTHER_ORGANIZATION_PLAN_ID, "mtls")));
        cnReservationCrudService.initWith(List.of(RESERVATION));
        subscription = subscription("subscription-id", PLAN_ID, CN);
        subscriptionCrudService.initWith(List.of(subscription));
        service = new FederatedMtlsApprovalDomainServiceImpl(
            certificateRulesDomainService,
            cnReservationDomainService,
            cnReservationCrudService,
            subscriptionQueryService,
            subscriptionCrudService,
            planCrudService,
            approvalRules
        );
        lenient()
            .when(cnReservationDomainService.organizationOf(any()))
            .thenAnswer(invocation ->
                Optional.of(OTHER_ORGANIZATION_PLAN_ID.equals(invocation.<Plan>getArgument(0).getId()) ? OTHER_ORGANIZATION : ORGANIZATION)
            );
        lenient().when(certificateRulesDomainService.checkSubscribe(PLAN_ID, APPLICATION_ID, CALLER)).thenReturn(Optional.of(CN));
        lenient().when(certificateRulesDomainService.hasValidCertificate(APPLICATION_ID)).thenReturn(true);
        lenient()
            .when(cnReservationDomainService.reserve(ORGANIZATION, APPLICATION_ID, ENVIRONMENT_ID, CN))
            .thenReturn(new Reserved(RESERVATION, false, false));
    }

    @AfterEach
    void tearDown() {
        TimeProvider.overrideClock(Clock.systemDefaultZone());
        planCrudService.reset();
        cnReservationCrudService.reset();
        subscriptionCrudService.reset();
    }

    @Test
    void should_keep_the_approval_in_flight_longer_than_apim_waits_for_the_subscribe_reply() {
        var subscribe = new SubscribeCommand(new SubscribeCommand.Payload("api", Subscription.builder().build()));

        assertThat(FederatedMtlsApprovalDomainServiceImpl.APPROVAL_IN_FLIGHT_BOUND.toMillis()).isGreaterThan(subscribe.getReplyTimeoutMs());
    }

    @Test
    void should_reserve_the_recorded_common_name_and_record_the_approval_in_flight() {
        var approval = service.prepare(subscription, plan, CALLER);

        assertThat(approval).isEqualTo(new Approval(ORGANIZATION, CN, "reservation-id", IN_FLIGHT_UNTIL, false, Date.from(NOW), false));
        assertThat(cnReservationCrudService.storage())
            .singleElement()
            .satisfies(reservation -> {
                assertThat(reservation.approvalInFlightUntil()).isEqualTo(IN_FLIGHT_UNTIL);
                assertThat(reservation.updatedAt()).isEqualTo(Date.from(NOW));
            });
    }

    @Test
    void should_hold_the_approval_when_the_reservation_was_released_meanwhile() {
        cnReservationCrudService.reset();

        assertThatThrownBy(() -> service.prepare(subscription, plan, CALLER))
            .isInstanceOf(ValidationDomainException.class)
            .hasMessage(
                "Approving the federated mTLS subscription is refused: the reservation of the CN 'consumer-alpha' was released meanwhile: approve again"
            );
    }

    @Test
    void should_end_the_approval_in_flight() {
        var approval = service.prepare(subscription, plan, CALLER);

        service.finish(approval, true);

        assertThat(cnReservationCrudService.storage().getFirst().approvalInFlightUntil()).isNull();
    }

    @Test
    void should_keep_a_later_approval_in_flight_when_an_earlier_one_ends() {
        var earlier = service.prepare(subscription, plan, CALLER);
        TimeProvider.overrideClock(Clock.fixed(NOW.plusSeconds(10), ZoneOffset.UTC));
        var later = service.prepare(subscription, plan, CALLER);

        service.finish(earlier, true);

        assertThat(cnReservationCrudService.storage().getFirst().approvalInFlightUntil()).isEqualTo(later.approvalInFlightUntil());
    }

    @Test
    void should_keep_an_earlier_approval_in_flight_when_a_later_one_ends() {
        var earlier = service.prepare(subscription, plan, CALLER);
        TimeProvider.overrideClock(Clock.fixed(NOW.plusSeconds(10), ZoneOffset.UTC));
        var later = service.prepare(subscription, plan, CALLER);

        service.finish(later, true);

        assertThat(cnReservationCrudService.storage().getFirst().approvalInFlightUntil()).isEqualTo(later.approvalInFlightUntil());

        service.finish(earlier, true);

        assertThat(cnReservationCrudService.storage().getFirst().approvalInFlightUntil()).isNull();
    }

    @Test
    void should_leave_the_approval_to_its_time_bound_when_ending_it_fails() {
        var failingStore = mock(CnReservationCrudService.class);
        when(failingStore.clearApprovalInFlight("reservation-id")).thenThrow(new TechnicalDomainException("down"));
        var failing = new FederatedMtlsApprovalDomainServiceImpl(
            certificateRulesDomainService,
            cnReservationDomainService,
            failingStore,
            subscriptionQueryService,
            subscriptionCrudService,
            planCrudService,
            approvalRules
        );

        assertThatCode(() ->
            failing.finish(new Approval(ORGANIZATION, CN, "reservation-id", IN_FLIGHT_UNTIL, false, Date.from(NOW), false), false)
        ).doesNotThrowAnyException();
        verify(failingStore).clearApprovalInFlight("reservation-id");
    }

    @Test
    void should_still_end_the_approval_in_flight_when_putting_back_the_held_reservation_fails() {
        var failingStore = mock(CnReservationCrudService.class);
        when(failingStore.markUnsentIfUnchanged(eq("reservation-id"), any(), any())).thenThrow(new TechnicalDomainException("down"));
        var failing = new FederatedMtlsApprovalDomainServiceImpl(
            certificateRulesDomainService,
            cnReservationDomainService,
            failingStore,
            subscriptionQueryService,
            subscriptionCrudService,
            planCrudService,
            approvalRules
        );

        assertThatCode(() ->
            failing.finish(new Approval(ORGANIZATION, CN, "reservation-id", IN_FLIGHT_UNTIL, false, Date.from(NOW), true), false)
        ).doesNotThrowAnyException();
        verify(failingStore).clearApprovalInFlight("reservation-id");
    }

    @Test
    void should_hold_the_approval_with_the_reason_of_a_gate_rule_once_every_check_passed() {
        approvalRules.add((subscriptionToApprove, planToApprove) -> Optional.empty());
        approvalRules.add((subscriptionToApprove, planToApprove) -> Optional.of("held by the gate"));

        assertThatThrownBy(() -> service.prepare(subscription, plan, CALLER))
            .isInstanceOfSatisfying(FederatedMtlsApprovalHeldException.class, held ->
                assertThat(held.getReason()).isEqualTo("held by the gate")
            )
            .hasMessage("Approving the federated mTLS subscription is held: held by the gate, retried automatically at each status sync");
        verify(certificateRulesDomainService).hasValidCertificate(APPLICATION_ID);
        verify(cnReservationDomainService).reserveHeld(ORGANIZATION, APPLICATION_ID, ENVIRONMENT_ID, CN);
        verify(cnReservationDomainService, never()).reserve(any(), any(), any(), any());
    }

    @Test
    void should_hold_the_approval_when_a_broker_of_the_plan_product_has_basic_auth_enabled() {
        approvalRules.add(certificateOnlyAccessWith("ENABLED"));

        assertThatThrownBy(() -> service.prepare(subscription, plan, CALLER))
            .isInstanceOf(FederatedMtlsApprovalHeldException.class)
            .hasMessage(
                "Approving the federated mTLS subscription is held: certificate-only access is not confirmed: Certificate-only not enforced: basic authentication enabled on Message VPN ms-1, retried automatically at each status sync"
            );
        verify(cnReservationDomainService).reserveHeld(ORGANIZATION, APPLICATION_ID, ENVIRONMENT_ID, CN);
        assertThat(cnReservationCrudService.storage())
            .singleElement()
            .satisfies(reservation -> assertThat(reservation.approvalInFlightUntil()).isNull());
    }

    @Test
    void should_refuse_without_holding_when_a_check_fails_on_a_held_product() {
        approvalRules.add((subscriptionToApprove, planToApprove) -> Optional.of("held by the gate"));
        when(certificateRulesDomainService.hasValidCertificate(APPLICATION_ID)).thenReturn(false);

        assertThatThrownBy(() -> service.prepare(subscription, plan, CALLER))
            .isNotInstanceOf(FederatedMtlsApprovalHeldException.class)
            .hasMessageContaining("no certificate of the application is within its validity");
        verify(cnReservationDomainService, never()).reserveHeld(any(), any(), any(), any());
    }

    @Test
    void should_let_the_approval_through_when_every_broker_of_the_plan_product_has_basic_auth_disabled() {
        approvalRules.add(certificateOnlyAccessWith("DISABLED"));

        assertThat(service.prepare(subscription, plan, CALLER).commonName()).isEqualTo(CN);
    }

    private CertificateOnlyAccessDomainService certificateOnlyAccessWith(String basicAuth) {
        var apis = new ApiCrudServiceInMemory();
        apis.initWith(
            List.of(
                Api.builder()
                    .id(plan.getReferenceId())
                    .name("Orders")
                    .originContext(new OriginContext.Integration("integration-id"))
                    .build()
            )
        );
        var integrations = new IntegrationCrudServiceInMemory();
        var broker = new IntegrationAgentState.Broker("ms-1", "cloud-1", "EXISTS", basicAuth, "REACHABLE", null, null);
        integrations.initWith(
            List.of(
                IntegrationFixture.anApiIntegration()
                    .withId("integration-id")
                    .withAgentState(IntegrationAgentState.initial().withBrokers(Map.of("product-1", List.of(broker))))
            )
        );
        return new CertificateOnlyAccessDomainService(planCrudService, apis, integrations);
    }

    @Test
    void should_let_the_approval_through_when_no_gate_rule_holds_it() {
        approvalRules.add((subscriptionToApprove, planToApprove) -> Optional.empty());

        assertThat(service.prepare(subscription, plan, CALLER).commonName()).isEqualTo(CN);
    }

    @Test
    void should_hold_the_approval_when_the_certificate_rules_refuse_it() {
        var refusal = new ValidationDomainException("Subscribing to a federated mTLS plan is refused: two CNs");
        when(certificateRulesDomainService.checkSubscribe(PLAN_ID, APPLICATION_ID, CALLER)).thenThrow(refusal);

        assertThatThrownBy(() -> service.prepare(subscription, plan, CALLER)).isSameAs(refusal);
        verify(cnReservationDomainService, never()).reserve(any(), any(), any(), any());
    }

    @Test
    void should_hold_the_approval_when_the_certificates_have_another_common_name_than_recorded() {
        when(certificateRulesDomainService.checkSubscribe(PLAN_ID, APPLICATION_ID, CALLER)).thenReturn(Optional.of("Consumer-Alpha"));

        assertThatThrownBy(() -> service.prepare(subscription, plan, CALLER))
            .isInstanceOf(ValidationDomainException.class)
            .hasMessageContaining("have the CN 'Consumer-Alpha', not the CN 'consumer-alpha' recorded");
        verify(cnReservationDomainService, never()).reserve(any(), any(), any(), any());
    }

    @Test
    void should_hold_the_approval_of_a_subscription_with_no_recorded_common_name() {
        var withoutCommonName = subscription("subscription-id", PLAN_ID, null);

        assertThatThrownBy(() -> service.prepare(withoutCommonName, plan, CALLER))
            .isInstanceOf(ValidationDomainException.class)
            .hasMessageContaining("no CN was recorded when the application subscribed");
    }

    @Test
    void should_hold_the_approval_when_no_certificate_is_within_its_validity() {
        when(certificateRulesDomainService.hasValidCertificate(APPLICATION_ID)).thenReturn(false);

        assertThatThrownBy(() -> service.prepare(subscription, plan, CALLER))
            .isInstanceOf(ValidationDomainException.class)
            .hasMessageContaining("no certificate of the application is within its validity");
        verify(cnReservationDomainService, never()).reserve(any(), any(), any(), any());
    }

    @Test
    void should_hold_the_approval_when_no_organization_is_recorded() {
        doReturn(Optional.empty()).when(cnReservationDomainService).organizationOf(any());

        assertThatThrownBy(() -> service.prepare(subscription, plan, CALLER))
            .isInstanceOf(ValidationDomainException.class)
            .hasMessageContaining("no Solace organization is recorded");
        verify(cnReservationDomainService, never()).reserve(any(), any(), any(), any());
    }

    @Test
    void should_hold_the_approval_when_the_registration_in_the_organization_holds_another_common_name() {
        givenOtherSubscriptions(subscription("other-subscription", PLAN_ID, "consumer-old"));

        assertThatThrownBy(() -> service.prepare(subscription, plan, CALLER))
            .isInstanceOf(ValidationDomainException.class)
            .hasMessage(
                "Approving the federated mTLS subscription is refused: the application's registration in this Solace organization still holds the CN 'consumer-old'; that CN frees once the registration is removed after the application's last mTLS close"
            );
        verify(cnReservationDomainService, never()).reserve(any(), any(), any(), any());
    }

    @Test
    void should_hold_the_approval_when_another_subscription_records_another_common_name_after_the_one_under_approval() {
        givenOtherSubscriptions(
            subscription("approved-subscription", PLAN_ID, CN),
            subscription,
            subscription("other-subscription", PLAN_ID, "consumer-old")
        );

        assertThatThrownBy(() -> service.prepare(subscription, plan, CALLER))
            .isInstanceOf(ValidationDomainException.class)
            .hasMessageContaining("still holds the CN 'consumer-old'");
        verify(cnReservationDomainService, never()).reserve(any(), any(), any(), any());
    }

    @Test
    void should_ignore_the_common_name_recorded_on_the_subscription_under_approval() {
        givenOtherSubscriptions(subscription.toBuilder().federatedMtlsCommonName("consumer-old").build());

        assertThat(service.prepare(subscription, plan, CALLER).commonName()).isEqualTo(CN);
    }

    @Test
    void should_approve_when_the_registration_holds_the_same_common_name() {
        givenOtherSubscriptions(subscription, subscription("other-subscription", PLAN_ID, CN));

        assertThat(service.prepare(subscription, plan, CALLER).commonName()).isEqualTo(CN);
    }

    @Test
    void should_approve_when_another_common_name_is_recorded_in_another_organization_only() {
        givenOtherSubscriptions(subscription("other-subscription", OTHER_ORGANIZATION_PLAN_ID, "consumer-old"));

        var approval = new AtomicReference<Approval>();
        assertThatCode(() -> approval.set(service.prepare(subscription, plan, CALLER))).doesNotThrowAnyException();
        assertThat(approval.get().commonName()).isEqualTo(CN);
    }

    @Test
    void should_approve_when_another_common_name_is_recorded_on_a_gateway_mtls_plan_only() {
        planCrudService.create(PlanFixtures.HttpV4.anMtlsPlan().toBuilder().id("gateway-mtls").build());
        givenOtherSubscriptions(subscription("other-subscription", "gateway-mtls", "consumer-old"));

        var approval = new AtomicReference<Approval>();
        assertThatCode(() -> approval.set(service.prepare(subscription, plan, CALLER))).doesNotThrowAnyException();
        assertThat(approval.get().commonName()).isEqualTo(CN);
    }

    @Test
    void should_approve_when_another_subscription_has_no_recorded_common_name() {
        givenOtherSubscriptions(subscription("other-subscription", PLAN_ID, null));

        assertThat(service.prepare(subscription, plan, CALLER).commonName()).isEqualTo(CN);
    }

    @Test
    void should_hold_the_approval_when_the_common_name_is_reserved_by_another_application() {
        var reserved = new CnReservedException(CN, null);
        when(cnReservationDomainService.reserve(ORGANIZATION, APPLICATION_ID, ENVIRONMENT_ID, CN)).thenThrow(reserved);

        assertThatThrownBy(() -> service.prepare(subscription, plan, CALLER)).isSameAs(reserved);
    }

    @Test
    void should_end_the_held_reservation_when_the_other_pending_subscription_with_the_common_name_is_in_another_organization() {
        givenOtherSubscriptions(subscription("other-subscription", OTHER_ORGANIZATION_PLAN_ID, CN));
        approvalRules.add(rejectedMeanwhile());

        assertThatThrownBy(() -> service.prepare(subscription, plan, CALLER)).hasMessageEndingWith(
            "it was withdrawn or rejected meanwhile"
        );
        verify(cnReservationDomainService).endHeld(ORGANIZATION, APPLICATION_ID, CN);
    }

    @Test
    void should_keep_the_held_reservation_of_another_pending_subscription_with_the_common_name_in_the_same_organization() {
        givenOtherSubscriptions(subscription("other-subscription", PLAN_ID, CN));
        approvalRules.add(rejectedMeanwhile());

        assertThatThrownBy(() -> service.prepare(subscription, plan, CALLER)).hasMessageEndingWith(
            "it was withdrawn or rejected meanwhile"
        );
        verify(cnReservationDomainService, never()).endHeld(any(), any(), any());
    }

    @Test
    void should_end_the_held_reservation_when_the_other_subscription_with_the_common_name_is_no_longer_pending() {
        givenOtherSubscriptions(
            subscription("other-subscription", PLAN_ID, CN).toBuilder().status(SubscriptionEntity.Status.ACCEPTED).build()
        );
        approvalRules.add(rejectedMeanwhile());

        assertThatThrownBy(() -> service.prepare(subscription, plan, CALLER)).hasMessageEndingWith(
            "it was withdrawn or rejected meanwhile"
        );
        verify(cnReservationDomainService).endHeld(ORGANIZATION, APPLICATION_ID, CN);
    }

    /** A hold rule during which a reject of the subscription runs, before its CN is reserved. */
    private FederatedMtlsApprovalRule rejectedMeanwhile() {
        return (subscriptionToApprove, planToApprove) -> {
            subscriptionCrudService.update(subscription.toBuilder().status(SubscriptionEntity.Status.REJECTED).build());
            return Optional.of("held");
        };
    }

    private void givenOtherSubscriptions(SubscriptionEntity... subscriptions) {
        when(subscriptionQueryService.findActiveByApplicationIdAndPlanSecurityTypes(APPLICATION_ID, List.of("MTLS"))).thenReturn(
            List.of(subscriptions)
        );
    }

    private static SubscriptionEntity subscription(String id, String planId, String commonName) {
        return SubscriptionFixtures.aSubscription()
            .toBuilder()
            .id(id)
            .planId(planId)
            .applicationId(APPLICATION_ID)
            .environmentId(ENVIRONMENT_ID)
            .status(SubscriptionEntity.Status.PENDING)
            .federatedMtlsCommonName(commonName)
            .build();
    }

    @Nested
    class WithTheReservationService {

        private final ApiCrudServiceInMemory apiCrudService = new ApiCrudServiceInMemory();
        private final IntegrationCrudServiceInMemory integrationCrudService = new IntegrationCrudServiceInMemory();
        private FederatedMtlsApprovalDomainServiceImpl approvals;
        private CnReservationDomainServiceImpl reservations;

        @BeforeEach
        void setUpReservationService() {
            apiCrudService.initWith(List.of(ApiFixtures.aFederatedApi()));
            integrationCrudService.initWith(
                List.of(
                    IntegrationFixture.anApiIntegration().withAgentState(
                        new IntegrationAgentState(Set.of("identity", "mtls"), true, ORGANIZATION, ORGANIZATION, Map.of())
                    )
                )
            );
            reservations = new CnReservationDomainServiceImpl(
                cnReservationCrudService,
                new ClientCertificateCrudServiceInMemory(),
                subscriptionQueryService,
                planCrudService,
                apiCrudService,
                integrationCrudService,
                (organizationId, commonName) -> false
            );
            approvals = new FederatedMtlsApprovalDomainServiceImpl(
                certificateRulesDomainService,
                reservations,
                cnReservationCrudService,
                subscriptionQueryService,
                subscriptionCrudService,
                planCrudService,
                approvalRules
            );
        }

        @AfterEach
        void tearDownReservationService() {
            apiCrudService.reset();
            integrationCrudService.reset();
        }

        @Test
        void should_end_the_reservation_it_created_when_nothing_was_sent() {
            cnReservationCrudService.reset();
            var approval = approvals.prepare(subscription, plan, CALLER);
            assertThat(cnReservationCrudService.storage()).singleElement().extracting(CnReservation::sent).isEqualTo(true);

            approvals.finish(approval, false);

            assertThat(cnReservationCrudService.storage()).isEmpty();
        }

        @Test
        void should_keep_the_reservation_it_created_once_sent() {
            cnReservationCrudService.reset();

            approvals.finish(approvals.prepare(subscription, plan, CALLER), true);

            assertThat(cnReservationCrudService.storage())
                .singleElement()
                .satisfies(reservation -> {
                    assertThat(reservation.commonName()).isEqualTo(CN);
                    assertThat(reservation.approvalInFlightUntil()).isNull();
                });
        }

        @Test
        void should_leave_a_reservation_that_existed_before_when_nothing_was_sent() {
            approvals.finish(approvals.prepare(subscription, plan, CALLER), false);

            assertThat(cnReservationCrudService.storage())
                .singleElement()
                .satisfies(reservation -> {
                    assertThat(reservation.id()).isEqualTo("reservation-id");
                    assertThat(reservation.sent()).isTrue();
                    assertThat(reservation.approvalInFlightUntil()).isNull();
                });
        }

        @Test
        void should_put_back_the_held_reservation_it_took_when_nothing_was_sent() {
            cnReservationCrudService.initWith(List.of(RESERVATION.toBuilder().sent(false).build()));
            var approval = approvals.prepare(subscription, plan, CALLER);
            assertThat(cnReservationCrudService.storage()).singleElement().extracting(CnReservation::sent).isEqualTo(true);

            approvals.finish(approval, false);

            assertThat(cnReservationCrudService.storage()).singleElement().extracting(CnReservation::sent).isEqualTo(false);
        }

        @Test
        void should_make_a_conditional_write_read_before_the_put_back_fail() {
            cnReservationCrudService.initWith(List.of(RESERVATION.toBuilder().sent(false).build()));
            var approval = approvals.prepare(subscription, plan, CALLER);
            TimeProvider.overrideClock(Clock.fixed(NOW.plusSeconds(5), ZoneOffset.UTC));

            approvals.finish(approval, false);

            assertThat(cnReservationCrudService.storage())
                .singleElement()
                .extracting(CnReservation::updatedAt)
                .isEqualTo(Date.from(NOW.plusSeconds(5)));
            assertThat(cnReservationCrudService.deleteIfUnchanged(approval.reservationId(), approval.reservationUpdatedAt())).isFalse();
        }

        @Test
        void should_keep_the_held_reservation_it_took_sent_once_sent() {
            cnReservationCrudService.initWith(List.of(RESERVATION.toBuilder().sent(false).build()));

            approvals.finish(approvals.prepare(subscription, plan, CALLER), true);

            assertThat(cnReservationCrudService.storage()).singleElement().extracting(CnReservation::sent).isEqualTo(true);
        }

        @Test
        void should_leave_the_held_reservation_it_took_sent_when_a_concurrent_approval_reused_it_since() {
            cnReservationCrudService.initWith(List.of(RESERVATION.toBuilder().sent(false).build()));
            var taking = approvals.prepare(subscription, plan, CALLER);
            TimeProvider.overrideClock(Clock.fixed(NOW.plusSeconds(1), ZoneOffset.UTC));
            approvals.prepare(subscription("other-subscription-id", PLAN_ID, CN), plan, CALLER);

            approvals.finish(taking, false);

            assertThat(cnReservationCrudService.storage()).singleElement().extracting(CnReservation::sent).isEqualTo(true);
        }

        @Test
        void should_leave_the_reservation_a_concurrent_approval_created_when_the_one_reusing_it_sends_nothing() {
            cnReservationCrudService.reset();
            approvals.prepare(subscription, plan, CALLER);
            TimeProvider.overrideClock(Clock.fixed(NOW.plusSeconds(1), ZoneOffset.UTC));
            var reusing = approvals.prepare(subscription("other-subscription-id", PLAN_ID, CN), plan, CALLER);

            approvals.finish(reusing, false);

            assertThat(cnReservationCrudService.storage()).singleElement().extracting(CnReservation::commonName).isEqualTo(CN);
        }

        @Test
        void should_leave_the_reservation_it_created_when_a_concurrent_approval_reused_it_since() {
            cnReservationCrudService.reset();
            var creating = approvals.prepare(subscription, plan, CALLER);
            TimeProvider.overrideClock(Clock.fixed(NOW.plusSeconds(1), ZoneOffset.UTC));
            approvals.prepare(subscription("other-subscription-id", PLAN_ID, CN), plan, CALLER);

            approvals.finish(creating, false);

            assertThat(cnReservationCrudService.storage()).singleElement().extracting(CnReservation::commonName).isEqualTo(CN);
        }

        @Test
        void should_leave_a_reservation_it_created_that_changed_since_when_nothing_was_sent() {
            cnReservationCrudService.reset();
            var approval = approvals.prepare(subscription, plan, CALLER);
            var reservationId = cnReservationCrudService.storage().getFirst().id();
            cnReservationCrudService.markApprovalInFlight(reservationId, IN_FLIGHT_UNTIL, Date.from(NOW.plusSeconds(1)));

            approvals.finish(approval, false);

            assertThat(cnReservationCrudService.storage()).extracting(CnReservation::id).containsExactly(reservationId);
        }

        @Test
        void should_end_the_held_reservation_when_a_reject_ran_before_it_existed() {
            cnReservationCrudService.reset();
            approvalRules.add(rejectedMeanwhile());

            assertThatThrownBy(() -> approvals.prepare(subscription, plan, CALLER))
                .isNotInstanceOf(FederatedMtlsApprovalHeldException.class)
                .hasMessageEndingWith("it was withdrawn or rejected meanwhile");
            assertThat(cnReservationCrudService.storage()).isEmpty();
        }

        @Test
        void should_keep_the_held_reservation_of_another_pending_subscription_when_a_reject_ran_before_it_existed() {
            cnReservationCrudService.reset();
            givenOtherSubscriptions(subscription("other-subscription", PLAN_ID, CN));
            approvalRules.add(rejectedMeanwhile());

            assertThatThrownBy(() -> approvals.prepare(subscription, plan, CALLER)).hasMessageEndingWith(
                "it was withdrawn or rejected meanwhile"
            );
            assertThat(cnReservationCrudService.storage()).singleElement().extracting(CnReservation::commonName).isEqualTo(CN);
        }

        @Test
        void should_keep_the_common_name_of_a_held_approval_from_another_application_until_it_ends() {
            cnReservationCrudService.reset();
            approvalRules.add((subscriptionToApprove, planToApprove) ->
                APPLICATION_ID.equals(subscriptionToApprove.getApplicationId()) ? Optional.of("held") : Optional.empty()
            );
            var other = subscription("other-subscription-id", PLAN_ID, CN).toBuilder().applicationId("other-app").build();
            when(certificateRulesDomainService.checkSubscribe(PLAN_ID, "other-app", CALLER)).thenReturn(Optional.of(CN));
            when(certificateRulesDomainService.hasValidCertificate("other-app")).thenReturn(true);

            assertThatThrownBy(() -> approvals.prepare(subscription, plan, CALLER)).isInstanceOf(FederatedMtlsApprovalHeldException.class);
            assertThat(cnReservationCrudService.storage())
                .singleElement()
                .satisfies(reservation -> {
                    assertThat(reservation.applicationId()).isEqualTo(APPLICATION_ID);
                    assertThat(reservation.sent()).isFalse();
                });
            assertThatThrownBy(() -> approvals.prepare(other, plan, CALLER)).isInstanceOf(CnReservedException.class);

            reservations.endHeld(ORGANIZATION, APPLICATION_ID, CN);

            assertThat(approvals.prepare(other, plan, CALLER).commonName()).isEqualTo(CN);
        }
    }

    private static Plan federatedPlan(String id, String securityType) {
        var definition = fixtures.definition.PlanFixtures.aFederatedPlan()
            .toBuilder()
            .id(id)
            .stableId("product-1")
            .security(PlanSecurity.builder().type(securityType).build())
            .build();
        return PlanFixtures.aFederatedPlan().toBuilder().id(id).federatedPlanDefinition(definition).build();
    }
}
