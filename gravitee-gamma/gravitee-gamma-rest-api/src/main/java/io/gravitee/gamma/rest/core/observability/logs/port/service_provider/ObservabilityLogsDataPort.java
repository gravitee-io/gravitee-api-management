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
package io.gravitee.gamma.rest.core.observability.logs.port.service_provider;

import io.gravitee.gamma.rest.core.observability.filter.model.ApiType;
import io.gravitee.gamma.rest.core.observability.logs.model.LogDetail;
import io.gravitee.gamma.rest.core.observability.logs.model.LogEntry;
import io.gravitee.gamma.rest.core.observability.logs.model.LogsPage;
import io.gravitee.gamma.rest.core.observability.logs.model.LogsSearchQuery;
import io.gravitee.gamma.rest.core.observability.logs.model.MessageLogsPage;
import java.util.List;
import java.util.Optional;

/**
 * Core-side port onto the logs data store and the RBAC-scoped API inventory. The infra adapter
 * delegates to the platform's {@code ConnectionLogsCrudService}, {@code UserContextLoader}, and
 * the various name-enrichment services so the core stays unaware of those mechanics.
 *
 * <p>Tenancy / actor scoping for {@link #loadAccessibleApis} is resolved by the adapter from the
 * ambient request context (same source the rest of the rest-api uses).
 *
 * @author GraviteeSource Team
 */
public interface ObservabilityLogsDataPort {
    /**
     * An API the current caller is allowed to read, carrying the definition-level type so the use
     * case can filter by signal-relevant API kinds without leaking repository details. The type is
     * one way into a kind; an entrypoint adding the kind is the other, read off the calls.
     */
    record AccessibleApi(String id, String name, ApiType type) {}

    /** Loads all APIs the current caller can read in the given environment. */
    List<AccessibleApi> loadAccessibleApis(String organizationId, String environmentId);

    /**
     * Same scoping as {@link #loadAccessibleApis} for a single api. Empty when the caller cannot read
     * it, so a by-id read collapses into the same "not found" as a missing record. Separate from the
     * list form because resolving one api should not cost a fetch of the whole environment.
     */
    Optional<AccessibleApi> loadAccessibleApi(String organizationId, String environmentId, String apiId);

    /**
     * Searches the {@code v4-metrics} index with the pre-scoped query and returns enriched log
     * entries (plan/application/gateway/apiProduct names resolved). Only V4 definition versions are
     * queried. A query with {@code maxRows} reads an export page: cut at that row and uncounted, so
     * the page's total is absent.
     */
    LogsPage searchLogs(String organizationId, String environmentId, LogsSearchQuery query);

    /**
     * Fetches a single merged log detail for the given request id and API. Combines enriched
     * metadata from the {@code v4-metrics} index with HTTP payloads (headers + body) from the
     * {@code v4-log} index. Returns empty when neither index contains a matching document.
     */
    Optional<LogDetail> getLogDetail(String organizationId, String environmentId, String apiId, String requestId);

    /**
     * Fetches one authorization decision by its event id. Separate from {@link #getLogDetail}
     * because a decision is not an HTTP exchange, and its key is not the request id — a batch stamps
     * every decision it contains with the same one.
     */
    Optional<LogEntry> getDecision(String organizationId, String environmentId, String apiId, String eventId);

    /**
     * Loads one page of the messages that crossed a Message API during a single connection, newest
     * first. Scoped to a {@code requestId} because that is how the message documents are keyed —
     * there is no cross-connection message search.
     *
     * <p>Returns {@link MessageLogsPage#EMPTY} when the API records no message logs: they are only
     * indexed when {@code analytics.logging} enables the message content flags, which is off by
     * default and forbidden entirely on non-message api types.
     */
    MessageLogsPage searchMessages(String organizationId, String environmentId, String apiId, String requestId, int page, int perPage);
}
