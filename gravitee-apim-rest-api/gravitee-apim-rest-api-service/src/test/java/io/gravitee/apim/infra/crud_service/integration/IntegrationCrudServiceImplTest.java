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
package io.gravitee.apim.infra.crud_service.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import fixtures.core.model.IntegrationFixture;
import io.gravitee.apim.core.integration.model.Integration;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.apim.core.integration.model.IntegrationApi;
import io.gravitee.apim.core.integration.model.ProductPlanSetting;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.IntegrationRepository;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import lombok.SneakyThrows;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class IntegrationCrudServiceImplTest {

    private static final Date ISSUE_SINCE = new Date(1700000000000L);

    IntegrationRepository integrationRepository;

    IntegrationCrudServiceImpl service;

    @BeforeEach
    void setUp() {
        integrationRepository = mock(IntegrationRepository.class);
        service = new IntegrationCrudServiceImpl(integrationRepository);
    }

    @AfterEach
    void resetClock() {
        TimeProvider.overrideClock(Clock.systemDefaultZone());
    }

    @Nested
    class Create {

        @Test
        @SneakyThrows
        void should_create_integration() {
            //Given
            Integration integration = IntegrationFixture.anApiIntegration();
            when(integrationRepository.create(any())).thenAnswer(invocation -> invocation.getArgument(0));

            //When
            Integration createdIntegration = service.create(integration);

            //Then
            assertThat(createdIntegration).isEqualTo(integration);
        }

        @Test
        void should_throw_when_technical_exception_occurs() throws TechnicalException {
            // Given
            var integration = IntegrationFixture.anApiIntegration();
            when(integrationRepository.create(any())).thenThrow(TechnicalException.class);

            // When
            Throwable throwable = catchThrowable(() -> service.create(integration));

            // Then
            assertThat(throwable).isInstanceOf(TechnicalManagementException.class).hasMessage("Error when creating Integration: test-name");
        }
    }

    @Nested
    class FindById {

        @Test
        @SneakyThrows
        void should_return_the_found_integration() {
            //Given
            when(integrationRepository.findByIntegrationId(any())).thenAnswer(invocation ->
                Optional.of(fixtures.repository.IntegrationFixture.anIntegration().toBuilder().id(invocation.getArgument(0)).build())
            );

            //When
            var result = service.findById("my-id");

            //Then
            assertThat(result).contains(
                new Integration.ApiIntegration(
                    "my-id",
                    "An integration",
                    "A description",
                    "amazon",
                    "environment-id",
                    Instant.parse("2020-02-03T20:22:02.00Z").atZone(ZoneId.systemDefault()),
                    Instant.parse("2020-02-04T20:22:02.00Z").atZone(ZoneId.systemDefault()),
                    Set.of()
                )
            );
        }

        @Test
        @SneakyThrows
        void should_return_empty_when_not_found() {
            //Given
            when(integrationRepository.findByIntegrationId(any())).thenAnswer(invocation -> Optional.empty());

            //When
            var result = service.findById("my-id");

            //Then
            assertThat(result).isEmpty();
        }

        @Test
        void should_throw_when_technical_exception_occurs() throws TechnicalException {
            // Given
            when(integrationRepository.findByIntegrationId(any())).thenThrow(TechnicalException.class);

            // When
            Throwable throwable = catchThrowable(() -> service.findById("my-id"));

            // Then
            assertThat(throwable)
                .isInstanceOf(TechnicalManagementException.class)
                .hasMessage("An error occurs while trying to find the integration: my-id");
        }
    }

    @Nested
    class Update {

        @Test
        @SneakyThrows
        void should_update_integration() {
            var integration = IntegrationFixture.anApiIntegration();
            integration = IntegrationFixture.withUpdatedAt(integration, "2020-02-04T20:22:02.00Z");
            long create = integration.createdAt().toInstant().toEpochMilli();
            long update = integration.updatedAt().toInstant().toEpochMilli();
            when(integrationRepository.update(any())).thenAnswer(invocation -> invocation.getArgument(0));

            service.update(integration);

            var captor = ArgumentCaptor.forClass(io.gravitee.repository.management.model.Integration.class);
            verify(integrationRepository).update(captor.capture());
            assertThat(captor.getValue())
                .usingRecursiveComparison()
                .isEqualTo(
                    io.gravitee.repository.management.model.Integration.builder()
                        .id("integration-id")
                        .name("test-name")
                        .description("integration-description")
                        .provider("test-provider")
                        .environmentId("my-env")
                        .createdAt(new Date(create))
                        .updatedAt(new Date(update))
                        .build()
                );
        }

        @Test
        @SneakyThrows
        void should_return_the_updated_integration() {
            //Given
            when(integrationRepository.update(any())).thenAnswer(invocation -> invocation.getArgument(0));

            //When
            Integration toUpdate = IntegrationFixture.anApiIntegration();
            Integration updated = service.update(toUpdate);

            //Then
            assertThat(updated).isEqualTo(toUpdate);
        }

        @Test
        void should_throw_when_technical_exception_occurs() throws TechnicalException {
            // Given
            var integration = IntegrationFixture.anApiIntegration();
            when(integrationRepository.update(any())).thenThrow(TechnicalException.class);

            // When
            Throwable throwable = catchThrowable(() -> service.update(integration));

            // Then
            assertThat(throwable)
                .isInstanceOf(TechnicalManagementException.class)
                .hasMessage("An error occurred when updating integration: integration-id");
        }
    }

    @Nested
    class Delete {

        @Test
        void should_delete_an_integration() throws TechnicalException {
            service.delete("integration-id");
            verify(integrationRepository).delete("integration-id");
        }

        @Test
        void should_throw_if_deletion_problem_occurs() throws TechnicalException {
            doThrow(new TechnicalException()).when(integrationRepository).delete("integration-id");
            assertThatThrownBy(() -> service.delete("integration-id"))
                .isInstanceOf(TechnicalManagementException.class)
                .hasMessage("Error when deleting Integration: integration-id");
            verify(integrationRepository).delete("integration-id");
        }
    }

    @Nested
    class UpdateAgentState {

        private static final String INTEGRATION_ID = "integration-id";
        private static final String PRODUCT_P = "evtapiprod-7qx2l";

        @Test
        @SneakyThrows
        void should_apply_the_change_again_to_a_state_another_write_changed_since_the_read() {
            var read = storedState(1, null);
            var changedSinceRead = storedState(
                2,
                Map.of(
                    PRODUCT_P,
                    new io.gravitee.repository.management.model.integration.IntegrationAgentState.ProductPlanSetting(
                        List.of("OAUTH2"),
                        "ATTRIBUTE"
                    )
                )
            );
            when(integrationRepository.findByIntegrationId(INTEGRATION_ID)).thenReturn(
                Optional.of(stored(read)),
                Optional.of(stored(changedSinceRead))
            );
            when(integrationRepository.updateAgentState(eq(INTEGRATION_ID), eq(2L), eq("org-1"), any())).thenReturn(true);
            var written = new AtomicReference<Optional<IntegrationAgentState>>();

            assertThatCode(() ->
                written.set(service.updateAgentState(INTEGRATION_ID, state -> state.connected(Set.of("identity", "mtls"), "org-1")))
            ).doesNotThrowAnyException();

            assertThat(written.get()).hasValueSatisfying(state -> {
                assertThat(state.mtlsSupported()).isTrue();
                assertThat(state.productPlanSettings()).containsOnlyKeys(PRODUCT_P);
            });
            var captor = ArgumentCaptor.forClass(io.gravitee.repository.management.model.integration.IntegrationAgentState.class);
            verify(integrationRepository).updateAgentState(eq(INTEGRATION_ID), eq(2L), eq("org-1"), captor.capture());
            assertThat(captor.getValue().getCapabilities()).containsExactlyInAnyOrder("identity", "mtls");
            assertThat(captor.getValue().getProductPlanSettings()).containsOnlyKeys(PRODUCT_P);
        }

        @Test
        @SneakyThrows
        void should_fail_after_a_bounded_number_of_refused_writes() {
            when(integrationRepository.findByIntegrationId(INTEGRATION_ID)).thenReturn(Optional.of(stored(storedState(1, null))));
            // a sixth attempt would succeed: the service must give up after five
            when(integrationRepository.updateAgentState(any(), anyLong(), any(), any())).thenReturn(
                false,
                false,
                false,
                false,
                false,
                true
            );

            assertThatThrownBy(() ->
                service.updateAgentState(INTEGRATION_ID, state -> state.withStatusSyncFailure("Status sync not started"))
            ).isInstanceOf(IllegalStateException.class);
            verify(integrationRepository, times(5)).updateAgentState(any(), anyLong(), any(), any());
        }

        @Test
        @SneakyThrows
        void should_write_nothing_when_the_change_returns_an_equal_state() {
            when(integrationRepository.findByIntegrationId(INTEGRATION_ID)).thenReturn(Optional.of(stored(storedState(1, null))));
            lenient().when(integrationRepository.updateAgentState(any(), anyLong(), any(), any())).thenReturn(true);

            var result = service.updateAgentState(INTEGRATION_ID, state -> state.withBrokers(null));

            assertThat(result).isPresent();
            verify(integrationRepository, never()).updateAgentState(any(), anyLong(), any(), any());
        }

        @Test
        @SneakyThrows
        void should_write_nothing_when_a_report_repeats_the_stored_brokers_in_another_order_and_settings() {
            var stored = storedState(
                1,
                Map.of(
                    PRODUCT_P,
                    new io.gravitee.repository.management.model.integration.IntegrationAgentState.ProductPlanSetting(
                        List.of("MTLS"),
                        "ATTRIBUTE"
                    )
                )
            )
                .toBuilder()
                .brokers(
                    Map.of(
                        PRODUCT_P,
                        List.of(
                            new io.gravitee.repository.management.model.integration.IntegrationAgentState.Broker(
                                "ms-1",
                                "cs-1",
                                "EXISTS",
                                "ENABLED",
                                "REACHABLE",
                                ISSUE_SINCE,
                                "vpn-1",
                                null,
                                null
                            ),
                            new io.gravitee.repository.management.model.integration.IntegrationAgentState.Broker(
                                "ms-2",
                                "cs-2",
                                "EXISTS",
                                "DISABLED",
                                null,
                                null,
                                null,
                                null,
                                null
                            )
                        )
                    )
                )
                .statusSyncFailure("Status sync not started")
                .couldNotSyncSince(ISSUE_SINCE)
                .build();
            when(integrationRepository.findByIntegrationId(INTEGRATION_ID)).thenReturn(Optional.of(stored(stored)));
            lenient().when(integrationRepository.updateAgentState(any(), anyLong(), any(), any())).thenReturn(true);

            service.updateAgentState(INTEGRATION_ID, state ->
                state
                    .organizationRead("org-1")
                    .withBrokers(
                        Map.of(
                            PRODUCT_P,
                            List.of(
                                new IntegrationAgentState.Broker("ms-2", "cs-2", "EXISTS", "DISABLED", null, null, null),
                                new IntegrationAgentState.Broker("ms-1", "cs-1", "EXISTS", "ENABLED", "REACHABLE", null, null)
                            )
                        )
                    )
                    .withProductPlanSettings(
                        Map.of(
                            PRODUCT_P,
                            new ProductPlanSetting(List.of(IntegrationApi.PlanType.MTLS), ProductPlanSetting.Source.ATTRIBUTE)
                        )
                    )
                    .withStatusSyncFailure("Status sync not started")
            );

            verify(integrationRepository, never()).updateAgentState(any(), anyLong(), any(), any());
        }

        @Test
        @SneakyThrows
        void should_write_and_read_back_a_refused_token() {
            var stored = storedState(1, null).toBuilder().tokenRefused(true).build();
            when(integrationRepository.findByIntegrationId(INTEGRATION_ID))
                .thenReturn(Optional.of(stored(storedState(1, null))))
                .thenReturn(Optional.of(stored(stored)));
            when(integrationRepository.updateAgentState(any(), anyLong(), any(), any())).thenReturn(true);

            service.updateAgentState(INTEGRATION_ID, IntegrationAgentState::tokenRefusedOnOrganizationRead);
            var readBack = new AtomicReference<IntegrationAgentState>();
            service.updateAgentState(INTEGRATION_ID, state -> {
                readBack.set(state);
                return state;
            });

            verify(integrationRepository).updateAgentState(any(), anyLong(), any(), argThat(written -> written.isTokenRefused()));
            assertThat(readBack.get().tokenRefused()).isTrue();
        }

        @Test
        @SneakyThrows
        void should_write_the_brokers_and_the_status_sync_failure() {
            TimeProvider.overrideClock(Clock.fixed(ISSUE_SINCE.toInstant(), ZoneOffset.UTC));
            when(integrationRepository.findByIntegrationId(INTEGRATION_ID)).thenReturn(Optional.of(stored(storedState(1, null))));
            when(integrationRepository.updateAgentState(any(), anyLong(), any(), any())).thenReturn(true);

            service.updateAgentState(INTEGRATION_ID, state ->
                state
                    .withBrokers(
                        Map.of(
                            PRODUCT_P,
                            List.of(new IntegrationAgentState.Broker("ms-1", "cs-1", "EXISTS", "ENABLED", "REACHABLE", null, "vpn-1"))
                        )
                    )
                    .withStatusSyncFailure("Status sync not started")
            );

            var captor = ArgumentCaptor.forClass(io.gravitee.repository.management.model.integration.IntegrationAgentState.class);
            verify(integrationRepository).updateAgentState(eq(INTEGRATION_ID), eq(1L), eq("org-1"), captor.capture());
            assertThat(captor.getValue().getBrokers()).containsExactly(
                Map.entry(
                    PRODUCT_P,
                    List.of(
                        new io.gravitee.repository.management.model.integration.IntegrationAgentState.Broker(
                            "ms-1",
                            "cs-1",
                            "EXISTS",
                            "ENABLED",
                            "REACHABLE",
                            ISSUE_SINCE,
                            "vpn-1",
                            null,
                            null
                        )
                    )
                )
            );
            assertThat(captor.getValue().getStatusSyncFailure()).isEqualTo("Status sync not started");
        }

        @Test
        @SneakyThrows
        void should_write_a_first_state_at_revision_zero_without_organization() {
            when(integrationRepository.findByIntegrationId(INTEGRATION_ID)).thenReturn(Optional.of(stored(null)));
            when(integrationRepository.updateAgentState(any(), anyLong(), any(), any())).thenReturn(true);

            service.updateAgentState(INTEGRATION_ID, state -> state.connected(Set.of("identity"), "org-1"));

            verify(integrationRepository).updateAgentState(eq(INTEGRATION_ID), eq(0L), isNull(), any());
        }

        @Test
        @SneakyThrows
        void should_write_nothing_for_an_a2a_integration() {
            when(integrationRepository.findByIntegrationId(INTEGRATION_ID)).thenReturn(
                Optional.of(stored(null).toBuilder().provider(io.gravitee.repository.management.model.Integration.A2A).build())
            );
            when(integrationRepository.updateAgentState(any(), anyLong(), any(), any())).thenReturn(true);

            assertThat(service.updateAgentState(INTEGRATION_ID, state -> state)).isEmpty();
            verify(integrationRepository, never()).updateAgentState(any(), anyLong(), any(), any());
        }

        @Test
        @SneakyThrows
        void should_write_the_start_of_a_hold_and_keep_it_on_the_next_write() {
            TimeProvider.overrideClock(Clock.fixed(ISSUE_SINCE.toInstant(), ZoneOffset.UTC));
            var held = storedState(1, null).toBuilder().lastOrganizationId(null).heldSince(new Date(1600000000000L)).build();
            when(integrationRepository.findByIntegrationId(INTEGRATION_ID)).thenReturn(
                Optional.of(stored(storedState(1, null))),
                Optional.of(stored(held))
            );
            when(integrationRepository.updateAgentState(any(), anyLong(), any(), any())).thenReturn(true);

            service.updateAgentState(INTEGRATION_ID, state -> state.organizationRead(null));
            service.updateAgentState(INTEGRATION_ID, state -> state.withStatusSyncFailure("Status sync not started"));

            var captor = ArgumentCaptor.forClass(io.gravitee.repository.management.model.integration.IntegrationAgentState.class);
            verify(integrationRepository, times(2)).updateAgentState(eq(INTEGRATION_ID), eq(1L), eq("org-1"), captor.capture());
            assertThat(captor.getAllValues())
                .extracting(
                    io.gravitee.repository.management.model.integration.IntegrationAgentState::getHeldSince,
                    io.gravitee.repository.management.model.integration.IntegrationAgentState::getCouldNotSyncSince
                )
                .containsExactly(tuple(ISSUE_SINCE, null), tuple(new Date(1600000000000L), ISSUE_SINCE));
            TimeProvider.overrideClock(Clock.systemDefaultZone());
        }

        @Test
        @SneakyThrows
        void should_write_nothing_for_an_unknown_integration() {
            when(integrationRepository.findByIntegrationId(INTEGRATION_ID)).thenReturn(Optional.empty());

            assertThat(service.updateAgentState(INTEGRATION_ID, state -> state)).isEmpty();
            verify(integrationRepository, never()).updateAgentState(any(), anyLong(), any(), any());
        }

        private static io.gravitee.repository.management.model.integration.IntegrationAgentState storedState(
            long revision,
            Map<String, io.gravitee.repository.management.model.integration.IntegrationAgentState.ProductPlanSetting> settings
        ) {
            return io.gravitee.repository.management.model.integration.IntegrationAgentState.builder()
                .capabilities(Set.of("identity"))
                .identityReported(true)
                .recordedOrganizationId("org-1")
                .lastOrganizationId("org-1")
                .productPlanSettings(settings)
                .revision(revision)
                .build();
        }

        private static io.gravitee.repository.management.model.Integration stored(
            io.gravitee.repository.management.model.integration.IntegrationAgentState state
        ) {
            return io.gravitee.repository.management.model.Integration.builder()
                .id(INTEGRATION_ID)
                .name("solace")
                .provider("solace")
                .environmentId("my-env")
                .createdAt(new Date())
                .updatedAt(new Date())
                .agentState(state)
                .build();
        }
    }
}
