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

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(enumAsRef = true)
public enum AiHubPermission implements Permission {
    DEFINITION("DEFINITION", 1000),
    MEMBER("MEMBER", 1100),
    MODEL("MODEL", 1200),
    ROUTING("ROUTING", 1300),
    SYSTEM_MODEL("SYSTEM_MODEL", 1400),
    TOOL("TOOL", 1500),
    ACCESS("ACCESS", 1600),
    ACCESS_KEY("ACCESS_KEY", 1700),
    BUDGET("BUDGET", 1800),
    BUDGET_GRANT("BUDGET_GRANT", 1900),
    GUARDIAN("GUARDIAN", 2000),
    OBSERVABILITY("OBSERVABILITY", 2100);

    final String name;
    final int mask;

    AiHubPermission(String name, int mask) {
        this.name = name;
        this.mask = mask;
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public int getMask() {
        return mask;
    }
}
