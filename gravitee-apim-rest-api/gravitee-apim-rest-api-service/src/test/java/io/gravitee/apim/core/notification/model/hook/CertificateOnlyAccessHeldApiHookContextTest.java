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

class CertificateOnlyAccessHeldApiHookContextTest {

    @Test
    void should_carry_the_api_the_hold_reason_and_its_issues() {
        var context = new CertificateOnlyAccessHeldApiHookContext(
            "api-1",
            "certificate-only access is not confirmed: reason",
            "NOT_READ,NOT_RESOLVED"
        );

        assertThat(context.getHook()).isEqualTo(ApiHook.FEDERATED_CERTIFICATE_ONLY_NOT_CONFIRMED);
        assertThat(context.getProperties()).containsOnly(
            entry(HookContextEntry.API_ID, "api-1"),
            entry(HookContextEntry.CERTIFICATE_ONLY_HOLD_REASON, "certificate-only access is not confirmed: reason"),
            entry(HookContextEntry.CERTIFICATE_ONLY_HOLD_ISSUES, "NOT_READ,NOT_RESOLVED")
        );
    }
}
