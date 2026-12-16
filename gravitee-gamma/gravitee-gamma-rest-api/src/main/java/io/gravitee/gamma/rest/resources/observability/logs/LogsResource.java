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
package io.gravitee.gamma.rest.resources.observability.logs;

import io.gravitee.apim.plugin.gamma.api.audit.CurrentAuditInfo;
import io.gravitee.common.http.MediaType;
import io.gravitee.gamma.rest.core.observability.filter.model.FilterCondition;
import io.gravitee.gamma.rest.core.observability.logs.exception.LogDetailNotFoundException;
import io.gravitee.gamma.rest.core.observability.logs.exception.MissingLogScopeException;
import io.gravitee.gamma.rest.core.observability.logs.use_case.GetAuthzDecisionUseCase;
import io.gravitee.gamma.rest.core.observability.logs.use_case.GetObservabilityLogDetailUseCase;
import io.gravitee.gamma.rest.core.observability.logs.use_case.SearchObservabilityLogMessagesUseCase;
import io.gravitee.gamma.rest.core.observability.logs.use_case.SearchObservabilityLogsUseCase;
import io.gravitee.gamma.rest.resources.dto.PaginatedResponseDto;
import io.gravitee.gamma.rest.resources.observability.ObservabilityPermissions;
import io.gravitee.gamma.rest.resources.observability.dto.RequestEntries;
import io.gravitee.gamma.rest.resources.observability.logs.dto.FilterConditionDto;
import io.gravitee.gamma.rest.resources.observability.logs.dto.LogDetailDto;
import io.gravitee.gamma.rest.resources.observability.logs.dto.LogEntryDto;
import io.gravitee.gamma.rest.resources.observability.logs.dto.LogsSearchResponseDto;
import io.gravitee.gamma.rest.resources.observability.logs.dto.MessageLogDto;
import io.gravitee.gamma.rest.resources.observability.logs.dto.SearchLogsRequestDto;
import io.gravitee.rest.api.service.PermissionService;
import io.gravitee.rest.api.service.common.GraviteeContext;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Response;
import java.util.List;

/**
 * Environment-wide logs endpoints, mounted under
 * {@code /gamma/organizations/{orgId}/environments/{envId}/observability/logs} by
 * {@code GammaRootResource}.
 *
 * <h2>Endpoints</h2>
 * <ul>
 *   <li>{@code POST /search?page=&perPage=} — paginated logs listing. Body carries an optional
 *       {@code timeRange}, optional filter conditions and an optional {@code export} flag (one page
 *       of an export: uncounted, refused rather than clamped, recorded as a {@code LOGS_EXPORT_PAGE_READ}
 *       entry of the environment audit trail once read, unless the audit store fails: the failure is
 *       logged and the page is still served). Pagination is 1-based in the query
 *       string. Response is the shared paginated envelope plus the export limits and the end-user
 *       setting: {@code { data, pagination, exportLimits, endUserDisplayed }}.</li>
 *   <li>{@code GET /{requestId}?apiId=} — single merged log detail. {@code apiId} is required as a
 *       security defense (same pattern as the trace detail endpoint): prevents cross-API existence
 *       probing. Merges enriched metadata from {@code v4-metrics} with HTTP payloads from
 *       {@code v4-log}. Returns 404 when not found or permission denied (collapse).</li>
 * </ul>
 *
 * <h2>Authorization</h2>
 * <ul>
 *   <li><b>Search:</b> no environment-level guard: the rows are the APIs where the caller holds
 *       {@code API_LOG[READ]}, narrowed by {@code AccessibleApiScopeDomainService}; none gives an
 *       empty page. An export page also needs a caller that is a Gravitee user, whom its audit entry
 *       names; anyone else gets 401. And it needs the {@code logsRead} capability (the requests of
 *       at least one API of the environment readable, the rule of {@code LogsReadDomainService});
 *       without it, 403 before anything is read, with no audit entry. The gate rests on the
 *       capability, never on what the search matches:
 *       <pre>{@code
 * { "http_status": 403,
 *   "message": "Export mode needs read access to the logs of at least one API of this environment",
 *   "technicalCode": "observability.export.no_log_access" }
 *       }</pre></li>
 *   <li><b>Detail:</b> {@code API_LOG[READ]} on the given {@code apiId}, with 404 collapse.</li>
 * </ul>
 *
 * @author GraviteeSource Team
 */
public class LogsResource {

    @Inject
    private SearchObservabilityLogsUseCase searchLogsUseCase;

    @Inject
    private GetObservabilityLogDetailUseCase getLogDetailUseCase;

    @Inject
    private SearchObservabilityLogMessagesUseCase searchLogMessagesUseCase;

    @Inject
    private GetAuthzDecisionUseCase getAuthzDecisionUseCase;

    @Inject
    private PermissionService permissionService;

    @POST
    @Path("/search")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    public LogsSearchResponseDto searchLogs(
        @QueryParam("page") Integer page,
        @QueryParam("perPage") Integer perPage,
        SearchLogsRequestDto request
    ) {
        var export = request != null && request.exportMode();
        var auditInfo = export ? CurrentAuditInfo.identifiedCaller() : null;
        List<FilterCondition> filters = RequestEntries.map(
            request != null ? request.filters() : null,
            "filters",
            FilterConditionDto::toCore
        );

        var ctx = GraviteeContext.getExecutionContext();
        var output = searchLogsUseCase.execute(
            new SearchObservabilityLogsUseCase.Input(
                ctx.getOrganizationId(),
                ctx.getEnvironmentId(),
                filters,
                request != null && request.timeRange() != null ? request.timeRange().from() : null,
                request != null && request.timeRange() != null ? request.timeRange().to() : null,
                page,
                perPage,
                export,
                auditInfo
            )
        );

        return LogsSearchResponseDto.from(output);
    }

    /**
     * Fetches a single merged log detail by request id. {@code apiId} is required as a security
     * defense: prevents cross-API existence probing (a known request id from API_B cannot be read
     * via API_A). Permission is {@code API_LOG[READ]} on the given API; 404 collapse when the log
     * doesn't exist OR the caller can't access that API.
     */
    @GET
    @Path("/{requestId}")
    @Produces(MediaType.APPLICATION_JSON)
    public Response getLogDetail(@PathParam("requestId") String requestId, @QueryParam("apiId") String apiId) {
        requireParam("apiId", apiId);
        checkApiLogReadPermissionOrCollapse(apiId, requestId);

        var ctx = GraviteeContext.getExecutionContext();
        var output = getLogDetailUseCase.execute(
            new GetObservabilityLogDetailUseCase.Input(ctx.getOrganizationId(), ctx.getEnvironmentId(), apiId, requestId)
        );
        return output
            .detail()
            .map(detail -> Response.ok(LogDetailDto.from(detail)).build())
            .orElseThrow(() -> new LogDetailNotFoundException(requestId, apiId));
    }

    /**
     * Fetches one authorization decision by its event id. Its own path rather than the
     * {@code /{requestId}} detail: a batch stamps every decision it contains with the same request
     * id, so that is not a key here, and a decision is not an HTTP exchange so the merged log detail
     * shape does not fit. Same {@code apiId} defense and 404 collapse.
     */
    @GET
    @Path("/decisions/{eventId}")
    @Produces(MediaType.APPLICATION_JSON)
    public Response getDecision(@PathParam("eventId") String eventId, @QueryParam("apiId") String apiId) {
        requireParam("apiId", apiId);
        checkApiLogReadPermissionOrCollapse(apiId, eventId);

        var ctx = GraviteeContext.getExecutionContext();
        var output = getAuthzDecisionUseCase.execute(
            new GetAuthzDecisionUseCase.Input(ctx.getOrganizationId(), ctx.getEnvironmentId(), apiId, eventId)
        );
        return output
            .decision()
            .map(decision -> Response.ok(LogEntryDto.from(decision)).build())
            .orElseThrow(() -> new LogDetailNotFoundException(eventId, apiId));
    }

    /**
     * Messages that crossed a Message API during one connection — the message-level trace behind a
     * log detail. Paginated because a single connection can carry thousands, and a debugging session
     * reads the first few.
     *
     * <p>Guarded like the detail it belongs to, including the collapse to 404: a caller who may not
     * read this API's logs must not be able to tell a forbidden connection from an absent one.
     */
    @GET
    @Path("/{requestId}/messages")
    @Produces(MediaType.APPLICATION_JSON)
    public PaginatedResponseDto<MessageLogDto> getLogMessages(
        @PathParam("requestId") String requestId,
        @QueryParam("apiId") String apiId,
        @QueryParam("page") Integer page,
        @QueryParam("perPage") Integer perPage
    ) {
        requireParam("apiId", apiId);
        checkApiLogReadPermissionOrCollapse(apiId, requestId);

        var ctx = GraviteeContext.getExecutionContext();
        var output = searchLogMessagesUseCase.execute(
            new SearchObservabilityLogMessagesUseCase.Input(
                ctx.getOrganizationId(),
                ctx.getEnvironmentId(),
                apiId,
                requestId,
                page,
                perPage
            )
        );

        var data = output.data().data().stream().map(MessageLogDto::from).toList();
        return PaginatedResponseDto.of(data, output.data().totalCount(), output.page(), output.perPage());
    }

    private static void requireParam(String name, String value) {
        if (value == null || value.isBlank()) {
            throw new MissingLogScopeException(name);
        }
    }

    /**
     * Checks {@code API_LOG[READ]} on the given API. Returns 404 (not 403) when denied, so the
     * response is indistinguishable from "log doesn't exist" — prevents cross-API existence probing.
     */
    private void checkApiLogReadPermissionOrCollapse(String apiId, String requestId) {
        if (!ObservabilityPermissions.canReadApiLogs(permissionService, apiId)) {
            throw new LogDetailNotFoundException(requestId, apiId);
        }
    }
}
