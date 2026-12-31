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

import io.gravitee.rest.api.service.notification.ApplicationHook;
import java.util.EnumMap;
import java.util.Map;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;

/** Tells the application owners that the close of an expired federated subscription was refused, and why. */
@EqualsAndHashCode(callSuper = true)
@Getter
@ToString(callSuper = true)
public class FederatedExpiryCloseRefusedApplicationHookContext extends ApplicationHookContext {

    private final String apiId;
    private final String planId;
    private final String subscriptionId;
    private final String refusalReason;

    public FederatedExpiryCloseRefusedApplicationHookContext(
        String applicationId,
        String apiId,
        String planId,
        String subscriptionId,
        String refusalReason
    ) {
        super(ApplicationHook.FEDERATED_EXPIRY_CLOSE_REFUSED, applicationId);
        this.apiId = apiId;
        this.planId = planId;
        this.subscriptionId = subscriptionId;
        this.refusalReason = refusalReason;
    }

    @Override
    protected Map<HookContextEntry, String> getChildProperties() {
        var properties = new EnumMap<HookContextEntry, String>(HookContextEntry.class);
        properties.put(HookContextEntry.API_ID, apiId);
        properties.put(HookContextEntry.PLAN_ID, planId);
        properties.put(HookContextEntry.SUBSCRIPTION_ID, subscriptionId);
        properties.put(HookContextEntry.CLOSE_REFUSAL_REASON, refusalReason);
        return properties;
    }
}
