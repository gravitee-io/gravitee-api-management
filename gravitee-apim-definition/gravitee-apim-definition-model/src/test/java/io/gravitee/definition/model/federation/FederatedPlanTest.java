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

import io.gravitee.definition.model.v4.plan.PlanSecurity;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class FederatedPlanTest {

    @ParameterizedTest
    @CsvSource({ "mtls,true", "MTLS,true", "oauth2,false", "api-key,false" })
    void should_tell_an_mtls_plan(String securityType, boolean mtls) {
        var plan = FederatedPlan.builder().security(PlanSecurity.builder().type(securityType).build()).build();

        assertThat(plan.isMtls()).isEqualTo(mtls);
    }
}
