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

import io.gravitee.gateway.api.runtimeoverlay.RuntimeOverlay;
import io.gravitee.gateway.api.runtimeoverlay.RuntimeOverlayKind;
import io.gravitee.gateway.api.runtimeoverlay.RuntimeOverlayRegistry;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The runtime overlays held by the gateway, by API. Reads take no lock and are served on the request path; writes come
 * from {@link RuntimeOverlayEventSubscriber}, one at a time, since the generic event manager calls its subscribers under
 * its own lock. An overlay is hidden once its window ends, even before the removal of its event, which only comes at the
 * end of the next sync cycle.
 */
public class DefaultRuntimeOverlayRegistry implements RuntimeOverlayRegistry {

    private record Key(String environmentId, String kind, String id) {}

    private record HeldOverlay(Key key, Instant expiresAt, Object payload) {
        boolean isActive(Instant now) {
            return expiresAt == null || expiresAt.isAfter(now);
        }
    }

    /** Immutable lists, so a read never sees one being changed. An API without overlay has no entry. */
    private final Map<String, List<HeldOverlay>> overlaysByApi = new ConcurrentHashMap<>();
    /** The API of each held overlay, read only on writes: an update may move an overlay to another API. */
    private final Map<Key, String> apiByKey = new HashMap<>();
    private final Clock clock;

    public DefaultRuntimeOverlayRegistry(Clock clock) {
        this.clock = clock;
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

    <T> void deploy(String environmentId, String apiId, RuntimeOverlayKind<T> kind, RuntimeOverlay<T> overlay, Instant expiresAt) {
        var key = new Key(environmentId, kind.name(), overlay.id());
        var held = new HeldOverlay(key, expiresAt, overlay.payload());
        var previousApiId = apiByKey.put(key, apiId);
        overlaysByApi.compute(apiId, (id, overlays) -> {
            var updated = overlays == null ? new ArrayList<HeldOverlay>() : without(overlays, key);
            updated.add(held);
            return List.copyOf(updated);
        });
        if (previousApiId != null && !previousApiId.equals(apiId)) {
            removeFromApi(previousApiId, key);
        }
    }

    void undeploy(String environmentId, String kind, String id) {
        var key = new Key(environmentId, kind, id);
        var apiId = apiByKey.remove(key);
        if (apiId != null) {
            removeFromApi(apiId, key);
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
