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
package io.gravitee.gamma.rest.core.tracing.domain_service;

import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.gamma.rest.core.tracing.model.Span;
import io.gravitee.gamma.rest.core.tracing.model.SpanKind;
import io.gravitee.gamma.rest.core.tracing.model.SpanStatus;
import io.gravitee.gamma.rest.core.tracing.model.TraceDetail;
import io.gravitee.gamma.rest.core.tracing.port.service_provider.OtelLogPort;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class AssembleTraceDetailDomainServiceTest {

    private static final Instant START = Instant.parse("2026-11-30T10:15:31.123Z");
    private static final OtelLogPort.TraceLogs NO_LOGS = new OtelLogPort.TraceLogs(List.of(), List.of());

    private final AssembleTraceDetailDomainService assemble = new AssembleTraceDetailDomainService();

    /** The server span of a call a client sent with a {@code traceparent} has a parent the traces do not hold. */
    @Test
    void should_read_the_summary_on_the_given_root_and_keep_its_parent_even_when_another_span_has_none() {
        // Given
        var root = span("333f741d5866c4a4", "c11e47c11e47c11e", "GET /pets", START.plusMillis(5), SpanStatus.OK);
        var withoutParent = span("a000000000000001", null, "Request phase", START, SpanStatus.UNSET);

        // When
        var detail = assemble.assemble("538a538a538a538a538a538a538a538a", List.of(withoutParent, root), NO_LOGS, "333f741d5866c4a4");

        // Then
        assertThat(detail).isEqualTo(
            new TraceDetail(
                "538a538a538a538a538a538a538a538a",
                START.plusMillis(5),
                1_000L,
                "gio-apim-gateway",
                "GET /pets",
                SpanStatus.OK,
                2,
                List.of(withoutParent, root)
            )
        );
    }

    private static Span span(String spanId, String parentSpanId, String operationName, Instant start, SpanStatus status) {
        return new Span(
            spanId,
            parentSpanId,
            operationName,
            "gio-apim-gateway",
            start,
            1_000L,
            status,
            SpanKind.INTERNAL,
            Map.of(),
            List.of(),
            List.of()
        );
    }
}
