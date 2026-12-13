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
package io.gravitee.definition.model.federation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.gravitee.definition.model.v4.plan.PlanSecurity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class SubscriptionParameterTest {

    @Test
    void should_carry_the_common_name_of_an_mtls_subscription() {
        var parameter = SubscriptionParameter.mtls("consumer-alpha", plan("mtls"));

        assertThat(parameter).isInstanceOf(SubscriptionParameter.Mtls.class);
        assertThat(((SubscriptionParameter.Mtls) parameter).commonName()).isEqualTo("consumer-alpha");
    }

    @Test
    void should_refuse_an_mtls_subscription_to_another_plan() {
        var plan = plan("oauth2");

        assertThatThrownBy(() -> SubscriptionParameter.mtls("consumer-alpha", plan)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = { "  " })
    void should_refuse_an_mtls_subscription_without_common_name(String commonName) {
        var plan = plan("mtls");

        assertThatThrownBy(() -> SubscriptionParameter.mtls(commonName, plan)).isInstanceOf(IllegalArgumentException.class);
    }

    private static FederatedPlan plan(String securityType) {
        return FederatedPlan.builder().security(PlanSecurity.builder().type(securityType).build()).build();
    }
}
