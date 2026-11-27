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
package io.gravitee.rest.api.model.permissions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.util.Arrays;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class ApiPermissionTest {

    @Test
    void every_permission_has_its_own_mask() {
        var permissionsByMask = Arrays.stream(ApiPermission.values()).collect(Collectors.groupingBy(ApiPermission::getMask));

        assertThat(permissionsByMask.values()).allSatisfy(permissions -> assertThat(permissions).hasSize(1));
    }

    @Test
    void masks_are_persisted_in_roles_so_they_never_change() {
        assertThat(ApiPermission.values())
            .extracting(ApiPermission::getName, ApiPermission::getMask)
            .containsExactlyInAnyOrder(
                tuple("DEFINITION", 1000),
                tuple("PLAN", 1100),
                tuple("SUBSCRIPTION", 1200),
                tuple("MEMBER", 1300),
                tuple("METADATA", 1400),
                tuple("ANALYTICS", 1500),
                tuple("EVENT", 1600),
                tuple("HEALTH", 1700),
                tuple("LOG", 1800),
                tuple("DOCUMENTATION", 1900),
                tuple("GATEWAY_DEFINITION", 2000),
                tuple("RATING", 2100),
                tuple("RATING_ANSWER", 2200),
                tuple("AUDIT", 2300),
                tuple("DISCOVERY", 2400),
                tuple("NOTIFICATION", 2500),
                tuple("MESSAGE", 2600),
                tuple("ALERT", 2700),
                tuple("RESPONSE_TEMPLATES", 2800),
                tuple("REVIEWS", 2900),
                tuple("QUALITY_RULE", 3000),
                tuple("NATIVE_LOG", 3100),
                tuple("NATIVE_ANALYTICS", 3200),
                tuple("LIVE_SESSION", 3300)
            );
    }
}
