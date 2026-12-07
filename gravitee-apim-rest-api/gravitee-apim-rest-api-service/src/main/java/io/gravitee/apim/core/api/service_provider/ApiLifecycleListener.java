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
 * and deletes the live sessions of a deleted API, for one.
 *
 * <p>Implementations are collected from the Spring context, including the ones a Gamma module contributes, through
 * {@link ApiLifecycleNotifier}, and must be silent for the APIs they keep nothing for.
 *
 * @author GraviteeSource Team
 */
public interface ApiLifecycleListener {
    /**
     * Called before an API is deleted, while it is still stored. A failure fails the deletion: the API stays stored, and
     * replaying the deletion calls the listener again.
     *
     * @param apiId the API about to be deleted
     * @param auditInfo the organization, the environment and the user of the deletion
     */
    void onApiDeleted(String apiId, AuditInfo auditInfo);
}
