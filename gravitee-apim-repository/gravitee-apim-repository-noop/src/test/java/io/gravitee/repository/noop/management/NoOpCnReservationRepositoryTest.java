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
package io.gravitee.repository.noop.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.CnReservationRepository;
import io.gravitee.repository.noop.AbstractNoOpRepositoryTest;
import java.util.Date;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class NoOpCnReservationRepositoryTest extends AbstractNoOpRepositoryTest {

    @Autowired
    private CnReservationRepository cut;

    @Test
    void should_find_no_reservation() throws TechnicalException {
        assertThat(cut.findById("reservation-1")).isEmpty();
        assertThat(cut.findAll()).isEmpty();
        assertThat(cut.findByOrganizationIdAndCommonName("organization-1", "consumer_alpha")).isEmpty();
        assertThat(cut.findByApplicationId("application-1")).isEmpty();
    }

    @Test
    void should_change_nothing() throws TechnicalException {
        var now = new Date();
        assertThat(cut.extendCertificateExpiry("reservation-1", now, now)).isFalse();
        assertThat(cut.markSent("reservation-1", now)).isFalse();
        assertThat(cut.deleteIfUnchanged("reservation-1", now)).isFalse();
        assertThat(cut.deleteIfUnsent("reservation-1")).isFalse();
        assertThat(cut.markApprovalInFlight("reservation-1", new Date(), new Date())).isFalse();
        assertThat(cut.clearApprovalInFlight("reservation-1", new Date())).isFalse();
        assertThatCode(() -> cut.deleteByEnvironmentId("environment-1")).doesNotThrowAnyException();
    }
}
