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
package io.gravitee.gateway.reactive.core.tracing;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LiveSessionBodyBudgetTest {

    private static final int ONE_MB = 1024 * 1024;

    @Nested
    class Reservation {

        @Test
        void should_reserve_while_the_bytes_fit_in_the_limit() {
            // Given
            var budget = new LiveSessionBodyBudget(100);

            // When
            boolean first = budget.tryReserve(60);
            boolean second = budget.tryReserve(40);

            // Then
            assertThat(first).isTrue();
            assertThat(second).isTrue();
            assertThat(budget.reserved()).isEqualTo(100);
        }

        @Test
        void should_refuse_a_reservation_beyond_the_limit_and_keep_the_reserved_bytes_unchanged() {
            // Given
            var budget = new LiveSessionBodyBudget(100);
            budget.tryReserve(60);

            // When
            boolean reserved = budget.tryReserve(41);

            // Then
            assertThat(reserved).isFalse();
            assertThat(budget.reserved()).isEqualTo(60);
        }

        @Test
        void should_reserve_again_once_bytes_are_released() {
            // Given
            var budget = new LiveSessionBodyBudget(100);
            budget.tryReserve(60);
            budget.tryReserve(41);

            // When
            budget.release(60);
            boolean reserved = budget.tryReserve(41);

            // Then
            assertThat(reserved).isTrue();
            assertThat(budget.reserved()).isEqualTo(41);
        }

        @Test
        void should_never_exceed_the_limit_under_concurrent_reservations() throws InterruptedException {
            // Given
            var budget = new LiveSessionBodyBudget(1_000);
            var accepted = new AtomicInteger();
            var start = new CountDownLatch(1);
            ExecutorService executor = Executors.newFixedThreadPool(8);

            // When
            for (int i = 0; i < 400; i++) {
                executor.submit(() -> {
                    start.await();
                    if (budget.tryReserve(10)) {
                        accepted.incrementAndGet();
                    }
                    return null;
                });
            }
            start.countDown();
            executor.shutdown();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();

            // Then
            assertThat(accepted.get()).isEqualTo(100);
            assertThat(budget.reserved()).isEqualTo(1_000);
        }
    }

    @Nested
    class FromConfiguration {

        @ParameterizedTest
        @NullSource
        @ValueSource(strings = { "", "  " })
        void should_use_25_megabytes_by_default(final String maxMemory) {
            // When
            var budget = LiveSessionBodyBudget.fromConfiguration(maxMemory, ONE_MB);

            // Then
            assertThat(budget.limit()).isEqualTo(25L * ONE_MB);
        }

        @ParameterizedTest
        @CsvSource({ "' 50MB ', 52428800", "50, 52428800", "2048, 2147483648", "5120, 5368709120", "512KB, 524288", "2GB, 2147483648" })
        void should_use_the_configured_size(final String maxMemory, final long expectedLimit) {
            // When
            var budget = LiveSessionBodyBudget.fromConfiguration(maxMemory, 1024);

            // Then
            assertThat(budget.limit()).isEqualTo(expectedLimit);
        }

        @ParameterizedTest
        @NullSource
        @ValueSource(strings = { "10MB" })
        void should_raise_a_size_below_five_times_the_max_size(final String maxMemory) {
            // Given
            int maxSize = 6 * ONE_MB;

            // When
            var budget = LiveSessionBodyBudget.fromConfiguration(maxMemory, maxSize);

            // Then
            assertThat(budget.limit()).isEqualTo(5L * (maxSize + 1024));
        }

        @Test
        void should_not_raise_the_size_for_the_part_of_a_max_size_no_message_can_hold() {
            // When
            var budget = LiveSessionBodyBudget.fromConfiguration(null, 100 * ONE_MB);

            // Then
            assertThat(budget.limit()).isEqualTo(5L * (8 * ONE_MB + 1024));
        }

        @ParameterizedTest
        @ValueSource(strings = { "0", "0MB", "-5", "-5MB", "1.5MB", "10%", "ten" })
        void should_use_the_default_when_the_configured_size_is_not_a_positive_size(final String maxMemory) {
            // When
            var budget = LiveSessionBodyBudget.fromConfiguration(maxMemory, 1024);

            // Then
            assertThat(budget.limit()).isEqualTo(25L * ONE_MB);
        }
    }
}
