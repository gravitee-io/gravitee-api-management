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
package io.gravitee.gamma.rest.core.settings.use_case;

import io.gravitee.apim.core.UseCase;
import io.gravitee.gamma.rest.core.live_session.port.service_provider.LiveSessionSettingsPort;
import io.gravitee.gamma.rest.core.settings.model.Settings;
import io.gravitee.gamma.rest.core.settings.port.service_provider.OtelStoragePort;
import lombok.RequiredArgsConstructor;

/** Reads the settings of an organization. */
@UseCase
@RequiredArgsConstructor
public class GetSettingsUseCase {

    private final OtelStoragePort otelStorage;
    private final LiveSessionSettingsPort liveSessionSettings;

    public Output execute(Input input) {
        return new Output(
            new Settings(
                new Settings.Otel(otelStorage.traceStorage(), otelStorage.logStorage()),
                new Settings.LiveSessions(liveSessionSettings.maxDuration())
            )
        );
    }

    /**
     * @param organizationId unused: every value is the installation's for now. Taken for the values an organization will
     *     set.
     */
    public record Input(String organizationId) {}

    public record Output(Settings settings) {}
}
