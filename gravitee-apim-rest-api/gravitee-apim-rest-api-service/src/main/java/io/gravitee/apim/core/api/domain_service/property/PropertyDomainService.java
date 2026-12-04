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
package io.gravitee.apim.core.api.domain_service.property;

import static io.gravitee.apim.core.utils.EncryptedValueMask.ENCRYPTED_VALUE_MASK;

import io.gravitee.apim.core.DomainService;
import io.gravitee.apim.core.api.exception.ApiPropertyNotCiphertextException;
import io.gravitee.apim.core.api.exception.MaskedApiPropertyValueException;
import io.gravitee.apim.core.api.model.property.EncryptableProperty;
import io.gravitee.apim.core.api.model.property.PropertyClassificationValidator;
import io.gravitee.apim.core.exception.TechnicalDomainException;
import io.gravitee.common.util.DataEncryptor;
import io.gravitee.definition.model.ApiDefinition;
import io.gravitee.definition.model.v4.AbstractApi;
import io.gravitee.definition.model.v4.property.Property;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.AllArgsConstructor;
import lombok.CustomLog;

@CustomLog
@AllArgsConstructor
@DomainService
public class PropertyDomainService {

    private final DataEncryptor dataEncryptor;

    public List<Property> encryptProperties(List<Property> storedProperties, List<EncryptableProperty> apiProperties) {
        if (apiProperties == null) {
            return new ArrayList<>();
        }
        Map<String, Property> storedByKey = indexByKey(storedProperties);
        return apiProperties
            .stream()
            .map(property -> encryptProperty(storedByKey, property))
            .filter(Objects::nonNull)
            .toList();
    }

    private static Map<String, Property> indexByKey(List<Property> properties) {
        if (properties == null) {
            return Map.of();
        }
        return properties
            .stream()
            .filter(Objects::nonNull)
            .collect(Collectors.toMap(Property::getKey, Function.identity(), (first, second) -> first));
    }

    private Property encryptProperty(Map<String, Property> storedByKey, EncryptableProperty property) {
        if (property == null) {
            return null;
        }
        if (ENCRYPTED_VALUE_MASK.equals(property.getValue())) {
            Property stored = Optional.ofNullable(storedByKey.get(property.getKey()))
                .filter(Property::isEncrypted)
                .orElseThrow(() -> new MaskedApiPropertyValueException(property.getKey()));
            return property.toPropertyBuilder().value(stored.getValue()).encrypted(true).build();
        }
        var asPropertyBuilder = property.toPropertyBuilder();
        if (property.isEncryptable() && !property.isEncrypted()) {
            try {
                asPropertyBuilder.value(dataEncryptor.encrypt(property.getValue())).encrypted(true);
            } catch (GeneralSecurityException e) {
                throw new TechnicalDomainException("Unable to encrypt property [" + property.getKey() + "]", e);
            }
        }
        return asPropertyBuilder.build();
    }

    public void validateClassification(ApiDefinition storedDefinition, List<EncryptableProperty> incomingProperties) {
        if (storedDefinition instanceof AbstractApi definition) {
            validateClassification(definition.getProperties(), incomingProperties);
        }
    }

    public void validateClassification(List<Property> storedProperties, List<EncryptableProperty> incomingProperties) {
        PropertyClassificationValidator.rejectEncryptedToPlain(storedProperties, incomingProperties);
        rejectChangedValuesThatAreNotCiphertext(storedProperties, incomingProperties);
    }

    // A value flagged encrypted is stored as given, so it must be ciphertext this installation can decrypt.
    private void rejectChangedValuesThatAreNotCiphertext(List<Property> storedProperties, List<EncryptableProperty> incomingProperties) {
        if (incomingProperties == null) {
            return;
        }
        Map<String, String> storedCiphertextByKey = storedProperties == null
            ? Map.of()
            : storedProperties
                .stream()
                .filter(Objects::nonNull)
                .filter(Property::isEncrypted)
                .filter(property -> property.getValue() != null)
                .collect(Collectors.toMap(Property::getKey, Property::getValue, (first, second) -> first));
        // The mask stands for the value stored under its key: without one, as on a new API, there is nothing to restore
        incomingProperties
            .stream()
            .filter(Objects::nonNull)
            .filter(incoming -> ENCRYPTED_VALUE_MASK.equals(incoming.getValue()))
            .filter(incoming -> !storedCiphertextByKey.containsKey(incoming.getKey()))
            .findFirst()
            .ifPresent(incoming -> {
                throw new MaskedApiPropertyValueException(incoming.getKey());
            });
        incomingProperties
            .stream()
            .filter(Objects::nonNull)
            .filter(EncryptableProperty::isEncrypted)
            .filter(incoming -> !ENCRYPTED_VALUE_MASK.equals(incoming.getValue()))
            .filter(incoming -> !Objects.equals(storedCiphertextByKey.get(incoming.getKey()), incoming.getValue()))
            .filter(incoming -> !decrypts(incoming.getValue()))
            .findFirst()
            .ifPresent(incoming -> {
                throw new ApiPropertyNotCiphertextException(incoming.getKey());
            });
    }

    private boolean decrypts(String value) {
        if (value == null) {
            return false;
        }
        try {
            dataEncryptor.decrypt(value);
            return true;
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            return false;
        }
    }

    public List<Property> encryptRestoredValuesOfEncryptedKeys(List<Property> storedProperties, List<Property> restoredProperties) {
        if (storedProperties == null || restoredProperties == null) {
            return restoredProperties;
        }
        Set<String> encryptedKeys = storedProperties
            .stream()
            .filter(Objects::nonNull)
            .filter(Property::isEncrypted)
            .map(Property::getKey)
            .collect(Collectors.toSet());
        return encryptProperties(
            storedProperties,
            restoredProperties
                .stream()
                .filter(Objects::nonNull)
                .map(restored -> {
                    var encryptable = EncryptableProperty.fromProperty(restored);
                    encryptable.setEncryptable(encryptedKeys.contains(restored.getKey()));
                    return encryptable;
                })
                .toList()
        );
    }

    public List<Property> keepStoredEncryption(String apiId, List<Property> storedProperties, List<Property> fetchedProperties) {
        Map<String, Property> encryptedDynamicPropertiesByKey = storedProperties
            .stream()
            .filter(Objects::nonNull)
            .filter(Property::isDynamic)
            .filter(Property::isEncrypted)
            .collect(Collectors.toMap(Property::getKey, Function.identity(), (first, second) -> first));
        return fetchedProperties
            .stream()
            .map(fetched -> {
                var stored = encryptedDynamicPropertiesByKey.get(fetched.getKey());
                return stored == null ? fetched : reEncrypt(apiId, stored, fetched);
            })
            .toList();
    }

    private Property reEncrypt(String apiId, Property stored, Property fetched) {
        if (Objects.equals(decryptOrNull(apiId, stored), fetched.getValue())) {
            return stored;
        }
        try {
            return Property.builder()
                .key(fetched.getKey())
                .value(dataEncryptor.encrypt(fetched.getValue()))
                .encrypted(true)
                .dynamic(fetched.isDynamic())
                .build();
        } catch (GeneralSecurityException | RuntimeException e) {
            log.error("Unable to encrypt dynamic property [{}] of API [{}]; keeping the stored value", fetched.getKey(), apiId, e);
            return stored;
        }
    }

    private String decryptOrNull(String apiId, Property stored) {
        if (stored.getValue() == null) {
            return null;
        }
        try {
            return dataEncryptor.decrypt(stored.getValue());
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            log.warn(
                "Stored value of encrypted dynamic property [{}] of API [{}] could not be decrypted; it will be encrypted again",
                stored.getKey(),
                apiId
            );
            return null;
        }
    }

    public List<Property> encryptOnFetch(String apiId, List<Property> storedProperties, List<Property> properties) {
        Map<String, Property> storedDynamicPropertiesByKey = storedProperties
            .stream()
            .filter(Objects::nonNull)
            .filter(Property::isDynamic)
            .collect(Collectors.toMap(Property::getKey, Function.identity(), (first, second) -> first));
        return properties
            .stream()
            .map(property -> encryptIfNotEncrypted(apiId, storedDynamicPropertiesByKey.get(property.getKey()), property))
            .filter(Objects::nonNull)
            .toList();
    }

    private Property encryptIfNotEncrypted(String apiId, Property stored, Property property) {
        if (property.isEncrypted()) {
            return property;
        }
        try {
            return Property.builder()
                .key(property.getKey())
                .value(dataEncryptor.encrypt(property.getValue()))
                .encrypted(true)
                .dynamic(property.isDynamic())
                .build();
        } catch (GeneralSecurityException e) {
            if (stored != null) {
                log.error("Unable to encrypt property [{}] of API [{}] on fetch; keeping the stored value", property.getKey(), apiId, e);
                return stored;
            }
            log.error("Unable to encrypt new property [{}] of API [{}] on fetch; dropping it", property.getKey(), apiId, e);
            return null;
        }
    }
}
