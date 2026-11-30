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
package io.gravitee.repository.jdbc.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.model.ResourceLock;
import java.lang.reflect.Field;
import java.util.Date;
import lombok.SneakyThrows;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DeadlockLoserDataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementSetter;
import org.springframework.transaction.PlatformTransactionManager;

class JdbcResourceLockRepositoryTest {

    private static final Date NOW = new Date();
    private static final ResourceLock LOCK = ResourceLock.builder()
        .id("api-publication:env:api")
        .owner("owner")
        .expiresAt(new Date(NOW.getTime() + 60_000))
        .build();

    private final JdbcResourceLockRepository repository = new JdbcResourceLockRepository("", mock(PlatformTransactionManager.class));
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    @SneakyThrows
    void setUp() {
        jdbcTemplate = mock(JdbcTemplate.class);
        Field field = JdbcResourceLockRepository.class.getDeclaredField("jdbcTemplate");
        field.setAccessible(true);
        field.set(repository, jdbcTemplate);
        field.setAccessible(false);
    }

    @Test
    void should_not_acquire_when_the_insert_loses_a_deadlock_to_another_caller() throws TechnicalException {
        when(jdbcTemplate.update(startsWith("INSERT"), any(PreparedStatementSetter.class))).thenThrow(
            new DeadlockLoserDataAccessException("deadlock", null)
        );

        assertThat(repository.tryAcquire(LOCK, NOW)).isFalse();
    }

    @Test
    void should_not_acquire_when_taking_over_an_expired_lease_times_out_on_a_row_lock() throws TechnicalException {
        when(jdbcTemplate.update(startsWith("INSERT"), any(PreparedStatementSetter.class))).thenThrow(new DuplicateKeyException("held"));
        when(jdbcTemplate.update(startsWith("UPDATE"), any(PreparedStatementSetter.class))).thenThrow(
            new CannotAcquireLockException("lock wait timeout")
        );

        assertThat(repository.tryAcquire(LOCK, NOW)).isFalse();
    }

    @Test
    void should_fail_when_the_database_fails_for_another_reason() {
        when(jdbcTemplate.update(startsWith("INSERT"), any(PreparedStatementSetter.class))).thenThrow(new RuntimeException("boom"));

        var ex = catchThrowable(() -> repository.tryAcquire(LOCK, NOW));

        assertThat(ex).isInstanceOf(TechnicalException.class).hasMessageContaining(LOCK.getId()).hasRootCauseMessage("boom");
    }
}
