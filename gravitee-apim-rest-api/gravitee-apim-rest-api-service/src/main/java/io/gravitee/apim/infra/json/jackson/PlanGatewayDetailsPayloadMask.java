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

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;

/**
 * Removes the plan gateway details (security configuration, flows, paths, selection rule, tags and excluded groups) from the plans of
 * an exported API definition, for a caller without API_PLAN[READ] and API_GATEWAY_DEFINITION[READ]. It reads both the v1 export
 * ({@code securityDefinition}, {@code selection_rule}...) and the v4 export ({@code security.configuration}, {@code selectionRule}...).
 * <p>
 * The keys are removed rather than emptied: a definition imported back over the API then leaves them unchanged instead of clearing
 * them.
 */
public final class PlanGatewayDetailsPayloadMask {

    private static final JsonMapper MAPPER = JsonMapperFactory.build();
    private static final String PLANS = "plans";
    private static final String SECURITY = "security";
    private static final String SECURITY_CONFIGURATION = "configuration";
    private static final List<String> GATEWAY_DETAILS = List.of(
        "securityDefinition",
        "flows",
        "paths",
        "selectionRule",
        "selection_rule",
        "tags",
        "excludedGroups",
        "excluded_groups"
    );

    private PlanGatewayDetailsPayloadMask() {}

    public static String mask(String definition) {
        if (definition == null) {
            return null;
        }
        try {
            JsonNode document = MAPPER.readTree(definition);
            return mask(document) ? document.toString() : definition;
        } catch (JsonProcessingException e) {
            // Text that is not an API definition holds no plan
            return definition;
        }
    }

    /**
     * @return whether a plan held gateway details, so that a definition without any is returned exactly as given
     */
    private static boolean mask(JsonNode definition) {
        boolean masked = false;
        for (JsonNode plan : definition.path(PLANS)) {
            if (plan instanceof ObjectNode planObject) {
                int fields = planObject.size();
                planObject.remove(GATEWAY_DETAILS);
                masked |= planObject.size() != fields;
                if (planObject.get(SECURITY) instanceof ObjectNode security) {
                    masked |= security.remove(SECURITY_CONFIGURATION) != null;
                }
            }
        }
        return masked;
    }
}
