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

import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ResourceLockRepository;
import io.gravitee.repository.management.model.ResourceLock;
import java.sql.Timestamp;
import java.util.Calendar;
import java.util.Date;
import java.util.TimeZone;
import lombok.CustomLog;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@CustomLog
@Repository
public class JdbcResourceLockRepository extends TransactionalRepository implements ResourceLockRepository {

    private final String tableName;

    /** A refused insert must not abort a surrounding transaction (PostgreSQL), so it runs in a savepoint. */
    private final TransactionTemplate savepoint;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    JdbcResourceLockRepository(
        @Value("${management.jdbc.prefix:}") String tablePrefix,
        @Lazy @Autowired @Qualifier("graviteeTransactionManager") PlatformTransactionManager transactionManager
    ) {
        this.tableName = tablePrefix + "resource_locks";
        this.savepoint = new TransactionTemplate(transactionManager);
        this.savepoint.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
    }

    @Override
    public boolean tryAcquire(ResourceLock lock, Date now) throws TechnicalException {
        log.debug("JdbcResourceLockRepository.tryAcquire({})", lock.getId());
        var expiresAt = new Timestamp(lock.getExpiresAt().getTime());
        try {
            try {
                savepoint.executeWithoutResult(status ->
                    jdbcTemplate.update("INSERT INTO " + tableName + " (id, owner_token, expires_at) VALUES (?, ?, ?)", ps -> {
                        ps.setString(1, lock.getId());
                        ps.setString(2, lock.getOwner());
                        ps.setTimestamp(3, expiresAt, utc());
                    })
                );
                return true;
            } catch (DuplicateKeyException exists) {
                // Taken over only if its lease ran out: a single conditional update, so two callers cannot both win
                return (
                    jdbcTemplate.update(
                        "UPDATE " + tableName + " SET owner_token = ?, expires_at = ? WHERE id = ? AND expires_at < ?",
                        ps -> {
                            ps.setString(1, lock.getOwner());
                            ps.setTimestamp(2, expiresAt, utc());
                            ps.setString(3, lock.getId());
                            ps.setTimestamp(4, new Timestamp(now.getTime()), utc());
                        }
                    ) ==
                    1
                );
            }
        } catch (TransientDataAccessException contention) {
            // Callers racing for the same row can deadlock or time out on its row lock (MySQL, MariaDB): another caller
            // holds or takes the lock, so this one waits and tries again like any refused acquisition
            log.debug("Contention while acquiring the lock {}", lock.getId(), contention);
            return false;
        } catch (Exception ex) {
            throw new TechnicalException("Failed to acquire the lock " + lock.getId(), ex);
        }
    }

    /**
     * The lease is compared across instances and the column has no time zone: written and read in UTC, so that instances
     * running in different time zones agree on when it expires.
     */
    private static Calendar utc() {
        return Calendar.getInstance(TimeZone.getTimeZone("UTC"));
    }

    @Override
    public boolean release(String id, String owner) throws TechnicalException {
        log.debug("JdbcResourceLockRepository.release({})", id);
        try {
            return jdbcTemplate.update("DELETE FROM " + tableName + " WHERE id = ? AND owner_token = ?", id, owner) == 1;
        } catch (Exception ex) {
            throw new TechnicalException("Failed to release the lock " + id, ex);
        }
    }
}
