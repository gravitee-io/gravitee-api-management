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
package io.gravitee.apim.infra.domain_service.federated_subscription_status;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

@SpringJUnitConfig(FederatedAccessPropertiesImpl.class)
@TestPropertySource(
    properties = {
        "integration.providerAccess.approvalWaitBoundMinutes=7",
        "integration.providerAccess.closeRequestWindowMinutes=3",
        "integration.providerAccess.heldApprovalNoticeHours=6",
        "integration.providerAccess.failedApprovalMarginMinutes=2",
    }
)
class FederatedAccessPropertiesImplTest {

    @Autowired
    FederatedAccessPropertiesImpl properties;

    @Test
    void should_read_the_provider_access_durations_from_the_configuration() {
        assertThat(properties.approvalWaitBound()).isEqualTo(Duration.ofMinutes(7));
        assertThat(properties.closeRequestWindow()).isEqualTo(Duration.ofMinutes(3));
        assertThat(properties.heldApprovalNotice()).isEqualTo(Duration.ofHours(6));
        assertThat(properties.failedApprovalMargin()).isEqualTo(Duration.ofMinutes(2));
    }

    @Test
    void should_read_a_negative_failed_approval_margin_as_none() {
        assertThat(new FederatedAccessPropertiesImpl(15, 5, 24, -3).failedApprovalMargin()).isZero();
    }
}
