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
package io.gravitee.gamma.rest.infra.adapter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.gravitee.gamma.rest.core.observability.logs.model.ExportLimits;
import io.gravitee.repository.log.v4.api.MetricsRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ExportLimitsPortAdapterTest {

    private final MetricsRepository metricsRepository = mock(MetricsRepository.class);
    private final Logger logger = (Logger) LoggerFactory.getLogger(ExportLimitsPortAdapter.class);
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();

    @BeforeEach
    void captureLogs() {
        logs.start();
        logger.addAppender(logs);
    }

    @AfterEach
    void releaseLogs() {
        logger.detachAppender(logs);
    }

    @Test
    void should_warn_once_that_max_rows_is_above_the_result_window() {
        when(metricsRepository.maxResultWindow()).thenReturn(10_000);
        var adapter = new ExportLimitsPortAdapter(20_000, 1_000, metricsRepository);

        adapter.exportLimits();
        adapter.exportLimits();

        assertThat(logs.list)
            .singleElement()
            .satisfies(event -> {
                assertThat(event.getLevel()).isEqualTo(Level.WARN);
                assertThat(event.getFormattedMessage()).isEqualTo(
                    "gamma.observability.export.max-rows (20000) is above the logs store result window (10000): an export holds at most 10000 rows"
                );
            });
    }

    @Test
    void should_warn_once_that_the_page_size_is_above_the_cap() {
        when(metricsRepository.maxResultWindow()).thenReturn(10_000);
        var adapter = new ExportLimitsPortAdapter(400, 1_000, metricsRepository);

        adapter.exportLimits();
        adapter.exportLimits();

        assertThat(logs.list)
            .singleElement()
            .satisfies(event -> {
                assertThat(event.getLevel()).isEqualTo(Level.WARN);
                assertThat(event.getFormattedMessage()).isEqualTo(
                    "gamma.observability.export.page-size (1000) is above the 400 rows an export holds: export pages read at most 400 rows"
                );
            });
    }

    @Test
    void should_not_warn_about_settings_within_the_result_window() {
        when(metricsRepository.maxResultWindow()).thenReturn(10_000);

        new ExportLimitsPortAdapter(10_000, 1_000, metricsRepository).exportLimits();

        assertThat(logs.list).isEmpty();
    }

    @Test
    void should_bound_the_settings_by_the_result_window_the_logs_store_reports() {
        when(metricsRepository.maxResultWindow()).thenReturn(4_000);

        var limits = new ExportLimitsPortAdapter(10_000, 1_000, metricsRepository).exportLimits();

        assertThat(limits).isEqualTo(new ExportLimits(10_000, 1_000, 4_000));
        assertThat(limits.cap()).isEqualTo(4_000);
    }

    @Test
    void should_ask_the_logs_store_for_its_result_window_once() {
        when(metricsRepository.maxResultWindow()).thenReturn(10_000);
        var adapter = new ExportLimitsPortAdapter(10_000, 1_000, metricsRepository);

        adapter.exportLimits();
        adapter.exportLimits();

        verify(metricsRepository, times(1)).maxResultWindow();
    }

    /** Built at startup: the logs store is not up yet, so the settings are checked without it. */
    @Test
    void should_refuse_a_max_rows_setting_that_is_not_positive_without_asking_the_logs_store() {
        assertThatThrownBy(() -> new ExportLimitsPortAdapter(0, 1_000, metricsRepository))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("gamma.observability.export.max-rows must be a positive number of rows, was 0");
        verifyNoInteractions(metricsRepository);
    }

    @Test
    void should_refuse_a_page_size_setting_that_is_not_positive_without_asking_the_logs_store() {
        assertThatThrownBy(() -> new ExportLimitsPortAdapter(10_000, -5, metricsRepository))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("gamma.observability.export.page-size must be a positive number of rows, was -5");
        verifyNoInteractions(metricsRepository);
    }
}
