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
package io.gravitee.gamma.rest.infra.adapter;

import io.gravitee.gamma.rest.core.settings.port.service_provider.OtelStoragePort;
import lombok.RequiredArgsConstructor;
import org.springframework.core.env.Environment;

/**
 * Reads the repository types as the repository loader does ({@code RepositoryTypeReader} of gravitee-plugin-repository,
 * package-private): the legacy key {@code <scope>.type} first, which an environment variable such as
 * {@code gravitee_oteltraces_type} sets, then {@code repositories.<scope>.type}. A scope reads when the type read is
 * present, not empty and not {@code none}: the loader loads no repository for an absent or empty type, and an empty
 * legacy key does not send it to the other key.
 * <p>
 * The loader compares the type exactly, so {@code NONE} or a mistyped type loads nothing and still reads {@code true}.
 *
 * @author GraviteeSource Team
 */
@RequiredArgsConstructor
public class OtelStoragePortAdapter implements OtelStoragePort {

    private static final String TRACES = "otel-traces";
    private static final String LOGS = "otel-logs";
    private static final String NO_REPOSITORY = "none";

    private final Environment environment;

    @Override
    public boolean traceStorage() {
        return configured(TRACES);
    }

    @Override
    public boolean logStorage() {
        return configured(LOGS);
    }

    private boolean configured(String scope) {
        var legacyKey = scope + ".type";
        var type = environment.getProperty(legacyKey);
        if (type == null) {
            type = environment.getProperty("repositories." + legacyKey);
        }
        return type != null && !type.isEmpty() && !NO_REPOSITORY.equals(type);
    }
}
