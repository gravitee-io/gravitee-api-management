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
package io.gravitee.rest.api.service.spring;

import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.rest.api.service.impl.ScheduledCommandsRefresherServiceImpl;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

class CommandRefresherConfigurationTest {

    /**
     * The run of the commands every node must process and the lane of the approval commands are tasks of this
     * scheduler: on a single thread, a flood of approval commands would still hold back the others.
     */
    @Test
    void should_run_every_run_of_the_commands_service_at_the_same_time() throws Exception {
        int runs = ScheduledCommandsRefresherServiceImpl.COMMAND_RUNS;
        var scheduler = (ThreadPoolTaskScheduler) new CommandRefresherConfiguration().commandTaskScheduler();
        scheduler.initialize();
        try {
            var bothRunning = new CountDownLatch(runs);
            Runnable waitForTheOther = () -> {
                bothRunning.countDown();
                try {
                    bothRunning.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            };

            for (int run = 0; run < runs; run++) {
                scheduler.schedule(waitForTheOther, Instant.now());
            }

            assertThat(bothRunning.await(3, TimeUnit.SECONDS)).isTrue();
        } finally {
            scheduler.shutdown();
        }
    }
}
