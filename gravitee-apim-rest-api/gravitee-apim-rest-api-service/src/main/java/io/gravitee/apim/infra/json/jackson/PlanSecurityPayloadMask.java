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
package io.gravitee.apim.infra.json.jackson;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * Drops the security configuration of every plan held by a stored JSON payload, such as an API event or a promotion, and
 * keeps its security type.
 * <p>
 * Only a caller who can read the API gateway definition and its plans may receive the configuration: it can hold secrets
 * such as a JWT signing key.
 */
public final class PlanSecurityPayloadMask {

    private static final String PLANS = "plans";
    private static final String SECURITY = "security";
    private static final String V4_CONFIGURATION = "configuration";
    private static final String V2_SECURITY_DEFINITION = "securityDefinition";

    private PlanSecurityPayloadMask() {}

    public static String mask(String payload) {
        return StoredPayloadRewriter.rewrite(payload, PlanSecurityPayloadMask::dropPlanSecurityConfiguration);
    }

    private static boolean dropPlanSecurityConfiguration(ObjectNode node) {
        boolean dropped = false;
        for (JsonNode plan : node.path(PLANS)) {
            if (plan instanceof ObjectNode planObject) {
                dropped |= planObject.remove(V2_SECURITY_DEFINITION) != null;
                if (planObject.get(SECURITY) instanceof ObjectNode security) {
                    dropped |= security.remove(V4_CONFIGURATION) != null;
                }
            }
        }
        return dropped;
    }
}
