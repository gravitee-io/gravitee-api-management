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

/** Tells the API owners that mTLS is held on the provider product of their federated API, and why. */
@EqualsAndHashCode(callSuper = true)
@Getter
@ToString(callSuper = true)
public class CertificateOnlyAccessHeldApiHookContext extends ApiHookContext {

    private final String holdReason;
    private final String holdIssues;

    /**
     * @param holdReason why mTLS is held, one message per broker
     * @param holdIssues the kinds of issue behind it, comma-separated, so the notice gives the remedy of each
     */
    public CertificateOnlyAccessHeldApiHookContext(String apiId, String holdReason, String holdIssues) {
        super(ApiHook.FEDERATED_CERTIFICATE_ONLY_NOT_CONFIRMED, apiId);
        this.holdReason = holdReason;
        this.holdIssues = holdIssues;
    }

    @Override
    protected Map<HookContextEntry, String> getChildProperties() {
        var properties = new EnumMap<HookContextEntry, String>(HookContextEntry.class);
        properties.put(HookContextEntry.CERTIFICATE_ONLY_HOLD_REASON, holdReason);
        properties.put(HookContextEntry.CERTIFICATE_ONLY_HOLD_ISSUES, holdIssues);
        return properties;
    }
}
