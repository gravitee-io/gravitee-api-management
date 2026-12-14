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
package io.gravitee.apim.core.utils;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class UrlOriginsTest {

    @ParameterizedTest
    @CsvSource(
        {
            "https://am.example.com, https://am.example.com/management",
            "https://am.example.com, HTTPS://AM.example.com",
            "https://am.example.com, https://am.example.com:443",
            "http://am.example.com, http://am.example.com:80/am",
            "http://[::1]:8093, http://[::1]:8093/am",
            "http://am_management:8093, http://am_management:8093/am",
            "http://AM_management:8093, http://am_management:8093",
            "http://am_management, http://am_management:80/am",
            "https://am_management:443, https://am_management",
        }
    )
    void should_be_the_same_origin(String reference, String candidate) {
        assertThat(UrlOrigins.sameOrigin(reference, candidate)).isTrue();
    }

    @ParameterizedTest
    @CsvSource(
        {
            "https://am.example.com, http://am.example.com",
            "https://am.example.com, https://am.example.com:8443",
            "https://am.example.com, https://other.example.com",
            "https://am.example.com, https://am.example.com@other.example.com",
            "https://am.example.com, https://am.example.com.",
            "http://am_management:8093, http://am_management:8094",
            "http://am_management, http://am_management:8080",
            "http://am_management, http://am_management:-1",
            "http://am_management:8093, http://other_management:8093",
            "http://am_management:8093, http://user@am_management:8093",
            "https://am.example.com, not a url",
            "https://am.example.com, /management",
            "https://:443, https://:443",
        }
    )
    void should_not_be_the_same_origin(String reference, String candidate) {
        assertThat(UrlOrigins.sameOrigin(reference, candidate)).isFalse();
    }

    @ParameterizedTest
    @CsvSource(value = { "NULL, https://am.example.com", "https://am.example.com, NULL" }, nullValues = "NULL")
    void should_not_be_the_same_origin_without_a_url(String reference, String candidate) {
        assertThat(UrlOrigins.sameOrigin(reference, candidate)).isFalse();
    }
}
