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
package io.gravitee.gateway.handlers.api.runtimeoverlay;

import com.google.common.annotations.VisibleForTesting;
import io.gravitee.gateway.api.runtimeoverlay.RuntimeOverlay;
import io.gravitee.gateway.api.runtimeoverlay.RuntimeOverlayKind;
import io.gravitee.gateway.api.runtimeoverlay.RuntimeOverlayRegistry;
import io.gravitee.gateway.reactor.ReactableApi;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import lombok.CustomLog;

/**
 * The runtime overlays held by the gateway, by API, with what they contribute to the requests of their API. An overlay is
 * hidden once its window ends, even before the removal of its event, which only comes at the end of the next sync cycle.
 *
 * <p>Reads take no lock and are served on the request path: they never build anything. Contributions are built where
 * the deployed API is known, when an overlay is deployed or when its API is (re)deployed on this node, since building
 * may do I/O (a tracer resolves the host name). Writes come from the generic event subscriber and from the API
 * deployments, which run in parallel, so they are serialized here. Releasing may block (a tracer flushes its spans), so
 * it runs on a dedicated thread.</p>
 */
@CustomLog
public class DefaultRuntimeOverlayRegistry implements RuntimeOverlayRegistry, RuntimeOverlayContributions, AutoCloseable {

    /** Above the 10 s an OpenTelemetry SDK may take to shut down, so one pending tracer can still flush. */
    private static final long CLOSE_TIMEOUT_SECONDS = 15;

    private record Key(String environmentId, String kind, String id) {}

    private record HeldOverlay(Key key, Instant expiresAt, Object payload) {
        boolean isActive(Instant now) {
            return expiresAt == null || expiresAt.isAfter(now);
        }
    }

    /**
     * The contribution of an overlay to the API it targets, built for that API as deployed at {@code deployedAt}, or
     * nothing yet. {@code contribution} is {@code null} when the contributor gave none, or failed, for that deployment.
     */
    private record HeldContribution(String apiId, boolean built, Date deployedAt, RuntimeOverlayContribution contribution) {
        static HeldContribution notBuilt(String apiId) {
            return new HeldContribution(apiId, false, null, null);
        }

        /** Only a newer deployment replaces it: an older reactor still serving during a redeploy must not flip it back. */
        boolean isToBuildFor(Date apiDeployedAt) {
            if (!built) {
                return true;
            }
            if (apiDeployedAt == null) {
                return false;
            }
            return deployedAt == null || apiDeployedAt.after(deployedAt);
        }
    }

    /** Immutable lists, so a read never sees one being changed. An API without overlay has no entry. */
    private final Map<String, List<HeldOverlay>> overlaysByApi = new ConcurrentHashMap<>();
    /** The API of each held overlay, read only on writes: an update may move an overlay to another API. */
    private final Map<Key, String> apiByKey = new HashMap<>();
    /** One entry per held overlay, created by deploy and removed by undeploy. */
    private final Map<Key, HeldContribution> contributionsByKey = new ConcurrentHashMap<>();
    private final Map<String, RuntimeOverlayContributor<?, ?>> contributorsByKind = new HashMap<>();
    private final Clock clock;
    private final Function<String, ReactableApi<?>> deployedApis;
    private final Executor releaseExecutor;

    /**
     * @param deployedApis the API deployed on this node under an id, or {@code null} when there is none
     */
    public DefaultRuntimeOverlayRegistry(
        Clock clock,
        List<RuntimeOverlayContributor<?, ?>> contributors,
        Function<String, ReactableApi<?>> deployedApis
    ) {
        this(clock, contributors, deployedApis, Executors.newSingleThreadExecutor(DefaultRuntimeOverlayRegistry::releaseThread));
    }

    @VisibleForTesting
    DefaultRuntimeOverlayRegistry(
        Clock clock,
        List<RuntimeOverlayContributor<?, ?>> contributors,
        Function<String, ReactableApi<?>> deployedApis,
        Executor releaseExecutor
    ) {
        this.clock = clock;
        this.deployedApis = deployedApis;
        this.releaseExecutor = releaseExecutor;
        for (var contributor : contributors) {
            var kind = contributor.kind().name();
            if (contributorsByKind.putIfAbsent(kind, contributor) != null) {
                throw new IllegalStateException("Two runtime overlay contributors declare the kind [" + kind + "]");
            }
        }
    }

    private static Thread releaseThread(Runnable runnable) {
        var thread = new Thread(runnable, "gio-runtime-overlay-release");
        thread.setDaemon(true);
        return thread;
    }

    @Override
    public <T> List<RuntimeOverlay<T>> findActive(String apiId, RuntimeOverlayKind<T> kind) {
        var held = overlaysByApi.get(apiId);
        if (held == null) {
            return List.of();
        }
        var now = clock.instant();
        return held
            .stream()
            .filter(overlay -> overlay.key().kind().equals(kind.name()) && overlay.isActive(now))
            .map(overlay -> new RuntimeOverlay<>(overlay.key().id(), kind.payloadType().cast(overlay.payload())))
            .toList();
    }

    @Override
    public List<RuntimeOverlayContribution> activeFor(String apiId) {
        var held = overlaysByApi.get(apiId);
        if (held == null) {
            return List.of();
        }
        var now = clock.instant();
        var contributions = new ArrayList<RuntimeOverlayContribution>(held.size());
        for (var overlay : held) {
            var contribution = contributionsByKey.get(overlay.key());
            // An overlay moved to another API is still listed under the previous one until the move completes
            if (
                contribution != null && contribution.contribution() != null && contribution.apiId().equals(apiId) && overlay.isActive(now)
            ) {
                contributions.add(contribution.contribution());
            }
        }
        return contributions;
    }

    synchronized <T> void deploy(
        String environmentId,
        String apiId,
        RuntimeOverlayKind<T> kind,
        RuntimeOverlay<T> overlay,
        Instant expiresAt
    ) {
        var key = new Key(environmentId, kind.name(), overlay.id());
        var held = new HeldOverlay(key, expiresAt, overlay.payload());
        var previousApiId = apiByKey.put(key, apiId);
        var moved = !apiId.equals(previousApiId);
        if (moved) {
            var previous = contributionsByKey.put(key, HeldContribution.notBuilt(apiId));
            if (previous != null) {
                release(key, previous.contribution());
            }
        }
        overlaysByApi.compute(apiId, (id, overlays) -> {
            var updated = overlays == null ? new ArrayList<HeldOverlay>() : without(overlays, key);
            updated.add(held);
            return List.copyOf(updated);
        });
        if (previousApiId != null && moved) {
            removeFromApi(previousApiId, key);
        }
        var deployedApi = deployedApis.apply(apiId);
        if (deployedApi != null) {
            buildFor(held, deployedApi);
        }
    }

    synchronized void undeploy(String environmentId, String kind, String id) {
        var key = new Key(environmentId, kind, id);
        var apiId = apiByKey.remove(key);
        if (apiId != null) {
            removeFromApi(apiId, key);
            var held = contributionsByKey.remove(key);
            if (held != null) {
                release(key, held.contribution());
            }
        }
    }

    /**
     * Builds the contributions of the overlays held for an API deployed, or redeployed, on this node.
     */
    synchronized void apiDeployed(ReactableApi<?> api) {
        for (var overlay : overlaysByApi.getOrDefault(api.getId(), List.of())) {
            buildFor(overlay, api);
        }
    }

    /**
     * Releases the contributions of an API no longer deployed on this node. Its overlays stay held, to be built again if it
     * comes back.
     */
    synchronized void apiUndeployed(String apiId) {
        for (var overlay : overlaysByApi.getOrDefault(apiId, List.of())) {
            var previous = contributionsByKey.put(overlay.key(), HeldContribution.notBuilt(apiId));
            if (previous != null) {
                release(overlay.key(), previous.contribution());
            }
        }
    }

    /**
     * Releases every held contribution and waits for the pending releases, so the spans of an active session are flushed
     * when the gateway stops.
     */
    @Override
    public synchronized void close() {
        for (var key : List.copyOf(contributionsByKey.keySet())) {
            var held = contributionsByKey.remove(key);
            if (held != null) {
                release(key, held.contribution());
            }
        }
        if (releaseExecutor instanceof ExecutorService executorService) {
            executorService.shutdown();
            try {
                if (!executorService.awaitTermination(CLOSE_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                    log.warn("Runtime overlay contributions still being released after {} s", CLOSE_TIMEOUT_SECONDS);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                log.warn("Interrupted while waiting for the runtime overlay contributions to be released");
            }
        }
    }

    @VisibleForTesting
    int heldContributionCount() {
        return (int) contributionsByKey
            .values()
            .stream()
            .filter(held -> held.contribution() != null)
            .count();
    }

    private void buildFor(HeldOverlay overlay, ReactableApi<?> api) {
        var contributor = contributorsByKind.get(overlay.key().kind());
        var current = contributionsByKey.get(overlay.key());
        // Same as activeFor: a moved overlay is only built for its new API
        if (
            contributor == null ||
            current == null ||
            !current.apiId().equals(api.getId()) ||
            !contributor.apiType().isInstance(api) ||
            !overlay.isActive(clock.instant()) ||
            !current.isToBuildFor(api.getDeployedAt())
        ) {
            return;
        }
        var built = build(contributor, overlay, api);
        contributionsByKey.put(overlay.key(), new HeldContribution(api.getId(), true, api.getDeployedAt(), built));
        release(overlay.key(), current.contribution());
    }

    /** A failure is kept for the deployment: a newer deployment retries. */
    private static <T, A extends ReactableApi<?>> RuntimeOverlayContribution build(
        RuntimeOverlayContributor<T, A> contributor,
        HeldOverlay overlay,
        ReactableApi<?> api
    ) {
        var key = overlay.key();
        try {
            var runtimeOverlay = new RuntimeOverlay<>(key.id(), contributor.kind().payloadType().cast(overlay.payload()));
            return contributor.contribute(runtimeOverlay, contributor.apiType().cast(api)).orElse(null);
        } catch (RuntimeException e) {
            log.error("Unable to apply runtime overlay [{}] of kind [{}] to API [{}]", key.id(), key.kind(), api.getId(), e);
            return null;
        }
    }

    private void release(Key key, RuntimeOverlayContribution contribution) {
        var contributor = contributorsByKind.get(key.kind());
        if (contribution == null || contributor == null) {
            return;
        }
        Runnable task = () -> {
            try {
                contributor.release(contribution);
            } catch (RuntimeException e) {
                log.error("Unable to release the contribution of runtime overlay [{}] of kind [{}]", key.id(), key.kind(), e);
            }
        };
        try {
            releaseExecutor.execute(task);
        } catch (RejectedExecutionException e) {
            // Closed: the gateway is stopping, releasing in place cannot hold a request or an event anymore.
            task.run();
        }
    }

    private void removeFromApi(String apiId, Key key) {
        overlaysByApi.computeIfPresent(apiId, (id, overlays) -> {
            var remaining = without(overlays, key);
            return remaining.isEmpty() ? null : List.copyOf(remaining);
        });
    }

    private static List<HeldOverlay> without(List<HeldOverlay> overlays, Key key) {
        var remaining = new ArrayList<HeldOverlay>(overlays.size());
        for (var overlay : overlays) {
            if (!overlay.key().equals(key)) {
                remaining.add(overlay);
            }
        }
        return remaining;
    }
}
