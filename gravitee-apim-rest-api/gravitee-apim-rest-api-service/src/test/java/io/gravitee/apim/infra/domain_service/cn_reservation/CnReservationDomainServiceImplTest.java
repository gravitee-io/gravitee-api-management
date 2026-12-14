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
package io.gravitee.apim.infra.domain_service.cn_reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.groups.Tuple.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;

import fixtures.core.model.ApiFixtures;
import fixtures.core.model.IntegrationFixture;
import fixtures.core.model.PlanFixtures;
import fixtures.core.model.SubscriptionFixtures;
import inmemory.ApiCrudServiceInMemory;
import inmemory.ClientCertificateCrudServiceInMemory;
import inmemory.CnReservationCrudServiceInMemory;
import inmemory.IntegrationCrudServiceInMemory;
import inmemory.PlanCrudServiceInMemory;
import io.gravitee.apim.core.application_certificate.model.ClientCertificate;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus;
import io.gravitee.apim.core.cn_reservation.exception.CnReservedException;
import io.gravitee.apim.core.cn_reservation.model.CnReservation;
import io.gravitee.apim.core.exception.TechnicalDomainException;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.integration.model.Integration;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.query_service.SubscriptionQueryService;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.definition.model.v4.plan.PlanSecurity;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class CnReservationDomainServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-06-15T12:00:00Z");
    private static final String ORGANIZATION = "organization-1";
    private static final String APPLICATION_ID = "app-alpha";
    private static final String OTHER_APPLICATION_ID = "app-beta";
    private static final String FEDERATED_MTLS_PLAN = "federated-mtls";

    private final CnReservationCrudServiceInMemory cnReservationCrudService = new CnReservationCrudServiceInMemory();
    private final ClientCertificateCrudServiceInMemory clientCertificateCrudService = new ClientCertificateCrudServiceInMemory();
    private final PlanCrudServiceInMemory planCrudService = new PlanCrudServiceInMemory();
    private final ApiCrudServiceInMemory apiCrudService = new ApiCrudServiceInMemory();
    private final IntegrationCrudServiceInMemory integrationCrudService = new IntegrationCrudServiceInMemory();
    private final Set<String> shownInEventPortal = new HashSet<>();
    private final List<SubscriptionEntity> otherApplicationSubscriptions = new ArrayList<>();

    @Mock
    private SubscriptionQueryService subscriptionQueryService;

    private CnReservationDomainServiceImpl service;

    @BeforeEach
    void setUp() {
        TimeProvider.overrideClock(Clock.fixed(NOW, ZoneOffset.UTC));
        apiCrudService.initWith(List.of(ApiFixtures.aFederatedApi()));
        integrationCrudService.initWith(List.of(integrationWithOrganization(ORGANIZATION)));
        planCrudService.initWith(List.of(federatedMtlsPlan(FEDERATED_MTLS_PLAN)));
        lenient()
            .when(subscriptionQueryService.findActiveByApplicationIdAndPlanSecurityTypes(anyString(), any()))
            .thenAnswer(invocation ->
                otherApplicationSubscriptions
                    .stream()
                    .filter(subscription -> subscription.getApplicationId().equals(invocation.getArgument(0)))
                    .toList()
            );
        service = newService(cnReservationCrudService);
    }

    private CnReservationDomainServiceImpl newService(CnReservationCrudServiceInMemory crudService) {
        return new CnReservationDomainServiceImpl(
            crudService,
            clientCertificateCrudService,
            subscriptionQueryService,
            planCrudService,
            apiCrudService,
            integrationCrudService,
            (organizationId, commonName) -> shownInEventPortal.contains(organizationId + "/" + commonName)
        );
    }

    @AfterEach
    void tearDown() {
        TimeProvider.overrideClock(Clock.systemDefaultZone());
        cnReservationCrudService.reset();
        clientCertificateCrudService.reset();
        planCrudService.reset();
        apiCrudService.reset();
        integrationCrudService.reset();
    }

    @Nested
    class OrganizationOf {

        @Test
        void should_answer_the_recorded_organization_of_the_plan_integration() {
            integrationCrudService.initWith(
                List.of(
                    IntegrationFixture.anApiIntegration().withAgentState(
                        new IntegrationAgentState(Set.of("identity", "mtls"), true, ORGANIZATION, "organization-9", Map.of())
                    )
                )
            );

            assertThat(service.organizationOf(planCrudService.getById(FEDERATED_MTLS_PLAN))).contains(ORGANIZATION);
        }

        @Test
        void should_answer_the_organization_of_an_ingested_plan_whose_api_is_only_its_reference() {
            integrationCrudService.initWith(
                List.of(
                    IntegrationFixture.anApiIntegration().withAgentState(
                        new IntegrationAgentState(Set.of("identity", "mtls"), true, ORGANIZATION, ORGANIZATION, Map.of())
                    )
                )
            );
            var ingested = planCrudService.getById(FEDERATED_MTLS_PLAN).toBuilder().apiId(null).build();

            var organization = new ArrayList<Optional<String>>();
            assertThatCode(() -> organization.add(service.organizationOf(ingested))).doesNotThrowAnyException();

            assertThat(organization).containsExactly(Optional.of(ORGANIZATION));
        }

        @Test
        void should_answer_nothing_while_the_integration_has_no_agent_state() {
            integrationCrudService.initWith(List.of(IntegrationFixture.anApiIntegration()));

            assertThat(service.organizationOf(planCrudService.getById(FEDERATED_MTLS_PLAN))).isEmpty();
        }
    }

    @Nested
    class FindHeldByAnotherApplication {

        @Test
        void should_find_the_reservation_of_another_application_ignoring_case() {
            cnReservationCrudService.initWith(List.of(sent("r1", OTHER_APPLICATION_ID, "Consumer_Alpha", days(30))));

            assertThat(service.findHeldByAnotherApplication(ORGANIZATION, APPLICATION_ID, "consumer_alpha"))
                .get()
                .extracting(CnReservation::id)
                .isEqualTo("r1");
        }

        @Test
        void should_never_answer_the_application_own_reservation() {
            cnReservationCrudService.initWith(List.of(sent("r1", APPLICATION_ID, "consumer_alpha", days(30))));

            assertThat(service.findHeldByAnotherApplication(ORGANIZATION, APPLICATION_ID, "consumer_alpha")).isEmpty();
        }

        @Test
        void should_answer_nothing_without_recorded_organization() {
            cnReservationCrudService.initWith(List.of(sent("r1", OTHER_APPLICATION_ID, "consumer_alpha", days(30))));

            assertThat(service.findHeldByAnotherApplication(null, APPLICATION_ID, "consumer_alpha")).isEmpty();
        }

        @Test
        void should_answer_nothing_for_a_reservation_that_no_longer_holds() {
            cnReservationCrudService.initWith(List.of(sent("r1", OTHER_APPLICATION_ID, "consumer_alpha", days(-1))));

            assertThat(service.findHeldByAnotherApplication(ORGANIZATION, APPLICATION_ID, "consumer_alpha")).isEmpty();
        }
    }

    @Nested
    class Holds {

        @Test
        void should_hold_a_held_approval_reservation_whatever_its_dates() {
            assertThat(
                service.holds(sent("r1", OTHER_APPLICATION_ID, "consumer_alpha", days(-1)).toBuilder().sent(false).build())
            ).isTrue();
        }

        @Test
        void should_hold_while_a_kept_certificate_expiry_is_ahead() {
            assertThat(service.holds(sent("r1", OTHER_APPLICATION_ID, "consumer_alpha", days(1)))).isTrue();
        }

        @Test
        void should_hold_while_a_current_certificate_of_the_holder_with_the_cn_is_within_its_validity() {
            clientCertificateCrudService.initWith(List.of(cert("c1", OTHER_APPLICATION_ID, "CONSUMER_ALPHA", days(10))));

            assertThat(service.holds(sent("r1", OTHER_APPLICATION_ID, "consumer_alpha", days(-1)))).isTrue();
        }

        @Test
        void should_hold_while_event_portal_shows_the_cn() {
            shownInEventPortal.add(ORGANIZATION + "/consumer_alpha");

            assertThat(service.holds(sent("r1", OTHER_APPLICATION_ID, "consumer_alpha", days(-1)))).isTrue();
        }

        @ParameterizedTest
        @EnumSource(value = SubscriptionEntity.Status.class, names = { "ACCEPTED", "PAUSED" })
        void should_hold_while_the_holder_has_an_accepted_or_paused_subscription_with_the_cn_in_the_organization(
            SubscriptionEntity.Status status
        ) {
            otherApplicationSubscriptions.add(subscription(OTHER_APPLICATION_ID, status, "CONSUMER_alpha"));

            assertThat(service.holds(sent("r1", OTHER_APPLICATION_ID, "consumer_alpha", days(-1)))).isTrue();
        }

        @Test
        void should_not_hold_for_a_pending_subscription_another_cn_or_another_organization() {
            otherApplicationSubscriptions.add(subscription(OTHER_APPLICATION_ID, SubscriptionEntity.Status.PENDING, "consumer_alpha"));
            otherApplicationSubscriptions.add(subscription(OTHER_APPLICATION_ID, SubscriptionEntity.Status.ACCEPTED, "consumer_other"));
            var reservation = sent("r1", OTHER_APPLICATION_ID, "consumer_alpha", days(-1));

            assertThat(service.holds(reservation)).isFalse();
            assertThat(
                service.holds(reservation.toBuilder().organizationId("organization-2").commonName("consumer_other").build())
            ).isFalse();
        }

        @Test
        void should_not_hold_for_a_subscription_to_a_plan_that_is_not_federated_mtls() {
            planCrudService.initWith(List.of(federatedPlan("federated-api-key-plan", "api-key")));
            otherApplicationSubscriptions.add(
                subscription(OTHER_APPLICATION_ID, SubscriptionEntity.Status.ACCEPTED, "consumer_alpha")
                    .toBuilder()
                    .planId("federated-api-key-plan")
                    .build()
            );

            assertThat(service.holds(sent("r1", OTHER_APPLICATION_ID, "consumer_alpha", days(-1)))).isFalse();
        }
    }

    @Nested
    class Reserve {

        @Test
        void should_take_a_free_cn_with_the_latest_expiry_of_the_application_certificates() {
            clientCertificateCrudService.initWith(
                List.of(cert("c1", APPLICATION_ID, "consumer_alpha", days(10)), cert("c2", APPLICATION_ID, "consumer_alpha", days(40)))
            );

            var reserved = service.reserve(ORGANIZATION, APPLICATION_ID, "DEFAULT", "consumer_alpha");
            var reservation = reserved.reservation();

            assertThat(reserved.created()).isTrue();
            assertThat(reserved.heldBefore()).isFalse();
            assertThat(cnReservationCrudService.storage()).containsExactly(reservation);
            assertThat(reservation.applicationId()).isEqualTo(APPLICATION_ID);
            assertThat(reservation.environmentId()).isEqualTo("DEFAULT");
            assertThat(reservation.latestCertificateExpiry()).isEqualTo(days(40));
            assertThat(reservation.sent()).isTrue();
        }

        @Test
        void should_refuse_a_cn_another_application_holds_with_another_case() {
            cnReservationCrudService.initWith(List.of(sent("r1", OTHER_APPLICATION_ID, "Consumer_Alpha", days(30))));

            assertThatThrownBy(() -> service.reserve(ORGANIZATION, APPLICATION_ID, "DEFAULT", "consumer_alpha"))
                .isInstanceOf(CnReservedException.class)
                .hasMessageContaining("'consumer_alpha' is already used in this Solace organization")
                .hasMessageNotContaining(OTHER_APPLICATION_ID);
            assertThat(cnReservationCrudService.storage()).extracting(CnReservation::applicationId).containsExactly(OTHER_APPLICATION_ID);
        }

        @Test
        void should_take_over_a_reservation_that_no_longer_holds() {
            cnReservationCrudService.initWith(List.of(sent("r1", OTHER_APPLICATION_ID, "consumer_alpha", days(-1))));

            var failure = catchThrowable(() -> service.reserve(ORGANIZATION, APPLICATION_ID, "DEFAULT", "consumer_alpha"));

            assertThat(failure).isNull();
            assertThat(cnReservationCrudService.storage()).extracting(CnReservation::applicationId).containsExactly(APPLICATION_ID);
        }

        @Test
        void should_mark_the_application_held_reservation_as_sent_and_keep_the_latest_expiry() {
            cnReservationCrudService.initWith(
                List.of(sent("r1", APPLICATION_ID, "consumer_alpha", days(5)).toBuilder().sent(false).build())
            );
            clientCertificateCrudService.initWith(List.of(cert("c1", APPLICATION_ID, "consumer_alpha", days(40))));

            var reserved = service.reserve(ORGANIZATION, APPLICATION_ID, "DEFAULT", "consumer_alpha");
            var reservation = reserved.reservation();

            assertThat(reserved.created()).isFalse();
            assertThat(reserved.heldBefore()).isTrue();
            assertThat(reservation.id()).isEqualTo("r1");
            assertThat(reservation.sent()).isTrue();
            assertThat(reservation.latestCertificateExpiry()).isEqualTo(days(40));
        }

        @Test
        void should_not_tell_a_held_reservation_when_the_application_reservation_was_sent() {
            cnReservationCrudService.initWith(List.of(sent("r1", APPLICATION_ID, "consumer_alpha", days(5))));

            var reserved = service.reserve(ORGANIZATION, APPLICATION_ID, "DEFAULT", "consumer_alpha");

            assertThat(reserved.created()).isFalse();
            assertThat(reserved.heldBefore()).isFalse();
        }

        @Test
        void should_refuse_without_recorded_organization() {
            assertThatThrownBy(() -> service.reserve(null, APPLICATION_ID, "DEFAULT", "consumer_alpha")).isInstanceOf(
                ValidationDomainException.class
            );
            assertThat(cnReservationCrudService.storage()).isEmpty();
        }

        @Test
        void should_refuse_when_another_application_took_the_cn_between_the_read_and_the_insert() {
            var racing = new CnReservationCrudServiceInMemory() {
                @Override
                public CnReservation create(CnReservation reservation) {
                    super.create(sent("r-other", OTHER_APPLICATION_ID, reservation.commonName(), days(30)));
                    return super.create(reservation);
                }
            };

            assertThatThrownBy(() -> newService(racing).reserve(ORGANIZATION, APPLICATION_ID, "DEFAULT", "consumer_alpha")).isInstanceOf(
                CnReservedException.class
            );
            assertThat(racing.storage()).extracting(CnReservation::applicationId).containsExactly(OTHER_APPLICATION_ID);
        }

        @Test
        void should_rethrow_a_storage_failure_that_stored_nothing() {
            var failing = new CnReservationCrudServiceInMemory() {
                @Override
                public CnReservation create(CnReservation reservation) {
                    throw new TechnicalDomainException("storage down");
                }
            };

            assertThatThrownBy(() -> newService(failing).reserve(ORGANIZATION, APPLICATION_ID, "DEFAULT", "consumer_alpha"))
                .isInstanceOf(TechnicalDomainException.class)
                .hasMessage("storage down");
        }
    }

    @Nested
    class ReserveHeld {

        @Test
        void should_take_a_free_cn_without_marking_it_sent() {
            var reservation = service.reserveHeld(ORGANIZATION, APPLICATION_ID, "DEFAULT", "consumer_alpha");

            assertThat(reservation.sent()).isFalse();
            assertThat(cnReservationCrudService.storage()).containsExactly(reservation);
        }

        @Test
        void should_keep_the_application_sent_reservation_as_it_is() {
            var sent = sent("r1", APPLICATION_ID, "consumer_alpha", days(5));
            cnReservationCrudService.initWith(List.of(sent));

            assertThat(service.reserveHeld(ORGANIZATION, APPLICATION_ID, "DEFAULT", "consumer_alpha")).isEqualTo(sent);
            assertThat(cnReservationCrudService.storage()).containsExactly(sent);
        }
    }

    @Nested
    class EndHeld {

        @Test
        void should_end_the_application_reservation_never_sent() {
            cnReservationCrudService.initWith(List.of(sent("r1", APPLICATION_ID, "consumer_alpha", null).toBuilder().sent(false).build()));

            service.endHeld(ORGANIZATION, APPLICATION_ID, "CONSUMER_ALPHA");

            assertThat(cnReservationCrudService.storage()).isEmpty();
        }

        @Test
        void should_keep_a_sent_reservation_and_another_application_reservation() {
            var sent = sent("r1", APPLICATION_ID, "consumer_alpha", days(5));
            var otherHeld = sent("r2", OTHER_APPLICATION_ID, "consumer_beta", null).toBuilder().sent(false).build();
            cnReservationCrudService.initWith(List.of(sent, otherHeld));

            service.endHeld(ORGANIZATION, APPLICATION_ID, "consumer_alpha");
            service.endHeld(ORGANIZATION, APPLICATION_ID, "consumer_beta");

            assertThat(cnReservationCrudService.storage()).containsExactly(sent, otherHeld);
        }
    }

    @Nested
    class RecordCertificates {

        @Test
        void should_extend_the_application_reservations_with_the_same_cn_only() {
            var alpha = sent("r1", APPLICATION_ID, "Consumer_Alpha", days(5));
            var beta = sent("r2", APPLICATION_ID, "consumer_beta", days(5));
            var other = sent("r3", OTHER_APPLICATION_ID, "consumer_alpha", days(5)).toBuilder().organizationId("organization-2").build();
            cnReservationCrudService.initWith(List.of(alpha, beta, other));

            service.recordCertificates(APPLICATION_ID, List.of(cert("c1", APPLICATION_ID, "consumer_alpha", days(90))));

            assertThat(cnReservationCrudService.storage())
                .extracting(CnReservation::id, CnReservation::latestCertificateExpiry)
                .containsExactly(tuple("r1", days(90)), tuple("r2", days(5)), tuple("r3", days(5)));
        }

        @Test
        void should_leave_the_reservations_unchanged_for_a_certificate_without_expiry() {
            var reservation = sent("r1", APPLICATION_ID, "consumer_alpha", null);
            cnReservationCrudService.initWith(List.of(reservation));

            service.recordCertificates(APPLICATION_ID, List.of(cert("c1", APPLICATION_ID, "consumer_alpha", null)));

            assertThat(cnReservationCrudService.storage()).containsExactly(reservation);
        }

        @Test
        void should_never_lower_a_kept_expiry() {
            cnReservationCrudService.initWith(List.of(sent("r1", APPLICATION_ID, "consumer_alpha", days(90))));

            service.recordCertificates(APPLICATION_ID, List.of(cert("c1", APPLICATION_ID, "consumer_alpha", days(10))));

            assertThat(cnReservationCrudService.storage().getFirst().latestCertificateExpiry()).isEqualTo(days(90));
        }
    }

    @Test
    void should_ignore_the_holder_certificates_with_another_cn() {
        clientCertificateCrudService.initWith(
            List.of(
                cert("c1", OTHER_APPLICATION_ID, "consumer_beta", days(90)),
                cert("c2", OTHER_APPLICATION_ID, "consumer_alpha", days(-5))
            )
        );
        var reservation = sent("r1", OTHER_APPLICATION_ID, "consumer_alpha", days(-1));

        assertThat(service.latestCertificateExpiry(reservation)).contains(days(-1));
        assertThat(service.holds(reservation)).isFalse();
    }

    @Test
    void should_answer_the_latest_of_the_kept_and_the_current_certificate_expiries() {
        clientCertificateCrudService.initWith(List.of(cert("c1", OTHER_APPLICATION_ID, "consumer_alpha", days(10))));

        assertThat(service.latestCertificateExpiry(sent("r1", OTHER_APPLICATION_ID, "consumer_alpha", days(30)))).contains(days(30));
        assertThat(service.latestCertificateExpiry(sent("r1", OTHER_APPLICATION_ID, "consumer_alpha", days(3)))).contains(days(10));
    }

    private static CnReservation sent(String id, String applicationId, String commonName, Date expiry) {
        return CnReservation.builder()
            .id(id)
            .organizationId(ORGANIZATION)
            .commonName(commonName)
            .applicationId(applicationId)
            .environmentId("DEFAULT")
            .latestCertificateExpiry(expiry)
            .sent(true)
            .createdAt(days(-10))
            .updatedAt(days(-10))
            .build();
    }

    private static SubscriptionEntity subscription(String applicationId, SubscriptionEntity.Status status, String commonName) {
        return SubscriptionFixtures.aSubscription()
            .toBuilder()
            .applicationId(applicationId)
            .planId(FEDERATED_MTLS_PLAN)
            .status(status)
            .federatedMtlsCommonName(commonName)
            .build();
    }

    private static Plan federatedMtlsPlan(String id) {
        return federatedPlan(id, "mtls");
    }

    private static Plan federatedPlan(String id, String securityType) {
        var definition = fixtures.definition.PlanFixtures.aFederatedPlan()
            .toBuilder()
            .id(id)
            .security(PlanSecurity.builder().type(securityType).build())
            .build();
        return PlanFixtures.aFederatedPlan().toBuilder().id(id).federatedPlanDefinition(definition).build();
    }

    private static Integration.ApiIntegration integrationWithOrganization(String organizationId) {
        return IntegrationFixture.anApiIntegration().withAgentState(
            new IntegrationAgentState(Set.of("identity", "mtls"), true, organizationId, organizationId, Map.of())
        );
    }

    private static Date days(int days) {
        return Date.from(NOW.plus(days, ChronoUnit.DAYS));
    }

    private static ClientCertificate cert(String id, String applicationId, String cn, Date x509Expiry) {
        return new ClientCertificate(
            id,
            null,
            applicationId,
            id,
            null,
            null,
            Date.from(NOW.minus(1, ChronoUnit.DAYS)),
            null,
            "pem",
            x509Expiry,
            "CN=" + cn + ",O=Example",
            "CN=Example CA",
            "fp-" + id,
            "env",
            ClientCertificateStatus.ACTIVE
        );
    }
}
