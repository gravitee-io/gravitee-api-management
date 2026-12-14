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
package io.gravitee.repository.tracing.api;

import io.gravitee.common.data.domain.Page;
import io.gravitee.repository.common.query.QueryContext;
import io.gravitee.repository.tracing.model.SessionCallLocation;
import io.gravitee.repository.tracing.model.SessionCallPage;
import io.gravitee.repository.tracing.model.SessionCallScope;
import io.gravitee.repository.tracing.model.SessionCallSearchCriteria;
import io.gravitee.repository.tracing.model.Trace;
import io.gravitee.repository.tracing.model.TraceSearchCriteria;
import io.reactivex.rxjava3.core.Maybe;
import io.reactivex.rxjava3.core.Single;
import java.time.Instant;
import java.util.Map;

/**
 * Backend-agnostic port for querying stored traces. Implementations adapt this contract to a specific tracing backend
 * (Grafana Tempo today; Jaeger / direct OTLP could follow).
 * <p>
 * {@link QueryContext} carries the caller's org/env tenancy and is used to resolve tenant-aware indices / headers
 * (e.g. {@code X-Scope-OrgID} on Tempo, the {@code {orgId}} placeholder substituted into the Elasticsearch index
 * template). All other query scoping — environment, module, region, anything attached to the producer's OTel
 * resource — flows through {@link TraceSearchCriteria#resourceAttributeFilters()} (for {@code searchTraces}) or
 * the equivalent map argument on {@link #getTrace(QueryContext, String, Map)}. Implementations apply the map
 * uniformly; they have no built-in knowledge of which keys belong on the resource.
 *
 * @author GraviteeSource Team
 */
public interface TracingRepository {
    /**
     * List traces matching the given filter. The returned {@link Trace} entries carry summary fields only;
     * {@code spans} is always empty — call {@link #getTrace(QueryContext, String, Map)} to fetch a trace's spans.
     * <p>
     * The result is a {@link Page} whose {@link Page#getContent() content} is the matching traces (bounded by
     * {@code criteria.limit()} and the implementation's own cap) and whose {@link Page#getTotalElements() total}
     * is the number of distinct traces matching the filter — the value callers need to drive pagination. An
     * implementation MAY cap the reported total at the maximum it can actually serve, so callers never page past
     * reachable results.
     *
     * @param queryContext caller's org/env, used to resolve tenant-aware indices/headers
     * @param criteria filter (attribute filters, resource-attribute filters, time window, limit)
     * @return page of matching traces with the total distinct-trace count; empty content + zero total when none match
     */
    Single<Page<Trace>> searchTraces(QueryContext queryContext, TraceSearchCriteria criteria);

    /**
     * Fetch a single trace by id, including its full span tree.
     *
     * @param queryContext caller's org/env, used to resolve tenant-aware indices/headers
     * @param traceId the trace identifier
     * @param resourceAttributeFilters resource-attribute scope (env, module, …) the trace must match. Empty map
     *                                 means "no resource scoping" — the caller is responsible for adding
     *                                 isolation filters (env, module) so a known trace id from another scope
     *                                 isn't returned. Same shape as
     *                                 {@link TraceSearchCriteria#resourceAttributeFilters()}.
     * @return the trace; completes empty when the backend has no trace for that id, or when the trace exists
     *         but doesn't satisfy the resource filter
     */
    default Maybe<Trace> getTrace(QueryContext queryContext, String traceId, Map<String, String> resourceAttributeFilters) {
        return getTrace(queryContext, traceId, resourceAttributeFilters, null, null);
    }

    /**
     * Fetch the spans of a trace that start in a time window. The trace's summary fields are computed on those spans.
     * <p>
     * The window applies to the start of each span; a {@code null} bound leaves the window open on that side. The window
     * covers whole milliseconds, rounded outward: a span starting in the millisecond of {@code from} or of {@code to} is
     * kept.
     * <p>
     * The window only narrows the read: when the trace holds several calls, the spans of another call that start in the
     * window come back too. A caller that wants one call keeps the subtree of that call's server span.
     *
     * @param queryContext caller's org/env, used to resolve tenant-aware indices/headers
     * @param traceId the trace identifier
     * @param resourceAttributeFilters resource-attribute scope the spans must match, as for
     *                                 {@link #getTrace(QueryContext, String, Map)}
     * @param from the earliest start of a span, {@code null} for no lower bound
     * @param to the latest start of a span, {@code null} for no upper bound
     * @return the trace with the spans starting in the window; completes empty when none of its spans matches
     */
    Maybe<Trace> getTrace(
        QueryContext queryContext,
        String traceId,
        Map<String, String> resourceAttributeFilters,
        Instant from,
        Instant to
    );

    /**
     * List the calls a live session captured: the server spans in {@code criteria.scope()}, one call each. Child spans,
     * the calls of other sessions, other APIs or other environments, and the calls started outside the window are left
     * out.
     * <p>
     * Calls are ordered by start time, newest first, then by span id, descending. Start times are at the resolution
     * the backend sorts on (milliseconds on Elasticsearch's OTel mapping), so calls started in the same millisecond
     * keep a stable order through their span ids.
     * <p>
     * The page holds at most {@code criteria.limit()} calls: without an anchor the newest ones, with an anchor the ones
     * closest to it in the anchor's direction, still returned newest first. A caller that needs to know whether calls
     * exist beyond the page asks for one more call than it shows. The anchor call is excluded, unless an included
     * {@code OLDER} anchor starts the page on its call when that call is in the scope, otherwise on the closest older
     * call: the caller checks the first row.
     * {@link SessionCallPage#hasNewer()} tells whether calls newer than an included anchor exist, the anchor call not
     * counted ({@code false} for any other search); {@link SessionCallPage#total()} counts every call in the scope,
     * whatever the anchor.
     *
     * @param queryContext caller's org/env, used to resolve tenant-aware indices/headers
     * @param criteria the session's scope, the anchor of the page and its size
     * @return the page of calls; no calls and a zero total when nothing matches
     */
    Single<SessionCallPage> searchSessionCalls(QueryContext queryContext, SessionCallSearchCriteria criteria);

    /**
     * Find a call of a live session by the span id of its server span: the trace holding it and the gateway that
     * served it.
     *
     * @param queryContext caller's org/env, used to resolve tenant-aware indices/headers
     * @param scope the calls of the session the call must belong to
     * @param spanId the span id of the call's server span
     * @return the call; completes empty when no server span with this span id is in the scope
     */
    Maybe<SessionCallLocation> findSessionCall(QueryContext queryContext, SessionCallScope scope, String spanId);
}
