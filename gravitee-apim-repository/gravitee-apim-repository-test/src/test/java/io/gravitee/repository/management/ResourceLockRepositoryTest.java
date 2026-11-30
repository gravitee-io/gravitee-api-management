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

import io.gravitee.repository.management.model.ResourceLock;
import java.util.ArrayList;
import java.util.Date;
import java.util.TimeZone;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

public class ResourceLockRepositoryTest extends AbstractManagementRepositoryTest {

    private static final Date NOW = new Date(1764000000000L);
    private static final Date IN_ONE_MINUTE = new Date(NOW.getTime() + 60_000);

    @Override
    protected String getTestCasesPath() {
        return "/data/resource-lock-tests/";
    }

    @Test
    public void should_acquire_a_free_lock() throws Exception {
        assertThat(resourceLockRepository.tryAcquire(lock("free", "owner-b"), NOW)).isTrue();
    }

    @Test
    public void should_refuse_a_lock_held_by_another_owner_until_it_expires() throws Exception {
        assertThat(resourceLockRepository.tryAcquire(lock("held", "owner-b"), NOW)).isFalse();
    }

    @Test
    public void should_take_over_an_expired_lock() throws Exception {
        assertThat(resourceLockRepository.tryAcquire(lock("expired", "owner-b"), NOW)).isTrue();

        assertThat(resourceLockRepository.tryAcquire(lock("expired", "owner-c"), NOW)).isFalse();
    }

    @Test
    public void should_release_only_a_lock_the_caller_owns() throws Exception {
        assertThat(resourceLockRepository.release("held", "owner-b")).isFalse();

        assertThat(resourceLockRepository.tryAcquire(lock("held", "owner-b"), NOW)).isFalse();
    }

    @Test
    public void should_acquire_again_after_release() throws Exception {
        assertThat(resourceLockRepository.release("held", "owner-a")).isTrue();

        assertThat(resourceLockRepository.tryAcquire(lock("held", "owner-b"), NOW)).isTrue();
    }

    @Test
    public void should_tell_that_a_missing_lock_was_not_held() throws Exception {
        assertThat(resourceLockRepository.release("missing", "owner-a")).isFalse();
    }

    @Test
    public void should_refuse_a_lock_held_by_an_instance_running_in_another_time_zone() throws Exception {
        var defaultZone = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("GMT-10"));
            assertThat(resourceLockRepository.tryAcquire(lock("zoned", "owner-west"), NOW)).isTrue();

            TimeZone.setDefault(TimeZone.getTimeZone("GMT+10"));
            assertThat(resourceLockRepository.tryAcquire(lock("zoned", "owner-east"), NOW)).isFalse();
        } finally {
            TimeZone.setDefault(defaultZone);
        }
    }

    @Test
    public void should_let_a_single_owner_win_when_many_acquire_at_once() throws Exception {
        int contenders = 8;
        var start = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(contenders);
        try {
            var attempts = new ArrayList<Future<Boolean>>();
            for (int i = 0; i < contenders; i++) {
                var owner = "owner-" + i;
                Callable<Boolean> attempt = () -> {
                    start.await();
                    return resourceLockRepository.tryAcquire(lock("contended", owner), NOW);
                };
                attempts.add(executor.submit(attempt));
            }
            start.countDown();

            int winners = 0;
            for (var attempt : attempts) {
                winners += attempt.get() ? 1 : 0;
            }
            assertThat(winners).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
    }

    private static ResourceLock lock(String id, String owner) {
        return ResourceLock.builder().id(id).owner(owner).expiresAt(IN_ONE_MINUTE).build();
    }
}
