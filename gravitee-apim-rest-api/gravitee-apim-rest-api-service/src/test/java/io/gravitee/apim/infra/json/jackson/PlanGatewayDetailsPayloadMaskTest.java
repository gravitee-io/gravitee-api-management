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

class PlanGatewayDetailsPayloadMaskTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void should_remove_the_gateway_details_from_the_plans_of_a_v1_export() throws Exception {
        var definition = """
            {"id":"api","flows":[{"name":"api-flow"}],"plans":[{"id":"plan","name":"Plan","security":"API_KEY",\
            "securityDefinition":"{\\"propagateApiKey\\":true}","flows":[{"name":"plan-flow"}],"paths":{"/":[]},\
            "selection_rule":"rule","tags":["tag"],"excluded_groups":["group"],"order":1}]}""";

        JsonNode masked = mapper.readTree(PlanGatewayDetailsPayloadMask.mask(definition));

        JsonNode plan = masked.at("/plans/0");
        assertThat(plan.fieldNames()).toIterable().containsExactlyInAnyOrder("id", "name", "security", "order");
        assertThat(plan.get("security").asText()).isEqualTo("API_KEY");
        assertThat(masked.at("/flows/0/name").asText()).isEqualTo("api-flow");
    }

    @Test
    void should_remove_the_gateway_details_from_the_plans_of_a_v4_export() throws Exception {
        var definition = """
            {"api":{"id":"api"},"plans":[{"id":"plan","name":"Plan","security":{"type":"API_KEY","configuration":{"nice":"config"}},\
            "flows":[{"name":"plan-flow"}],"selectionRule":"rule","tags":["tag"],"excludedGroups":["group"],"mode":"STANDARD"}]}""";

        JsonNode masked = mapper.readTree(PlanGatewayDetailsPayloadMask.mask(definition));

        JsonNode plan = masked.at("/plans/0");
        assertThat(plan.fieldNames()).toIterable().containsExactlyInAnyOrder("id", "name", "security", "mode");
        assertThat(plan.get("security").fieldNames()).toIterable().containsExactly("type");
        assertThat(masked.at("/api/id").asText()).isEqualTo("api");
    }

    @Test
    void should_return_a_definition_without_plan_gateway_details_exactly_as_given() {
        var definition = "{ \"id\" : \"api\", \"plans\" : [ { \"id\" : \"plan\", \"security\" : \"KEY_LESS\" } ] }";

        assertThat(PlanGatewayDetailsPayloadMask.mask(definition)).isSameAs(definition);
    }

    @Test
    void should_remove_the_gateway_details_from_the_plans_of_a_deployment_event() throws Exception {
        var gatewayDefinition = """
            {"id":"api","flows":[{"name":"api-flow"}],"plans":[{"id":"v2-plan","name":"Plan","security":"API_KEY",\
            "securityDefinition":"{\\"propagateApiKey\\":true}","flows":[{"name":"plan-flow"}],"paths":{"/":[]},\
            "selectionRule":"rule","tags":["tag"],"status":"PUBLISHED"},{"id":"v4-plan","name":"Plan","mode":"STANDARD",\
            "security":{"type":"JWT","configuration":{"nice":"config"}},"flows":[{"name":"plan-flow"}],"status":"PUBLISHED"}]}""";
        var payload = mapper.createObjectNode().put("id", "api").put("definition", gatewayDefinition).toString();

        JsonNode masked = mapper.readTree(PlanGatewayDetailsPayloadMask.maskEvent(payload));

        assertThat(masked.get("id").asText()).isEqualTo("api");
        JsonNode definition = mapper.readTree(masked.get("definition").asText());
        assertThat(definition.at("/plans/0").fieldNames()).toIterable().containsExactlyInAnyOrder("id", "name", "security", "status");
        assertThat(definition.at("/plans/0/security").asText()).isEqualTo("API_KEY");
        assertThat(definition.at("/plans/1").fieldNames())
            .toIterable()
            .containsExactlyInAnyOrder("id", "name", "mode", "security", "status");
        assertThat(definition.at("/plans/1/security").fieldNames()).toIterable().containsExactly("type");
        assertThat(definition.at("/flows/0/name").asText()).isEqualTo("api-flow");
    }

    @Test
    void should_remove_the_gateway_details_from_the_plans_of_a_v2_api_debug_event() throws Exception {
        var payload = """
            {"id":"api","plans":[{"id":"plan","name":"Plan","security":"API_KEY","securityDefinition":"{}",\
            "flows":[{"name":"plan-flow"}],"status":"PUBLISHED"}],"response":{"statusCode":200}}""";

        JsonNode masked = mapper.readTree(PlanGatewayDetailsPayloadMask.maskEvent(payload));

        assertThat(masked.at("/plans/0").fieldNames()).toIterable().containsExactlyInAnyOrder("id", "name", "security", "status");
        assertThat(masked.at("/response/statusCode").asInt()).isEqualTo(200);
    }

    @Test
    void should_remove_the_gateway_details_from_the_plans_of_a_v4_api_debug_event() throws Exception {
        var payload = """
            {"apiDefinition":{"id":"api","plans":[{"id":"plan","name":"Plan","mode":"STANDARD",\
            "security":{"type":"API_KEY","configuration":{"nice":"config"}},"flows":[{"name":"plan-flow"}],"status":"PUBLISHED"}]},\
            "request":{"path":"/"}}""";

        JsonNode masked = mapper.readTree(PlanGatewayDetailsPayloadMask.maskEvent(payload));

        JsonNode plan = masked.at("/apiDefinition/plans/0");
        assertThat(plan.fieldNames()).toIterable().containsExactlyInAnyOrder("id", "name", "mode", "security", "status");
        assertThat(plan.get("security").fieldNames()).toIterable().containsExactly("type");
        assertThat(masked.at("/request/path").asText()).isEqualTo("/");
    }

    @Test
    void should_return_an_event_payload_without_plan_gateway_details_exactly_as_given() {
        var definition = "{\"id\":\"api\",\"plans\":[{\"id\":\"plan\",\"security\":\"KEY_LESS\"}]}";
        var payload = mapper.createObjectNode().put("id", "api").put("definition", definition).toString();

        assertThat(PlanGatewayDetailsPayloadMask.maskEvent(payload)).isSameAs(payload);
        assertThat(PlanGatewayDetailsPayloadMask.maskEvent(null)).isNull();
    }

    @Test
    void should_withhold_text_that_cannot_be_parsed() {
        assertThat(PlanGatewayDetailsPayloadMask.mask("not json")).isNull();
        assertThat(PlanGatewayDetailsPayloadMask.mask(null)).isNull();
        assertThat(PlanGatewayDetailsPayloadMask.maskEvent("not json")).isNull();
    }

    @Test
    void should_withhold_the_definition_of_an_event_that_cannot_be_parsed() throws Exception {
        var payload = mapper.createObjectNode().put("id", "api").put("definition", "{\"plans\":[").toString();

        var masked = mapper.readTree(PlanGatewayDetailsPayloadMask.maskEvent(payload));

        assertThat(masked.get("id").asText()).isEqualTo("api");
        assertThat(masked.has("definition")).isFalse();
    }
}
