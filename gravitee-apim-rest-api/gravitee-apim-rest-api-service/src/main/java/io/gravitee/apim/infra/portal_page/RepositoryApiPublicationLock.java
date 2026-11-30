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

import io.gravitee.apim.core.portal_page.exception.ApiPublicationInProgressException;
import io.gravitee.apim.core.portal_page.service_provider.ApiPublicationLock;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ResourceLockRepository;
import io.gravitee.repository.management.model.ResourceLock;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import java.time.Duration;
import java.util.Date;
import java.util.UUID;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Supplier;
import lombok.CustomLog;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

/**
 * Shares the lock through the management repository, so that it holds across Management API instances. A change
 * takes milliseconds: the lease only bounds how long a crashed instance keeps the API locked, and a change still
 * running when its lease expires is no longer protected.
 */
@CustomLog
@Service
public class RepositoryApiPublicationLock implements ApiPublicationLock {

    static final Duration LEASE = Duration.ofMinutes(1);
    private static final Duration WAIT = Duration.ofSeconds(10);
    private static final Duration POLL_INTERVAL = Duration.ofMillis(100);

    private final ResourceLockRepository repository;
    private final Duration wait;
    private final Duration pollInterval;

    @Autowired
    public RepositoryApiPublicationLock(@Lazy ResourceLockRepository repository) {
        this(repository, WAIT, POLL_INTERVAL);
    }

    RepositoryApiPublicationLock(ResourceLockRepository repository, Duration wait, Duration pollInterval) {
        this.repository = repository;
        this.wait = wait;
        this.pollInterval = pollInterval;
    }

    @Override
    public <T> T runExclusively(String environmentId, String apiId, Supplier<T> action) {
        var lockId = "api-publication:" + environmentId + ":" + apiId;
        var owner = UUID.randomUUID().toString();
        acquire(lockId, owner, apiId);
        try {
            return action.get();
        } finally {
            release(lockId, owner);
        }
    }

    private void acquire(String lockId, String owner, String apiId) {
        var deadline = System.nanoTime() + wait.toNanos();
        while (!tryAcquire(lockId, owner)) {
            if (System.nanoTime() - deadline >= 0) {
                throw new ApiPublicationInProgressException(apiId);
            }
            // An interrupted thread no longer parks, so it would query the repository without pause until the deadline
            if (Thread.currentThread().isInterrupted()) {
                throw new TechnicalManagementException("Interrupted while waiting for the publication lock of the API [" + apiId + "]");
            }
            LockSupport.parkNanos(pollInterval.toNanos());
        }
    }

    private boolean tryAcquire(String lockId, String owner) {
        var now = TimeProvider.instantNow();
        var lock = ResourceLock.builder().id(lockId).owner(owner).expiresAt(Date.from(now.plus(LEASE))).build();
        try {
            return repository.tryAcquire(lock, Date.from(now));
        } catch (TechnicalException e) {
            throw new TechnicalManagementException("Failed to acquire the lock " + lockId, e);
        }
    }

    private void release(String lockId, String owner) {
        try {
            if (!repository.release(lockId, owner)) {
                log.warn(
                    "The lock {} was no longer held when its change ended: its lease ran out, so another change of the API may have run at the same time",
                    lockId
                );
            }
        } catch (TechnicalException e) {
            // The change itself is done: failing it now would hide its outcome, and the lease frees the lock anyway
            log.warn("Failed to release the lock {}, it frees itself when its lease expires", lockId, e);
        }
    }
}
