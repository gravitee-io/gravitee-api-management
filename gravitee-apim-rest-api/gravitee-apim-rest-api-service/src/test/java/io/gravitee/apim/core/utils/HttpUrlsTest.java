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

import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class HttpUrlsTest {

    @ParameterizedTest
    @ValueSource(
        strings = {
            "http://api.example.com",
            "https://api.example.com/path?q=1",
            "HTTP://api.example.com",
            "http://my_host/",
            "https://[::1]:8443/petstore",
            "https://user@api.example.com/x",
            "https://api.example.com:8443/x",
        }
    )
    void should_accept_an_absolute_http_url_with_a_host(String url) {
        assertThat(HttpUrls.isHttpUrl(url)).isTrue();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(
        strings = {
            "",
            "/my-api",
            "api.example.com",
            "ftp://api.example.com",
            "https:///petstore",
            "https://:8443/petstore",
            "http://user@/x",
            "http://?x",
            "not a url at all",
        }
    )
    void should_refuse_anything_else(String url) {
        assertThat(HttpUrls.isHttpUrl(url)).isFalse();
    }
}
