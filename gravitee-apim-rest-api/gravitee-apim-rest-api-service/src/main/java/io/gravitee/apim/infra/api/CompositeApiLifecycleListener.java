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
package io.gravitee.apim.infra.api;

import io.gravitee.apim.core.api.service_provider.ApiLifecycleListener;
import io.gravitee.apim.core.api.service_provider.ApiLifecycleNotifier;
import io.gravitee.apim.core.audit.model.AuditInfo;
import lombok.CustomLog;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

/**
 * Tells every {@link ApiLifecycleListener} the context holds, so what a module keeps for an API, the live sessions of the
 * Gamma host among them, follows the lifecycle of that API.
 *
 * <p>The failure of a listener on a stop is logged and the next listeners are still called, and a failure to resolve the
 * listeners is logged too, so a debug feature does not keep an API running, except inside a JDBC transaction, as the v1
 * stop always is (see {@link ApiLifecycleListener#onApiStopped}). On a deletion it is raised, so the API stays stored
 * and the deletion can be replayed.
 *
 * <p>An {@link ObjectProvider} and not a collection, as in {@code CompositeApiDeploymentValidator}: a Gamma module
 * registers its beans in this context after the context is refreshed, and only a provider resolves them on every call.
 *
 * @author GraviteeSource Team
 */
@CustomLog
@Service
public class CompositeApiLifecycleListener implements ApiLifecycleNotifier {

    private final ObjectProvider<ApiLifecycleListener> listeners;

    public CompositeApiLifecycleListener(ObjectProvider<ApiLifecycleListener> listeners) {
        this.listeners = listeners;
    }

    @Override
    public void onApiStopped(String apiId, AuditInfo auditInfo) {
        try {
            listeners.orderedStream().forEach(listener -> tellTheStop(listener, apiId, auditInfo));
        } catch (RuntimeException e) {
            log.warn("Lifecycle listeners could not be resolved for the stop of API {}", apiId, e);
        }
    }

    private static void tellTheStop(ApiLifecycleListener listener, String apiId, AuditInfo auditInfo) {
        try {
            listener.onApiStopped(apiId, auditInfo);
        } catch (RuntimeException e) {
            log.warn("Lifecycle listener {} failed on the stop of API {}", listener.getClass().getName(), apiId, e);
        }
    }

    @Override
    public void onApiDeleted(String apiId, AuditInfo auditInfo) {
        listeners.orderedStream().forEach(listener -> listener.onApiDeleted(apiId, auditInfo));
    }
}
