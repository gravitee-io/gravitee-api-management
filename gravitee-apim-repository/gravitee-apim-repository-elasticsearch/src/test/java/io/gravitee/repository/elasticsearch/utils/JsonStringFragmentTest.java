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
package io.gravitee.repository.elasticsearch.utils;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class JsonStringFragmentTest {

    @Test
    void should_escape_quote_preceded_by_an_even_number_of_backslashes() {
        String result = JsonStringFragment.escape("body:*\\\\\"reference\\\\\"*");

        assertThat(result).isEqualTo("body:*\\\\\\\"reference\\\\\\\"*");
    }

    @Test
    void should_escape_bare_quote() {
        String result = JsonStringFragment.escape("uri:\"/api\"");

        assertThat(result).isEqualTo("uri:\\\"/api\\\"");
    }

    @Test
    void should_keep_quote_already_escaped_for_json() {
        String filter = "uri:\\\"/api\\\"";

        String result = JsonStringFragment.escape(filter);

        assertThat(result).isEqualTo(filter);
    }

    @Test
    void should_not_alter_filter_without_quote_or_trailing_backslash() {
        String filter = "body:*reference\\\\:123456*";

        String result = JsonStringFragment.escape(filter);

        assertThat(result).isSameAs(filter);
    }

    @Test
    void should_escape_a_trailing_backslash_that_would_escape_the_closing_quote() {
        String result = JsonStringFragment.escape("path:foo\\");

        assertThat(result).isEqualTo("path:foo\\\\");
    }

    @Test
    void should_keep_a_trailing_escaped_backslash() {
        String filter = "path:foo\\\\";

        String result = JsonStringFragment.escape(filter);

        assertThat(result).isSameAs(filter);
    }

    @Test
    void should_escape_control_characters() {
        String result = JsonStringFragment.escape("status:200\nAND\tpath:a\u0001");

        assertThat(result).isEqualTo("status:200\\u000aAND\\u0009path:a\\u0001");
    }

    @Test
    void should_keep_a_backslash_before_a_control_character_literal() {
        String result = JsonStringFragment.escape("path:a\\\n");

        assertThat(result).isEqualTo("path:a\\\\\\u000a");
    }

    @Test
    void should_escape_a_quote_after_a_backslash_and_a_control_character() {
        String result = JsonStringFragment.escape("a\\\n\"b");

        assertThat(result).isEqualTo("a\\\\\\u000a\\\"b");
    }

    @Test
    void should_return_null_for_a_null_filter() {
        assertThat(JsonStringFragment.escape(null)).isNull();
    }
}
