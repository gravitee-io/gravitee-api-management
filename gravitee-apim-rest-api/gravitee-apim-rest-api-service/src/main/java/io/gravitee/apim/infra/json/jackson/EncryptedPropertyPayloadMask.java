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

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import java.util.Map;
import java.util.Optional;

/**
 * Masks the value of every encrypted property held by a stored JSON payload, such as an API event or a promotion.
 * <p>
 * A deployment event holds the API as stored, whose definition is itself serialized JSON in a text field: the mask
 * reaches into any text field that holds a JSON document.
 */
public final class EncryptedPropertyPayloadMask {

    private static final JsonMapper MAPPER = JsonMapperFactory.build();
    private static final String VALUE = "value";
    /**
     * An API event holds the API definition as JSON text inside its payload, and no stored payload nests JSON text deeper.
     * Without the limit, text holding JSON that holds JSON text, and so on, could exhaust the stack.
     */
    private static final int NESTED_DOCUMENT_LIMIT = 1;

    private EncryptedPropertyPayloadMask() {}

    public static String mask(String payload) {
        return parseDocument(payload)
            .filter(document -> maskIn(document, 0))
            .map(JsonNode::toString)
            .orElse(payload);
    }

    /**
     * @return whether a value was masked, so that a payload holding no encrypted property is returned exactly as stored
     */
    private static boolean maskIn(JsonNode node, int nestedDocuments) {
        boolean masked = false;
        if (isEncryptedProperty(node)) {
            ((ObjectNode) node).put(VALUE, ENCRYPTED_VALUE_MASK);
            masked = true;
        }
        if (node instanceof ObjectNode object) {
            for (var field : object.properties()) {
                masked |= maskInField(field, nestedDocuments);
            }
        } else {
            for (JsonNode element : node) {
                masked |= maskIn(element, nestedDocuments);
            }
        }
        return masked;
    }

    private static boolean maskInField(Map.Entry<String, JsonNode> field, int nestedDocuments) {
        JsonNode value = field.getValue();
        if (!value.isTextual()) {
            return maskIn(value, nestedDocuments);
        }
        if (nestedDocuments == NESTED_DOCUMENT_LIMIT) {
            return false;
        }
        var document = parseDocument(value.textValue());
        if (document.isPresent() && maskIn(document.get(), nestedDocuments + 1)) {
            field.setValue(TextNode.valueOf(document.get().toString()));
            return true;
        }
        return false;
    }

    private static boolean isEncryptedProperty(JsonNode node) {
        return node.isObject() && node.has("key") && node.path("encrypted").asBoolean();
    }

    private static Optional<JsonNode> parseDocument(String text) {
        if (text == null) {
            return Optional.empty();
        }
        var trimmed = text.trim();
        if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) {
            return Optional.empty();
        }
        try {
            return Optional.of(MAPPER.readTree(trimmed));
        } catch (JsonProcessingException e) {
            // Text that only looks like JSON cannot hold a property the Gateway would read
            return Optional.empty();
        }
    }
}
