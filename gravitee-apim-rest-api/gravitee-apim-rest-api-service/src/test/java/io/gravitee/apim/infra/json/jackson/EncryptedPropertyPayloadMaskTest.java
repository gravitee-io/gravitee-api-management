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

import static io.gravitee.apim.core.utils.EncryptedValueMask.ENCRYPTED_VALUE_MASK;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class EncryptedPropertyPayloadMaskTest {

    private static final long SERVER_THREAD_STACK_SIZE = 1024 * 1024;

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void should_mask_encrypted_properties_inside_the_serialized_definition_of_a_deployment_event() throws Exception {
        var definition = """
            {"id":"api","properties":[{"key":"plain","value":"visible","encrypted":false},{"key":"secret","value":"ciphertext","encrypted":true}]}""";
        var payload = mapper.createObjectNode().put("id", "api").put("definition", definition).toString();

        var masked = mapper.readTree(EncryptedPropertyPayloadMask.mask(payload));

        JsonNode maskedDefinition = mapper.readTree(masked.get("definition").asText());
        assertThat(maskedDefinition.at("/properties/0/value").asText()).isEqualTo("visible");
        assertThat(maskedDefinition.at("/properties/1/value").asText()).isEqualTo(ENCRYPTED_VALUE_MASK);
        assertThat(maskedDefinition.at("/properties/1/encrypted").asBoolean()).isTrue();
        assertThat(masked.get("id").asText()).isEqualTo("api");
    }

    @Test
    void should_mask_encrypted_properties_of_a_payload_holding_the_definition_itself() throws Exception {
        var payload = """
            {"id":"api","properties":{"properties":[{"key":"secret","value":"ciphertext","encrypted":true}]}}""";

        var masked = mapper.readTree(EncryptedPropertyPayloadMask.mask(payload));

        assertThat(masked.at("/properties/properties/0/value").asText()).isEqualTo(ENCRYPTED_VALUE_MASK);
    }

    @Test
    void should_mask_encrypted_properties_inside_text_holding_a_json_array() throws Exception {
        var properties = """
            [{"key":"secret","value":"ciphertext","encrypted":true}]""";
        var payload = mapper.createObjectNode().put("properties", properties).toString();

        var masked = mapper.readTree(EncryptedPropertyPayloadMask.mask(payload));

        assertThat(mapper.readTree(masked.get("properties").asText()).at("/0/value").asText()).isEqualTo(ENCRYPTED_VALUE_MASK);
    }

    @Test
    void should_leave_json_text_nested_below_the_definition_as_stored() {
        var nested = """
            {"properties":[{"key":"secret","value":"ciphertext","encrypted":true}]}""";
        var definition = mapper.createObjectNode().put("description", nested).toString();
        var payload = mapper.createObjectNode().put("definition", definition).toString();

        assertThat(EncryptedPropertyPayloadMask.mask(payload)).isEqualTo(payload);
    }

    @Test
    void should_keep_the_value_of_an_encrypted_object_that_is_not_a_property() {
        var payload = """
            { "certificate": { "value": "pem", "encrypted": true } }""";

        assertThat(EncryptedPropertyPayloadMask.mask(payload)).isEqualTo(payload);
    }

    @Test
    void should_return_the_payload_unchanged_when_it_holds_no_encrypted_property() {
        var payload = """
            { "id": "api", "definition": "{\\"properties\\": [{\\"key\\": \\"plain\\", \\"value\\": \\"visible\\"}]}" }""";

        assertThat(EncryptedPropertyPayloadMask.mask(payload)).isEqualTo(payload);
    }

    @Test
    void should_keep_text_fields_that_are_not_json() {
        var payload = """
            { "definition": "{not json", "description": "[draft]" }""";

        assertThat(EncryptedPropertyPayloadMask.mask(payload)).isEqualTo(payload);
    }

    @Test
    void should_mask_a_payload_nesting_json_text_many_times_on_a_server_thread() throws Exception {
        String payload = "[]";
        for (int level = 0; level < 16; level++) {
            payload = "[".repeat(900) + mapper.createObjectNode().put("text", payload) + "]".repeat(900);
        }
        var nestedPayload = payload;
        var masked = new AtomicReference<Object>();

        var thread = new Thread(
            null,
            () -> {
                try {
                    masked.set(EncryptedPropertyPayloadMask.mask(nestedPayload));
                } catch (Throwable error) {
                    masked.set(error);
                }
            },
            "masking",
            SERVER_THREAD_STACK_SIZE
        );
        thread.start();
        thread.join();

        assertThat(masked.get()).isEqualTo(nestedPayload);
    }

    @Test
    void should_return_a_payload_that_is_not_json_unchanged() {
        assertThat(EncryptedPropertyPayloadMask.mask("not json")).isEqualTo("not json");
    }

    @Test
    void should_return_null_when_there_is_no_payload() {
        assertThat(EncryptedPropertyPayloadMask.mask(null)).isNull();
    }
}
