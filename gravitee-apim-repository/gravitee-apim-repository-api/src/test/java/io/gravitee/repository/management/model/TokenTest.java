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
package io.gravitee.repository.management.model;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class TokenTest {

    @Test
    void should_print_what_identifies_a_token_but_nothing_that_authenticates_it() {
        Token token = Token.builder()
            .id("token-id")
            .name("my token")
            .token("$2a$10$N9qo8uLOickgx2ZMRZoMye.IjZAgcfl7p92ldGxad68LJZdL17lhWy")
            .tokenHash("sha256:" + "a".repeat(64))
            .referenceType("USER")
            .referenceId("user-id")
            .build();

        // The JDBC repository logs the whole item on create and update, and the object mapper on each statement.
        assertThat(token.toString()).contains("token-id", "my token", "USER", "user-id").doesNotContain("$2a$10$", "sha256:");
    }
}
