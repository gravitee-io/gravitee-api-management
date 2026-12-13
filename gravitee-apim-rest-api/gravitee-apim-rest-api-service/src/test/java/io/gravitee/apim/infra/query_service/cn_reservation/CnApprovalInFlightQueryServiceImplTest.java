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
package io.gravitee.apim.infra.query_service.cn_reservation;

import static org.assertj.core.api.Assertions.assertThat;

import inmemory.CnReservationCrudServiceInMemory;
import io.gravitee.apim.core.cn_reservation.model.CnReservation;
import io.gravitee.common.utils.TimeProvider;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CnApprovalInFlightQueryServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-12-13T12:00:00Z");

    private final CnReservationCrudServiceInMemory cnReservationCrudService = new CnReservationCrudServiceInMemory();
    private final CnApprovalInFlightQueryServiceImpl service = new CnApprovalInFlightQueryServiceImpl(cnReservationCrudService);

    @BeforeEach
    void setUp() {
        TimeProvider.overrideClock(Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @AfterEach
    void tearDown() {
        TimeProvider.overrideClock(Clock.systemDefaultZone());
        cnReservationCrudService.reset();
    }

    @Test
    void should_tell_an_approval_in_flight_on_the_reservation_ignoring_case() {
        givenReservation(Date.from(NOW.plusSeconds(60)));

        assertThat(service.isInFlight("organization-1", "CONSUMER_ALPHA")).isTrue();
    }

    @Test
    void should_ignore_an_approval_past_its_time_bound() {
        givenReservation(Date.from(NOW));

        assertThat(service.isInFlight("organization-1", "consumer_alpha")).isFalse();
    }

    @Test
    void should_have_no_approval_in_flight_without_mark() {
        givenReservation(null);

        assertThat(service.isInFlight("organization-1", "consumer_alpha")).isFalse();
    }

    @Test
    void should_have_no_approval_in_flight_without_reservation() {
        assertThat(service.isInFlight("organization-1", "consumer_alpha")).isFalse();
    }

    private void givenReservation(Date approvalInFlightUntil) {
        cnReservationCrudService.initWith(
            List.of(
                CnReservation.builder()
                    .id("reservation-1")
                    .organizationId("organization-1")
                    .commonName("consumer_alpha")
                    .applicationId("app-1")
                    .environmentId("env-1")
                    .sent(true)
                    .approvalInFlightUntil(approvalInFlightUntil)
                    .build()
            )
        );
    }
}
