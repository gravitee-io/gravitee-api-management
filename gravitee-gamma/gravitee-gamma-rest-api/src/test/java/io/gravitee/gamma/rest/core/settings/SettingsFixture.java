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
package io.gravitee.gamma.rest.core.settings;

import io.gravitee.gamma.rest.core.live_session.inmemory.InMemoryLiveSessionSettingsPort;
import io.gravitee.gamma.rest.core.settings.inmemory.InMemoryOtelStoragePort;
import io.gravitee.gamma.rest.core.settings.use_case.GetSettingsUseCase;

/** The settings use case, run for real against in-memory ports. */
public class SettingsFixture {

    public final InMemoryOtelStoragePort otelStorage = new InMemoryOtelStoragePort();
    public final InMemoryLiveSessionSettingsPort liveSessionSettings = new InMemoryLiveSessionSettingsPort();

    public final GetSettingsUseCase getSettings = new GetSettingsUseCase(otelStorage, liveSessionSettings);

    public void reset() {
        otelStorage.reset();
        liveSessionSettings.reset();
    }
}
