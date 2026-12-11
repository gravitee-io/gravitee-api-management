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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * Masks the value of every encrypted property held by a stored JSON payload, such as an API event or a promotion.
 */
public final class EncryptedPropertyPayloadMask {

    private static final String VALUE = "value";

    private EncryptedPropertyPayloadMask() {}

    public static String mask(String payload) {
        return StoredPayloadRewriter.rewrite(payload, EncryptedPropertyPayloadMask::maskIfEncryptedProperty);
    }

    private static boolean maskIfEncryptedProperty(ObjectNode node) {
        if (!isEncryptedProperty(node)) {
            return false;
        }
        node.put(VALUE, ENCRYPTED_VALUE_MASK);
        return true;
    }

    private static boolean isEncryptedProperty(JsonNode node) {
        return node.has("key") && node.path("encrypted").asBoolean();
    }
}
