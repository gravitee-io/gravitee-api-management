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
package io.gravitee.apim.core.notification.model.hook;

import io.gravitee.rest.api.service.notification.ApiHook;
import java.util.EnumMap;
import java.util.Map;

public class SubscriptionRejectedApiHookContext extends ApiHookContext {

    private final String applicationId;
    private final String planId;
    private final String subscriptionId;
    private final String applicationPrimaryOwner;
    private final String integrationError;

    public SubscriptionRejectedApiHookContext(
        String referenceId,
        String applicationId,
        String planId,
        String subscriptionId,
        String applicationPrimaryOwner
    ) {
        this(referenceId, applicationId, planId, subscriptionId, applicationPrimaryOwner, null);
    }

    /**
     * @param integrationError the full error of the federation agent that failed the subscription, if any: it goes to the
     *                         API owners, never to the application side.
     */
    public SubscriptionRejectedApiHookContext(
        String referenceId,
        String applicationId,
        String planId,
        String subscriptionId,
        String applicationPrimaryOwner,
        String integrationError
    ) {
        super(ApiHook.SUBSCRIPTION_REJECTED, referenceId);
        this.applicationId = applicationId;
        this.planId = planId;
        this.subscriptionId = subscriptionId;
        this.applicationPrimaryOwner = applicationPrimaryOwner;
        this.integrationError = integrationError;
    }

    @Override
    protected Map<HookContextEntry, String> getChildProperties() {
        var properties = new EnumMap<HookContextEntry, String>(HookContextEntry.class);
        properties.put(HookContextEntry.APPLICATION_ID, applicationId);
        properties.put(HookContextEntry.PLAN_ID, planId);
        properties.put(HookContextEntry.SUBSCRIPTION_ID, subscriptionId);
        properties.put(HookContextEntry.OWNER, applicationPrimaryOwner);
        if (integrationError != null) {
            properties.put(HookContextEntry.INTEGRATION_ERROR, integrationError);
        }
        return properties;
    }
}
