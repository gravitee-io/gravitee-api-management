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
import com.fasterxml.jackson.databind.node.TextNode;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Rewrites the objects held by a stored JSON payload, such as an API event or a promotion.
 * <p>
 * A deployment event holds the API as stored, whose definition is itself serialized JSON in a text field: the rewrite
 * reaches into any text field that holds a JSON document.
 */
final class StoredPayloadRewriter {

    private static final JsonMapper MAPPER = JsonMapperFactory.build();
    /**
     * An API event holds the API definition as JSON text inside its payload, and no stored payload nests JSON text deeper.
     * Without the limit, text holding JSON that holds JSON text, and so on, could exhaust the stack.
     */
    private static final int NESTED_DOCUMENT_LIMIT = 1;

    private StoredPayloadRewriter() {}

    /**
     * @param rewriteObject rewrites an object of the payload in place, and answers whether it changed it
     * @return the rewritten payload, or the payload exactly as stored when no object changed
     */
    static String rewrite(String payload, Predicate<ObjectNode> rewriteObject) {
        return parseDocument(payload)
            .filter(document -> rewriteIn(document, rewriteObject, 0))
            .map(JsonNode::toString)
            .orElse(payload);
    }

    private static boolean rewriteIn(JsonNode node, Predicate<ObjectNode> rewriteObject, int nestedDocuments) {
        boolean rewritten = false;
        if (node instanceof ObjectNode object) {
            rewritten = rewriteObject.test(object);
            for (var field : object.properties()) {
                rewritten |= rewriteInField(field, rewriteObject, nestedDocuments);
            }
        } else {
            for (JsonNode element : node) {
                rewritten |= rewriteIn(element, rewriteObject, nestedDocuments);
            }
        }
        return rewritten;
    }

    private static boolean rewriteInField(Map.Entry<String, JsonNode> field, Predicate<ObjectNode> rewriteObject, int nestedDocuments) {
        JsonNode value = field.getValue();
        if (!value.isTextual()) {
            return rewriteIn(value, rewriteObject, nestedDocuments);
        }
        if (nestedDocuments == NESTED_DOCUMENT_LIMIT) {
            return false;
        }
        var document = parseDocument(value.textValue());
        if (document.isPresent() && rewriteIn(document.get(), rewriteObject, nestedDocuments + 1)) {
            field.setValue(TextNode.valueOf(document.get().toString()));
            return true;
        }
        return false;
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
            // Text that only looks like JSON cannot hold a value the Gateway would read
            return Optional.empty();
        }
    }
}
