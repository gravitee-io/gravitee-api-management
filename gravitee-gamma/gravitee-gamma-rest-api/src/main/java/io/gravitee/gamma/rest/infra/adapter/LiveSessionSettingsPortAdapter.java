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

import static io.gravitee.rest.api.model.parameters.Key.LIVE_SESSIONS_MAX_DURATION;
import static io.gravitee.rest.api.model.parameters.Key.LIVE_SESSIONS_MAX_PATHS;

import io.gravitee.apim.core.parameters.model.ParameterContext;
import io.gravitee.apim.core.parameters.query_service.ParametersQueryService;
import io.gravitee.gamma.rest.core.live_session.port.service_provider.LiveSessionSettingsPort;
import io.gravitee.rest.api.model.parameters.ParameterReferenceType;
import java.util.Optional;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;

/**
 * Reads the live session settings from the configuration of the installation.
 *
 * @author GraviteeSource Team
 */
@CustomLog
@RequiredArgsConstructor
public class LiveSessionSettingsPortAdapter implements LiveSessionSettingsPort {

    private static final ParameterContext SYSTEM = new ParameterContext(null, null, ParameterReferenceType.SYSTEM);

    private final ParametersQueryService parametersQueryService;

    @Override
    public long maxDuration() {
        var value = parametersQueryService.findAsString(LIVE_SESSIONS_MAX_DURATION, SYSTEM);
        return positive(value).orElseGet(() -> {
            log.warn(
                "Ignoring the value [{}] of [{}], which is not a positive number of milliseconds. Using the default, {}.",
                value,
                LIVE_SESSIONS_MAX_DURATION.key(),
                LIVE_SESSIONS_MAX_DURATION.defaultValue()
            );
            return Long.valueOf(LIVE_SESSIONS_MAX_DURATION.defaultValue());
        });
    }

    @Override
    public int maxPaths() {
        var value = parametersQueryService.findAsString(LIVE_SESSIONS_MAX_PATHS, SYSTEM);
        return positive(value)
            .filter(maxPaths -> maxPaths <= Integer.MAX_VALUE)
            .map(Long::intValue)
            .orElseGet(() -> {
                log.warn(
                    "Ignoring the value [{}] of [{}], which is not a positive number of paths. Using the default, {}.",
                    value,
                    LIVE_SESSIONS_MAX_PATHS.key(),
                    LIVE_SESSIONS_MAX_PATHS.defaultValue()
                );
                return Integer.valueOf(LIVE_SESSIONS_MAX_PATHS.defaultValue());
            });
    }

    private static Optional<Long> positive(String value) {
        try {
            return Optional.of(Long.valueOf(value == null ? "" : value.trim())).filter(duration -> duration > 0);
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }
}
