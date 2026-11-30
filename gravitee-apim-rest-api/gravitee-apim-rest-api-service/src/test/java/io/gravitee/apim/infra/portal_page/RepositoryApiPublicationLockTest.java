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
package io.gravitee.apim.infra.portal_page;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.endsWith;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.gravitee.apim.core.portal_page.exception.ApiPublicationInProgressException;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ResourceLockRepository;
import io.gravitee.repository.management.model.ResourceLock;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;

class RepositoryApiPublicationLockTest {

    private static final Instant NOW = Instant.parse("2026-11-27T10:00:00Z");

    private final ResourceLockRepository repository = mock(ResourceLockRepository.class);

    @BeforeEach
    void freezeTime() {
        TimeProvider.overrideClock(Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @AfterEach
    void resetTime() {
        TimeProvider.reset();
    }

    @Test
    void should_run_the_action_holding_the_lock_and_release_it() throws TechnicalException {
        when(repository.tryAcquire(any(), any())).thenReturn(true);
        var lock = lockWaiting(Duration.ZERO);

        var result = lock.runExclusively("env-1", "api-1", () -> "done");

        assertThat(result).isEqualTo("done");
        var acquired = ArgumentCaptor.forClass(ResourceLock.class);
        var order = inOrder(repository);
        order.verify(repository).tryAcquire(acquired.capture(), any());
        order.verify(repository).release(acquired.getValue().getId(), acquired.getValue().getOwner());
    }

    @Test
    void should_take_a_lease_from_now_on_the_lock_of_the_api() throws TechnicalException {
        when(repository.tryAcquire(any(), any())).thenReturn(true);

        lockWaiting(Duration.ZERO).runExclusively("env-1", "api-1", () -> null);

        var acquired = ArgumentCaptor.forClass(ResourceLock.class);
        var now = ArgumentCaptor.forClass(Date.class);
        verify(repository).tryAcquire(acquired.capture(), now.capture());
        assertThat(now.getValue()).isEqualTo(Date.from(NOW));
        assertThat(acquired.getValue().getExpiresAt()).isEqualTo(Date.from(NOW.plus(RepositoryApiPublicationLock.LEASE)));
        assertThat(acquired.getValue().getOwner()).isNotBlank();
    }

    @Test
    void should_key_the_lock_by_environment_and_api() throws TechnicalException {
        when(repository.tryAcquire(any(), any())).thenReturn(true);
        var lock = lockWaiting(Duration.ZERO);

        lock.runExclusively("env-1", "api-1", () -> null);
        lock.runExclusively("env-1", "api-2", () -> null);
        lock.runExclusively("env-2", "api-1", () -> null);

        var acquired = ArgumentCaptor.forClass(ResourceLock.class);
        verify(repository, times(3)).tryAcquire(acquired.capture(), any());
        assertThat(acquired.getAllValues()).extracting(ResourceLock::getId).doesNotHaveDuplicates();
        assertThat(acquired.getAllValues()).extracting(ResourceLock::getOwner).doesNotHaveDuplicates();
    }

    @Test
    void should_release_the_lock_when_the_action_fails() throws TechnicalException {
        when(repository.tryAcquire(any(), any())).thenReturn(true);
        var failure = new IllegalStateException("write failed");

        assertThatThrownBy(() ->
            lockWaiting(Duration.ZERO).runExclusively("env-1", "api-1", () -> {
                throw failure;
            })
        ).isSameAs(failure);

        var acquired = ArgumentCaptor.forClass(ResourceLock.class);
        verify(repository).tryAcquire(acquired.capture(), any());
        verify(repository).release(acquired.getValue().getId(), acquired.getValue().getOwner());
    }

    @Test
    void should_keep_the_outcome_of_the_action_when_releasing_fails() throws TechnicalException {
        when(repository.tryAcquire(any(), any())).thenReturn(true);
        doThrow(new TechnicalException("unavailable")).when(repository).release(any(), any());

        assertThat(lockWaiting(Duration.ZERO).runExclusively("env-1", "api-1", () -> "done")).isEqualTo("done");
    }

    @Test
    void should_wait_for_the_lock_held_elsewhere_and_then_run() throws TechnicalException {
        when(repository.tryAcquire(any(), any())).thenReturn(false, false, true);
        var ran = new AtomicBoolean();

        lockWaiting(Duration.ofSeconds(5)).runExclusively("env-1", "api-1", () -> ran.getAndSet(true));

        assertThat(ran).isTrue();
        verify(repository, times(3)).tryAcquire(any(), any());
    }

    @Test
    void should_refuse_without_running_the_action_when_the_lock_stays_held() throws TechnicalException {
        when(repository.tryAcquire(any(), any())).thenReturn(false);
        var ran = new AtomicBoolean();

        assertThatThrownBy(() -> lockWaiting(Duration.ZERO).runExclusively("env-1", "api-1", () -> ran.getAndSet(true)))
            .isInstanceOf(ApiPublicationInProgressException.class)
            .hasMessage("Another change to the publication of the API [api-1] is in progress. Retry in a few seconds.");

        assertThat(ran).isFalse();
        verify(repository, never()).release(any(), any());
    }

    @Test
    void should_fail_without_running_the_action_when_the_repository_fails() throws TechnicalException {
        when(repository.tryAcquire(any(), any())).thenThrow(new TechnicalException("unavailable"));
        var ran = new AtomicBoolean();

        assertThatThrownBy(() -> lockWaiting(Duration.ZERO).runExclusively("env-1", "api-1", () -> ran.getAndSet(true)))
            .isInstanceOf(TechnicalManagementException.class)
            .hasRootCauseMessage("unavailable");

        assertThat(ran).isFalse();
    }

    @Test
    void should_stop_waiting_without_running_the_action_when_the_request_is_interrupted() throws TechnicalException {
        when(repository.tryAcquire(any(), any())).thenReturn(false);
        var ran = new AtomicBoolean();
        Thread.currentThread().interrupt();
        try {
            assertThatThrownBy(() -> lockWaiting(Duration.ofSeconds(5)).runExclusively("env-1", "api-1", () -> ran.getAndSet(true)))
                .isInstanceOf(TechnicalManagementException.class)
                .hasMessageContaining("api-1");

            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally {
            Thread.interrupted();
        }
        assertThat(ran).isFalse();
        verify(repository, times(1)).tryAcquire(any(), any());
    }

    @Test
    void should_take_the_locks_of_several_apis_in_a_fixed_order_and_release_them_in_reverse() throws TechnicalException {
        when(repository.tryAcquire(any(), any())).thenReturn(true);

        var result = lockWaiting(Duration.ZERO).runExclusively("env-1", List.of("api-b", "api-a", "api-b"), () -> "done");

        assertThat(result).isEqualTo("done");
        var order = inOrder(repository);
        order.verify(repository).tryAcquire(argThat(lock -> lock.getId().endsWith(":api-a")), any());
        order.verify(repository).tryAcquire(argThat(lock -> lock.getId().endsWith(":api-b")), any());
        order.verify(repository).release(endsWith(":api-b"), any());
        order.verify(repository).release(endsWith(":api-a"), any());
        verify(repository, times(2)).tryAcquire(any(), any());
    }

    @Test
    void should_release_the_locks_already_taken_without_running_the_action_when_another_api_stays_locked() throws TechnicalException {
        when(repository.tryAcquire(any(), any())).thenAnswer(call -> ((ResourceLock) call.getArgument(0)).getId().endsWith(":api-a"));
        var ran = new AtomicBoolean();

        assertThatThrownBy(() ->
            lockWaiting(Duration.ZERO).runExclusively("env-1", List.of("api-a", "api-b"), () -> ran.getAndSet(true))
        ).isInstanceOf(ApiPublicationInProgressException.class);

        assertThat(ran).isFalse();
        verify(repository).release(endsWith(":api-a"), any());
        verify(repository, never()).release(endsWith(":api-b"), any());
    }

    @Test
    void should_keep_the_outcome_and_warn_when_the_lock_was_no_longer_held_at_release() throws TechnicalException {
        when(repository.tryAcquire(any(), any())).thenReturn(true);
        when(repository.release(any(), any())).thenReturn(false);
        var logger = (Logger) LoggerFactory.getLogger(RepositoryApiPublicationLock.class);
        var appender = new ListAppender<ILoggingEvent>();
        appender.start();
        logger.addAppender(appender);
        try {
            assertThat(lockWaiting(Duration.ZERO).runExclusively("env-1", "api-1", () -> "done")).isEqualTo("done");
        } finally {
            logger.detachAppender(appender);
        }

        assertThat(appender.list)
            .filteredOn(event -> event.getLevel() == Level.WARN)
            .singleElement()
            .extracting(ILoggingEvent::getFormattedMessage)
            .asString()
            .contains("api-publication:env-1:api-1");
    }

    private RepositoryApiPublicationLock lockWaiting(Duration wait) {
        return new RepositoryApiPublicationLock(repository, wait, Duration.ofMillis(1));
    }
}
