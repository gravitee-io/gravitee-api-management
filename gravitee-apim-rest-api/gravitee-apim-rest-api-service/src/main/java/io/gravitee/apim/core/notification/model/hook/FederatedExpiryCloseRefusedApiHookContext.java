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

/** Tells the API owners that the close of an expired federated subscription was refused, and why. */
@EqualsAndHashCode(callSuper = true)
@Getter
@ToString(callSuper = true)
public class FederatedExpiryCloseRefusedApiHookContext extends ApiHookContext {

    private final String applicationId;
    private final String planId;
    private final String subscriptionId;
    private final String refusalReason;

    public FederatedExpiryCloseRefusedApiHookContext(
        String apiId,
        String applicationId,
        String planId,
        String subscriptionId,
        String refusalReason
    ) {
        super(ApiHook.FEDERATED_EXPIRY_CLOSE_REFUSED, apiId);
        this.applicationId = applicationId;
        this.planId = planId;
        this.subscriptionId = subscriptionId;
        this.refusalReason = refusalReason;
    }

    @Override
    protected Map<HookContextEntry, String> getChildProperties() {
        var properties = new EnumMap<HookContextEntry, String>(HookContextEntry.class);
        properties.put(HookContextEntry.APPLICATION_ID, applicationId);
        properties.put(HookContextEntry.PLAN_ID, planId);
        properties.put(HookContextEntry.SUBSCRIPTION_ID, subscriptionId);
        properties.put(HookContextEntry.CLOSE_REFUSAL_REASON, refusalReason);
        return properties;
    }
}
