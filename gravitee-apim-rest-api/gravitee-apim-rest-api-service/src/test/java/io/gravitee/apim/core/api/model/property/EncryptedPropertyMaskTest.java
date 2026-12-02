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
import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.definition.model.Properties;
import io.gravitee.definition.model.v4.Api;
import io.gravitee.definition.model.v4.nativeapi.NativeApi;
import io.gravitee.definition.model.v4.property.Property;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class EncryptedPropertyMaskTest {

    private static final Property PLAIN = new Property("plain", "visible", false, false);
    private static final Property ENCRYPTED = new Property("secret", "ciphertext", true, false);
    private static final Property ENCRYPTED_DYNAMIC = new Property("fetched", "dynamic-ciphertext", true, true);

    @Nested
    class V4Properties {

        @Test
        void should_replace_encrypted_values_with_the_mask_and_keep_plain_values() {
            assertThat(EncryptedPropertyMask.mask(List.of(PLAIN, ENCRYPTED, ENCRYPTED_DYNAMIC))).containsExactly(
                PLAIN,
                new Property("secret", ENCRYPTED_VALUE_MASK, true, false),
                new Property("fetched", ENCRYPTED_VALUE_MASK, true, true)
            );
        }

        @Test
        void should_leave_the_given_properties_unchanged() {
            var encrypted = new Property("secret", "ciphertext", true, false);

            EncryptedPropertyMask.mask(List.of(encrypted));

            assertThat(encrypted.getValue()).isEqualTo("ciphertext");
        }

        @Test
        void should_return_null_when_there_are_no_properties() {
            assertThat(EncryptedPropertyMask.mask((List<Property>) null)).isNull();
        }
    }

    @Nested
    class V2Properties {

        @Test
        void should_replace_encrypted_values_with_the_mask_and_keep_plain_values() {
            var masked = EncryptedPropertyMask.mask(
                new Properties(
                    List.of(
                        new io.gravitee.definition.model.Property("plain", "visible", false),
                        new io.gravitee.definition.model.Property("secret", "ciphertext", true)
                    )
                )
            );

            assertThat(masked.getValues()).containsEntry("plain", "visible").containsEntry("secret", ENCRYPTED_VALUE_MASK);
            assertThat(masked.getProperties()).allSatisfy(property ->
                assertThat(property.isEncrypted()).isEqualTo(property.getKey().equals("secret"))
            );
        }

        @Test
        void should_keep_the_dynamic_flag_of_a_masked_property() {
            var masked = EncryptedPropertyMask.mask(
                new Properties(
                    List.of(
                        io.gravitee.definition.model.Property.builder()
                            .key("fetched")
                            .value("dynamic-ciphertext")
                            .encrypted(true)
                            .dynamic(true)
                            .build()
                    )
                )
            );

            assertThat(masked.getProperties())
                .singleElement()
                .satisfies(property -> {
                    assertThat(property.getValue()).isEqualTo(ENCRYPTED_VALUE_MASK);
                    assertThat(property.isDynamic()).isTrue();
                });
        }

        @Test
        void should_return_null_when_there_are_no_properties() {
            assertThat(EncryptedPropertyMask.mask((Properties) null)).isNull();
        }
    }

    @Nested
    class Definitions {

        @Test
        void should_mask_the_properties_of_a_v4_definition() {
            var definition = Api.builder().properties(List.of(PLAIN, ENCRYPTED)).build();

            EncryptedPropertyMask.maskInPlace(definition);

            assertThat(definition.getProperties()).extracting(Property::getValue).containsExactly("visible", ENCRYPTED_VALUE_MASK);
        }

        @Test
        void should_mask_the_properties_of_a_native_definition() {
            var definition = NativeApi.builder().properties(List.of(ENCRYPTED)).build();

            EncryptedPropertyMask.maskInPlace(definition);

            assertThat(definition.getProperties()).extracting(Property::getValue).containsExactly(ENCRYPTED_VALUE_MASK);
        }

        @Test
        void should_mask_the_properties_of_a_v2_definition() {
            var definition = new io.gravitee.definition.model.Api();
            definition.setProperties(new Properties(List.of(new io.gravitee.definition.model.Property("secret", "ciphertext", true))));

            EncryptedPropertyMask.maskInPlace(definition);

            assertThat(definition.getProperties().getValues()).containsEntry("secret", ENCRYPTED_VALUE_MASK);
        }
    }

    @Nested
    class EncryptableProperties {

        @Test
        void should_replace_encrypted_values_with_the_mask_and_keep_plain_values() {
            var plain = EncryptableProperty.builder().key("plain").value("visible").build();
            var encrypted = EncryptableProperty.builder().key("secret").value("ciphertext").encrypted(true).dynamic(true).build();

            assertThat(EncryptedPropertyMask.maskEncryptable(List.of(plain, encrypted))).containsExactly(
                plain,
                EncryptableProperty.builder().key("secret").value(ENCRYPTED_VALUE_MASK).encrypted(true).dynamic(true).build()
            );
            assertThat(encrypted.getValue()).isEqualTo("ciphertext");
        }

        @Test
        void should_return_null_when_there_are_no_properties() {
            assertThat(EncryptedPropertyMask.maskEncryptable(null)).isNull();
        }
    }
}
