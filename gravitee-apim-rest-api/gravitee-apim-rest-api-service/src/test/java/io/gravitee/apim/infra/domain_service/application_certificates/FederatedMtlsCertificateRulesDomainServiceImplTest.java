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
package io.gravitee.apim.infra.domain_service.application_certificates;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import fixtures.core.model.PlanFixtures;
import fixtures.core.model.SubscriptionFixtures;
import inmemory.ApplicationCrudServiceInMemory;
import inmemory.ClientCertificateCrudServiceInMemory;
import inmemory.EnvironmentCrudServiceInMemory;
import inmemory.PlanCrudServiceInMemory;
import io.gravitee.apim.core.application_certificate.model.ClientCertificate;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus;
import io.gravitee.apim.core.application_certificate.model.FederatedMtlsCertificateFlag;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.cn_reservation.domain_service.CnReservationDomainService;
import io.gravitee.apim.core.cn_reservation.model.CnReservation;
import io.gravitee.apim.core.environment.model.Environment;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.permission.domain_service.PermissionDomainService;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.query_service.SubscriptionQueryService;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.definition.model.v4.plan.PlanSecurity;
import io.gravitee.rest.api.model.BaseApplicationEntity;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class FederatedMtlsCertificateRulesDomainServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-06-15T12:00:00Z");
    private static final String APPLICATION_ID = "app-id";
    private static final String FEDERATED_MTLS_PLAN = "federated-mtls";
    private static final String FEDERATED_OAUTH_PLAN = "federated-oauth";
    private static final String GATEWAY_MTLS_PLAN = "mtls";
    private static final String ORGANIZATION = "organization-1";
    private static final String HOLDER_ID = "holder-app";
    private static final String HOLDER_ENVIRONMENT = "holder-env";
    private static final AuditInfo CALLER = AuditInfo.builder()
        .organizationId("DEFAULT")
        .environmentId("DEFAULT")
        .actor(AuditActor.builder().userId("user-1").build())
        .build();

    private final PlanCrudServiceInMemory planCrudService = new PlanCrudServiceInMemory();
    private final ClientCertificateCrudServiceInMemory clientCertificateCrudService = new ClientCertificateCrudServiceInMemory();
    private final Set<String> reservedCommonNames = new HashSet<>();
    private final ApplicationCrudServiceInMemory applicationCrudService = new ApplicationCrudServiceInMemory();
    private final EnvironmentCrudServiceInMemory environmentCrudService = new EnvironmentCrudServiceInMemory();

    @Mock
    private CnReservationDomainService cnReservationDomainService;

    @Mock
    private PermissionDomainService permissionDomainService;

    @Mock
    private SubscriptionQueryService subscriptionQueryService;

    private FederatedMtlsCertificateRulesDomainServiceImpl service;

    @BeforeEach
    void setUp() {
        TimeProvider.overrideClock(Clock.fixed(NOW, ZoneOffset.UTC));
        planCrudService.initWith(
            List.of(
                federatedPlan(FEDERATED_MTLS_PLAN, "mtls"),
                federatedPlan(FEDERATED_OAUTH_PLAN, "oauth2"),
                PlanFixtures.HttpV4.anMtlsPlan()
            )
        );
        service = new FederatedMtlsCertificateRulesDomainServiceImpl(
            planCrudService,
            subscriptionQueryService,
            clientCertificateCrudService,
            cnReservationDomainService,
            permissionDomainService,
            applicationCrudService,
            environmentCrudService
        );
        environmentCrudService.initWith(
            List.of(
                Environment.builder().id("DEFAULT").organizationId("DEFAULT").build(),
                Environment.builder().id(HOLDER_ENVIRONMENT).organizationId("DEFAULT").build()
            )
        );
        lenient().when(cnReservationDomainService.organizationOf(any())).thenReturn(Optional.of(ORGANIZATION));
        lenient()
            .when(cnReservationDomainService.findHeldByAnotherApplication(any(), any(), any()))
            .thenAnswer(invocation ->
                ORGANIZATION.equals(invocation.getArgument(0)) && reservedCommonNames.contains(invocation.getArgument(2))
                    ? Optional.of(holderReservation(invocation.getArgument(2)))
                    : Optional.empty()
            );
    }

    @AfterEach
    void tearDown() {
        TimeProvider.overrideClock(Clock.systemDefaultZone());
        clientCertificateCrudService.reset();
        planCrudService.reset();
        applicationCrudService.reset();
        environmentCrudService.reset();
    }

    @Nested
    class CheckSubscribe {

        @Test
        void should_accept_an_application_with_one_well_formed_active_cn_and_return_it() {
            clientCertificateCrudService.initWith(List.of(cert("c1", "consumer_alpha", null, null)));

            assertThat(service.checkSubscribe(FEDERATED_MTLS_PLAN, APPLICATION_ID, null)).contains("consumer_alpha");
        }

        @Test
        void should_refuse_an_application_without_active_certificate() {
            assertThatThrownBy(() -> service.checkSubscribe(FEDERATED_MTLS_PLAN, APPLICATION_ID, null))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("an active certificate is required");
        }

        @Test
        void should_refuse_a_scheduled_certificate_with_another_cn_and_name_both() {
            clientCertificateCrudService.initWith(
                List.of(cert("c1", "consumer_alpha", null, days(10)), cert("c2", "consumer-beta", days(10), null))
            );

            assertThatThrownBy(() -> service.checkSubscribe(FEDERATED_MTLS_PLAN, APPLICATION_ID, null))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("one CN")
                .hasMessageContaining("consumer_alpha")
                .hasMessageContaining("consumer-beta");
        }

        @Test
        void should_refuse_the_application_own_cn_when_another_application_reserved_it() {
            clientCertificateCrudService.initWith(List.of(cert("c1", "consumer_alpha", null, null)));
            reservedCommonNames.add("consumer_alpha");

            assertThatThrownBy(() -> service.checkSubscribe(FEDERATED_MTLS_PLAN, APPLICATION_ID, null))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("'consumer_alpha' is already used in this Solace organization;")
                .hasMessageNotContaining("by application");
        }

        @Test
        void should_name_the_holder_to_a_caller_who_can_read_it() {
            givenReservedByHolderApp();
            when(
                permissionDomainService.hasPermission(
                    "DEFAULT",
                    "user-1",
                    RolePermission.APPLICATION_DEFINITION,
                    HOLDER_ID,
                    RolePermissionAction.READ
                )
            ).thenReturn(true);

            assertThatThrownBy(() -> service.checkSubscribe(FEDERATED_MTLS_PLAN, APPLICATION_ID, CALLER)).hasMessageContaining(
                "already used in this Solace organization by application 'Holder App'; an environment admin can release it once its holder"
            );
        }

        @Test
        void should_name_the_holder_to_an_admin() {
            givenReservedByHolderApp();
            when(permissionDomainService.isAdmin("DEFAULT", HOLDER_ENVIRONMENT, "user-1")).thenReturn(true);

            assertThatThrownBy(() -> service.checkSubscribe(FEDERATED_MTLS_PLAN, APPLICATION_ID, CALLER)).hasMessageContaining(
                "by application 'Holder App'"
            );
        }

        @Test
        void should_not_name_the_holder_to_an_admin_of_another_environment_only() {
            givenReservedByHolderApp();
            lenient().when(permissionDomainService.isAdmin("DEFAULT", "DEFAULT", "user-1")).thenReturn(true);

            assertThatThrownBy(() -> service.checkSubscribe(FEDERATED_MTLS_PLAN, APPLICATION_ID, CALLER))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("'consumer_alpha' is already used in this Solace organization;")
                .hasMessageNotContaining("Holder App");
        }

        @Test
        void should_not_name_the_holder_of_an_environment_of_another_organization() {
            givenReservedByHolderApp();
            environmentCrudService.reset();
            environmentCrudService.initWith(
                List.of(Environment.builder().id(HOLDER_ENVIRONMENT).organizationId("other-organization").build())
            );
            lenient().when(permissionDomainService.isAdmin(any(), any(), any())).thenReturn(true);
            lenient().when(permissionDomainService.hasPermission(any(), any(), any(), any(), any())).thenReturn(true);

            assertThatThrownBy(() -> service.checkSubscribe(FEDERATED_MTLS_PLAN, APPLICATION_ID, CALLER))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("'consumer_alpha' is already used in this Solace organization;")
                .hasMessageNotContaining("Holder App");
        }

        @Test
        void should_not_name_the_holder_of_an_unknown_environment() {
            givenReservedByHolderApp();
            environmentCrudService.reset();
            environmentCrudService.initWith(List.of(Environment.builder().id("DEFAULT").organizationId("DEFAULT").build()));
            lenient().when(permissionDomainService.isAdmin(any(), any(), any())).thenReturn(true);
            lenient().when(permissionDomainService.hasPermission(any(), any(), any(), any(), any())).thenReturn(true);

            assertThatThrownBy(() -> service.checkSubscribe(FEDERATED_MTLS_PLAN, APPLICATION_ID, CALLER))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("'consumer_alpha' is already used in this Solace organization;")
                .hasMessageNotContaining("Holder App");
        }

        @Test
        void should_not_name_the_holder_to_a_caller_without_actor() {
            givenReservedByHolderApp();
            lenient().when(permissionDomainService.isAdmin(any(), any(), any())).thenReturn(true);
            var caller = AuditInfo.builder().organizationId("DEFAULT").environmentId("DEFAULT").actor(null).build();

            assertThatThrownBy(() -> service.checkSubscribe(FEDERATED_MTLS_PLAN, APPLICATION_ID, caller))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("'consumer_alpha' is already used in this Solace organization;")
                .hasMessageNotContaining("Holder App");
        }

        @Test
        void should_not_name_the_holder_to_a_caller_without_user() {
            givenReservedByHolderApp();
            lenient().when(permissionDomainService.isAdmin(any(), any(), any())).thenReturn(true);
            var caller = AuditInfo.builder().organizationId("DEFAULT").environmentId("DEFAULT").actor(AuditActor.builder().build()).build();

            assertThatThrownBy(() -> service.checkSubscribe(FEDERATED_MTLS_PLAN, APPLICATION_ID, caller))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("'consumer_alpha' is already used in this Solace organization;")
                .hasMessageNotContaining("Holder App");
        }

        @Test
        void should_not_name_the_holder_to_a_caller_who_cannot_read_it() {
            givenReservedByHolderApp();

            assertThatThrownBy(() -> service.checkSubscribe(FEDERATED_MTLS_PLAN, APPLICATION_ID, CALLER))
                .hasMessageContaining("'consumer_alpha' is already used in this Solace organization;")
                .hasMessageNotContaining("Holder App");
        }

        @Test
        void should_check_the_reservations_of_the_plan_organization_only() {
            givenReservedByHolderApp();
            when(cnReservationDomainService.organizationOf(any())).thenReturn(Optional.of("organization-2"));

            assertThat(service.checkSubscribe(FEDERATED_MTLS_PLAN, APPLICATION_ID, CALLER)).contains("consumer_alpha");
        }

        private void givenReservedByHolderApp() {
            clientCertificateCrudService.initWith(List.of(cert("c1", "consumer_alpha", null, null)));
            reservedCommonNames.add("consumer_alpha");
            applicationCrudService.initWith(
                List.of(BaseApplicationEntity.builder().id(HOLDER_ID).name("Holder App").environmentId(HOLDER_ENVIRONMENT).build())
            );
        }

        @Test
        void should_report_only_the_broken_rules_when_the_certificates_break_one() {
            clientCertificateCrudService.initWith(List.of(cert("c1", "consumer_alpha", days(10), null)));
            reservedCommonNames.add("consumer_alpha");

            assertThatThrownBy(() -> service.checkSubscribe(FEDERATED_MTLS_PLAN, APPLICATION_ID, null))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("an active certificate is required")
                .hasMessageNotContaining("reserved");
        }

        @Test
        void should_not_check_other_plans() {
            assertThat(service.checkSubscribe(FEDERATED_OAUTH_PLAN, APPLICATION_ID, null)).isEmpty();
            assertThat(service.checkSubscribe(GATEWAY_MTLS_PLAN, APPLICATION_ID, null)).isEmpty();
        }
    }

    @Nested
    class WriteViolations {

        private final ClientCertificate active = cert("c1", "consumer_alpha", null, null);
        private final ClientCertificate otherCn = cert("c2", "consumer-beta", null, null);

        @Test
        void should_refuse_another_cn_while_a_federated_mtls_subscription_is_pending_accepted_or_paused() {
            for (var status : List.of(
                SubscriptionEntity.Status.PENDING,
                SubscriptionEntity.Status.ACCEPTED,
                SubscriptionEntity.Status.PAUSED
            )) {
                givenSubscriptions(subscription(FEDERATED_MTLS_PLAN, status, "consumer_alpha"));

                assertThat(created(List.of(active), otherCn))
                    .as("subscription %s", status)
                    .singleElement()
                    .asString()
                    .contains("consumer-beta")
                    .contains("the application's CN is 'consumer_alpha'");
            }
        }

        @Test
        void should_compare_with_the_recorded_cn_when_no_certificate_is_active_any_more() {
            givenSubscriptions(subscription(FEDERATED_MTLS_PLAN, SubscriptionEntity.Status.ACCEPTED, "consumer_alpha"));

            assertThat(created(List.of(), otherCn)).singleElement().asString().contains("the application's CN is 'consumer_alpha'");
            assertThat(created(List.of(), cert("c3", "consumer_alpha", null, null))).isEmpty();
        }

        @Test
        void should_fall_back_to_the_cn_of_the_active_and_scheduled_certificates_when_none_is_recorded() {
            clientCertificateCrudService.initWith(List.of(active));
            givenSubscriptions(subscription(FEDERATED_MTLS_PLAN, SubscriptionEntity.Status.ACCEPTED, null));

            assertThat(created(List.of(active), otherCn)).singleElement().asString().contains("the application's CN is 'consumer_alpha'");
        }

        @Test
        void should_bind_the_gateway_mtls_plans_too_while_a_federated_mtls_subscription_exists() {
            givenSubscriptions(
                subscription(GATEWAY_MTLS_PLAN, SubscriptionEntity.Status.ACCEPTED, null),
                subscription(FEDERATED_MTLS_PLAN, SubscriptionEntity.Status.PENDING, "consumer_alpha")
            );

            assertThat(created(List.of(active), otherCn)).isNotEmpty();
        }

        @Test
        void should_apply_no_rule_with_only_gateway_mtls_subscriptions() {
            givenSubscriptions(subscription(GATEWAY_MTLS_PLAN, SubscriptionEntity.Status.ACCEPTED, "consumer_alpha"));

            assertThat(created(List.of(active), otherCn)).isEmpty();
        }

        @Test
        void should_apply_no_rule_without_subscription() {
            clientCertificateCrudService.initWith(List.of(active));
            givenSubscriptions();

            assertThat(created(List.of(active), otherCn)).isEmpty();
        }

        @Test
        void should_never_let_a_reservation_refuse_the_application_own_cn() {
            givenSubscriptions(subscription(FEDERATED_MTLS_PLAN, SubscriptionEntity.Status.PENDING, "consumer_alpha"));
            reservedCommonNames.add("consumer_alpha");

            assertThat(created(List.of(active), cert("c3", "consumer_alpha", null, null))).isEmpty();
        }

        @Test
        void should_refuse_a_cn_reserved_by_another_application_when_the_application_cn_is_unknown() {
            givenSubscriptions(subscription(FEDERATED_MTLS_PLAN, SubscriptionEntity.Status.ACCEPTED, null));
            reservedCommonNames.add("consumer-beta");

            assertThat(created(List.of(), otherCn))
                .singleElement()
                .asString()
                .contains("'consumer-beta' is already used in this Solace organization");
        }

        private List<String> created(List<ClientCertificate> before, ClientCertificate written) {
            var after = new ArrayList<>(before);
            after.add(written);
            return service.writeViolations(APPLICATION_ID, before, after, List.of(written), List.of());
        }
    }

    @Test
    void should_keep_the_expiry_of_written_certificates_on_the_cn_reservations() {
        var written = List.of(cert("c1", "consumer_alpha", null, null));

        service.recordCertificates(APPLICATION_ID, written);

        verify(cnReservationDomainService).recordCertificates(APPLICATION_ID, written);
    }

    @Nested
    class CertificateFlag {

        @Test
        void should_flag_no_active_certificate_in_gravitee_from_an_ended_certificate_still_x509_valid() {
            clientCertificateCrudService.initWith(List.of(x509(cert("ended", "consumer_alpha", null, days(-1)), days(30))));

            assertThat(service.certificateFlag(FEDERATED_MTLS_PLAN, APPLICATION_ID)).contains(
                new FederatedMtlsCertificateFlag(FederatedMtlsCertificateFlag.Type.NO_ACTIVE_CERTIFICATE_IN_GRAVITEE, days(30))
            );
        }

        @Test
        void should_flag_no_valid_certificate() {
            clientCertificateCrudService.initWith(List.of(x509(cert("c1", "consumer_alpha", null, null), days(-1))));

            assertThat(service.certificateFlag(FEDERATED_MTLS_PLAN, APPLICATION_ID))
                .map(FederatedMtlsCertificateFlag::type)
                .contains(FederatedMtlsCertificateFlag.Type.NO_VALID_CERTIFICATE);
        }

        @Test
        void should_only_count_the_certificates_with_the_cn_recorded_on_the_subscription() {
            givenSubscriptions(subscription(FEDERATED_MTLS_PLAN, SubscriptionEntity.Status.ACCEPTED, "consumer_alpha"));
            clientCertificateCrudService.initWith(
                List.of(
                    x509(cert("other", "consumer_beta", null, null), days(365)),
                    x509(cert("recorded", "consumer_alpha", null, days(-1)), days(30))
                )
            );

            assertThat(service.certificateFlag(FEDERATED_MTLS_PLAN, APPLICATION_ID)).contains(
                new FederatedMtlsCertificateFlag(FederatedMtlsCertificateFlag.Type.NO_ACTIVE_CERTIFICATE_IN_GRAVITEE, days(30))
            );
        }

        @Test
        void should_count_every_certificate_while_no_cn_is_recorded() {
            givenSubscriptions(subscription(FEDERATED_MTLS_PLAN, SubscriptionEntity.Status.PENDING, null));
            clientCertificateCrudService.initWith(
                List.of(
                    x509(cert("other", "consumer_beta", null, null), days(365)),
                    x509(cert("recorded", "consumer_alpha", null, days(-1)), days(30))
                )
            );

            assertThat(service.certificateFlag(FEDERATED_MTLS_PLAN, APPLICATION_ID)).isEmpty();
        }

        @Test
        void should_find_no_valid_certificate_when_only_another_cn_than_the_recorded_one_is_x509_valid() {
            givenSubscriptions(subscription(FEDERATED_MTLS_PLAN, SubscriptionEntity.Status.ACCEPTED, "consumer_alpha"));
            clientCertificateCrudService.initWith(
                List.of(
                    x509(cert("other", "consumer_beta", null, null), days(365)),
                    x509(cert("recorded", "consumer_alpha", null, days(-30)), days(-1))
                )
            );

            assertThat(service.hasValidCertificate(APPLICATION_ID)).isFalse();
        }

        @Test
        void should_find_a_valid_certificate_when_one_with_the_recorded_cn_is_active() {
            givenSubscriptions(subscription(FEDERATED_MTLS_PLAN, SubscriptionEntity.Status.ACCEPTED, "consumer_alpha"));
            clientCertificateCrudService.initWith(List.of(x509(cert("recorded", "consumer_alpha", null, null), days(365))));

            assertThat(service.hasValidCertificate(APPLICATION_ID)).isTrue();
        }

        @Test
        void should_not_flag_a_subscription_whose_plan_is_gone() {
            assertThat(service.certificateFlag("deleted-plan", APPLICATION_ID)).isEmpty();
        }

        @Test
        void should_not_flag_a_plan_that_is_not_federated_mtls() {
            assertThat(service.certificateFlag(FEDERATED_OAUTH_PLAN, APPLICATION_ID)).isEmpty();
            assertThat(service.certificateFlag(GATEWAY_MTLS_PLAN, APPLICATION_ID)).isEmpty();
        }

        @Test
        void should_tell_the_callers_sending_to_solace_whether_a_certificate_is_x509_valid() {
            clientCertificateCrudService.initWith(List.of(x509(cert("ended", "consumer_alpha", null, days(-1)), days(30))));
            assertThat(service.hasValidCertificate(APPLICATION_ID)).isTrue();

            clientCertificateCrudService.initWith(List.of(x509(cert("c1", "consumer_alpha", null, null), days(-1))));
            assertThat(service.hasValidCertificate(APPLICATION_ID)).isFalse();
        }

        @Test
        void should_flag_a_pending_accepted_or_paused_subscription() {
            clientCertificateCrudService.initWith(List.of(x509(cert("c1", "consumer_alpha", null, null), days(-1))));

            for (var status : List.of("PENDING", "ACCEPTED", "PAUSED")) {
                assertThat(service.subscriptionCertificateFlag("sub", status, FEDERATED_MTLS_PLAN, APPLICATION_ID))
                    .as(status)
                    .map(FederatedMtlsCertificateFlag::type)
                    .contains(FederatedMtlsCertificateFlag.Type.NO_VALID_CERTIFICATE);
            }
        }

        @Test
        void should_not_flag_a_closed_or_rejected_subscription() {
            clientCertificateCrudService.initWith(List.of(x509(cert("c1", "consumer_alpha", null, null), days(-1))));

            assertThat(service.subscriptionCertificateFlag("sub", "CLOSED", FEDERATED_MTLS_PLAN, APPLICATION_ID)).isEmpty();
            assertThat(service.subscriptionCertificateFlag("sub", "REJECTED", FEDERATED_MTLS_PLAN, APPLICATION_ID)).isEmpty();
        }

        @Test
        void should_leave_the_subscription_unflagged_when_the_flag_cannot_be_computed() {
            var failingService = org.mockito.Mockito.spy(service);
            org.mockito.Mockito.doThrow(new IllegalStateException("certificates unavailable"))
                .when(failingService)
                .certificateFlag(FEDERATED_MTLS_PLAN, APPLICATION_ID);

            assertThat(failingService.subscriptionCertificateFlag("sub", "ACCEPTED", FEDERATED_MTLS_PLAN, APPLICATION_ID)).isEmpty();
        }
    }

    private static ClientCertificate x509(ClientCertificate c, Date certificateExpiration) {
        return new ClientCertificate(
            c.id(),
            c.crossId(),
            c.applicationId(),
            c.name(),
            c.startsAt(),
            c.endsAt(),
            c.createdAt(),
            c.updatedAt(),
            c.certificate(),
            certificateExpiration,
            c.subject(),
            c.issuer(),
            c.fingerprint(),
            c.environmentId(),
            c.status()
        );
    }

    private void givenSubscriptions(SubscriptionEntity... subscriptions) {
        lenient()
            .when(subscriptionQueryService.findActiveByApplicationIdAndPlanSecurityTypes(APPLICATION_ID, List.of("MTLS")))
            .thenReturn(List.of(subscriptions));
    }

    private static SubscriptionEntity subscription(String planId, SubscriptionEntity.Status status, String commonName) {
        return SubscriptionFixtures.aSubscription()
            .toBuilder()
            .applicationId(APPLICATION_ID)
            .planId(planId)
            .status(status)
            .federatedMtlsCommonName(commonName)
            .build();
    }

    private static CnReservation holderReservation(String commonName) {
        return CnReservation.builder()
            .id("reservation-" + commonName)
            .organizationId(ORGANIZATION)
            .commonName(commonName)
            .applicationId(HOLDER_ID)
            .environmentId(HOLDER_ENVIRONMENT)
            .sent(true)
            .build();
    }

    private static Date days(int days) {
        return Date.from(NOW.plus(days, ChronoUnit.DAYS));
    }

    private static Plan federatedPlan(String id, String securityType) {
        var definition = fixtures.definition.PlanFixtures.aFederatedPlan()
            .toBuilder()
            .id(id)
            .security(PlanSecurity.builder().type(securityType).build())
            .build();
        return PlanFixtures.aFederatedPlan().toBuilder().id(id).federatedPlanDefinition(definition).build();
    }

    private static ClientCertificate cert(String id, String cn, Date startsAt, Date endsAt) {
        return new ClientCertificate(
            id,
            null,
            APPLICATION_ID,
            id,
            startsAt,
            endsAt,
            Date.from(NOW.minus(1, ChronoUnit.DAYS)),
            null,
            "pem",
            null,
            "CN=" + cn + ",O=Example",
            "CN=Example CA",
            "fp-" + id,
            "env",
            ClientCertificateStatus.computeStatus(startsAt, endsAt, NOW)
        );
    }
}
