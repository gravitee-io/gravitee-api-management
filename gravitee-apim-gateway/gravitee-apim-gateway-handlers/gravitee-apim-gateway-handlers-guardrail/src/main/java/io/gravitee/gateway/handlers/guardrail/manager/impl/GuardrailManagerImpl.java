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

import io.gravitee.common.component.Lifecycle;
import io.gravitee.common.component.LifecycleComponent;
import io.gravitee.common.event.EventManager;
import io.gravitee.gateway.handlers.guardrail.GuardrailKey;
import io.gravitee.gateway.handlers.guardrail.ReactableGuardrail;
import io.gravitee.gateway.handlers.guardrail.manager.GuardrailManager;
import io.gravitee.gateway.handlers.guardrail.policy.GuardrailRunPolicy;
import io.gravitee.gateway.handlers.guardrail.reactor.GuardrailReactor;
import io.gravitee.gateway.handlers.guardrail.registry.GuardrailRegistry;
import io.gravitee.gateway.reactor.ReactorEvent;
import io.gravitee.node.api.license.ForbiddenFeatureException;
import io.gravitee.node.api.license.InvalidLicenseException;
import io.gravitee.node.api.license.LicenseManager;
import io.gravitee.secrets.api.discovery.Definition;
import io.gravitee.secrets.api.discovery.DefinitionMetadata;
import io.gravitee.secrets.api.event.SecretDiscoveryEvent;
import io.gravitee.secrets.api.event.SecretDiscoveryEventType;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.Collection;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import lombok.CustomLog;

/**
 * Keeps the deployed Guardrails and hands them to the reactor through {@link ReactorEvent}s, the same way APIs reach
 * their reactor. The Guardrail reactor plugin picks them up from the {@link io.gravitee.gateway.reactor.handler.ReactorHandlerRegistry}.
 * <p>
 * The operations on a Guardrail run one at a time, by the thread holding its lane: the sync deployer for the deployments
 * and undeployments it is given, a restart thread for the restarts after a change of the Guardrail's secrets. A restart can
 * wait for a secret provider that does not answer, while the sync deployer runs inside the monitor of the generic event
 * manager, which every later sync cycle needs, APIs included. So the sync deployer waits at most
 * {@code BUSY_GUARDRAIL_WAIT} for a restarting Guardrail, then leaves its deployment to the restart thread, which applies it
 * once the restart ends; later deployments of the Guardrail are left to it without waiting, the latest one applied. An
 * undeployment does not wait, and stops the running reactor at once.
 * <p>
 * Restarts of different Guardrails run in parallel on {@code RESTART_THREADS} threads. The changes arriving for a Guardrail
 * while it restarts make it restart once more. A deployment the sync deployer runs itself still waits for the secrets of
 * its revision: bounding that wait belongs to the resolution of secrets.
 *
 * @author GraviteeSource Team
 */
@CustomLog
public class GuardrailManagerImpl implements GuardrailManager {

    private static final String DEPLOYMENT_FAILURES = "guardrail_deployment_failures";
    private static final Duration BUSY_GUARDRAIL_WAIT = Duration.ofSeconds(1);
    /** Each restart waiting for a secret provider that does not answer keeps one of them. */
    static final int RESTART_THREADS = 4;
    private static final Duration RESTART_STALL_WARNING = Duration.ofSeconds(30);

    private final Map<GuardrailKey, ReactableGuardrail> guardrails = new ConcurrentHashMap<>();
    /** The Guardrails held by a thread, or with an operation left for a restart thread; a lane is removed once neither. */
    private final Map<GuardrailKey, Lane> lanes = new ConcurrentHashMap<>();
    private final Map<String, Counter> deploymentFailures = new ConcurrentHashMap<>();

    private final EventManager eventManager;
    private final LicenseManager licenseManager;
    private final GuardrailRegistry guardrailRegistry;
    private final MeterRegistry meterRegistry;
    private final Executor restarts;
    private final Duration restartStallWarning;

    public GuardrailManagerImpl(
        EventManager eventManager,
        LicenseManager licenseManager,
        GuardrailRegistry guardrailRegistry,
        MeterRegistry meterRegistry
    ) {
        this(eventManager, licenseManager, guardrailRegistry, meterRegistry, restartExecutor(RESTART_THREADS), RESTART_STALL_WARNING);
    }

    GuardrailManagerImpl(
        EventManager eventManager,
        LicenseManager licenseManager,
        GuardrailRegistry guardrailRegistry,
        MeterRegistry meterRegistry,
        Executor restarts,
        Duration restartStallWarning
    ) {
        this.eventManager = eventManager;
        this.licenseManager = licenseManager;
        this.guardrailRegistry = guardrailRegistry;
        this.meterRegistry = meterRegistry;
        this.restarts = restarts;
        this.restartStallWarning = restartStallWarning;

        subscribeToSecretValueChanges();
    }

    /**
     * Threads of their own, outside Vert.x: restarting a Guardrail resolves its secrets, and a resolution started on a Vert.x
     * context is queued on that context, behind the waiting task when that task is the secret change notification itself.
     * A Guardrail has at most one task queued.
     */
    static Executor restartExecutor(int threads) {
        var created = new AtomicInteger();
        var executor = new ThreadPoolExecutor(threads, threads, 60L, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), runnable -> {
            var thread = new Thread(runnable, "gio.guardrail-secret-restart-" + created.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
        executor.allowCoreThreadTimeOut(true);
        return executor;
    }

    private void subscribeToSecretValueChanges() {
        eventManager.subscribeForEvents(
            event -> {
                if (!(event.content() instanceof SecretDiscoveryEvent secretDiscoveryEvent)) {
                    return;
                }
                if (!(secretDiscoveryEvent.definition() instanceof Definition definition)) {
                    return;
                }
                if (!GUARDRAIL_DEFINITION_KIND.equals(definition.kind())) {
                    return;
                }
                restartOnSecretValueChange(new GuardrailKey(definition.id(), secretDiscoveryEvent.envId()));
            },
            SecretDiscoveryEventType.VALUE_CHANGED
        );
    }

    /**
     * Returns at once: the notifying thread can be the Vert.x context the restart needs to resolve the secret. A restart
     * asked and not started yet covers this change too.
     */
    private void restartOnSecretValueChange(GuardrailKey key) {
        while (true) {
            Lane lane = lanes.computeIfAbsent(key, k -> new Lane());
            boolean schedule;
            synchronized (lane.monitor) {
                if (lane.retired) {
                    continue;
                }
                if (lane.restartStallWarning == null) {
                    lane.restartStallWarning = warnIfStalled(key);
                }
                schedule = !lane.held && schedule(lane);
            }
            if (schedule) {
                handOver(key, lane);
            }
            return;
        }
    }

    /** A refused hand-over is retried with the next operation asked for the Guardrail. */
    private void handOver(GuardrailKey key, Lane lane) {
        try {
            restarts.execute(() -> drain(key, lane));
        } catch (RejectedExecutionException e) {
            synchronized (lane.monitor) {
                lane.scheduled = false;
            }
            log.error(
                "Guardrail [{}] of environment [{}] could not be handed to a restart thread: its restart, or the deployment deferred while it restarted, waits for the next change or deployment of the Guardrail",
                key.guardrailId(),
                key.environmentId(),
                e
            );
        }
    }

    /** Applies, on a restart thread, the operations left to the lane, until none is left. */
    private void drain(GuardrailKey key, Lane lane) {
        synchronized (lane.monitor) {
            lane.scheduled = false;
            if (lane.held) {
                // The thread holding it schedules it again when it releases it.
                return;
            }
            lane.held = true;
        }
        for (Runnable operation = next(key, lane); operation != null; operation = next(key, lane)) {
            try {
                operation.run();
            } catch (Throwable t) {
                // Throwable, as for generic event subscribers: a plugin whose classloader is closed throws a LinkageError,
                // which would otherwise leave the Guardrail held for good.
                log.error(
                    "Guardrail [{}] of environment [{}] could not restart after a change of its secrets, or apply the deployment or undeployment deferred while it restarted",
                    key.guardrailId(),
                    key.environmentId(),
                    t
                );
            }
        }
    }

    /**
     * @return the next operation left to the lane: what the sync deployer asked first, then a restart; {@code null} once none
     * is left, the lane released.
     */
    private Runnable next(GuardrailKey key, Lane lane) {
        synchronized (lane.monitor) {
            Wanted wanted = lane.wanted;
            if (wanted != null) {
                lane.wanted = null;
                return () -> apply(key, wanted);
            }
            Future<?> stallWarning = lane.restartStallWarning;
            if (stallWarning != null) {
                lane.restartStallWarning = null;
                return () -> restart(key, stallWarning);
            }
            lane.held = false;
            retireIfIdle(key, lane);
            lane.monitor.notifyAll();
            return null;
        }
    }

    /**
     * Restarts the deployed revision, so that its reactor resolves the new secret values. The lane being held, no other
     * revision replaces it meanwhile; an undeployment asked meanwhile stops its reactor, and is applied once the restart ends.
     */
    private void restart(GuardrailKey key, Future<?> stallWarning) {
        try {
            ReactableGuardrail guardrail = guardrails.get(key);
            if (guardrail == null) {
                log.trace("Received SecretDiscoveryEvent for Guardrail {}, but not found in manager", key.guardrailId());
                return;
            }
            log.info("Secret value changed for Guardrail {}, updating it", key.guardrailId());
            GuardrailReactor runningReactor = guardrailRegistry.get(key.guardrailId(), key.environmentId());
            Throwable failure = null;
            try {
                eventManager.publishEvent(ReactorEvent.UPDATE, guardrail);
            } catch (Throwable t) {
                failure = t;
            }
            if (started(guardrail, runningReactor) && failure == null) {
                return;
            }
            if (!undeployedMeanwhile(key)) {
                countFailure(guardrail);
                log.error(
                    "Guardrail [{}] of environment [{}] could not restart revision [{}] after a change of its secrets: {}",
                    guardrail.getId(),
                    guardrail.getEnvironmentId(),
                    guardrail.getRevision(),
                    hasStarted(guardrailRegistry.get(key.guardrailId(), key.environmentId()))
                        ? "it keeps running with its previous secret values"
                        : "no reactor runs it, so the API calls executing it fail with " +
                        GuardrailRunPolicy.NOT_DEPLOYED_KEY +
                        " until it is deployed again",
                    failure
                );
            } else if (failure != null) {
                log.error(
                    "Guardrail [{}] of environment [{}], undeployed meanwhile, could not restart revision [{}] after a change of its secrets",
                    guardrail.getId(),
                    guardrail.getEnvironmentId(),
                    guardrail.getRevision(),
                    failure
                );
            }
        } finally {
            stallWarning.cancel(false);
        }
    }

    /** Started with the first change a restart covers, so that a restart waiting for a restart thread is reported too. */
    private Future<?> warnIfStalled(GuardrailKey key) {
        return CompletableFuture.runAsync(
            () -> {
                ReactableGuardrail guardrail = guardrails.get(key);
                if (guardrail != null) {
                    log.warn(
                        "Guardrail [{}] of environment [{}] has not restarted revision [{}] within {} ms of a change of its secrets: its secret provider, or that of the Guardrails restarting before it, may not be answering",
                        guardrail.getId(),
                        guardrail.getEnvironmentId(),
                        guardrail.getRevision(),
                        restartStallWarning.toMillis()
                    );
                }
            },
            CompletableFuture.delayedExecutor(restartStallWarning.toMillis(), TimeUnit.MILLISECONDS)
        );
    }

    @Override
    public boolean register(ReactableGuardrail guardrail) {
        // DefaultGenericEventManager's methods are synchronized, so the sync deployer calls register and unregister one at a
        // time: a lane is held here by a restart thread, restarting the Guardrail or applying what was asked meanwhile.
        Lane lane = hold(guardrail.key(), BUSY_GUARDRAIL_WAIT, wanted -> Wanted.deployment(wanted, guardrail));
        if (lane == null) {
            log.warn(
                "Deployment of revision [{}] of Guardrail [{}] of environment [{}] deferred until the Guardrail has restarted after a change of its secrets",
                guardrail.getRevision(),
                guardrail.getId(),
                guardrail.getEnvironmentId()
            );
            return false;
        }
        try {
            return deployOrUpdate(guardrail);
        } finally {
            release(guardrail.key(), lane);
        }
    }

    private boolean deployOrUpdate(ReactableGuardrail guardrail) {
        try {
            licenseManager.validatePluginFeatures(
                guardrail.getOrganizationId(),
                guardrail
                    .getDefinition()
                    .getPlugins()
                    .stream()
                    .map(plugin -> new LicenseManager.Plugin(plugin.type(), plugin.id()))
                    .collect(Collectors.toSet())
            );
        } catch (InvalidLicenseException | ForbiddenFeatureException e) {
            log.warn("The Guardrail {} could not be deployed because it is not allowed by the current license", guardrail.getName(), e);
            return false;
        }

        ReactableGuardrail deployedGuardrail = get(guardrail.getId(), guardrail.getEnvironmentId());
        if (deployedGuardrail == null) {
            return deploy(guardrail);
        }
        if (deployedGuardrail.getDeployedAt().before(guardrail.getDeployedAt())) {
            return update(guardrail, deployedGuardrail);
        }
        return false;
    }

    @Override
    public void unregister(String guardrailId, String environmentId) {
        var key = new GuardrailKey(guardrailId, environmentId);
        // Never waits: as for register, only a restart thread can hold the lane here, and it can wait for a secret provider.
        Lane lane = hold(key, Duration.ZERO, wanted -> Wanted.UNDEPLOYMENT);
        if (lane == null) {
            stopWhileHeld(key);
            return;
        }
        try {
            undeploy(guardrailId, environmentId);
        } finally {
            release(key, lane);
        }
    }

    /**
     * Stops at once the reactor of a Guardrail undeployed while a restart thread holds it, which undeploys it once done: the
     * reactor handler registry tolerates an update and a removal of the same reactable at the same time.
     */
    private void stopWhileHeld(GuardrailKey key) {
        ReactableGuardrail running = guardrails.get(key);
        if (running == null) {
            log.warn("Guardrail [{}] of environment [{}] is not deployed", key.guardrailId(), key.environmentId());
            return;
        }
        log.info(
            "Guardrail [{}] of environment [{}] stopped, and undeployed once its restart after a change of its secrets ends",
            key.guardrailId(),
            key.environmentId()
        );
        eventManager.publishEvent(ReactorEvent.UNDEPLOY, running);
    }

    /**
     * Applies what the sync deployer asked while the Guardrail was held. An undeployment of a Guardrail no longer deployed is
     * done: unregister reported it if it was not, and a start it stopped removed it.
     */
    private void apply(GuardrailKey key, Wanted wanted) {
        if (wanted.undeploy() && guardrails.containsKey(key)) {
            undeploy(key.guardrailId(), key.environmentId());
        }
        if (wanted.revision() != null) {
            log.info(
                "Deploying revision [{}] of Guardrail [{}] of environment [{}], deferred while the Guardrail restarted",
                wanted.revision().getRevision(),
                key.guardrailId(),
                key.environmentId()
            );
            deployOrUpdate(wanted.revision());
        }
    }

    private void undeploy(String guardrailId, String environmentId) {
        ReactableGuardrail currentGuardrail = guardrails.remove(new GuardrailKey(guardrailId, environmentId));
        if (currentGuardrail == null) {
            log.warn("Guardrail [{}] of environment [{}] is not deployed", guardrailId, environmentId);
            return;
        }
        log.debug("Undeployment of Guardrail [{}] of environment [{}]", guardrailId, environmentId);
        eventManager.publishEvent(ReactorEvent.UNDEPLOY, currentGuardrail);
        revokeSecrets(currentGuardrail);
        log.info("Guardrail [{}] of environment [{}] has been undeployed", guardrailId, environmentId);
    }

    @Override
    public Collection<ReactableGuardrail> guardrails() {
        return guardrails.values();
    }

    @Override
    public ReactableGuardrail get(String guardrailId, String environmentId) {
        return guardrails.get(new GuardrailKey(guardrailId, environmentId));
    }

    private boolean deploy(ReactableGuardrail guardrail) {
        log.debug("Deployment of {}", guardrail);
        discoverSecrets(guardrail);
        guardrails.put(guardrail.key(), guardrail);
        var startup = startReactor(ReactorEvent.DEPLOY, guardrail);
        if (!startup.running()) {
            guardrails.remove(guardrail.key());
            revokeSecrets(guardrail);
            if (undeployedMeanwhile(guardrail.key())) {
                logStoppedMeanwhile(guardrail, startup);
                return false;
            }
            countFailure(guardrail);
            log.error(
                "Guardrail [{}] of environment [{}] could not start revision [{}]",
                guardrail.getId(),
                guardrail.getEnvironmentId(),
                guardrail.getRevision(),
                startup.failure()
            );
            return false;
        }
        log.info("Guardrail [{}] of environment [{}] has been deployed", guardrail.getId(), guardrail.getEnvironmentId());
        return true;
    }

    private boolean update(ReactableGuardrail guardrail, ReactableGuardrail previousGuardrail) {
        log.debug("Updating {}", guardrail);
        discoverSecrets(guardrail);
        guardrails.put(guardrail.key(), guardrail);
        var startup = startReactor(ReactorEvent.UPDATE, guardrail);
        if (!startup.running()) {
            // The reactor handler registry keeps the previous handler when the new one fails to start: revoking the
            // previous secrets would leave the running revision without them.
            guardrails.put(previousGuardrail.key(), previousGuardrail);
            revokeSecrets(guardrail);
            if (undeployedMeanwhile(guardrail.key())) {
                logStoppedMeanwhile(guardrail, startup);
                return false;
            }
            countFailure(guardrail);
            log.error(
                "Guardrail [{}] of environment [{}] could not start revision [{}]: revision [{}] keeps running",
                guardrail.getId(),
                guardrail.getEnvironmentId(),
                guardrail.getRevision(),
                previousGuardrail.getRevision(),
                startup.failure()
            );
            return false;
        }
        revokeSecrets(previousGuardrail);
        log.info("Guardrail [{}] of environment [{}] has been updated", guardrail.getId(), guardrail.getEnvironmentId());
        return true;
    }

    /**
     * Holds the Guardrail for the calling thread. While another thread holds it, waits for it at most {@code patience}, then
     * leaves the operation to that thread, as {@code wanted} records it, and returns {@code null}.
     */
    private Lane hold(GuardrailKey key, Duration patience, UnaryOperator<Wanted> wanted) {
        long deadline = System.nanoTime() + patience.toNanos();
        while (true) {
            Lane lane = lanes.computeIfAbsent(key, k -> new Lane());
            boolean schedule;
            synchronized (lane.monitor) {
                // An operation left to the lane already waits for the same restart: waiting again only delays the caller.
                if (lane.wanted == null) {
                    awaitRelease(lane, deadline);
                }
                if (lane.retired) {
                    continue;
                }
                // Operations left to the lane come first: taking it before them would reverse their order.
                if (!lane.held && lane.wanted == null) {
                    lane.held = true;
                    return lane;
                }
                lane.wanted = wanted.apply(lane.wanted);
                schedule = !lane.held && schedule(lane);
            }
            if (schedule) {
                handOver(key, lane);
            }
            return null;
        }
    }

    /** Waits on the monitor of the lane, which the caller holds, so that other threads update the lane meanwhile. */
    private static void awaitRelease(Lane lane, long deadline) {
        while (lane.held) {
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) {
                return;
            }
            try {
                TimeUnit.NANOSECONDS.timedWait(lane.monitor, remaining);
            } catch (InterruptedException e) {
                // Leaves the operation to the thread holding the lane rather than waiting for it.
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private void release(GuardrailKey key, Lane lane) {
        boolean schedule;
        synchronized (lane.monitor) {
            lane.held = false;
            schedule = schedule(lane);
            retireIfIdle(key, lane);
            lane.monitor.notifyAll();
        }
        if (schedule) {
            handOver(key, lane);
        }
    }

    /** @return whether the caller must hand the lane to a restart thread, outside of the monitor of the lane. */
    private static boolean schedule(Lane lane) {
        if (lane.scheduled || (lane.wanted == null && lane.restartStallWarning == null)) {
            return false;
        }
        lane.scheduled = true;
        return true;
    }

    /** A thread finding the lane retired takes the current one from the lanes instead. */
    private void retireIfIdle(GuardrailKey key, Lane lane) {
        if (!lane.held && !lane.scheduled && lane.wanted == null && lane.restartStallWarning == null) {
            lane.retired = true;
            lanes.remove(key, lane);
        }
    }

    /** A reactor an undeployment asked meanwhile stopped did not fail to start. */
    private boolean undeployedMeanwhile(GuardrailKey key) {
        Lane lane = lanes.get(key);
        if (lane == null) {
            return false;
        }
        synchronized (lane.monitor) {
            return lane.wanted != null && lane.wanted.undeploy();
        }
    }

    private ReactorStartup startReactor(ReactorEvent event, ReactableGuardrail guardrail) {
        GuardrailReactor previous = guardrailRegistry.get(guardrail.getId(), guardrail.getEnvironmentId());
        RuntimeException failure = null;
        try {
            eventManager.publishEvent(event, guardrail);
        } catch (RuntimeException e) {
            failure = e;
        }
        return new ReactorStartup(started(guardrail, previous) && failure == null, failure);
    }

    /**
     * @return whether a reactor of {@code guardrail} other than {@code previous} started and is registered. The reactor
     * handler registry neither stops nor reports a reactor failing to start, and keeps running the previous one: a reactor
     * registering itself before the end of its start, which then fails, is replaced with {@code previous} in the registry.
     */
    private boolean started(ReactableGuardrail guardrail, GuardrailReactor previous) {
        GuardrailReactor reactor = guardrailRegistry.get(guardrail.getId(), guardrail.getEnvironmentId());
        if (reactor == null || reactor == previous) {
            return false;
        }
        if (hasStarted(reactor)) {
            return reactor.reactableGuardrail() == guardrail;
        }
        if (previous == null) {
            guardrailRegistry.unregister(reactor);
            return false;
        }
        guardrailRegistry.replace(reactor, previous);
        if (!hasStarted(previous)) {
            // Stopped meanwhile by an undeployment, which could not unregister it while the failed reactor held its place.
            guardrailRegistry.unregister(previous);
        }
        return false;
    }

    private void logStoppedMeanwhile(ReactableGuardrail guardrail, ReactorStartup startup) {
        log.debug(
            "Guardrail [{}] of environment [{}], undeployed meanwhile, did not start revision [{}]",
            guardrail.getId(),
            guardrail.getEnvironmentId(),
            guardrail.getRevision(),
            startup.failure()
        );
    }

    private void countFailure(ReactableGuardrail guardrail) {
        deploymentFailures
            .computeIfAbsent(guardrail.getEnvironmentId(), environmentId ->
                Counter.builder(DEPLOYMENT_FAILURES)
                    .description("Guardrail revisions the gateway could not start or restart")
                    .tag("environment", environmentId)
                    .register(meterRegistry)
            )
            .increment();
    }

    private record ReactorStartup(boolean running, RuntimeException failure) {}

    private static boolean hasStarted(GuardrailReactor reactor) {
        if (reactor instanceof LifecycleComponent<?> component) {
            return component.lifecycleState() == Lifecycle.State.STARTED;
        }
        return reactor != null;
    }

    private void discoverSecrets(ReactableGuardrail guardrail) {
        eventManager.publishEvent(SecretDiscoveryEventType.DISCOVER, secretDiscoveryEventOf(guardrail));
    }

    private void revokeSecrets(ReactableGuardrail guardrail) {
        eventManager.publishEvent(SecretDiscoveryEventType.REVOKE, secretDiscoveryEventOf(guardrail));
    }

    private static SecretDiscoveryEvent secretDiscoveryEventOf(ReactableGuardrail guardrail) {
        return new SecretDiscoveryEvent(
            guardrail.getEnvironmentId(),
            guardrail.getDefinition(),
            new DefinitionMetadata(guardrail.getRevision())
        );
    }

    /**
     * The operations on one Guardrail, applied one at a time by the thread holding the lane. Its fields are guarded by its
     * monitor, held only to read or update them, never while operating on the Guardrail.
     */
    private static final class Lane {

        private final Object monitor = new Object();
        /** A thread is operating on the Guardrail. */
        private boolean held;
        /** A restart thread is asked to take the lane. */
        private boolean scheduled;
        /** Removed from the lanes: never held again. */
        private boolean retired;
        /** What the sync deployer asked while the lane was held, for the thread holding it to apply. */
        private Wanted wanted;
        /** Set while a restart is asked and not started: the warning it logs if not done in time. */
        private Future<?> restartStallWarning;
    }

    /**
     * What the sync deployer asked for a held Guardrail, applied in this order: undeploy it, then deploy a revision. An
     * undeployment drops the revision asked before it; a revision asked after it keeps it, so that what the thread holding the
     * lane started is undeployed first.
     */
    private record Wanted(boolean undeploy, ReactableGuardrail revision) {
        private static final Wanted UNDEPLOYMENT = new Wanted(true, null);

        private static Wanted deployment(Wanted previous, ReactableGuardrail revision) {
            return new Wanted(previous != null && previous.undeploy(), revision);
        }
    }
}
