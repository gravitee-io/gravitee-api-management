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

class EventTypeBridgeCompatibilityTest {

    // The EventType names that 4.13 and 4.14 gateways use through this bridge server; 4.12 names are among them.
    private static final List<String> GATEWAY_4_13_AND_4_14_EVENT_TYPES = List.of(
        "PUBLISH_API",
        "PUBLISH_API_RESULT",
        "UNPUBLISH_API",
        "UNPUBLISH_API_RESULT",
        "START_API",
        "STOP_API",
        "GATEWAY_STARTED",
        "GATEWAY_STOPPED",
        "PUBLISH_DICTIONARY",
        "UNPUBLISH_DICTIONARY",
        "START_DICTIONARY",
        "STOP_DICTIONARY",
        "PUBLISH_ORGANIZATION",
        "PUBLISH_ORGANIZATION_LICENSE",
        "DEBUG_API",
        "DEPLOY_SHARED_POLICY_GROUP",
        "UNDEPLOY_SHARED_POLICY_GROUP",
        "DEPLOY_API_PRODUCT",
        "UNDEPLOY_API_PRODUCT",
        "DEPLOY_CLUSTER",
        "UNDEPLOY_CLUSTER",
        "PUBLISH_AUTHZ_POLICY",
        "UNPUBLISH_AUTHZ_POLICY",
        "PUBLISH_AUTHZ_ENTITY",
        "UNPUBLISH_AUTHZ_ENTITY",
        "PUBLISH_AUTHZ_PDP",
        "UNPUBLISH_AUTHZ_PDP",
        "PUBLISH_AUTHZ_SCHEMA",
        "UNPUBLISH_AUTHZ_SCHEMA",
        "PUBLISH_CREDENTIAL",
        "UNPUBLISH_CREDENTIAL",
        "PUBLISH_GENERIC_EVENT",
        "UNPUBLISH_GENERIC_EVENT"
    );

    @Test
    void should_keep_every_event_type_a_4_13_or_4_14_gateway_can_request_through_the_bridge() {
        Set<String> current = Arrays.stream(EventType.values()).map(Enum::name).collect(Collectors.toSet());

        assertThat(current)
            .as("The bridge server rejects the whole gateway sync when a requested event type is unknown")
            .containsAll(GATEWAY_4_13_AND_4_14_EVENT_TYPES);
    }
}
