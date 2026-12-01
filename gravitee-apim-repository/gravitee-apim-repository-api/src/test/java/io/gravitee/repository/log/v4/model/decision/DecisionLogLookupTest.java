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
package io.gravitee.repository.log.v4.model.decision;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class DecisionLogLookupTest {

    @Test
    void holds_the_kind_the_api_and_the_event_by_name() {
        var lookup = DecisionLogLookup.builder().decisionPointType("routing").apiId("api-1").eventId("evt-1").build();

        assertThat(lookup).isEqualTo(new DecisionLogLookup("routing", "api-1", "evt-1", null));
    }

    @Test
    void reads_one_phase_when_given() {
        var lookup = DecisionLogLookup.builder().decisionPointType("authz").apiId("api-1").eventId("evt-1").phase("RESOLVED").build();

        assertThat(lookup.phase()).isEqualTo("RESOLVED");
    }

    @Test
    void refuses_a_blank_phase() {
        assertThatThrownBy(() -> DecisionLogLookup.builder().decisionPointType("authz").apiId("api-1").eventId("evt-1").phase(" ").build())
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("phase must not be blank");
    }

    @Test
    void refuses_a_lookup_without_a_kind() {
        assertThatThrownBy(() -> DecisionLogLookup.builder().apiId("api-1").eventId("evt-1").build())
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("decisionPointType must be given");
    }

    @Test
    void refuses_a_lookup_without_an_api() {
        assertThatThrownBy(() -> DecisionLogLookup.builder().decisionPointType("routing").apiId(" ").eventId("evt-1").build())
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("apiId must be given");
    }

    @Test
    void refuses_a_lookup_without_an_event() {
        assertThatThrownBy(() -> DecisionLogLookup.builder().decisionPointType("routing").apiId("api-1").eventId("").build())
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("eventId must be given");
    }
}
