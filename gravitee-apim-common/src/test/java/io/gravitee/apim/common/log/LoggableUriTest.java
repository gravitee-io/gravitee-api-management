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
package io.gravitee.apim.common.log;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LoggableUriTest {

    @Nested
    class Sanitize {

        @ParameterizedTest(name = "{0} -> {1}")
        @CsvSource(
            delimiter = '|',
            quoteCharacter = '"',
            value = {
                // no query: unchanged
                "https://api.example.com:8443/v1/orders | https://api.example.com:8443/v1/orders",
                "/v1/orders | /v1/orders",
                "https://api.example.com | https://api.example.com",
                // every value is masked, names are kept
                "https://h/p?api-key=abc&sig=xyz | https://h/p?api-key=***&sig=***",
                "https://h/p?a=1;b=2 | https://h/p?a=***;b=***",
                "/p?a=1 | /p?a=***",
                "https://h/p?a=b=c | https://h/p?a=***",
                "https://h/p?a=b?c | https://h/p?a=***",
                "https://h/p?na%20me=v%26x | https://h/p?na%20me=***",
                // a parameter without '=' may be a token itself
                "https://h/p?token123 | https://h/p?***",
                "https://h/p?a=1&flag | https://h/p?a=***&***",
                // nothing to hide
                "https://h/p? | https://h/p?",
                "https://h/p?a=&b=2 | https://h/p?a=&b=***",
                "https://h/p?&&a=1 | https://h/p?&&a=***",
                "https://h/p?=x | https://h/p?=***",
                // fragment dropped
                "https://h/p?a=1#frag | https://h/p?a=***",
                "https://h/p#frag | https://h/p",
                // userinfo dropped, '@' elsewhere left alone
                "https://user:secret@h:8080/p?a=1 | https://h:8080/p?a=***",
                "https://user@h | https://h",
                "https://h/users/me@example.com | https://h/users/me@example.com",
                "https://h:8080/p?mail=a@example.com | https://h:8080/p?mail=***",
                // a password holding an unencoded separator cannot be told from the host: everything after the scheme is masked
                "http://user:pa/ss@host/p?k=v | http://***",
                "http://user:1234/5@host/p | http://***",
                "http://user:pa?ss@host/p | http://***",
                "http://user:pa#ss@host/p | http://***",
                "http://user:/ss@host/p | http://***",
                "http://host:/p?user=a@corp.example | http://***",
                "http://host:abc/p?sig=x@tail | http://***",
                "https://h:8080/users/me@example.com | https://***",
                "http://[::1]:8080/users/me@example.com | http://***",
                "//user:pw@h/p?k=v | //h/p?k=***",
                // other schemes and hosts
                "http://[::1]:8080/p?a=1 | http://[::1]:8080/p?a=***",
                "http://[::1]/users/me@example.com | http://[::1]/users/me@example.com",
                "grpc://h:50051/svc.Method | grpc://h:50051/svc.Method",
                "wss://h/ws?ticket=t | wss://h/ws?ticket=***",
                // Gravitee EL templates are not fragments
                "http://h/{#request.pathInfo}?k={#context.attributes['key']} | http://h/{#request.pathInfo}?k=***",
                "http://h/{#request.pathInfo} | http://h/{#request.pathInfo}",
            }
        )
        void should_keep_the_location_and_mask_the_query_values(String uri, String expected) {
            assertThat(LoggableUri.sanitize(uri)).isEqualTo(expected);
        }

        @Test
        void should_keep_null_and_empty_as_they_are() {
            assertThat(LoggableUri.sanitize(null)).isNull();
            assertThat(LoggableUri.sanitize("")).isEmpty();
        }

        @Test
        void should_never_throw_whatever_the_input() {
            // Every string of up to 4 characters built from the characters the parsing reacts to.
            final char[] alphabet = ":/@?#&;={}[]%a ".toCharArray();
            assertThatCode(() -> forEachString(alphabet, 4, new StringBuilder())).doesNotThrowAnyException();
        }

        private void forEachString(char[] alphabet, int maxLength, StringBuilder current) {
            LoggableUri.sanitize(current.toString());
            LoggableUri.sanitizeUrisIn(current.toString());
            if (current.length() == maxLength) {
                return;
            }
            for (char c : alphabet) {
                current.append(c);
                forEachString(alphabet, maxLength, current);
                current.setLength(current.length() - 1);
            }
        }
    }

    @Nested
    class Of {

        @Test
        void should_render_the_sanitized_uri() {
            assertThat(LoggableUri.of("https://u:p@h/p?a=1")).hasToString("https://h/p?a=***");
        }

        @Test
        void should_render_null_as_slf4j_does() {
            assertThat(LoggableUri.of(null)).hasToString("null");
        }
    }

    @Nested
    class SanitizeUrisIn {

        @Test
        void should_mask_the_query_of_the_request_in_a_vertx_timeout_message() {
            assertThat(
                LoggableUri.sanitizeUrisIn(
                    "The timeout period of 10000ms has been exceeded while executing GET /late?api-key=abc for server h:443"
                )
            ).isEqualTo("The timeout period of 10000ms has been exceeded while executing GET /late?api-key=*** for server h:443");
        }

        @Test
        void should_sanitize_absolute_uris_in_text() {
            assertThat(LoggableUri.sanitizeUrisIn("while executing GET /p for endpoint https://u:p@h/p?a=1")).isEqualTo(
                "while executing GET /p for endpoint https://h/p?a=***"
            );
        }

        @Test
        void should_leave_text_without_uri_unchanged() {
            assertThat(LoggableUri.sanitizeUrisIn("Connection reset by peer")).isEqualTo("Connection reset by peer");
            assertThat(LoggableUri.sanitizeUrisIn("  spaced\ttext  ")).isEqualTo("  spaced\ttext  ");
            assertThat(LoggableUri.sanitizeUrisIn(null)).isNull();
        }
    }
}
