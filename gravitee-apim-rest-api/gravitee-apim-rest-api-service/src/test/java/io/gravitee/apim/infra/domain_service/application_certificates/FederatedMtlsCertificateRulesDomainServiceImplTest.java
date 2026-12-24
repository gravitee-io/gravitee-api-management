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
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import fixtures.core.model.IntegrationFixture;
import fixtures.core.model.PlanFixtures;
import fixtures.core.model.SubscriptionFixtures;
import inmemory.ApiCrudServiceInMemory;
import inmemory.ApplicationCrudServiceInMemory;
import inmemory.ClientCertificateCrudServiceInMemory;
import inmemory.EnvironmentCrudServiceInMemory;
import inmemory.IntegrationCrudServiceInMemory;
import inmemory.PlanCrudServiceInMemory;
import inmemory.SubscriptionCrudServiceInMemory;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.application_certificate.domain_service.ClientCertificateValidationDomainService;
import io.gravitee.apim.core.application_certificate.domain_service.MtlsSubscriptionSyncDomainService;
import io.gravitee.apim.core.application_certificate.model.ClientCertificate;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus;
import io.gravitee.apim.core.application_certificate.model.FederatedMtlsCertificateFlag;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.cn_reservation.domain_service.CnReservationDomainService;
import io.gravitee.apim.core.cn_reservation.model.CnReservation;
import io.gravitee.apim.core.environment.model.Environment;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.apim.core.permission.domain_service.PermissionDomainService;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.query_service.SubscriptionQueryService;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.definition.model.v4.plan.PlanSecurity;
import io.gravitee.rest.api.model.BaseApplicationEntity;
import io.gravitee.rest.api.model.UpdateApplicationEntity;
import io.gravitee.rest.api.model.application.ApplicationSettings;
import io.gravitee.rest.api.model.application.SimpleApplicationSettings;
import io.gravitee.rest.api.model.application.TlsSettings;
import io.gravitee.rest.api.model.context.OriginContext;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.impl.ApplicationServiceImpl;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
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
import org.springframework.test.util.ReflectionTestUtils;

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
    private final ApiCrudServiceInMemory apiCrudService = new ApiCrudServiceInMemory();
    private final IntegrationCrudServiceInMemory integrationCrudService = new IntegrationCrudServiceInMemory();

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
            environmentCrudService,
            apiCrudService,
            integrationCrudService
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
        apiCrudService.reset();
        integrationCrudService.reset();
    }

    @Nested
    class CheckSubscribe {

        @Test
        void should_refuse_when_the_agent_of_the_plan_integration_lacks_the_mtls_capability() {
            givenIntegrationAgentWith(Set.of(IntegrationAgentState.IDENTITY));
            clientCertificateCrudService.initWith(List.of(cert("c1", "consumer_alpha", null, null)));

            assertThatThrownBy(() -> service.checkSubscribe(FEDERATED_MTLS_PLAN, APPLICATION_ID, null))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining(IntegrationAgentState.MTLS_NOT_SUPPORTED_MESSAGE);
        }

        @Test
        void should_accept_when_the_agent_of_the_plan_integration_has_the_mtls_capability() {
            givenIntegrationAgentWith(Set.of(IntegrationAgentState.IDENTITY, IntegrationAgentState.MTLS));
            clientCertificateCrudService.initWith(List.of(cert("c1", "consumer_alpha", null, null)));

            assertThat(service.checkSubscribe(FEDERATED_MTLS_PLAN, APPLICATION_ID, null)).contains("consumer_alpha");
        }

        @Test
        void should_refuse_an_ingested_plan_whose_api_is_only_its_reference_when_the_agent_lacks_the_mtls_capability() {
            planCrudService.update(planCrudService.getById(FEDERATED_MTLS_PLAN).toBuilder().apiId(null).build());
            givenIntegrationAgentWith(Set.of(IntegrationAgentState.IDENTITY));
            clientCertificateCrudService.initWith(List.of(cert("c1", "consumer_alpha", null, null)));

            assertThatThrownBy(() -> service.checkSubscribe(FEDERATED_MTLS_PLAN, APPLICATION_ID, null))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining(IntegrationAgentState.MTLS_NOT_SUPPORTED_MESSAGE);
        }

        @Test
        void should_accept_an_ingested_plan_whose_api_is_only_its_reference_when_the_agent_has_the_mtls_capability() {
            planCrudService.update(planCrudService.getById(FEDERATED_MTLS_PLAN).toBuilder().apiId(null).build());
            givenIntegrationAgentWith(Set.of(IntegrationAgentState.IDENTITY, IntegrationAgentState.MTLS));
            clientCertificateCrudService.initWith(List.of(cert("c1", "consumer_alpha", null, null)));

            var commonName = new ArrayList<Optional<String>>();
            assertThatCode(() ->
                commonName.add(service.checkSubscribe(FEDERATED_MTLS_PLAN, APPLICATION_ID, null))
            ).doesNotThrowAnyException();

            assertThat(commonName).containsExactly(Optional.of("consumer_alpha"));
        }

        private void givenIntegrationAgentWith(Set<String> capabilities) {
            var plan = planCrudService.getById(FEDERATED_MTLS_PLAN);
            apiCrudService.initWith(
                List.of(Api.builder().id(plan.getReferenceId()).originContext(new OriginContext.Integration("integration-id")).build())
            );
            integrationCrudService.initWith(
                List.of(
                    IntegrationFixture.anApiIntegration()
                        .withId("integration-id")
                        .withAgentState(IntegrationAgentState.initial().connected(capabilities, ORGANIZATION))
                )
            );
        }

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
    class DeletionWarning {

        private final ClientCertificate deleted = cert("old", "consumer_alpha", null, null);
        private final ClientCertificate renewed = cert("new", "consumer_alpha", null, null);

        @Test
        void should_warn_that_the_broker_still_accepts_a_certificate_whose_cn_stays_active() {
            for (var status : List.of(
                SubscriptionEntity.Status.PENDING,
                SubscriptionEntity.Status.ACCEPTED,
                SubscriptionEntity.Status.PAUSED
            )) {
                givenSubscriptions(subscription(FEDERATED_MTLS_PLAN, status, "consumer_alpha"));
                clientCertificateCrudService.initWith(List.of(deleted, renewed));

                assertThat(service.deletionWarning(deleted))
                    .as("subscription %s", status)
                    .hasValue(
                        "The broker still accepts the deleted certificate 'old': the certificate 'new' stays active with the same CN " +
                            "'consumer_alpha', and the broker only sees the CN. To block the deleted certificate, close the subscription, " +
                            "or revoke the certificate at its CA with OCSP checking on the broker."
                    );
            }
        }

        @Test
        void should_not_warn_when_no_other_active_certificate_has_the_cn() {
            givenAcceptedSubscription();
            clientCertificateCrudService.initWith(
                List.of(
                    deleted,
                    cert("other-cn", "consumer-beta", null, null),
                    cert("scheduled", "consumer_alpha", days(10), null),
                    cert("ended", "consumer_alpha", null, days(-1))
                )
            );

            assertThat(service.deletionWarning(deleted)).isEmpty();
        }

        @Test
        void should_not_warn_when_the_deleted_certificate_is_past_its_x509_expiry() {
            givenAcceptedSubscription();
            clientCertificateCrudService.initWith(List.of(deleted, renewed));

            assertThat(service.deletionWarning(x509(deleted, days(-1)))).isEmpty();
            assertThat(service.deletionWarning(x509(deleted, days(1)))).isPresent();
        }

        @Test
        void should_not_warn_without_a_federated_mtls_subscription() {
            givenSubscriptions(subscription(GATEWAY_MTLS_PLAN, SubscriptionEntity.Status.ACCEPTED, null));
            clientCertificateCrudService.initWith(List.of(deleted, renewed));

            assertThat(service.deletionWarning(deleted)).isEmpty();
        }

        @Test
        void should_not_fail_when_the_warning_cannot_be_computed() {
            when(subscriptionQueryService.findActiveByApplicationIdAndPlanSecurityTypes(any(), any())).thenThrow(
                new IllegalStateException("database down")
            );

            assertThat(service.deletionWarning(deleted)).isEmpty();
        }

        private void givenAcceptedSubscription() {
            givenSubscriptions(subscription(FEDERATED_MTLS_PLAN, SubscriptionEntity.Status.ACCEPTED, "consumer_alpha"));
        }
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

        @Test
        void should_tell_the_caller_when_the_flag_cannot_be_computed() {
            var failingService = org.mockito.Mockito.spy(service);
            org.mockito.Mockito.doThrow(new IllegalStateException("certificates unavailable"))
                .when(failingService)
                .certificateFlag(FEDERATED_MTLS_PLAN, APPLICATION_ID);
            var unavailable = new java.util.concurrent.atomic.AtomicBoolean();

            failingService.subscriptionCertificateFlag("sub", "ACCEPTED", FEDERATED_MTLS_PLAN, APPLICATION_ID, () -> unavailable.set(true));

            assertThat(unavailable).isTrue();
        }

        @Test
        void should_not_say_the_flag_is_unavailable_when_there_is_none() {
            var unavailable = new java.util.concurrent.atomic.AtomicBoolean();

            assertThat(
                service.subscriptionCertificateFlag("sub", "ACCEPTED", GATEWAY_MTLS_PLAN, APPLICATION_ID, () -> unavailable.set(true))
            ).isEmpty();

            assertThat(unavailable).isFalse();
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

    /**
     * A certificate write and a subscribe racing on two nodes: each side writes, then checks again, so whichever order the
     * writes land in, at least one side sees the other and refuses.
     */
    @Nested
    class CertificatesOf {

        private static final String READABLE_PEM = """
            -----BEGIN CERTIFICATE-----
            MIIFxjCCA64CCQD9kAnHVVL02TANBgkqhkiG9w0BAQsFADCBozEsMCoGCSqGSIb3
            DQEJARYddW5pdC50ZXN0c0BncmF2aXRlZXNvdXJjZS5jb20xEzARBgNVBAMMCnVu
            aXQtdGVzdHMxFzAVBgNVBAsMDkdyYXZpdGVlU291cmNlMRcwFQYDVQQKDA5HcmF2
            aXRlZVNvdXJjZTEOMAwGA1UEBwwFTGlsbGUxDzANBgNVBAgMBkZyYW5jZTELMAkG
            A1UEBhMCRlIwIBcNMjExMDE5MTUyMDQxWhgPMjEyMTA5MjUxNTIwNDFaMIGjMSww
            KgYJKoZIhvcNAQkBFh11bml0LnRlc3RzQGdyYXZpdGVlc291cmNlLmNvbTETMBEG
            A1UEAwwKdW5pdC10ZXN0czEXMBUGA1UECwwOR3Jhdml0ZWVTb3VyY2UxFzAVBgNV
            BAoMDkdyYXZpdGVlU291cmNlMQ4wDAYDVQQHDAVMaWxsZTEPMA0GA1UECAwGRnJh
            bmNlMQswCQYDVQQGEwJGUjCCAiIwDQYJKoZIhvcNAQEBBQADggIPADCCAgoCggIB
            AOKxBeF33XOd5sVaHbavIGFU+DMTX+cqTbRiJQJqAlrrDeuPQ3YEfga7hpHHB3ev
            OjunNCBJp4p/6VsBhylqcqd8KU+xqQ/wvNsqzp/50ssMkud+0sbPFjjjxM1rDI9X
            JVCqGqa15jlKfylcOOggH6KAOugM4BquBjeTRH0mGv2MBgZvtKHAieW0gzPslXxp
            UZZZ+gvvSSLo7NkAv7awWKSoV+yMlXma0yX0ygAj14EK1AxhFLZFgWDm8Ex919ry
            rbcPV6tqUHjw7Us8cy8p/pqftOUnwyRQ4LmaSdqwESZmdU+GXNXq22sAB6rX0G7u
            tXmoXVwQVlD8kEb79JbbIEOfPvLATyr8VStCK5dSXyc/JuzDo7QCquQUdrGpWrSy
            wdKKbCbOWDStakmBTEkgB0Bqg6yWFrHjgj+rzNeWFvIoZA+sLV2UCrlhDQ8BUV9O
            PMdgGBMKu4TrdEezt1NqDHjvThC3c6quxixxmaO/K7YPncVzguypijw7U7yl8CkG
            DlUJ+rPddEgsQCf+1E6z/xIeh8sCEdLm6TN80Dsw1yTdwzhRO9KvVY/gjE/ZaUYL
            g8Z0Htjq6vvnMwvr4C/8ykRk9oMYlv3o52pXQEcsbiZYm7LCTwgCs6k7KEiaHUze
            ySEqlkqFC8PG2GzCC6dM50xYktbcmwC+mep7c6bTAsexAgMBAAEwDQYJKoZIhvcN
            AQELBQADggIBAIHpb9solYTIPszzgvw0S6BVBAGzARDNDSi/jj+4KXKlKxYvVvq+
            bTX7YE6rC/wFGpyCjwfoWzzIrfLiIcmVTfu1o13Y/B8IEP4WyiAYrGszLqbjy1wM
            cyfwaxYpP/XfIQgcP5idI6kAA7hbGrFrLijIcdfYhh4tr6dsjD81uNrsVhp+JcAV
            CPv2o5YeRSMFUJrImAU5s73yX/x6fb2nCUR6PIMiPm9gveIAuY2+L12NzIJUugwN
            EZjqCeOr52f/yDuA+pAvVCGnZSSdkVWUh02ZsPxM4TiRzmxSkM5ODb59XWHeoFT1
            yvKA2F7+WFAL2R8BhBoVlBp1hug33Mrsix7L6yG4G9Ljss9Y0pzEd4B+IFGbpMZN
            R4dqZGpKS0aiStnvnurXBVWwIcJ3kCaAl2OgXZO5ivi+iNIx8e5qtXqDCnnlpeGz
            1KVhzZaqND1I+X1JS6I/V/HiTsnuVdg5aBZPYbQI0QLSgB+0SOjmTlWzjyJEt0PS
            kyOEs4bB9CPf3JaWgB9aORczsgn/cz8S7kEc8JlXDflePiSl4QPWYbX05wY9l2lJ
            yzuug/vKMCWUq0cU2i8WSA02N0+tEm4hCNol04KLKa3MRAa/yOSmDIJ4z+2D/BSD
            FZHaYejhPQFZzv73SxOAu2QCaXH5vIBEDx4Mb+lvc4BukgeIT2Gyi2gg
            -----END CERTIFICATE-----
                """;

        @Test
        void should_show_the_subject_issuer_and_x509_validity_of_the_live_certificates_with_the_cn() {
            clientCertificateCrudService.initWith(
                List.of(
                    cert("active", "consumer_alpha", days(-10), null, READABLE_PEM),
                    cert("scheduled", "consumer_alpha", days(10), days(100), READABLE_PEM),
                    cert("other-cn", "consumer_beta", days(-10), null, READABLE_PEM),
                    cert("ended", "consumer_alpha", days(-10), days(-1), READABLE_PEM)
                )
            );

            assertThat(service.certificatesOf(APPLICATION_ID, "consumer_alpha"))
                .hasSize(2)
                .allSatisfy(certificate -> {
                    assertThat(certificate.subject()).isEqualTo("CN=consumer_alpha,O=Example");
                    assertThat(certificate.issuer()).isEqualTo("CN=Example CA");
                    assertThat(certificate.notBefore()).isEqualTo(Date.from(Instant.parse("2021-10-19T15:20:41Z")));
                    assertThat(certificate.notAfter()).isEqualTo(Date.from(Instant.parse("2121-09-25T15:20:41Z")));
                });
        }

        @Test
        void should_not_show_an_ended_certificate_still_stored_as_active() {
            var ended = cert("ended", "consumer_alpha", days(-10), days(-1), READABLE_PEM);
            clientCertificateCrudService.initWith(
                List.of(
                    new ClientCertificate(
                        ended.id(),
                        ended.crossId(),
                        ended.applicationId(),
                        ended.name(),
                        ended.startsAt(),
                        ended.endsAt(),
                        ended.createdAt(),
                        ended.updatedAt(),
                        ended.certificate(),
                        ended.certificateExpiration(),
                        ended.subject(),
                        ended.issuer(),
                        ended.fingerprint(),
                        ended.environmentId(),
                        ClientCertificateStatus.ACTIVE_WITH_END
                    ),
                    cert("active", "consumer_alpha", days(-10), null, READABLE_PEM)
                )
            );

            assertThat(service.certificatesOf(APPLICATION_ID, "consumer_alpha")).hasSize(1);
        }

        @Test
        void should_show_the_stored_expiry_of_a_certificate_that_cannot_be_read() {
            clientCertificateCrudService.initWith(List.of(x509(cert("unreadable", "consumer_alpha", days(-10), null), days(30))));

            assertThat(service.certificatesOf(APPLICATION_ID, "consumer_alpha"))
                .singleElement()
                .satisfies(certificate -> {
                    assertThat(certificate.notBefore()).isNull();
                    assertThat(certificate.notAfter()).isEqualTo(days(30));
                });
        }
    }

    @Nested
    class WriteRace {

        private final List<Runnable> onCertificateWrite = new ArrayList<>();
        private final ClientCertificateCrudServiceInMemory certificates = new ClientCertificateCrudServiceInMemory() {
            @Override
            public ClientCertificate create(String applicationId, ClientCertificate certificate) {
                var created = super.create(applicationId, certificate);
                onCertificateWrite.forEach(Runnable::run);
                return created;
            }
        };
        private FederatedMtlsCertificateRulesDomainServiceImpl rules;
        private ClientCertificateDomainServiceImpl certificateWrites;

        @BeforeEach
        void setUp() {
            rules = new FederatedMtlsCertificateRulesDomainServiceImpl(
                planCrudService,
                subscriptionQueryService,
                certificates,
                cnReservationDomainService,
                permissionDomainService,
                applicationCrudService,
                environmentCrudService,
                apiCrudService,
                integrationCrudService
            );
            certificateWrites = new ClientCertificateDomainServiceImpl(certificates, mock(MtlsSubscriptionSyncDomainService.class), rules);
            certificates.initWith(List.of(cert("c1", "consumer_alpha", null, null)));
            givenSubscriptions();
        }

        @Test
        void should_undo_a_certificate_write_when_the_subscription_is_stored_between_its_check_and_its_write() {
            onCertificateWrite.add(() ->
                givenSubscriptions(subscription(FEDERATED_MTLS_PLAN, SubscriptionEntity.Status.PENDING, "consumer_alpha"))
            );

            assertThatThrownBy(() -> certificateWrites.create(APPLICATION_ID, cert(null, "consumer-beta", null, null), null))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("consumer-beta");
            assertThat(certificates.storage()).extracting(ClientCertificate::subject).containsExactly("CN=consumer_alpha,O=Example");
        }

        @Test
        void should_refuse_the_subscribe_when_a_certificate_is_written_between_its_check_and_its_write() {
            assertThat(rules.checkSubscribe(FEDERATED_MTLS_PLAN, APPLICATION_ID, CALLER)).contains("consumer_alpha");
            // The certificate write sees no subscription yet, so it passes and is stored.
            certificateWrites.create(APPLICATION_ID, cert(null, "consumer-beta", null, null), null);
            givenSubscriptions(subscription(FEDERATED_MTLS_PLAN, SubscriptionEntity.Status.PENDING, "consumer_alpha"));

            assertThatThrownBy(() -> rules.checkSubscribe(FEDERATED_MTLS_PLAN, APPLICATION_ID, CALLER)).isInstanceOf(
                ValidationDomainException.class
            );
        }
    }

    /**
     * Renewing the certificate with the same CN on an application with an accepted federated mTLS subscription: the new
     * certificate is stored and the subscription is left as it is, so nothing re-opens its approval.
     */
    @Nested
    class SameCommonNameRenewal {

        private static final String RENEWED_PEM = "renewed-pem";

        private final ClientCertificateCrudServiceInMemory certificates = new ClientCertificateCrudServiceInMemory();
        private final SubscriptionCrudServiceInMemory subscriptions = new SubscriptionCrudServiceInMemory();
        private final SubscriptionEntity accepted = subscription(FEDERATED_MTLS_PLAN, SubscriptionEntity.Status.ACCEPTED, "consumer_alpha")
            .toBuilder()
            .metadata(Map.of("registrationId", "gravitee-mtls-app-id", "identityConfirmed", "true"))
            .build();
        private FederatedMtlsCertificateRulesDomainServiceImpl rules;
        private MtlsSubscriptionSyncDomainServiceImpl subscriptionSync;

        @BeforeEach
        void setUp() {
            rules = new FederatedMtlsCertificateRulesDomainServiceImpl(
                planCrudService,
                subscriptionQueryService,
                certificates,
                cnReservationDomainService,
                permissionDomainService,
                applicationCrudService,
                environmentCrudService,
                apiCrudService,
                integrationCrudService
            );
            subscriptionSync = new MtlsSubscriptionSyncDomainServiceImpl(subscriptionQueryService, subscriptions, certificates);
            certificates.initWith(
                List.of(cert("c1", "consumer_alpha", null, null, MtlsSubscriptionSyncDomainServiceImplTest.PEM_CERTIFICATE_1))
            );
            subscriptions.initWith(List.of(accepted));
            givenSubscriptions(accepted);
        }

        @Test
        void should_store_the_renewal_and_leave_the_subscription_as_it_is_through_the_certificate_service() {
            var certificateWrites = new ClientCertificateDomainServiceImpl(certificates, subscriptionSync, rules);

            certificateWrites.create(
                APPLICATION_ID,
                cert(null, "consumer_alpha", null, null, MtlsSubscriptionSyncDomainServiceImplTest.PEM_CERTIFICATE_2),
                null
            );
            certificateWrites.delete(APPLICATION_ID, "c1");

            assertThat(certificates.storage())
                .singleElement()
                .satisfies(renewed -> {
                    assertThat(renewed.id()).isNotEqualTo("c1");
                    assertThat(renewed.subject()).isEqualTo("CN=consumer_alpha,O=Example");
                });
            assertUntouched(subscriptions.get(accepted.getId()));
        }

        @Test
        void should_store_the_renewal_and_leave_the_subscription_as_it_is_through_the_application_settings() {
            var validation = mock(ClientCertificateValidationDomainService.class);
            when(validation.validate(any())).thenAnswer(invocation ->
                new ClientCertificateValidationDomainService.CertificateInfo(
                    days(365),
                    "CN=consumer_alpha,O=Example",
                    "CN=Example CA",
                    "fp-" + invocation.getArgument(0)
                )
            );
            when(validation.validateForCreation(any(), any(), any())).thenAnswer(invocation ->
                validation.validate(invocation.<ClientCertificate>getArgument(0).certificate())
            );
            var applicationService = new ApplicationServiceImpl();
            ReflectionTestUtils.setField(applicationService, "clientCertificateCrudService", certificates);
            ReflectionTestUtils.setField(applicationService, "clientCertificateValidationDomainService", validation);
            ReflectionTestUtils.setField(applicationService, "federatedMtlsCertificateRulesDomainService", rules);
            ReflectionTestUtils.setField(applicationService, "applicationCertificatesUpdateDomainService", subscriptionSync);
            var settings = new ApplicationSettings();
            settings.setApp(new SimpleApplicationSettings());
            settings.setTls(TlsSettings.builder().clientCertificate(RENEWED_PEM).build());
            var update = new UpdateApplicationEntity();
            update.setName("application");
            update.setSettings(settings);

            applicationService.syncClientCertificates(new ExecutionContext("DEFAULT", "DEFAULT"), APPLICATION_ID, update);

            assertThat(certificates.storage())
                .singleElement()
                .satisfies(renewed -> {
                    assertThat(renewed.fingerprint()).isEqualTo("fp-" + RENEWED_PEM);
                    assertThat(renewed.subject()).isEqualTo("CN=consumer_alpha,O=Example");
                });
            assertUntouched(subscriptions.get(accepted.getId()));
        }

        private void assertUntouched(SubscriptionEntity stored) {
            assertThat(stored.getStatus()).isEqualTo(SubscriptionEntity.Status.ACCEPTED);
            assertThat(stored.getFederatedMtlsCommonName()).isEqualTo("consumer_alpha");
            assertThat(stored.getMetadata()).isEqualTo(Map.of("registrationId", "gravitee-mtls-app-id", "identityConfirmed", "true"));
        }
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
        return cert(id, cn, startsAt, endsAt, "pem");
    }

    private static ClientCertificate cert(String id, String cn, Date startsAt, Date endsAt, String pem) {
        return new ClientCertificate(
            id,
            null,
            APPLICATION_ID,
            id,
            startsAt,
            endsAt,
            Date.from(NOW.minus(1, ChronoUnit.DAYS)),
            null,
            pem,
            null,
            "CN=" + cn + ",O=Example",
            "CN=Example CA",
            "fp-" + id,
            "env",
            ClientCertificateStatus.computeStatus(startsAt, endsAt, NOW)
        );
    }
}
