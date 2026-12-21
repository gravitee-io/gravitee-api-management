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
package io.gravitee.apim.infra.crud_service.cn_reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.gravitee.apim.core.cn_reservation.model.CnReservation;
import io.gravitee.apim.core.exception.TechnicalDomainException;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.CnReservationRepository;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class CnReservationCrudServiceImplTest {

    private static final Date EXPIRY = new Date(1798761600000L);
    private static final Date UPDATED_AT = new Date(1764547200000L);

    private CnReservationRepository repository;
    private CnReservationCrudServiceImpl service;

    @BeforeEach
    void setUp() {
        repository = mock(CnReservationRepository.class);
        service = new CnReservationCrudServiceImpl(repository);
    }

    @Nested
    class Mapping {

        @Test
        void should_find_a_reservation_by_organization_and_cn() throws TechnicalException {
            when(repository.findByOrganizationIdAndCommonName("organization-1", "consumer_alpha")).thenReturn(
                Optional.of(aRepoReservation())
            );

            assertThat(service.findByOrganizationIdAndCommonName("organization-1", "consumer_alpha")).contains(aReservation());
        }

        @Test
        void should_find_the_reservations_of_an_application() throws TechnicalException {
            when(repository.findByApplicationId("application-1")).thenReturn(List.of(aRepoReservation()));

            assertThat(service.findByApplicationId("application-1")).containsExactly(aReservation());
        }

        @Test
        void should_find_the_reservations_of_an_organization() throws TechnicalException {
            when(repository.findByOrganizationId("organization-1")).thenReturn(List.of(aRepoReservation()));

            assertThat(service.findByOrganizationId("organization-1")).containsExactly(aReservation());
        }

        @Test
        void should_create_a_reservation() throws TechnicalException {
            when(repository.create(aRepoReservation())).thenReturn(aRepoReservation());

            assertThat(service.create(aReservation())).isEqualTo(aReservation());
        }

        @Test
        void should_forward_the_conditional_writes() throws TechnicalException {
            when(repository.extendCertificateExpiry("reservation-1", EXPIRY, UPDATED_AT)).thenReturn(true);
            when(repository.markSent("reservation-1", UPDATED_AT)).thenReturn(true);
            when(repository.markUnsentIfUnchanged("reservation-1", UPDATED_AT, EXPIRY)).thenReturn(true);
            when(repository.deleteIfUnchanged("reservation-1", UPDATED_AT)).thenReturn(true);
            when(repository.deleteIfUnsent("reservation-1")).thenReturn(true);
            when(repository.markApprovalInFlight("reservation-1", EXPIRY, UPDATED_AT)).thenReturn(true);
            when(repository.clearApprovalInFlight("reservation-1")).thenReturn(true);

            assertThat(service.extendCertificateExpiry("reservation-1", EXPIRY, UPDATED_AT)).isTrue();
            assertThat(service.markSent("reservation-1", UPDATED_AT)).isTrue();
            assertThat(service.markUnsentIfUnchanged("reservation-1", UPDATED_AT, EXPIRY)).isTrue();
            assertThat(service.deleteIfUnchanged("reservation-1", UPDATED_AT)).isTrue();
            assertThat(service.deleteIfUnsent("reservation-1")).isTrue();
            assertThat(service.markApprovalInFlight("reservation-1", EXPIRY, UPDATED_AT)).isTrue();
            assertThat(service.clearApprovalInFlight("reservation-1")).isTrue();
        }
    }

    @Nested
    class Failures {

        @BeforeEach
        void failingRepository() throws TechnicalException {
            var failure = new TechnicalException("down");
            when(repository.findByOrganizationIdAndCommonName(any(), any())).thenThrow(failure);
            when(repository.findByApplicationId(any())).thenThrow(failure);
            when(repository.findByOrganizationId(any())).thenThrow(failure);
            when(repository.create(any())).thenThrow(failure);
            when(repository.extendCertificateExpiry(any(), any(), any())).thenThrow(failure);
            when(repository.markSent(any(), any())).thenThrow(failure);
            when(repository.markUnsentIfUnchanged(any(), any(), any())).thenThrow(failure);
            when(repository.deleteIfUnchanged(any(), any())).thenThrow(failure);
            when(repository.deleteIfUnsent(any())).thenThrow(failure);
            when(repository.markApprovalInFlight(any(), any(), any())).thenThrow(failure);
            when(repository.clearApprovalInFlight(any())).thenThrow(failure);
        }

        @Test
        void should_wrap_every_repository_failure() {
            assertThatThrownBy(() -> service.findByOrganizationIdAndCommonName("organization-1", "consumer_alpha")).isInstanceOf(
                TechnicalDomainException.class
            );
            assertThatThrownBy(() -> service.findByApplicationId("application-1")).isInstanceOf(TechnicalDomainException.class);
            assertThatThrownBy(() -> service.findByOrganizationId("organization-1")).isInstanceOf(TechnicalDomainException.class);
            assertThatThrownBy(() -> service.create(aReservation())).isInstanceOf(TechnicalDomainException.class);
            assertThatThrownBy(() -> service.extendCertificateExpiry("reservation-1", EXPIRY, UPDATED_AT)).isInstanceOf(
                TechnicalDomainException.class
            );
            assertThatThrownBy(() -> service.markSent("reservation-1", UPDATED_AT)).isInstanceOf(TechnicalDomainException.class);
            assertThatThrownBy(() -> service.markUnsentIfUnchanged("reservation-1", UPDATED_AT, EXPIRY)).isInstanceOf(
                TechnicalDomainException.class
            );
            assertThatThrownBy(() -> service.deleteIfUnchanged("reservation-1", UPDATED_AT)).isInstanceOf(TechnicalDomainException.class);
            assertThatThrownBy(() -> service.deleteIfUnsent("reservation-1")).isInstanceOf(TechnicalDomainException.class);
            assertThatThrownBy(() -> service.markApprovalInFlight("reservation-1", EXPIRY, UPDATED_AT)).isInstanceOf(
                TechnicalDomainException.class
            );
            assertThatThrownBy(() -> service.clearApprovalInFlight("reservation-1")).isInstanceOf(TechnicalDomainException.class);
        }
    }

    private static CnReservation aReservation() {
        return CnReservation.builder()
            .id("reservation-1")
            .organizationId("organization-1")
            .commonName("Consumer_Alpha")
            .applicationId("application-1")
            .environmentId("environment-1")
            .latestCertificateExpiry(EXPIRY)
            .sent(true)
            .createdAt(UPDATED_AT)
            .updatedAt(UPDATED_AT)
            .approvalInFlightUntil(EXPIRY)
            .build();
    }

    private static io.gravitee.repository.management.model.CnReservation aRepoReservation() {
        return io.gravitee.repository.management.model.CnReservation.builder()
            .id("reservation-1")
            .organizationId("organization-1")
            .commonName("Consumer_Alpha")
            .applicationId("application-1")
            .environmentId("environment-1")
            .latestCertificateExpiry(EXPIRY)
            .sent(true)
            .createdAt(UPDATED_AT)
            .updatedAt(UPDATED_AT)
            .approvalInFlightUntil(EXPIRY)
            .build();
    }
}
