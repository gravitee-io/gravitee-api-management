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
package io.gravitee.repository.jdbc.management.model;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class JdbcIntegrationTest {

    @Test
    void should_read_an_agent_state_with_a_field_this_version_does_not_know() throws Exception {
        var state = JdbcIntegration.readAgentState("{\"identityReported\":true,\"recordedOrganizationId\":\"org-1\",\"newerField\":1}");

        assertThat(state.isIdentityReported()).isTrue();
        assertThat(state.getRecordedOrganizationId()).isEqualTo("org-1");
    }
}
