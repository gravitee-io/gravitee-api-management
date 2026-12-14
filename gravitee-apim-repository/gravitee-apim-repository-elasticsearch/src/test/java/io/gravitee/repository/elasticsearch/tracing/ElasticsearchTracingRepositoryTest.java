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
package io.gravitee.repository.elasticsearch.tracing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.gravitee.common.data.domain.Page;
import io.gravitee.elasticsearch.client.Client;
import io.gravitee.elasticsearch.model.Aggregation;
import io.gravitee.elasticsearch.model.SearchHit;
import io.gravitee.elasticsearch.model.SearchHits;
import io.gravitee.elasticsearch.model.SearchResponse;
import io.gravitee.elasticsearch.model.Sort;
import io.gravitee.elasticsearch.model.TotalHits;
import io.gravitee.repository.common.query.QueryContext;
import io.gravitee.repository.tracing.model.SessionCall;
import io.gravitee.repository.tracing.model.SessionCallAnchor;
import io.gravitee.repository.tracing.model.SessionCallAnchor.Direction;
import io.gravitee.repository.tracing.model.SessionCallLocation;
import io.gravitee.repository.tracing.model.SessionCallLocation.Gateway;
import io.gravitee.repository.tracing.model.SessionCallPage;
import io.gravitee.repository.tracing.model.SessionCallScope;
import io.gravitee.repository.tracing.model.SessionCallSearchCriteria;
import io.gravitee.repository.tracing.model.Trace;
import io.gravitee.repository.tracing.model.TraceSearchCriteria;
import io.gravitee.repository.tracing.model.TraceSpan;
import io.reactivex.rxjava3.core.Single;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

class ElasticsearchTracingRepositoryTest {

    private static final QueryContext QUERY_CONTEXT = new QueryContext("test-org", "test-env");

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final SessionCallScope SESSION_CALL_SCOPE = new SessionCallScope(
        "session-1",
        "api-1",
        "env-1",
        Instant.parse("2026-05-01T10:00:00Z"),
        Instant.parse("2026-05-01T10:10:00Z")
    );

    private static final String SESSION_CALL_FILTER = """
        "query": {
          "bool": {
            "filter": [
              { "term": { "resource.attributes.gravitee.live_session.id": "session-1" } },
              { "term": { "resource.attributes.gravitee.api.id": "api-1" } },
              { "term": { "resource.attributes.gravitee.env.id": "env-1" } },
              { "term": { "kind": "Server" } },
              { "range": { "@timestamp": { "gte": "2026-05-01T10:00:00Z", "lte": "2026-05-01T10:10:00Z" } } }
            ]
          }
        }""";

    /** Counts the calls newer than an included anchor at 10:05:00.123 with span id c0ffee000000005b. */
    private static final String NEWER_AGGREGATION = """
        "aggs": {
          "newer": {
            "filter": {
              "bool": {
                "should": [
                  { "range": { "@timestamp": { "gt": "2026-05-01T10:05:00.123Z", "format": "strict_date_optional_time_nanos" } } },
                  {
                    "bool": {
                      "filter": [
                        { "term": { "@timestamp": "2026-05-01T10:05:00.123Z" } },
                        { "range": { "span_id": { "gt": "c0ffee000000005b" } } }
                      ]
                    }
                  }
                ],
                "minimum_should_match": 1
              }
            },
            "aggs": { "calls": { "value_count": { "field": "span_id" } } }
          }
        }""";

    private Client client;
    private ElasticsearchTracingRepository repository;

    @BeforeEach
    void setUp() {
        client = Mockito.mock(Client.class);
        repository = new ElasticsearchTracingRepository("traces-apim.otel-{orgId}", client);
    }

    private void stubBackends(SearchResponse traceResponse) {
        when(client.search(any(), any(), any())).thenReturn(Single.just(traceResponse));
    }

    private JsonNode capturedSearchBody() throws Exception {
        ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);
        Mockito.verify(client).search(any(), eq(null), bodyCaptor.capture());
        return MAPPER.readTree(bodyCaptor.getValue());
    }

    @Test
    void searchTraces_should_substitute_orgId_in_index_and_build_aggregation_query() throws Exception {
        when(client.search(any(), any(), any())).thenReturn(Single.just(new SearchResponse()));

        // Pin the wire shape: attributeFilters go to attributes.* unconditionally, resourceAttributeFilters
        // go to resource.attributes.* — no key-prefix heuristics. Service identity (a resource concept) must
        // be declared explicitly by the caller via resourceAttributeFilters.
        TraceSearchCriteria criteria = new TraceSearchCriteria(
            Map.of("http.status_code", "200"),
            5,
            Instant.parse("2026-04-30T09:00:00Z"),
            Instant.parse("2026-04-30T11:00:00Z"),
            Map.of("service.name", "test-service", "gravitee.environment.id", "test-env")
        );

        repository.searchTraces(QUERY_CONTEXT, criteria).blockingGet();

        ArgumentCaptor<String> indexCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);
        Mockito.verify(client).search(indexCaptor.capture(), eq(null), bodyCaptor.capture());

        // Hyphen in orgId preserved: the {orgId} placeholder lives in the namespace slot of the
        // shipped template (traces-apim.otel-{orgId}), and the OTel namespace rule keeps hyphens —
        // matches what the collector writes (see OtelDataStreamIndexUtils javadoc).
        assertThat(indexCaptor.getValue()).isEqualTo("traces-apim.otel-test-org");

        JsonNode body = MAPPER.readTree(bodyCaptor.getValue());
        JsonNode filter = body.path("query").path("bool").path("filter");
        // Clause order: time range, then attribute filters, then resource-attribute filters.
        assertThat(filter.get(0).path("range").path("@timestamp").path("gte").asText()).isEqualTo("2026-04-30T09:00:00Z");
        assertThat(filter.get(1).path("term").path("attributes.http.status_code").asText()).isEqualTo("200");
        // service.name + gravitee.environment.id both land on resource.attributes.* — gather both into a set
        // since the resource-filter iteration order is the criteria map's iteration order (unspecified for
        // Map.of) and we only care about contents, not order.
        java.util.Map<String, String> resourceClauses = new java.util.HashMap<>();
        for (int i = 2; i < 4; i++) {
            JsonNode term = filter.get(i).path("term");
            term.fields().forEachRemaining(e -> resourceClauses.put(e.getKey(), e.getValue().asText()));
        }
        assertThat(resourceClauses)
            .containsEntry("resource.attributes.service.name", "test-service")
            .containsEntry("resource.attributes.gravitee.environment.id", "test-env");
        assertThat(body.path("aggs").path("traces").path("terms").path("field").asText()).isEqualTo("trace_id");
        assertThat(body.path("aggs").path("traces").path("terms").path("size").asInt()).isEqualTo(5);
        // Sibling cardinality agg drives the distinct-trace total used for pagination.
        assertThat(body.path("aggs").path("total_traces").path("cardinality").path("field").asText()).isEqualTo("trace_id");
    }

    @Test
    void searchTraces_should_cap_aggregation_size_when_caller_requests_more_than_max_search_results() throws Exception {
        // Defensive cap on the terms-agg size: ES coordinator's search.max_buckets defaults to 10 000 and a
        // larger value is rejected with circuit_breaking_exception. 200 mirrors the impl constant.
        when(client.search(any(), any(), any())).thenReturn(Single.just(new SearchResponse()));

        TraceSearchCriteria criteria = new TraceSearchCriteria(Map.of(), 100_000, null, null, Map.of());

        repository.searchTraces(QUERY_CONTEXT, criteria).blockingGet();

        ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);
        Mockito.verify(client).search(any(), eq(null), bodyCaptor.capture());
        JsonNode body = MAPPER.readTree(bodyCaptor.getValue());
        assertThat(body.path("aggs").path("traces").path("terms").path("size").asInt()).isEqualTo(200);
    }

    @Test
    void searchTraces_should_map_aggregation_buckets_to_traces() {
        SearchResponse response = new SearchResponse();
        response.setAggregations(Map.of("traces", buildTracesAggregation(), "total_traces", cardinalityAggregation(1.0f)));
        when(client.search(any(), any(), any())).thenReturn(Single.just(response));

        TraceSearchCriteria criteria = new TraceSearchCriteria(Map.of(), 20, null, null, Map.of());
        Page<Trace> page = repository.searchTraces(QUERY_CONTEXT, criteria).blockingGet();
        List<Trace> traces = page.getContent();

        assertThat(page.getTotalElements()).isEqualTo(1L);
        assertThat(traces).hasSize(1);
        Trace trace = traces.get(0);
        assertThat(trace.traceId()).isEqualTo("a1b2c3d4");
        assertThat(trace.rootService()).isEqualTo("test-service");
        assertThat(trace.rootOperation()).isEqualTo("GET /ok");
        assertThat(trace.durationNanos()).isEqualTo(5_000_000L);
        // Root span's status drives the trace-level rollup when no span errored — buildTracesAggregation seeds it
        // with STATUS_CODE_OK so the bucket should resolve to OK (not UNSET).
        assertThat(trace.status()).isEqualTo("OK");
        // doc_count on the bucket = number of spans for that trace_id. Fixture sets it to 3.
        assertThat(trace.spanCount()).isEqualTo(3);
        assertThat(trace.startTime()).isEqualTo(Instant.parse("2026-04-30T10:00:00Z"));
        assertThat(trace.spans()).isEmpty();
    }

    @Test
    void getTrace_should_wrap_query_in_bool_filter_when_resource_filters_present() throws Exception {
        SearchResponse response = new SearchResponse();
        SearchHits hits = new SearchHits();
        SearchHit hit = new SearchHit();
        hit.setSource(buildSpanSource());
        hits.setHits(List.of(hit));
        response.setSearchHits(hits);
        stubBackends(response);

        Trace trace = repository.getTrace(QUERY_CONTEXT, "a1b2c3d4", Map.of("gravitee.environment.id", "test-env")).blockingGet();

        ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);
        Mockito.verify(client).search(any(), eq(null), bodyCaptor.capture());
        JsonNode body = MAPPER.readTree(bodyCaptor.getValue());
        // With resource filters set, getTrace switches from a top-level term to a bool.filter so both the trace_id
        // and the resource clauses land in the same query.
        JsonNode filter = body.path("query").path("bool").path("filter");
        assertThat(filter.get(0).path("term").path("trace_id").asText()).isEqualTo("a1b2c3d4");
        assertThat(filter.get(1).path("term").path("resource.attributes.gravitee.environment.id").asText()).isEqualTo("test-env");

        assertThat(trace).isNotNull();
        assertThat(trace.traceId()).isEqualTo("a1b2c3d4");
        assertThat(trace.spans()).hasSize(1);
        TraceSpan span = trace.spans().get(0);
        assertThat(span.spanId()).isEqualTo("span-1");
        assertThat(span.serviceName()).isEqualTo("test-service");
        assertThat(span.attributes()).containsEntry("http.status_code", "200");
        // OTel status normalised to UNSET/OK/ERROR and injected as a span attribute (mirrors the Tempo impl), so
        // a UI / contract caller sees the same attribute regardless of which backend serves the request.
        assertThat(span.attributes()).containsEntry("otel.status_code", "OK");
        assertThat(span.events()).hasSize(1);
        assertThat(span.events().get(0).name()).isEqualTo("exception");
    }

    @Test
    void getTrace_should_promote_trace_status_to_ERROR_when_any_span_has_error_short_form_status() {
        // The OTel ES exporter (otel mapping mode, recent versions) writes status.code as the short form ("Error"),
        // not the proto-enum-suffix form ("STATUS_CODE_ERROR"). Both must work.
        SearchResponse response = new SearchResponse();
        SearchHits hits = new SearchHits();
        SearchHit hit = new SearchHit();
        Map<String, Object> source = new HashMap<>();
        source.put("trace_id", "a1b2c3d4");
        source.put("span_id", "span-err");
        source.put("name", "errored");
        source.put("@timestamp", "2026-04-30T10:00:00Z");
        source.put("duration", 1L);
        source.put("status", Map.of("code", "Error"));
        hit.setSource(MAPPER.valueToTree(source));
        hits.setHits(List.of(hit));
        response.setSearchHits(hits);
        stubBackends(response);

        Trace trace = repository.getTrace(QUERY_CONTEXT, "a1b2c3d4", Map.of()).blockingGet();

        assertThat(trace).isNotNull();
        // Trace-level status rolls up to ERROR because at least one span reported ERROR. Wire vocabulary matches
        // per-span status (UNSET / OK / ERROR) so the UI can reuse the same lookup.
        assertThat(trace.status()).isEqualTo("ERROR");
        assertThat(trace.spanCount()).isEqualTo(1);
        assertThat(trace.spans().get(0).attributes()).containsEntry("otel.status_code", "ERROR");
    }

    @Test
    void getTrace_should_read_the_kind_of_each_span() {
        ObjectNode source = (ObjectNode) buildSpanSource();
        source.put("kind", "Server");
        stubBackends(spanResponse(source));

        Trace trace = repository.getTrace(QUERY_CONTEXT, "a1b2c3d4", Map.of()).blockingGet();

        assertThat(trace.spans()).extracting(TraceSpan::kind).containsExactly("Server");
    }

    @Test
    void getTrace_should_leave_the_kind_empty_when_the_span_has_none() {
        stubBackends(spanResponse(buildSpanSource()));

        Trace trace = repository.getTrace(QUERY_CONTEXT, "a1b2c3d4", Map.of()).blockingGet();

        assertThat(trace.spans()).extracting(TraceSpan::kind).containsOnlyNulls();
    }

    @Test
    void parseInstant_should_handle_otel_epoch_millis_decimal_string() {
        // OTel ES exporter (otel mapping mode) writes @timestamp as "<epoch-ms>.<sub-ms-digits>" — a decimal-shaped
        // string of epoch ms with sub-millisecond precision. The parser must extract both pieces to produce a
        // correct Instant.
        SearchResponse response = new SearchResponse();
        SearchHits hits = new SearchHits();
        SearchHit hit = new SearchHit();
        Map<String, Object> source = new HashMap<>();
        source.put("trace_id", "a1b2c3d4");
        source.put("span_id", "span-1");
        source.put("name", "POST /proxy");
        source.put("@timestamp", "1778515640168.675208");
        source.put("duration", 11107458L);
        hit.setSource(MAPPER.valueToTree(source));
        hits.setHits(List.of(hit));
        response.setSearchHits(hits);
        stubBackends(response);

        Trace trace = repository.getTrace(QUERY_CONTEXT, "a1b2c3d4", Map.of()).blockingGet();

        assertThat(trace).isNotNull();
        assertThat(trace.startTime()).isEqualTo(Instant.ofEpochSecond(1778515640L, 168_675_208L));
        assertThat(trace.spans().get(0).startTime()).isEqualTo(Instant.ofEpochSecond(1778515640L, 168_675_208L));
    }

    @Test
    void getTrace_should_complete_empty_when_no_hits() {
        SearchResponse response = new SearchResponse();
        SearchHits hits = new SearchHits();
        hits.setHits(List.of());
        response.setSearchHits(hits);
        stubBackends(response);

        Trace trace = repository.getTrace(QUERY_CONTEXT, "missing", Map.of()).blockingGet();

        assertThat(trace).isNull();
    }

    @Test
    void resolveIndex_should_lowercase_placeholder_values_to_match_data_stream_convention() {
        when(client.search(any(), any(), any())).thenReturn(Single.just(new SearchResponse()));
        // QueryContext orgId comes through as the caller-provided casing — typically "DEFAULT" for the default org.
        // OTel collectors write to lowercase data-stream names (ES data streams require lowercase), so the index
        // must resolve to traces-apim.otel-default regardless of input casing.
        QueryContext upperCase = new QueryContext("DEFAULT", "PROD");
        ElasticsearchTracingRepository repo = new ElasticsearchTracingRepository("traces-apim.otel-{orgId}-{envId}", client);

        repo.searchTraces(upperCase, new TraceSearchCriteria(Map.of(), 20, null, null, Map.of())).blockingGet();

        ArgumentCaptor<String> indexCaptor = ArgumentCaptor.forClass(String.class);
        Mockito.verify(client).search(indexCaptor.capture(), eq(null), any());
        assertThat(indexCaptor.getValue()).isEqualTo("traces-apim.otel-default-prod");
    }

    @Test
    void searchTraces_should_emit_resource_attribute_filters_on_resource_side() throws Exception {
        // resourceAttributeFilters are an explicit caller signal — the impl emits them on resource.attributes.*
        // without any prefix heuristic or hardcoded key list. Span tags stay on attributes.*.
        when(client.search(any(), any(), any())).thenReturn(Single.just(new SearchResponse()));
        TraceSearchCriteria criteria = new TraceSearchCriteria(
            Map.of("http.method", "GET"),
            20,
            null,
            null,
            Map.of("gravitee.module", "apim")
        );

        repository.searchTraces(QUERY_CONTEXT, criteria).blockingGet();

        ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);
        Mockito.verify(client).search(any(), eq(null), bodyCaptor.capture());
        JsonNode body = MAPPER.readTree(bodyCaptor.getValue());
        JsonNode filter = body.path("query").path("bool").path("filter");
        boolean hasResourceModuleFilter = false;
        boolean hasSpanHttpMethodFilter = false;
        for (JsonNode clause : filter) {
            JsonNode term = clause.path("term");
            if ("apim".equals(term.path("resource.attributes.gravitee.module").asText(null))) hasResourceModuleFilter = true;
            if ("GET".equals(term.path("attributes.http.method").asText(null))) hasSpanHttpMethodFilter = true;
        }
        assertThat(hasResourceModuleFilter).as("gravitee.module → resource.attributes.gravitee.module").isTrue();
        assertThat(hasSpanHttpMethodFilter).as("http.method → attributes.http.method").isTrue();
    }

    @Test
    void searchTraces_should_match_all_when_no_filters_provided() throws Exception {
        when(client.search(any(), any(), any())).thenReturn(Single.just(new SearchResponse()));

        repository.searchTraces(QUERY_CONTEXT, new TraceSearchCriteria(Map.of(), 20, null, null, Map.of())).blockingGet();

        ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);
        Mockito.verify(client).search(any(), eq(null), bodyCaptor.capture());
        JsonNode body = MAPPER.readTree(bodyCaptor.getValue());
        // No time range, no attribute filters, no resource filters → match_all rather than an empty bool.filter
        // (ES rejects empty filter arrays).
        assertThat(body.path("query").has("match_all")).isTrue();
    }

    @Test
    void getTrace_should_use_top_level_term_when_no_resource_filters() throws Exception {
        SearchResponse response = new SearchResponse();
        SearchHits hits = new SearchHits();
        hits.setHits(List.of());
        response.setSearchHits(hits);
        stubBackends(response);

        repository.getTrace(QUERY_CONTEXT, "a1b2c3d4", Map.of()).blockingGet();

        ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);
        Mockito.verify(client).search(any(), eq(null), bodyCaptor.capture());
        JsonNode body = MAPPER.readTree(bodyCaptor.getValue());
        // Falls back to the simpler top-level term query — the bool wrapping is only added when resource filters
        // are present.
        assertThat(body.path("query").path("term").path("trace_id").asText()).isEqualTo("a1b2c3d4");
    }

    @Test
    void getTrace_should_read_every_span_of_the_trace_in_start_order_without_a_window() throws Exception {
        stubBackends(new SearchResponse());

        repository.getTrace(QUERY_CONTEXT, "a1b2c3d4", Map.of("gravitee.env.id", "env-1")).blockingGet();

        assertThat(capturedSearchBody()).isEqualTo(
            MAPPER.readTree(
                """
                {
                  "size": 1000,
                  "query": {
                    "bool": {
                      "filter": [
                        { "term": { "trace_id": "a1b2c3d4" } },
                        { "term": { "resource.attributes.gravitee.env.id": "env-1" } }
                      ]
                    }
                  },
                  "sort": [ { "@timestamp": { "order": "asc" } } ]
                }"""
            )
        );
    }

    @Test
    void getTrace_should_read_the_spans_starting_in_the_window_rounded_outward_to_whole_milliseconds() throws Exception {
        stubBackends(new SearchResponse());

        repository
            .getTrace(
                QUERY_CONTEXT,
                "a1b2c3d4",
                Map.of("gravitee.env.id", "env-1"),
                Instant.parse("2026-05-01T10:03:00.000250Z"),
                Instant.parse("2026-05-01T10:03:00.005900Z")
            )
            .blockingGet();

        assertThat(capturedSearchBody()).isEqualTo(
            MAPPER.readTree(
                """
                {
                  "size": 1000,
                  "query": {
                    "bool": {
                      "filter": [
                        { "term": { "trace_id": "a1b2c3d4" } },
                        { "term": { "resource.attributes.gravitee.env.id": "env-1" } },
                        { "range": { "@timestamp": { "gte": "2026-05-01T10:03:00Z", "lt": "2026-05-01T10:03:00.006Z" } } }
                      ]
                    }
                  },
                  "sort": [ { "@timestamp": { "order": "asc" } } ]
                }"""
            )
        );
    }

    @Test
    void getTrace_should_read_every_span_of_the_trace_when_the_window_has_no_bound() throws Exception {
        stubBackends(new SearchResponse());

        repository.getTrace(QUERY_CONTEXT, "a1b2c3d4", Map.of(), null, null).blockingGet();

        assertThat(capturedSearchBody()).isEqualTo(
            MAPPER.readTree(
                """
                {
                  "size": 1000,
                  "query": { "term": { "trace_id": "a1b2c3d4" } },
                  "sort": [ { "@timestamp": { "order": "asc" } } ]
                }"""
            )
        );
    }

    @Test
    void getTrace_should_leave_the_window_open_after_its_start_when_the_end_is_missing() throws Exception {
        stubBackends(new SearchResponse());

        repository.getTrace(QUERY_CONTEXT, "a1b2c3d4", Map.of(), Instant.parse("2026-05-01T10:03:00.000250Z"), null).blockingGet();

        assertThat(capturedSearchBody()).isEqualTo(
            MAPPER.readTree(
                """
                {
                  "size": 1000,
                  "query": {
                    "bool": {
                      "filter": [
                        { "term": { "trace_id": "a1b2c3d4" } },
                        { "range": { "@timestamp": { "gte": "2026-05-01T10:03:00Z" } } }
                      ]
                    }
                  },
                  "sort": [ { "@timestamp": { "order": "asc" } } ]
                }"""
            )
        );
    }

    @Test
    void getTrace_should_leave_the_window_open_before_its_end_when_the_start_is_missing() throws Exception {
        stubBackends(new SearchResponse());

        repository.getTrace(QUERY_CONTEXT, "a1b2c3d4", Map.of(), null, Instant.parse("2026-05-01T10:03:00.005900Z")).blockingGet();

        assertThat(capturedSearchBody()).isEqualTo(
            MAPPER.readTree(
                """
                {
                  "size": 1000,
                  "query": {
                    "bool": {
                      "filter": [
                        { "term": { "trace_id": "a1b2c3d4" } },
                        { "range": { "@timestamp": { "lt": "2026-05-01T10:03:00.006Z" } } }
                      ]
                    }
                  },
                  "sort": [ { "@timestamp": { "order": "asc" } } ]
                }"""
            )
        );
    }

    @Test
    void searchTraces_should_emit_empty_page_when_aggregation_missing() {
        SearchResponse response = new SearchResponse();
        when(client.search(any(), any(), any())).thenReturn(Single.just(response));

        Page<Trace> page = repository
            .searchTraces(QUERY_CONTEXT, new TraceSearchCriteria(Map.of(), 20, null, null, Map.of()))
            .blockingGet();

        assertThat(page.getContent()).isEmpty();
        assertThat(page.getTotalElements()).isZero();
    }

    @Test
    void searchTraces_should_report_distinct_trace_total_from_cardinality_agg() {
        SearchResponse response = new SearchResponse();
        response.setAggregations(Map.of("traces", buildTracesAggregation(), "total_traces", cardinalityAggregation(75.0f)));
        when(client.search(any(), any(), any())).thenReturn(Single.just(response));

        Page<Trace> page = repository
            .searchTraces(QUERY_CONTEXT, new TraceSearchCriteria(Map.of(), 20, null, null, Map.of()))
            .blockingGet();

        // The total is the distinct-trace cardinality (75) — not the size of the returned slice — so callers can
        // derive the real page count.
        assertThat(page.getTotalElements()).isEqualTo(75L);
    }

    @Test
    void searchTraces_should_cap_reported_total_at_max_search_results() {
        SearchResponse response = new SearchResponse();
        response.setAggregations(Map.of("traces", buildTracesAggregation(), "total_traces", cardinalityAggregation(500.0f)));
        when(client.search(any(), any(), any())).thenReturn(Single.just(response));

        Page<Trace> page = repository
            .searchTraces(QUERY_CONTEXT, new TraceSearchCriteria(Map.of(), 20, null, null, Map.of()))
            .blockingGet();

        // 500 distinct traces exist, but the terms agg / fetch-and-slice can only serve 200 — cap the reported total
        // so the UI never advertises pages it can't fill.
        assertThat(page.getTotalElements()).isEqualTo(200L);
    }

    @Test
    void searchSessionCalls_should_query_the_newest_server_spans_of_the_session_within_the_window() throws Exception {
        stubBackends(sessionCallResponse(0L));

        repository.searchSessionCalls(QUERY_CONTEXT, new SessionCallSearchCriteria(SESSION_CALL_SCOPE, null, 2)).blockingGet();

        ArgumentCaptor<String> indexCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);
        Mockito.verify(client).search(indexCaptor.capture(), eq(null), bodyCaptor.capture());
        assertThat(indexCaptor.getValue()).isEqualTo("traces-apim.otel-test-org");
        assertThat(MAPPER.readTree(bodyCaptor.getValue())).isEqualTo(
            MAPPER.readTree(
                """
                {
                  "size": 2,
                  "track_total_hits": true,
                  %s,
                  "sort": [
                    { "@timestamp": { "order": "desc", "format": "strict_date_optional_time_nanos" } },
                    { "span_id": { "order": "desc" } }
                  ]
                }""".formatted(SESSION_CALL_FILTER)
            )
        );
    }

    @Test
    void searchSessionCalls_should_search_after_an_excluded_older_anchor_without_counting_newer_calls() throws Exception {
        stubBackends(sessionCallResponse(0L));
        SessionCallAnchor anchor = new SessionCallAnchor(
            Instant.parse("2026-05-01T10:05:00.123Z"),
            "c0ffee000000005b",
            Direction.OLDER,
            false
        );

        repository.searchSessionCalls(QUERY_CONTEXT, new SessionCallSearchCriteria(SESSION_CALL_SCOPE, anchor, 2)).blockingGet();

        ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);
        Mockito.verify(client).search(any(), eq(null), bodyCaptor.capture());
        assertThat(MAPPER.readTree(bodyCaptor.getValue())).isEqualTo(
            MAPPER.readTree(
                """
                {
                  "size": 2,
                  "track_total_hits": true,
                  %s,
                  "sort": [
                    { "@timestamp": { "order": "desc", "format": "strict_date_optional_time_nanos" } },
                    { "span_id": { "order": "desc" } }
                  ],
                  "search_after": [ "2026-05-01T10:05:00.123Z", "c0ffee000000005b" ]
                }""".formatted(SESSION_CALL_FILTER)
            )
        );
    }

    @Test
    void searchSessionCalls_should_search_just_above_an_included_older_anchor() throws Exception {
        stubBackends(sessionCallResponse(0L));
        SessionCallAnchor anchor = new SessionCallAnchor(
            Instant.parse("2026-05-01T10:05:00.123Z"),
            "c0ffee000000005b",
            Direction.OLDER,
            true
        );

        repository.searchSessionCalls(QUERY_CONTEXT, new SessionCallSearchCriteria(SESSION_CALL_SCOPE, anchor, 2)).blockingGet();

        ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);
        Mockito.verify(client).search(any(), eq(null), bodyCaptor.capture());
        // "c0ffee000000005b0" sorts just above the anchor's span id, so search_after resumes on the anchor call.
        assertThat(MAPPER.readTree(bodyCaptor.getValue())).isEqualTo(
            MAPPER.readTree(
                """
                {
                  "size": 2,
                  "track_total_hits": true,
                  %s,
                  "sort": [
                    { "@timestamp": { "order": "desc", "format": "strict_date_optional_time_nanos" } },
                    { "span_id": { "order": "desc" } }
                  ],
                  "search_after": [ "2026-05-01T10:05:00.123Z", "c0ffee000000005b0" ],
                  %s
                }""".formatted(SESSION_CALL_FILTER, NEWER_AGGREGATION)
            )
        );
    }

    @Test
    void searchSessionCalls_should_search_after_the_anchor_in_ascending_order_for_newer_calls() throws Exception {
        stubBackends(sessionCallResponse(0L));
        SessionCallAnchor anchor = new SessionCallAnchor(
            Instant.parse("2026-05-01T10:05:00.123Z"),
            "c0ffee000000005a",
            Direction.NEWER,
            false
        );

        repository.searchSessionCalls(QUERY_CONTEXT, new SessionCallSearchCriteria(SESSION_CALL_SCOPE, anchor, 2)).blockingGet();

        ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);
        Mockito.verify(client).search(any(), eq(null), bodyCaptor.capture());
        assertThat(MAPPER.readTree(bodyCaptor.getValue())).isEqualTo(
            MAPPER.readTree(
                """
                {
                  "size": 2,
                  "track_total_hits": true,
                  %s,
                  "sort": [
                    { "@timestamp": { "order": "asc", "format": "strict_date_optional_time_nanos" } },
                    { "span_id": { "order": "asc" } }
                  ],
                  "search_after": [ "2026-05-01T10:05:00.123Z", "c0ffee000000005a" ]
                }""".formatted(SESSION_CALL_FILTER)
            )
        );
    }

    @Test
    void searchSessionCalls_should_read_the_call_on_its_server_span() {
        stubBackends(
            sessionCallResponse(
                1L,
                sessionCallHit(
                    "c0ffee0000000006",
                    "2026-05-01T10:06:00.123Z",
                    Map.of("http.method", "GET", "http.target", "/calls/6?page=2", "http.status_code", 200)
                )
            )
        );

        SessionCallPage page = repository
            .searchSessionCalls(QUERY_CONTEXT, new SessionCallSearchCriteria(SESSION_CALL_SCOPE, null, 2))
            .blockingGet();

        // startedAt comes from the sort value, at the resolution ES sorts on, not from the sub-millisecond _source
        // value: an anchor built from it then lands exactly on the call.
        assertThat(page.calls()).containsExactly(
            new SessionCall(
                "c0ffee0000000006",
                "b0ba000000000000000000000000c0de",
                "GET",
                "/calls/6?page=2",
                200,
                12L,
                Instant.parse("2026-05-01T10:06:00.123Z")
            )
        );
    }

    @Test
    void searchSessionCalls_should_leave_the_status_empty_when_the_span_has_none() {
        stubBackends(
            sessionCallResponse(1L, sessionCallHit("c0ffee0000000002", "2026-05-01T10:02:00.000Z", Map.of("http.method", "POST")))
        );

        SessionCallPage page = repository
            .searchSessionCalls(QUERY_CONTEXT, new SessionCallSearchCriteria(SESSION_CALL_SCOPE, null, 2))
            .blockingGet();

        assertThat(page.calls()).extracting(SessionCall::status).containsExactly((Integer) null);
    }

    @Test
    void searchSessionCalls_should_leave_the_status_empty_when_it_is_not_a_number() {
        stubBackends(
            sessionCallResponse(1L, sessionCallHit("c0ffee0000000002", "2026-05-01T10:02:00.000Z", Map.of("http.status_code", "n/a")))
        );

        SessionCallPage page = repository
            .searchSessionCalls(QUERY_CONTEXT, new SessionCallSearchCriteria(SESSION_CALL_SCOPE, null, 2))
            .blockingGet();

        assertThat(page.calls()).extracting(SessionCall::status).containsExactly((Integer) null);
    }

    @Test
    void searchSessionCalls_should_return_the_calls_in_the_order_of_the_hits_with_the_total_of_the_session() {
        stubBackends(
            sessionCallResponse(
                7L,
                sessionCallHit("c0ffee0000000006", "2026-05-01T10:06:00.000Z", Map.of()),
                sessionCallHit("c0ffee000000005b", "2026-05-01T10:05:00.123Z", Map.of())
            )
        );

        SessionCallPage page = repository
            .searchSessionCalls(QUERY_CONTEXT, new SessionCallSearchCriteria(SESSION_CALL_SCOPE, null, 2))
            .blockingGet();

        assertThat(page.calls()).extracting(SessionCall::spanId).containsExactly("c0ffee0000000006", "c0ffee000000005b");
        assertThat(page.total()).isEqualTo(7L);
    }

    @Test
    void searchSessionCalls_should_return_newer_calls_newest_first() {
        // Hits of a newer page come back oldest first, the closest to the anchor first.
        stubBackends(
            sessionCallResponse(
                7L,
                sessionCallHit("c0ffee000000005b", "2026-05-01T10:05:00.123Z", Map.of()),
                sessionCallHit("c0ffee0000000006", "2026-05-01T10:06:00.000Z", Map.of())
            )
        );
        SessionCallAnchor anchor = new SessionCallAnchor(
            Instant.parse("2026-05-01T10:05:00.123Z"),
            "c0ffee000000005a",
            Direction.NEWER,
            false
        );

        SessionCallPage page = repository
            .searchSessionCalls(QUERY_CONTEXT, new SessionCallSearchCriteria(SESSION_CALL_SCOPE, anchor, 2))
            .blockingGet();

        assertThat(page.calls()).extracting(SessionCall::spanId).containsExactly("c0ffee0000000006", "c0ffee000000005b");
    }

    @Test
    void searchSessionCalls_should_report_newer_calls_when_the_newer_aggregation_counts_some() throws Exception {
        stubBackends(withNewerCalls(sessionCallResponse(7L), 4));
        SessionCallAnchor anchor = new SessionCallAnchor(
            Instant.parse("2026-05-01T10:05:00.123Z"),
            "c0ffee000000005b",
            Direction.OLDER,
            true
        );

        SessionCallPage page = repository
            .searchSessionCalls(QUERY_CONTEXT, new SessionCallSearchCriteria(SESSION_CALL_SCOPE, anchor, 2))
            .blockingGet();

        assertThat(page.hasNewer()).isTrue();
    }

    @Test
    void searchSessionCalls_should_report_no_newer_calls_for_an_excluded_older_anchor() throws Exception {
        stubBackends(withNewerCalls(sessionCallResponse(7L), 4));
        SessionCallAnchor anchor = new SessionCallAnchor(
            Instant.parse("2026-05-01T10:05:00.123Z"),
            "c0ffee000000005b",
            Direction.OLDER,
            false
        );

        SessionCallPage page = repository
            .searchSessionCalls(QUERY_CONTEXT, new SessionCallSearchCriteria(SESSION_CALL_SCOPE, anchor, 2))
            .blockingGet();

        assertThat(page.hasNewer()).isFalse();
    }

    @Test
    void searchSessionCalls_should_report_no_newer_calls_when_the_newer_aggregation_counts_none() throws Exception {
        stubBackends(withNewerCalls(sessionCallResponse(7L), 0));
        SessionCallAnchor anchor = new SessionCallAnchor(Instant.parse("2026-05-01T10:06:00Z"), "c0ffee0000000006", Direction.OLDER, true);

        SessionCallPage page = repository
            .searchSessionCalls(QUERY_CONTEXT, new SessionCallSearchCriteria(SESSION_CALL_SCOPE, anchor, 2))
            .blockingGet();

        assertThat(page.hasNewer()).isFalse();
    }

    @Test
    void searchSessionCalls_should_report_no_newer_calls_when_the_response_has_no_aggregation() {
        stubBackends(sessionCallResponse(7L));
        SessionCallAnchor anchor = new SessionCallAnchor(Instant.parse("2026-05-01T10:06:00Z"), "c0ffee0000000006", Direction.OLDER, true);

        SessionCallPage page = repository
            .searchSessionCalls(QUERY_CONTEXT, new SessionCallSearchCriteria(SESSION_CALL_SCOPE, anchor, 2))
            .blockingGet();

        assertThat(page.hasNewer()).isFalse();
    }

    @Test
    void searchSessionCalls_should_report_no_newer_calls_when_the_newer_aggregation_has_no_call_count() throws Exception {
        SearchResponse response = sessionCallResponse(7L);
        response.setAggregations(
            MAPPER.readValue(
                """
                { "newer": { "doc_count": 4 } }""",
                new TypeReference<Map<String, Aggregation>>() {}
            )
        );
        stubBackends(response);
        SessionCallAnchor anchor = new SessionCallAnchor(Instant.parse("2026-05-01T10:06:00Z"), "c0ffee0000000006", Direction.OLDER, true);

        SessionCallPage page = repository
            .searchSessionCalls(QUERY_CONTEXT, new SessionCallSearchCriteria(SESSION_CALL_SCOPE, anchor, 2))
            .blockingGet();

        assertThat(page.hasNewer()).isFalse();
    }

    @Test
    void searchSessionCalls_should_return_an_empty_page_when_no_hits() {
        stubBackends(sessionCallResponse(0L));

        SessionCallPage page = repository
            .searchSessionCalls(QUERY_CONTEXT, new SessionCallSearchCriteria(SESSION_CALL_SCOPE, null, 2))
            .blockingGet();

        assertThat(page).isEqualTo(SessionCallPage.empty());
    }

    @Test
    void searchSessionCalls_should_count_every_call_of_the_session_on_a_page_past_the_last_call() {
        stubBackends(sessionCallResponse(7L));
        SessionCallAnchor anchor = new SessionCallAnchor(Instant.parse("2026-05-01T10:01:00Z"), "c0ffee0000000001", Direction.OLDER, false);

        SessionCallPage page = repository
            .searchSessionCalls(QUERY_CONTEXT, new SessionCallSearchCriteria(SESSION_CALL_SCOPE, anchor, 2))
            .blockingGet();

        assertThat(page).isEqualTo(new SessionCallPage(List.of(), 7L, false));
    }

    @Test
    void findSessionCall_should_query_the_server_span_of_the_session_with_the_span_id() throws Exception {
        stubBackends(sessionCallResponse(0L));

        repository.findSessionCall(QUERY_CONTEXT, SESSION_CALL_SCOPE, "c0ffee000000005b").blockingGet();

        Mockito.verify(client).search(eq("traces-apim.otel-test-org"), eq(null), any());
        assertThat(capturedSearchBody()).isEqualTo(
            MAPPER.readTree(
                """
                {
                  "size": 1,
                  "query": {
                    "bool": {
                      "filter": [
                        { "term": { "resource.attributes.gravitee.live_session.id": "session-1" } },
                        { "term": { "resource.attributes.gravitee.api.id": "api-1" } },
                        { "term": { "resource.attributes.gravitee.env.id": "env-1" } },
                        { "term": { "kind": "Server" } },
                        { "range": { "@timestamp": { "gte": "2026-05-01T10:00:00Z", "lte": "2026-05-01T10:10:00Z" } } },
                        { "term": { "span_id": "c0ffee000000005b" } }
                      ]
                    }
                  }
                }"""
            )
        );
    }

    @Test
    void findSessionCall_should_read_the_trace_the_gateway_the_start_and_the_duration_of_the_call() {
        SearchHit hit = withResource(
            sessionCallHit("c0ffee000000005b", "2026-05-01T10:05:00.123Z", Map.of()),
            Map.of("service.instance.id", "gateway-instance-1", "hostname", "gateway-host-1")
        );
        ((ObjectNode) hit.getSource()).put("@timestamp", "1777629900123.900000").put("duration", 2_900_000L);
        stubBackends(sessionCallResponse(1L, hit));

        SessionCallLocation call = repository.findSessionCall(QUERY_CONTEXT, SESSION_CALL_SCOPE, "c0ffee000000005b").blockingGet();

        assertThat(call).isEqualTo(
            new SessionCallLocation(
                "b0ba000000000000000000000000c0de",
                new Gateway("gateway-instance-1", "gateway-host-1"),
                Instant.parse("2026-05-01T10:05:00.123900Z"),
                2_900_000L
            )
        );
    }

    @Test
    void findSessionCall_should_leave_the_start_empty_when_the_timestamp_cannot_be_read() {
        SearchHit hit = sessionCallHit("c0ffee000000005b", "2026-05-01T10:05:00.123Z", Map.of());
        ((ObjectNode) hit.getSource()).put("@timestamp", "not-a-timestamp");
        stubBackends(sessionCallResponse(1L, hit));

        SessionCallLocation call = repository.findSessionCall(QUERY_CONTEXT, SESSION_CALL_SCOPE, "c0ffee000000005b").blockingGet();

        assertThat(call.startTime()).isNull();
    }

    @Test
    void findSessionCall_should_read_the_gateway_from_a_nested_resource() {
        stubBackends(
            sessionCallResponse(
                1L,
                withResource(
                    sessionCallHit("c0ffee000000005b", "2026-05-01T10:05:00.123Z", Map.of()),
                    Map.of("service", Map.of("instance", Map.of("id", "gateway-instance-1")), "hostname", "gateway-host-1")
                )
            )
        );

        SessionCallLocation call = repository.findSessionCall(QUERY_CONTEXT, SESSION_CALL_SCOPE, "c0ffee000000005b").blockingGet();

        assertThat(call.gateway()).isEqualTo(new Gateway("gateway-instance-1", "gateway-host-1"));
    }

    @Test
    void findSessionCall_should_leave_the_gateway_empty_when_the_span_has_no_resource() {
        stubBackends(sessionCallResponse(1L, sessionCallHit("c0ffee000000005b", "2026-05-01T10:05:00.123Z", Map.of())));

        SessionCallLocation call = repository.findSessionCall(QUERY_CONTEXT, SESSION_CALL_SCOPE, "c0ffee000000005b").blockingGet();

        assertThat(call.gateway()).isEqualTo(new Gateway(null, null));
    }

    @Test
    void findSessionCall_should_complete_empty_when_no_hits() {
        stubBackends(sessionCallResponse(0L));

        SessionCallLocation call = repository.findSessionCall(QUERY_CONTEXT, SESSION_CALL_SCOPE, "c0ffee000000005b").blockingGet();

        assertThat(call).isNull();
    }

    /** Adds the resource attributes of the gateway that wrote the span. */
    private static SearchHit withResource(SearchHit hit, Map<String, Object> resourceAttributes) {
        ((ObjectNode) hit.getSource()).set("resource", MAPPER.valueToTree(Map.of("attributes", resourceAttributes)));
        return hit;
    }

    private static SearchResponse spanResponse(JsonNode source) {
        SearchHit hit = new SearchHit();
        hit.setSource(source);
        SearchHits hits = new SearchHits();
        hits.setHits(List.of(hit));
        SearchResponse response = new SearchResponse();
        response.setSearchHits(hits);
        return response;
    }

    private static SearchResponse sessionCallResponse(long total, SearchHit... hits) {
        SearchHits searchHits = new SearchHits();
        searchHits.setTotal(new TotalHits(total));
        searchHits.setHits(List.of(hits));
        SearchResponse response = new SearchResponse();
        response.setSearchHits(searchHits);
        return response;
    }

    /**
     * Adds the {@code newer} aggregation as Elasticsearch answers it. The client's {@link Aggregation} drops the
     * {@code doc_count} of a filter aggregation and keeps its sub-aggregations, so the count is read from {@code calls}.
     */
    private static SearchResponse withNewerCalls(SearchResponse response, int newerCalls) throws Exception {
        response.setAggregations(
            MAPPER.readValue(
                """
                { "newer": { "doc_count": %d, "calls": { "value": %d.0 } } }""".formatted(newerCalls, newerCalls),
                new TypeReference<Map<String, Aggregation>>() {}
            )
        );
        return response;
    }

    private static SearchHit sessionCallHit(String spanId, String sortedStartedAt, Map<String, Object> attributes) {
        Map<String, Object> source = new HashMap<>();
        source.put("trace_id", "b0ba000000000000000000000000c0de");
        source.put("span_id", spanId);
        source.put("kind", "Server");
        // The OTel exporter writes epoch milliseconds with sub-millisecond digits; ES sorts on the millisecond.
        source.put("@timestamp", "1777629960123.900000");
        source.put("duration", 12_900_000L);
        source.put("attributes", attributes);
        SearchHit hit = new SearchHit();
        hit.setSource(MAPPER.valueToTree(source));
        hit.setSort(List.of(new Sort(sortedStartedAt), new Sort(spanId)));
        return hit;
    }

    private static Aggregation cardinalityAggregation(double value) {
        Aggregation agg = new Aggregation();
        agg.setValue(value);
        return agg;
    }

    private static Aggregation buildTracesAggregation() {
        Aggregation traces = new Aggregation();
        Map<String, Object> bucket = new HashMap<>();
        bucket.put("key", "a1b2c3d4");
        // doc_count on a terms-agg bucket = number of docs (= spans) for this trace_id. Exposed to the caller via
        // Trace.spanCount so the listing row can render "N spans".
        bucket.put("doc_count", 3);
        Map<String, Object> traceStart = new HashMap<>();
        traceStart.put("value_as_string", "2026-04-30T10:00:00Z");
        bucket.put("trace_start", traceStart);

        Map<String, Object> rootSpan = new HashMap<>();
        Map<String, Object> rootSpanHits = new HashMap<>();
        Map<String, Object> rootSpanHitsHits = new HashMap<>();
        Map<String, Object> rootSource = new HashMap<>();
        rootSource.put("name", "GET /ok");
        rootSource.put("duration", 5_000_000L);
        Map<String, Object> resource = new HashMap<>();
        Map<String, Object> resourceAttributes = new HashMap<>();
        Map<String, Object> resourceService = new HashMap<>();
        resourceService.put("name", "test-service");
        resourceAttributes.put("service", resourceService);
        resource.put("attributes", resourceAttributes);
        rootSource.put("resource", resource);
        // Root span status drives the trace-level rollup when no span errored — the impl runs the same
        // normalizeStatusCode logic on the rootSpan top_hits as it does on per-span sources, so seed it the same way.
        Map<String, Object> rootStatus = new HashMap<>();
        rootStatus.put("code", "STATUS_CODE_OK");
        rootSource.put("status", rootStatus);
        rootSpanHitsHits.put("_source", rootSource);
        rootSpanHits.put("hits", List.of(rootSpanHitsHits));
        rootSpan.put("hits", rootSpanHits);
        bucket.put("root_span", rootSpan);

        Map<String, Object> errorCount = new HashMap<>();
        errorCount.put("doc_count", 0);
        bucket.put("error_count", errorCount);

        traces.setBuckets(List.of(MAPPER.valueToTree(bucket)));
        return traces;
    }

    private static JsonNode buildSpanSource() {
        Map<String, Object> source = new HashMap<>();
        source.put("trace_id", "a1b2c3d4");
        source.put("span_id", "span-1");
        source.put("name", "GET /ok");
        source.put("@timestamp", "2026-04-30T10:00:00Z");
        source.put("duration", 5_000_000L);

        Map<String, Object> attributes = new HashMap<>();
        attributes.put("http.status_code", "200");
        source.put("attributes", attributes);

        Map<String, Object> resource = new HashMap<>();
        Map<String, Object> resourceAttributes = new HashMap<>();
        Map<String, Object> resourceService = new HashMap<>();
        resourceService.put("name", "test-service");
        resourceAttributes.put("service", resourceService);
        resource.put("attributes", resourceAttributes);
        source.put("resource", resource);

        Map<String, Object> event = new HashMap<>();
        event.put("name", "exception");
        event.put("timestamp", "2026-04-30T10:00:01Z");
        Map<String, Object> eventAttributes = new HashMap<>();
        eventAttributes.put("exception.type", "RuntimeException");
        event.put("attributes", eventAttributes);
        source.put("events", List.of(event));

        Map<String, Object> status = new HashMap<>();
        status.put("code", "STATUS_CODE_OK");
        source.put("status", status);

        return MAPPER.valueToTree(source);
    }
}
