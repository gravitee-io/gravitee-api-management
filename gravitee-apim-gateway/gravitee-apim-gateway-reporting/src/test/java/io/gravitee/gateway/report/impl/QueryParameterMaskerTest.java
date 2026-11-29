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
package io.gravitee.gateway.report.impl;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class QueryParameterMaskerTest {

    private final QueryParameterMasker masker = new QueryParameterMasker("api-key");

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = {
            "/api?api-key=secret                         | /api?api-key=***",
            "/api?api-key=secret&other=1                 | /api?api-key=***&other=1",
            "/api?other=1&api-key=secret                 | /api?other=1&api-key=***",
            "/api?a=1&api-key=secret&b=2                 | /api?a=1&api-key=***&b=2",
            "/api?api-key=first&api-key=second           | /api?api-key=***&api-key=***",
            "/api?a=1;api-key=secret;b=2                 | /api?a=1;api-key=***;b=2",
            "/api?api-key=se=cret                        | /api?api-key=***",
            "/api?api-key=secret#fragment                | /api?api-key=***#fragment",
            "/api?=api-key=secret                        | /api?=api-key=***",
            "/api#?api-key=secret                        | /api#?api-key=***",
            "/api?API-KEY=secret&other=1                 | /api?API-KEY=***&other=1",
            "/api?Api-Key=secret                         | /api?Api-Key=***",
            "/api?%61pi-key=secret&other=1               | /api?%61pi-key=***&other=1",
            "/api?api%2Dkey=secret                       | /api?api%2Dkey=***",
            "/api?%41PI%2dKEY=secret                     | /api?%41PI%2dKEY=***",
            "http://host:8082/api?api-key=secret&other=1 | http://host:8082/api?api-key=***&other=1",
        }
    )
    void should_mask_the_value_of_the_parameter(String uri, String expected) {
        assertThat(masker.mask(uri)).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "/api",
            "/api?",
            "/api?other=1",
            "/api?api-key",
            "/api?api-key&other=1",
            "/api?api-key=",
            "/api?my-api-key=secret",
            "/api?api-keys=secret",
            "/api?api%2Bkey=secret",
            "/api?api-key%=secret",
            "/api?%zzpi-key=secret",
            "/api/api-key=secret",
            "/api?other=1#&api-key=secret",
        }
    )
    void should_leave_the_uri_unchanged_when_the_parameter_carries_no_value(String uri) {
        assertThat(masker.mask(uri)).isEqualTo(uri);
    }

    @Test
    void should_leave_a_null_uri_null() {
        assertThat(masker.mask(null)).isNull();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "  ")
    void should_mask_nothing_when_no_parameter_is_configured(String parameterName) {
        assertThat(new QueryParameterMasker(parameterName).mask("/api?api-key=secret")).isEqualTo("/api?api-key=secret");
    }

    @Test
    void should_mask_the_configured_parameter() {
        assertThat(new QueryParameterMasker("key").mask("/api?api-key=keep&key=secret")).isEqualTo("/api?api-key=keep&key=***");
    }

    @Test
    void should_be_idempotent() {
        String masked = masker.mask("/api?api-key=secret&other=1");

        assertThat(masker.mask(masked)).isEqualTo(masked);
    }
}
