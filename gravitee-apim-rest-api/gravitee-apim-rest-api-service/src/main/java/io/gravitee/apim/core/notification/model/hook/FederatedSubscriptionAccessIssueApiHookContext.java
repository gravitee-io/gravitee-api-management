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
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;

/** Tells the API owners that the provider reports the access of a federated subscription in error, or no longer finds it. */
@EqualsAndHashCode(callSuper = true)
@Getter
@ToString(callSuper = true)
public class FederatedSubscriptionAccessIssueApiHookContext extends ApiHookContext {

    private final String applicationId;
    private final String planId;
    private final String subscriptionId;
    private final String status;
    private final String message;
    private final String registrationId;
    private final String accessRequestId;

    public FederatedSubscriptionAccessIssueApiHookContext(
        String apiId,
        String applicationId,
        String planId,
        String subscriptionId,
        String status,
        String message,
        String registrationId,
        String accessRequestId
    ) {
        super(ApiHook.FEDERATED_SUBSCRIPTION_ACCESS_ISSUE, apiId);
        this.applicationId = applicationId;
        this.planId = planId;
        this.subscriptionId = subscriptionId;
        this.status = status;
        this.message = message;
        this.registrationId = registrationId;
        this.accessRequestId = accessRequestId;
    }

    @Override
    protected Map<HookContextEntry, String> getChildProperties() {
        var properties = new EnumMap<HookContextEntry, String>(HookContextEntry.class);
        properties.put(HookContextEntry.APPLICATION_ID, applicationId);
        properties.put(HookContextEntry.PLAN_ID, planId);
        properties.put(HookContextEntry.SUBSCRIPTION_ID, subscriptionId);
        properties.put(HookContextEntry.PROVIDER_ACCESS_STATUS, status);
        if (message != null) {
            properties.put(HookContextEntry.PROVIDER_ACCESS_MESSAGE, message);
        }
        properties.put(HookContextEntry.PROVIDER_REGISTRATION_ID, registrationId);
        properties.put(HookContextEntry.PROVIDER_ACCESS_REQUEST_ID, accessRequestId);
        return properties;
    }
}
