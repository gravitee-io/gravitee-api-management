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
package io.gravitee.rest.api.service.exceptions;

import java.util.Map;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class TokenNotFoundExceptionTest {

    @Test
    void should_name_nothing_for_a_presented_value() {
        final TokenNotFoundException exception = TokenNotFoundException.forPresentedValue();

        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(exception.getMessage()).as("message").isEqualTo("Token cannot be found.");
            softly.assertThat(exception.getParameters()).as("parameters").isEmpty();
            softly.assertThat(exception.getTechnicalCode()).as("technical code").isEqualTo("tokenId.notFound");
        });
    }

    @Test
    void should_name_the_token_id_when_one_is_given() {
        final TokenNotFoundException exception = new TokenNotFoundException("token-id");

        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(exception.getMessage()).as("message").isEqualTo("Token [token-id] cannot be found.");
            softly.assertThat(exception.getParameters()).as("parameters").containsExactly(Map.entry("tokenId", "token-id"));
            softly.assertThat(exception.getTechnicalCode()).as("technical code").isEqualTo("tokenId.notFound");
        });
    }
}
