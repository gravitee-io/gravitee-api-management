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
package io.gravitee.gateway.reactive.core.tls;

import java.time.Clock;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lock-free registry of per-environment TLS capture policies fed by {@code gateway.tls-capture} generic events.
 * Falls back to the node's static {@code gravitee.yml} default when an environment has no published policy.
 */
public class DefaultTlsCaptureRegistry implements TlsCaptureRegistry {

    private final Clock clock;
    private final boolean featureEnabled;
    private final TlsCapturePolicy defaultPolicy;
    private final ConcurrentHashMap<String, TlsCapturePolicy> overrides = new ConcurrentHashMap<>();

    public static DefaultTlsCaptureRegistry featureDisabled() {
        return new DefaultTlsCaptureRegistry(Clock.systemUTC(), false, TlsCapturePolicy.DISABLED);
    }

    public DefaultTlsCaptureRegistry(Clock clock, boolean featureEnabled, TlsCapturePolicy defaultPolicy) {
        this.clock = Objects.requireNonNull(clock, "clock");
        this.featureEnabled = featureEnabled;
        this.defaultPolicy = Objects.requireNonNull(defaultPolicy, "defaultPolicy");
    }

    @Override
    public TlsCapturePolicy policyFor(String environmentId) {
        if (!featureEnabled) {
            return TlsCapturePolicy.DISABLED;
        }
        var now = clock.instant();
        var effective = environmentId != null ? overrides.getOrDefault(environmentId, defaultPolicy) : defaultPolicy;
        return effective.isActiveAt(now) ? effective : TlsCapturePolicy.DISABLED;
    }

    public void upsert(String environmentId, TlsCapturePolicy policy) {
        if (!featureEnabled || environmentId == null || environmentId.isBlank() || policy == null) {
            return;
        }
        overrides.put(environmentId, policy);
    }

    public void remove(String environmentId) {
        if (environmentId == null || environmentId.isBlank()) {
            return;
        }
        overrides.remove(environmentId);
    }
}
