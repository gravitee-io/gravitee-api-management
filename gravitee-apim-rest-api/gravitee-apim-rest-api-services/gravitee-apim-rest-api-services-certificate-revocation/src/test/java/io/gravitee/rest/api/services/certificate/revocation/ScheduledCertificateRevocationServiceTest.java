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
package io.gravitee.rest.api.services.certificate.revocation;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import io.gravitee.apim.core.application_certificate.use_case.NotifyExpiringClientCertificatesUseCase;
import io.gravitee.apim.core.application_certificate.use_case.ProcessPendingCertificateTransitionsUseCase;
import io.gravitee.apim.core.audit.model.AuditActor;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.scheduling.support.CronTrigger;

/**
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
class ScheduledCertificateRevocationServiceTest {

    @Mock
    private TaskScheduler scheduler;

    @Mock
    private ProcessPendingCertificateTransitionsUseCase processPendingCertificateTransitionsUseCase;

    @Mock
    private NotifyExpiringClientCertificatesUseCase notifyExpiringClientCertificatesUseCase;

    private static final List<Integer> NOTIFICATION_DAYS = List.of(90, 45, 30);

    private ScheduledCertificateRevocationService service;

    @BeforeEach
    void setUp() {
        service = new ScheduledCertificateRevocationService(
            scheduler,
            "0 0 0 * * *",
            true,
            NOTIFICATION_DAYS,
            processPendingCertificateTransitionsUseCase,
            notifyExpiringClientCertificatesUseCase
        );
    }

    @Test
    void shouldScheduleTaskWhenEnabledAndStarted() throws Exception {
        service.doStart();

        verify(scheduler).schedule(eq(service), any(CronTrigger.class));
    }

    @Test
    void shouldThrowWhenCronExpressionIsInvalid() {
        service = new ScheduledCertificateRevocationService(
            scheduler,
            "not-a-cron",
            true,
            NOTIFICATION_DAYS,
            processPendingCertificateTransitionsUseCase,
            notifyExpiringClientCertificatesUseCase
        );

        assertThrows(IllegalArgumentException.class, () -> service.doStart());

        verify(scheduler, never()).schedule(any(Runnable.class), any(CronTrigger.class));
    }

    @Test
    void shouldNotScheduleTaskWhenDisabled() throws Exception {
        service = new ScheduledCertificateRevocationService(
            scheduler,
            "0 0 0 * * *",
            false,
            NOTIFICATION_DAYS,
            processPendingCertificateTransitionsUseCase,
            notifyExpiringClientCertificatesUseCase
        );

        service.doStart();

        verify(scheduler, never()).schedule(any(Runnable.class), any(CronTrigger.class));
    }

    @Test
    void shouldProcessPendingCertificateTransitions() {
        service.run();

        verify(processPendingCertificateTransitionsUseCase, times(1)).execute(
            new ProcessPendingCertificateTransitionsUseCase.Input(AuditActor.builder().userId("system").build())
        );
        verify(notifyExpiringClientCertificatesUseCase).execute(
            argThat(
                input ->
                    NOTIFICATION_DAYS.equals(input.daysBeforeExpiry()) &&
                    timeUntilNextFire("0 0 0 * * *", input.now()).plus(Duration.ofMinutes(1)).equals(input.window()) &&
                    input.now() != null
            )
        );
    }

    @Test
    void should_size_the_expiry_window_to_one_hour_when_the_cron_is_hourly() {
        service = new ScheduledCertificateRevocationService(
            scheduler,
            "0 0 * * * *",
            true,
            NOTIFICATION_DAYS,
            processPendingCertificateTransitionsUseCase,
            notifyExpiringClientCertificatesUseCase
        );

        service.run();

        verify(notifyExpiringClientCertificatesUseCase).execute(
            argThat(input -> input.window().equals(timeUntilNextFire("0 0 * * * *", input.now()).plus(Duration.ofMinutes(1))))
        );
    }

    @Test
    void should_add_a_one_minute_margin_when_the_hourly_job_fires_on_the_hour() {
        ZonedDateTime onTheHour = ZonedDateTime.of(2026, 6, 15, 3, 0, 0, 0, ZoneId.systemDefault());

        assertEquals(
            Duration.ofHours(1).plus(Duration.ofMinutes(1)),
            ScheduledCertificateRevocationService.notificationWindow("0 0 * * * *", onTheHour.toInstant())
        );
    }

    @Test
    void should_cover_the_time_until_the_next_fire_when_the_cron_is_uneven() {
        Instant now = Instant.parse("2026-06-15T03:00:00Z");
        String cron = "0 0 0,6 * * *";
        Duration untilNext = timeUntilNextFire(cron, now);
        ZonedDateTime next = CronExpression.parse(cron).next(now.atZone(ZoneId.systemDefault()));
        ZonedDateTime afterNext = CronExpression.parse(cron).next(next);
        Duration betweenFollowing = Duration.between(next.toInstant(), afterNext.toInstant());

        assertEquals(untilNext.plus(Duration.ofMinutes(1)), ScheduledCertificateRevocationService.notificationWindow(cron, now));
        assertNotEquals(betweenFollowing, untilNext);
    }

    @Test
    void should_drop_notification_days_outside_one_to_366_and_keep_the_largest_first() {
        service = new ScheduledCertificateRevocationService(
            scheduler,
            "0 0 0 * * *",
            true,
            List.of(0, 90, 400, 30),
            processPendingCertificateTransitionsUseCase,
            notifyExpiringClientCertificatesUseCase
        );

        service.run();

        verify(notifyExpiringClientCertificatesUseCase).execute(argThat(input -> List.of(90, 30).equals(input.daysBeforeExpiry())));
        ZonedDateTime midnight = ZonedDateTime.of(2026, 12, 1, 0, 0, 0, 0, ZoneId.systemDefault());
        assertEquals(
            Duration.ofDays(1).plus(Duration.ofMinutes(1)),
            ScheduledCertificateRevocationService.notificationWindow("0 0 0 * * *", midnight.toInstant())
        );
        assertEquals(Duration.ofDays(1), ScheduledCertificateRevocationService.notificationWindow("not-a-cron", Instant.EPOCH));
    }

    @Test
    void shouldNotThrowWhenUseCaseFails() {
        doThrow(new RuntimeException("DB connection failed")).when(processPendingCertificateTransitionsUseCase).execute(any());

        assertDoesNotThrow(() -> service.run());

        verify(processPendingCertificateTransitionsUseCase, times(1)).execute(any());
        verify(notifyExpiringClientCertificatesUseCase).execute(any());
    }

    @Test
    void should_not_throw_when_the_expiry_notification_fails() {
        doThrow(new RuntimeException("notification failed")).when(notifyExpiringClientCertificatesUseCase).execute(any());

        assertDoesNotThrow(() -> service.run());

        verify(processPendingCertificateTransitionsUseCase).execute(any());
        verify(notifyExpiringClientCertificatesUseCase).execute(any());
    }

    private static Duration timeUntilNextFire(String cron, Instant now) {
        ZonedDateTime next = CronExpression.parse(cron).next(now.atZone(ZoneId.systemDefault()));
        return Duration.between(now, next.toInstant());
    }
}
