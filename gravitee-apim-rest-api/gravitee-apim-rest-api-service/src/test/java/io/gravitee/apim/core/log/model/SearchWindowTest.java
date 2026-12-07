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
package io.gravitee.apim.core.log.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SearchWindowTest {

    @Test
    void should_read_every_page_and_count_when_unbounded() {
        assertThat(SearchWindow.UNBOUNDED.maxRows()).isNull();
        assertThat(SearchWindow.UNBOUNDED.countTotal()).isTrue();
    }

    @Test
    void should_stop_at_the_last_row_without_counting_for_an_export() {
        assertThat(SearchWindow.export(10_000)).isEqualTo(new SearchWindow(10_000, false));
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, -1 })
    void should_refuse_a_last_row_that_is_not_positive(int maxRows) {
        assertThatThrownBy(() -> SearchWindow.export(maxRows))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("A search window needs a positive last row, was " + maxRows);
    }
}
