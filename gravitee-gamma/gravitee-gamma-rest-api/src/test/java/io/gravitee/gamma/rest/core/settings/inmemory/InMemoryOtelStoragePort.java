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
package io.gravitee.gamma.rest.core.settings.inmemory;

import io.gravitee.gamma.rest.core.settings.port.service_provider.OtelStoragePort;

public class InMemoryOtelStoragePort implements OtelStoragePort {

    private boolean traceStorage;
    private boolean logStorage;

    @Override
    public boolean traceStorage() {
        return traceStorage;
    }

    @Override
    public boolean logStorage() {
        return logStorage;
    }

    public void givenTraceStorage(boolean traceStorage) {
        this.traceStorage = traceStorage;
    }

    public void givenLogStorage(boolean logStorage) {
        this.logStorage = logStorage;
    }

    public void reset() {
        traceStorage = false;
        logStorage = false;
    }
}
