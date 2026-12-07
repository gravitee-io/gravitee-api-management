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

import io.gravitee.common.event.EventManager;
import io.gravitee.gateway.handlers.guardrail.GuardrailKey;
import io.gravitee.gateway.handlers.guardrail.ReactableGuardrail;
import io.gravitee.gateway.handlers.guardrail.manager.GuardrailManager;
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
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Collectors;
import lombok.CustomLog;

/**
 * Keeps the deployed Guardrails and hands them to the reactor through {@link ReactorEvent}s, the same way APIs reach
 * their reactor. The Guardrail reactor plugin picks them up from the {@link io.gravitee.gateway.reactor.handler.ReactorHandlerRegistry}.
 * <p>
 * A change of the secrets of a deployed Guardrail restarts it on a thread of its own, holding the lock of that Guardrail.
 * While a restart waits for a secret provider that does not answer, a deployment of the same Guardrail waits for it, as
 * any deployment whose own secrets cannot be resolved does; other Guardrails and APIs do not wait. Bounding that wait
 * belongs to the resolution of secrets.
 *
 * @author GraviteeSource Team
 */
@CustomLog
public class GuardrailManagerImpl implements GuardrailManager {

    private static final String DEPLOYMENT_FAILURES = "guardrail_deployment_failures";
    private static final Duration RESTART_STALL_WARNING = Duration.ofSeconds(30);

    private final Map<GuardrailKey, ReactableGuardrail> guardrails = new ConcurrentHashMap<>();
    /**
     * Kept for the lifetime of the manager: removing a lock another thread is about to acquire would hand the two of them
     * different locks for the same Guardrail.
     */
    private final Map<GuardrailKey, Lock> locks = new ConcurrentHashMap<>();
    private final Map<String, Counter> deploymentFailures = new ConcurrentHashMap<>();

    private final EventManager eventManager;
    private final LicenseManager licenseManager;
    private final GuardrailRegistry guardrailRegistry;
    private final MeterRegistry meterRegistry;
    private final Executor secretChangeRestarts;
    private final Duration restartStallWarning;

    public GuardrailManagerImpl(
        EventManager eventManager,
        LicenseManager licenseManager,
        GuardrailRegistry guardrailRegistry,
        MeterRegistry meterRegistry
    ) {
        this(eventManager, licenseManager, guardrailRegistry, meterRegistry, secretChangeRestartExecutor(), RESTART_STALL_WARNING);
    }

    GuardrailManagerImpl(
        EventManager eventManager,
        LicenseManager licenseManager,
        GuardrailRegistry guardrailRegistry,
        MeterRegistry meterRegistry,
        Executor secretChangeRestarts,
        Duration restartStallWarning
    ) {
        this.eventManager = eventManager;
        this.licenseManager = licenseManager;
        this.guardrailRegistry = guardrailRegistry;
        this.meterRegistry = meterRegistry;
        this.secretChangeRestarts = secretChangeRestarts;
        this.restartStallWarning = restartStallWarning;

        subscribeToSecretValueChanges();
    }

    /**
     * A thread of its own, outside Vert.x: restarting a Guardrail resolves its secrets, and a resolution started on a Vert.x
     * context is queued on that context, behind the waiting task when that task is the secret change notification itself.
     */
    static Executor secretChangeRestartExecutor() {
        var executor = new ThreadPoolExecutor(1, 1, 60L, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), runnable -> {
            var thread = new Thread(runnable, "gio.guardrail-secret-restart");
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
                var key = new GuardrailKey(definition.id(), secretDiscoveryEvent.envId());
                secretChangeRestarts.execute(() -> restartOnSecretValueChange(key));
            },
            SecretDiscoveryEventType.VALUE_CHANGED
        );
    }

    /**
     * Holds the lock of the Guardrail while it restarts: a newer revision deployed meanwhile would be replaced by the restarted
     * one, with the secrets its deployment revokes. An undeployment does not wait for the lock, so the restart undeploys
     * again the reactor it may have started once the Guardrail is gone.
     */
    private void restartOnSecretValueChange(GuardrailKey key) {
        Lock lock = lockOf(key);
        lock.lock();
        try {
            ReactableGuardrail guardrail = guardrails.get(key);
            if (guardrail == null) {
                log.trace("Received SecretDiscoveryEvent for Guardrail {}, but not found in manager", key.guardrailId());
                return;
            }
            log.info("Secret value changed for Guardrail {}, updating it", key.guardrailId());
            restart(guardrail);
            if (guardrails.get(key) == null) {
                undeployRestarted(guardrail);
            }
        } finally {
            lock.unlock();
        }
    }

    private void restart(ReactableGuardrail guardrail) {
        GuardrailReactor runningReactor = guardrailRegistry.get(guardrail.getId(), guardrail.getEnvironmentId());
        Future<?> stallWarning = warnIfStalled(guardrail);
        Throwable failure = null;
        try {
            eventManager.publishEvent(ReactorEvent.UPDATE, guardrail);
        } catch (Throwable t) {
            // Throwable, as for generic event subscribers: a plugin whose classloader is closed throws a LinkageError,
            // which the thread pool would only print.
            failure = t;
        } finally {
            stallWarning.cancel(false);
        }
        // The reactor handler registry logs a reactor failing to start, without the Guardrail, and keeps the running one.
        if (failure == null && guardrailRegistry.get(guardrail.getId(), guardrail.getEnvironmentId()) != runningReactor) {
            return;
        }
        if (guardrails.get(guardrail.key()) == guardrail) {
            countFailure(guardrail);
            log.error(
                "Guardrail [{}] of environment [{}] could not restart revision [{}] after a change of its secrets: it keeps running with its previous secret values",
                guardrail.getId(),
                guardrail.getEnvironmentId(),
                guardrail.getRevision(),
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
    }

    private Future<?> warnIfStalled(ReactableGuardrail guardrail) {
        return CompletableFuture.runAsync(
            () ->
                log.warn(
                    "Guardrail [{}] of environment [{}] has been restarting revision [{}] for more than {} ms after a change of its secrets: its secret provider may not be answering",
                    guardrail.getId(),
                    guardrail.getEnvironmentId(),
                    guardrail.getRevision(),
                    restartStallWarning.toMillis()
                ),
            CompletableFuture.delayedExecutor(restartStallWarning.toMillis(), TimeUnit.MILLISECONDS)
        );
    }

    private void undeployRestarted(ReactableGuardrail guardrail) {
        try {
            eventManager.publishEvent(ReactorEvent.UNDEPLOY, guardrail);
        } catch (Throwable t) {
            log.error(
                "Guardrail [{}] of environment [{}], undeployed while it restarted, could not be undeployed after its restart",
                guardrail.getId(),
                guardrail.getEnvironmentId(),
                t
            );
        }
    }

    @Override
    public boolean register(ReactableGuardrail guardrail) {
        Lock lock = lockOf(guardrail.key());
        lock.lock();
        try {
            return deployOrUpdate(guardrail);
        } finally {
            lock.unlock();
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
        Lock lock = lockOf(key);
        // Never waits for a restart on a secret change, which can wait for the secret provider: see restartOnSecretValueChange.
        // The sync deployer calls register and unregister one at a time, so only a restart can hold the lock here.
        boolean locked = lock.tryLock();
        try {
            undeploy(guardrailId, environmentId);
        } finally {
            if (locked) {
                lock.unlock();
            }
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

    private Lock lockOf(GuardrailKey key) {
        return locks.computeIfAbsent(key, k -> new ReentrantLock());
    }

    private ReactorStartup startReactor(ReactorEvent event, ReactableGuardrail guardrail) {
        try {
            eventManager.publishEvent(event, guardrail);
            return new ReactorStartup(isRunning(guardrail), null);
        } catch (RuntimeException e) {
            return new ReactorStartup(false, e);
        }
    }

    private void countFailure(ReactableGuardrail guardrail) {
        deploymentFailures
            .computeIfAbsent(guardrail.getEnvironmentId(), environmentId ->
                Counter.builder(DEPLOYMENT_FAILURES)
                    .description("Guardrail revisions the gateway refused to start")
                    .tag("environment", environmentId)
                    .register(meterRegistry)
            )
            .increment();
    }

    private record ReactorStartup(boolean running, RuntimeException failure) {}

    private boolean isRunning(ReactableGuardrail guardrail) {
        GuardrailReactor reactor = guardrailRegistry.get(guardrail.getId(), guardrail.getEnvironmentId());
        return reactor != null && reactor.reactableGuardrail() == guardrail;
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
}
