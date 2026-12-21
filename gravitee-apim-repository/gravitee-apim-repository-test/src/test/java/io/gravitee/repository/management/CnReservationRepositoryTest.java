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
package io.gravitee.repository.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.model.CnReservation;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class CnReservationRepositoryTest extends AbstractManagementRepositoryTest {

    private static final String ALPHA_ID = "5d1c7f0e-1c3b-4b8e-9a51-0f6e2a7c3d11";
    private static final String HELD_ID = "8a2e4b61-7d90-4f3a-b2c5-6e1d9f8a0b22";
    private static final String OTHER_ORGANIZATION_ID = "c3f9a7d2-5e84-4c16-8b0a-2d7e6f1b9c33";
    private static final String ORGANIZATION = "organization-1";
    private static final Date ALPHA_EXPIRY = new Date(1798761600000L);
    private static final Date ALPHA_UPDATED_AT = new Date(1764633600000L);

    @Override
    protected String getTestCasesPath() {
        return "/data/cnreservation-tests/";
    }

    @Nested
    class Create {

        @Test
        void should_create_a_reservation_with_every_field() throws Exception {
            var reservation = aReservation("organization-3", "Consumer_Gamma", "application-gamma");

            cnReservationRepository.create(reservation);

            assertThat(cnReservationRepository.findById(reservation.getId())).hasValue(reservation);
        }

        @Test
        void should_refuse_a_cn_reserved_in_the_organization_with_another_case_and_keep_the_first() throws Exception {
            var failure = catchThrowable(() ->
                cnReservationRepository.create(aReservation(ORGANIZATION, "CONSUMER_ALPHA", "application-gamma"))
            );

            assertThat(failure).isInstanceOf(TechnicalException.class);
            assertThat(cnReservationRepository.findByOrganizationIdAndCommonName(ORGANIZATION, "consumer_alpha"))
                .get()
                .extracting(CnReservation::getApplicationId)
                .isEqualTo("application-alpha");
        }

        @Test
        void should_let_two_organizations_reserve_the_same_cn() throws Exception {
            cnReservationRepository.create(aReservation("organization-3", "Consumer_Alpha", "application-gamma"));

            assertThat(cnReservationRepository.findByOrganizationIdAndCommonName("organization-3", "Consumer_Alpha"))
                .get()
                .extracting(CnReservation::getApplicationId)
                .isEqualTo("application-gamma");
            assertThat(cnReservationRepository.findById(ALPHA_ID)).isPresent();
            assertThat(cnReservationRepository.findById(OTHER_ORGANIZATION_ID)).isPresent();
        }

        @Test
        void should_let_only_one_of_two_concurrent_takes_of_a_cn_differing_by_case_succeed() throws Exception {
            var executor = Executors.newFixedThreadPool(2);
            try {
                for (int round = 0; round < 10; round++) {
                    var barrier = new CyclicBarrier(2);
                    var first = aReservation("organization-race", "Race_Consumer_" + round, "application-first");
                    var second = aReservation("organization-race", "race_consumer_" + round, "application-second");
                    List<Future<Boolean>> takes = new ArrayList<>();
                    for (var reservation : List.of(first, second)) {
                        takes.add(
                            executor.submit(() -> {
                                barrier.await(10, TimeUnit.SECONDS);
                                try {
                                    cnReservationRepository.create(reservation);
                                    return true;
                                } catch (TechnicalException e) {
                                    return false;
                                }
                            })
                        );
                    }
                    var firstWon = takes.get(0).get(30, TimeUnit.SECONDS);
                    var secondWon = takes.get(1).get(30, TimeUnit.SECONDS);

                    assertThat(firstWon ^ secondWon).as("exactly one take wins in round %s", round).isTrue();
                    assertThat(cnReservationRepository.findByOrganizationIdAndCommonName("organization-race", "RACE_CONSUMER_" + round))
                        .get()
                        .extracting(CnReservation::getApplicationId)
                        .isEqualTo(firstWon ? "application-first" : "application-second");
                }
            } finally {
                executor.shutdownNow();
            }
        }
    }

    @Nested
    class Find {

        @Test
        void should_find_the_reservation_of_an_organization_ignoring_case() throws Exception {
            assertThat(cnReservationRepository.findByOrganizationIdAndCommonName(ORGANIZATION, "consumer_ALPHA")).hasValue(
                CnReservation.builder()
                    .id(ALPHA_ID)
                    .organizationId(ORGANIZATION)
                    .commonName("Consumer_Alpha")
                    .applicationId("application-alpha")
                    .environmentId("DEFAULT")
                    .latestCertificateExpiry(ALPHA_EXPIRY)
                    .sent(true)
                    .createdAt(new Date(1764547200000L))
                    .updatedAt(ALPHA_UPDATED_AT)
                    .build()
            );
        }

        @Test
        void should_find_nothing_for_a_cn_reserved_in_another_organization_only() throws Exception {
            assertThat(cnReservationRepository.findByOrganizationIdAndCommonName("organization-3", "Consumer_Alpha")).isEmpty();
        }

        @Test
        void should_find_the_reservations_of_an_application() throws Exception {
            assertThat(cnReservationRepository.findByApplicationId("application-beta"))
                .extracting(CnReservation::getId)
                .containsExactlyInAnyOrder(HELD_ID, OTHER_ORGANIZATION_ID);
        }

        @Test
        void should_find_the_reservations_of_an_organization() throws Exception {
            assertThat(cnReservationRepository.findByOrganizationId("organization-1"))
                .extracting(CnReservation::getId)
                .containsExactlyInAnyOrder(ALPHA_ID, HELD_ID);
        }
    }

    @Nested
    class ExtendCertificateExpiry {

        @Test
        void should_extend_to_a_later_expiry() throws Exception {
            var later = new Date(ALPHA_EXPIRY.getTime() + 86_400_000L);
            var now = new Date(1764720000000L);

            assertThat(cnReservationRepository.extendCertificateExpiry(ALPHA_ID, later, now)).isTrue();

            var stored = cnReservationRepository.findById(ALPHA_ID).orElseThrow();
            assertThat(stored.getLatestCertificateExpiry()).isEqualTo(later);
            assertThat(stored.getUpdatedAt()).isEqualTo(now);
        }

        @Test
        void should_never_lower_the_expiry() throws Exception {
            var earlier = new Date(ALPHA_EXPIRY.getTime() - 86_400_000L);

            assertThat(cnReservationRepository.extendCertificateExpiry(ALPHA_ID, earlier, new Date())).isFalse();

            var stored = cnReservationRepository.findById(ALPHA_ID).orElseThrow();
            assertThat(stored.getLatestCertificateExpiry()).isEqualTo(ALPHA_EXPIRY);
            assertThat(stored.getUpdatedAt()).isEqualTo(ALPHA_UPDATED_AT);
        }

        @Test
        void should_set_the_first_expiry() throws Exception {
            assertThat(cnReservationRepository.extendCertificateExpiry(HELD_ID, ALPHA_EXPIRY, new Date())).isTrue();

            assertThat(cnReservationRepository.findById(HELD_ID).orElseThrow().getLatestCertificateExpiry()).isEqualTo(ALPHA_EXPIRY);
        }
    }

    @Nested
    class MarkSent {

        @Test
        void should_mark_an_unsent_reservation_as_sent() throws Exception {
            assertThat(cnReservationRepository.markSent(HELD_ID, new Date())).isTrue();

            assertThat(cnReservationRepository.findById(HELD_ID).orElseThrow().isSent()).isTrue();
        }

        @Test
        void should_leave_a_sent_reservation_unchanged() throws Exception {
            assertThat(cnReservationRepository.markSent(ALPHA_ID, new Date())).isFalse();

            assertThat(cnReservationRepository.findById(ALPHA_ID).orElseThrow().getUpdatedAt()).isEqualTo(ALPHA_UPDATED_AT);
        }
    }

    @Nested
    class MarkUnsentIfUnchanged {

        @Test
        void should_mark_a_reservation_unchanged_since_it_was_read_as_not_sent() throws Exception {
            var read = cnReservationRepository.findById(ALPHA_ID).orElseThrow();

            var markedAt = new Date(1764720600000L);

            assertThat(cnReservationRepository.markUnsentIfUnchanged(ALPHA_ID, read.getUpdatedAt(), markedAt)).isTrue();

            var marked = cnReservationRepository.findById(ALPHA_ID).orElseThrow();
            assertThat(marked.isSent()).isFalse();
            assertThat(marked.getUpdatedAt()).isEqualTo(markedAt);
        }

        @Test
        void should_make_a_conditional_write_read_before_the_mark_fail() throws Exception {
            var read = cnReservationRepository.findById(ALPHA_ID).orElseThrow();
            cnReservationRepository.markUnsentIfUnchanged(ALPHA_ID, read.getUpdatedAt(), new Date(1764720600000L));

            assertThat(cnReservationRepository.deleteIfUnchanged(ALPHA_ID, read.getUpdatedAt())).isFalse();
            assertThat(cnReservationRepository.findById(ALPHA_ID)).isPresent();
        }

        @Test
        void should_leave_a_reservation_updated_since_it_was_read_sent() throws Exception {
            var read = cnReservationRepository.findById(ALPHA_ID).orElseThrow();
            cnReservationRepository.markApprovalInFlight(ALPHA_ID, new Date(1764720300000L), new Date(1764720000000L));

            assertThat(cnReservationRepository.markUnsentIfUnchanged(ALPHA_ID, read.getUpdatedAt(), new Date(1764720600000L))).isFalse();

            assertThat(cnReservationRepository.findById(ALPHA_ID).orElseThrow().isSent()).isTrue();
        }
    }

    @Nested
    class DeleteIfUnchanged {

        @Test
        void should_delete_a_reservation_unchanged_since_it_was_read() throws Exception {
            var read = cnReservationRepository.findById(ALPHA_ID).orElseThrow();

            assertThat(cnReservationRepository.deleteIfUnchanged(ALPHA_ID, read.getUpdatedAt())).isTrue();

            assertThat(cnReservationRepository.findById(ALPHA_ID)).isEmpty();
        }

        @Test
        void should_keep_a_reservation_updated_since_it_was_read() throws Exception {
            var read = cnReservationRepository.findById(ALPHA_ID).orElseThrow();
            cnReservationRepository.extendCertificateExpiry(ALPHA_ID, new Date(ALPHA_EXPIRY.getTime() + 1000L), new Date(1764720000000L));

            assertThat(cnReservationRepository.deleteIfUnchanged(ALPHA_ID, read.getUpdatedAt())).isFalse();

            assertThat(cnReservationRepository.findById(ALPHA_ID)).isPresent();
        }
    }

    @Nested
    class ApprovalInFlight {

        private static final Date UNTIL = new Date(1764720300000L);
        private static final Date MARKED_AT = new Date(1764720000000L);

        @Test
        void should_record_an_approval_in_flight_and_update_the_reservation() throws Exception {
            assertThat(cnReservationRepository.markApprovalInFlight(ALPHA_ID, UNTIL, MARKED_AT)).isTrue();

            var marked = cnReservationRepository.findById(ALPHA_ID).orElseThrow();
            assertThat(marked.getApprovalInFlightUntil()).isEqualTo(UNTIL);
            assertThat(marked.getUpdatedAt()).isEqualTo(MARKED_AT);
        }

        @Test
        void should_make_a_conditional_delete_read_before_the_mark_fail() throws Exception {
            var read = cnReservationRepository.findById(ALPHA_ID).orElseThrow();
            cnReservationRepository.markApprovalInFlight(ALPHA_ID, UNTIL, MARKED_AT);

            assertThat(cnReservationRepository.deleteIfUnchanged(ALPHA_ID, read.getUpdatedAt())).isFalse();

            assertThat(cnReservationRepository.findById(ALPHA_ID)).isPresent();
        }

        @Test
        void should_not_mark_an_unknown_reservation() throws Exception {
            assertThat(cnReservationRepository.markApprovalInFlight("unknown", UNTIL, MARKED_AT)).isFalse();
        }

        @Test
        void should_end_the_approval_in_flight() throws Exception {
            cnReservationRepository.markApprovalInFlight(ALPHA_ID, UNTIL, MARKED_AT);

            assertThat(cnReservationRepository.clearApprovalInFlight(ALPHA_ID)).isTrue();

            assertThat(cnReservationRepository.findById(ALPHA_ID).orElseThrow().getApprovalInFlightUntil()).isNull();
        }

        @Test
        void should_stay_in_flight_until_every_approval_in_flight_ends() throws Exception {
            var later = new Date(UNTIL.getTime() + 10_000L);
            cnReservationRepository.markApprovalInFlight(ALPHA_ID, UNTIL, MARKED_AT);
            cnReservationRepository.markApprovalInFlight(ALPHA_ID, later, new Date(MARKED_AT.getTime() + 10_000L));

            assertThat(cnReservationRepository.clearApprovalInFlight(ALPHA_ID)).isTrue();
            assertThat(cnReservationRepository.findById(ALPHA_ID).orElseThrow().getApprovalInFlightUntil()).isEqualTo(later);

            assertThat(cnReservationRepository.clearApprovalInFlight(ALPHA_ID)).isTrue();
            assertThat(cnReservationRepository.findById(ALPHA_ID).orElseThrow().getApprovalInFlightUntil()).isNull();
        }

        @Test
        void should_keep_the_latest_end_when_an_approval_with_an_earlier_end_starts() throws Exception {
            var later = new Date(UNTIL.getTime() + 10_000L);
            cnReservationRepository.markApprovalInFlight(ALPHA_ID, later, MARKED_AT);

            cnReservationRepository.markApprovalInFlight(ALPHA_ID, UNTIL, new Date(MARKED_AT.getTime() + 10_000L));

            assertThat(cnReservationRepository.findById(ALPHA_ID).orElseThrow().getApprovalInFlightUntil()).isEqualTo(later);
        }

        @Test
        void should_count_again_from_one_once_the_approvals_in_flight_expired() throws Exception {
            cnReservationRepository.markApprovalInFlight(ALPHA_ID, UNTIL, MARKED_AT);
            var afterExpiry = new Date(UNTIL.getTime() + 1_000L);
            cnReservationRepository.markApprovalInFlight(ALPHA_ID, new Date(afterExpiry.getTime() + 300_000L), afterExpiry);

            assertThat(cnReservationRepository.clearApprovalInFlight(ALPHA_ID)).isTrue();

            assertThat(cnReservationRepository.findById(ALPHA_ID).orElseThrow().getApprovalInFlightUntil()).isNull();
        }

        @Test
        void should_not_end_an_approval_of_a_reservation_not_in_flight() throws Exception {
            assertThat(cnReservationRepository.clearApprovalInFlight(ALPHA_ID)).isFalse();
        }
    }

    @Nested
    class DeleteIfUnsent {

        @Test
        void should_delete_an_unsent_reservation() throws Exception {
            assertThat(cnReservationRepository.deleteIfUnsent(HELD_ID)).isTrue();

            assertThat(cnReservationRepository.findById(HELD_ID)).isEmpty();
        }

        @Test
        void should_keep_a_sent_reservation() throws Exception {
            assertThat(cnReservationRepository.deleteIfUnsent(ALPHA_ID)).isFalse();

            assertThat(cnReservationRepository.findById(ALPHA_ID)).isPresent();
        }
    }

    @Test
    void should_find_all_reservations() throws Exception {
        assertThat(cnReservationRepository.findAll()).hasSize(3);
    }

    @Test
    void should_update_a_reservation() throws Exception {
        var reservation = cnReservationRepository.findById(HELD_ID).orElseThrow();

        var updated = cnReservationRepository.update(reservation.toBuilder().sent(true).updatedAt(new Date(1767225600000L)).build());

        assertThat(updated.isSent()).isTrue();
        assertThat(cnReservationRepository.findById(HELD_ID)).hasValueSatisfying(stored -> {
            assertThat(stored.isSent()).isTrue();
            assertThat(stored.getUpdatedAt()).isEqualTo(new Date(1767225600000L));
        });
    }

    @Test
    void should_refuse_to_update_an_unknown_reservation() {
        var unknown = aReservation("org-1", "consumer_unknown", "application-alpha");

        assertThatThrownBy(() -> cnReservationRepository.update(unknown)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void should_delete_a_reservation() throws Exception {
        cnReservationRepository.delete(ALPHA_ID);

        assertThat(cnReservationRepository.findById(ALPHA_ID)).isEmpty();
    }

    private static CnReservation aReservation(String organizationId, String commonName, String applicationId) {
        return CnReservation.builder()
            .id(UUID.randomUUID().toString())
            .organizationId(organizationId)
            .commonName(commonName)
            .applicationId(applicationId)
            .environmentId("DEFAULT")
            .latestCertificateExpiry(new Date(1798761600000L))
            .sent(true)
            .createdAt(new Date(1764547200000L))
            .updatedAt(new Date(1764547200000L))
            .build();
    }
}
