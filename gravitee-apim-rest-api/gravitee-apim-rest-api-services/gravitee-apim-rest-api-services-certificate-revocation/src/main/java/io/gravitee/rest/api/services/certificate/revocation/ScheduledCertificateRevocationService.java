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

import io.gravitee.apim.core.application_certificate.use_case.NotifyExpiringClientCertificatesUseCase;
import io.gravitee.apim.core.application_certificate.use_case.ProcessPendingCertificateTransitionsUseCase;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.common.service.AbstractService;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import lombok.CustomLog;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.scheduling.support.CronTrigger;

/**
 * @author GraviteeSource Team
 */
@CustomLog
public class ScheduledCertificateRevocationService extends AbstractService implements Runnable {

    private final TaskScheduler scheduler;
    private final String cronTrigger;
    private final boolean enabled;
    private final ProcessPendingCertificateTransitionsUseCase processPendingCertificateTransitionsUseCase;
    private final NotifyExpiringClientCertificatesUseCase notifyExpiringClientCertificatesUseCase;
    private final List<Integer> notificationDays;
    private final AtomicLong counter = new AtomicLong(0);

    /**
     * Added to the time until the next fire so an expiry that lands on that fire is still matched.
     * The stored lead day stops the following run from sending the same reminder.
     */
    static final Duration NOTIFICATION_WINDOW_MARGIN = Duration.ofMinutes(1);

    public ScheduledCertificateRevocationService(
        @Qualifier("certificateRevocationTaskScheduler") TaskScheduler scheduler,
        @Value("${services.certificate-revocation.cron:0 0 0 * * *}") String cronTrigger,
        @Value("${services.certificate-revocation.enabled:true}") boolean enabled,
        @Value("#{'${services.certificate-revocation.pre-expiration-notification-schedule:90,45,30}'.split(',')}") List<
            Integer
        > notificationDays,
        ProcessPendingCertificateTransitionsUseCase processPendingCertificateTransitionsUseCase,
        NotifyExpiringClientCertificatesUseCase notifyExpiringClientCertificatesUseCase
    ) {
        this.scheduler = scheduler;
        this.cronTrigger = cronTrigger;
        this.enabled = enabled;
        this.notificationDays = getCleanedNotificationDays(notificationDays);
        this.processPendingCertificateTransitionsUseCase = processPendingCertificateTransitionsUseCase;
        this.notifyExpiringClientCertificatesUseCase = notifyExpiringClientCertificatesUseCase;
    }

    @Override
    protected String name() {
        return "Certificate Revocation Service";
    }

    @Override
    protected void doStart() throws Exception {
        if (enabled) {
            super.doStart();
            log.info("Certificate Revocation service has been initialized with cron [{}]", cronTrigger);
            try {
                scheduler.schedule(this, new CronTrigger(cronTrigger));
            } catch (IllegalArgumentException e) {
                log.error(
                    "Certificate Revocation service failed to start: invalid cron expression [{}] " +
                        "in property 'services.certificate-revocation.cron'. Service will not run.",
                    cronTrigger
                );
                throw e;
            }
        } else {
            log.warn("Certificate Revocation service has been disabled");
        }
    }

    @Override
    public void run() {
        Instant now = Instant.now();
        log.debug("Certificate revocation #{} started at {}", counter.incrementAndGet(), now);

        try {
            processPendingCertificateTransitionsUseCase.execute(
                new ProcessPendingCertificateTransitionsUseCase.Input(AuditActor.builder().userId("system").build())
            );
        } catch (Exception e) {
            log.error("Error during certificate revocation processing", e);
        }

        try {
            notifyExpiringClientCertificatesUseCase.execute(
                new NotifyExpiringClientCertificatesUseCase.Input(notificationDays, notificationWindow(cronTrigger, now), now)
            );
        } catch (Exception e) {
            log.error("Error during certificate expiry notification", e);
        }

        log.debug("Certificate revocation #{} ended at {}", counter.get(), Instant.now());
    }

    List<Integer> getCleanedNotificationDays(List<Integer> inputDays) {
        int min = 1;
        int max = 366;
        List<Integer> days = inputDays == null ? List.of() : inputDays;

        Predicate<Integer> isDayValid = day -> day != null && min <= day && day <= max;

        List<Integer> invalidValues = days
            .stream()
            .filter(day -> !isDayValid.test(day))
            .collect(Collectors.toList());

        if (!invalidValues.isEmpty()) {
            log.warn(
                "The configuration key `services.certificate-revocation.pre-expiration-notification-schedule` contains some invalid values: {}. Values should be between {} and {} (days).",
                invalidValues.stream().map(String::valueOf).collect(Collectors.joining(", ")),
                min,
                max
            );
        }

        return days.stream().filter(isDayValid).sorted(Comparator.reverseOrder()).collect(Collectors.toList());
    }

    /** Time from this run until the next cron fire. An uneven schedule then covers each part of the day once. */
    static Duration notificationWindow(String cron, Instant now) {
        try {
            CronExpression expression = CronExpression.parse(cron);
            // Cron fields such as day-of-week are not supported by Instant.
            ZonedDateTime zonedNow = now.atZone(ZoneId.systemDefault());
            ZonedDateTime next = expression.next(zonedNow);
            if (next == null) {
                return Duration.ofDays(1);
            }
            Duration untilNext = Duration.between(zonedNow.toInstant(), next.toInstant());
            if (untilNext.isNegative() || untilNext.isZero()) {
                return Duration.ofDays(1);
            }
            return untilNext.plus(NOTIFICATION_WINDOW_MARGIN);
        } catch (IllegalArgumentException e) {
            return Duration.ofDays(1);
        }
    }
}
