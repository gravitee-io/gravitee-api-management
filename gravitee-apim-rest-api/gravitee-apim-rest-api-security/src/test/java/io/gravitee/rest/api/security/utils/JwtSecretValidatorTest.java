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
package io.gravitee.rest.api.security.utils;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class JwtSecretValidatorTest {

    private static final String FORMER_DEFAULT_SECRET = "myJWT4Gr4v1t33_S3cr3t";

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = { "   " })
    void should_reject_a_missing_secret(String secret) {
        assertThatThrownBy(() -> JwtSecretValidator.validate(secret))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("jwt.secret")
            .hasMessageContaining("GRAVITEE_JWT_SECRET");
    }

    @Test
    void should_reject_a_31_byte_secret() {
        var secret = "a".repeat(31);

        assertThatThrownBy(() -> JwtSecretValidator.validate(secret))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("32 bytes")
            .hasMessageNotContaining(secret);
    }

    @Test
    void should_reject_the_former_default_secret() {
        assertThatThrownBy(() -> JwtSecretValidator.validate(FORMER_DEFAULT_SECRET))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("jwt.secret")
            .hasMessageNotContaining(FORMER_DEFAULT_SECRET);
    }

    @Test
    void should_name_the_former_default_secret_as_the_reason() {
        assertThatThrownBy(() -> JwtSecretValidator.validate(FORMER_DEFAULT_SECRET)).hasMessageContaining("default value");
    }

    @Test
    void should_accept_a_32_byte_secret() {
        assertThatCode(() -> JwtSecretValidator.validate("b".repeat(32))).doesNotThrowAnyException();
    }

    @Test
    void should_measure_the_secret_in_utf8_bytes() {
        var sixteenTwoByteCharacters = "é".repeat(16);

        assertThatCode(() -> JwtSecretValidator.validate(sixteenTwoByteCharacters)).doesNotThrowAnyException();
    }

    @Test
    void should_explain_how_to_fix_the_secret_without_printing_it() {
        var secret = "short-secret-value";

        assertThatThrownBy(() -> JwtSecretValidator.validate(secret))
            .hasMessageContaining("jwt.secret")
            .hasMessageContaining("GRAVITEE_JWT_SECRET")
            .hasMessageContaining("32 bytes")
            .hasMessageContaining("unique")
            .hasMessageNotContaining(secret);
    }
}
