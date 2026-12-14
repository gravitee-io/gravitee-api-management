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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.gamma.rest.core.tracing.model.LiveSessionCall;
import io.gravitee.gamma.rest.core.tracing.model.LiveSessionCallAnchor;
import io.gravitee.gamma.rest.core.tracing.model.LiveSessionCallLocation;
import io.gravitee.gamma.rest.core.tracing.model.LiveSessionCallPage;
import io.gravitee.gamma.rest.core.tracing.model.LiveSessionCallScope;
import io.gravitee.gamma.rest.core.tracing.model.Span;
import io.gravitee.gamma.rest.core.tracing.model.SpanKind;
import io.gravitee.repository.common.query.QueryContext;
import io.gravitee.repository.tracing.api.TracingRepository;
import io.gravitee.repository.tracing.model.SessionCall;
import io.gravitee.repository.tracing.model.SessionCallAnchor;
import io.gravitee.repository.tracing.model.SessionCallLocation;
import io.gravitee.repository.tracing.model.SessionCallPage;
import io.gravitee.repository.tracing.model.SessionCallScope;
import io.gravitee.repository.tracing.model.SessionCallSearchCriteria;
import io.gravitee.repository.tracing.model.Trace;
import io.gravitee.repository.tracing.model.TraceSpan;
import io.reactivex.rxjava3.core.Maybe;
import io.reactivex.rxjava3.core.Single;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class TracingPortAdapterTest {

    private static final Instant CREATED_AT = Instant.parse("2026-11-30T10:15:30.123Z");
    private static final Instant EXPIRES_AT = CREATED_AT.plusSeconds(600);
    private static final LiveSessionCallScope SCOPE = new LiveSessionCallScope("session-id", "api-id", CREATED_AT, EXPIRES_AT);

    private final TracingRepository tracingRepository = mock(TracingRepository.class);
    private final TracingPortAdapter adapter = new TracingPortAdapter(tracingRepository);

    @Nested
    class TraceSpans {

        private static final String TRACE_ID = "538a538a538a538a538a538a538a538a";

        private void givenATraceWithASpanOfKind(String kind) {
            var span = TraceSpan.of(
                TRACE_ID,
                "333f741d5866c4a4",
                null,
                "GET /pets",
                kind,
                "gateway",
                CREATED_AT,
                1_000L,
                Map.of(),
                List.of()
            );
            when(tracingRepository.getTrace(any(), any(), any())).thenReturn(
                Maybe.just(new Trace(TRACE_ID, CREATED_AT, 1_000L, "gateway", "GET /pets", "OK", 1, List.of(span)))
            );
        }

        @ParameterizedTest
        @CsvSource({ "Server, SERVER", "Client, CLIENT", "Internal, INTERNAL" })
        void should_read_the_kind_of_each_span(String kind, SpanKind expected) {
            // Given
            givenATraceWithASpanOfKind(kind);

            // When
            var spans = adapter.getTraceSpans("organization-id", "environment-id", TRACE_ID, Map.of());

            // Then
            assertThat(spans).hasValueSatisfying(read -> assertThat(read).extracting(Span::kind).containsExactly(expected));
        }

        @Test
        void should_read_a_span_without_kind_as_internal() {
            // Given
            givenATraceWithASpanOfKind(null);

            // When
            var spans = adapter.getTraceSpans("organization-id", "environment-id", TRACE_ID, Map.of());

            // Then
            assertThat(spans).hasValueSatisfying(read -> assertThat(read).extracting(Span::kind).containsExactly(SpanKind.INTERNAL));
        }

        @Test
        void should_read_the_spans_of_a_trace_that_start_in_a_window() {
            // Given
            var from = Instant.parse("2026-11-30T10:16:30.123456789Z");
            var to = from.plusMillis(230);
            when(tracingRepository.getTrace(any(), any(), any(), any(), any())).thenReturn(
                Maybe.just(new Trace(TRACE_ID, from, 1_000L, "gateway", "GET /pets", "OK", 0, List.of()))
            );

            // When
            var spans = adapter.getTraceSpans("organization-id", "environment-id", TRACE_ID, Map.of("gravitee.api.id", "api-id"), from, to);

            // Then
            assertThat(spans).contains(List.of());
            verify(tracingRepository).getTrace(
                new QueryContext("organization-id", "environment-id"),
                TRACE_ID,
                Map.of("gravitee.api.id", "api-id"),
                from,
                to
            );
        }
    }

    @Nested
    class LiveSessionCalls {

        @BeforeEach
        void givenAnEmptyPage() {
            when(tracingRepository.searchSessionCalls(any(), any())).thenReturn(Single.just(SessionCallPage.empty()));
        }

        private SessionCallSearchCriteria searchedCriteria() {
            var criteria = ArgumentCaptor.forClass(SessionCallSearchCriteria.class);
            verify(tracingRepository).searchSessionCalls(any(), criteria.capture());
            return criteria.getValue();
        }

        @Test
        void should_search_the_traces_of_the_organization_and_the_environment() {
            // When
            adapter.searchLiveSessionCalls("organization-id", "environment-id", SCOPE, null, 100);

            // Then
            var context = ArgumentCaptor.forClass(QueryContext.class);
            verify(tracingRepository).searchSessionCalls(context.capture(), any());
            assertThat(context.getValue()).isEqualTo(new QueryContext("organization-id", "environment-id"));
        }

        @Test
        void should_search_the_newest_calls_of_the_scope_without_an_anchor() {
            // When
            adapter.searchLiveSessionCalls("organization-id", "environment-id", SCOPE, null, 100);

            // Then
            assertThat(searchedCriteria()).isEqualTo(
                new SessionCallSearchCriteria(
                    new SessionCallScope("session-id", "api-id", "environment-id", CREATED_AT, EXPIRES_AT),
                    null,
                    100
                )
            );
        }

        @ParameterizedTest
        @CsvSource({ "OLDER, false, OLDER", "OLDER, true, OLDER", "NEWER, false, NEWER" })
        void should_search_from_the_anchor_in_its_direction_with_its_call_or_without(
            LiveSessionCallAnchor.Direction direction,
            boolean included,
            SessionCallAnchor.Direction searched
        ) {
            // Given
            var startedAt = CREATED_AT.plusMillis(42);

            // When
            adapter.searchLiveSessionCalls(
                "organization-id",
                "environment-id",
                SCOPE,
                new LiveSessionCallAnchor(startedAt, "333f741d5866c4a4", direction, included),
                10
            );

            // Then
            assertThat(searchedCriteria().anchor()).isEqualTo(new SessionCallAnchor(startedAt, "333f741d5866c4a4", searched, included));
        }

        @Test
        void should_read_the_calls_with_the_span_id_as_their_id_the_total_and_whether_newer_calls_exist() {
            // Given
            var startedAt = CREATED_AT.plusMillis(42);
            when(tracingRepository.searchSessionCalls(any(), any())).thenReturn(
                Single.just(
                    new SessionCallPage(
                        List.of(
                            new SessionCall(
                                "333f741d5866c4a4",
                                "538a538a538a538a538a538a538a538a",
                                "GET",
                                "/pets?x=1",
                                502,
                                230,
                                startedAt
                            ),
                            new SessionCall("111f741d5866c4a4", "538a538a538a538a538a538a538a538a", "POST", "/pets", null, 0, startedAt)
                        ),
                        250,
                        true
                    )
                )
            );

            // When
            var page = adapter.searchLiveSessionCalls("organization-id", "environment-id", SCOPE, null, 2);

            // Then
            assertThat(page).isEqualTo(
                new LiveSessionCallPage(
                    List.of(
                        new LiveSessionCall(
                            "333f741d5866c4a4",
                            "538a538a538a538a538a538a538a538a",
                            "GET",
                            "/pets?x=1",
                            502,
                            230,
                            startedAt
                        ),
                        new LiveSessionCall("111f741d5866c4a4", "538a538a538a538a538a538a538a538a", "POST", "/pets", null, 0, startedAt)
                    ),
                    250,
                    true
                )
            );
        }

        /** What the NoOp repository answers with {@code repositories.otel-traces.type: none}, and Elasticsearch once purged. */
        @Test
        void should_read_an_empty_page_when_no_trace_is_left() {
            // When
            var page = adapter.searchLiveSessionCalls("organization-id", "environment-id", SCOPE, null, 100);

            // Then
            assertThat(page).isEqualTo(new LiveSessionCallPage(List.of(), 0, false));
        }
    }

    @Nested
    class LiveSessionCallLookup {

        private static final String CALL_ID = "333f741d5866c4a4";
        private static final String TRACE_ID = "538a538a538a538a538a538a538a538a";
        private static final Instant CALL_START = Instant.parse("2026-11-30T10:16:30.123456789Z");
        private static final long CALL_DURATION = 230_000_000L;

        @Test
        void should_find_the_call_by_its_span_id_in_the_traces_of_the_organization_and_the_environment_within_the_scope() {
            // Given
            when(tracingRepository.findSessionCall(any(), any(), any())).thenReturn(Maybe.empty());

            // When
            adapter.findLiveSessionCall("organization-id", "environment-id", SCOPE, CALL_ID);

            // Then
            verify(tracingRepository).findSessionCall(
                new QueryContext("organization-id", "environment-id"),
                new SessionCallScope("session-id", "api-id", "environment-id", CREATED_AT, EXPIRES_AT),
                CALL_ID
            );
        }

        @Test
        void should_read_the_trace_of_the_call_the_gateway_that_served_it_its_start_and_its_duration() {
            // Given
            when(tracingRepository.findSessionCall(any(), any(), any())).thenReturn(
                Maybe.just(
                    new SessionCallLocation(
                        TRACE_ID,
                        new SessionCallLocation.Gateway("gateway-instance-id", "gateway-host"),
                        CALL_START,
                        CALL_DURATION
                    )
                )
            );

            // When
            var location = adapter.findLiveSessionCall("organization-id", "environment-id", SCOPE, CALL_ID);

            // Then
            assertThat(location).contains(
                new LiveSessionCallLocation(
                    TRACE_ID,
                    new LiveSessionCallLocation.Gateway("gateway-instance-id", "gateway-host"),
                    CALL_START,
                    CALL_DURATION
                )
            );
        }

        @Test
        void should_read_a_gateway_that_names_neither_its_instance_nor_its_host() {
            // Given
            when(tracingRepository.findSessionCall(any(), any(), any())).thenReturn(
                Maybe.just(new SessionCallLocation(TRACE_ID, new SessionCallLocation.Gateway(null, null), CALL_START, CALL_DURATION))
            );

            // When
            var location = adapter.findLiveSessionCall("organization-id", "environment-id", SCOPE, CALL_ID);

            // Then
            assertThat(location).contains(
                new LiveSessionCallLocation(TRACE_ID, new LiveSessionCallLocation.Gateway(null, null), CALL_START, CALL_DURATION)
            );
        }

        @Test
        void should_read_a_call_whose_start_the_traces_cannot_read_without_start() {
            // Given
            when(tracingRepository.findSessionCall(any(), any(), any())).thenReturn(
                Maybe.just(new SessionCallLocation(TRACE_ID, new SessionCallLocation.Gateway(null, null), null, CALL_DURATION))
            );

            // When
            var location = adapter.findLiveSessionCall("organization-id", "environment-id", SCOPE, CALL_ID);

            // Then
            assertThat(location).hasValueSatisfying(call -> assertThat(call.startTime()).isNull());
        }

        /** What the NoOp repository answers, and Elasticsearch for a call outside the scope or once purged. */
        @Test
        void should_find_nothing_when_no_server_span_of_the_scope_has_this_id() {
            // Given
            when(tracingRepository.findSessionCall(any(), any(), any())).thenReturn(Maybe.empty());

            // When
            var location = adapter.findLiveSessionCall("organization-id", "environment-id", SCOPE, CALL_ID);

            // Then
            assertThat(location).isEmpty();
        }
    }
}
