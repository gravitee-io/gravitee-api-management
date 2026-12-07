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
package io.gravitee.apim.core.secret.domain_service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ExpressionRegionsTest {

    private static final String MARK = "MARK";

    @ParameterizedTest
    @ValueSource(strings = { "{#MARK}", "{ #MARK}", "{   #MARK}", "{T(MARK)}", "{(MARK)}", "{  (MARK)}", "{TMARK}" })
    void should_cover_an_expression_opened_as_the_gateway_opens_one(String text) {
        assertThat(covers(text)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = { "MARK", "{xMARK}", "{\"a\": \"MARK\"}", "{\t#MARK}", "#MARK", "{t(MARK)}", "/tenants/{id}/MARK" })
    void should_not_cover_text_that_no_expression_opens(String text) {
        assertThat(covers(text)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "{#a} MARK",
            "{#a['}']} MARK",
            "{#a[\"}\"]} MARK",
            "{#{'k': 1}['k']} MARK",
            "{#a.b(c[0], {1, 2})} MARK",
            "{T(java.lang.Math).max(1, 2)} MARK",
        }
    )
    void should_close_an_expression_at_the_first_brace_outside_brackets_and_quotes(String text) {
        assertThat(covers(text)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "{#a['}'] + MARK}", "{#a {#b {#c}} MARK}", "{#a + MARK", "{#a)} MARK", "{#a] MARK}", "{#a + 'b} MARK", "{#a} {#b + MARK",
        }
    )
    void should_cover_to_the_end_of_the_text_what_the_gateway_would_read_on_or_refuse_to_parse(String text) {
        assertThat(covers(text)).isTrue();
    }

    @Test
    void should_delimit_an_opening_inside_the_quotes_of_another_on_its_own() {
        // The first opening is one the gateway leaves as text; the second is read from its own start.
        assertThat(covers("{T{{w}} '{#x + '} + #y + ' + MARK}")).isTrue();
    }

    @Test
    void should_cover_all_of_a_text_the_gateway_evaluates_whole() {
        assertThat(ExpressionRegions.whole("ask in MARK").covers("ask in MARK".indexOf(MARK))).isTrue();
    }

    private static boolean covers(String text) {
        return ExpressionRegions.of(text).covers(text.indexOf(MARK));
    }
}
