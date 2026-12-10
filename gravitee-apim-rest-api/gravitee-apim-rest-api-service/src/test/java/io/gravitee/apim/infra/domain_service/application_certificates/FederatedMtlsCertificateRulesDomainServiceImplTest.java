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
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;

import fixtures.core.model.PlanFixtures;
import fixtures.core.model.SubscriptionFixtures;
import inmemory.ClientCertificateCrudServiceInMemory;
import inmemory.PlanCrudServiceInMemory;
import io.gravitee.apim.core.application_certificate.domain_service.CnReservationChecker;
import io.gravitee.apim.core.application_certificate.model.ClientCertificate;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus;
import io.gravitee.apim.core.application_certificate.model.FederatedMtlsCertificateFlag;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.query_service.SubscriptionQueryService;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.definition.model.v4.plan.PlanSecurity;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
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

    private final PlanCrudServiceInMemory planCrudService = new PlanCrudServiceInMemory();
    private final ClientCertificateCrudServiceInMemory clientCertificateCrudService = new ClientCertificateCrudServiceInMemory();
    private final Set<String> reservedCommonNames = new HashSet<>();
    private final CnReservationChecker cnReservationChecker = (applicationId, commonName) -> reservedCommonNames.contains(commonName);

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
            cnReservationChecker
        );
    }

    @AfterEach
    void tearDown() {
        TimeProvider.overrideClock(Clock.systemDefaultZone());
        clientCertificateCrudService.reset();
        planCrudService.reset();
    }

    @Nested
    class CheckSubscribe {

        @Test
        void should_accept_an_application_with_one_well_formed_active_cn() {
            clientCertificateCrudService.initWith(List.of(cert("c1", "consumer_alpha", null, null)));

            service.checkSubscribe(FEDERATED_MTLS_PLAN, APPLICATION_ID);
        }

        @Test
        void should_refuse_an_application_without_active_certificate() {
            assertThatThrownBy(() -> service.checkSubscribe(FEDERATED_MTLS_PLAN, APPLICATION_ID))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("an active certificate is required");
        }

        @Test
        void should_refuse_two_active_cns_and_name_them() {
            clientCertificateCrudService.initWith(
                List.of(cert("c1", "consumer_alpha", null, null), cert("c2", "consumer-beta", null, null))
            );

            assertThatThrownBy(() -> service.checkSubscribe(FEDERATED_MTLS_PLAN, APPLICATION_ID))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("one CN")
                .hasMessageContaining("consumer_alpha")
                .hasMessageContaining("consumer-beta");
        }

        @Test
        void should_refuse_a_cn_reserved_by_another_application() {
            clientCertificateCrudService.initWith(List.of(cert("c1", "consumer_alpha", null, null)));
            reservedCommonNames.add("consumer_alpha");

            assertThatThrownBy(() -> service.checkSubscribe(FEDERATED_MTLS_PLAN, APPLICATION_ID))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("'consumer_alpha' is reserved by another application");
        }

        @Test
        void should_not_check_other_plans() {
            service.checkSubscribe(FEDERATED_OAUTH_PLAN, APPLICATION_ID);
            service.checkSubscribe(GATEWAY_MTLS_PLAN, APPLICATION_ID);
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
                givenSubscriptions(subscription(FEDERATED_MTLS_PLAN, status));

                assertThat(service.writeViolations(APPLICATION_ID, List.of(active), List.of(active, otherCn), List.of(otherCn)))
                    .as("subscription %s", status)
                    .singleElement()
                    .asString()
                    .contains("consumer-beta");
            }
        }

        @Test
        void should_bind_the_gateway_mtls_plans_too_while_a_federated_mtls_subscription_exists() {
            givenSubscriptions(
                subscription(GATEWAY_MTLS_PLAN, SubscriptionEntity.Status.ACCEPTED),
                subscription(FEDERATED_MTLS_PLAN, SubscriptionEntity.Status.ACCEPTED)
            );

            assertThat(service.writeViolations(APPLICATION_ID, List.of(active), List.of(active, otherCn), List.of(otherCn))).isNotEmpty();
        }

        @Test
        void should_apply_no_rule_with_only_gateway_mtls_subscriptions() {
            givenSubscriptions(subscription(GATEWAY_MTLS_PLAN, SubscriptionEntity.Status.ACCEPTED));

            assertThat(service.writeViolations(APPLICATION_ID, List.of(active), List.of(active, otherCn), List.of(otherCn))).isEmpty();
        }

        @Test
        void should_apply_no_rule_without_subscription() {
            givenSubscriptions();

            assertThat(service.writeViolations(APPLICATION_ID, List.of(active), List.of(active, otherCn), List.of(otherCn))).isEmpty();
        }

        @Test
        void should_refuse_a_written_cn_reserved_by_another_application() {
            givenSubscriptions(subscription(FEDERATED_MTLS_PLAN, SubscriptionEntity.Status.ACCEPTED));
            reservedCommonNames.add("consumer_alpha");
            var rotated = cert("c3", "consumer_alpha", null, null);

            assertThat(service.writeViolations(APPLICATION_ID, List.of(active), List.of(active, rotated), List.of(rotated)))
                .singleElement()
                .asString()
                .contains("reserved by another application");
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
    }

    private static Date days(int days) {
        return Date.from(NOW.plus(days, ChronoUnit.DAYS));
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
            .when(subscriptionQueryService.findActiveByApplicationIdAndPlanSecurityTypes(eq(APPLICATION_ID), any()))
            .thenReturn(List.of(subscriptions));
    }

    private static SubscriptionEntity subscription(String planId, SubscriptionEntity.Status status) {
        return SubscriptionFixtures.aSubscription().toBuilder().applicationId(APPLICATION_ID).planId(planId).status(status).build();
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
