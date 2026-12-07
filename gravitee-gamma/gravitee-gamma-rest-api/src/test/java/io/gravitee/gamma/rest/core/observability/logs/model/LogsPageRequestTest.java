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

import io.gravitee.gamma.rest.core.observability.logs.exception.InvalidLogsExportException;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LogsPageRequestTest {

    private static final ExportLimits DEFAULT_LIMITS = new ExportLimits(10_000, 1_000, 10_000);

    @Nested
    class Search {

        @Test
        void should_read_the_first_page_of_twenty_rows_by_default() {
            assertThat(LogsPageRequest.search(null, null)).isEqualTo(new LogsPageRequest(1, 20, null));
            assertThat(LogsPageRequest.search(0, 0)).isEqualTo(new LogsPageRequest(1, 20, null));
        }

        @Test
        void should_clamp_a_page_larger_than_a_hundred_rows_silently() {
            assertThat(LogsPageRequest.search(3, 1_000)).isEqualTo(new LogsPageRequest(3, 100, null));
            assertThat(LogsPageRequest.search(3, 1_000).export()).isFalse();
        }
    }

    @Nested
    class Export {

        @Test
        void should_read_the_first_page_of_the_export_page_size_by_default() {
            assertThat(LogsPageRequest.export(null, null, DEFAULT_LIMITS)).isEqualTo(new LogsPageRequest(1, 1_000, 10_000));
        }

        @ParameterizedTest
        @CsvSource({ "0, 1000, page, 0", "-1, 1000, page, -1", "1, 0, perPage, 0", "1, -5, perPage, -5" })
        void should_refuse_a_page_or_a_page_size_of_zero_or_less(int page, int perPage, String parameter, int value) {
            assertThatThrownBy(() -> LogsPageRequest.export(page, perPage, DEFAULT_LIMITS))
                .isInstanceOf(InvalidLogsExportException.class)
                .hasMessage("'" + parameter + "' must be a positive number in export mode, was " + value)
                .extracting("technicalCode")
                .isEqualTo("observability.export.invalid_page");
        }

        @Test
        void should_serve_the_tenth_page_of_a_thousand_rows_at_the_default_cap() {
            var request = LogsPageRequest.export(10, 1_000, DEFAULT_LIMITS);

            assertThat(request).isEqualTo(new LogsPageRequest(10, 1_000, 10_000));
            assertThat(request.export()).isTrue();
        }

        @Test
        void should_refuse_the_eleventh_page_of_a_thousand_rows_at_the_default_cap() {
            assertThatThrownBy(() -> LogsPageRequest.export(11, 1_000, DEFAULT_LIMITS))
                .isInstanceOf(InvalidLogsExportException.class)
                .hasMessage("Page 11 of 1000 rows starts at row 10001, past the 10000 rows an export can hold")
                .extracting("technicalCode")
                .isEqualTo("observability.export.past_cap");
        }

        @Test
        void should_refuse_the_sixth_page_of_a_thousand_rows_with_a_cap_of_five_thousand() {
            var limits = new ExportLimits(5_000, 1_000, 10_000);

            assertThat(LogsPageRequest.export(5, 1_000, limits)).isEqualTo(new LogsPageRequest(5, 1_000, 5_000));
            assertThatThrownBy(() -> LogsPageRequest.export(6, 1_000, limits))
                .isInstanceOf(InvalidLogsExportException.class)
                .extracting("technicalCode")
                .isEqualTo("observability.export.past_cap");
        }

        @Test
        void should_stop_at_the_result_window_when_the_max_rows_setting_is_above_it() {
            var limits = new ExportLimits(50_000, 1_000, 10_000);

            assertThat(LogsPageRequest.export(10, 1_000, limits)).isEqualTo(new LogsPageRequest(10, 1_000, 10_000));
            assertThatThrownBy(() -> LogsPageRequest.export(11, 1_000, limits))
                .isInstanceOf(InvalidLogsExportException.class)
                .extracting("technicalCode")
                .isEqualTo("observability.export.past_cap");
        }

        @Test
        void should_refuse_a_page_larger_than_the_export_page_size() {
            assertThatThrownBy(() -> LogsPageRequest.export(1, 1_001, DEFAULT_LIMITS))
                .isInstanceOf(InvalidLogsExportException.class)
                .hasMessage("'perPage' must be at most 1000 rows in export mode, was 1001")
                .extracting("technicalCode")
                .isEqualTo("observability.export.page_size_exceeded");
        }

        @Test
        void should_take_the_page_size_bounded_by_a_cap_smaller_than_the_setting() {
            var limits = new ExportLimits(400, 1_000, 10_000);

            assertThat(LogsPageRequest.export(1, 400, limits)).isEqualTo(new LogsPageRequest(1, 400, 400));
            assertThatThrownBy(() -> LogsPageRequest.export(1, 1_000, limits))
                .extracting("technicalCode")
                .isEqualTo("observability.export.page_size_exceeded");
        }

        @Test
        void should_let_a_last_page_run_past_the_cap_for_the_store_to_cut() {
            var limits = new ExportLimits(2_500, 1_000, 10_000);

            assertThat(LogsPageRequest.export(3, 1_000, limits)).isEqualTo(new LogsPageRequest(3, 1_000, 2_500));
        }
    }
}
