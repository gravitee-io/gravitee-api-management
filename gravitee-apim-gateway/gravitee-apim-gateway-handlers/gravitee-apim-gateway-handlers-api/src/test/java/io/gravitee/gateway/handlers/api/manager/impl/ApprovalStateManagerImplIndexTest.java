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
package io.gravitee.gateway.handlers.api.manager.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeout;

import io.gravitee.gamma.definition.approval.ApprovalOpenKey;
import io.gravitee.gateway.handlers.api.manager.DeployedApprovalState;
import io.gravitee.gateway.handlers.api.manager.DeployedApprovalState.Grant;
import io.gravitee.gateway.handlers.api.manager.impl.ApprovalStateManagerImpl.Index;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ApprovalStateManagerImplIndexTest {

    private static final long NOW = Instant.parse("2026-11-02T10:00:00Z").toEpochMilli();
    private static final long LATER = NOW + 60_000L;
    private static final long RULE_VERSION = NOW - 3_600_000L;
    private static final String OPEN_KEY = "open-shared";
    private static final String ALIAS = "alias-shared";
    private static final String GRANT_KEY = ApprovalOpenKey.of("env-1", "api-1", "rule-1", "app-1", "sub-1", "digest-1");

    private ApprovalStateManagerImpl manager;

    @BeforeEach
    void setUp() {
        manager = new ApprovalStateManagerImpl(Clock.fixed(Instant.ofEpochMilli(NOW), ZoneOffset.UTC));
    }

    @Test
    void should_find_the_second_state_of_an_open_key_whichever_of_the_two_is_removed_first() {
        manager.deploy(sharing("req-1", 1L, 0L));
        manager.deploy(sharing("req-2", 2L, 0L));

        manager.undeploy("req-2");
        assertThat(manager.byOpenKey(OPEN_KEY)).map(DeployedApprovalState::id).contains("req-1");

        manager.deploy(sharing("req-2", 2L, 0L));
        manager.undeploy("req-1");
        assertThat(manager.byOpenKey(OPEN_KEY)).map(DeployedApprovalState::id).contains("req-2");

        manager.undeploy("req-2");
        assertThat(manager.byOpenKey(OPEN_KEY)).isEmpty();
        assertThat(manager.indexed(Index.OPEN_KEY)).isEmpty();
    }

    @Test
    void should_find_the_remaining_state_of_an_alias_and_of_a_grant_when_another_is_removed() {
        manager.deploy(sharing("req-1", 1L, 0L));
        manager.deploy(sharing("req-2", 2L, 0L));

        manager.undeploy("req-1");

        assertThat(manager.byId(ALIAS)).map(DeployedApprovalState::id).contains("req-2");
        assertThat(manager.activeGrant(GRANT_KEY, RULE_VERSION)).map(DeployedApprovalState::id).contains("req-2");

        manager.undeploy("req-2");

        assertThat(manager.indexed(Index.ALIAS)).isEmpty();
        assertThat(manager.indexed(Index.GRANT)).isEmpty();
    }

    @Test
    void should_index_a_state_deployed_again_once() {
        manager.deploy(sharing("req-1", 1L, 1L));
        manager.deploy(sharing("req-1", 2L, 2L));

        manager.undeploy("req-1");

        assertThat(manager.states()).isZero();
        assertThat(manager.indexed(Index.OPEN_KEY)).isEmpty();
        assertThat(manager.indexed(Index.ALIAS)).isEmpty();
        assertThat(manager.indexed(Index.GRANT)).isEmpty();
    }

    @Test
    void should_not_index_the_keys_of_a_copy_older_than_the_one_held() {
        manager.deploy(sharing("req-1", 2L, 2L));

        manager.deploy(inState("req-1", "open-old", 1L, 1L));

        assertThat(manager.indexed(Index.OPEN_KEY)).containsExactly(OPEN_KEY);
    }

    @Test
    void should_move_a_state_to_its_new_open_key_when_a_newer_copy_changes_it() {
        manager.deploy(sharing("req-1", 1L, 1L));
        manager.deploy(sharing("req-2", 2L, 1L));

        manager.deploy(inState("req-1", "open-other", 3L, 2L));

        assertThat(manager.byOpenKey(OPEN_KEY)).map(DeployedApprovalState::id).contains("req-2");
        assertThat(manager.byOpenKey("open-other")).map(DeployedApprovalState::id).contains("req-1");
    }

    @Test
    void should_lose_no_state_when_several_threads_deploy_and_undeploy_states_sharing_every_key_while_others_read() throws Exception {
        int writers = 6;
        int perWriter = 150;
        CountDownLatch start = new CountDownLatch(1);
        AtomicBoolean writing = new AtomicBoolean(true);
        AtomicReference<Throwable> readerFailure = new AtomicReference<>();
        List<Future<?>> readers = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(writers + 2)) {
            for (int r = 0; r < 2; r++) {
                readers.add(
                    pool.submit(() -> {
                        start.await();
                        while (writing.get()) {
                            try {
                                manager.byOpenKey(OPEN_KEY).ifPresent(state -> assertThat(state.openKey()).isEqualTo(OPEN_KEY));
                                manager.byId(ALIAS).ifPresent(state -> assertThat(state.aliasIds()).contains(ALIAS));
                                manager.activeGrant(GRANT_KEY, RULE_VERSION).ifPresent(state -> assertThat(state.grant()).isNotNull());
                            } catch (Throwable t) {
                                readerFailure.compareAndSet(null, t);
                                return null;
                            }
                        }
                        return null;
                    })
                );
            }
            List<Future<?>> deployers = new ArrayList<>();
            for (int w = 0; w < writers; w++) {
                int writer = w;
                deployers.add(
                    pool.submit(() -> {
                        start.await();
                        for (int i = 0; i < perWriter; i++) {
                            String id = "req-" + writer + "-" + i;
                            manager.deploy(sharing(id, 1L, 0L));
                            if (i % 2 == 0) {
                                manager.undeploy(id);
                            }
                        }
                        return null;
                    })
                );
            }
            start.countDown();
            for (Future<?> deployer : deployers) {
                deployer.get(30, TimeUnit.SECONDS);
            }
            writing.set(false);
            readers.forEach(ApprovalStateManagerImplIndexTest::getUnchecked);
        }

        assertThat(readerFailure.get()).isNull();
        int remaining = (writers * perWriter) / 2;
        assertThat(manager.states()).isEqualTo(remaining);
        for (int w = 0; w < writers; w++) {
            for (int i = 1; i < perWriter; i += 2) {
                assertThat(manager.byOpenKey(OPEN_KEY)).as("open key with %d states left", manager.states()).isPresent();
                assertThat(manager.byId(ALIAS)).as("alias with %d states left", manager.states()).isPresent();
                assertThat(manager.activeGrant(GRANT_KEY, RULE_VERSION)).as("grant with %d states left", manager.states()).isPresent();
                manager.undeploy("req-" + w + "-" + i);
            }
        }
        assertThat(manager.states()).isZero();
        assertThat(manager.indexed(Index.OPEN_KEY)).isEmpty();
        assertThat(manager.indexed(Index.ALIAS)).isEmpty();
        assertThat(manager.indexed(Index.GRANT)).isEmpty();
    }

    // Every write copies the ids of its key. AIM keeps them few: one id per alias, one open approval plus the conclusions
    // not told yet per open key, one grant per rule version per grant key. 5,000 on one key took about 170 ms when this was
    // written; the bound is far above that so that only a change of complexity fails it.
    @Test
    void should_deploy_and_undeploy_thousands_of_states_sharing_every_key_within_a_generous_time() {
        int sharing = 5_000;

        assertTimeout(Duration.ofSeconds(5), () -> {
            for (int i = 0; i < sharing; i++) {
                manager.deploy(sharing("req-" + i, 1L, 0L));
            }
            assertThat(manager.byOpenKey(OPEN_KEY)).isPresent();
            for (int i = 0; i < sharing; i++) {
                manager.undeploy("req-" + i);
            }
        });

        assertThat(manager.states()).isZero();
        assertThat(manager.indexed(Index.OPEN_KEY)).isEmpty();
        assertThat(manager.indexed(Index.ALIAS)).isEmpty();
        assertThat(manager.indexed(Index.GRANT)).isEmpty();
    }

    private static void getUnchecked(Future<?> task) {
        try {
            task.get(30, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static DeployedApprovalState sharing(String id, long version, long updatedAt) {
        return inState(id, OPEN_KEY, version, updatedAt);
    }

    private static DeployedApprovalState inState(String id, String openKey, long version, long updatedAt) {
        return new DeployedApprovalState(
            id,
            List.of(ALIAS),
            "env-1",
            "api-1",
            "rule-1",
            RULE_VERSION,
            openKey,
            "APPROVED",
            null,
            null,
            new Grant("TIMED", LATER, "app-1", "sub-1", "digest-1"),
            null,
            LATER,
            NOW - 1_000L,
            null,
            updatedAt,
            version
        );
    }
}
