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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.repository.common.query.QueryContext;
import io.gravitee.repository.otel.log.api.OtelLogRepository;
import io.gravitee.repository.otel.log.model.OtelLogSearchCriteria;
import io.reactivex.rxjava3.core.Single;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class OtelLogPortAdapterTest {

    private static final String TRACE_ID = "538a538a538a538a538a538a538a538a";

    private final OtelLogRepository otelLogRepository = mock(OtelLogRepository.class);
    private final OtelLogPortAdapter adapter = new OtelLogPortAdapter(otelLogRepository);

    @BeforeEach
    void setUp() {
        when(otelLogRepository.findLogs(any(), any())).thenReturn(Single.just(List.of()));
    }

    @Test
    void should_read_the_logs_of_a_trace_from_a_start_with_no_end() {
        // Given
        var start = Instant.parse("2026-11-30T10:16:30.123Z");

        // When
        adapter.findLogs("organization-id", "environment-id", TRACE_ID, Map.of(), start);

        // Then
        verify(otelLogRepository).findLogs(
            new QueryContext("organization-id", "environment-id"),
            new OtelLogSearchCriteria(TRACE_ID, Map.of(), Map.of(), start, null, null)
        );
    }

    @Test
    void should_read_every_log_of_a_trace_without_a_start() {
        // When
        adapter.findLogs("organization-id", "environment-id", TRACE_ID, Map.of("gravitee.api.id", "api-id"));

        // Then
        verify(otelLogRepository).findLogs(
            new QueryContext("organization-id", "environment-id"),
            new OtelLogSearchCriteria(TRACE_ID, Map.of("gravitee.api.id", "api-id"), Map.of(), null, null, null)
        );
    }
}
