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
package io.gravitee.apim.core.api.model.property;

import static io.gravitee.apim.core.utils.EncryptedValueMask.ENCRYPTED_VALUE_MASK;

import io.gravitee.definition.model.Api;
import io.gravitee.definition.model.ApiDefinition;
import io.gravitee.definition.model.Properties;
import io.gravitee.definition.model.v4.AbstractApi;
import io.gravitee.definition.model.v4.property.Property;
import java.util.List;

/**
 * Replaces the stored value of every encrypted API property with {@link io.gravitee.apim.core.utils.EncryptedValueMask#ENCRYPTED_VALUE_MASK}.
 * <p>
 * Only a caller who can update the API may receive the stored ciphertext.
 */
public final class EncryptedPropertyMask {

    private EncryptedPropertyMask() {}

    public static List<Property> mask(List<Property> v4Properties) {
        if (v4Properties == null) {
            return null;
        }
        return v4Properties.stream().map(EncryptedPropertyMask::maskV4Property).toList();
    }

    public static List<EncryptableProperty> maskEncryptable(List<EncryptableProperty> properties) {
        if (properties == null) {
            return null;
        }
        return properties
            .stream()
            .map(property ->
                property == null || !property.isEncrypted() ? property : property.toBuilder().value(ENCRYPTED_VALUE_MASK).build()
            )
            .toList();
    }

    public static Properties mask(Properties v2Properties) {
        if (v2Properties == null) {
            return null;
        }
        return new Properties(v2Properties.getProperties().stream().map(EncryptedPropertyMask::maskV2Property).toList());
    }

    /**
     * Masks the properties of the given definition in place, leaving the property objects it held unchanged.
     */
    public static void maskInPlace(ApiDefinition definition) {
        switch (definition) {
            case AbstractApi v4Definition -> v4Definition.setProperties(mask(v4Definition.getProperties()));
            case Api v2Definition -> v2Definition.setProperties(mask(v2Definition.getProperties()));
            case null, default -> {
                // Federated APIs have no properties
            }
        }
    }

    private static Property maskV4Property(Property property) {
        if (property == null || !property.isEncrypted()) {
            return property;
        }
        return new Property(property.getKey(), ENCRYPTED_VALUE_MASK, true, property.isDynamic());
    }

    private static io.gravitee.definition.model.Property maskV2Property(io.gravitee.definition.model.Property property) {
        if (property == null || !property.isEncrypted()) {
            return property;
        }
        return io.gravitee.definition.model.Property.builder()
            .key(property.getKey())
            .value(ENCRYPTED_VALUE_MASK)
            .encrypted(true)
            .dynamic(property.isDynamic())
            .build();
    }
}
