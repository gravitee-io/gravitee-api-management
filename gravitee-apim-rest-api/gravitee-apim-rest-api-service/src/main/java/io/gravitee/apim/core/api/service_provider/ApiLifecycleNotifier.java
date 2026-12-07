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
package io.gravitee.apim.core.api.service_provider;

import io.gravitee.apim.core.audit.model.AuditInfo;

/**
 * Tells every {@link ApiLifecycleListener} the platform holds that the lifecycle of an API changes, so the core reaches
 * what each module keeps for an API without knowing which modules are installed.
 *
 * @author GraviteeSource Team
 */
public interface ApiLifecycleNotifier {
    /**
     * The failure of a listener is logged and the stop goes on: the listeners after it are still called. Inside a JDBC
     * transaction, as the v1 stop always is, a failed statement of a listener can still roll the stop back.
     *
     * @see ApiLifecycleListener#onApiStopped(String, AuditInfo)
     */
    void onApiStopped(String apiId, AuditInfo auditInfo);

    /**
     * @see ApiLifecycleListener#onApiDeleted(String, AuditInfo)
     * @throws RuntimeException the failure of the first listener that fails; the listeners after it are not called.
     */
    void onApiDeleted(String apiId, AuditInfo auditInfo);
}
