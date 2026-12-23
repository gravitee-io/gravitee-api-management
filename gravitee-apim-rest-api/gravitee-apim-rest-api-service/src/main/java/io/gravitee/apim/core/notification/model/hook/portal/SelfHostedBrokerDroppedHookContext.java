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
package io.gravitee.apim.core.notification.model.hook.portal;

import io.gravitee.apim.core.notification.model.hook.HookContextEntry;
import io.gravitee.rest.api.service.notification.PortalHook;
import java.util.Map;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;

/** A status sync found a broker declared self-hosted in Solace Cloud and dropped its declaration. */
@Getter
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class SelfHostedBrokerDroppedHookContext extends PortalHookContext {

    private final String integrationId;
    private final String messagingServiceId;

    public SelfHostedBrokerDroppedHookContext(String integrationId, String messagingServiceId) {
        super(PortalHook.SELF_HOSTED_BROKER_DROPPED);
        this.integrationId = integrationId;
        this.messagingServiceId = messagingServiceId;
    }

    @Override
    protected Map<HookContextEntry, String> getChildProperties() {
        return Map.of(HookContextEntry.INTEGRATION_ID, integrationId, HookContextEntry.MESSAGING_SERVICE_ID, messagingServiceId);
    }
}
