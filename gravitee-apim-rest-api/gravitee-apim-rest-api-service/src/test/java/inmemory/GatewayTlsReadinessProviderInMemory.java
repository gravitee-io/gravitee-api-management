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

import io.gravitee.apim.core.tls_capture.model.GatewayTlsReadiness;
import io.gravitee.apim.core.tls_capture.service_provider.GatewayTlsReadinessProvider;
import java.util.ArrayList;
import java.util.List;

public class GatewayTlsReadinessProviderInMemory implements GatewayTlsReadinessProvider, InMemoryAlternative<GatewayTlsReadiness> {

    private final List<GatewayTlsReadiness> storage = new ArrayList<>();

    @Override
    public List<GatewayTlsReadiness> listGateways(String organizationId, String environmentId, boolean captureActive) {
        return storage
            .stream()
            .map(gw ->
                new GatewayTlsReadiness(
                    gw.id(),
                    gw.hostname(),
                    gw.ip(),
                    gw.version(),
                    gw.javaVersion(),
                    gw.operatingSystem(),
                    gw.tags(),
                    gw.startedAt(),
                    gw.lastHeartbeatAt(),
                    gw.state(),
                    gw.pqcCapable(),
                    gw.pqcCapabilityReason(),
                    captureActive && "started".equalsIgnoreCase(gw.state())
                )
            )
            .toList();
    }

    @Override
    public void initWith(List<GatewayTlsReadiness> items) {
        storage.clear();
        if (items != null) {
            storage.addAll(items);
        }
    }

    @Override
    public void reset() {
        storage.clear();
    }

    @Override
    public List<GatewayTlsReadiness> storage() {
        return List.copyOf(storage);
    }
}
