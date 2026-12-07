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
 * What a module does about the records it keeps for an API when the lifecycle of that API changes: the Gamma host ends
 * the running live session of a stopped API, and ends and deletes the live sessions of a deleted API, for one.
 *
 * <p>Implementations are collected from the Spring context, including the ones a Gamma module contributes, through
 * {@link ApiLifecycleNotifier}, and must be silent for the APIs they keep nothing for.
 *
 * @author GraviteeSource Team
 */
public interface ApiLifecycleListener {
    /**
     * Called after an API is stopped: its lifecycle is stored and its {@code STOP_API} event sent, when the API reaches
     * the gateways through the repository. A failure is logged and the stop goes on: the listeners after it are still
     * called. On a JDBC repository, a stop made inside a transaction joins it, so a failed statement of a listener can
     * still roll the stop back. The v1 stop always runs inside one, the transaction of the legacy services, and so do
     * the CRD import and the API products.
     *
     * @param apiId the API stopped
     * @param auditInfo the organization, the environment and the user of the stop
     */
    default void onApiStopped(String apiId, AuditInfo auditInfo) {}

    /**
     * Called before an API is deleted, while it is still stored. A failure fails the deletion: the API stays stored, and
     * replaying the deletion calls the listener again.
     *
     * @param apiId the API about to be deleted
     * @param auditInfo the organization, the environment and the user of the deletion
     */
    void onApiDeleted(String apiId, AuditInfo auditInfo);
}
