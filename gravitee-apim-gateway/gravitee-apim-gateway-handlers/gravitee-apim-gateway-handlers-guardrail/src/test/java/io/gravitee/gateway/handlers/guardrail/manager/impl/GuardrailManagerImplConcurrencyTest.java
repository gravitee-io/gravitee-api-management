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
package io.gravitee.gateway.handlers.guardrail.manager.impl;

import static io.gravitee.gateway.reactive.reactor.v4.secrets.GuardrailDefinitionSecretRefsFinder.GUARDRAIL_DEFINITION_KIND;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import io.gravitee.common.component.AbstractLifecycleComponent;
import io.gravitee.common.event.EventManager;
import io.gravitee.common.event.impl.EventManagerImpl;
import io.gravitee.definition.model.v4.flow.step.Step;
import io.gravitee.definition.model.v4.guardrail.Guardrail;
import io.gravitee.gateway.api.ExecutionContext;
import io.gravitee.gateway.api.handler.Handler;
import io.gravitee.gateway.handlers.guardrail.ReactableGuardrail;
import io.gravitee.gateway.handlers.guardrail.decision.GuardrailVerdicts;
import io.gravitee.gateway.handlers.guardrail.reactor.GuardrailReactor;
import io.gravitee.gateway.handlers.guardrail.registry.GuardrailRegistry;
import io.gravitee.gateway.reactive.api.context.http.HttpPlainExecutionContext;
import io.gravitee.gateway.reactive.api.policy.base.BasePolicy;
import io.gravitee.gateway.reactive.reactor.v4.reactor.ReactorFactory;
import io.gravitee.gateway.reactive.reactor.v4.reactor.ReactorFactoryManager;
import io.gravitee.gateway.reactor.Reactable;
import io.gravitee.gateway.reactor.handler.Acceptor;
import io.gravitee.gateway.reactor.handler.ReactorEventListener;
import io.gravitee.gateway.reactor.handler.ReactorHandler;
import io.gravitee.gateway.reactor.handler.impl.DefaultReactorHandlerRegistry;
import io.gravitee.node.api.license.LicenseManager;
import io.gravitee.secrets.api.discovery.Definition;
import io.gravitee.secrets.api.discovery.DefinitionMetadata;
import io.gravitee.secrets.api.event.SecretDiscoveryEvent;
import io.gravitee.secrets.api.event.SecretDiscoveryEventType;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.reactivex.rxjava3.core.Completable;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;

/**
 * Random interleavings of the sync deployer, secret changes and the restart threads, with the gateway's event manager and
 * reactor handler registry. Once all is done, each Guardrail runs exactly the revision the manager holds as deployed, and the
 * secrets of each revision are discovered and revoked in pairs. The deployments and undeployments follow a seed; the secret
 * changes and the timing of the threads differ from run to run.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@Timeout(120)
class GuardrailManagerImplConcurrencyTest {

    private static final String ENVIRONMENT_ID = "env";
    private static final int GUARDRAILS = 3;
    private static final int SEEDS = 16;
    private static final int OPERATIONS = 300;
    private static final Duration QUIESCENCE_TIMEOUT = Duration.ofSeconds(10);

    /** Thousands of expected deferrals and failures would flood the test output. */
    private final Logger gatewayLogger = (Logger) LoggerFactory.getLogger("io.gravitee");
    private Level gatewayLevel;

    @BeforeEach
    void silenceGatewayLogs() {
        gatewayLevel = gatewayLogger.getLevel();
        gatewayLogger.setLevel(Level.OFF);
    }

    @AfterEach
    void restoreGatewayLogs() {
        gatewayLogger.setLevel(gatewayLevel);
    }

    @ParameterizedTest(name = "reactors failing to start: {0}")
    @ValueSource(booleans = { false, true })
    void should_run_exactly_the_deployed_revision_of_each_guardrail_whatever_the_interleaving(boolean startFailures) throws Exception {
        for (long seed = 0; seed < SEEDS; seed++) {
            List<String> violations = new Interleaving(startFailures).run(seed);
            assertThat(violations).as("violations with seed %d", seed).isEmpty();
        }
    }

    private static final class Interleaving {

        private final boolean startFailures;
        private final EventManager eventManager = new EventManagerImpl();
        private final GuardrailRegistry guardrailRegistry = new GuardrailRegistry();
        private final DefaultReactorHandlerRegistry reactorHandlerRegistry = new DefaultReactorHandlerRegistry(
            new ReactorFactoryManager(List.<ReactorFactory>of(new FakeGuardrailReactorFactory()))
        );
        private final ExecutorService restartThreads = (ExecutorService) GuardrailManagerImpl.restartExecutor(
            GuardrailManagerImpl.RESTART_THREADS
        );
        /** Tasks handed to the restart threads and not done: once none is left and no caller remains, nothing changes any more. */
        private final AtomicInteger restartsInProgress = new AtomicInteger();
        private final Map<String, AtomicInteger> discoveredSecrets = new ConcurrentHashMap<>();
        private final Set<FakeGuardrailHandler> runningHandlers = ConcurrentHashMap.newKeySet();
        private final Map<String, AtomicInteger> startingHandlers = new ConcurrentHashMap<>();
        private final List<String> violations = new CopyOnWriteArrayList<>();
        private final GuardrailManagerImpl manager;

        private Interleaving(boolean startFailures) throws Exception {
            this.startFailures = startFailures;
            new ReactorEventListener(eventManager, reactorHandlerRegistry).start();
            eventManager.subscribeForEvents(
                event -> {
                    SecretDiscoveryEvent discovery = (SecretDiscoveryEvent) event.content();
                    String secrets = ((Guardrail) discovery.definition()).getId() + "@" + discovery.metadata().revision();
                    AtomicInteger discovered = discoveredSecrets.computeIfAbsent(secrets, k -> new AtomicInteger());
                    int count = event.type() == SecretDiscoveryEventType.DISCOVER
                        ? discovered.incrementAndGet()
                        : discovered.decrementAndGet();
                    if (count < 0) {
                        violations.add("secrets of " + secrets + " revoked without being discovered");
                    }
                },
                SecretDiscoveryEventType.DISCOVER,
                SecretDiscoveryEventType.REVOKE
            );
            Executor countedRestarts = task -> {
                restartsInProgress.incrementAndGet();
                restartThreads.execute(() -> {
                    try {
                        task.run();
                    } finally {
                        restartsInProgress.decrementAndGet();
                    }
                });
            };
            manager = new GuardrailManagerImpl(
                eventManager,
                mock(LicenseManager.class),
                guardrailRegistry,
                new SimpleMeterRegistry(),
                countedRestarts,
                Duration.ofSeconds(30)
            );
        }

        private List<String> run(long seed) throws InterruptedException {
            try {
                String[] lastAsked = synchronizeWhileSecretsChange(new Random(seed));
                awaitQuiescence();
                check(lastAsked);
                return violations;
            } finally {
                restartThreads.shutdownNow();
            }
        }

        /** As the sync deployer does, on a single thread; an interrupted call stands for one that cannot wait. */
        private String[] synchronizeWhileSecretsChange(Random random) throws InterruptedException {
            String[] lastAsked = new String[GUARDRAILS];
            AtomicBoolean stopped = new AtomicBoolean();
            List<Thread> secretRenewals = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                secretRenewals.add(
                    Thread.ofPlatform()
                        .daemon(true)
                        .start(() -> changeSecretsUntil(stopped))
                );
            }
            try {
                for (int operation = 0, revision = 0; operation < OPERATIONS; operation++) {
                    int guardrail = random.nextInt(GUARDRAILS);
                    String id = "guardrail-" + guardrail;
                    if (lastAsked[guardrail] != null && random.nextInt(3) == 0) {
                        manager.unregister(id, ENVIRONMENT_ID);
                        lastAsked[guardrail] = null;
                    } else {
                        revision++;
                        if (random.nextBoolean()) {
                            Thread.currentThread().interrupt();
                        }
                        manager.register(guardrail(id, revision));
                        Thread.interrupted();
                        lastAsked[guardrail] = String.valueOf(revision);
                    }
                    if (random.nextInt(4) == 0) {
                        LockSupport.parkNanos(random.nextLong(500_000));
                    }
                }
            } finally {
                stopped.set(true);
                for (Thread secretRenewal : secretRenewals) {
                    secretRenewal.join();
                }
            }
            return lastAsked;
        }

        private void changeSecretsUntil(AtomicBoolean stopped) {
            while (!stopped.get()) {
                String id = "guardrail-" + ThreadLocalRandom.current().nextInt(GUARDRAILS);
                eventManager.publishEvent(
                    SecretDiscoveryEventType.VALUE_CHANGED,
                    new SecretDiscoveryEvent(ENVIRONMENT_ID, new Definition(GUARDRAIL_DEFINITION_KIND, id), new DefinitionMetadata(null))
                );
                LockSupport.parkNanos(ThreadLocalRandom.current().nextLong(300_000));
            }
        }

        private void awaitQuiescence() throws InterruptedException {
            long deadline = System.nanoTime() + QUIESCENCE_TIMEOUT.toNanos();
            while (restartsInProgress.get() > 0) {
                if (System.nanoTime() - deadline > 0) {
                    violations.add(restartsInProgress.get() + " restart tasks still running after " + QUIESCENCE_TIMEOUT);
                    return;
                }
                TimeUnit.MILLISECONDS.sleep(5);
            }
        }

        private void check(String[] lastAsked) {
            for (int guardrail = 0; guardrail < GUARDRAILS; guardrail++) {
                String id = "guardrail-" + guardrail;
                ReactableGuardrail deployed = manager.get(id, ENVIRONMENT_ID);
                String deployedRevision = deployed == null ? null : deployed.getRevision();
                List<FakeGuardrailHandler> running = runningHandlers
                    .stream()
                    .filter(handler -> handler.reactableGuardrail().getId().equals(id))
                    .toList();
                List<String> runningRevisions = running
                    .stream()
                    .map(handler -> handler.reactableGuardrail().getRevision())
                    .toList();
                GuardrailReactor registered = guardrailRegistry.get(id, ENVIRONMENT_ID);
                boolean handled = reactorHandlerRegistry.contains(guardrail(id, 0));
                if (deployed == null && (!running.isEmpty() || registered != null || handled)) {
                    violations.add(
                        id + " undeployed, but running " + runningRevisions + ", registered " + registered + ", handled " + handled
                    );
                }
                if (deployed != null && (!runningRevisions.equals(List.of(deployedRevision)) || registered != running.get(0) || !handled)) {
                    violations.add(id + " deployed in revision " + deployedRevision + ", but running " + runningRevisions);
                }
                if (!startFailures && !Objects.equals(deployedRevision, lastAsked[guardrail])) {
                    violations.add(id + " deployed in revision " + deployedRevision + " instead of " + lastAsked[guardrail]);
                }
                discoveredSecrets.forEach((secrets, discovered) -> {
                    if (secrets.startsWith(id + "@")) {
                        int expected = secrets.equals(id + "@" + deployedRevision) ? 1 : 0;
                        if (discovered.get() != expected) {
                            violations.add(
                                "secrets of " + secrets + " discovered " + discovered.get() + " times, " + expected + " expected"
                            );
                        }
                    }
                });
            }
        }

        private static ReactableGuardrail guardrail(String id, int revision) {
            return ReactableGuardrail.builder()
                .organizationId("org-id")
                .deployedAt(new Date(1_000_000L + revision))
                .revision(String.valueOf(revision))
                .definition(
                    Guardrail.builder()
                        .id(id)
                        .name(id)
                        .environmentId(ENVIRONMENT_ID)
                        .phase(Guardrail.Phase.REQUEST)
                        .policies(List.of(Step.builder().policy("a-policy").enabled(true).build()))
                        .build()
                )
                .build();
        }

        private final class FakeGuardrailReactorFactory implements ReactorFactory<ReactableGuardrail> {

            @Override
            public boolean support(Class<? extends Reactable> clazz) {
                return ReactableGuardrail.class.isAssignableFrom(clazz);
            }

            @Override
            public boolean canCreate(ReactableGuardrail guardrail) {
                return true;
            }

            @Override
            public ReactorHandler create(ReactableGuardrail guardrail) {
                return new FakeGuardrailHandler(guardrail);
            }
        }

        /** Starts in up to a millisecond; with start failures, fails one start in eight, half of them once registered. */
        private final class FakeGuardrailHandler
            extends AbstractLifecycleComponent<ReactorHandler>
            implements ReactorHandler, GuardrailReactor {

            private final ReactableGuardrail reactableGuardrail;
            private final AtomicInteger stops = new AtomicInteger();

            private FakeGuardrailHandler(ReactableGuardrail reactableGuardrail) {
                this.reactableGuardrail = reactableGuardrail;
            }

            @Override
            protected void doStart() {
                String id = reactableGuardrail.getId();
                AtomicInteger starting = startingHandlers.computeIfAbsent(id, k -> new AtomicInteger());
                if (starting.incrementAndGet() > 1) {
                    violations.add(id + " started by two threads at once");
                }
                try {
                    long end = System.nanoTime() + ThreadLocalRandom.current().nextLong(1_000_000);
                    while (System.nanoTime() < end) {
                        Thread.onSpinWait();
                    }
                    int failure = startFailures ? ThreadLocalRandom.current().nextInt(16) : -1;
                    if (failure == 0) {
                        throw new IllegalStateException("a start failure");
                    }
                    guardrailRegistry.register(this);
                    if (failure == 1) {
                        throw new IllegalStateException("a start failure once registered");
                    }
                    runningHandlers.add(this);
                } finally {
                    starting.decrementAndGet();
                }
            }

            @Override
            public FakeGuardrailHandler stop() throws Exception {
                if (stops.incrementAndGet() > 1) {
                    violations.add(reactableGuardrail.getId() + "@" + reactableGuardrail.getRevision() + " stopped twice");
                }
                super.stop();
                return this;
            }

            @Override
            protected void doStop() {
                guardrailRegistry.unregister(this);
                runningHandlers.remove(this);
            }

            @Override
            public ReactableGuardrail reactableGuardrail() {
                return reactableGuardrail;
            }

            @Override
            public List<Acceptor<?>> acceptors() {
                return List.of();
            }

            @Override
            public void handle(ExecutionContext context, Handler<ExecutionContext> endHandler) {}

            @Override
            public Completable execute(HttpPlainExecutionContext ctx, BasePolicy source, GuardrailVerdicts verdicts) {
                return Completable.complete();
            }
        }
    }
}
