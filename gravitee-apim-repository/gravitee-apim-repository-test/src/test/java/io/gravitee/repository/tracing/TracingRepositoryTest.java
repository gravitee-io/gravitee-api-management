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
package io.gravitee.repository.tracing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import io.gravitee.repository.common.query.QueryContext;
import io.gravitee.repository.config.AbstractRepositoryTest;
import io.gravitee.repository.tracing.api.TracingRepository;
import io.gravitee.repository.tracing.model.SessionCall;
import io.gravitee.repository.tracing.model.SessionCallAnchor;
import io.gravitee.repository.tracing.model.SessionCallAnchor.Direction;
import io.gravitee.repository.tracing.model.SessionCallLocation;
import io.gravitee.repository.tracing.model.SessionCallLocation.Gateway;
import io.gravitee.repository.tracing.model.SessionCallScope;
import io.gravitee.repository.tracing.model.SessionCallSearchCriteria;
import io.gravitee.repository.tracing.model.Trace;
import io.gravitee.repository.tracing.model.TraceSearchCriteria;
import io.gravitee.repository.tracing.model.TraceSpan;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Shared contract for {@link TracingRepository} implementations. Traces aren't writable through the SPI, so this test
 * doesn't drive a JSON-based create flow — implementations must seed the {@link Fixtures fixture} traces into their
 * backend from {@code TestRepositoryInitializer.setUp()} before each test.
 *
 * @author GraviteeSource Team
 */
public abstract class TracingRepositoryTest extends AbstractRepositoryTest {

    @Autowired
    @SuppressWarnings("SpringJavaInjectionPointsAutowiringInspection")
    protected TracingRepository tracingRepository;

    /**
     * Fixed query context used by every assertion. Implementations whose backend is tenant-aware (Elasticsearch index
     * template substitution; future Tempo {@code X-Scope-OrgID}) must wire their fixture-seeding pipeline so the
     * fixtures land where this org/env resolves to.
     */
    protected static final QueryContext QUERY_CONTEXT = new QueryContext(Fixtures.ORG_ID, Fixtures.ENV_ID);

    protected static final SessionCallScope LIVE_SESSION_SCOPE = new SessionCallScope(
        Fixtures.LIVE_SESSION_ID,
        Fixtures.LIVE_SESSION_API_ID,
        Fixtures.ENV_ID,
        Fixtures.LIVE_SESSION_FROM,
        Fixtures.LIVE_SESSION_TO
    );

    /**
     * The session's window cut at the millisecond of {@link Fixtures#CALL_5A} and {@link Fixtures#CALL_5B}, which leaves
     * {@link Fixtures#CALL_6} out: {@link Fixtures#CALL_5B} is then the newest call, and the only call newer than
     * {@link Fixtures#CALL_5A} shares its millisecond.
     */
    private static final SessionCallScope WINDOW_ENDING_ON_CALL_5 = new SessionCallScope(
        Fixtures.LIVE_SESSION_ID,
        Fixtures.LIVE_SESSION_API_ID,
        Fixtures.ENV_ID,
        Fixtures.LIVE_SESSION_FROM,
        Fixtures.CALL_5A.startedAt()
    );

    /** The session's window starting on the millisecond of {@link Fixtures#CALL_1}, the oldest call. */
    private static final SessionCallScope WINDOW_STARTING_ON_CALL_1 = new SessionCallScope(
        Fixtures.LIVE_SESSION_ID,
        Fixtures.LIVE_SESSION_API_ID,
        Fixtures.ENV_ID,
        Fixtures.CALL_1.startedAt(),
        Fixtures.LIVE_SESSION_TO
    );

    /**
     * Tracing has no write-side SPI, so the standard JSON-driven {@code createModel} flow doesn't apply. Implementations
     * push the {@link Fixtures} traces into the backend from their {@code TestRepositoryInitializer.setUp()} instead.
     */
    @Override
    protected String getTestCasesPath() {
        return null;
    }

    @Override
    protected String getModelPackage() {
        return null;
    }

    @Override
    protected void createModel(Object object) {
        // no-op: see class-level Javadoc
    }

    @Test
    public void should_search_traces_matching_service_tag() {
        var page = tracingRepository
            .searchTraces(QUERY_CONTEXT, new TraceSearchCriteria(Map.of(), 20, null, null, Map.of("service.name", Fixtures.SERVICE_NAME)))
            .blockingGet();

        assertThat(page.getContent()).extracting(Trace::traceId).containsExactlyInAnyOrder(Fixtures.TRACE_OK_ID, Fixtures.TRACE_ERROR_ID);
        // The SPI reports the distinct-trace total (not the slice size), so callers can paginate.
        assertThat(page.getTotalElements()).isEqualTo(2L);
    }

    @Test
    public void should_return_empty_page_when_no_trace_matches() {
        var page = tracingRepository
            .searchTraces(
                QUERY_CONTEXT,
                new TraceSearchCriteria(Map.of(), 20, null, null, Map.of("service.name", "service-that-does-not-exist"))
            )
            .blockingGet();

        assertThat(page.getContent()).isEmpty();
        assertThat(page.getTotalElements()).isZero();
    }

    @Test
    public void should_get_trace_by_id_with_full_span_tree() {
        Trace trace = tracingRepository.getTrace(QUERY_CONTEXT, Fixtures.TRACE_OK_ID, Map.of()).blockingGet();

        assertThat(trace).isNotNull();
        assertThat(trace.traceId()).isEqualTo(Fixtures.TRACE_OK_ID);
        assertThat(trace.rootService()).isEqualTo(Fixtures.SERVICE_NAME);
        assertThat(trace.rootOperation()).isEqualTo(Fixtures.TRACE_OK_ROOT_OPERATION);
        assertThat(trace.spans()).hasSize(1);
        assertThat(trace.spans().get(0).attributes()).containsEntry("http.status_code", "200");
    }

    @Test
    public void should_get_the_kind_of_each_span_of_a_trace() {
        Trace trace = tracingRepository.getTrace(QUERY_CONTEXT, Fixtures.CALL_1.traceId(), Map.of()).blockingGet();

        assertThat(trace.spans())
            .extracting(TraceSpan::spanId, TraceSpan::kind)
            .containsExactlyInAnyOrder(
                tuple(Fixtures.CALL_1.spanId(), "Server"),
                tuple(Fixtures.CHILD_SPAN_ID, "Internal"),
                tuple(Fixtures.CLIENT_SPAN_ID, "Client")
            );
    }

    @Test
    public void should_get_the_start_of_a_span_to_the_nanosecond() {
        Trace trace = tracingRepository.getTrace(QUERY_CONTEXT, Fixtures.CALL_1.traceId(), Map.of()).blockingGet();

        assertThat(trace.spans())
            .filteredOn(span -> span.spanId().equals(Fixtures.CHILD_SPAN_ID))
            .extracting(TraceSpan::startTime)
            .containsExactly(Fixtures.CHILD_SPAN_START_TIME);
    }

    @Test
    public void should_complete_empty_when_trace_id_is_unknown() {
        Trace trace = tracingRepository.getTrace(QUERY_CONTEXT, Fixtures.UNKNOWN_TRACE_ID, Map.of()).blockingGet();

        assertThat(trace).isNull();
    }

    @Test
    public void should_list_the_calls_of_a_live_session_newest_first() {
        var page = tracingRepository
            .searchSessionCalls(QUERY_CONTEXT, new SessionCallSearchCriteria(LIVE_SESSION_SCOPE, null, 10))
            .blockingGet();

        assertThat(page.calls()).containsExactlyElementsOf(Fixtures.LIVE_SESSION_CALLS);
        assertThat(page.total()).isEqualTo(7L);
    }

    @Test
    public void should_leave_child_spans_other_sessions_other_apis_and_calls_outside_the_window_out_of_the_calls() {
        var page = tracingRepository
            .searchSessionCalls(QUERY_CONTEXT, new SessionCallSearchCriteria(LIVE_SESSION_SCOPE, null, 10))
            .blockingGet();

        assertThat(page.calls())
            .extracting(SessionCall::spanId)
            .doesNotContain(
                Fixtures.CHILD_SPAN_ID,
                Fixtures.OTHER_SESSION_CALL.spanId(),
                Fixtures.OTHER_API_CALL.spanId(),
                Fixtures.OUT_OF_WINDOW_CALL.spanId()
            );
    }

    @Test
    public void should_leave_the_calls_of_the_same_session_id_in_another_environment_out() {
        var page = tracingRepository
            .searchSessionCalls(QUERY_CONTEXT, new SessionCallSearchCriteria(LIVE_SESSION_SCOPE, null, 10))
            .blockingGet();

        assertThat(page.calls()).extracting(SessionCall::spanId).doesNotContain(Fixtures.OTHER_ENVIRONMENT_CALL.spanId());
    }

    @Test
    public void should_return_no_more_calls_than_the_limit() {
        var page = tracingRepository
            .searchSessionCalls(QUERY_CONTEXT, new SessionCallSearchCriteria(LIVE_SESSION_SCOPE, null, 2))
            .blockingGet();

        assertThat(page.calls()).containsExactly(Fixtures.CALL_6, Fixtures.CALL_5B);
        assertThat(page.total()).isEqualTo(7L);
    }

    @Test
    public void should_list_the_older_calls_after_an_anchor_within_the_same_millisecond() {
        var anchor = new SessionCallAnchor(Fixtures.CALL_5B.startedAt(), Fixtures.CALL_5B.spanId(), Direction.OLDER, false);

        var page = tracingRepository
            .searchSessionCalls(QUERY_CONTEXT, new SessionCallSearchCriteria(LIVE_SESSION_SCOPE, anchor, 2))
            .blockingGet();

        assertThat(page.calls()).containsExactly(Fixtures.CALL_5A, Fixtures.CALL_4);
    }

    @Test
    public void should_list_the_newer_calls_before_an_anchor_within_the_same_millisecond() {
        var anchor = new SessionCallAnchor(Fixtures.CALL_5A.startedAt(), Fixtures.CALL_5A.spanId(), Direction.NEWER, false);

        var page = tracingRepository
            .searchSessionCalls(QUERY_CONTEXT, new SessionCallSearchCriteria(LIVE_SESSION_SCOPE, anchor, 1))
            .blockingGet();

        assertThat(page.calls()).containsExactly(Fixtures.CALL_5B);
    }

    @Test
    public void should_list_the_newer_calls_newest_first() {
        var anchor = new SessionCallAnchor(Fixtures.CALL_5A.startedAt(), Fixtures.CALL_5A.spanId(), Direction.NEWER, false);

        var page = tracingRepository
            .searchSessionCalls(QUERY_CONTEXT, new SessionCallSearchCriteria(LIVE_SESSION_SCOPE, anchor, 2))
            .blockingGet();

        assertThat(page.calls()).containsExactly(Fixtures.CALL_6, Fixtures.CALL_5B);
    }

    @Test
    public void should_stop_the_older_calls_at_the_oldest() {
        var anchor = new SessionCallAnchor(Fixtures.CALL_2.startedAt(), Fixtures.CALL_2.spanId(), Direction.OLDER, false);

        var page = tracingRepository
            .searchSessionCalls(QUERY_CONTEXT, new SessionCallSearchCriteria(LIVE_SESSION_SCOPE, anchor, 2))
            .blockingGet();

        assertThat(page.calls()).containsExactly(Fixtures.CALL_1);
    }

    @Test
    public void should_count_every_call_of_the_session_whatever_the_anchor() {
        var anchor = new SessionCallAnchor(Fixtures.CALL_1.startedAt(), Fixtures.CALL_1.spanId(), Direction.OLDER, false);

        var page = tracingRepository
            .searchSessionCalls(QUERY_CONTEXT, new SessionCallSearchCriteria(LIVE_SESSION_SCOPE, anchor, 2))
            .blockingGet();

        assertThat(page.calls()).isEmpty();
        assertThat(page.total()).isEqualTo(7L);
    }

    @Test
    public void should_start_an_included_older_anchor_on_its_call() {
        var anchor = new SessionCallAnchor(Fixtures.CALL_5B.startedAt(), Fixtures.CALL_5B.spanId(), Direction.OLDER, true);

        var page = tracingRepository
            .searchSessionCalls(QUERY_CONTEXT, new SessionCallSearchCriteria(LIVE_SESSION_SCOPE, anchor, 2))
            .blockingGet();

        assertThat(page.calls()).containsExactly(Fixtures.CALL_5B, Fixtures.CALL_5A);
        assertThat(page.total()).isEqualTo(7L);
    }

    @Test
    public void should_leave_a_newer_call_of_the_same_millisecond_out_of_an_included_older_anchor_page() {
        var anchor = new SessionCallAnchor(Fixtures.CALL_5A.startedAt(), Fixtures.CALL_5A.spanId(), Direction.OLDER, true);

        var page = tracingRepository
            .searchSessionCalls(QUERY_CONTEXT, new SessionCallSearchCriteria(LIVE_SESSION_SCOPE, anchor, 2))
            .blockingGet();

        assertThat(page.calls()).containsExactly(Fixtures.CALL_5A, Fixtures.CALL_4);
    }

    @Test
    public void should_report_newer_calls_than_an_older_anchor_in_the_middle_of_the_list() {
        var anchor = new SessionCallAnchor(Fixtures.CALL_4.startedAt(), Fixtures.CALL_4.spanId(), Direction.OLDER, true);

        var page = tracingRepository
            .searchSessionCalls(QUERY_CONTEXT, new SessionCallSearchCriteria(LIVE_SESSION_SCOPE, anchor, 2))
            .blockingGet();

        assertThat(page.hasNewer()).isTrue();
    }

    @Test
    public void should_report_no_newer_calls_than_the_newest_call() {
        var anchor = new SessionCallAnchor(Fixtures.CALL_6.startedAt(), Fixtures.CALL_6.spanId(), Direction.OLDER, true);

        var page = tracingRepository
            .searchSessionCalls(QUERY_CONTEXT, new SessionCallSearchCriteria(LIVE_SESSION_SCOPE, anchor, 2))
            .blockingGet();

        assertThat(page.calls()).containsExactly(Fixtures.CALL_6, Fixtures.CALL_5B);
        assertThat(page.hasNewer()).isFalse();
    }

    @Test
    public void should_report_a_newer_call_of_the_same_millisecond() {
        var anchor = new SessionCallAnchor(Fixtures.CALL_5A.startedAt(), Fixtures.CALL_5A.spanId(), Direction.OLDER, true);

        var page = tracingRepository
            .searchSessionCalls(QUERY_CONTEXT, new SessionCallSearchCriteria(WINDOW_ENDING_ON_CALL_5, anchor, 2))
            .blockingGet();

        assertThat(page.hasNewer()).isTrue();
    }

    @Test
    public void should_not_report_an_older_call_of_the_same_millisecond_as_newer() {
        var anchor = new SessionCallAnchor(Fixtures.CALL_5B.startedAt(), Fixtures.CALL_5B.spanId(), Direction.OLDER, true);

        var page = tracingRepository
            .searchSessionCalls(QUERY_CONTEXT, new SessionCallSearchCriteria(WINDOW_ENDING_ON_CALL_5, anchor, 2))
            .blockingGet();

        assertThat(page.hasNewer()).isFalse();
    }

    @Test
    public void should_include_a_call_started_on_the_start_of_the_window() {
        var page = tracingRepository
            .searchSessionCalls(QUERY_CONTEXT, new SessionCallSearchCriteria(WINDOW_STARTING_ON_CALL_1, null, 10))
            .blockingGet();

        assertThat(page.calls()).contains(Fixtures.CALL_1);
    }

    @Test
    public void should_return_no_calls_for_an_unknown_session() {
        var scope = new SessionCallScope(
            "unknown-session",
            Fixtures.LIVE_SESSION_API_ID,
            Fixtures.ENV_ID,
            Fixtures.LIVE_SESSION_FROM,
            Fixtures.LIVE_SESSION_TO
        );

        var page = tracingRepository.searchSessionCalls(QUERY_CONTEXT, new SessionCallSearchCriteria(scope, null, 10)).blockingGet();

        assertThat(page.calls()).isEmpty();
        assertThat(page.total()).isZero();
    }

    @Test
    public void should_find_a_call_of_a_live_session_with_its_trace_its_gateway_its_start_and_its_duration() {
        var call = tracingRepository.findSessionCall(QUERY_CONTEXT, LIVE_SESSION_SCOPE, Fixtures.CALL_5A.spanId()).blockingGet();

        assertThat(call).isEqualTo(
            new SessionCallLocation(
                Fixtures.CALL_5A.traceId(),
                Fixtures.LIVE_SESSION_GATEWAY,
                Fixtures.CALL_5A_START_TIME,
                Fixtures.CALL_5A_DURATION_NANOS
            )
        );
    }

    @Test
    public void should_not_find_an_unknown_call() {
        var call = tracingRepository.findSessionCall(QUERY_CONTEXT, LIVE_SESSION_SCOPE, Fixtures.UNKNOWN_SPAN_ID).blockingGet();

        assertThat(call).isNull();
    }

    @Test
    public void should_not_find_a_span_of_the_session_that_is_not_a_server_span() {
        var call = tracingRepository.findSessionCall(QUERY_CONTEXT, LIVE_SESSION_SCOPE, Fixtures.CHILD_SPAN_ID).blockingGet();

        assertThat(call).isNull();
    }

    @Test
    public void should_not_find_a_call_of_another_session() {
        var call = tracingRepository.findSessionCall(QUERY_CONTEXT, LIVE_SESSION_SCOPE, Fixtures.OTHER_SESSION_CALL.spanId()).blockingGet();

        assertThat(call).isNull();
    }

    @Test
    public void should_not_find_a_call_of_another_api() {
        var call = tracingRepository.findSessionCall(QUERY_CONTEXT, LIVE_SESSION_SCOPE, Fixtures.OTHER_API_CALL.spanId()).blockingGet();

        assertThat(call).isNull();
    }

    @Test
    public void should_not_find_a_call_of_the_session_in_another_environment() {
        var call = tracingRepository
            .findSessionCall(QUERY_CONTEXT, LIVE_SESSION_SCOPE, Fixtures.OTHER_ENVIRONMENT_CALL.spanId())
            .blockingGet();

        assertThat(call).isNull();
    }

    @Test
    public void should_not_find_a_call_outside_the_window_of_the_session() {
        var call = tracingRepository.findSessionCall(QUERY_CONTEXT, LIVE_SESSION_SCOPE, Fixtures.OUT_OF_WINDOW_CALL.spanId()).blockingGet();

        assertThat(call).isNull();
    }

    @Test
    public void should_get_the_spans_of_a_call_in_its_window_and_not_those_of_the_other_call_of_its_trace() {
        Trace trace = tracingRepository
            .getTrace(QUERY_CONTEXT, Fixtures.SHARED_TRACE_ID, Map.of(), Fixtures.CALL_3.startedAt(), Fixtures.CALL_3_END_TIME)
            .blockingGet();

        assertThat(trace.spans())
            .extracting(TraceSpan::spanId)
            .containsExactlyInAnyOrder(Fixtures.CALL_3.spanId(), Fixtures.CALL_3_LAST_MILLISECOND_SPAN_ID);
    }

    /**
     * Trace fixtures the implementation's {@code TestRepositoryInitializer.setUp()} must seed in the backend before each
     * test runs. Defined as a single source of truth so impl-side seeding and assertion expectations stay aligned.
     * <p>
     * Trace IDs are 32-character lowercase hex with a non-zero leading byte: some backends (Tempo) strip leading-zero
     * bytes when echoing IDs back through their search API, which would break exact-match assertions on round-trip.
     */
    public static final class Fixtures {

        /**
         * Tenancy values used by {@link #QUERY_CONTEXT}. Implementations whose backend resolves indices/tenants from
         * the org id ({@code traces-apim.otel-{orgId}} for Elasticsearch; {@code X-Scope-OrgID} for Tempo) must seed
         * fixtures under this org so the contract tests find them.
         */
        public static final String ORG_ID = "test-org";
        public static final String ENV_ID = "test-env";

        public static final String SERVICE_NAME = "test-service";

        public static final String TRACE_OK_ID = "a1b2c3d4e5f60718293a4b5c6d7e8f01";
        public static final String TRACE_OK_ROOT_OPERATION = "GET /ok";
        public static final Instant TRACE_OK_START_TIME = Instant.parse("2026-04-30T10:00:00Z");

        public static final String TRACE_ERROR_ID = "a1b2c3d4e5f60718293a4b5c6d7e8f02";
        public static final String TRACE_ERROR_ROOT_OPERATION = "GET /error";
        public static final Instant TRACE_ERROR_START_TIME = Instant.parse("2026-04-30T10:01:00Z");

        /** Valid-shape trace id (32-hex) that no fixture seeds — used by the not-found test. */
        public static final String UNKNOWN_TRACE_ID = "deadbeef0000000000000000beefdead";

        /**
         * Service of the live session spans, distinct from {@link #SERVICE_NAME} so they stay out of the trace search
         * fixtures. Live session spans carry {@link #ENV_ID}, the session id and the API id on their resource.
         */
        public static final String LIVE_SESSION_SERVICE_NAME = "live-session-gateway";
        public static final String LIVE_SESSION_ID = "live-session-1";
        public static final String OTHER_LIVE_SESSION_ID = "live-session-2";
        public static final String LIVE_SESSION_API_ID = "live-session-api-1";
        public static final String OTHER_API_ID = "live-session-api-2";
        public static final String OTHER_ENV_ID = "test-env-2";
        public static final Instant LIVE_SESSION_FROM = Instant.parse("2026-05-01T10:00:00Z");
        public static final Instant LIVE_SESSION_TO = Instant.parse("2026-05-01T10:10:00Z");
        /** The gateway writing the live session spans, named on their resource. */
        public static final Gateway LIVE_SESSION_GATEWAY = new Gateway("live-session-gateway-instance-1", "live-session-gateway-host-1");

        /**
         * What the server span of each call lasts beyond its whole milliseconds, so the duration of a listed call proves
         * the conversion truncates.
         */
        public static final long CALL_DURATION_REMAINDER_NANOS = 900_000L;

        /**
         * The calls of {@link #LIVE_SESSION_ID} on {@link #LIVE_SESSION_API_ID}, each recorded as the server span the
         * gateway writes. Their durations are seeded with sub-millisecond remainders and their start times are the
         * millisecond Elasticsearch sorts on.
         */
        public static final SessionCall CALL_1 = new SessionCall(
            "c0ffee0000000001",
            "b1c2d3e4f5a60718293a4b5c6d7e0001",
            "GET",
            "/calls/1",
            200,
            12L,
            Instant.parse("2026-05-01T10:01:00Z")
        );
        /** A call without status code: the connection closed before a response. */
        public static final SessionCall CALL_2 = new SessionCall(
            "c0ffee0000000002",
            "b1c2d3e4f5a60718293a4b5c6d7e0002",
            "POST",
            "/calls/2",
            null,
            3L,
            Instant.parse("2026-05-01T10:02:00Z")
        );
        /** {@link #CALL_3} and {@link #CALL_4} were sent with the same {@code traceparent}: one trace, two calls. */
        public static final String SHARED_TRACE_ID = "b1c2d3e4f5a60718293a4b5c6d7e0034";
        public static final SessionCall CALL_3 = new SessionCall(
            "c0ffee0000000003",
            SHARED_TRACE_ID,
            "GET",
            "/calls/3",
            200,
            5L,
            Instant.parse("2026-05-01T10:03:00Z")
        );
        public static final SessionCall CALL_4 = new SessionCall(
            "c0ffee0000000004",
            SHARED_TRACE_ID,
            "DELETE",
            "/calls/4",
            404,
            4L,
            Instant.parse("2026-05-01T10:04:00Z")
        );
        /** When the server span of {@link #CALL_3} ends: it starts on its millisecond and lasts 5.9 ms. */
        public static final Instant CALL_3_END_TIME = CALL_3.startedAt().plusNanos(
            CALL_3.durationMs() * 1_000_000L + CALL_DURATION_REMAINDER_NANOS
        );
        /**
         * An internal span of {@link #CALL_3} starting in the call's last millisecond, after {@link #CALL_3_END_TIME}
         * truncated to the millisecond: a window on the call keeps it only when rounded outward.
         */
        public static final String CALL_3_LAST_MILLISECOND_SPAN_ID = "c0ffee00000000c3";
        public static final Instant CALL_3_LAST_MILLISECOND_SPAN_START_TIME = Instant.parse("2026-05-01T10:03:00.005500Z");
        /**
         * Started in the same millisecond as {@link #CALL_5B} but later within it: the span id, not the
         * sub-millisecond, orders the two, so {@link #CALL_5B} comes first.
         */
        public static final SessionCall CALL_5A = new SessionCall(
            "c0ffee000000005a",
            "b1c2d3e4f5a60718293a4b5c6d7e005a",
            "GET",
            "/calls/5a",
            200,
            2L,
            Instant.parse("2026-05-01T10:05:00.123Z")
        );
        /** When the server span of {@link #CALL_5A} starts: 0.9 ms into the millisecond Elasticsearch sorts it on. */
        public static final Instant CALL_5A_START_TIME = Instant.parse("2026-05-01T10:05:00.123900Z");
        /** How long the server span of {@link #CALL_5A} lasts: its whole milliseconds and the remainder. */
        public static final long CALL_5A_DURATION_NANOS = CALL_5A.durationMs() * 1_000_000L + CALL_DURATION_REMAINDER_NANOS;
        public static final SessionCall CALL_5B = new SessionCall(
            "c0ffee000000005b",
            "b1c2d3e4f5a60718293a4b5c6d7e005b",
            "GET",
            "/calls/5b",
            200,
            2L,
            Instant.parse("2026-05-01T10:05:00.123Z")
        );
        public static final SessionCall CALL_6 = new SessionCall(
            "c0ffee0000000006",
            "b1c2d3e4f5a60718293a4b5c6d7e0006",
            "PUT",
            "/calls/6?page=2",
            500,
            7L,
            Instant.parse("2026-05-01T10:06:00Z")
        );
        /** The calls of the session, newest first. */
        public static final List<SessionCall> LIVE_SESSION_CALLS = List.of(CALL_6, CALL_5B, CALL_5A, CALL_4, CALL_3, CALL_2, CALL_1);

        /** An internal span of {@link #CALL_1}, carrying the session id like every span of a captured call. */
        public static final String CHILD_SPAN_ID = "c0ffee00000000c1";
        /** When {@link #CHILD_SPAN_ID} starts: 95 125 ns into its millisecond, a sub-millisecond part with fewer than six digits. */
        public static final Instant CHILD_SPAN_START_TIME = Instant.parse("2026-05-01T10:01:00.001095125Z");
        /** A client span of {@link #CALL_1}: the gateway calling the endpoint. */
        public static final String CLIENT_SPAN_ID = "c0ffee00000000c2";
        /** Valid-shape span id (16-hex) that no fixture seeds. */
        public static final String UNKNOWN_SPAN_ID = "deadbeef0000beef";
        /** Server spans the session's calls leave out. */
        public static final SessionCall OTHER_SESSION_CALL = new SessionCall(
            "c0ffee00000000e1",
            "b1c2d3e4f5a60718293a4b5c6d7e00e1",
            "GET",
            "/other-session",
            200,
            1L,
            Instant.parse("2026-05-01T10:03:30Z")
        );
        public static final SessionCall OTHER_API_CALL = new SessionCall(
            "c0ffee00000000e2",
            "b1c2d3e4f5a60718293a4b5c6d7e00e2",
            "GET",
            "/other-api",
            200,
            1L,
            Instant.parse("2026-05-01T10:03:40Z")
        );
        /** A call of {@link #LIVE_SESSION_ID} on {@link #LIVE_SESSION_API_ID}, captured in {@link #OTHER_ENV_ID}. */
        public static final SessionCall OTHER_ENVIRONMENT_CALL = new SessionCall(
            "c0ffee00000000e4",
            "b1c2d3e4f5a60718293a4b5c6d7e00e4",
            "GET",
            "/other-environment",
            200,
            1L,
            Instant.parse("2026-05-01T10:03:50Z")
        );
        public static final SessionCall OUT_OF_WINDOW_CALL = new SessionCall(
            "c0ffee00000000e3",
            "b1c2d3e4f5a60718293a4b5c6d7e00e3",
            "GET",
            "/out-of-window",
            200,
            1L,
            Instant.parse("2026-05-01T10:15:00Z")
        );

        private Fixtures() {}
    }
}
