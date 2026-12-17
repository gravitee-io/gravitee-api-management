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
package inmemory;

import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.tls_capture.model.TlsCaptureSettings;
import io.gravitee.apim.core.tls_capture.service_provider.TlsCaptureSettingsProvider;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class TlsCaptureSettingsProviderInMemory implements TlsCaptureSettingsProvider, InMemoryAlternative<TlsCaptureSettings> {

    private final Map<String, TlsCaptureSettings> storage = new ConcurrentHashMap<>();

    @Override
    public TlsCaptureSettings findByEnvironment(String environmentId) {
        return storage.getOrDefault(environmentId, TlsCaptureSettings.defaultDisabled());
    }

    @Override
    public TlsCaptureSettings save(TlsCaptureSettings settings, AuditInfo auditInfo) {
        storage.put(auditInfo.environmentId(), settings);
        return settings;
    }

    public void initWith(String environmentId, TlsCaptureSettings settings) {
        storage.put(environmentId, settings);
    }

    @Override
    public void initWith(List<TlsCaptureSettings> items) {
        storage.clear();
        if (items != null && !items.isEmpty()) {
            storage.put("DEFAULT", items.getFirst());
        }
    }

    @Override
    public void reset() {
        storage.clear();
    }

    @Override
    public List<TlsCaptureSettings> storage() {
        return List.copyOf(storage.values());
    }
}
