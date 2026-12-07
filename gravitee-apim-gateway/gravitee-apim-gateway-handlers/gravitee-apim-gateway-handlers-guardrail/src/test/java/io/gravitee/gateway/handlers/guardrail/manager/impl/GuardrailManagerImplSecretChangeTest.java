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
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxy;
import ch.qos.logback.core.read.ListAppender;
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
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.Maybe;
import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.schedulers.Schedulers;
import io.vertx.core.Vertx;
import io.vertx.rxjava3.RxHelper;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.slf4j.LoggerFactory;

/**
 * Restarts of deployed Guardrails on secret changes, with the gateway's event manager, reactor handler registry and Vert.x
 * schedulers. A fake handler stands for the Guardrail reactor plugin: starting, it resolves the secret its revision
 * references and waits for it, as plugins evaluating their configuration do. An in-memory store stands for the secret provider.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@Timeout(60)
class GuardrailManagerImplSecretChangeTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(5);
    private static final Duration RESTART_STALL_WARNING = Duration.ofMillis(300);
    private static final String ENVIRONMENT_ID = "env-a";
    private static final Instant NOW = Instant.now();

    private final EventManager eventManager = new EventManagerImpl();
    private final GuardrailRegistry guardrailRegistry = new GuardrailRegistry();
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final ListAppender<ILoggingEvent> managerLogs = new ListAppender<>();
    private final FakeSecretProvider secretProvider = new FakeSecretProvider();
    private final Map<String, String> secretOfRevision = new ConcurrentHashMap<>();
    private final List<ReactableGuardrail> starts = new CopyOnWriteArrayList<>();
    private final BlockingQueue<ReactableGuardrail> startFailures = new LinkedBlockingQueue<>();
    private final ExecutorService syncDeployer = Executors.newSingleThreadExecutor();
    /** Thrown by the next reactor start, as a plugin whose classloader is closed does. */
    private volatile Error nextStartError;

    private Vertx vertx;
    private DefaultReactorHandlerRegistry reactorHandlerRegistry;
    private GuardrailManagerImpl manager;

    @BeforeEach
    void setUp() throws Exception {
        vertx = Vertx.vertx();
        reactorHandlerRegistry = new DefaultReactorHandlerRegistry(
            new ReactorFactoryManager(List.<ReactorFactory>of(new FakeGuardrailReactorFactory()))
        );
        new ReactorEventListener(eventManager, reactorHandlerRegistry).start();
        manager = new GuardrailManagerImpl(
            eventManager,
            mock(LicenseManager.class),
            guardrailRegistry,
            meterRegistry,
            GuardrailManagerImpl.secretChangeRestartExecutor(),
            RESTART_STALL_WARNING
        );
        managerLogs.start();
        managerLogger().addAppender(managerLogs);
    }

    @AfterEach
    void tearDown() {
        managerLogger().detachAppender(managerLogs);
        managerLogs.stop();
        secretProvider.releaseReads();
        syncDeployer.shutdownNow();
        vertx.close();
    }

    @Test
    void should_keep_the_running_revision_and_keep_deploying_when_a_secret_of_a_deployed_guardrail_is_deleted() throws Exception {
        secretProvider.put("credential-a", "value-1");
        secretProvider.put("credential-b", "value-1");
        ReactableGuardrail affected = guardrail("affected", "credential-a", NOW);
        ReactableGuardrail other = guardrail("other", "credential-b", NOW);
        ReactableGuardrail added = guardrail("added", "credential-b", NOW);
        assertThat(
            onSyncDeployer(() -> {
                manager.register(affected);
                manager.register(other);
            })
        )
            .as("initial deployment")
            .isTrue();
        GuardrailReactor runningReactor = guardrailRegistry.get("affected", ENVIRONMENT_ID);

        secretProvider.delete("credential-a");
        boolean notified = notifySecretValueChanged(affected);
        boolean synced = onSyncDeployer(() -> {
            manager.unregister("other", ENVIRONMENT_ID);
            manager.register(added);
        });
        ReactableGuardrail failedRestart = startFailures.poll(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);

        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(notified).as("the secret notification returns").isTrue();
            softly.assertThat(synced).as("the sync deployer undeploys and deploys other Guardrails").isTrue();
            softly.assertThat(failedRestart).as("the restart fails on the deleted secret").isSameAs(affected);
            softly
                .assertThat(guardrailRegistry.get("affected", ENVIRONMENT_ID))
                .as("the running revision keeps running")
                .isSameAs(runningReactor);
            softly.assertThat(manager.get("affected", ENVIRONMENT_ID)).as("the Guardrail stays deployed").isSameAs(affected);
            softly.assertThat(guardrailRegistry.get("other", ENVIRONMENT_ID)).as("the other Guardrail is undeployed").isNull();
            softly.assertThat(guardrailRegistry.get("added", ENVIRONMENT_ID)).as("the added Guardrail is deployed").isNotNull();
        });
    }

    @Test
    void should_undeploy_a_guardrail_without_waiting_for_its_restart_on_a_secret_change() throws Exception {
        secretProvider.put("credential-a", "value-1");
        ReactableGuardrail restarting = guardrail("restarting", "credential-a", NOW);
        ReactableGuardrail other = guardrail("other", null, NOW);
        assertThat(onSyncDeployer(() -> manager.register(restarting))).as("initial deployment").isTrue();
        secretProvider.holdReadsOf("credential-a");

        notifySecretValueChanged(restarting);
        boolean restartResolving = secretProvider.awaitHeldRead();
        boolean synced = onSyncDeployer(() -> {
            manager.unregister("restarting", ENVIRONMENT_ID);
            manager.register(other);
        });
        secretProvider.releaseReads();

        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(restartResolving).as("the restart waits for the secret provider").isTrue();
            softly.assertThat(synced).as("the sync deployer undeploys it and deploys another Guardrail meanwhile").isTrue();
        });
        eventually(() ->
            assertThat(starts.stream().filter(start -> start == restarting))
                .as("the restart completes once the provider answers")
                .hasSize(2)
        );
        eventually(() ->
            assertThat(guardrailRegistry.get("restarting", ENVIRONMENT_ID)).as("no reactor runs the undeployed Guardrail").isNull()
        );
        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(manager.get("restarting", ENVIRONMENT_ID)).as("the Guardrail is undeployed").isNull();
            softly.assertThat(reactorHandlerRegistry.contains(restarting)).as("no handler is left for it").isFalse();
            softly.assertThat(guardrailRegistry.get("other", ENVIRONMENT_ID)).as("the other Guardrail is deployed").isNotNull();
        });
    }

    @Test
    void should_deploy_a_newer_revision_once_the_restart_on_a_secret_change_is_done() throws Exception {
        secretProvider.put("credential-a", "value-1");
        ReactableGuardrail revision1 = guardrail("guardrail", "credential-a", NOW);
        ReactableGuardrail revision2 = guardrail("guardrail", null, NOW.plus(Duration.ofHours(1)));
        assertThat(onSyncDeployer(() -> manager.register(revision1))).as("initial deployment").isTrue();
        secretProvider.holdReadsOf("credential-a");
        notifySecretValueChanged(revision1);
        assertThat(secretProvider.awaitHeldRead()).as("the restart waits for the secret provider").isTrue();

        var registered = new CompletableFuture<Boolean>();
        Thread deployer = Thread.ofPlatform()
            .name("fake-sync-deployer")
            .start(() -> registered.complete(manager.register(revision2)));
        awaitParkedOrTerminated(deployer);
        secretProvider.releaseReads();

        assertThat(registered.get(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)).as("the newer revision is deployed").isTrue();
        eventually(() ->
            assertThat(starts.stream().filter(start -> start == revision1)).as("the restart of the running revision is done").hasSize(2)
        );
        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(manager.get("guardrail", ENVIRONMENT_ID)).as("deployed revision").isSameAs(revision2);
            softly
                .assertThat(guardrailRegistry.get("guardrail", ENVIRONMENT_ID).reactableGuardrail())
                .as("running revision")
                .isSameAs(revision2);
        });
    }

    @Test
    void should_report_and_count_a_restart_that_fails_on_a_deleted_secret() throws Exception {
        secretProvider.put("credential-a", "value-1");
        ReactableGuardrail guardrail = guardrail("guardrail", "credential-a", NOW);
        assertThat(onSyncDeployer(() -> manager.register(guardrail))).as("initial deployment").isTrue();

        secretProvider.delete("credential-a");
        notifySecretValueChanged(guardrail);

        eventually(() -> assertThat(count("guardrail_deployment_failures")).as("failed restarts").isEqualTo(1.0));
        assertThat(managerLogs(Level.ERROR))
            .as("the failed restart names the Guardrail and its revision")
            .singleElement()
            .satisfies(error -> assertThat(error).contains("guardrail", ENVIRONMENT_ID, guardrail.getRevision()));
    }

    @Test
    void should_warn_once_when_a_restart_waits_for_the_secret_provider_longer_than_the_threshold() throws Exception {
        secretProvider.put("credential-a", "value-1");
        ReactableGuardrail guardrail = guardrail("guardrail", "credential-a", NOW);
        assertThat(onSyncDeployer(() -> manager.register(guardrail))).as("initial deployment").isTrue();
        secretProvider.holdReadsOf("credential-a");
        notifySecretValueChanged(guardrail);
        assertThat(secretProvider.awaitHeldRead()).as("the restart waits for the secret provider").isTrue();

        eventually(() ->
            assertThat(managerLogs(Level.WARN))
                .as("the stalled restart is reported")
                .singleElement()
                .satisfies(warning -> assertThat(warning).contains("guardrail", ENVIRONMENT_ID, guardrail.getRevision()))
        );
        secretProvider.releaseReads();
        eventually(() -> assertThat(starts.stream().filter(start -> start == guardrail)).as("the restart is done").hasSize(2));

        assertThat(managerLogs(Level.WARN)).as("reported once").hasSize(1);
    }

    @Test
    void should_report_a_restart_failing_with_an_error_and_release_the_guardrail() throws Exception {
        secretProvider.put("credential-a", "value-1");
        ReactableGuardrail revision1 = guardrail("guardrail", "credential-a", NOW);
        ReactableGuardrail revision2 = guardrail("guardrail", null, NOW.plus(Duration.ofHours(1)));
        assertThat(onSyncDeployer(() -> manager.register(revision1))).as("initial deployment").isTrue();
        GuardrailReactor runningReactor = guardrailRegistry.get("guardrail", ENVIRONMENT_ID);
        var linkageError = new NoClassDefFoundError("a class of a closed plugin classloader");
        nextStartError = linkageError;

        notifySecretValueChanged(revision1);

        eventually(() ->
            assertThat(managerLogEntries(Level.ERROR))
                .as("the failed restart is logged with the Guardrail, its revision and the error")
                .singleElement()
                .satisfies(error -> {
                    assertThat(error.getFormattedMessage()).contains("guardrail", ENVIRONMENT_ID, revision1.getRevision());
                    assertThat(error.getThrowableProxy()).isInstanceOfSatisfying(ThrowableProxy.class, proxy ->
                        assertThat(proxy.getThrowable()).isSameAs(linkageError)
                    );
                })
        );
        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(count("guardrail_deployment_failures")).as("failed restarts").isEqualTo(1.0);
            softly.assertThat(guardrailRegistry.get("guardrail", ENVIRONMENT_ID)).as("the running reactor").isSameAs(runningReactor);
        });
        assertThat(onSyncDeployer(() -> manager.register(revision2))).as("the Guardrail is released for a newer revision").isTrue();
        assertThat(guardrailRegistry.get("guardrail", ENVIRONMENT_ID).reactableGuardrail()).as("running revision").isSameAs(revision2);
        assertThat(onSyncDeployer(() -> manager.unregister("guardrail", ENVIRONMENT_ID))).as("undeployment").isTrue();
        assertThat(guardrailRegistry.get("guardrail", ENVIRONMENT_ID)).as("no reactor runs the undeployed Guardrail").isNull();
    }

    /**
     * Publishes the change as the secret renewal does: on the worker running the provider call, an ordered task of a
     * Vert.x context.
     */
    private boolean notifySecretValueChanged(ReactableGuardrail guardrail) {
        return Completable.fromAction(() ->
            eventManager.publishEvent(
                SecretDiscoveryEventType.VALUE_CHANGED,
                new SecretDiscoveryEvent(
                    guardrail.getEnvironmentId(),
                    new Definition(GUARDRAIL_DEFINITION_KIND, guardrail.getId()),
                    new DefinitionMetadata(guardrail.getRevision())
                )
            )
        )
            .subscribeOn(RxHelper.blockingScheduler(vertx))
            .blockingAwait(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
    }

    private boolean onSyncDeployer(Runnable deployments) throws InterruptedException, ExecutionException {
        try {
            syncDeployer.submit(deployments).get(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
            return true;
        } catch (TimeoutException e) {
            return false;
        }
    }

    /**
     * Resolves a secret as the gateway's secret resolver does when it holds no value for it, and waits for it as the
     * generated configuration evaluators do: the provider call runs on the Vert.x blocking scheduler, and its result comes
     * back on the calling context.
     */
    private void resolve(String secret) {
        var callingContext = Vertx.currentContext();
        secretProvider
            .read(secret)
            .subscribeOn(RxHelper.blockingScheduler(vertx))
            .observeOn(callingContext == null ? Schedulers.trampoline() : RxHelper.scheduler(callingContext))
            .switchIfEmpty(Single.error(() -> new IllegalStateException("Secret [" + secret + "] not found")))
            .blockingGet();
    }

    private ReactableGuardrail guardrail(String id, String secret, Instant deployedAt) {
        ReactableGuardrail guardrail = ReactableGuardrail.builder()
            .organizationId("org-id")
            .deployedAt(Date.from(deployedAt))
            .revision(String.valueOf(deployedAt.toEpochMilli()))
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
        if (secret != null) {
            secretOfRevision.put(revisionOf(guardrail), secret);
        }
        return guardrail;
    }

    private double count(String meter) {
        Counter counter = meterRegistry.find(meter).tag("environment", ENVIRONMENT_ID).counter();
        return counter == null ? 0 : counter.count();
    }

    private List<String> managerLogs(Level level) {
        return managerLogEntries(level).stream().map(ILoggingEvent::getFormattedMessage).toList();
    }

    /** Appenders append under their own monitor, from the threads logging. */
    private List<ILoggingEvent> managerLogEntries(Level level) {
        synchronized (managerLogs) {
            return managerLogs.list
                .stream()
                .filter(entry -> entry.getLevel() == level)
                .toList();
        }
    }

    private static Logger managerLogger() {
        return (Logger) LoggerFactory.getLogger(GuardrailManagerImpl.class);
    }

    private static String revisionOf(ReactableGuardrail guardrail) {
        return guardrail.getId() + "@" + guardrail.getRevision();
    }

    private static void eventually(Runnable assertion) throws InterruptedException {
        long deadline = System.nanoTime() + TIMEOUT.toNanos();
        while (true) {
            try {
                assertion.run();
                return;
            } catch (AssertionError e) {
                if (System.nanoTime() - deadline > 0) {
                    throw e;
                }
                TimeUnit.MILLISECONDS.sleep(10);
            }
        }
    }

    private static void awaitParkedOrTerminated(Thread thread) throws InterruptedException {
        var parked = Set.of(Thread.State.WAITING, Thread.State.TIMED_WAITING, Thread.State.BLOCKED, Thread.State.TERMINATED);
        eventually(() -> assertThat(thread.getState()).as("state of " + thread.getName()).isIn(parked));
    }

    private static final class FakeSecretProvider {

        private final Map<String, String> values = new ConcurrentHashMap<>();
        private final CountDownLatch readHeld = new CountDownLatch(1);
        private final CountDownLatch readsReleased = new CountDownLatch(1);
        private volatile String heldSecret;

        void put(String secret, String value) {
            values.put(secret, value);
        }

        void delete(String secret) {
            values.remove(secret);
        }

        /** Holds the next reads of the secret until {@link #releaseReads()}, as a slow provider would. */
        void holdReadsOf(String secret) {
            heldSecret = secret;
        }

        boolean awaitHeldRead() throws InterruptedException {
            return readHeld.await(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
        }

        void releaseReads() {
            readsReleased.countDown();
        }

        Maybe<String> read(String secret) {
            return Maybe.fromCallable(() -> {
                if (secret.equals(heldSecret)) {
                    readHeld.countDown();
                    readsReleased.await();
                }
                return values.get(secret);
            });
        }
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

    private final class FakeGuardrailHandler
        extends AbstractLifecycleComponent<ReactorHandler>
        implements ReactorHandler, GuardrailReactor {

        private final ReactableGuardrail reactableGuardrail;

        private FakeGuardrailHandler(ReactableGuardrail reactableGuardrail) {
            this.reactableGuardrail = reactableGuardrail;
        }

        @Override
        protected void doStart() {
            Error startError = nextStartError;
            if (startError != null) {
                nextStartError = null;
                throw startError;
            }
            String secret = secretOfRevision.get(revisionOf(reactableGuardrail));
            if (secret != null) {
                try {
                    resolve(secret);
                } catch (RuntimeException e) {
                    startFailures.add(reactableGuardrail);
                    throw e;
                }
            }
            guardrailRegistry.register(this);
            starts.add(reactableGuardrail);
        }

        @Override
        protected void doStop() {
            guardrailRegistry.unregister(this);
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
