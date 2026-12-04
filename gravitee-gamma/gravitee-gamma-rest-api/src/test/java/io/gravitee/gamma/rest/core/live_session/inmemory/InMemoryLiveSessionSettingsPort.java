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
package io.gravitee.gamma.rest.core.live_session.inmemory;

import io.gravitee.gamma.rest.core.live_session.port.service_provider.LiveSessionSettingsPort;

public class InMemoryLiveSessionSettingsPort implements LiveSessionSettingsPort {

    private static final long ONE_HOUR = 3_600_000;

    private static final int FIFTY_PATHS = 50;

    private long maxDuration = ONE_HOUR;
    private int maxPaths = FIFTY_PATHS;

    @Override
    public long maxDuration() {
        return maxDuration;
    }

    @Override
    public int maxPaths() {
        return maxPaths;
    }

    public void givenMaxDuration(long maxDuration) {
        this.maxDuration = maxDuration;
    }

    public void givenMaxPaths(int maxPaths) {
        this.maxPaths = maxPaths;
    }

    public void reset() {
        maxDuration = ONE_HOUR;
        maxPaths = FIFTY_PATHS;
    }
}
