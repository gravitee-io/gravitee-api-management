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
package io.gravitee.gamma.rest.core.observability.logs.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ExportLimitsTest {

    @Test
    void should_hold_the_configured_rows_within_the_result_window() {
        var limits = new ExportLimits(5_000, 1_000, 10_000);

        assertThat(limits.cap()).isEqualTo(5_000);
        assertThat(limits.pageSize()).isEqualTo(1_000);
        assertThat(limits.maxRowsExceedsResultWindow()).isFalse();
        assertThat(limits.maxPageSizeExceedsCap()).isFalse();
    }

    @Test
    void should_stop_at_the_result_window_when_the_setting_is_above_it() {
        var limits = new ExportLimits(50_000, 1_000, 10_000);

        assertThat(limits.cap()).isEqualTo(10_000);
        assertThat(limits.maxRowsExceedsResultWindow()).isTrue();
        assertThat(limits.reachedBy(9_999)).isFalse();
        assertThat(limits.reachedBy(10_000)).isTrue();
    }

    @Test
    void should_read_pages_no_larger_than_the_cap() {
        var limits = new ExportLimits(400, 1_000, 10_000);

        assertThat(limits.pageSize()).isEqualTo(400);
        assertThat(limits.maxPageSizeExceedsCap()).isTrue();
    }

    @Test
    void should_have_the_cap_reached_from_the_cap_on_even_past_ten_thousand() {
        var limits = new ExportLimits(20_000, 1_000, 20_000);

        assertThat(limits.reachedBy(15_000)).isFalse();
        assertThat(limits.reachedBy(19_999)).isFalse();
        assertThat(limits.reachedBy(20_000)).isTrue();
        assertThat(limits.reachedBy(20_001)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, -1 })
    void should_refuse_a_max_rows_setting_that_is_not_positive(int maxRows) {
        assertThatThrownBy(() -> new ExportLimits(maxRows, 1_000, 10_000))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("gamma.observability.export.max-rows must be a positive number of rows, was " + maxRows);
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, -1 })
    void should_refuse_a_page_size_setting_that_is_not_positive(int pageSize) {
        assertThatThrownBy(() -> ExportLimits.requireValidSettings(10_000, pageSize))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("gamma.observability.export.page-size must be a positive number of rows, was " + pageSize);
    }
}
