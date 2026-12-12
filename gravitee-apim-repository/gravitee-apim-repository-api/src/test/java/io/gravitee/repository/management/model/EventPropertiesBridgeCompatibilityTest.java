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
package io.gravitee.repository.management.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class EventPropertiesBridgeCompatibilityTest {

    // The EventProperties names that 4.13 and 4.14 gateways use through this bridge server; 4.12 names are among them.
    private static final List<String> GATEWAY_4_13_AND_4_14_EVENT_PROPERTIES = List.of(
        "ID",
        "API_ID",
        "SHARED_POLICY_GROUP_ID",
        "API_PRODUCT_ID",
        "CLUSTER_ID",
        "DICTIONARY_ID",
        "ORIGIN",
        "USER",
        "DEPLOYMENT_LABEL",
        "DEPLOYMENT_NUMBER",
        "ORGANIZATION_ID",
        "API_DEBUG_STATUS",
        "GATEWAY_ID",
        "AUTHZ_POLICY_ID",
        "AUTHZ_ENTITY_ID",
        "AUTHZ_PDP_ID",
        "AUTHZ_SCHEMA_ID",
        "CREDENTIAL_ID",
        "GENERIC_EVENT_ID",
        "GENERIC_EVENT_KIND"
    );

    @Test
    void should_keep_every_event_property_a_4_13_or_4_14_gateway_can_send_through_the_bridge() {
        Set<String> current = Arrays.stream(Event.EventProperties.values()).map(Enum::name).collect(Collectors.toSet());

        assertThat(current)
            .as("The bridge server drops a property name it does not know, and then searches events without grouping on it")
            .containsAll(GATEWAY_4_13_AND_4_14_EVENT_PROPERTIES);
    }
}
