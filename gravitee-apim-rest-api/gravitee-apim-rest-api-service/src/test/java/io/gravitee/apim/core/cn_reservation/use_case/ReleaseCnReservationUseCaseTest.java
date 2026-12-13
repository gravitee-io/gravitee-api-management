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
package io.gravitee.apim.core.cn_reservation.use_case;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import fixtures.core.model.IntegrationFixture;
import inmemory.ApplicationCrudServiceInMemory;
import inmemory.AuditCrudServiceInMemory;
import inmemory.CnReservationCrudServiceInMemory;
import inmemory.IntegrationCrudServiceInMemory;
import inmemory.UserCrudServiceInMemory;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditEntity;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.cn_reservation.domain_service.CnReservationDomainService;
import io.gravitee.apim.core.cn_reservation.model.CnReservation;
import io.gravitee.apim.core.cn_reservation.query_service.CnApprovalInFlightQueryService;
import io.gravitee.apim.core.exception.NotAllowedDomainException;
import io.gravitee.apim.core.exception.NotFoundDomainException;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.integration.exception.IntegrationNotFoundException;
import io.gravitee.apim.core.integration.model.Integration;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.apim.core.permission.domain_service.PermissionDomainService;
import io.gravitee.apim.infra.json.jackson.JacksonJsonDiffProcessor;
import io.gravitee.rest.api.model.BaseApplicationEntity;
import java.util.Date;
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

@ExtendWith(MockitoExtension.class)
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ReleaseCnReservationUseCaseTest {

    private static final String ORGANIZATION_ID = "DEFAULT";
    private static final String ENVIRONMENT_ID = "my-env";
    private static final String USER_ID = "admin-user";
    private static final String SOLACE_ORGANIZATION = "solace-organization-1";
    private static final String INTEGRATION_ID = "integration-id";
    private static final String HOLDER_ID = "holder-app";
    private static final Date EXPIRY = new Date(1798761600000L);
    private static final AuditInfo AUDIT_INFO = AuditInfo.builder()
        .organizationId(ORGANIZATION_ID)
        .environmentId(ENVIRONMENT_ID)
        .actor(AuditActor.builder().userId(USER_ID).build())
        .build();

    private final IntegrationCrudServiceInMemory integrationCrudService = new IntegrationCrudServiceInMemory();
    private final CnReservationCrudServiceInMemory cnReservationCrudService = new CnReservationCrudServiceInMemory();
    private final ApplicationCrudServiceInMemory applicationCrudService = new ApplicationCrudServiceInMemory();
    private final AuditCrudServiceInMemory auditCrudService = new AuditCrudServiceInMemory();

    @Mock
    private CnReservationDomainService cnReservationDomainService;

    @Mock
    private CnApprovalInFlightQueryService cnApprovalInFlightQueryService;

    @Mock
    private PermissionDomainService permissionDomainService;

    private ReleaseCnReservationUseCase useCase;

    @BeforeEach
    void setUp() {
        useCase = newUseCase(cnReservationCrudService);
        integrationCrudService.initWith(List.of(integrationWithOrganization(SOLACE_ORGANIZATION)));
        applicationCrudService.initWith(
            List.of(BaseApplicationEntity.builder().id(HOLDER_ID).name("Holder App").environmentId(ENVIRONMENT_ID).build())
        );
        cnReservationCrudService.initWith(List.of(aReservation()));
        lenient().when(permissionDomainService.isAdmin(ORGANIZATION_ID, ENVIRONMENT_ID, USER_ID)).thenReturn(true);
        lenient().when(cnReservationDomainService.latestCertificateExpiry(any())).thenReturn(Optional.of(EXPIRY));
    }

    private ReleaseCnReservationUseCase newUseCase(CnReservationCrudServiceInMemory crudService) {
        return new ReleaseCnReservationUseCase(
            integrationCrudService,
            crudService,
            cnReservationDomainService,
            cnApprovalInFlightQueryService,
            permissionDomainService,
            applicationCrudService,
            new AuditDomainService(auditCrudService, new UserCrudServiceInMemory(), new JacksonJsonDiffProcessor())
        );
    }

    @AfterEach
    void tearDown() {
        integrationCrudService.reset();
        cnReservationCrudService.reset();
        applicationCrudService.reset();
        auditCrudService.reset();
    }

    @Nested
    class Refusals {

        @Test
        void should_refuse_an_integration_of_another_environment() {
            integrationCrudService.initWith(List.of(integrationWithOrganization(SOLACE_ORGANIZATION).withEnvironmentId("other-env")));

            assertThatThrownBy(() -> useCase.execute(input(true))).isInstanceOf(IntegrationNotFoundException.class);
            assertThat(cnReservationCrudService.storage()).hasSize(1);
        }

        @Test
        void should_refuse_a_caller_who_is_not_environment_admin() {
            when(permissionDomainService.isAdmin(ORGANIZATION_ID, ENVIRONMENT_ID, USER_ID)).thenReturn(false);

            assertThatThrownBy(() -> useCase.execute(input(true))).isInstanceOf(NotAllowedDomainException.class);
            assertThat(cnReservationCrudService.storage()).hasSize(1);
        }

        @Test
        void should_refuse_an_integration_without_recorded_organization() {
            integrationCrudService.initWith(List.of(IntegrationFixture.anApiIntegration().withEnvironmentId(ENVIRONMENT_ID)));

            assertThatThrownBy(() -> useCase.execute(input(true)))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("No Solace organization is recorded");
        }

        @Test
        void should_answer_not_found_for_a_cn_reserved_nowhere_in_the_organization() {
            assertThatThrownBy(() ->
                useCase.execute(new ReleaseCnReservationUseCase.Input(INTEGRATION_ID, "consumer_other", true, AUDIT_INFO))
            ).isInstanceOf(NotFoundDomainException.class);
        }

        @Test
        void should_refuse_the_reservation_of_a_held_approval() {
            cnReservationCrudService.initWith(List.of(aReservation().toBuilder().sent(false).build()));

            assertThatThrownBy(() -> useCase.execute(input(true)))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("held approval");
            assertThat(cnReservationCrudService.storage()).hasSize(1);
        }

        @Test
        void should_refuse_a_holder_of_another_environment() {
            cnReservationCrudService.initWith(List.of(aReservation().toBuilder().environmentId("other-env").build()));

            assertThatThrownBy(() -> useCase.execute(input(true)))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("application of another environment: an admin of that environment can release it");
            assertThat(cnReservationCrudService.storage()).hasSize(1);
        }

        @Test
        void should_refuse_while_the_holder_has_an_accepted_or_paused_subscription_with_the_cn() {
            when(cnReservationDomainService.holderHasLiveSubscription(aReservation())).thenReturn(true);

            assertThatThrownBy(() -> useCase.execute(input(true)))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("accepted or paused federated mTLS subscription");
            assertThat(cnReservationCrudService.storage()).hasSize(1);
        }

        @Test
        void should_refuse_while_an_approval_for_the_cn_is_in_flight() {
            when(cnApprovalInFlightQueryService.isInFlight(SOLACE_ORGANIZATION, "Consumer_Alpha")).thenReturn(true);

            assertThatThrownBy(() -> useCase.execute(input(true)))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("in flight");
            assertThat(cnReservationCrudService.storage()).hasSize(1);
        }

        @Test
        void should_refuse_a_reservation_changed_since_it_was_read() {
            var stale = new CnReservationCrudServiceInMemory() {
                @Override
                public Optional<CnReservation> findByOrganizationIdAndCommonName(String organizationId, String commonName) {
                    return super
                        .findByOrganizationIdAndCommonName(organizationId, commonName)
                        .map(reservation -> reservation.toBuilder().updatedAt(new Date(0)).build());
                }
            };
            stale.initWith(List.of(aReservation()));

            assertThatThrownBy(() -> newUseCase(stale).execute(input(true)))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("changed meanwhile");
            assertThat(stale.storage()).hasSize(1);
            assertThat(auditCrudService.storage()).isEmpty();
        }
    }

    @Test
    void should_answer_the_warning_and_change_nothing_without_acknowledgement() {
        var output = useCase.execute(input(false));

        assertThat(output).isEqualTo(
            new ReleaseCnReservationUseCase.Output(
                false,
                "Consumer_Alpha",
                HOLDER_ID,
                "Holder App",
                EXPIRY,
                "A certificate with this CN that is still valid will get the broker permissions of the next application that uses this CN."
            )
        );
        assertThat(cnReservationCrudService.storage()).hasSize(1);
        assertThat(auditCrudService.storage()).isEmpty();
    }

    @Test
    void should_release_the_cn_ignoring_case_and_audit_the_acknowledgement() {
        var output = useCase.execute(new ReleaseCnReservationUseCase.Input(INTEGRATION_ID, "consumer_ALPHA", true, AUDIT_INFO));

        assertThat(output.released()).isTrue();
        assertThat(cnReservationCrudService.storage()).isEmpty();
        assertThat(auditCrudService.storage())
            .singleElement()
            .satisfies(audit -> {
                assertThat(audit.getEvent()).isEqualTo("CN_RESERVATION_RELEASED");
                assertThat(audit.getReferenceType()).isEqualTo(AuditEntity.AuditReferenceType.ENVIRONMENT);
                assertThat(audit.getReferenceId()).isEqualTo(ENVIRONMENT_ID);
                assertThat(audit.getUser()).isEqualTo(USER_ID);
                assertThat(audit.getProperties()).containsEntry("APPLICATION", HOLDER_ID);
                assertThat(audit.getPatch())
                    .contains("{\"op\":\"add\",\"path\":\"/acknowledged\",\"value\":true}")
                    .contains("{\"op\":\"add\",\"path\":\"/commonName\",\"value\":\"Consumer_Alpha\"}");
            });
    }

    private static ReleaseCnReservationUseCase.Input input(boolean acknowledged) {
        return new ReleaseCnReservationUseCase.Input(INTEGRATION_ID, "Consumer_Alpha", acknowledged, AUDIT_INFO);
    }

    private static CnReservation aReservation() {
        return CnReservation.builder()
            .id("reservation-1")
            .organizationId(SOLACE_ORGANIZATION)
            .commonName("Consumer_Alpha")
            .applicationId(HOLDER_ID)
            .environmentId(ENVIRONMENT_ID)
            .latestCertificateExpiry(EXPIRY)
            .sent(true)
            .createdAt(new Date(1764547200000L))
            .updatedAt(new Date(1764547200000L))
            .build();
    }

    private static Integration.ApiIntegration integrationWithOrganization(String organizationId) {
        return IntegrationFixture.anApiIntegration()
            .withEnvironmentId(ENVIRONMENT_ID)
            .withAgentState(new IntegrationAgentState(Set.of("identity", "mtls"), true, organizationId, organizationId, Map.of()));
    }
}
