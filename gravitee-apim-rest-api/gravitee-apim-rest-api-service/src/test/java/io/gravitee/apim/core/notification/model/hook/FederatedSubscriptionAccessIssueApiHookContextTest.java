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
import org.junit.jupiter.api.Test;

class FederatedSubscriptionAccessIssueApiHookContextTest {

    @Test
    void should_carry_the_ids_status_and_message_of_the_access() {
        var context = new FederatedSubscriptionAccessIssueApiHookContext(
            "api-1",
            "application-1",
            "plan-1",
            "subscription-1",
            "ERROR",
            "quota exceeded",
            "registration-1",
            "access-request-1"
        );

        assertThat(context.getHook()).isEqualTo(ApiHook.FEDERATED_SUBSCRIPTION_ACCESS_ISSUE);
        assertThat(context.getProperties()).containsOnly(
            entry(HookContextEntry.API_ID, "api-1"),
            entry(HookContextEntry.APPLICATION_ID, "application-1"),
            entry(HookContextEntry.PLAN_ID, "plan-1"),
            entry(HookContextEntry.SUBSCRIPTION_ID, "subscription-1"),
            entry(HookContextEntry.PROVIDER_ACCESS_STATUS, "ERROR"),
            entry(HookContextEntry.PROVIDER_ACCESS_MESSAGE, "quota exceeded"),
            entry(HookContextEntry.PROVIDER_REGISTRATION_ID, "registration-1"),
            entry(HookContextEntry.PROVIDER_ACCESS_REQUEST_ID, "access-request-1")
        );
    }

    @Test
    void should_leave_out_a_message_the_provider_did_not_give() {
        var context = new FederatedSubscriptionAccessIssueApiHookContext(
            "api-1",
            "application-1",
            "plan-1",
            "subscription-1",
            "NOT_FOUND",
            null,
            "registration-1",
            "access-request-1"
        );

        assertThat(context.getProperties()).doesNotContainKey(HookContextEntry.PROVIDER_ACCESS_MESSAGE);
    }
}
