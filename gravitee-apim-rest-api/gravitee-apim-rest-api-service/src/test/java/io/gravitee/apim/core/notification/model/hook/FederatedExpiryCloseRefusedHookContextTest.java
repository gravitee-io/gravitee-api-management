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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import io.gravitee.rest.api.service.notification.ApiHook;
import io.gravitee.rest.api.service.notification.ApplicationHook;
import org.junit.jupiter.api.Test;

class FederatedExpiryCloseRefusedHookContextTest {

    @Test
    void should_tell_the_api_owners_which_expired_subscription_is_not_closed_and_why() {
        var context = new FederatedExpiryCloseRefusedApiHookContext("api-1", "app-1", "plan-1", "subscription-1", "refused");

        assertThat(context.getHook()).isEqualTo(ApiHook.FEDERATED_EXPIRY_CLOSE_REFUSED);
        assertThat(context.getProperties()).containsOnly(
            entry(HookContextEntry.API_ID, "api-1"),
            entry(HookContextEntry.APPLICATION_ID, "app-1"),
            entry(HookContextEntry.PLAN_ID, "plan-1"),
            entry(HookContextEntry.SUBSCRIPTION_ID, "subscription-1"),
            entry(HookContextEntry.CLOSE_REFUSAL_REASON, "refused")
        );
    }

    @Test
    void should_tell_the_application_owners_which_expired_subscription_is_not_closed_and_why() {
        var context = new FederatedExpiryCloseRefusedApplicationHookContext("app-1", "api-1", "plan-1", "subscription-1", "refused");

        assertThat(context.getHook()).isEqualTo(ApplicationHook.FEDERATED_EXPIRY_CLOSE_REFUSED);
        assertThat(context.getProperties()).containsOnly(
            entry(HookContextEntry.APPLICATION_ID, "app-1"),
            entry(HookContextEntry.API_ID, "api-1"),
            entry(HookContextEntry.PLAN_ID, "plan-1"),
            entry(HookContextEntry.SUBSCRIPTION_ID, "subscription-1"),
            entry(HookContextEntry.CLOSE_REFUSAL_REASON, "refused")
        );
    }
}
