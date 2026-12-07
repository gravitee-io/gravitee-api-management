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
package io.gravitee.rest.api.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class TokenHashTest {

    private static final String A_TOKEN = "7ac8d0ea-6b1a-4a0d-8f2b-1c4e9d3a5b60";

    @Test
    void should_hash_a_token_with_its_scheme() {
        // Reference value: the SHA-256 of the token, computed outside this code.
        assertThat(TokenHash.of(A_TOKEN)).isEqualTo("sha256:c78656cb58d56009ce4540848184b86c2d25d7dc892a98626e0455ad37eef1c9");
    }

    @Test
    void should_always_give_the_same_hash_for_the_same_token() {
        assertThat(TokenHash.of(A_TOKEN)).isEqualTo(TokenHash.of(A_TOKEN));
    }

    @Test
    void should_give_a_different_hash_for_a_different_token() {
        assertThat(TokenHash.of(A_TOKEN)).isNotEqualTo(TokenHash.of("7ac8d0ea-6b1a-4a0d-8f2b-1c4e9d3a5b61"));
    }

    @Test
    void should_fit_the_column_that_stores_it() {
        assertThat(TokenHash.of(A_TOKEN)).hasSizeLessThanOrEqualTo(TokenHash.MAX_LENGTH);
    }

    @ParameterizedTest
    @ValueSource(
        strings = { "7ac8d0ea-6b1a-4a0d-8f2b-1c4e9d3a5b60", "7AC8D0EA-6B1A-4A0D-8F2B-1C4E9D3A5B60", "00000000-0000-0000-0000-000000000000" }
    )
    void should_accept_the_values_the_server_generates(String value) {
        assertThat(TokenHash.isTokenValue(value)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "",
            " ",
            "token",
            "7ac8d0ea6b1a4a0d8f2b1c4e9d3a5b60",
            "7ac8d0ea-6b1a-4a0d-8f2b-1c4e9d3a5b6",
            "7ac8d0ea-6b1a-4a0d-8f2b-1c4e9d3a5b600",
            "7ac8d0ea-6b1a-4a0d-8f2b-1c4e9d3a5b6z",
            "7ac8d0ea-6b1a-4a0d-8f2b1c4e9d3a5b60a",
        }
    )
    void should_reject_a_value_the_server_cannot_have_generated(String value) {
        assertThat(TokenHash.isTokenValue(value)).isFalse();
    }

    @Test
    void should_reject_a_null_value() {
        assertThat(TokenHash.isTokenValue(null)).isFalse();
    }
}
