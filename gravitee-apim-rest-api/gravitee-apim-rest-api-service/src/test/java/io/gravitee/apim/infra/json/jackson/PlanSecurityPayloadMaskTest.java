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

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class PlanSecurityPayloadMaskTest {

    private static final String JWT_CONFIGURATION = """
        {"signature":"HMAC_HS256","publicKeyResolver":"GIVEN_KEY","resolverParameter":"signing-key"}""";

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void should_drop_the_v4_plan_security_configuration_inside_the_serialized_definition_of_a_deployment_event() throws Exception {
        var definition = """
            {"id":"api","plans":[{"id":"plan","security":{"type":"jwt","configuration":%s}}]}""".formatted(JWT_CONFIGURATION);
        var payload = mapper.createObjectNode().put("id", "api").put("definition", definition).toString();

        var masked = mapper.readTree(PlanSecurityPayloadMask.mask(payload));

        JsonNode maskedDefinition = mapper.readTree(masked.get("definition").asText());
        assertThat(maskedDefinition.at("/plans/0/security")).isEqualTo(mapper.readTree("{\"type\":\"jwt\"}"));
        assertThat(maskedDefinition.at("/plans/0/id").asText()).isEqualTo("plan");
        assertThat(masked.get("id").asText()).isEqualTo("api");
    }

    @Test
    void should_drop_the_v2_plan_security_definition_inside_the_serialized_definition_of_a_deployment_event() throws Exception {
        var plan = mapper.createObjectNode().put("id", "plan").put("security", "JWT").put("securityDefinition", JWT_CONFIGURATION);
        var definition = mapper.createObjectNode();
        definition.putArray("plans").add(plan);
        var payload = mapper.createObjectNode().put("definition", definition.toString()).toString();

        var masked = mapper.readTree(PlanSecurityPayloadMask.mask(payload));

        JsonNode maskedPlan = mapper.readTree(masked.get("definition").asText()).at("/plans/0");
        assertThat(maskedPlan.get("security").asText()).isEqualTo("JWT");
        assertThat(maskedPlan.has("securityDefinition")).isFalse();
    }

    @Test
    void should_drop_the_plan_security_configuration_of_a_payload_holding_the_definition_itself() throws Exception {
        var payload = """
            {"api":{"id":"api"},"plans":[{"security":{"type":"jwt","configuration":%s}}]}""".formatted(JWT_CONFIGURATION);

        var masked = mapper.readTree(PlanSecurityPayloadMask.mask(payload));

        assertThat(masked.at("/plans/0/security")).isEqualTo(mapper.readTree("{\"type\":\"jwt\"}"));
    }

    @Test
    void should_keep_a_security_configuration_held_outside_the_plans() {
        var payload = """
            {"endpoints":[{"security":{"type":"ssl","configuration":{"key":"value"}}}]}""";

        assertThat(PlanSecurityPayloadMask.mask(payload)).isEqualTo(payload);
    }

    @Test
    void should_return_the_payload_unchanged_when_no_plan_holds_a_security_configuration() {
        var payload = """
            { "id": "api", "definition": "{\\"plans\\": [{\\"id\\": \\"plan\\", \\"security\\": {\\"type\\": \\"key-less\\"}}]}" }""";

        assertThat(PlanSecurityPayloadMask.mask(payload)).isEqualTo(payload);
    }

    @Test
    void should_return_a_payload_that_is_not_json_unchanged() {
        assertThat(PlanSecurityPayloadMask.mask("not json")).isEqualTo("not json");
        assertThat(PlanSecurityPayloadMask.mask(null)).isNull();
    }
}
