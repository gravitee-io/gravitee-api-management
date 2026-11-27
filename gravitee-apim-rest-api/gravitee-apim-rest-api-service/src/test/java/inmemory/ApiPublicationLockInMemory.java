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
package inmemory;

import io.gravitee.apim.core.portal_page.exception.ApiPublicationInProgressException;
import io.gravitee.apim.core.portal_page.service_provider.ApiPublicationLock;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Supplier;

/**
 * Not reentrant, like the lock shared through the repository: a request that runs another one inside its own
 * critical section waits forever, so a competing request is started on its own thread with {@link #startCompeting}.
 */
public class ApiPublicationLockInMemory implements ApiPublicationLock {

    private static final Duration COMPETITOR_START_TIMEOUT = Duration.ofSeconds(5);

    private final Map<String, Semaphore> locks = new ConcurrentHashMap<>();
    private final Set<String> heldElsewhere = ConcurrentHashMap.newKeySet();

    @Override
    public <T> T runExclusively(String environmentId, String apiId, Supplier<T> action) {
        var key = key(environmentId, apiId);
        if (heldElsewhere.contains(key)) {
            throw new ApiPublicationInProgressException(apiId);
        }
        var lock = lockOf(key);
        lock.acquireUninterruptibly();
        try {
            return action.get();
        } finally {
            lock.release();
        }
    }

    /** Another instance holds the lock of the API for longer than a request waits. */
    public void givenHeldElsewhere(String environmentId, String apiId) {
        heldElsewhere.add(key(environmentId, apiId));
    }

    public boolean isHeld(String environmentId, String apiId) {
        return lockOf(key(environmentId, apiId)).availablePermits() == 0;
    }

    /**
     * Starts {@code request} on another thread, as a second request on the same API would arrive, and returns once
     * it waits for the lock of the API, or once it has finished if nothing held the lock.
     */
    public CompletableFuture<Void> startCompeting(String environmentId, String apiId, Runnable request) {
        var lock = lockOf(key(environmentId, apiId));
        var competing = CompletableFuture.runAsync(request);
        var deadline = System.nanoTime() + COMPETITOR_START_TIMEOUT.toNanos();
        while (!lock.hasQueuedThreads() && !competing.isDone()) {
            if (System.nanoTime() > deadline) {
                throw new IllegalStateException("The competing request neither waited for the lock nor finished");
            }
            LockSupport.parkNanos(Duration.ofMillis(1).toNanos());
        }
        return competing;
    }

    private Semaphore lockOf(String key) {
        return locks.computeIfAbsent(key, k -> new Semaphore(1));
    }

    private static String key(String environmentId, String apiId) {
        return environmentId + "/" + apiId;
    }
}
